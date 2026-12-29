package network.bisq.mobile.presentation.shutdown

import network.bisq.mobile.domain.model.AppVariant

data class ShutdownDialogUiState(
    val appVariant: AppVariant = AppVariant.CONNECT,
    /** Set while the user is asked to confirm; the number of trades still active. */
    val activeTradeCountToConfirm: Int? = null,
    val isShuttingDown: Boolean = false,
)
