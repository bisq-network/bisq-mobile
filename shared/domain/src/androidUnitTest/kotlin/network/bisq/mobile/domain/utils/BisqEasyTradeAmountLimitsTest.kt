package network.bisq.mobile.domain.utils

import io.mockk.every
import io.mockk.mockk
import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.config.TradeAmountLimitsVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Covers the required-reputation-score entry points that resolve their config from the injected
 * [TradeAmountLimitsVO], plus [BisqEasyTradeAmountLimits.isBuyOfferInvalid] for a known, an
 * unknown and a changing score.
 */
class BisqEasyTradeAmountLimitsTest {
    private val market = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")

    private fun marketServiceWithoutPrices(): MarketPriceServiceFacade =
        mockk(relaxed = true) {
            every { findMarketPriceItem(any()) } returns null
            every { findUSDMarketPriceItem() } returns null
        }

    // A priced market service so isBuyOfferInvalid gets past the "required score unavailable"
    // guard and actually compares the score.
    private fun marketServiceWithPrices(): MarketPriceServiceFacade =
        mockk(relaxed = true) {
            every { findMarketPriceItem(any()) } answers {
                val requested = firstArg<MarketVO>()
                MarketPriceItem(requested, with(PriceQuoteVOFactory) { fromPrice(100_00L, requested) }, formattedPrice = "100")
            }
            every { findUSDMarketPriceItem() } answers {
                MarketPriceItem(market, with(PriceQuoteVOFactory) { fromPrice(100_00L, market) }, formattedPrice = "100")
            }
        }

    private fun buildBuyOffer(id: String = "offer-1"): BisqEasyOfferVO =
        BisqEasyOfferVO(
            id = id,
            date = 0L,
            makerNetworkId =
                NetworkIdVO(
                    AddressByTransportTypeMapVO(mapOf()),
                    PubKeyVO(PublicKeyVO("pub"), keyId = "key", hash = "hash", id = "id"),
                ),
            direction = DirectionEnum.BUY,
            market = market,
            amountSpec = QuoteSideRangeAmountSpecVO(minAmount = 10_0000L, maxAmount = 100_0000L),
            priceSpec = FixPriceSpecVO(with(PriceQuoteVOFactory) { fromPrice(100_00L, market) }),
            protocolTypes = emptyList(),
            baseSidePaymentMethodSpecs = emptyList(),
            quoteSidePaymentMethodSpecs = emptyList(),
            offerOptions = emptyList(),
            supportedLanguageCodes = emptyList(),
        )

    private fun buildBuyOfferModel(id: String): OfferItemPresentationModel =
        OfferItemPresentationModel(
            OfferItemPresentationDto(
                bisqEasyOffer = buildBuyOffer(id),
                isMyOffer = false,
                userProfile = createMockUserProfile("Alice"),
                formattedDate = "",
                formattedQuoteAmount =
                    FiatVOFactory.run { from(10_0000L, market.quoteCurrencyCode) }.let { "10 USD" },
                formattedBaseAmount = "",
                formattedPrice = "",
                formattedPriceSpec = "",
                quoteSidePaymentMethods = emptyList(),
                baseSidePaymentMethods = emptyList(),
                reputationScore = ReputationScoreVO(0, 0.0, 0),
            ),
        )

    @Test
    fun `findRequiredReputationScoreForMinOrFixedAmount returns null when market price is unavailable`() {
        val marketPriceServiceFacade = marketServiceWithoutPrices()

        val result =
            BisqEasyTradeAmountLimits.findRequiredReputationScoreForMinOrFixedAmount(
                marketPriceServiceFacade,
                buildBuyOffer(),
                TradeAmountLimitsVO.DEFAULT,
            )

        assertNull(result)
    }

    @Test
    fun `findRequiredReputationScoreForMaxOrFixedAmount returns null when market price is unavailable`() {
        val marketPriceServiceFacade = marketServiceWithoutPrices()

        val result =
            BisqEasyTradeAmountLimits.findRequiredReputationScoreForMaxOrFixedAmount(
                marketPriceServiceFacade,
                buildBuyOffer(),
                TradeAmountLimitsVO.DEFAULT,
            )

        assertNull(result)
    }

    private fun isBuyOfferInvalid(
        id: String,
        myReputation: ReputationScoreVO?,
    ): Boolean =
        BisqEasyTradeAmountLimits.isBuyOfferInvalid(
            item = buildBuyOfferModel(id),
            marketPriceServiceFacade = marketServiceWithPrices(),
            myReputation = myReputation,
            limits = TradeAmountLimitsVO.DEFAULT,
        )

    @Test
    fun `isBuyOfferInvalid returns false when my score clears the required score`() {
        assertFalse(isBuyOfferInvalid("valid-high-score", ReputationScoreVO(Long.MAX_VALUE, 0.0, 0)))
    }

    @Test
    fun `isBuyOfferInvalid returns true when my score is known to be zero`() {
        assertTrue(isBuyOfferInvalid("invalid-zero", ReputationScoreVO(0, 0.0, 0)))
    }

    /** Not loaded yet is not the same as no reputation: taking the offer checks the score again. */
    @Test
    fun `isBuyOfferInvalid returns false while my score is unknown`() {
        assertFalse(isBuyOfferInvalid("unknown-score", myReputation = null))
    }

    /** Each check reads the score it is given, so an offer blocked once is not blocked for good. */
    @Test
    fun `isBuyOfferInvalid follows my score when it grows`() {
        assertTrue(isBuyOfferInvalid("score-grows", ReputationScoreVO(0, 0.0, 0)))

        assertFalse(isBuyOfferInvalid("score-grows", ReputationScoreVO(Long.MAX_VALUE, 0.0, 0)))
    }

    @Test
    fun `isBuyOfferInvalid returns false when the required score is unavailable`() {
        val isInvalid =
            BisqEasyTradeAmountLimits.isBuyOfferInvalid(
                item = buildBuyOfferModel("no-prices"),
                marketPriceServiceFacade = marketServiceWithoutPrices(),
                myReputation = ReputationScoreVO(0, 0.0, 0),
                limits = TradeAmountLimitsVO.DEFAULT,
            )

        assertFalse(isInvalid)
    }
}
