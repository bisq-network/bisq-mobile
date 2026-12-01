package network.bisq.mobile.presentation.trade.trade_detail

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.mediation.MediationServiceFacade
import network.bisq.mobile.data.service.offers.MediatorNotAvailableException
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.common.ui.error.GenericErrorHandler
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.TradeDetailsHeaderPresenter.TradeCloseType
import network.bisq.mobile.test.mocks.SettingsRepositoryMock
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TradeDetailsHeaderPresenterTest : PresentationKoinTestBase() {
    private var originalLocale: Locale? = null

    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val mediationServiceFacade: MediationServiceFacade = mockk(relaxed = true)
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)
    private val mainPresenter: MainPresenter = mockk(relaxed = true)

    override fun beforeStartKoin() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        super.beforeStartKoin()
        globalUiManager = GlobalUiManager(testDispatcher)
    }

    override fun onKoinReady() {
        GenericErrorHandler.clearGenericError()
        I18nSupport.initialize("en")

        every { mainPresenter.isSmallScreen } returns MutableStateFlow(false)
    }

    override fun onTearDown() {
        try {
            originalLocale?.let { Locale.setDefault(it) }
            GenericErrorHandler.clearGenericError()
        } finally {
            super.onTearDown()
        }
    }

    private fun createPresenter(settingsRepository: SettingsRepositoryMock = SettingsRepositoryMock()): TradeDetailsHeaderPresenter =
        TradeDetailsHeaderPresenter(
            mainPresenter,
            tradesServiceFacade,
            mediationServiceFacade,
            userProfileServiceFacade,
            settingsRepository,
        )

    @Test
    fun `when view attached for seller then direction is sell`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals(DirectionEnum.SELL, presenter.uiState.value.directionEnum)
        }

    @Test
    fun `isAnalyticsEnabled mirrors the persisted opt-in and gates the interrupt-reason chips`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = false)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            val settingsRepository = SettingsRepositoryMock()

            val presenter = createPresenter(settingsRepository)
            presenter.onViewAttached()
            advanceUntilIdle()

            // Default is opted-out — the chips must never show unless proven otherwise.
            assertEquals(false, presenter.uiState.value.isAnalyticsEnabled)

            settingsRepository.setAnalyticsEnabled(true)
            advanceUntilIdle()
            assertEquals(true, presenter.uiState.value.isAnalyticsEnabled)

            settingsRepository.setAnalyticsEnabled(false)
            advanceUntilIdle()
            assertEquals(false, presenter.uiState.value.isAnalyticsEnabled)
        }

    @Test
    fun `when view attached for buyer then direction is buy`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = false)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals(DirectionEnum.BUY, presenter.uiState.value.directionEnum)
        }

    @Test
    fun `when mediation and payment data change then session state reflects them`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.session.isInMediation)
            assertNull(presenter.uiState.value.session.paymentProof)
            assertNull(presenter.uiState.value.session.receiverAddress)

            harness.isInMediationFlow.value = true
            harness.paymentProofFlow.value = "proof-tx"
            harness.bitcoinPaymentDataFlow.value = "bc1qaddr"
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.session.isInMediation)
            assertEquals("proof-tx", presenter.uiState.value.session.paymentProof)
            assertEquals("bc1qaddr", presenter.uiState.value.session.receiverAddress)
        }

    @Test
    fun `when toggle header action then updates show details in session state`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.session.showDetails)
            presenter.onAction(TradeDetailsHeaderUiAction.ToggleHeader)
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.session.showDetails)
        }

    @Test
    fun `when open interruption and mediation confirmation actions then shows dialogs`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.OpenInterruptionConfirmationDialog)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.showInterruptionConfirmationDialog)

            presenter.onAction(TradeDetailsHeaderUiAction.OpenMediationConfirmationDialog)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.showMediationConfirmationDialog)
        }

    @Test
    fun `when interrupt trade in reject state then calls reject trade`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.rejectTrade("tid") } returns Result.success(Unit)

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.REJECT))
            advanceUntilIdle()

            coVerify { tradesServiceFacade.rejectTrade("tid") }
        }

    @Test
    fun `when interrupt trade in cancel state then calls cancel trade`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.cancelTrade("tid") } returns Result.success(Unit)

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            harness.tradeStateFlow.value = BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.CANCEL))
            advanceUntilIdle()

            coVerify { tradesServiceFacade.cancelTrade("tid") }
        }

    @Test
    fun `when interrupt trade in reject state then forwards selected reason to reject trade`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.rejectTrade("tid", any()) } returns Result.success(Unit)

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.REJECT, AnalyticsEvent.Trade.InterruptReason.PRICE_MOVED))
            advanceUntilIdle()

            coVerify { tradesServiceFacade.rejectTrade("tid", AnalyticsEvent.Trade.InterruptReason.PRICE_MOVED) }
            coVerify(exactly = 0) { tradesServiceFacade.cancelTrade(any(), any()) }
        }

    @Test
    fun `when interrupt trade in cancel state then forwards selected reason to cancel trade`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.cancelTrade("tid", any()) } returns Result.success(Unit)

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            harness.tradeStateFlow.value = BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.CANCEL, AnalyticsEvent.Trade.InterruptReason.PRICE_MOVED))
            advanceUntilIdle()

            coVerify { tradesServiceFacade.cancelTrade("tid", AnalyticsEvent.Trade.InterruptReason.PRICE_MOVED) }
            coVerify(exactly = 0) { tradesServiceFacade.rejectTrade(any(), any()) }
        }

    @Test
    fun `interrupt trade targets the trade on screen when tapped, not the selection at resolution`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.rejectTrade(any(), any()) } returns Result.success(Unit)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            val otherModel = createTradeDetailsHeaderTestHarness(isSeller = true).selectedTrade.value!!
            every { otherModel.tradeId } returns "tid-2"

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.REJECT))
            // Before the launched action runs: a deep link or notification switched the selection.
            harness.selectedTrade.value = otherModel
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.rejectTrade("tid", any()) }
            coVerify(exactly = 0) { tradesServiceFacade.rejectTrade("tid-2", any()) }
        }

    @Test
    fun `interrupt trade targets the attached trade when the selection changed before the tap`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { tradesServiceFacade.rejectTrade(any(), any()) } returns Result.success(Unit)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            val otherModel = createTradeDetailsHeaderTestHarness(isSeller = true).selectedTrade.value!!
            every { otherModel.tradeId } returns "tid-2"

            // Something else selected another trade while this one is on screen.
            harness.selectedTrade.value = otherModel
            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.REJECT))
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.rejectTrade("tid", any()) }
            coVerify(exactly = 0) { tradesServiceFacade.rejectTrade("tid-2", any()) }
        }

    @Test
    fun `open mediation reports the attached trade when the selection changed before the tap`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            val attachedModel = harness.selectedTrade.value!!
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { mediationServiceFacade.reportToMediator(any()) } returns Result.success(Unit)
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            val otherModel = createTradeDetailsHeaderTestHarness(isSeller = true).selectedTrade.value!!

            harness.selectedTrade.value = otherModel
            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation)
            advanceUntilIdle()

            coVerify(exactly = 1) { mediationServiceFacade.reportToMediator(attachedModel) }
            coVerify(exactly = 0) { mediationServiceFacade.reportToMediator(otherModel) }
        }

    @Test
    fun `interrupt trade sends nothing and asks again when the close type changed after the dialog was shown`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            // The dialog showed reject, then the trade moved to a cancel phase before the buyer confirmed.
            harness.tradeStateFlow.value = BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION
            advanceUntilIdle()
            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(TradeCloseType.REJECT))
            advanceUntilIdle()

            coVerify(exactly = 0) { tradesServiceFacade.rejectTrade(any(), any()) }
            coVerify(exactly = 0) { tradesServiceFacade.cancelTrade(any(), any()) }
            assertTrue(presenter.uiState.value.showInterruptionConfirmationDialog)
        }

    @Test
    fun `when open mediation and mediator not available then sets no mediator error`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { mediationServiceFacade.reportToMediator(any()) } returns
                Result.failure(MediatorNotAvailableException())

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation)
            advanceUntilIdle()

            assertEquals(
                "mobile.takeOffer.noMediatorAvailable.warning".i18n(),
                presenter.uiState.value.mediationError,
            )
        }

    @Test
    fun `when open mediation fails then sets mediation failed error`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { mediationServiceFacade.reportToMediator(any()) } returns
                Result.failure(RuntimeException("x"))

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation)
            advanceUntilIdle()

            assertEquals(
                "mobile.bisqEasy.tradeState.mediationFailed".i18n(),
                presenter.uiState.value.mediationError,
            )
        }

    @Test
    fun `when open mediation with null selected trade then sets mediation failed error`() =
        runTest {
            val selected = MutableStateFlow<TradeItemPresentationModel?>(null)
            every { tradesServiceFacade.selectedTrade } returns selected

            val presenter = createPresenter()
            // Avoid require(selected != null) — only exercise onOpenMediation without attach
            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation)

            assertEquals(
                "mobile.bisqEasy.tradeState.mediationFailed".i18n(),
                presenter.uiState.value.mediationError,
            )
        }

    @Test
    fun `when trade completed date is set then session state shows formatted trade duration`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            assertEquals("", presenter.uiState.value.session.formattedTradeDuration)

            val takeOfferDate = 1_000_000L
            val completedAt = takeOfferDate + 90_000L
            harness.tradeCompletedDateFlow.value = completedAt
            advanceUntilIdle()

            assertEquals("1 min, 30 sec", presenter.uiState.value.session.formattedTradeDuration)
        }

    @Test
    fun `the header keeps showing the trade it attached with when the selection changes`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            harness.paymentProofFlow.value = "proof-A"
            harness.tradeCompletedDateFlow.value = 1_000_000L + 90_000L
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()
            assertEquals("1 min, 30 sec", presenter.uiState.value.session.formattedTradeDuration)
            val shown = presenter.uiState.value.trade
            assertNotNull(shown)
            val other = createTradeDetailsHeaderTestHarness(isSeller = false)
            other.paymentProofFlow.value = "proof-B"
            every { other.selectedTrade.value!!.shortTradeId } returns "other"

            // What the header shows is what its reject, cancel and mediation act on.
            harness.selectedTrade.value = other.selectedTrade.value
            advanceUntilIdle()
            assertEquals(shown, presenter.uiState.value.trade)
            assertEquals("proof-A", presenter.uiState.value.session.paymentProof)
            assertEquals("1 min, 30 sec", presenter.uiState.value.session.formattedTradeDuration)

            // Clearing the selection does not clear the header either; detaching does.
            harness.selectedTrade.value = null
            advanceUntilIdle()
            assertEquals(shown, presenter.uiState.value.trade)
            assertEquals("1 min, 30 sec", presenter.uiState.value.session.formattedTradeDuration)
        }

    @Test
    fun `when view unattaching then resets presenter state`() =
        runTest {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = true)
            every { tradesServiceFacade.selectedTrade } returns harness.selectedTrade
            coEvery { mediationServiceFacade.reportToMediator(any()) } returns
                Result.failure(RuntimeException("x"))

            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(TradeDetailsHeaderUiAction.OpenInterruptionConfirmationDialog)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.showInterruptionConfirmationDialog)

            presenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation)
            advanceUntilIdle()
            assertTrue(
                presenter.uiState.value.mediationError
                    .isNotEmpty(),
            )

            presenter.onAction(TradeDetailsHeaderUiAction.ToggleHeader)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.session.showDetails)

            presenter.onViewUnattaching()
            advanceUntilIdle()

            assertNull(presenter.uiState.value.trade)
            assertEquals(TradeDetailsHeaderSessionUiState(), presenter.uiState.value.session)
            assertFalse(presenter.uiState.value.showInterruptionConfirmationDialog)
            assertFalse(presenter.uiState.value.showMediationConfirmationDialog)
            assertEquals("", presenter.uiState.value.mediationError)
            assertFalse(presenter.uiState.value.session.showDetails)
        }
}
