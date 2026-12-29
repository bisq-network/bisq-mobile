package network.bisq.mobile.presentation.shutdown

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.i18n.i18nPlural
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.WarningIconFilled
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.BisqDialog
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.ConfirmationDialog
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage

@Composable
fun ShutdownDialog(presenter: ShutdownDialogPresenter) {
    val uiState by presenter.uiState.collectAsState()
    ShutdownDialogContent(uiState = uiState, onAction = presenter::onAction)
}

@Composable
fun ShutdownDialogContent(
    uiState: ShutdownDialogUiState,
    onAction: (ShutdownDialogUiAction) -> Unit,
) {
    when {
        uiState.isShuttingDown -> ShuttingDownDialog()
        uiState.isConfirming -> ShutdownConfirmation(uiState.appVariant, uiState.activeTradeCount, onAction)
    }
}

@Composable
private fun ShutdownConfirmation(
    appVariant: AppVariant,
    activeTradeCount: Int?,
    onAction: (ShutdownDialogUiAction) -> Unit,
) {
    val variantKey = if (appVariant == AppVariant.NODE) "node" else "connect"
    val message =
        if (activeTradeCount == null) {
            "mobile.shutdown.confirm.body.loading.$variantKey".i18n()
        } else {
            "mobile.shutdown.confirm.body.$variantKey".i18nPlural(activeTradeCount)
        }
    // Keeping the app running is the safe choice, so it takes the primary button; tapping outside
    // the dialog keeps it running too.
    ConfirmationDialog(
        headline = "mobile.shutdown.confirm.title.$variantKey".i18n(),
        headlineColor = BisqTheme.colors.warning,
        headlineLeftIcon = { WarningIconFilled() },
        message = message,
        confirmButtonText = "mobile.shutdown.confirm.keepRunning".i18n(),
        dismissButtonText = "mobile.shutdown.confirm.shutdown".i18n(),
        verticalButtonPlacement = true,
        onConfirm = { onAction(ShutdownDialogUiAction.OnKeepRunningClick) },
        onDismiss = { fromButton ->
            onAction(if (fromButton) ShutdownDialogUiAction.OnShutdownClick else ShutdownDialogUiAction.OnKeepRunningClick)
        },
    )
}

@Composable
private fun ShuttingDownDialog() {
    BisqDialog(dismissOnClickOutside = false) {
        CircularProgressIndicator(
            color = BisqTheme.colors.primary,
            strokeWidth = 2.dp,
        )
        BisqGap.V2()
        BisqText.BaseLight("mobile.shutdown.inProgress".i18n())
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun ShutdownConfirmationNodePreview() {
    BisqTheme.Preview {
        ShutdownDialogContent(
            uiState = ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true, activeTradeCount = 2),
            onAction = {},
        )
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun ShutdownConfirmationConnectSingleTradePreview() {
    BisqTheme.Preview {
        ShutdownDialogContent(
            uiState = ShutdownDialogUiState(appVariant = AppVariant.CONNECT, isConfirming = true, activeTradeCount = 1),
            onAction = {},
        )
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun ShutdownConfirmationTradesLoadingPreview() {
    BisqTheme.Preview {
        ShutdownDialogContent(
            uiState = ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true),
            onAction = {},
        )
    }
}

@ExcludeFromCoverage
@Preview
@Composable
private fun ShuttingDownPreview() {
    BisqTheme.Preview {
        ShutdownDialogContent(
            uiState = ShutdownDialogUiState(isShuttingDown = true),
            onAction = {},
        )
    }
}
