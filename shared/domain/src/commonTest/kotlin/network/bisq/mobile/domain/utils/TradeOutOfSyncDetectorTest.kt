package network.bisq.mobile.domain.utils

import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.domain.utils.TradeOutOfSyncDetector.OUT_OF_SYNC_THRESHOLD_MS
import network.bisq.mobile.test.fixtures.testBisqEasyContract
import network.bisq.mobile.test.fixtures.testBisqEasyTradeModel
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TradeOutOfSyncDetectorTest {
    private companion object {
        const val TAKE_OFFER_DATE = 1_000_000L
    }

    @Test
    fun `a trade in INIT past the threshold is out of sync`() {
        val trade = createTradeModel(BisqEasyTradeStateEnum.INIT)

        assertTrue(TradeOutOfSyncDetector.isOutOfSync(trade, nowMs = TAKE_OFFER_DATE + OUT_OF_SYNC_THRESHOLD_MS + 1))
    }

    @Test
    fun `a trade in INIT within the threshold is not out of sync`() {
        val trade = createTradeModel(BisqEasyTradeStateEnum.INIT)

        assertFalse(TradeOutOfSyncDetector.isOutOfSync(trade, nowMs = TAKE_OFFER_DATE + OUT_OF_SYNC_THRESHOLD_MS))
    }

    @Test
    fun `a trade past the threshold but out of INIT is not out of sync`() {
        val trade = createTradeModel(BisqEasyTradeStateEnum.TAKER_SENT_TAKE_OFFER_REQUEST)

        assertFalse(TradeOutOfSyncDetector.isOutOfSync(trade, nowMs = TAKE_OFFER_DATE + OUT_OF_SYNC_THRESHOLD_MS + 1))
    }

    @Test
    fun `a stuck trade leaving INIT stops being out of sync`() {
        val trade = createTradeModel(BisqEasyTradeStateEnum.INIT)
        val now = TAKE_OFFER_DATE + OUT_OF_SYNC_THRESHOLD_MS + 1

        assertTrue(TradeOutOfSyncDetector.isOutOfSync(trade, nowMs = now))

        trade.setTradeState(BisqEasyTradeStateEnum.REJECTED)

        assertFalse(TradeOutOfSyncDetector.isOutOfSync(trade, nowMs = now))
    }

    private fun createTradeModel(tradeState: BisqEasyTradeStateEnum): BisqEasyTradeModel = testBisqEasyTradeModel(testBisqEasyContract(takeOfferDate = TAKE_OFFER_DATE), tradeState)
}
