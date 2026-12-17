package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.service.accounts.UserDefinedAccountsServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccount
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.utils.DataEntry
import network.bisq.mobile.presentation.main.MainPresenter

class SellerState1Presenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
    private val userDefinedAccountsServiceFacade: UserDefinedAccountsServiceFacade,
) : BasePresenter(mainPresenter) {
    private val _uiState =
        MutableStateFlow(
            SellerState1UiState(paymentAccountDataEntry = DataEntry(validator = ::validatePaymentAccountData)),
        )
    val uiState: StateFlow<SellerState1UiState> = _uiState.asStateFlow()

    private val _isSendPaymentDataEnabled = MutableStateFlow(true)
    val isSendPaymentDataEnabled: StateFlow<Boolean> = _isSendPaymentDataEnabled.asStateFlow()

    private val minPaymentAccountDataLength = 3
    private val maxPaymentAccountDataLength = 1024

    override fun onViewAttached() {
        super.onViewAttached()

        presenterScope.launch {
            userDefinedAccountsServiceFacade
                .getAccounts()
                .onSuccess { accounts ->
                    val userDefinedAccounts = accounts.filterIsInstance<UserDefinedFiatAccount>()
                    _uiState.update { it.copy(accounts = userDefinedAccounts) }
                    userDefinedAccounts.firstOrNull()?.let { account ->
                        _uiState.update {
                            it.copy(
                                paymentAccountDataEntry = it.paymentAccountDataEntry.updateValue(account.accountPayload.accountData),
                                paymentAccountName = account.accountName,
                            )
                        }
                    }
                }.onFailure { error ->
                    log.e(error) { "Failed to load accounts" }
                }
        }
    }

    override fun onViewUnattaching() {
        onPaymentDataInput("")
        super.onViewUnattaching()
    }

    fun onAction(action: SellerState1UiAction) {
        when (action) {
            is SellerState1UiAction.OnPaymentDataInput -> onPaymentDataInput(action.value)
            is SellerState1UiAction.OnAccountSelect -> onAccountSelect(action.index)
            SellerState1UiAction.OnSendPaymentData -> onSendPaymentData()
        }
    }

    private fun onPaymentDataInput(value: String) {
        _uiState.update { it.copy(paymentAccountDataEntry = it.paymentAccountDataEntry.updateValue(value)) }
    }

    private fun onAccountSelect(index: Int) {
        val account = _uiState.value.accounts.getOrNull(index) ?: return
        _uiState.update { it.copy(paymentAccountName = account.accountName) }
        onPaymentDataInput(account.accountPayload.accountData)
    }

    private fun validatePaymentAccountData(value: String): String? =
        when {
            value.length < minPaymentAccountDataLength ->
                "mobile.bisqEasy.tradeState.info.seller.phase1.accountData.validations.minLength".i18n()

            value.length > maxPaymentAccountDataLength ->
                "mobile.bisqEasy.tradeState.info.seller.phase1.accountData.validations.maxLength".i18n()

            else -> null
        }

    private fun onSendPaymentData() {
        val paymentAccountData = _uiState.value.paymentAccountDataEntry.value
        if (paymentAccountData.isEmpty()) return

        val validatedEntry = _uiState.value.paymentAccountDataEntry.validate()
        if (!validatedEntry.isValid) {
            _uiState.update { it.copy(paymentAccountDataEntry = validatedEntry) }
            return
        }
        val tradeId = tradesServiceFacade.selectedTrade.value?.tradeId ?: return

        guardedSuspendAction(
            _isSendPaymentDataEnabled,
            "onSendPaymentData",
            reEnableGuardOnComplete = false,
        ) {
            var sent = false
            try {
                sent = resultCatching { tradesServiceFacade.sellerSendsPaymentAccount(tradeId, paymentAccountData).getOrThrow() }.isSuccess
            } finally {
                // Also when cancelled: with reEnableGuardOnComplete = false the guard does not reopen by itself.
                if (!sent) _isSendPaymentDataEnabled.value = true
            }
        }
    }
}
