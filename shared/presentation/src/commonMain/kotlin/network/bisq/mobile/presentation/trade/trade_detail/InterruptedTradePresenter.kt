package network.bisq.mobile.presentation.trade.trade_detail

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import network.bisq.mobile.data.model.TradeCancelReason
import network.bisq.mobile.data.replicated.contract.RoleEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.isCancelled
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.isInterrupted
import network.bisq.mobile.data.service.mediation.MediationServiceFacade
import network.bisq.mobile.data.service.offers.MediatorNotAvailableException
import network.bisq.mobile.data.service.trades.TradeNotFoundException
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.repository.TradeCancelReasonRepository
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.domain.utils.redactedSummary
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.error.GenericErrorHandler
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeStepPresenter

class InterruptedTradePresenter(
    mainPresenter: MainPresenter,
    tradesServiceFacade: TradesServiceFacade,
    private val mediationServiceFacade: MediationServiceFacade,
    private val tradeReadStateRepository: TradeReadStateRepository,
    private val tradeCancelReasonRepository: TradeCancelReasonRepository,
    tradeId: String,
) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
    private val _uiState = MutableStateFlow(InterruptedTradeUiState())
    val uiState: StateFlow<InterruptedTradeUiState> = _uiState.asStateFlow()

    // Guards for guardedSuspendAction; mirrored into uiState while the view is attached.
    private val closeTradeGuard = MutableStateFlow(true)
    private val reportToMediatorGuard = MutableStateFlow(true)

    override fun onViewAttached() {
        super.onViewAttached()
        combine(closeTradeGuard, reportToMediatorGuard) { closeEnabled, reportEnabled ->
            _uiState.update { it.copy(isCloseTradeEnabled = closeEnabled, isReportToMediatorEnabled = reportEnabled) }
        }.launchIn(presenterScope)
        whenTradeAvailable(::observeTrade)
    }

    private fun observeTrade(trade: TradeItemPresentationModel) {
        val cancelReason =
            tradeCancelReasonRepository.data
                .map { it.map[trade.tradeId] }
                .distinctUntilChanged()
                // Without a readable reason the generic text still shows.
                .catch { e ->
                    log.w { "Failed to read the cancel reason: ${e.redactedSummary()}" }
                    emit(null)
                }
        val tradeModel = trade.bisqEasyTradeModel
        // The initiator can arrive after the state; the text and the mediator button depend on it.
        combine(tradeModel.tradeState, tradeModel.interruptTradeInitiator, cancelReason) { state, initiator, reason ->
            tradeStateChanged(tradeModel, state, initiator, reason)
        }.launchIn(presenterScope)
        trade.bisqEasyOpenTradeChannelModel.isInMediation
            .onEach { isInMediation -> _uiState.update { it.copy(isInMediation = isInMediation) } }
            .launchIn(presenterScope)
    }

    override fun onViewUnattaching() {
        reset()
        super.onViewUnattaching()
    }

    fun onAction(action: InterruptedTradeUiAction) {
        when (action) {
            InterruptedTradeUiAction.OnCloseTrade -> onCloseTrade()
            InterruptedTradeUiAction.OnReportToMediator -> onReportToMediator()
            InterruptedTradeUiAction.OnDismissNoMediatorAvailableWarning ->
                _uiState.update { it.copy(isNoMediatorAvailableWarningVisible = false) }
            InterruptedTradeUiAction.OnDismissMediationRequestedDialog ->
                _uiState.update { it.copy(isMediationRequestedDialogVisible = false) }
        }
    }

    private fun tradeStateChanged(
        trade: BisqEasyTradeModel,
        state: BisqEasyTradeStateEnum?,
        initiator: RoleEnum?,
        cancelReason: TradeCancelReason?,
    ) {
        reset()
        when {
            state == null -> Unit

            state.isInterrupted -> showInterruption(trade, state, initiator, cancelReason)

            state == BisqEasyTradeStateEnum.FAILED -> {
                val error = trade.errorMessage.value.orEmpty()
                _uiState.update { it.copy(errorMessage = "mobile.bisqEasy.openTrades.failed".i18n(error)) }
            }

            state == BisqEasyTradeStateEnum.FAILED_AT_PEER -> {
                val error = trade.peersErrorMessage.value.orEmpty()
                _uiState.update { it.copy(errorMessage = "mobile.bisqEasy.openTrades.failedAtPeer".i18n(error)) }
            }

            // Not interrupted: nothing to show.
            else -> Unit
        }
    }

    private fun showInterruption(
        trade: BisqEasyTradeModel,
        state: BisqEasyTradeStateEnum,
        initiator: RoleEnum?,
        cancelReason: TradeCancelReason?,
    ) {
        val wasCancelled = state.isCancelled
        val makerInterrupted = initiator == RoleEnum.MAKER
        val selfInitiated = makerInterrupted == trade.isMaker

        val info =
            when {
                // The saved reason is this device's own cancel, so it only explains a self-initiated cancel.
                wasCancelled && selfInitiated && cancelReason == TradeCancelReason.BANNED_ACCOUNT_DATA ->
                    "mobile.bisqEasy.openTrades.cancelled.self.bannedAccountData".i18n()
                wasCancelled && selfInitiated -> "bisqEasy.openTrades.cancelled.self".i18n()
                wasCancelled -> "bisqEasy.openTrades.cancelled.peer".i18n()
                selfInitiated -> "bisqEasy.openTrades.rejected.self".i18n()
                else -> "bisqEasy.openTrades.rejected.peer".i18n()
            }
        _uiState.update {
            it.copy(
                interruptedTradeInfo = info,
                isReportToMediatorButtonVisible = wasCancelled && !selfInitiated,
            )
        }
    }

    private fun onCloseTrade() {
        guardedSuspendAction(
            closeTradeGuard,
            "onCloseTrade",
            reEnableGuardOnComplete = false,
        ) {
            val result = tradesServiceFacade.closeTrade(tradeId)
            if (result.isFailure) {
                val msg =
                    when (val exception = result.exceptionOrNull()) {
                        is TradeNotFoundException -> "mobile.openTrades.tradeNotFoundDialog.text".i18n()
                        else -> exception?.message ?: ""
                    }
                GenericErrorHandler.handleGenericError(
                    "mobile.bisqEasy.openTrades.closeTrade.failed".i18n(msg),
                )
                closeTradeGuard.value = true
            } else {
                withContext(Dispatchers.IO) {
                    // On success, clear read state. If this fails, report but still navigate back.
                    resultCatching {
                        tradeReadStateRepository.clearId(tradeId)
                    }.onFailure { ex ->
                        GenericErrorHandler.handleGenericError(
                            "mobile.bisqEasy.openTrades.clearReadState.failed".i18n(ex.message ?: ""),
                        )
                    }
                    // Not user facing: a leftover reason only matters for a trade that is gone.
                    resultCatching {
                        tradeCancelReasonRepository.clearId(tradeId)
                    }.onFailure { ex -> log.w { "Failed to clear the cancel reason: ${ex.redactedSummary()}" } }
                }

                navigateBack()
            }
        }
    }

    private fun onReportToMediator() {
        val trade = trade.value ?: return

        guardedSuspendAction(reportToMediatorGuard, "onReportToMediator") {
            mediationServiceFacade
                .reportToMediator(trade)
                .onSuccess {
                    _uiState.update { it.copy(isMediationRequestedDialogVisible = true) }
                }.onFailure { error ->
                    when (error) {
                        is MediatorNotAvailableException ->
                            _uiState.update { it.copy(isNoMediatorAvailableWarningVisible = true) }

                        else -> showSnackbar("mobile.error.generic".i18n(), SnackbarType.ERROR)
                    }
                }
        }
    }

    // Clears what the trade state drives; mediation and the action guards keep their own sources.
    private fun reset() {
        _uiState.update {
            it.copy(
                interruptedTradeInfo = null,
                errorMessage = null,
                isReportToMediatorButtonVisible = false,
                isNoMediatorAvailableWarningVisible = false,
                isMediationRequestedDialogVisible = false,
            )
        }
    }
}
