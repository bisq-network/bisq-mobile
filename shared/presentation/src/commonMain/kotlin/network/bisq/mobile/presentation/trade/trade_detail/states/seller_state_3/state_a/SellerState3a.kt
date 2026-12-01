@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_check_circle
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.domain.qr.bitcoinPaymentQrPayload
import network.bisq.mobile.domain.qr.bitcoinPaymentWalletUri
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqTextFieldV0
import network.bisq.mobile.presentation.common.ui.components.atoms.BtcSatsText
import network.bisq.mobile.presentation.common.ui.components.atoms.button.CopyIconButton
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.components.molecules.inputfield.BitcoinLnAddressField
import network.bisq.mobile.presentation.common.ui.components.molecules.inputfield.PaymentProofField
import network.bisq.mobile.presentation.common.ui.components.molecules.inputfield.PaymentProofType
import network.bisq.mobile.presentation.common.ui.security.SecureScreenEffect
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.qr.SellerQrCodeSheet
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.qr.SellerQrUiAction
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.qr.SellerQrUiState
import org.jetbrains.compose.resources.painterResource

@Composable
fun SellerState3a(
    presenter: SellerState3aPresenter,
) {
    RememberPresenterLifecycle(presenter)
    SecureScreenEffect()

    val uiState by presenter.uiState.collectAsState()
    val isConfirmSendEnabled by presenter.isConfirmSendEnabled.collectAsState()

    SellerState3aContent(
        uiState = uiState,
        isConfirmSendEnabled = isConfirmSendEnabled,
        onAction = presenter::onAction,
    )
}

@Composable
fun SellerState3aContent(
    uiState: SellerState3aUiState,
    isConfirmSendEnabled: Boolean,
    onAction: (SellerState3aUiAction) -> Unit,
) {
    val trade = uiState.trade ?: return
    val isLightning = uiState.isLightning
    val onShowQr = { onAction(SellerState3aUiAction.OnShowQr) }
    val quoteAmount = trade.quoteAmountWithCode
    val baseAmount = trade.formattedBaseAmount
    val paymentMethod = trade.bisqEasyTradeModel.contract.baseSidePaymentMethodSpec.paymentMethod
    val bitcoinPaymentDescription =
        "bisqEasy.tradeState.info.seller.phase3a.bitcoinPayment.description.$paymentMethod".i18n()
    val paymentProofDescription =
        "bisqEasy.tradeState.info.seller.phase3a.paymentProof.description.$paymentMethod".i18n()
    val paymentProofPrompt =
        "bisqEasy.tradeState.info.seller.phase3a.paymentProof.prompt.$paymentMethod".i18n()

    val bitcoinPaymentData by trade.bisqEasyTradeModel.bitcoinPaymentData.collectAsState()

    Column(horizontalAlignment = Alignment.Start) {
        BisqGap.V1()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painterResource(Res.drawable.trade_check_circle),
                "",
                modifier = Modifier.width(20.dp).height(20.dp),
            )
            BisqText.BaseRegularGrey(
                // I confirmed to have received {0}
                "bisqEasy.tradeState.info.seller.phase3a.fiatPaymentReceivedCheckBox".i18n(
                    quoteAmount,
                ),
            )
        }

        BisqGap.V1()

        // Send {0} to the buyer
        // BisqText.h5Light("bisqEasy.tradeState.info.seller.phase3a.sendBtc".i18n(baseAmount))
        Row {
            BisqText.H5Light("mobile.bisqEasy.tradeState.info.seller.phase3a.send".i18n() + " ")
            BtcSatsText(baseAmount, textStyle = BisqTheme.typography.h5Regular)
        }
        BisqText.H5Light("mobile.bisqEasy.tradeState.info.seller.phase3a.toTheBuyer".i18n())

        BisqGap.VHalf()
        BisqTextFieldV0(
            // Amount to send
            label = "bisqEasy.tradeState.info.seller.phase3a.baseAmount".i18n(),
            value = baseAmount,
            enabled = false,
            trailingIcon = { CopyIconButton(value = baseAmount) },
        )

        BisqGap.VHalf()
        BitcoinLnAddressField(
            // Bitcoin address / Lightning invoice
            label = bitcoinPaymentDescription,
            value = bitcoinPaymentData ?: "data.na".i18n(),
            type = uiState.bitcoinLnAddressFieldType,
            disabled = true,
            copyable = bitcoinPaymentData != null,
            onShowQrClick = if (bitcoinPaymentData != null) onShowQr else null,
        )
        val paymentData = bitcoinPaymentData
        if (uiState.isQrSheetVisible && paymentData != null) {
            val payload = bitcoinPaymentQrPayload(paymentData, isLightning, trade.baseAmount)
            SellerQrCodeSheet(
                uiState =
                    SellerQrUiState(
                        shortTradeId = trade.shortTradeId,
                        isLightning = isLightning,
                        payload = payload,
                        baseAmountDisplay = baseAmount,
                    ),
                onAction = { action ->
                    when (action) {
                        SellerQrUiAction.OnClose -> onAction(SellerState3aUiAction.OnCloseQr)
                        SellerQrUiAction.OnOpenInWallet ->
                            onAction(SellerState3aUiAction.OnOpenInWallet(bitcoinPaymentWalletUri(payload, isLightning)))
                    }
                },
            )
        }

        BisqGap.V1()
        BisqText.BaseRegularGrey(
            // Fill in the Bitcoin transaction ID / Fill in the preimage if available
            paymentProofPrompt,
        )

        BisqGap.VHalf()
        PaymentProofField(
            // Transaction ID / Preimage (optional)
            label = paymentProofDescription,
            value = uiState.paymentProof ?: "",
            type = if (isLightning) PaymentProofType.LightningPreImage else PaymentProofType.BitcoinTx,
            onValueChange = { it, isValid -> onAction(SellerState3aUiAction.OnPaymentProofInput(it, isValid)) },
            direction = DirectionEnum.SELL,
        )

        BisqGap.V1()
        BisqButton(
            // I confirm to have sent {0}
            text = "bisqEasy.tradeState.info.seller.phase3a.btcSentButton".i18n(baseAmount),
            onClick = { onAction(SellerState3aUiAction.OnConfirmedBtcSent) },
            disabled = !uiState.isConfirmButtonEnabled || !isConfirmSendEnabled,
        )
    }
}
