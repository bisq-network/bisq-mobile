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
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    private fun createPresenter(): TradeWaitingStepPresenter {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        return TradeWaitingStepPresenter(mainPresenter, tradesServiceFacade)
    }

    @Test
    fun `shows no trade until one is selected`() =
        runTest {
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            assertNull(presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `shows the selected trade`() =
        runTest {
            val trade = trade("trade-1")
            selectedTrade.value = trade
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals(trade, presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    @Test
    fun `follows selection changes after the view is attached`() =
        runTest {
            val tradeA = trade("trade-a")
            val tradeB = trade("trade-b")
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            selectedTrade.value = tradeA
            advanceUntilIdle()
            assertEquals(tradeA, presenter.uiState.value.trade)

            selectedTrade.value = tradeB
            advanceUntilIdle()
            assertEquals(tradeB, presenter.uiState.value.trade)

            selectedTrade.value = null
            advanceUntilIdle()
            assertNull(presenter.uiState.value.trade)
            presenter.onViewUnattaching()
        }

    private fun trade(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
