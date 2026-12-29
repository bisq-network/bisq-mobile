package network.bisq.mobile.presentation.shutdown

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals

class ShutdownCoordinatorTest : PresentationKoinTestBase() {
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())

    private fun createCoordinator(): ShutdownCoordinator {
        val tradesServiceFacade = mockk<TradesServiceFacade>(relaxed = true)
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        return ShutdownCoordinator(tradesServiceFacade)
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
