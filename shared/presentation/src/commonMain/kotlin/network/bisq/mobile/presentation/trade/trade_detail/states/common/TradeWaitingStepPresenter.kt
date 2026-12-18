package network.bisq.mobile.presentation.trade.trade_detail.states.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.main.MainPresenter

/**
 * Presenter of every step in which this user only waits for the peer (buyer 2b and 3a, seller 2a). Such a
 * step shows the trade and has no actions; what differs between the steps is only the text they render.
 */
class TradeWaitingStepPresenter(
    mainPresenter: MainPresenter,
    tradesServiceFacade: TradesServiceFacade,
    tradeId: String,
) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
    private val _uiState = MutableStateFlow(TradeWaitingStepUiState(trade = trade.value))
    val uiState: StateFlow<TradeWaitingStepUiState> = _uiState.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        presenterScope.launch {
            trade.collect { trade -> _uiState.update { it.copy(trade = trade) } }
        }
    }
}
