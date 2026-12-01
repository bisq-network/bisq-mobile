package network.bisq.mobile.presentation.trade.trade_detail

import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradeFlowStep
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState

data class TradeFlowUiState(
    val trade: TradeItemPresentationModel? = null,
    val phase: TradePhaseState = TradePhaseState.INIT,
    val steps: List<TradeFlowStep> =
        listOf(
            TradeFlowStep.ACCOUNT_DETAILS,
            TradeFlowStep.FIAT_PAYMENT,
            TradeFlowStep.BITCOIN_TRANSFER,
            TradeFlowStep.TRADE_COMPLETED,
        ),
)
