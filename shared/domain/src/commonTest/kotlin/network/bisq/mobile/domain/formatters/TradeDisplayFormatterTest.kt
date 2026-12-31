package network.bisq.mobile.domain.formatters

import kotlin.test.Test
import kotlin.test.assertEquals

class TradeDisplayFormatterTest {
    // 2026-12-17T06:43:00Z
    private val takeOfferDate = 1_797_489_780_000L

    @Test
    fun `take offer date is shown in the viewer's timezone`() {
        assertEquals("Dec 17, 2026  14:43", TradeDisplayFormatter.formatDateTime(takeOfferDate, "Asia/Shanghai"))
        assertEquals("Dec 17, 2026  06:43", TradeDisplayFormatter.formatDateTime(takeOfferDate, "UTC"))
    }
}
