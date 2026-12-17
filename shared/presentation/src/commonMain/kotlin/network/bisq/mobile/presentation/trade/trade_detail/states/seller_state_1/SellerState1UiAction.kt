package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

sealed interface SellerState1UiAction {
    data class OnPaymentDataInput(
        val value: String,
    ) : SellerState1UiAction

    /** Selects the account at [index] and fills its payment data into the entry. */
    data class OnAccountSelect(
        val index: Int,
    ) : SellerState1UiAction

    data object OnSendPaymentData : SellerState1UiAction
}
