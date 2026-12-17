package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a

import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.presentation.common.ui.components.molecules.inputfield.BitcoinLnAddressFieldType

/**
 * @property trade the trade selected when the step attached, which is the trade on screen. The amount
 * and payout address shown must be those of the trade a confirmation reaches.
 * @property paymentProof the trimmed transaction id or preimage entered by the seller, null when blank.
 * @property paymentProofValid whether the entered [paymentProof] passed the field's validation.
 * @property showInvalidAddressDialog whether the confirm-with-invalid-proof dialog is shown.
 * @property isLightning whether the trade settles over Lightning.
 * @property isQrSheetVisible whether the buyer payment QR sheet is shown.
 */
data class SellerState3aUiState(
    val trade: TradeItemPresentationModel? = null,
    val paymentProof: String? = null,
    val paymentProofValid: Boolean = false,
    val showInvalidAddressDialog: Boolean = false,
    val isLightning: Boolean = false,
    val isQrSheetVisible: Boolean = false,
) {
    val bitcoinLnAddressFieldType: BitcoinLnAddressFieldType
        get() = if (isLightning) BitcoinLnAddressFieldType.Lightning else BitcoinLnAddressFieldType.Bitcoin

    /** Lightning needs no proof, on-chain needs one before the seller can confirm. */
    val isConfirmButtonEnabled: Boolean
        get() = isLightning || paymentProof != null
}
