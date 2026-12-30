package network.bisq.mobile.data.replicated.presentation.open_trades

import io.mockk.mockk
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.contract.BisqEasyContractVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.test.fixtures.testBisqEasyContract
import network.bisq.mobile.test.fixtures.testBisqEasyTradeModel
import java.util.Locale
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Open trades show the contract's values formatted on the viewer's device, as History does. */
class TradeItemPresentationModelFormattingTest {
    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    @BeforeTest
    fun useSpanishDeviceInUtcPlus8() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @AfterTest
    fun restoreDevice() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }

    // The reported trade: 552.00 INR for 0.00013283 BTC, taken 2026-12-17T06:43:00Z
    private val model =
        createModel(
            testBisqEasyContract(
                takeOfferDate = 1_797_489_780_000L,
                market = MarketVO("BTC", "INR", "Bitcoin", "Indian Rupee"),
                baseSideAmount = 13_283L,
                quoteSideAmount = 552_0000L,
                marketPrice = 4_000_000_0000L,
            ),
        )

    @Test
    fun `take offer time is in the device timezone`() {
        assertEquals("Dec 17, 2026  14:43", model.formattedDateTime)
    }

    @Test
    fun `amounts use the device locale`() {
        assertEquals("0,00013283", model.formattedBaseAmount)
        assertEquals("552,00", model.formattedQuoteAmount)
        assertEquals("552,00 INR", model.quoteAmountWithCode)
        assertEquals("0,00013283 BTC", model.baseAmountWithCode)
    }

    @Test
    fun `price is the agreed trade price in the device locale, not the market price`() {
        assertEquals("4.155.687,72 BTC/INR", model.formattedPrice)
    }

    @Test
    fun `raw amounts come from the contract`() {
        assertEquals(13_283L, model.baseAmount)
        assertEquals(552_0000L, model.quoteAmount)
    }

    private fun createModel(contract: BisqEasyContractVO) =
        TradeItemPresentationModel(
            channelModel = null,
            bisqEasyTradeModel = testBisqEasyTradeModel(contract),
            makerUserProfile = createMockUserProfile("maker"),
            takerUserProfile = createMockUserProfile("taker"),
            market = "",
            bitcoinSettlementMethod = "",
            bitcoinSettlementMethodDisplayString = "",
            fiatPaymentMethod = "",
            fiatPaymentMethodDisplayString = "",
            isFiatPaymentMethodCustom = false,
            formattedMyRole = "",
            peersReputationScore = mockk<ReputationScoreVO>(relaxed = true),
        )
}
