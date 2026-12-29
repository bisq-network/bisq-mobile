package network.bisq.mobile.presentation.shutdown

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.push_notification.PushNotificationServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShutdownDialogPresenterTest : PresentationKoinTestBase() {
    private lateinit var mainPresenter: MainPresenter
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
    private lateinit var coordinator: ShutdownCoordinator

    override fun onKoinReady() {
        mainPresenter = mockk(relaxed = true)
        val tradesServiceFacade = mockk<TradesServiceFacade>(relaxed = true)
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        val pushNotificationServiceFacade = mockk<PushNotificationServiceFacade>(relaxed = true)
        every { pushNotificationServiceFacade.isPushNotificationsEnabled } returns MutableStateFlow(false)
        every { pushNotificationServiceFacade.isDeviceRegistered } returns MutableStateFlow(false)
        coordinator = ShutdownCoordinator(tradesServiceFacade, pushNotificationServiceFacade)
    }

    private fun activeTrade(): TradeItemPresentationModel =
        mockk(relaxed = true) {
            every { bisqEasyTradeModel.tradeState } returns MutableStateFlow(BisqEasyTradeStateEnum.INIT)
        }

    private fun TestScope.createAttachedPresenter(appVariant: AppVariant = AppVariant.NODE): ShutdownDialogPresenter =
        ShutdownDialogPresenter(mainPresenter, coordinator, appVariant).also {
            it.onViewAttached()
            advanceUntilIdle()
        }

    @Test
    fun `when nothing was requested then no dialog is shown`() =
        runTest {
            val presenter = createAttachedPresenter()

            assertNull(presenter.uiState.value.activeTradeCountToConfirm)
            assertEquals(false, presenter.uiState.value.isShuttingDown)
        }

    @Test
    fun `when confirmation is requested then the dialog shows the active trade count and app variant`() =
        runTest {
            openTradeItems.value = listOf(activeTrade(), activeTrade(), activeTrade())
            val presenter = createAttachedPresenter(AppVariant.CONNECT)

            coordinator.requestShutdown()
            advanceUntilIdle()

            assertEquals(3, presenter.uiState.value.activeTradeCountToConfirm)
            assertEquals(AppVariant.CONNECT, presenter.uiState.value.appVariant)
            verify(exactly = 0) { mainPresenter.onTerminateApp() }
        }

    @Test
    fun `when shutdown is clicked then the app terminates`() =
        runTest {
            openTradeItems.value = listOf(activeTrade())
            val presenter = createAttachedPresenter()
            coordinator.requestShutdown()
            advanceUntilIdle()

            presenter.onAction(ShutdownDialogUiAction.OnShutdownClick)
            advanceUntilIdle()

            assertNull(presenter.uiState.value.activeTradeCountToConfirm)
            assertTrue(presenter.uiState.value.isShuttingDown)
            verify(exactly = 1) { mainPresenter.onTerminateApp() }
        }

    @Test
    fun `when keep running is clicked then the dialog closes and the app keeps running`() =
        runTest {
            openTradeItems.value = listOf(activeTrade())
            val presenter = createAttachedPresenter()
            coordinator.requestShutdown()
            advanceUntilIdle()

            presenter.onAction(ShutdownDialogUiAction.OnKeepRunningClick)
            advanceUntilIdle()

            assertNull(presenter.uiState.value.activeTradeCountToConfirm)
            assertEquals(false, presenter.uiState.value.isShuttingDown)
            verify(exactly = 0) { mainPresenter.onTerminateApp() }
        }

    @Test
    fun `when shutdown is requested without active trades then the app terminates once`() =
        runTest {
            val presenter = createAttachedPresenter()

            coordinator.requestShutdown()
            advanceUntilIdle()
            coordinator.requestShutdown()
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.isShuttingDown)
            verify(exactly = 1) { mainPresenter.onTerminateApp() }
        }
}
