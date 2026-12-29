@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.trade_completed
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButtonType
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqTextFieldV0
import network.bisq.mobile.presentation.common.ui.components.atoms.BtcSatsStyle
import network.bisq.mobile.presentation.common.ui.components.atoms.BtcSatsText
import network.bisq.mobile.presentation.common.ui.components.atoms.CircularLoadingImage
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle

@Composable
fun State4(
    presenter: State4Presenter,
) {
    RememberPresenterLifecycle(presenter)

    val uiState by presenter.uiState.collectAsState()

    State4Content(
        uiState = uiState,
        onAction = presenter::onAction,
    )
}

@Composable
fun State4Content(
    uiState: State4UiState,
    onAction: (State4UiAction) -> Unit,
) {
    val trade = uiState.trade ?: return

    Column {
        BisqGap.V1()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularLoadingImage(
                image = Res.drawable.trade_completed,
                isLoading = true,
            )
            // Trade was successfully completed
            BisqText.H5Light("bisqEasy.tradeCompleted.title".i18n())
        }

        Column {
            BisqGap.V2()

            BtcSatsText(
                trade.formattedBaseAmount,
                label = uiState.myDirectionLabel,
                style = BtcSatsStyle.TextField,
            )
            BisqGap.VHalf()

            BisqTextFieldV0(
                label = uiState.myOutcomeLabel,
                value = trade.quoteAmountWithCode,
                enabled = false,
            )

            BisqGap.V2()
            TradeCompletedActions(
                exportLabel = "bisqEasy.tradeState.info.phase4.exportTrade".i18n(), // Export trade data
                closeLabel = "bisqEasy.tradeState.info.phase4.leaveChannel".i18n(), // Close trade
                onExportClick = { onAction(State4UiAction.OnExportTradeClick) },
                onCloseClick = { onAction(State4UiAction.OnCloseTradeClick) },
            )
        }
    }
}

/**
 * Keeps both buttons on one line, export first, at the same height. Each may take at most half the
 * width, so a long translation wraps between words inside its own button instead of squeezing the other one.
 */
@Composable
private fun TradeCompletedActions(
    exportLabel: String,
    closeLabel: String,
    onExportClick: () -> Unit,
    onCloseClick: () -> Unit,
) {
    // The default 2x horizontal padding leaves too little room for long single words on narrow phones.
    val compactPadding =
        PaddingValues(
            horizontal = BisqUIConstants.ScreenPadding,
            vertical = BisqUIConstants.ScreenPaddingHalf,
        )
    // Intrinsic height lets the shorter button stretch to match the one whose label wraps.
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(BisqUIConstants.ScreenPadding, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BisqButton(
            text = exportLabel,
            type = BisqButtonType.Grey,
            onClick = onExportClick,
            modifier = Modifier.weight(1f, fill = false).fillMaxHeight(),
            padding = compactPadding,
        )
        BisqButton(
            text = closeLabel,
            onClick = onCloseClick,
            modifier = Modifier.weight(1f, fill = false).fillMaxHeight(),
            padding = compactPadding,
        )
    }
}

@Composable
private fun TradeCompletedActionsPreview(
    exportLabel: String,
    closeLabel: String,
) {
    BisqTheme.Preview {
        TradeCompletedActions(
            exportLabel = exportLabel,
            closeLabel = closeLabel,
            onExportClick = {},
            onCloseClick = {},
        )
    }
}

@ExcludeFromCoverage
@Preview(widthDp = 300)
@Composable
private fun TradeCompletedActions_EnglishNarrowPreview() {
    TradeCompletedActionsPreview(exportLabel = "Export trade data", closeLabel = "Close trade")
}

@ExcludeFromCoverage
@Preview(widthDp = 300)
@Composable
private fun TradeCompletedActions_SpanishNarrowPreview() {
    TradeCompletedActionsPreview(exportLabel = "Exportar datos de comercio", closeLabel = "Cerrar comercio")
}

@ExcludeFromCoverage
@Preview(widthDp = 300)
@Composable
private fun TradeCompletedActions_GermanNarrowPreview() {
    TradeCompletedActionsPreview(exportLabel = "Handelsdaten exportieren", closeLabel = "Handel schließen")
}

@ExcludeFromCoverage
@Preview(widthDp = 300)
@Composable
private fun TradeCompletedActions_PortugueseNarrowPreview() {
    TradeCompletedActionsPreview(exportLabel = "Exportar dados da negociação", closeLabel = "Fechar negociação")
}

@ExcludeFromCoverage
@Preview(widthDp = 400)
@Composable
private fun TradeCompletedActions_SpanishWidePreview() {
    TradeCompletedActionsPreview(exportLabel = "Exportar datos de comercio", closeLabel = "Cerrar comercio")
}
