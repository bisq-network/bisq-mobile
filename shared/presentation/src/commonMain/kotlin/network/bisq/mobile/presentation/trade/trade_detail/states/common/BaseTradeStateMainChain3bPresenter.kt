package network.bisq.mobile.presentation.trade.trade_detail.states.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.common.monetary.CoinVOFactory
import network.bisq.mobile.data.replicated.common.monetary.CoinVOFactory.from
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.explorer.ExplorerServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.formatters.AmountFormatter
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.utils.EMPTY_STRING
import network.bisq.mobile.presentation.main.MainPresenter
import kotlin.coroutines.cancellation.CancellationException

// TODO: Add btc address/tx validation missing
abstract class BaseTradeStateMainChain3bPresenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
    private val explorerServiceFacade: ExplorerServiceFacade,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(MainChain3bUiState(trade = tradesServiceFacade.selectedTrade.value))
    val uiState: StateFlow<MainChain3bUiState> = _uiState.asStateFlow()

    private val _isCompleteTradeEnabled = MutableStateFlow(true)
    val isCompleteTradeEnabled: StateFlow<Boolean> = _isCompleteTradeEnabled.asStateFlow()

    private var txAmount: Long? = null
    private var txAmountFormatted: String? = null

    // Bound at attach: the trade screen builds this presenter before it selects its trade.
    private var openTradeItemModel: TradeItemPresentationModel? = null
    private val TradeItemPresentationModel.tradeAmount: Long get() = bisqEasyTradeModel.contract.baseSideAmount
    private val tradeAmountFormatted: String
        get() {
            val model = openTradeItemModel ?: return EMPTY_STRING
            return AmountFormatter.formatAmount(
                CoinVOFactory.from(model.tradeAmount, model.baseCurrencyCode),
                useLowPrecision = false,
                withCode = true,
            )
        }

    override fun onViewAttached() {
        super.onViewAttached()
        openTradeItemModel = tradesServiceFacade.selectedTrade.value
        presenterScope.launch {
            tradesServiceFacade.selectedTrade.collect { trade -> _uiState.update { it.copy(trade = trade) } }
        }
        if (_uiState.value.txConfirmationState == TxConfirmationState.CONFIRMED) {
            _uiState.update { it.copy(buttonText = "bisqEasy.tradeState.info.phase3b.button.next".i18n()) }
        } else {
            _uiState.update { it.copy(buttonText = "bisqEasy.tradeState.info.phase3b.button.skip".i18n(), skip = true) }
        }

        if (_uiState.value.txConfirmationState == TxConfirmationState.IDLE) {
            requestTx()
        }
    }

    override fun onViewUnattaching() {
        _uiState.update {
            it.copy(
                buttonText = EMPTY_STRING,
                txConfirmationState = TxConfirmationState.IDLE,
                blockExplorer = EMPTY_STRING,
                balanceFromTx = EMPTY_STRING,
                errorMessage = null,
            )
        }
        openTradeItemModel = null
        txAmount = null
        txAmountFormatted = null
        super.onViewUnattaching()
    }

    fun onAction(action: MainChain3bUiAction) {
        when (action) {
            MainChain3bUiAction.OnCtaClick -> onCtaClick()
            MainChain3bUiAction.OnAmountNotMatchingDialogDismiss -> _uiState.update { it.copy(amountNotMatchingDialogText = null) }
            MainChain3bUiAction.OnCompleteTrade -> completeTrade()
        }
    }

    private fun onCtaClick() {
        val tradeAmount = openTradeItemModel?.tradeAmount
        if (txAmount != null && tradeAmount != null && txAmount != tradeAmount) {
            val errorText = getAmountNotMatchingDialogText()
            if (errorText != null) {
                _uiState.update { it.copy(amountNotMatchingDialogText = errorText) }
                return
            }
        }
        completeTrade()
    }

    private fun getAmountNotMatchingDialogText(): String? {
        val bisqEasyTradeModel = openTradeItemModel?.bisqEasyTradeModel
        val txId: String? = bisqEasyTradeModel?.paymentProof?.value
        val address: String? = bisqEasyTradeModel?.bitcoinPaymentData?.value
        val txAmountFormatted = txAmountFormatted
        return if (address != null && txId != null && txAmountFormatted != null) {
            "bisqEasy.tradeState.info.phase3b.button.next.amountNotMatching".i18n(
                address,
                txId,
                txAmountFormatted,
                tradeAmountFormatted,
            )
        } else {
            null
        }
    }

    private fun completeTrade() {
        val tradeId = openTradeItemModel?.tradeId ?: return
        guardedSuspendAction(
            _isCompleteTradeEnabled,
            "completeTrade",
            reEnableGuardOnComplete = false,
        ) {
            try {
                tradesServiceFacade.btcConfirmed(tradeId).onFailure {
                    _isCompleteTradeEnabled.value = true
                }
            } catch (cancellation: CancellationException) {
                _isCompleteTradeEnabled.value = true
                throw cancellation
            } catch (exception: Exception) {
                _isCompleteTradeEnabled.value = true
                throw exception
            }
        }
    }

    private fun requestTx() {
        if (_uiState.value.txConfirmationState == TxConfirmationState.REQUEST_STARTED) {
            return
        }
        val openTradeItemModel = openTradeItemModel ?: return
        val bisqEasyTradeModel = openTradeItemModel.bisqEasyTradeModel
        val txId: String? = bisqEasyTradeModel.paymentProof.value
        val address: String? = bisqEasyTradeModel.bitcoinPaymentData.value
        if (txId == null || address == null) {
            return
        }

        _uiState.update { it.copy(blockExplorer = EMPTY_STRING) }
        presenterScope.launch {
            val result = explorerServiceFacade.getSelectedBlockExplorer()
            val blockExplorer = if (result.isSuccess) result.getOrThrow() else "data.na".i18n()
            _uiState.update { it.copy(blockExplorer = blockExplorer) }
        }

        doRequestTx(txId, address, openTradeItemModel)
    }

    private fun doRequestTx(
        txId: String,
        address: String,
        openTradeItemModel: TradeItemPresentationModel,
    ) {
        _uiState.update {
            it.copy(
                txConfirmationState = TxConfirmationState.REQUEST_STARTED,
                errorMessage = null,
                balanceFromTx = EMPTY_STRING,
            )
        }
        presenterScope.launch {
            val explorerResult = explorerServiceFacade.requestTx(txId, address)

            if (explorerResult.isSuccess) {
                if (explorerResult.isConfirmed) {
                    _uiState.update {
                        it.copy(
                            txConfirmationState = TxConfirmationState.CONFIRMED,
                            buttonText = "bisqEasy.tradeState.info.phase3b.button.next".i18n(),
                        )
                    }
                } else {
                    _uiState.update { it.copy(txConfirmationState = TxConfirmationState.IN_MEMPOOL) }

                    // We request again after 20 seconds.
                    // As its presenterScope it will get canceled when presenter is deactivated.
                    presenterScope.launch {
                        delay(20_000)
                        requestTx()
                    }
                }

                val outputValues = explorerResult.outputValues
                if (outputValues.size == 1) {
                    outputValues[0].let { transactionAmount ->
                        txAmount = transactionAmount
                        txAmountFormatted =
                            AmountFormatter.formatAmount(
                                CoinVOFactory.from(
                                    transactionAmount,
                                    openTradeItemModel.baseCurrencyCode,
                                ),
                                useLowPrecision = false,
                                withCode = true,
                            )
                        _uiState.update { it.copy(balanceFromTx = txAmountFormatted ?: EMPTY_STRING) }

                        if (transactionAmount != openTradeItemModel.tradeAmount) {
                            setErrorMessage("bisqEasy.tradeState.info.phase3b.balance.invalid.amountNotMatching".i18n())
                        }
                    }
                } else if (outputValues.isEmpty()) {
                    setErrorMessage("bisqEasy.tradeState.info.phase3b.balance.invalid.noOutputsForAddress".i18n())
                } else {
                    // Not expected use case and not further handled. User should look up in explorer to validate tx
                    setErrorMessage("bisqEasy.tradeState.info.phase3b.balance.invalid.multipleOutputsForAddress".i18n())
                }
            } else {
                _uiState.update { it.copy(txConfirmationState = TxConfirmationState.FAILED) }
                setErrorMessage(
                    "bisqEasy.tradeState.info.phase3b.txId.failed".i18n(
                        _uiState.value.blockExplorer,
                        explorerResult.exceptionName!!,
                        explorerResult.errorMessage!!,
                    ),
                )
            }
        }
    }

    private fun setErrorMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }
}
