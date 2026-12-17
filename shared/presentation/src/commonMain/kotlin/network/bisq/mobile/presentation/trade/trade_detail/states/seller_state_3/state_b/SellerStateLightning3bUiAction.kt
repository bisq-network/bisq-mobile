package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b

sealed interface SellerStateLightning3bUiAction {
    data object OnSkipWaiting : SellerStateLightning3bUiAction

    data object OnCompleteTrade : SellerStateLightning3bUiAction
}
