package network.bisq.mobile.presentation.common.ui.navigation.manager

import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.NavUri
import androidx.navigation.navOptions
import androidx.navigation.toRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import network.bisq.mobile.domain.utils.CoroutineJobsManager
import network.bisq.mobile.domain.utils.Logging
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.presentation.common.ui.navigation.DeepLinkableRoute
import network.bisq.mobile.presentation.common.ui.navigation.NAV_BASE_PATH
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.common.ui.navigation.NavUtils
import network.bisq.mobile.presentation.common.ui.navigation.TabNavRoute
import kotlin.reflect.KClass

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationManagerImpl(
    val coroutineJobsManager: CoroutineJobsManager,
) : NavigationManager,
    Logging {
    companion object {
        private const val GET_CONTROLLER_TIMEOUT_MS = 10000L // 10 seconds timeout for waiting for nav controller
    }

    private val rootNavControllerFlow = MutableStateFlow<NavHostController?>(null)
    private val tabNavControllerFlow = MutableStateFlow<NavHostController?>(null)

    private val _currentTab = MutableStateFlow<TabNavRoute?>(null)
    override val currentTab: StateFlow<TabNavRoute?> = _currentTab.asStateFlow()
    private var tabDestinationListener: NavController.OnDestinationChangedListener? = null

    // Single mutex to serialize all calls that touch NavController.
    private val navMutex = Mutex()

    // The job waiting to open the deep link held while startup is still on the splash. A newer link
    // cancels it, whether it arrives on the splash or opens after the splash settled, so a held link
    // never navigates on top of a newer one. Arrival order is kept because the splash check and the
    // swap of this slot run on the single-threaded scope with no suspension point between them; the
    // navigation itself is serialized by navMutex like every other call on the controllers.
    private var heldDeepLink: Job? = null

    // External scope, but we always dispatch to Main when touching NavController.
    private val scope get() = coroutineJobsManager.getScope()

    // Suspend until the root controller is available (with timeout).
    private suspend fun getRootNavController(): NavHostController? =
        withTimeoutOrNull(GET_CONTROLLER_TIMEOUT_MS) {
            rootNavControllerFlow.filterNotNull().first()
        } ?: run {
            log.e { "Timed out waiting for root nav controller after ${GET_CONTROLLER_TIMEOUT_MS}ms" }
            null
        }

    // Suspend until the tab controller is available (with timeout).
    private suspend fun getTabNavController(): NavHostController? =
        withTimeoutOrNull(GET_CONTROLLER_TIMEOUT_MS) {
            tabNavControllerFlow.filterNotNull().first()
        } ?: run {
            log.e { "Timed out waiting for tab nav controller after ${GET_CONTROLLER_TIMEOUT_MS}ms" }
            null
        }

    override fun setRootNavController(navController: NavHostController?) {
        rootNavControllerFlow.value = navController
    }

    override fun setTabNavController(navController: NavHostController?) {
        tabDestinationListener?.let { listener ->
            runCatching {
                tabNavControllerFlow.value?.removeOnDestinationChangedListener(listener)
            }.onFailure { e ->
                log.e(e) { "Failed to remove previous tab destination listener" }
            }
        }

        tabNavControllerFlow.value = navController

        if (navController != null) {
            runCatching {
                NavController
                    .OnDestinationChangedListener { _, destination, _ ->
                        _currentTab.value = destination.getTabNavRoute()
                    }.let { listener ->
                        tabDestinationListener = listener
                        navController.addOnDestinationChangedListener(listener)
                    }
                _currentTab.value = navController.currentDestination?.getTabNavRoute()
            }.onFailure { e ->
                log.e(e) { "Failed to initialize tab nav controller (graph may not be ready yet)" }
            }
        } else {
            _currentTab.value = null
        }
    }

    override fun isAtMainScreen(): Boolean {
        val navController = rootNavControllerFlow.value ?: return false
        return runCatching {
            val currentBackStackEntry = navController.currentBackStackEntry
            val hasTabContainerRoute =
                currentBackStackEntry?.destination?.hasRoute<NavRoute.TabContainer>()
            val route = currentBackStackEntry?.destination?.route
            log.d { "Current screen $route" }
            hasTabContainerRoute ?: false
        }.onFailure { e ->
            log.e(e) { "Failed to determine if at main screen (nav graph may not be ready yet)" }
        }.getOrNull() ?: false
    }

    override fun isPreviousRoute(destination: NavRoute): Boolean {
        val navController = rootNavControllerFlow.value ?: return false
        return runCatching {
            // The cast only widens the KClass so the reified-free overloads infer; hasRoute proves
            // the type before toRoute deserializes, and data-class equality compares the arguments.
            @Suppress("UNCHECKED_CAST")
            val routeClass = destination::class as KClass<NavRoute>
            val previous = navController.previousBackStackEntry
            if (previous == null || !previous.destination.hasRoute(routeClass)) {
                false
            } else {
                previous.toRoute<NavRoute>(routeClass) == destination
            }
        }.onFailure { e ->
            log.e(e) { "Failed to inspect the previous back-stack entry (nav graph may not be ready yet)" }
        }.getOrNull() ?: false
    }

    override fun isInBackStack(destination: NavRoute): Boolean {
        val navController = rootNavControllerFlow.value ?: return false
        // getBackStackEntry matches the route type and its arguments, and throws when no entry does.
        return runCatching { navController.getBackStackEntry(destination) }.isSuccess
    }

    override fun isAtHomeTab(): Boolean {
        val navController = tabNavControllerFlow.value ?: return false
        val isHomeTab =
            runCatching {
                val currentBackStackEntry = navController.currentBackStackEntry
                val hasTabHomeRoute =
                    currentBackStackEntry?.destination?.hasRoute<NavRoute.TabHome>() ?: false
                val route = currentBackStackEntry?.destination?.route
                log.d { "Current tab $route" }
                hasTabHomeRoute
            }.onFailure { e ->
                log.e(e) { "Failed to determine if at home tab (nav graph may not be ready yet)" }
            }.getOrNull() ?: false
        return isAtMainScreen() && isHomeTab
    }

    override fun navigate(
        destination: NavRoute,
        customSetup: (NavOptionsBuilder) -> Unit,
        onCompleted: (() -> Unit)?,
    ) {
        scope.launch {
            val rootNav = getRootNavController()
            if (rootNav != null) {
                navMutex.withLock {
                    runCatching {
                        rootNav.navigate(destination) {
                            customSetup(this)
                        }
                    }.onFailure { e ->
                        log.e(e) { "Failed to navigate to $destination" }
                    }
                }
            }
            onCompleted?.invoke()
        }
    }

    override fun navigateToTab(
        destination: TabNavRoute,
        saveStateOnPopUp: Boolean,
        shouldLaunchSingleTop: Boolean,
        shouldRestoreState: Boolean,
    ) {
        scope.launch {
            val rootNav = getRootNavController() ?: return@launch
            navMutex.withLock {
                runCatching {
                    if (!isAtMainScreen()) {
                        val isTabContainerInBackStack =
                            rootNav.currentBackStack.value.any {
                                it.destination.hasRoute(NavRoute.TabContainer::class)
                            }
                        if (isTabContainerInBackStack) {
                            rootNav.popBackStack(NavRoute.TabContainer, inclusive = false)
                        } else {
                            rootNav.navigate(NavRoute.TabContainer) {
                                launchSingleTop = true
                            }
                        }
                    }
                }.onFailure { e ->
                    log.e(e) { "Failed to prepare tab container navigation" }
                }

                val tabNav = getTabNavController() ?: return@launch
                runCatching {
                    tabNav.navigate(destination) {
                        popUpTo(NavRoute.HomeScreenGraphKey) {
                            saveState = saveStateOnPopUp
                        }
                        launchSingleTop = shouldLaunchSingleTop
                        restoreState = shouldRestoreState
                    }
                }.onFailure { e ->
                    log.e(e) { "Failed to navigate to tab $destination" }
                }
            }
        }
    }

    override fun navigateBackTo(
        destination: NavRoute,
        shouldInclusive: Boolean,
        shouldSaveState: Boolean,
    ) {
        scope.launch {
            val rootNav = getRootNavController() ?: return@launch
            navMutex.withLock {
                runCatching {
                    rootNav.popBackStack(
                        route = destination,
                        inclusive = shouldInclusive,
                        saveState = shouldSaveState,
                    )
                }.onFailure { e ->
                    log.e(e) { "Failed to popBackStack to $destination" }
                }
            }
        }
    }

    override fun navigateFromUri(uri: String) {
        // The platforms forward whatever the intent carried, unfiltered. Only our own scheme can match a
        // graph, and turning a foreign uri away here keeps it from superseding a held link it could
        // never replace. Case-insensitive because iOS matches a registered scheme that way and the nav
        // graphs do too. No log here or below echoes any part of the uri: it stays untrusted input
        // until a graph accepts it, and the ids after the route are what the user is about to look at.
        if (!uri.startsWith(NAV_BASE_PATH, ignoreCase = true)) {
            log.w { "Dropping deep link, scheme is not $NAV_BASE_PATH" }
            return
        }
        scope.launch {
            when (isAtSplash()) {
                true -> holdDeepLink(uri)
                false -> {
                    // Anything still held is older than this link, so it must not open on top of it.
                    dropHeldDeepLink()
                    openDeepLink(uri)
                }
                null -> {
                    // Navigating blind could stack the target on a splash that is not ready; a link that is
                    // not opened is the lesser harm.
                    log.w { "Dropping deep link, cannot tell whether startup is still on the splash" }
                }
            }
        }
    }

    /**
     * Holds a deep link that arrives while startup is still on the splash screen. Navigating right away
     * would stack the target on top of a splash that has not connected yet, so its presenter would read
     * empty state and back would return to the splash. A warm start never comes here, so nothing
     * changes for a link that arrives with the app already up.
     *
     * A newer link supersedes the held one without asking whether the newer one can open: which link the
     * user wants is settled by their last action, and whether a graph declares it cannot be known before
     * the graphs exist. A link nothing declares opens nothing, on a warm start just the same.
     */
    private fun holdDeepLink(uri: String) {
        log.i { "Holding deep link until startup leaves the splash" }
        dropHeldDeepLink()
        heldDeepLink = scope.launch { openDeepLinkWhenSettled(uri) }
    }

    private fun dropHeldDeepLink() {
        heldDeepLink?.takeIf { it.isActive }?.let { held ->
            log.i { "Dropping the held deep link, superseded by a newer one" }
            held.cancel()
        }
        heldDeepLink = null
    }

    /**
     * Opens [uri] once startup lands on the main screen, and drops it when startup goes elsewhere
     * (agreement, onboarding, profile creation).
     *
     * The wait is unbounded on purpose. There is nothing to time out against: the user is looking at a
     * splash they cannot navigate away from, so the link cannot go stale against a competing intent,
     * and startup that never finishes ends in a restart that takes this coroutine with it. A bound
     * would only discard a link that startup was still going to honour.
     */
    private suspend fun openDeepLinkWhenSettled(uri: String) {
        // Follows the current controller rather than capturing one: a controller replaced during
        // startup stops emitting, and a captured one would leave the link waiting forever.
        val settled =
            rootNavControllerFlow
                .filterNotNull()
                .flatMapLatest { it.currentBackStackEntryFlow }
                .first { !it.destination.hasRoute<NavRoute.Splash>() }
        if (!settled.destination.hasRoute<NavRoute.TabContainer>()) {
            log.i { "Dropping deep link, startup landed on ${settled.destination.route} instead of the main screen" }
            return
        }
        openDeepLink(uri)
    }

    /**
     * Opens [uri] on the root graph, else on the tab graph once the main screen is up, else nowhere.
     * Fetches the controllers itself rather than taking them from the caller: startup can replace them
     * (the activity is recreated, the host recomposes), and a controller captured before a wait would
     * be one that is no longer on screen.
     */
    private suspend fun openDeepLink(uri: String) {
        val navUri = NavUri(uri)
        val rootNavController = getRootNavController() ?: return
        if (rootNavController.declaresDeepLink(navUri)) {
            navMutex.withLock {
                resultCatching {
                    val replacedRoute = rootNavController.topRouteReplacedBy(navUri, uri)
                    val navOptions =
                        navOptions {
                            replacedRoute?.let { popUpTo(it) { inclusive = true } }
                            // singleTop runs after the pop, against the entry beneath: a same destination
                            // there would be reused with the new arguments. A replacement is always fresh.
                            launchSingleTop = replacedRoute == null
                        }
                    rootNavController.navigate(navUri, navOptions)
                }.onFailure { e ->
                    log.e(e) { "Failed to navigate from uri via root graph" }
                }
            }
            return
        }

        val tabNavController = if (isAtMainScreen()) getTabNavController() else null
        if (tabNavController == null || !tabNavController.declaresDeepLink(navUri)) {
            log.w { "Dropping deep link, no graph on screen declares it" }
            return
        }
        navMutex.withLock {
            resultCatching {
                val navOptions =
                    navOptions {
                        popUpTo(NavRoute.HomeScreenGraphKey) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                tabNavController.navigate(navUri, navOptions)
            }.onFailure { e ->
                log.e(e) { "Failed to navigate from uri via tab graph" }
            }
        }
    }

    // The graph getter throws until the host sets one; a link that cannot be checked is dropped like
    // one nothing declares.
    private suspend fun NavHostController.declaresDeepLink(navUri: NavUri): Boolean =
        resultCatching { graph.hasDeepLink(navUri) }
            .onFailure { e ->
                log.e(e) { "Failed to check whether the graph declares the deep link (nav graph may not be ready yet)" }
            }.getOrDefault(false)

    /**
     * The route of the entry on top when [navUri] opens that same destination with other arguments, else
     * null. singleTop would reuse that entry with the new arguments, keeping its composition and every
     * presenter it remembered for the old ones: a trade screen switched to another trade by a notification
     * kept acting on the first trade. Popping it first gives the new arguments a fresh entry, in the same
     * place in the back stack. The same arguments keep the entry, so a repeated link stacks nothing.
     */
    private fun NavHostController.topRouteReplacedBy(
        navUri: NavUri,
        uri: String,
    ): String? {
        val top = currentBackStackEntry ?: return null
        val topRoute = top.destination.route ?: return null
        if (!top.destination.hasDeepLink(navUri)) return null
        val routeClass = NavUtils.deepLinkableRoutes.firstOrNull { top.destination.hasRoute(it) } ?: return topRoute

        // The cast only widens the KClass so toRoute infers; hasRoute proved the type above.
        @Suppress("UNCHECKED_CAST")
        val topUri = top.toRoute<DeepLinkableRoute>(routeClass as KClass<DeepLinkableRoute>).toUriString()
        // The scheme matches in any case, as navigateFromUri admits it; the ids after it are case-sensitive.
        return if (topUri.drop(NAV_BASE_PATH.length) == uri.drop(NAV_BASE_PATH.length)) null else topRoute
    }

    // A missing controller or destination means the host is not composed yet, which only happens on
    // startup. Null when the controller cannot answer at all.
    private suspend fun isAtSplash(): Boolean? =
        resultCatching {
            val destination = rootNavControllerFlow.value?.currentBackStackEntry?.destination
            destination == null || destination.hasRoute<NavRoute.Splash>()
        }.onFailure { e ->
            log.e(e) { "Failed to determine if at splash (nav graph may not be ready yet)" }
        }.getOrNull()

    override fun navigateBack(onCompleted: (() -> Unit)?) {
        scope.launch {
            val rootNav = getRootNavController()
            if (rootNav != null) {
                navMutex.withLock {
                    runCatching {
                        if (rootNav.currentBackStack.value.size > 1) {
                            rootNav.popBackStack()
                        }
                    }.onFailure { e ->
                        log.e(e) { "Failed to navigate back" }
                    }
                }
            }
            onCompleted?.invoke()
        }
    }

    override fun showBackButton() =
        runCatching {
            val rootNav = rootNavControllerFlow.value
            rootNav?.previousBackStackEntry != null && !isAtMainScreen()
        }.onFailure { e ->
            log.e(e) { "Failed to determine showBackButton state" }
        }.getOrNull() ?: false

    private fun NavDestination.getTabNavRoute(): TabNavRoute? =
        when {
            this.hasRoute<NavRoute.TabHome>() -> NavRoute.TabHome
            this.hasRoute<NavRoute.TabMyTrades>() -> NavRoute.TabMyTrades()
            this.hasRoute<NavRoute.TabOfferbookMarket>() -> NavRoute.TabOfferbookMarket
            this.hasRoute<NavRoute.TabMiscItems>() -> NavRoute.TabMiscItems
            else -> null
        }
}
