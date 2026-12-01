package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a

sealed interface SellerState3aUiAction {
    data object OnShowQr : SellerState3aUiAction

    data object OnCloseQr : SellerState3aUiAction

    /** Opens [uri] in a wallet app; the QR sheet closes first. */
    data class OnOpenInWallet(
        val uri: String,
    ) : SellerState3aUiAction

    data class OnPaymentProofInput(
        val value: String,
        val isValid: Boolean,
    ) : SellerState3aUiAction

    data object OnConfirmedBtcSent : SellerState3aUiAction

    /** Confirms the BTC as sent, e.g. from the invalid-proof dialog. */
    data object OnConfirmSend : SellerState3aUiAction

    data object OnDismissInvalidAddressDialog : SellerState3aUiAction
}
