package network.bisq.mobile.presentation.trade.trade_detail

import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage

@ExcludeFromCoverage
sealed interface TradeDetailsHeaderUiAction {
    data object ToggleHeader : TradeDetailsHeaderUiAction

    data object OpenInterruptionConfirmationDialog : TradeDetailsHeaderUiAction

    data object OpenMediationConfirmationDialog : TradeDetailsHeaderUiAction

    data object OpenPeerProfile : TradeDetailsHeaderUiAction

    data object DismissInterruptionConfirmationDialog : TradeDetailsHeaderUiAction

    /** [confirmedCloseType] is the type the dialog showed when the user confirmed. */
    data class ConfirmInterruptTrade(
        val confirmedCloseType: TradeDetailsHeaderPresenter.TradeCloseType?,
        val reason: AnalyticsEvent.Trade.InterruptReason = AnalyticsEvent.Trade.InterruptReason.UNSPECIFIED,
    ) : TradeDetailsHeaderUiAction

    data object DismissMediationConfirmationDialog : TradeDetailsHeaderUiAction

    data object ConfirmOpenMediation : TradeDetailsHeaderUiAction

    data object DismissMediationError : TradeDetailsHeaderUiAction
}
