package network.bisq.mobile.presentation.trade.trade_detail.states.common

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** One presenter behind every step that only waits for the peer: buyer 2b and 3a, seller 2a. */
@OptIn(ExperimentalCoroutinesApi::class)
class TradeWaitingStepPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    private fun createPresenter(tradeId: String = "trade-a"): TradeWaitingStepPresenter {
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        return TradeWaitingStepPresenter(mainPresenter, tradesServiceFacade, tradeId)
    }

    @Test
    fun `shows no trade while its trade is not open`() =
        runTest {
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            assertNull(presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `shows its own trade`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals(tradeA, presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `keeps showing its own trade when another trade is selected`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val tradeB = trade("trade-b")
            openTradeItems.value = listOf(tradeA, tradeB)
            selectedTrade.value = tradeB
            advanceUntilIdle()

            assertEquals(tradeA, presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `follows a new model of its own trade`() =
        runTest {
            openTradeItems.value = listOf(trade("trade-a"))
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val updatedA = trade("trade-a")
            openTradeItems.value = listOf(updatedA)
            advanceUntilIdle()

            assertEquals(updatedA, presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    private fun trade(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
