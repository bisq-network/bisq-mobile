@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle

@Composable
fun SellerState2b(
    presenter: SellerState2bPresenter,
) {
    RememberPresenterLifecycle(presenter)

    val uiState by presenter.uiState.collectAsState()
    val isConfirmFiatReceiptEnabled by presenter.isConfirmFiatReceiptEnabled.collectAsState()
    SellerState2bContent(
        uiState = uiState,
        isConfirmFiatReceiptEnabled = isConfirmFiatReceiptEnabled,
        onAction = presenter::onAction,
    )
}

@Composable
fun SellerState2bContent(
    uiState: SellerState2bUiState,
    isConfirmFiatReceiptEnabled: Boolean,
    onAction: (SellerState2bUiAction) -> Unit,
) {
    val trade = uiState.trade ?: return
    val shortId = trade.shortTradeId
    val quoteAmountWithCode = trade.quoteAmountWithCode

    Column {
        BisqGap.V1()
        BisqGap.VHalf()
        // Check if you have received {0} with reason for payment ''{1}''
        BisqText.H5Light("bisqEasy.tradeState.info.seller.phase2b.headline".i18n(quoteAmountWithCode, shortId))

        BisqGap.V1()
        BisqText.BaseLightGrey(
            // Visit your bank account or payment provider app to confirm receipt of the buyer's payment.
            "bisqEasy.tradeState.info.seller.phase2b.info".i18n(quoteAmountWithCode),
        )

        BisqGap.V1()
        BisqButton(
            // Confirm receipt of {0}
            text = "bisqEasy.tradeState.info.seller.phase2b.fiatReceivedButton".i18n(quoteAmountWithCode),
            onClick = { onAction(SellerState2bUiAction.OnConfirmFiatReceipt) },
            disabled = !isConfirmFiatReceiptEnabled,
        )
    }
}
