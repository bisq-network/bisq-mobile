@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_bitcoin_confirmation
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButtonType
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.CircularLoadingImage
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.CheckCircleIcon
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle

@Composable
fun SellerStateLightning3b(
    presenter: SellerStateLightning3bPresenter,
) {
    RememberPresenterLifecycle(presenter)

    val uiState by presenter.uiState.collectAsState()
    val isSkipWaitingEnabled by presenter.isSkipWaitingEnabled.collectAsState()
    SellerStateLightning3bContent(
        uiState = uiState,
        isSkipWaitingEnabled = isSkipWaitingEnabled,
        onAction = presenter::onAction,
    )
}

@Composable
fun SellerStateLightning3bContent(
    uiState: SellerStateLightning3bUiState,
    isSkipWaitingEnabled: Boolean,
    onAction: (SellerStateLightning3bUiAction) -> Unit,
) {
    if (uiState.buyerHasConfirmedBitcoinReceipt) {
        SellerStateLightning3bPaymentConfirmed(onAction, isSkipWaitingEnabled)
    } else {
        SellerStateLightning3bWaitingForPayment(onAction, isSkipWaitingEnabled)
    }
}

@Composable
private fun SellerStateLightning3bWaitingForPayment(
    onAction: (SellerStateLightning3bUiAction) -> Unit,
    isSkipWaitingEnabled: Boolean,
) {
    Column {
        BisqGap.V1()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularLoadingImage(
                image = Res.drawable.trade_bitcoin_confirmation,
                isLoading = true,
            )
            // Wait for buyer confirming Bitcoin receipt
            BisqText.H5Light("bisqEasy.tradeState.info.seller.phase3b.headline.ln".i18n())
        }

        Column {
            BisqGap.V1()
            BisqText.BaseLightGrey(
                // Transfers via the Lightning Network are usually near-instant and reliable....
                "bisqEasy.tradeState.info.seller.phase3b.info.ln".i18n(),
            )

            BisqGap.V1()
            BisqButton(
                // Skip waiting for buyer's confirmation
                text = "bisqEasy.tradeState.info.seller.phase3b.confirmButton.skipWaitForConfirmation.ln".i18n(),
                type = BisqButtonType.Grey,
                onClick = { onAction(SellerStateLightning3bUiAction.OnSkipWaiting) },
                disabled = !isSkipWaitingEnabled,
            )
        }
    }
}

@Composable
private fun SellerStateLightning3bPaymentConfirmed(
    onAction: (SellerStateLightning3bUiAction) -> Unit,
    isSkipWaitingEnabled: Boolean,
) {
    Column {
        BisqGap.V1()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BisqUIConstants.ScreenPaddingHalf),
        ) {
            CheckCircleIcon()

            // The buyer has confirmed the Bitcoin receipt
            BisqText.BaseLightGrey("bisqEasy.tradeState.info.seller.phase3b.receiptConfirmed.ln".i18n())
        }

        BisqGap.V1()
        BisqText.H5Light(
            // Your Bitcoin transfer has been confirmed
            "bisqEasy.tradeState.info.seller.phase3b.receiptConfirmed.headline.ln".i18n(),
        )
        BisqGap.VHalf()
        // You can now move forward to finalize your trade and view a complete summary of the transaction.
        BisqText.BaseLightGrey("bisqEasy.tradeState.info.seller.phase3b.receiptConfirmed.info.ln".i18n())

        BisqGap.V1()
        BisqButton(
            // Complete trade
            text = "bisqEasy.tradeState.info.seller.phase3b.confirmButton.ln".i18n(),
            onClick = { onAction(SellerStateLightning3bUiAction.OnCompleteTrade) },
            disabled = !isSkipWaitingEnabled,
        )
    }
}
