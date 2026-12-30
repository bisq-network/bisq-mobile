package network.bisq.mobile.presentation.shutdown

sealed interface ShutdownDialogUiAction {
    data object OnKeepRunningClick : ShutdownDialogUiAction

    data object OnShutdownClick : ShutdownDialogUiAction
}
