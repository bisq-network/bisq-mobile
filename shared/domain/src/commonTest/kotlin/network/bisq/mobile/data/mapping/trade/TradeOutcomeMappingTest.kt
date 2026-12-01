package network.bisq.mobile.data.mapping.trade

import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.domain.model.trade.TradeOutcome
import kotlin.test.Test
import kotlin.test.assertEquals

class TradeOutcomeMappingTest {
    @Test
    fun `each end state maps to its outcome`() {
        assertEquals(TradeOutcome.COMPLETED, BisqEasyTradeStateEnum.BTC_CONFIRMED.toTradeOutcome())
        assertEquals(TradeOutcome.CANCELLED, BisqEasyTradeStateEnum.CANCELLED.toTradeOutcome())
        assertEquals(TradeOutcome.CANCELLED, BisqEasyTradeStateEnum.PEER_CANCELLED.toTradeOutcome())
        assertEquals(TradeOutcome.REJECTED, BisqEasyTradeStateEnum.REJECTED.toTradeOutcome())
        assertEquals(TradeOutcome.REJECTED, BisqEasyTradeStateEnum.PEER_REJECTED.toTradeOutcome())
        assertEquals(TradeOutcome.FAILED, BisqEasyTradeStateEnum.FAILED.toTradeOutcome())
        assertEquals(TradeOutcome.FAILED, BisqEasyTradeStateEnum.FAILED_AT_PEER.toTradeOutcome())
    }

    /** A closed trade is always in an end state; anything else is unexpected and reads as failed. */
    @Test
    fun `a state that is not an end state maps to failed`() {
        BisqEasyTradeStateEnum.entries.filterNot { it.isFinalState }.forEach { state ->
            assertEquals(TradeOutcome.FAILED, state.toTradeOutcome(), "$state")
        }
    }
}
