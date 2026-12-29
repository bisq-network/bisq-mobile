package network.bisq.mobile.presentation.shutdown

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.utils.Logging

sealed interface ShutdownState {
    data object Idle : ShutdownState

    data class ConfirmationRequested(
        val activeTradeCount: Int,
    ) : ShutdownState

    data object ShuttingDown : ShutdownState
}

/**
 * The single place that decides whether the user's "Shut down" stops the app straight away or asks
 * first. It asks only while trades are still active, because shutting down then leaves the trade
 * peers unable to reach the user. Ended trades that wait to be closed don't count.
 *
 * It only holds the decision. [ShutdownDialogPresenter] shows the confirmation and terminates the app
 * once the state reaches [ShutdownState.ShuttingDown], since terminating needs the current activity.
 */
class ShutdownCoordinator(
    private val tradesServiceFacade: TradesServiceFacade,
) : Logging {
    private val _state = MutableStateFlow<ShutdownState>(ShutdownState.Idle)
    val state: StateFlow<ShutdownState> = _state.asStateFlow()

    fun requestShutdown() {
        _state.update { current ->
            if (current != ShutdownState.Idle) return@update current
            val activeTradeCount = countActiveTrades()
            if (activeTradeCount == 0) {
                ShutdownState.ShuttingDown
            } else {
                ShutdownState.ConfirmationRequested(activeTradeCount)
            }
        }
        log.i { "Shutdown requested: ${_state.value}" }
    }

    fun confirm() {
        _state.update { if (it is ShutdownState.ConfirmationRequested) ShutdownState.ShuttingDown else it }
    }

    fun dismiss() {
        _state.update { if (it is ShutdownState.ConfirmationRequested) ShutdownState.Idle else it }
    }

    private fun countActiveTrades(): Int =
        tradesServiceFacade.openTradeItems.value.count { trade ->
            !trade.bisqEasyTradeModel.tradeState.value.isFinalState
        }
}
