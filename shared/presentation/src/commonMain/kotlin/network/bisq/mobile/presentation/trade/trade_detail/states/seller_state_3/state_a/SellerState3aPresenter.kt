package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

class SellerState3aPresenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(SellerState3aUiState())
    val uiState: StateFlow<SellerState3aUiState> = _uiState.asStateFlow()

    private val _isConfirmSendEnabled = MutableStateFlow(true)
    val isConfirmSendEnabled: StateFlow<Boolean> = _isConfirmSendEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        require(tradesServiceFacade.selectedTrade.value != null)
        val openTradeItemModel = tradesServiceFacade.selectedTrade.value!!
        val paymentMethod = openTradeItemModel.bisqEasyTradeModel.contract.baseSidePaymentMethodSpec.paymentMethod
        _uiState.update { it.copy(trade = openTradeItemModel, isLightning = paymentMethod == "LN") }
    }

    fun onAction(action: SellerState3aUiAction) {
        when (action) {
            SellerState3aUiAction.OnShowQr -> _uiState.update { it.copy(isQrSheetVisible = true) }
            SellerState3aUiAction.OnCloseQr -> onCloseQr()
            is SellerState3aUiAction.OnOpenInWallet -> onOpenInWallet(action.uri)
            is SellerState3aUiAction.OnPaymentProofInput -> onPaymentProofInput(action.value, action.isValid)
            SellerState3aUiAction.OnConfirmedBtcSent -> onConfirmedBtcSent()
            SellerState3aUiAction.OnConfirmSend -> confirmSend()
            SellerState3aUiAction.OnDismissInvalidAddressDialog -> setShowInvalidAddressDialog(false)
        }
    }

    private fun onCloseQr() {
        _uiState.update { it.copy(isQrSheetVisible = false) }
    }

    /**
     * Closes the sheet first: the "cannot open URL" snackbar from [MainPresenter.navigateToUrlWithLauncher]
     * renders in the activity window, which the sheet's own window would cover.
     */
    private fun onOpenInWallet(uri: String) {
        onCloseQr()
        navigateToUrl(uri)
    }

    private fun setShowInvalidAddressDialog(value: Boolean) {
        _uiState.update { it.copy(showInvalidAddressDialog = value) }
    }

    private fun onPaymentProofInput(
        value: String,
        isValid: Boolean,
    ) {
        _uiState.update { it.copy(paymentProof = value.trim().ifEmpty { null }, paymentProofValid = isValid) }
    }

    private fun onConfirmedBtcSent() {
        val state = _uiState.value
        if (state.paymentProof.isNullOrEmpty() || state.paymentProofValid) {
            confirmSend()
        } else {
            setShowInvalidAddressDialog(true)
        }
    }

    private fun confirmSend() {
        // For non-Lightning transactions, ensure payment proof is provided
        if (!_uiState.value.isLightning && _uiState.value.paymentProof == null) {
            setShowInvalidAddressDialog(true)
            return
        }
        val tradeId = _uiState.value.trade?.tradeId ?: return

        guardedSuspendAction(
            _isConfirmSendEnabled,
            "confirmSend",
            reEnableGuardOnComplete = false,
        ) {
            setShowInvalidAddressDialog(false)
            tradesServiceFacade
                .sellerConfirmBtcSent(tradeId, _uiState.value.paymentProof)
                .onFailure { exception ->
                    _isConfirmSendEnabled.value = true
                    // TODO: Display error to user (e.g., via snackbar or error dialog) ?
                    log.e(exception) { "Failed to confirm BTC sent" }
                }
        }
    }
}
