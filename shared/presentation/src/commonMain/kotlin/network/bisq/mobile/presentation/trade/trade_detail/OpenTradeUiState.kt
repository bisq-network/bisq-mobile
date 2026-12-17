package network.bisq.mobile.presentation.trade.trade_detail

import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeMessage
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel

/**
 * State of the open trade screen. [trade] is null until the route's trade resolves from the synced open
 * trades. The undo-ignore button's enabled flag is a guard and stays a separate flow on the presenter.
 */
data class OpenTradeUiState(
    val trade: TradeItemPresentationModel? = null,
    val isTradeAbortedBoxVisible: Boolean = false,
    val isTradeProcessBoxVisible: Boolean = false,
    val isInMediation: Boolean = false,
    val isTradeOutOfSync: Boolean = false,
    val isSupportChannelAvailable: Boolean = false,
    val showTradeNotFoundDialog: Boolean = false,
    val newMsgCount: Int = 0,
    val lastChatMsg: BisqEasyOpenTradeMessage? = null,
    val isUserIgnored: Boolean = false,
    val showUndoIgnoreDialog: Boolean = false,
)
