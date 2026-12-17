package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b

import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel

data class SellerStateLightning3bUiState(
    /** The trade selected when the step attached. */
    val trade: TradeItemPresentationModel? = null,
    val buyerHasConfirmedBitcoinReceipt: Boolean = false,
)
