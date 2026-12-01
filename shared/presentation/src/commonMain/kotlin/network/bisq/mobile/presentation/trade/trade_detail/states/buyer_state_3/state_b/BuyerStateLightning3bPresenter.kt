package network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

class BuyerStateLightning3bPresenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(BuyerStateLightning3bUiState(trade = tradesServiceFacade.selectedTrade.value))
    val uiState: StateFlow<BuyerStateLightning3bUiState> = _uiState.asStateFlow()

    private val _isCompleteTradeEnabled = MutableStateFlow(true)
    val isCompleteTradeEnabled: StateFlow<Boolean> = _isCompleteTradeEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        presenterScope.launch {
            tradesServiceFacade.selectedTrade.collect { trade -> _uiState.update { it.copy(trade = trade) } }
        }
    }

    fun onAction(action: BuyerStateLightning3bUiAction) {
        when (action) {
            BuyerStateLightning3bUiAction.OnCompleteTrade -> onCompleteTrade()
        }
    }

    private fun onCompleteTrade() {
        val tradeId = tradesServiceFacade.selectedTrade.value?.tradeId ?: return
        guardedSuspendAction(
            _isCompleteTradeEnabled,
            "onCompleteTrade",
            reEnableGuardOnComplete = false,
        ) {
            var sent = false
            try {
                sent = resultCatching { tradesServiceFacade.btcConfirmed(tradeId).getOrThrow() }.isSuccess
            } finally {
                // Also when cancelled: with reEnableGuardOnComplete = false the guard does not reopen by itself.
                if (!sent) _isCompleteTradeEnabled.value = true
            }
        }
    }
}
