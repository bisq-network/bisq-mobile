package network.bisq.mobile.domain.formatters

import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.contract.BisqEasyContractVOExtensions.priceQuote
import network.bisq.mobile.test.fixtures.testBisqEasyContract
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Amounts follow the viewer's locale (JVM default locale here), not the node's. */
class TradeDisplayFormatterLocaleTest {
    private lateinit var originalLocale: Locale

    // 552.00 INR for 0.00013283 BTC
    private val contract =
        testBisqEasyContract(
            market = MarketVO("BTC", "INR", "Bitcoin", "Indian Rupee"),
            baseSideAmount = 13_283L,
            quoteSideAmount = 552_0000L,
        )

    @BeforeTest
    fun saveLocale() {
        originalLocale = Locale.getDefault()
    }

    @AfterTest
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `amounts and price use the spanish separators`() {
        Locale.setDefault(Locale.forLanguageTag("es-ES"))

        assertEquals("0,00013283", TradeDisplayFormatter.formatBaseAmount(contract.baseSideAmount))
        assertEquals("552,00", TradeDisplayFormatter.formatQuoteAmount(contract.quoteSideAmount))
        assertEquals("4.155.687,72", PriceFormatter.format(contract.priceQuote))
    }

    @Test
    fun `amounts and price use the english separators`() {
        Locale.setDefault(Locale.US)

        assertEquals("0.00013283", TradeDisplayFormatter.formatBaseAmount(contract.baseSideAmount))
        assertEquals("552.00", TradeDisplayFormatter.formatQuoteAmount(contract.quoteSideAmount))
        assertEquals("4,155,687.72", PriceFormatter.format(contract.priceQuote))
    }
}
