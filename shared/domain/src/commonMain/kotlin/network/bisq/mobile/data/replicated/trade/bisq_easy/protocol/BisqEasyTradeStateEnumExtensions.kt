package network.bisq.mobile.data.replicated.trade.bisq_easy.protocol

/*
 * How a trade ended. Every final state is in exactly one of completed, rejected, cancelled or failed; the
 * `PEER_` variants are the same outcome initiated by the peer.
 */

val BisqEasyTradeStateEnum.isCompleted: Boolean get() = this == BisqEasyTradeStateEnum.BTC_CONFIRMED

val BisqEasyTradeStateEnum.isRejected: Boolean
    get() = this == BisqEasyTradeStateEnum.REJECTED || this == BisqEasyTradeStateEnum.PEER_REJECTED

val BisqEasyTradeStateEnum.isCancelled: Boolean
    get() = this == BisqEasyTradeStateEnum.CANCELLED || this == BisqEasyTradeStateEnum.PEER_CANCELLED

val BisqEasyTradeStateEnum.isFailed: Boolean
    get() = this == BisqEasyTradeStateEnum.FAILED || this == BisqEasyTradeStateEnum.FAILED_AT_PEER

/** Ended by one of the traders: rejected or cancelled. */
val BisqEasyTradeStateEnum.isInterrupted: Boolean get() = isRejected || isCancelled

/** Ended without completing: interrupted or failed. */
val BisqEasyTradeStateEnum.isAborted: Boolean get() = isInterrupted || isFailed
