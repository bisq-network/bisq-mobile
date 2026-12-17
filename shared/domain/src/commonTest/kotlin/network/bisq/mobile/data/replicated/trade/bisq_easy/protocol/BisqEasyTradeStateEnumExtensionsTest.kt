package network.bisq.mobile.data.replicated.trade.bisq_easy.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class BisqEasyTradeStateEnumExtensionsTest {
    @Test
    fun `each end state belongs to exactly one category`() {
        assertEquals(setOf(BisqEasyTradeStateEnum.BTC_CONFIRMED), BisqEasyTradeStateEnum.entries.filter { it.isCompleted }.toSet())
        assertEquals(
            setOf(BisqEasyTradeStateEnum.REJECTED, BisqEasyTradeStateEnum.PEER_REJECTED),
            BisqEasyTradeStateEnum.entries.filter { it.isRejected }.toSet(),
        )
        assertEquals(
            setOf(BisqEasyTradeStateEnum.CANCELLED, BisqEasyTradeStateEnum.PEER_CANCELLED),
            BisqEasyTradeStateEnum.entries.filter { it.isCancelled }.toSet(),
        )
        assertEquals(
            setOf(BisqEasyTradeStateEnum.FAILED, BisqEasyTradeStateEnum.FAILED_AT_PEER),
            BisqEasyTradeStateEnum.entries.filter { it.isFailed }.toSet(),
        )
    }

    @Test
    fun `interrupted means rejected or cancelled and aborted adds failed`() {
        BisqEasyTradeStateEnum.entries.forEach { state ->
            assertEquals(state.isRejected || state.isCancelled, state.isInterrupted, "$state")
            assertEquals(state.isInterrupted || state.isFailed, state.isAborted, "$state")
        }
    }

    /** The categories cover exactly the states the protocol marks final, so a new end state cannot slip past them. */
    @Test
    fun `completed and aborted together are exactly the final states`() {
        BisqEasyTradeStateEnum.entries.forEach { state ->
            assertEquals(state.isFinalState, state.isCompleted || state.isAborted, "$state")
        }
    }
}
