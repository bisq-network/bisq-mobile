package network.bisq.mobile.data.service.offers

import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory.from
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOExtensions.toBaseSideMonetary
import network.bisq.mobile.data.replicated.offer.amount.spec.FixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.RangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVOExtensions.getPriceQuoteVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.domain.formatters.AmountFormatter
import network.bisq.mobile.domain.formatters.PriceQuoteFormatter

/**
 * Offer display formatting, on the viewer's device. The model formats what does not depend on the
 * market price when it is built; the Node and Client facades update market-dependent prices and
 * base amounts when the market price ticks.
 *
 * Behavior:
 * - Only offers whose price depends on market price (Market/Float) are updated
 * - Only offers in the market of the given market price are updated
 * - Fixed-price offers are left unchanged
 * - On any error, previous formatted values are retained (callers should log if needed)
 */
object OfferFormattingUtil {
    /** Quote amount or range with currency code, e.g. "552.00 INR" or "100.00 - 1,500.00 INR". */
    fun formatQuoteAmount(offer: BisqEasyOfferVO): String {
        val code = offer.market.quoteCurrencyCode
        return when (val amountSpec = offer.amountSpec) {
            is FixedAmountSpecVO -> AmountFormatter.formatAmount(FiatVOFactory.from(amountSpec.amount, code), true, true)
            is RangeAmountSpecVO ->
                AmountFormatter.formatRangeAmount(
                    FiatVOFactory.from(amountSpec.minAmount, code),
                    FiatVOFactory.from(amountSpec.maxAmount, code),
                    true,
                    true,
                )
        }
    }

    /** Price with market codes, e.g. "4,155,687.72 BTC/INR". */
    fun formatPrice(priceQuote: PriceQuoteVO): String = PriceQuoteFormatter.format(priceQuote, useLowPrecision = true, withCode = true)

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

            // Fixed prices do not move with the market: the model formats them itself
            if (priceSpecVO is FixPriceSpecVO) return@forEach
            // Another market's price would show a wrong price, e.g. while the market selection changes
            // Codes only: market names can differ between sources for the same market
            if (offerVO.market.baseCurrencyCode != marketItem.market.baseCurrencyCode ||
                offerVO.market.quoteCurrencyCode != marketItem.market.quoteCurrencyCode
            ) {
                return@forEach
            }

            runCatching {
                val priceQuoteVO = priceSpecVO.getPriceQuoteVO(marketItem)
                model.updateFormattedPrice(formatPrice(priceQuoteVO))
                formatBaseAmount(offerVO, priceQuoteVO)?.let(model::updateFormattedBaseAmount)
            }
        }
    }
}
