package network.bisq.mobile.data.replicated.contract

import network.bisq.mobile.data.replicated.common.monetary.CoinVOFactory
import network.bisq.mobile.data.replicated.common.monetary.CoinVOFactory.from
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory.from
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.from

object BisqEasyContractVOExtensions {
    /**
     * The agreed trade price, as bisq2's `Contract.getPriceQuote()`: quote amount over base amount.
     * Not [BisqEasyContractVO.marketPrice], which is the market price when the offer was taken.
     */
    val BisqEasyContractVO.priceQuote: PriceQuoteVO
        get() {
            val market = offer.market
            return PriceQuoteVOFactory.from(
                CoinVOFactory.from(baseSideAmount, market.baseCurrencyCode),
                FiatVOFactory.from(quoteSideAmount, market.quoteCurrencyCode),
            )
        }
}
