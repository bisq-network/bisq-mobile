package network.bisq.mobile.data.replicated.presentation.offerbook

import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.AmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.FloatPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVO
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.offers.OfferFormattingUtil
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Offers show values formatted on the viewer's device, not the strings a trusted node formatted. */
class OfferItemPresentationModelFormattingTest {
    private lateinit var originalLocale: Locale
    private val inr = MarketVO("BTC", "INR", "Bitcoin", "Indian Rupee")

    @BeforeTest
    fun useSpanishDevice() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
    }

    @AfterTest
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `quote amount uses the device locale`() {
        val model = OfferItemPresentationModel(dto(QuoteSideFixedAmountSpecVO(552_0000L), fixedPrice(4_155_687_7200L)))

        assertEquals("552,00 INR", model.formattedQuoteAmount)
    }

    @Test
    fun `quote amount range uses the device locale`() {
        val model = OfferItemPresentationModel(dto(QuoteSideRangeAmountSpecVO(100_0000L, 1_500_0000L), fixedPrice(4_155_687_7200L)))

        assertEquals("100,00 - 1.500,00 INR", model.formattedQuoteAmount)
    }

    @Test
    fun `fixed price and its base amount come from the price spec`() {
        val model = OfferItemPresentationModel(dto(QuoteSideFixedAmountSpecVO(552_0000L), fixedPrice(4_155_687_7200L)))

        assertEquals("4.155.687,72 BTC/INR", model.formattedPrice.value)
        assertEquals("0,00013283 BTC", model.formattedBaseAmount.value)
    }

    @Test
    fun `a market dependent price keeps the given value until a market price is applied`() {
        val model = OfferItemPresentationModel(dto(QuoteSideFixedAmountSpecVO(552_0000L), FloatPriceSpecVO(0.01)))

        assertEquals(NODE_PRICE, model.formattedPrice.value)
        assertEquals(NODE_BASE_AMOUNT, model.formattedBaseAmount.value)
    }

    @Test
    fun `a zero fixed price falls back to the given values instead of failing`() {
        val model = OfferItemPresentationModel(dto(QuoteSideFixedAmountSpecVO(552_0000L), fixedPrice(0L)))

        assertEquals(NODE_BASE_AMOUNT, model.formattedBaseAmount.value)
    }

    @Test
    fun `a fixed price follows a language applied after the offer arrived`() {
        // Offers can arrive before the client applies the language setting it loads from the node
        Locale.setDefault(Locale.US)
        val model = OfferItemPresentationModel(dto(QuoteSideFixedAmountSpecVO(552_0000L), fixedPrice(4_155_687_7200L)))
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        val usdPrice = PriceQuoteVOFactory.fromPrice(95_000_0000L, MarketVO("BTC", "USD"))

        // Any market price update, even another market's, reformats it from its own price
        OfferFormattingUtil.updateOffersFormattedValues(listOf(model), MarketPriceItem(usdPrice.market, usdPrice, ""))

        assertEquals("4.155.687,72 BTC/INR", model.formattedPrice.value)
        assertEquals("0,00013283 BTC", model.formattedBaseAmount.value)
    }

    private fun fixedPrice(value: Long) = FixPriceSpecVO(PriceQuoteVOFactory.fromPrice(value, inr))

    private fun dto(
        amountSpec: AmountSpecVO,
        priceSpec: PriceSpecVO,
    ): OfferItemPresentationDto {
        val makerNetworkId =
            NetworkIdVO(
                AddressByTransportTypeMapVO(mapOf()),
                PubKeyVO(PublicKeyVO("pub"), keyId = "key", hash = "hash", id = "id"),
            )
        val offer =
            BisqEasyOfferVO(
                id = "offer-1",
                date = 0L,
                makerNetworkId = makerNetworkId,
                direction = DirectionEnum.BUY,
                market = inr,
                amountSpec = amountSpec,
                priceSpec = priceSpec,
                protocolTypes = emptyList(),
                baseSidePaymentMethodSpecs = emptyList(),
                quoteSidePaymentMethodSpecs = emptyList(),
                offerOptions = emptyList(),
                supportedLanguageCodes = emptyList(),
            )
        // What a node in another locale sends
        return OfferItemPresentationDto(
            bisqEasyOffer = offer,
            isMyOffer = false,
            userProfile = createMockUserProfile("Alice"),
            formattedDate = "Dec 17, 2026 at 6:43 AM",
            formattedQuoteAmount = "552.00 INR",
            formattedBaseAmount = NODE_BASE_AMOUNT,
            formattedPrice = NODE_PRICE,
            formattedPriceSpec = "Fixed price",
            quoteSidePaymentMethods = emptyList(),
            baseSidePaymentMethods = emptyList(),
            reputationScore = ReputationScoreVO(0, 0.0, 0),
        )
    }

    private companion object {
        const val NODE_PRICE = "4155687.72 BTC/INR"
        const val NODE_BASE_AMOUNT = "0.00013283 BTC"
    }
}
