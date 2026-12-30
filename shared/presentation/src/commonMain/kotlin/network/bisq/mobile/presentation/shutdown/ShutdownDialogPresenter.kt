package network.bisq.mobile.presentation.shutdown

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

/**
 * Drawn at the app root, so a shutdown requested from any screen (or from the service notification)
 * gets its confirmation and its progress state. Terminates the app once [ShutdownCoordinator] reaches
 * [ShutdownState.ShuttingDown].
 */
class ShutdownDialogPresenter(
    mainPresenter: MainPresenter,
    private val shutdownCoordinator: ShutdownCoordinator,
    private val appVariant: AppVariant,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(shutdownCoordinator.state.value.toUiState())
    val uiState: StateFlow<ShutdownDialogUiState> = _uiState.asStateFlow()

    private var terminationStarted = false

    override fun onViewAttached() {
        super.onViewAttached()
        shutdownCoordinator.state
            .onEach { state ->
                _uiState.value = state.toUiState()
                if (state == ShutdownState.ShuttingDown && !terminationStarted) {
                    terminationStarted = true
                    terminateApp()
                }
            }.launchIn(presenterScope)
    }

    fun onAction(action: ShutdownDialogUiAction) {
        when (action) {
            ShutdownDialogUiAction.OnKeepRunningClick -> shutdownCoordinator.dismiss()
            ShutdownDialogUiAction.OnShutdownClick -> shutdownCoordinator.confirm()
        }
    }

    private fun ShutdownState.toUiState(): ShutdownDialogUiState =
        ShutdownDialogUiState(
            appVariant = appVariant,
            isConfirming = this is ShutdownState.ConfirmationRequested,
            activeTradeCount = (this as? ShutdownState.ConfirmationRequested)?.activeTradeCount,
            isShuttingDown = this == ShutdownState.ShuttingDown,
        )
}
