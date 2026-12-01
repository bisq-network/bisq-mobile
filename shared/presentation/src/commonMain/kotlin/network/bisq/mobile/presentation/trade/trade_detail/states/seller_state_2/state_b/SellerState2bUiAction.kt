package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b

sealed interface SellerState2bUiAction {
    data object OnConfirmFiatReceipt : SellerState2bUiAction
}
