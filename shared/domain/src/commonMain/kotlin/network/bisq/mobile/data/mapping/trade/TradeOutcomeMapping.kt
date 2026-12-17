package network.bisq.mobile.data.mapping.trade

import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.isCancelled
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.isCompleted
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.isRejected
import network.bisq.mobile.domain.model.trade.TradeOutcome

fun BisqEasyTradeStateEnum.toTradeOutcome(): TradeOutcome =
    when {
        isCompleted -> TradeOutcome.COMPLETED
        isCancelled -> TradeOutcome.CANCELLED
        isRejected -> TradeOutcome.REJECTED
        // Failed, or a state a closed trade should never be in.
        else -> TradeOutcome.FAILED
    }
