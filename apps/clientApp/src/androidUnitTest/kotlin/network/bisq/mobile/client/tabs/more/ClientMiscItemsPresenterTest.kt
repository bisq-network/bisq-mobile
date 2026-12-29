package network.bisq.mobile.client.tabs.more

import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.client.common.presentation.navigation.ClientNavRoute
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.client.shared.BuildConfig
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator
import network.bisq.mobile.test.fixtures.testCommunityHubService
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ClientMiscItemsPresenterTest : ClientKoinIntegrationTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)

    private fun createPresenter() = ClientMiscItemsPresenter(testCommunityHubService(), mainPresenter, mockk<ShutdownCoordinator>(relaxed = true), AppVariant.CONNECT)

    @Test
    fun `the app section lists settings, trusted node, network and resources in that order`() =
        runTest {
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val appRoutes =
                presenter.uiState.value.sections
                    .first { it.title.key == "mobile.more.section.app" }
                    .items
                    .map { it.route }
            assertEquals(
                listOf(NavRoute.Settings, ClientNavRoute.TrustedNodeSetupSettings, NavRoute.NetworkOverview, NavRoute.Resources, null),
                appRoutes,
            )
            presenter.onViewUnattaching()
        }

    @Test
    fun `the payment accounts route follows the MuSig build flag`() {
        val expected = if (BuildConfig.MU_SIG_ENABLED) ClientNavRoute.PaymentAccountsMusig else NavRoute.PaymentAccounts

        assertEquals(expected, createPresenter().getPaymentAccountNavRoute())
    }
}
