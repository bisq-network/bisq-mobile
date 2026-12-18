package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeStepPresenter

class SellerState2bPresenter(
    mainPresenter: MainPresenter,
    tradesServiceFacade: TradesServiceFacade,
    tradeId: String,
) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
    private val _uiState = MutableStateFlow(SellerState2bUiState(trade = trade.value))
    val uiState: StateFlow<SellerState2bUiState> = _uiState.asStateFlow()

    private val _isConfirmFiatReceiptEnabled = MutableStateFlow(true)
    val isConfirmFiatReceiptEnabled: StateFlow<Boolean> = _isConfirmFiatReceiptEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        presenterScope.launch {
            trade.collect { trade -> _uiState.update { it.copy(trade = trade) } }
        }
    }

    fun onAction(action: SellerState2bUiAction) {
        when (action) {
            SellerState2bUiAction.OnConfirmFiatReceipt -> onConfirmFiatReceipt()
        }
    }

    private fun onConfirmFiatReceipt() {
        runTradeAction(_isConfirmFiatReceiptEnabled, "onConfirmFiatReceipt") { tradeId ->
            tradesServiceFacade.sellerConfirmFiatReceipt(tradeId)
        }
    }
}
