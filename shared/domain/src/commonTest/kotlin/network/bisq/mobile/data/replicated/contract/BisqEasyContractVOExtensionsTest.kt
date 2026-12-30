package network.bisq.mobile.data.replicated.contract

import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.contract.BisqEasyContractVOExtensions.priceQuote
import network.bisq.mobile.test.fixtures.testBisqEasyContract
import kotlin.test.Test
import kotlin.test.assertEquals

class BisqEasyContractVOExtensionsTest {
    private val inrMarket = MarketVO("BTC", "INR", "Bitcoin", "Indian Rupee")

    @Test
    fun `price quote is the quote amount divided by the base amount`() {
        // 552.00 INR for 0.00013283 BTC
        val contract = testBisqEasyContract(market = inrMarket, baseSideAmount = 13_283L, quoteSideAmount = 552_0000L)

        val quote = contract.priceQuote

        assertEquals(41_556_877_211L, quote.value)
        assertEquals(4, quote.precision)
        assertEquals(2, quote.lowPrecision)
        assertEquals("BTC", quote.market.baseCurrencyCode)
        assertEquals("INR", quote.market.quoteCurrencyCode)
    }

    @Test
    fun `price quote ignores the market price recorded at take time`() {
        val contract =
            testBisqEasyContract(
                baseSideAmount = 1_000_000L,
                quoteSideAmount = 500_0000L,
                marketPrice = 61_234_0000L,
            )

        assertEquals(50_000_0000L, contract.priceQuote.value)
    }
}
