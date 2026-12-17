package network.bisq.mobile.presentation.trade.trade_detail

import android.view.Window
import androidx.compose.ui.test.onNodeWithText
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepUiState
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1UiState
import network.bisq.mobile.test.presentation.compose.CaptureHostWindow
import network.bisq.mobile.test.presentation.compose.PresentationKoinComposeTestBase
import network.bisq.mobile.test.presentation.compose.isSecure
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A trade in raw INIT used to render a fully blank step 1 — the "dead box" a user with a stuck
 * trade stares at. This pins the waiting fallback for that branch.
 */
class TradeFlowPaneUiTest : PresentationKoinComposeTestBase() {
    @Test
    fun `raw INIT phase renders the waiting fallback instead of a blank step`() {
        val presenter = mockk<TradeFlowPresenter>(relaxed = true)
        every { presenter.uiState } returns MutableStateFlow(TradeFlowUiState(phase = TradeFlowPresenter.TradePhaseState.INIT))
        every { presenter.presenterForPhase(any()) } returns null

        setTestContent {
            TradeFlowPane(presenter)
        }

        composeTestRule.onNodeWithText("mobile.bisqEasy.openTrades.waitingForTradeData".i18n()).assertExists()
    }

    /**
     * The phase steps are inline in the stepper, so the screenshot protection a phase applies has to
     * follow the phase the trade is in — which the per-phase tests cannot show on their own.
     */
    @Test
    fun `screenshot protection follows the phase the trade is in`() {
        val flowUiState = MutableStateFlow(TradeFlowUiState(phase = TradeFlowPresenter.TradePhaseState.SELLER_STATE1))
        val sellerState1Presenter =
            mockk<SellerState1Presenter>(relaxed = true) {
                every { uiState } returns MutableStateFlow(SellerState1UiState())
                every { isSendPaymentDataEnabled } returns MutableStateFlow(true)
            }
        val sellerState2aPresenter =
            mockk<TradeWaitingStepPresenter>(relaxed = true) {
                every { uiState } returns MutableStateFlow(TradeWaitingStepUiState())
            }
        val presenter = mockk<TradeFlowPresenter>(relaxed = true)
        every { presenter.uiState } returns flowUiState
        every { presenter.presenterForPhase(TradeFlowPresenter.TradePhaseState.SELLER_STATE1) } returns sellerState1Presenter
        every { presenter.presenterForPhase(TradeFlowPresenter.TradePhaseState.SELLER_STATE2A) } returns sellerState2aPresenter

        lateinit var window: Window
        setTestContent {
            CaptureHostWindow { window = it }
            TradeFlowPane(presenter)
        }
        assertTrue(window.isSecure, "the seller's account data entry must be protected")

        flowUiState.value = TradeFlowUiState(phase = TradeFlowPresenter.TradePhaseState.SELLER_STATE2A)
        composeTestRule.waitForIdle()
        assertFalse(window.isSecure, "waiting for the fiat payment shows nothing to protect")

        flowUiState.value = TradeFlowUiState(phase = TradeFlowPresenter.TradePhaseState.SELLER_STATE1)
        composeTestRule.waitForIdle()
        assertTrue(window.isSecure, "returning to the account data entry protects it again")
    }
}
