package network.bisq.mobile.presentation.trade.trade_detail.states.common

import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel

data class TradeWaitingStepUiState(
    val trade: TradeItemPresentationModel? = null,
)
