package network.bisq.mobile.presentation.trade.trade_detail

import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage

@ExcludeFromCoverage
sealed interface OpenTradeUiAction {
    data object OnOpenChat : OpenTradeUiAction

    data object OnOpenSupportChannel : OpenTradeUiAction

    data object OnOpenUndoIgnoreDialog : OpenTradeUiAction

    data object OnDismissUndoIgnoreDialog : OpenTradeUiAction

    data object OnConfirmUndoIgnoreUser : OpenTradeUiAction

    data object OnDismissTradeNotFoundDialog : OpenTradeUiAction

    data object OnBackPressed : OpenTradeUiAction
}
