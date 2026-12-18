package network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.explorer.ExplorerResult
import network.bisq.mobile.data.service.explorer.ExplorerServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.MainChain3bUiAction
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertNotNull

@OptIn(ExperimentalCoroutinesApi::class)
class BuyerStateMainChain3bPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val explorerServiceFacade: ExplorerServiceFacade = mockk(relaxed = true)

    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    // Empty, as when the trade screen builds its presenters before the open trades have synced.
    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())

    override fun onKoinReady() {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        coEvery { explorerServiceFacade.getSelectedBlockExplorer() } returns Result.success("mempool")
    }

    private fun createPresenter() = BuyerStateMainChain3bPresenter(mainPresenter, tradesServiceFacade, explorerServiceFacade, "trade-1")

    @Test
    fun `complete trade targets its own trade, not a later selection`() =
        runTest {
            val presenter = createPresenter()
            coEvery { tradesServiceFacade.btcConfirmed(any()) } returns Result.success(Unit)
            val trade1 = tradeWithId("trade-1")
            openTradeItems.value = listOf(trade1)
            presenter.onViewAttached()

            presenter.onAction(MainChain3bUiAction.OnCompleteTrade)
            // Before the launched action runs: a deep link or notification opened and selected another trade.
            val trade2 = tradeWithId("trade-2")
            openTradeItems.value = listOf(trade1, trade2)
            selectedTrade.value = trade2
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.btcConfirmed("trade-1") }
            coVerify(exactly = 0) { tradesServiceFacade.btcConfirmed("trade-2") }
        }

    @Test
    fun `the tx is looked up when the trade arrives after the presenter attached`() =
        runTest {
            // A failed lookup: a pending one would poll again every 20 s under advanceUntilIdle.
            coEvery { explorerServiceFacade.requestTx(any(), any()) } returns ExplorerResult(error = "e" to "m")
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            openTradeItems.value = listOf(tradeWithTx("trade-1", "txid", "address", 1000))
            advanceUntilIdle()

            coVerify(exactly = 1) { explorerServiceFacade.requestTx("txid", "address") }
            presenter.onViewUnattaching()
        }

    @Test
    fun `another open trade's tx is never looked up`() =
        runTest {
            coEvery { explorerServiceFacade.requestTx(any(), any()) } returns ExplorerResult(error = "e" to "m")
            val trade2 = tradeWithTx("trade-2", "tx2", "a2", 1000)
            openTradeItems.value = listOf(trade2)
            selectedTrade.value = trade2
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            coVerify(exactly = 0) { explorerServiceFacade.requestTx(any(), any()) }
            presenter.onViewUnattaching()
        }

    @Test
    fun `a tx amount that differs from the trade amount reports it`() =
        runTest {
            coEvery { explorerServiceFacade.requestTx("tx1", "a1") } returns
                ExplorerResult(isConfirmed = true, outputValues = listOf(999L), error = null)
            openTradeItems.value = listOf(tradeWithTx("trade-1", "tx1", "a1", 1000))
            val presenter = createPresenter()

            presenter.onViewAttached()
            advanceUntilIdle()

            assertNotNull(presenter.uiState.value.errorMessage)
        }

    @Test
    fun `completing with a tx amount that differs from the trade amount asks first`() =
        runTest {
            coEvery { explorerServiceFacade.requestTx("tx1", "a1") } returns
                ExplorerResult(isConfirmed = true, outputValues = listOf(999L), error = null)
            openTradeItems.value = listOf(tradeWithTx("trade-1", "tx1", "a1", 1000))
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(MainChain3bUiAction.OnCtaClick)
            advanceUntilIdle()

            assertNotNull(presenter.uiState.value.amountNotMatchingDialogText)
            coVerify(exactly = 0) { tradesServiceFacade.btcConfirmed(any()) }
        }

    @Test
    fun `the mempool re-poll looks up its own trade after another trade is selected`() =
        runTest {
            // In the mempool, so it polls once; confirmed on the poll, so it stops.
            coEvery { explorerServiceFacade.requestTx(any(), any()) } returnsMany
                listOf(
                    ExplorerResult(isConfirmed = false, outputValues = listOf(1000L), error = null),
                    ExplorerResult(isConfirmed = true, outputValues = listOf(1000L), error = null),
                )
            val trade1 = tradeWithTx("trade-1", "tx1", "a1", 1000)
            openTradeItems.value = listOf(trade1)
            val presenter = createPresenter()
            presenter.onViewAttached()
            runCurrent()

            val trade2 = tradeWithTx("trade-2", "tx2", "a2", 1000)
            openTradeItems.value = listOf(trade1, trade2)
            selectedTrade.value = trade2
            advanceTimeBy(20_001)
            runCurrent()

            coVerify(exactly = 2) { explorerServiceFacade.requestTx("tx1", "a1") }
            coVerify(exactly = 0) { explorerServiceFacade.requestTx("tx2", any()) }
            presenter.onViewUnattaching()
        }

    private fun tradeWithId(id: String): TradeItemPresentationModel =
        mockk(relaxed = true) {
            every { tradeId } returns id
            // No tx yet, so attaching looks nothing up.
            every { bisqEasyTradeModel.paymentProof } returns MutableStateFlow<String?>(null)
            every { bisqEasyTradeModel.bitcoinPaymentData } returns MutableStateFlow<String?>(null)
        }

    private fun tradeWithTx(
        id: String,
        txId: String,
        address: String,
        amount: Long,
    ): TradeItemPresentationModel =
        tradeWithId(id).apply {
            every { bisqEasyTradeModel.paymentProof } returns MutableStateFlow<String?>(txId)
            every { bisqEasyTradeModel.bitcoinPaymentData } returns MutableStateFlow<String?>(address)
            every { bisqEasyTradeModel.contract.baseSideAmount } returns amount
        }
}
