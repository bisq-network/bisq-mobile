package network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BuyerStateLightning3bPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(tradeWithId("trade-1"))
    private val openTradeItems = MutableStateFlow(listOf(tradeWithId("trade-1")))

    override fun onKoinReady() {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
    }

    @Test
    fun `rapid double-tap on onCompleteTrade triggers btcConfirmed only once`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed("trade-1") } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }

            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.btcConfirmed("trade-1") }
            assertFalse(presenter.isCompleteTradeEnabled.value)
        }

    @Test
    fun `complete trade failure re-enables guard`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed("trade-1") } returns
                Result.failure(RuntimeException("failed"))

            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            advanceUntilIdle()

            assertTrue(presenter.isCompleteTradeEnabled.value)
        }

    @Test
    fun `complete trade exception re-enables guard`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed("trade-1") } throws RuntimeException("failed")

            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            advanceUntilIdle()

            assertTrue(presenter.isCompleteTradeEnabled.value)
        }

    @Test
    fun `a send cancelled by a detach re-enables the button`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed("trade-1") } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }
            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            runCurrent()

            presenter.onViewUnattaching()
            advanceUntilIdle()

            assertTrue(presenter.isCompleteTradeEnabled.value)
        }

    @Test
    fun `complete trade targets the trade on screen when tapped, not the selection at resolution`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed(any()) } returns Result.success(Unit)

            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            // Before the launched action runs: a deep link or notification switched the selection.
            selectedTrade.value = tradeWithId("trade-2")
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.btcConfirmed("trade-1") }
            coVerify(exactly = 0) { tradesServiceFacade.btcConfirmed("trade-2") }
        }

    @Test
    fun `complete trade acts on the trade the step shows when the selection moved on first`() =
        runTest {
            val presenter = BuyerStateLightning3bPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            coEvery { tradesServiceFacade.btcConfirmed(any()) } returns Result.success(Unit)
            // The selection moved on before the step's view caught up: the step still shows trade-1.
            selectedTrade.value = tradeWithId("trade-2")

            presenter.onAction(BuyerStateLightning3bUiAction.OnCompleteTrade)
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.btcConfirmed("trade-1") }
            coVerify(exactly = 0) { tradesServiceFacade.btcConfirmed("trade-2") }
        }

    private fun tradeWithId(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
