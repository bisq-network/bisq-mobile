package network.bisq.mobile.presentation.shutdown

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import network.bisq.mobile.data.service.push_notification.PushNotificationServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.utils.Logging

sealed interface ShutdownState {
    data object Idle : ShutdownState

    data class ConfirmationRequested(
        /** Null while the open trades haven't loaded yet, so how many are active isn't known. */
        val activeTradeCount: Int?,
    ) : ShutdownState

    data object ShuttingDown : ShutdownState
}

/**
 * The single place that decides whether the user's "Shut down" stops the app straight away or asks
 * first. It asks only while trades are still active, because shutting down then leaves the trade
 * peers unable to reach the user. Ended trades that wait to be closed don't count.
 *
 * It doesn't ask while relayed push is on and the device is registered with the trusted node: the
 * node keeps running the trades and its pushes still arrive with the app shut down, so nothing is lost.
 *
 * Until the open trades have loaded, an empty list doesn't mean there are none, so it asks then too,
 * without a count. Waiting for them instead could leave the request hanging while the node is unreachable.
 *
 * It only holds the decision. [ShutdownDialogPresenter] shows the confirmation and terminates the app
 * once the state reaches [ShutdownState.ShuttingDown], since terminating needs the current activity.
 */
class ShutdownCoordinator(
    private val tradesServiceFacade: TradesServiceFacade,
    private val pushNotificationServiceFacade: PushNotificationServiceFacade,
) : Logging {
    private val _state = MutableStateFlow<ShutdownState>(ShutdownState.Idle)
    val state: StateFlow<ShutdownState> = _state.asStateFlow()

    fun requestShutdown() {
        _state.update { current ->
            if (current != ShutdownState.Idle) return@update current
            if (alertsSurviveShutdown()) return@update ShutdownState.ShuttingDown
            if (!tradesServiceFacade.openTradesSynced.value) return@update ShutdownState.ConfirmationRequested(null)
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

    private fun alertsSurviveShutdown(): Boolean =
        pushNotificationServiceFacade.isPushNotificationsEnabled.value &&
            pushNotificationServiceFacade.isDeviceRegistered.value

    private fun countActiveTrades(): Int =
        tradesServiceFacade.openTradeItems.value.count { trade ->
            !trade.bisqEasyTradeModel.tradeState.value.isFinalState
        }
}
