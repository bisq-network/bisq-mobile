package network.bisq.mobile.presentation.shutdown

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.push_notification.PushNotificationServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals

class ShutdownCoordinatorTest : PresentationKoinTestBase() {
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
    private val pushEnabled = MutableStateFlow(false)
    private val deviceRegistered = MutableStateFlow(false)
    private val openTradesSynced = MutableStateFlow(true)

    private fun createCoordinator(): ShutdownCoordinator {
        val tradesServiceFacade = mockk<TradesServiceFacade>(relaxed = true)
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        every { tradesServiceFacade.openTradesSynced } returns openTradesSynced
        val pushNotificationServiceFacade = mockk<PushNotificationServiceFacade>(relaxed = true)
        every { pushNotificationServiceFacade.isPushNotificationsEnabled } returns pushEnabled
        every { pushNotificationServiceFacade.isDeviceRegistered } returns deviceRegistered
        return ShutdownCoordinator(tradesServiceFacade, pushNotificationServiceFacade)
    }

    /** Until the open trades have arrived an empty list says nothing, so the app can't know there is nothing to lose. */
    @Test
    fun `when the open trades have not loaded yet then confirmation is requested without a count`() {
        openTradesSynced.value = false
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = null), coordinator.state.value)
    }

    @Test
    fun `when the open trades have not loaded yet but alerts survive the shutdown then no confirmation is needed`() {
        openTradesSynced.value = false
        pushEnabled.value = true
        deviceRegistered.value = true
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when relayed push is on and the device is registered then active trades need no confirmation`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        pushEnabled.value = true
        deviceRegistered.value = true
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when relayed push is on but the device is not registered then active trades still need confirmation`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        pushEnabled.value = true
        deviceRegistered.value = false
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = 1), coordinator.state.value)
    }

    @Test
    fun `when the device is registered but relayed push is off then active trades still need confirmation`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        pushEnabled.value = false
        deviceRegistered.value = true
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = 1), coordinator.state.value)
    }

    private fun trade(state: BisqEasyTradeStateEnum): TradeItemPresentationModel =
        mockk(relaxed = true) {
            every { bisqEasyTradeModel.tradeState } returns MutableStateFlow(state)
        }

    @Test
    fun `when there are no open trades then shutdown starts without confirmation`() {
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when there are active trades then confirmation is requested with their count`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT), trade(BisqEasyTradeStateEnum.INIT))
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = 2), coordinator.state.value)
    }

    @Test
    fun `when open trades have all ended then shutdown starts without confirmation`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.BTC_CONFIRMED), trade(BisqEasyTradeStateEnum.PEER_REJECTED))
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when only some open trades have ended then only active ones are counted`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT), trade(BisqEasyTradeStateEnum.CANCELLED))
        val coordinator = createCoordinator()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = 1), coordinator.state.value)
    }

    @Test
    fun `when confirmation is confirmed then shutdown starts`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        val coordinator = createCoordinator()
        coordinator.requestShutdown()

        coordinator.confirm()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when confirmation is dismissed then the app keeps running`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        val coordinator = createCoordinator()
        coordinator.requestShutdown()

        coordinator.dismiss()

        assertEquals(ShutdownState.Idle, coordinator.state.value)
    }

    @Test
    fun `when shutdown is already running then a new request does not change it`() {
        val coordinator = createCoordinator()
        coordinator.requestShutdown()
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))

        coordinator.requestShutdown()
        coordinator.dismiss()

        assertEquals(ShutdownState.ShuttingDown, coordinator.state.value)
    }

    @Test
    fun `when confirmation is pending then a new request keeps the original count`() {
        openTradeItems.value = listOf(trade(BisqEasyTradeStateEnum.INIT))
        val coordinator = createCoordinator()
        coordinator.requestShutdown()
        openTradeItems.value = emptyList()

        coordinator.requestShutdown()

        assertEquals(ShutdownState.ConfirmationRequested(activeTradeCount = 1), coordinator.state.value)
    }

    @Test
    fun `when nothing was requested then confirm and dismiss do nothing`() {
        val coordinator = createCoordinator()

        coordinator.confirm()
        coordinator.dismiss()

        assertEquals(ShutdownState.Idle, coordinator.state.value)
    }
}
