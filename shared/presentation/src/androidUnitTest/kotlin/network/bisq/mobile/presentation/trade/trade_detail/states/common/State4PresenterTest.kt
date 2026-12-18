package network.bisq.mobile.presentation.trade.trade_detail.states.common

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withTimeout
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeModel
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.service.trades.TradeNotFoundException
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.share.ShareFileService
import network.bisq.mobile.presentation.common.test_utils.FakePayoutAddressPrepRepository
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.common.ui.error.GenericErrorHandler
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class State4PresenterTest : PresentationKoinTestBase() {
    override val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()

    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val tradeReadStateRepository: TradeReadStateRepository = mockk(relaxed = true)
    private val shareFileService: ShareFileService = mockk(relaxed = true)
    private val payoutAddressPrepRepository = FakePayoutAddressPrepRepository()

    override fun beforeStartKoin() {
        super.beforeStartKoin()
        globalUiManager = GlobalUiManager(testDispatcher)
    }

    override fun onKoinReady() {
        GenericErrorHandler.clearGenericError()
    }

    override fun onTearDown() {
        try {
            GenericErrorHandler.clearGenericError()
        } finally {
            super.onTearDown()
        }
    }

    private val openTradeItems = MutableStateFlow<List<TradeItemPresentationModel>>(emptyList())

    /** Builds the step for the trade in [selectedTrade], open from the start; an empty one binds to a trade that is not open. */
    private fun createPresenter(selectedTrade: MutableStateFlow<TradeItemPresentationModel?>): State4Presenter {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        openTradeItems.value = listOfNotNull(selectedTrade.value)
        return State4Presenter(
            mainPresenter,
            tradesServiceFacade,
            tradeReadStateRepository,
            shareFileService,
            payoutAddressPrepRepository,
            tradeId = selectedTrade.value?.tradeId ?: "full-id",
            backgroundDispatcher = testDispatcher,
        )
    }

    @Test
    fun when_its_trade_arrives_then_uiState_has_trade_and_buyer_labels() =
        runTest {
            val trade = tradeForTests("full-id", "shorty", isSeller = false)
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)

            presenter.onViewAttached()
            openTradeItems.value = listOf(trade)

            assertEquals(trade, presenter.uiState.value.trade)
            assertEquals("bisqEasy.tradeCompleted.header.myDirection.buyer".i18n(), presenter.uiState.value.myDirectionLabel)
            assertEquals("bisqEasy.tradeCompleted.header.myOutcome.buyer".i18n(), presenter.uiState.value.myOutcomeLabel)
        }

    /** One presenter serves both roles: the labels come from the trade, not from a role subclass. */
    @Test
    fun a_seller_trade_gets_the_seller_labels() =
        runTest {
            val presenter = createPresenter(MutableStateFlow(tradeForTests("full-id", "shorty", isSeller = true)))

            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals("bisqEasy.tradeCompleted.header.myDirection.seller".i18n(), presenter.uiState.value.myDirectionLabel)
            assertEquals("bisqEasy.tradeCompleted.header.myOutcome.seller".i18n(), presenter.uiState.value.myOutcomeLabel)
        }

    @Test
    fun reaching_state4_marks_the_trades_profile_as_having_completed_a_trade() =
        runTest {
            val trade = tradeForTests("full-id", "shorty")
            every { trade.myUserProfile } returns createMockUserProfile("Alice")
            val presenter = createPresenter(MutableStateFlow(trade))

            presenter.onViewAttached()
            advanceUntilIdle()

            assertTrue(
                payoutAddressPrepRepository.mutableData.value.profilesWithCompletedTrade
                    .isNotEmpty(),
                "state 4 must record the profile as veteran for the first-timer address-step gate",
            )
        }

    @Test
    fun onCloseTradeClick_sets_showCloseTradeDialog_true() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()

            presenter.onAction(State4UiAction.OnCloseTradeClick)

            assertTrue(presenter.uiState.value.showCloseTradeDialog)
        }

    @Test
    fun onDismissCloseTrade_sets_showCloseTradeDialog_false() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            assertTrue(presenter.uiState.value.showCloseTradeDialog)

            presenter.onAction(State4UiAction.OnDismissCloseTrade)

            assertFalse(presenter.uiState.value.showCloseTradeDialog)
        }

    @Test
    fun onConfirmCloseTrade_rapidDoubleTap_triggersCloseTradeOnlyOnce() =
        runTest {
            val trade = tradeForTests("t-guard", "sg1")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade("t-guard") } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)
            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            coVerify(exactly = 1) { tradesServiceFacade.closeTrade("t-guard") }
            assertFalse(presenter.isConfirmCloseTradeEnabled.value)
        }

    @Test
    fun onConfirmCloseTrade_success_clearsReadState_navigatesBack_and_closes_dialog() =
        runTest {
            val trade = tradeForTests("t-ok", "s1")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade("t-ok") } returns Result.success(Unit)

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            coVerify(timeout = 500) { tradesServiceFacade.closeTrade("t-ok") }
            coVerify(timeout = 500) { tradeReadStateRepository.clearId("t-ok") }
            verify(timeout = 500) { navigationManager.navigateBack(any()) }
            assertFalse(presenter.uiState.value.showCloseTradeDialog)
            waitUntil(timeoutMs = 1000) { globalUiManager.showLoadingDialog.value == false }
            assertFalse(globalUiManager.showLoadingDialog.value)
        }

    @Test
    fun onConfirmCloseTrade_success_but_clearReadState_throws_showsError_and_still_navigates() =
        runTest {
            val trade = tradeForTests("t-clear-fail", "s3")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade("t-clear-fail") } returns Result.success(Unit)
            coEvery { tradeReadStateRepository.clearId("t-clear-fail") } throws IllegalStateException("fail-clear")

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            verify(timeout = 500) { navigationManager.navigateBack(any()) }
            assertFalse(presenter.uiState.value.showCloseTradeDialog)
            waitUntil(timeoutMs = 500) {
                GenericErrorHandler.genericErrorMessage.value?.contains("Failed to update read state") == true
            }
            waitUntil(timeoutMs = 1000) { globalUiManager.showLoadingDialog.value == false }
            assertFalse(globalUiManager.showLoadingDialog.value)
        }

    @Test
    fun onConfirmCloseTrade_failure_shows_error_and_closes_dialog() =
        runTest {
            val trade = tradeForTests("t-fail", "s2")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade("t-fail") } returns Result.failure(RuntimeException("boom"))

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            coVerify(timeout = 500) { tradesServiceFacade.closeTrade("t-fail") }
            coVerify(timeout = 300, exactly = 0) { tradeReadStateRepository.clearId(any()) }
            verify(timeout = 300, exactly = 0) { navigationManager.navigateBack(any()) }
            assertFalse(presenter.uiState.value.showCloseTradeDialog)
            waitUntil(timeoutMs = 500) { GenericErrorHandler.genericErrorMessage.value != null }
            assertEquals("boom", GenericErrorHandler.genericErrorMessage.value)
        }

    @Test
    fun onConfirmCloseTrade_trade_not_found_shows_translated_text() =
        runTest {
            val trade = tradeForTests("t-gone", "s3")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade("t-gone") } returns Result.failure(TradeNotFoundException("t-gone"))

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            waitUntil(timeoutMs = 500) { GenericErrorHandler.genericErrorMessage.value != null }
            assertEquals("mobile.openTrades.tradeNotFoundDialog.text".i18n(), GenericErrorHandler.genericErrorMessage.value)
        }

    @Test
    fun onConfirmCloseTrade_when_trade_missing_sets_error_and_closes_dialog() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            assertTrue(presenter.uiState.value.showCloseTradeDialog)

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            coVerify(timeout = 300, exactly = 0) { tradesServiceFacade.closeTrade(any()) }
            assertFalse(presenter.uiState.value.showCloseTradeDialog)
            waitUntil(timeoutMs = 500) { GenericErrorHandler.genericErrorMessage.value != null }
            assertEquals("No trade selected for closure", GenericErrorHandler.genericErrorMessage.value)
        }

    @Test
    fun onExportTradeClick_calls_share_with_csv_file_name() =
        runTest {
            val trade = tradeForTests("t-exp", "short99")
            every { trade.formattedBaseAmount } returns "0.01 BTC"
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            coEvery { shareFileService.shareUtf8TextFile(any(), any(), any()) } returns Result.success(Unit)

            presenter.onAction(State4UiAction.OnExportTradeClick)

            coVerify(timeout = 500) {
                shareFileService.shareUtf8TextFile(any(), "BisqEasy-trade-short99.csv", any())
            }
        }

    @Test
    fun onExportTradeClick_when_trade_missing_shows_error() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()

            presenter.onAction(State4UiAction.OnExportTradeClick)

            coVerify(timeout = 300, exactly = 0) { shareFileService.shareUtf8TextFile(any(), any(), any()) }
            waitUntil(timeoutMs = 500) { GenericErrorHandler.genericErrorMessage.value != null }
            assertEquals("No trade selected for export", GenericErrorHandler.genericErrorMessage.value)
        }

    @Test
    fun onExportTradeClick_when_share_fails_shows_error() =
        runTest {
            val trade = tradeForTests("t-bad-share", "sx")
            val selected = MutableStateFlow<TradeItemPresentationModel?>(trade)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            coEvery { shareFileService.shareUtf8TextFile(any(), any(), any()) } returns
                Result.failure(RuntimeException("share denied"))

            presenter.onAction(State4UiAction.OnExportTradeClick)
            advanceUntilIdle()

            coVerify(exactly = 1) { shareFileService.shareUtf8TextFile(any(), any(), any()) }
            assertEquals("share denied", GenericErrorHandler.genericErrorMessage.value)
        }

    @Test
    fun onViewUnattaching_resets_showCloseTradeDialog() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            assertTrue(presenter.uiState.value.showCloseTradeDialog)

            presenter.onViewUnattaching()

            assertFalse(presenter.uiState.value.showCloseTradeDialog)
        }

    @Test
    fun `confirm close targets the trade on screen when tapped, not the selection at resolution`() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(tradeForTests("t-tapped", "s1"))
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            coEvery { tradesServiceFacade.closeTrade(any()) } returns Result.success(Unit)

            presenter.onAction(State4UiAction.OnConfirmCloseTrade)
            // Before the launched action runs: a deep link or notification switched the selection.
            selected.value = tradeForTests("t-other", "s2")

            coVerify(timeout = 500, exactly = 1) { tradesServiceFacade.closeTrade("t-tapped") }
            coVerify(exactly = 0) { tradesServiceFacade.closeTrade("t-other") }
            // Let the close finish before teardown stops Koin, or its navigateBack fails the next test
            verify(timeout = 500) { navigationManager.navigateBack(any()) }
        }

    @Test
    fun `confirm close targets the attached trade when the selection changed before the tap`() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(tradeForTests("t-attached", "s1"))
            val presenter = createPresenter(selected)
            presenter.onViewAttached()
            coEvery { tradesServiceFacade.closeTrade(any()) } returns Result.success(Unit)

            // Something else selected another trade while this one is on screen.
            selected.value = tradeForTests("t-other", "s2")
            presenter.onAction(State4UiAction.OnCloseTradeClick)
            presenter.onAction(State4UiAction.OnConfirmCloseTrade)

            coVerify(timeout = 500, exactly = 1) { tradesServiceFacade.closeTrade("t-attached") }
            coVerify(exactly = 0) { tradesServiceFacade.closeTrade("t-other") }
            assertEquals(
                "t-attached",
                presenter.uiState.value.trade
                    ?.tradeId,
            )
            verify(timeout = 500) { navigationManager.navigateBack(any()) }
        }

    private fun tradeForTests(
        tradeId: String,
        shortTradeId: String,
        isSeller: Boolean = false,
    ): TradeItemPresentationModel {
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        every { trade.tradeId } returns tradeId
        every { trade.shortTradeId } returns shortTradeId
        every { trade.baseAmount } returns 100_000_000L
        every { trade.quoteAmount } returns 10_000L
        every { trade.quoteCurrencyCode } returns "USD"
        every { trade.paymentMethodCsvDisplayString } returns "SEPA"
        val tm = mockk<BisqEasyTradeModel>(relaxed = true)
        every { trade.bisqEasyTradeModel } returns tm
        every { tm.isSeller } returns isSeller
        every { tm.paymentProof } returns MutableStateFlow(null)
        every { tm.bitcoinPaymentData } returns MutableStateFlow(null)
        return trade
    }

    private suspend fun waitUntil(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        withTimeout(timeoutMs) {
            while (!condition()) {
                delay(10)
            }
        }
    }
}
