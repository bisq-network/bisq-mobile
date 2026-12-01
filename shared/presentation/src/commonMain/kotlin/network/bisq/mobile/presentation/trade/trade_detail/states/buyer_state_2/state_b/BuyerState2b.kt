@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_b

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_fiat_payment_confirmation
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStep
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepUiState

@Composable
fun BuyerState2b(
    presenter: TradeWaitingStepPresenter,
) {
    RememberPresenterLifecycle(presenter)
    val uiState by presenter.uiState.collectAsState()
    BuyerState2bContent(uiState = uiState)
}

/** The buyer has sent the fiat payment and waits for the seller to confirm receiving it. */
@Composable
fun BuyerState2bContent(
    uiState: TradeWaitingStepUiState,
) {
    val trade = uiState.trade ?: return
    val paymentMethod = trade.bisqEasyTradeModel.contract.baseSidePaymentMethodSpec.paymentMethod
    // Bitcoin address / Lightning invoice
    val bitcoinPaymentData = "bisqEasy.tradeState.bitcoinPaymentData.$paymentMethod".i18n()
    TradeWaitingStep(
        image = Res.drawable.trade_fiat_payment_confirmation,
        headline = "bisqEasy.tradeState.info.buyer.phase2b.headline".i18n(trade.quoteCurrencyCode),
        info = "bisqEasy.tradeState.info.buyer.phase2b.info".i18n(trade.quoteAmountWithCode, bitcoinPaymentData),
    )
}
