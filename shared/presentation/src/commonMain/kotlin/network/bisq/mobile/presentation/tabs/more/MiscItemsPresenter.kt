package network.bisq.mobile.presentation.tabs.more

import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.icon_question_mark
import bisqapps.shared.presentation.generated.resources.nav_accounts
import bisqapps.shared.presentation.generated.resources.nav_ignored_users
import bisqapps.shared.presentation.generated.resources.nav_network
import bisqapps.shared.presentation.generated.resources.nav_reputation
import bisqapps.shared.presentation.generated.resources.nav_resources
import bisqapps.shared.presentation.generated.resources.nav_settings
import bisqapps.shared.presentation.generated.resources.nav_shutdown
import bisqapps.shared.presentation.generated.resources.nav_support
import bisqapps.shared.presentation.generated.resources.nav_user
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.i18n.UiString
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator

abstract class MiscItemsPresenter(
    private val communityHubService: CommunityHubService,
    mainPresenter: MainPresenter,
    private val shutdownCoordinator: ShutdownCoordinator,
    private val appVariant: AppVariant,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(MiscItemsUiState())
    val uiState: StateFlow<MiscItemsUiState> = _uiState.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        communityHubService.liveSegments
            .map { liveSegments -> buildSections(showContacts = CommunitySegment.CONTACTS in liveSegments) }
            .onEach { sections -> _uiState.update { it.copy(sections = sections) } }
            .launchIn(presenterScope)
    }

    abstract fun getPaymentAccountNavRoute(): NavRoute

    private fun buildSections(showContacts: Boolean): List<MenuSection> {
        val identityItems =
            listOf(
                MenuItem(
                    label = UiString("mobile.more.userProfile"),
                    icon = Res.drawable.nav_user,
                    route = NavRoute.UserProfile,
                ),
                MenuItem(
                    label = UiString("mobile.settings.ignoredUsers"),
                    icon = Res.drawable.nav_ignored_users,
                    route = NavRoute.IgnoredUsers,
                ),
                MenuItem(
                    label = UiString("mobile.more.reputation"),
                    icon = Res.drawable.nav_reputation,
                    route = NavRoute.Reputation,
                ),
            ) +
                listOfNotNull(
                    MenuItem(
                        label = UiString("mobile.more.myContacts"),
                        // No dedicated contacts glyph in the icon set yet; nav_user is the
                        // closest people-shaped icon (the label disambiguates).
                        icon = Res.drawable.nav_user,
                        route = NavRoute.CommunityHub(initialSegment = CommunitySegment.CONTACTS.name),
                    ).takeIf { showContacts },
                )
        val tradingSetupItems =
            listOf(
                MenuItem(
                    label = UiString("mobile.more.paymentAccounts"),
                    icon = Res.drawable.nav_accounts,
                    route = getPaymentAccountNavRoute(),
                ),
            )
        val helpItems =
            listOf(
                MenuItem(
                    label = UiString("mobile.more.support"),
                    icon = Res.drawable.nav_support,
                    route = NavRoute.Support,
                ),
                MenuItem(
                    label = UiString("mobile.more.faqs"),
                    icon = Res.drawable.icon_question_mark,
                    route = NavRoute.Faqs,
                ),
            )
        val appItems: MutableList<MenuItem> =
            mutableListOf(
                MenuItem(
                    label = UiString("mobile.more.settings"),
                    icon = Res.drawable.nav_settings,
                    route = NavRoute.Settings,
                ),
                MenuItem(
                    label = UiString("mobile.more.resources"),
                    icon = Res.drawable.nav_resources,
                    route = NavRoute.Resources,
                ),
            )
        val appMenuItems = addCustomSettings(appItems).toMutableList()
        appMenuItems.add(
            appMenuItems.size.coerceAtMost(2),
            MenuItem(
                label = UiString("mobile.more.network"),
                icon = Res.drawable.nav_network,
                route = NavRoute.NetworkOverview,
            ),
        )
        // Only Android keeps the app running after it is closed, so only there does it need a way to stop.
        if (!isIOS()) {
            appMenuItems.add(shutdownItem())
        }
        return listOf(
            MenuSection(title = UiString("mobile.more.section.identity"), items = identityItems),
            MenuSection(title = UiString("mobile.more.section.tradingSetup"), items = tradingSetupItems),
            MenuSection(title = UiString("mobile.more.section.help"), items = helpItems),
            MenuSection(title = UiString("mobile.more.section.app"), items = appMenuItems),
        )
    }

    fun onAction(action: MiscItemsUiAction) {
        when (action) {
            is MiscItemsUiAction.OnMenuItemClick -> {
                val route = action.route
                if (route is NavRoute.CommunityHub && route.initialSegment == CommunitySegment.CONTACTS.name) {
                    analyticsService.track(AnalyticsEvent.Contact.OpenedViaMoreMenu)
                }
                navigateTo(route)
            }
            MiscItemsUiAction.OnShutdownClick -> shutdownCoordinator.requestShutdown()
        }
    }

    private fun shutdownItem(): MenuItem =
        MenuItem(
            label = UiString(if (appVariant == AppVariant.NODE) "mobile.more.shutdown.node" else "mobile.more.shutdown.connect"),
            icon = Res.drawable.nav_shutdown,
            action = MiscItemsUiAction.OnShutdownClick,
        )

    abstract fun addCustomSettings(appItems: MutableList<MenuItem>): List<MenuItem>
}
