package network.bisq.mobile.data.service.offers

import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory.from
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOExtensions.toBaseSideMonetary
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVOExtensions.getPriceQuoteVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.domain.formatters.AmountFormatter
import network.bisq.mobile.domain.formatters.PriceFormatter

/**
 * Offer display formatting, on the viewer's device. The model formats what does not depend on the
 * market price when it is built; the Node and Client facades update prices and base amounts when
 * the market price ticks.
 *
 * Behavior:
 * - Market and float prices are updated only from the market price of the offer's own market
 * - Fixed prices are reformatted from their own quote, so they follow the current locale
 * - On any error, previous formatted values are retained (callers should log if needed)
 */
object OfferFormattingUtil {
    /**
     * Quote amount or range with currency code, e.g. "552.00 INR" or "100.00 - 1,500.00 INR". Null for
     * a base-side amount spec: its amount is in BTC and its quote amount depends on the price.
     */
    fun formatQuoteAmount(offer: BisqEasyOfferVO): String? {
        val code = offer.market.quoteCurrencyCode
        return when (val amountSpec = offer.amountSpec) {
            is QuoteSideFixedAmountSpecVO -> AmountFormatter.formatAmount(FiatVOFactory.from(amountSpec.amount, code), true, true)
            is QuoteSideRangeAmountSpecVO ->
                AmountFormatter.formatRangeAmount(
                    FiatVOFactory.from(amountSpec.minAmount, code),
                    FiatVOFactory.from(amountSpec.maxAmount, code),
                    true,
                    true,
                )
            else -> null
        }
    }

    /** Price per BTC with market codes, e.g. "4,155,687.72 BTC/INR", whatever base amount the quote has. */
    fun formatPrice(priceQuote: PriceQuoteVO): String = PriceFormatter.formatWithCode(priceQuote, useLowPrecision = true)

    /**
     * BTC amount or range the quote amount buys at [priceQuote], e.g. "0.00013283 BTC". Null for a
     * base-side amount spec, which does not depend on the price.
     */
    fun formatBaseAmount(
        offer: BisqEasyOfferVO,
        priceQuote: PriceQuoteVO,
    ): String? {
        val code = offer.market.quoteCurrencyCode
        return when (val amountSpec = offer.amountSpec) {
            is QuoteSideFixedAmountSpecVO ->
                AmountFormatter.formatAmount(
                    priceQuote.toBaseSideMonetary(FiatVOFactory.from(amountSpec.amount, code)),
                    useLowPrecision = false,
                    withCode = true,
                )
            is QuoteSideRangeAmountSpecVO ->
                AmountFormatter.formatRangeAmount(
                    priceQuote.toBaseSideMonetary(FiatVOFactory.from(amountSpec.minAmount, code)),
                    priceQuote.toBaseSideMonetary(FiatVOFactory.from(amountSpec.maxAmount, code)),
                    useLowPrecision = false,
                    withCode = true,
                )
            else -> null
        }
    }

    fun updateOffersFormattedValues(
        offers: List<OfferItemPresentationModel>,
        marketItem: MarketPriceItem,
    ) {
        offers.forEach { model ->
            val offerVO = model.bisqEasyOffer
            val priceSpecVO = offerVO.priceSpec

            // A fixed price is reformatted from its own quote, so it follows a language the client
            // applies after the offer arrived. A market dependent price needs its own market's price:
            // another market's would show a wrong price, e.g. while the market selection changes.
            // Codes only: market names can differ between sources for the same market.
            val isOtherMarket =
                offerVO.market.baseCurrencyCode != marketItem.market.baseCurrencyCode ||
                    offerVO.market.quoteCurrencyCode != marketItem.market.quoteCurrencyCode
            if (priceSpecVO !is FixPriceSpecVO && isOtherMarket) return@forEach

            runCatching {
                val priceQuoteVO =
                    if (priceSpecVO is FixPriceSpecVO) priceSpecVO.priceQuote else priceSpecVO.getPriceQuoteVO(marketItem)
                model.updateFormattedPrice(formatPrice(priceQuoteVO))
                formatBaseAmount(offerVO, priceQuoteVO)?.let(model::updateFormattedBaseAmount)
            }
        }
    }
}
