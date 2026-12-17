package network.bisq.mobile.presentation.trade.trade_detail.states.common

sealed interface MainChain3bUiAction {
    /** The call-to-action button: asks first when the transaction amount differs from the trade amount. */
    data object OnCtaClick : MainChain3bUiAction

    data object OnAmountNotMatchingDialogDismiss : MainChain3bUiAction

    /** Completes the trade, e.g. from the amount-mismatch dialog. */
    data object OnCompleteTrade : MainChain3bUiAction
}
