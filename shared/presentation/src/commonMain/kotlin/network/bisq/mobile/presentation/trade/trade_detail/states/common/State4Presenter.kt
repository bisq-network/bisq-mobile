package network.bisq.mobile.presentation.trade.trade_detail.states.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.trades.TradeNotFoundException
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.repository.PayoutAddressPrepRepository
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.domain.trade.export.TradeCompletedCsv
import network.bisq.mobile.domain.trade.export.TradeExportCsvHeaders
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.share.ShareFileService
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.error.GenericErrorHandler
import network.bisq.mobile.presentation.main.MainPresenter

/** The completed trade, for either role: the labels follow the role this user had in the trade. */
class State4Presenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
    private val tradeReadStateRepository: TradeReadStateRepository,
    private val shareFileService: ShareFileService,
    private val payoutAddressPrepRepository: PayoutAddressPrepRepository,
    // Background dispatcher for the (CPU-bound) CSV build. Injectable so tests can pass the test
    // dispatcher and keep the export pipeline under the test scheduler — otherwise the
    // Dispatchers.Default hop escapes runTest and forces real-time waits, which flake on CI.
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(State4UiState())
    val uiState: StateFlow<State4UiState> = _uiState.asStateFlow()

    private val _isConfirmCloseTradeEnabled = MutableStateFlow(true)
    val isConfirmCloseTradeEnabled: StateFlow<Boolean> = _isConfirmCloseTradeEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        presenterScope.launch {
            // Bound to the trade selected when the step shows, which is the trade on screen: a later
            // selection belongs to another screen and must not take over what this step shows and closes.
            val trade = tradesServiceFacade.selectedTrade.filterNotNull().first()
            _uiState.update {
                it.copy(
                    trade = trade,
                    myDirectionLabel = myDirectionLabel(trade.bisqEasyTradeModel.isSeller),
                    myOutcomeLabel = myOutcomeLabel(trade.bisqEasyTradeModel.isSeller),
                )
            }
            // Reaching state 4 IS trade completion: from here on this profile is a veteran,
            // so the take-offer wizard stops offering it the first-timer address step.
            // The set union is idempotent, so a re-mark after process death is harmless.
            runCatching { payoutAddressPrepRepository.markTradeCompleted(trade.myUserProfile.id) }
                .onFailure {
                    if (it is CancellationException) throw it
                    log.w("Failed to mark trade completed for first-timer gating", it)
                }
        }
    }

    override fun onViewUnattaching() {
        _uiState.update { it.copy(showCloseTradeDialog = false) }
        super.onViewUnattaching()
    }

    fun onAction(action: State4UiAction) {
        when (action) {
            State4UiAction.OnExportTradeClick -> onExportTrade()
            State4UiAction.OnCloseTradeClick -> onCloseTrade()
            State4UiAction.OnDismissCloseTrade -> onDismissCloseTrade()
            State4UiAction.OnConfirmCloseTrade -> onConfirmCloseTrade()
        }
    }

    private fun onCloseTrade() {
        _uiState.update { it.copy(showCloseTradeDialog = true) }
    }

    private fun onDismissCloseTrade() {
        _uiState.update { it.copy(showCloseTradeDialog = false) }
    }

    private fun onConfirmCloseTrade() {
        val tradeId =
            _uiState.value.trade?.tradeId ?: run {
                _uiState.update { it.copy(showCloseTradeDialog = false) }
                GenericErrorHandler.handleGenericError("No trade selected for closure")
                return
            }

        guardedSuspendAction(
            _isConfirmCloseTradeEnabled,
            "onConfirmCloseTrade",
            reEnableGuardOnComplete = false,
        ) {
            val result = tradesServiceFacade.closeTrade(tradeId)

            when {
                result.isFailure -> {
                    _uiState.update { it.copy(showCloseTradeDialog = false) }
                    _isConfirmCloseTradeEnabled.value = true
                    result
                        .exceptionOrNull()
                        ?.let { exception ->
                            val message =
                                if (exception is TradeNotFoundException) {
                                    "mobile.openTrades.tradeNotFoundDialog.text".i18n()
                                } else {
                                    exception.message
                                }
                            GenericErrorHandler.handleGenericError(message)
                        }
                        ?: GenericErrorHandler.handleGenericError("No Exception is set in result failure")
                }

                result.isSuccess -> {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            tradeReadStateRepository.clearId(tradeId)
                        }.onFailure { ex ->
                            GenericErrorHandler.handleGenericError(
                                "mobile.bisqEasy.openTrades.clearReadState.failed".i18n(ex.message ?: ""),
                            )
                        }
                    }
                    _uiState.update { it.copy(showCloseTradeDialog = false) }
                    navigateBack()
                }
            }
        }
    }

    private fun onExportTrade() {
        presenterScope.launch {
            val trade =
                _uiState.value.trade ?: run {
                    GenericErrorHandler.handleGenericError("No trade selected for export")
                    return@launch
                }
            val headers = TradeExportCsvHeaders.resolveForTrade(trade)
            val csv =
                withContext(backgroundDispatcher) {
                    TradeCompletedCsv.buildCsv(trade, headers)
                }
            val fileName = "BisqEasy-trade-${trade.shortTradeId}.csv"
            val result = shareFileService.shareUtf8TextFile(csv, fileName)
            if (result.isFailure) {
                result.exceptionOrNull()?.let { e ->
                    GenericErrorHandler.handleGenericError(e.message)
                } ?: GenericErrorHandler.handleGenericError("Trade export failed")
            }
        }
    }

    private fun myDirectionLabel(isSeller: Boolean): String =
        if (isSeller) {
            "bisqEasy.tradeCompleted.header.myDirection.seller".i18n() // I sold
        } else {
            "bisqEasy.tradeCompleted.header.myDirection.buyer".i18n() // I bought
        }

    private fun myOutcomeLabel(isSeller: Boolean): String =
        if (isSeller) {
            "bisqEasy.tradeCompleted.header.myOutcome.seller".i18n() // I received
        } else {
            "bisqEasy.tradeCompleted.header.myOutcome.buyer".i18n() // I paid
        }
}
