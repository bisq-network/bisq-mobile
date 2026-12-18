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
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The one rule every trade step follows for its trade: the open trade of the id it was built for, never
 * another trade and never the shared selection.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TradeStepPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    private class TestStepPresenter(
        mainPresenter: MainPresenter,
        tradesServiceFacade: TradesServiceFacade,
        tradeId: String,
    ) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
        val shownTrade: TradeItemPresentationModel? get() = trade.value
    }

    private fun createPresenter(): TestStepPresenter {
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        return TestStepPresenter(mainPresenter, tradesServiceFacade, "trade-a")
    }

    @Test
    fun `starts with the open trade of its id before the view attaches`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(trade("trade-b"), tradeA)

            val presenter = createPresenter()

            assertSame(tradeA, presenter.shownTrade)
        }

    @Test
    fun `takes its trade once it arrives after the view attaches`() =
        runTest {
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            assertNull(presenter.shownTrade)

            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            advanceUntilIdle()

            assertSame(tradeA, presenter.shownTrade)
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

            assertSame(updatedA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `ignores other trades and the shared selection`() =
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

            assertSame(tradeA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `keeps its last trade after the trade leaves the open trades`() =
        runTest {
            val tradeA = trade("trade-a")
            openTradeItems.value = listOf(tradeA)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            openTradeItems.value = emptyList()
            advanceUntilIdle()

            assertSame(tradeA, presenter.shownTrade)
            presenter.onViewUnattaching()
        }

    private fun trade(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
