package network.bisq.mobile.data.service.offers

import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.BaseSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.FloatPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.MarketPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVOExtensions.getPriceQuoteVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.domain.formatters.AmountFormatter
import network.bisq.mobile.domain.formatters.PriceQuoteFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ClientOffersServiceFacadeIntegrationTest {
    private fun buildDto(
        id: String,
        market: MarketVO,
        amountMinor: Long,
        amountSpec: Any,
        priceSpec: Any,
        formattedPrice: String = "INIT",
        formattedBaseAmount: String = "INIT",
    ): OfferItemPresentationDto {
        val makerNetworkId =
            NetworkIdVO(
                AddressByTransportTypeMapVO(mapOf()),
                PubKeyVO(PublicKeyVO("pub"), keyId = "key", hash = "hash", id = "id"),
            )
        val offer =
            BisqEasyOfferVO(
                id = id,
                date = 0L,
                makerNetworkId = makerNetworkId,
                direction = DirectionEnum.BUY,
                market = market,
                amountSpec =
                    when (amountSpec) {
                        is BaseSideFixedAmountSpecVO -> amountSpec
                        is QuoteSideFixedAmountSpecVO -> amountSpec
                        else -> QuoteSideFixedAmountSpecVO(amountMinor)
                    },
                priceSpec =
                    when (priceSpec) {
                        is FixPriceSpecVO -> priceSpec
                        is FloatPriceSpecVO -> priceSpec
                        is MarketPriceSpecVO -> priceSpec
                        else -> FixPriceSpecVO(PriceQuoteVOFactory.fromPrice(100_00L, market))
                    },
                protocolTypes = emptyList(),
                baseSidePaymentMethodSpecs = emptyList(),
                quoteSidePaymentMethodSpecs = emptyList(),
                offerOptions = emptyList(),
                supportedLanguageCodes = emptyList(),
            )
        val formattedQuoteAmount =
            AmountFormatter.formatAmount(
                FiatVOFactory.run { from(amountMinor, market.quoteCurrencyCode) },
                useLowPrecision = true,
                withCode = true,
            )
        return OfferItemPresentationDto(
            bisqEasyOffer = offer,
            isMyOffer = false,
            userProfile =
                createMockUserProfile("Alice"),
            formattedDate = "",
            formattedQuoteAmount = formattedQuoteAmount,
            formattedBaseAmount = formattedBaseAmount,
            formattedPrice = formattedPrice,
            formattedPriceSpec = "",
            quoteSidePaymentMethods = emptyList(),
            baseSidePaymentMethods = emptyList(),
            reputationScore =
                ReputationScoreVO(0, 0.0, 0),
        )
    }

    @Test
    fun market_price_change_updates_client_models() {
        val market = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val initialMarketPrice = PriceQuoteVOFactory.fromPrice(100_00L, market)
        val updatedMarketPrice = PriceQuoteVOFactory.fromPrice(110_00L, market)

        val floatSpec = FloatPriceSpecVO(0.10)
        val marketSpec = MarketPriceSpecVO()
        val fixedSpec = FixPriceSpecVO(initialMarketPrice)

        val modelFloat =
            OfferItemPresentationModel(
                buildDto(
                    "float",
                    market,
                    100_00L,
                    QuoteSideFixedAmountSpecVO(100_00L),
                    floatSpec,
                ),
            )
        val modelMarket =
            OfferItemPresentationModel(
                buildDto(
                    "market",
                    market,
                    100_00L,
                    QuoteSideFixedAmountSpecVO(100_00L),
                    marketSpec,
                ),
            )
        val modelFixed =
            OfferItemPresentationModel(
                buildDto(
                    "fixed",
                    market,
                    100_00L,
                    QuoteSideFixedAmountSpecVO(100_00L),
                    fixedSpec,
                ),
            )

        val offers = listOf(modelFloat, modelMarket, modelFixed)
        val fixedPriceBeforeTick = modelFixed.formattedPrice.value
        val updatedMarketItem =
            MarketPriceItem(
                market,
                updatedMarketPrice,
                PriceQuoteFormatter.format(updatedMarketPrice, true, true),
            )

        OfferFormattingUtil.updateOffersFormattedValues(offers, updatedMarketItem)

        val expectedMarketPrice = PriceQuoteFormatter.format(updatedMarketItem.priceQuote, true, true)
        val expectedFloatPrice = PriceQuoteFormatter.format(floatSpec.getPriceQuoteVO(updatedMarketItem), true, true)

        assertEquals(expectedMarketPrice, modelMarket.formattedPrice.value)
        assertEquals(expectedFloatPrice, modelFloat.formattedPrice.value)
        assertNotEquals("INIT", modelMarket.formattedBaseAmount.value)
        assertNotEquals("INIT", modelFloat.formattedBaseAmount.value)
        assertEquals(fixedPriceBeforeTick, modelFixed.formattedPrice.value)
    }

    @Test
    fun market_price_of_another_market_does_not_reformat_an_offer() {
        val usd = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val brl = MarketVO("BTC", "BRL", "Bitcoin", "Brazilian Real")
        val usdPrice = PriceQuoteVOFactory.fromPrice(100_000_0000L, usd)
        val brlOffer =
            OfferItemPresentationModel(
                buildDto("brl-float", brl, 500_0000L, QuoteSideFixedAmountSpecVO(500_0000L), FloatPriceSpecVO(0.0)),
            )

        // A market switch can publish BRL offers while the selected market price is still USD's
        OfferFormattingUtil.updateOffersFormattedValues(
            listOf(brlOffer),
            MarketPriceItem(usd, usdPrice, PriceQuoteFormatter.format(usdPrice, true, true)),
        )

        assertEquals("INIT", brlOffer.formattedPrice.value)
        assertEquals("INIT", brlOffer.formattedBaseAmount.value)
    }

    @Test
    fun base_side_fixed_amount_is_not_reformatted_on_market_tick() {
        val market = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val updatedMarketPrice = PriceQuoteVOFactory.fromPrice(120_00L, market)

        // Base-side fixed amount should remain unchanged even if price moves
        val amt = BaseSideFixedAmountSpecVO(1_0000L) // 0.0001 BTC in minor units
        val marketSpec = MarketPriceSpecVO()

        val model =
            OfferItemPresentationModel(
                buildDto(
                    id = "base-fixed",
                    market = market,
                    amountMinor = 100_00L,
                    amountSpec = amt,
                    priceSpec = marketSpec,
                ),
            )

        val previousBase = model.formattedBaseAmount.value

        OfferFormattingUtil.updateOffersFormattedValues(
            listOf(model),
            MarketPriceItem(
                market,
                updatedMarketPrice,
                PriceQuoteFormatter.format(updatedMarketPrice, true, true),
            ),
        )

        // Price updates (since price spec is market), but base amount remains previous
        assertNotEquals("INIT", model.formattedPrice.value)
        assertEquals(previousBase, model.formattedBaseAmount.value)
    }

    @Test
    fun quote_side_range_amount_is_reformatted_on_market_tick() {
        val market = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val updatedMarketPrice = PriceQuoteVOFactory.fromPrice(130_00L, market)

        val amountSpec =
            QuoteSideRangeAmountSpecVO(
                minAmount = 50_00L,
                maxAmount = 150_00L,
            )
        val priceSpec = MarketPriceSpecVO()

        val model =
            OfferItemPresentationModel(
                buildDto(
                    id = "quote-range",
                    market = market,
                    amountMinor = 100_00L,
                    amountSpec = amountSpec,
                    priceSpec = priceSpec,
                ),
            )

        OfferFormattingUtil.updateOffersFormattedValues(
            listOf(model),
            MarketPriceItem(
                market,
                updatedMarketPrice,
                PriceQuoteFormatter.format(updatedMarketPrice, true, true),
            ),
        )

        // Expect base amount string to be updated from INIT
        assertNotEquals("INIT", model.formattedBaseAmount.value)
    }

    @Test
    fun market_price_with_other_market_names_still_reformats_an_offer() {
        val offerMarket = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val priceMarket = MarketVO("BTC", "USD")
        val price = PriceQuoteVOFactory.fromPrice(100_000_0000L, priceMarket)
        val offer =
            OfferItemPresentationModel(
                buildDto("usd-float", offerMarket, 500_0000L, QuoteSideFixedAmountSpecVO(500_0000L), FloatPriceSpecVO(0.0)),
            )

        OfferFormattingUtil.updateOffersFormattedValues(
            listOf(offer),
            MarketPriceItem(priceMarket, price, PriceQuoteFormatter.format(price, true, true)),
        )

        assertNotEquals("INIT", offer.formattedPrice.value)
    }
}
