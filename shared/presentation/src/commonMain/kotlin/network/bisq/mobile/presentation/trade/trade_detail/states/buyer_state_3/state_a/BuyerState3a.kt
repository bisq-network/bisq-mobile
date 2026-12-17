@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_a

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_bitcoin_payment
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStep
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepUiState

@Composable
fun BuyerState3a(
    presenter: TradeWaitingStepPresenter,
) {
    RememberPresenterLifecycle(presenter)
    val uiState by presenter.uiState.collectAsState()
    BuyerState3aContent(uiState = uiState)
}

/** The seller confirmed receiving the fiat payment; the buyer waits for the Bitcoin settlement. */
@Composable
fun BuyerState3aContent(
    uiState: TradeWaitingStepUiState,
) {
    val trade = uiState.trade ?: return
    val paymentMethod = trade.bisqEasyTradeModel.contract.baseSidePaymentMethodSpec.paymentMethod
    // Bitcoin address / Lightning invoice
    val bitcoinPaymentData = "bisqEasy.tradeState.bitcoinPaymentData.$paymentMethod".i18n()
    TradeWaitingStep(
        image = Res.drawable.trade_bitcoin_payment,
        headline = "bisqEasy.tradeState.info.buyer.phase3a.headline".i18n(trade.quoteCurrencyCode),
        info = "bisqEasy.tradeState.info.buyer.phase3a.info".i18n(bitcoinPaymentData),
    )
}
