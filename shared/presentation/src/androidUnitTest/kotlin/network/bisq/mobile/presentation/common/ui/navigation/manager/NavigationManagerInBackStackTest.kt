package network.bisq.mobile.presentation.common.ui.navigation.manager

import android.app.Application
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.common.ui.navigation.graph.addCommonAppRoutes
import network.bisq.mobile.test.coroutines.TestCoroutineJobsManager
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [NavigationManager.isInBackStack] against a REAL back stack (the production graph via
 * [addCommonAppRoutes]): a screen reachable from several places, like the user profile from the top
 * bar avatar, uses it to return to the open copy instead of stacking another one.
 * Robolectric because [NavHostController] takes a `Context` on Android; the graph's content
 * lambdas are never invoked, so no Koin and no composition.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NavigationManagerInBackStackTest {
    private val testDispatcher = StandardTestDispatcher()

    private fun realNavController(): NavHostController {
        val context: Application = ApplicationProvider.getApplicationContext()
        val navController = NavHostController(context)
        navController.navigatorProvider.addNavigator(ComposeNavigator())
        navController.graph =
            navController.createGraph(startDestination = NavRoute.Support) {
                addCommonAppRoutes { true }
            }
        return navController
    }

    private fun managerWith(navController: NavHostController): NavigationManagerImpl = NavigationManagerImpl(TestCoroutineJobsManager(testDispatcher)).also { it.setRootNavController(navController) }

    @Test
    fun `an entry deeper in the back stack is found`() =
        runTest(testDispatcher) {
            val navController = realNavController()
            navController.navigate(NavRoute.UserProfile)
            navController.navigate(NavRoute.Settings)
            navController.navigate(NavRoute.PaymentAccounts)
            val manager = managerWith(navController)
            advanceUntilIdle()

            assertTrue(manager.isInBackStack(NavRoute.UserProfile))
        }

    @Test
    fun `the current entry is found`() =
        runTest(testDispatcher) {
            val navController = realNavController()
            navController.navigate(NavRoute.UserProfile)
            val manager = managerWith(navController)
            advanceUntilIdle()

            assertTrue(manager.isInBackStack(NavRoute.UserProfile))
        }

    @Test
    fun `a route not in the back stack is not found`() =
        runTest(testDispatcher) {
            val navController = realNavController()
            navController.navigate(NavRoute.Settings)
            val manager = managerWith(navController)
            advanceUntilIdle()

            assertFalse(manager.isInBackStack(NavRoute.UserProfile))
        }

    @Test
    fun `the same route type with other arguments is not found`() =
        runTest(testDispatcher) {
            val navController = realNavController()
            navController.navigate(NavRoute.PeerProfile("peer-1"))
            navController.navigate(NavRoute.Settings)
            val manager = managerWith(navController)
            advanceUntilIdle()

            assertTrue(manager.isInBackStack(NavRoute.PeerProfile("peer-1")))
            assertFalse(manager.isInBackStack(NavRoute.PeerProfile("peer-2")))
        }

    @Test
    fun `no controller answers false`() =
        runTest(testDispatcher) {
            val manager = NavigationManagerImpl(TestCoroutineJobsManager(testDispatcher))

            assertFalse(manager.isInBackStack(NavRoute.UserProfile))
        }
}
