package network.bisq.mobile.presentation.shutdown

import network.bisq.mobile.domain.model.AppVariant

data class ShutdownDialogUiState(
    val appVariant: AppVariant = AppVariant.CONNECT,
    val isConfirming: Boolean = false,
    /** While confirming, the number of trades still active; null if the open trades haven't loaded yet. */
    val activeTradeCount: Int? = null,
    val isShuttingDown: Boolean = false,
)
