@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_a

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_fiat_payment
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStep
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepUiState

@Composable
fun SellerState2a(
    presenter: TradeWaitingStepPresenter,
) {
    RememberPresenterLifecycle(presenter)
    val uiState by presenter.uiState.collectAsState()
    SellerState2aContent(uiState = uiState)
}

/** The seller sent the account data and waits for the buyer's fiat payment. */
@Composable
fun SellerState2aContent(
    uiState: TradeWaitingStepUiState,
) {
    val trade = uiState.trade ?: return
    TradeWaitingStep(
        image = Res.drawable.trade_fiat_payment,
        headline = "bisqEasy.tradeState.info.seller.phase2a.waitForPayment.headline".i18n(trade.quoteCurrencyCode),
        info = "bisqEasy.tradeState.info.seller.phase2a.waitForPayment.info".i18n(trade.quoteAmountWithCode),
    )
}
