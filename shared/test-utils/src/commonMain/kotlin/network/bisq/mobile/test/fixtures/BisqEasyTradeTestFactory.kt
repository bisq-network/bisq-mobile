package network.bisq.mobile.test.fixtures

import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.contract.BisqEasyContractVO
import network.bisq.mobile.data.replicated.contract.PartyVO
import network.bisq.mobile.data.replicated.contract.RoleEnum
import network.bisq.mobile.data.replicated.identity.IdentityVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.payment_method.BitcoinPaymentMethodSpecVO
import network.bisq.mobile.data.replicated.offer.payment_method.FiatPaymentMethodSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVO
import network.bisq.mobile.data.replicated.trade.TradeRoleEnum
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeDto
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradeModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.BisqEasyTradePartyVO
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile

/**
 * A real [BisqEasyContractVO] (every type in the chain is a plain data class). Amounts are in the
 * wire units: satoshis for [baseSideAmount], fiat minor units (4 decimals) for [quoteSideAmount].
 */
fun testBisqEasyContract(
    takeOfferDate: Long = 1_000_000L,
    market: MarketVO = MarketVO("BTC", "EUR", "Bitcoin", "Euro"),
    baseSideAmount: Long = 1_000_000L,
    quoteSideAmount: Long = 500_0000L,
    marketPrice: Long = 50_000_0000L,
    priceSpec: PriceSpecVO = FixPriceSpecVO(PriceQuoteVOFactory.fromPrice(50_000_0000L, market)),
): BisqEasyContractVO {
    val makerProfile = createMockUserProfile("Maker")
    val takerProfile = createMockUserProfile("Taker")
    val bitcoinPaymentMethod = BitcoinPaymentMethodSpecVO("MAIN_CHAIN", null)
    val fiatPaymentMethod = FiatPaymentMethodSpecVO("SEPA", null)
    val offer =
        BisqEasyOfferVO(
            id = "test-offer-1",
            date = 0L,
            makerNetworkId = makerProfile.networkId,
            direction = DirectionEnum.SELL,
            market = market,
            amountSpec = QuoteSideFixedAmountSpecVO(quoteSideAmount),
            priceSpec = priceSpec,
            protocolTypes = emptyList(),
            baseSidePaymentMethodSpecs = listOf(bitcoinPaymentMethod),
            quoteSidePaymentMethodSpecs = listOf(fiatPaymentMethod),
            offerOptions = emptyList(),
            supportedLanguageCodes = listOf("en"),
        )
    return BisqEasyContractVO(
        takeOfferDate = takeOfferDate,
        offer = offer,
        maker = PartyVO(RoleEnum.MAKER, makerProfile.networkId),
        taker = PartyVO(RoleEnum.TAKER, takerProfile.networkId),
        baseSideAmount = baseSideAmount,
        quoteSideAmount = quoteSideAmount,
        baseSidePaymentMethodSpec = bitcoinPaymentMethod,
        quoteSidePaymentMethodSpec = fiatPaymentMethod,
        mediator = null,
        priceSpec = priceSpec,
        marketPrice = marketPrice,
    )
}

/** A real [BisqEasyTradeModel] around [contract], as the buyer taking the offer unless told otherwise. */
fun testBisqEasyTradeModel(
    contract: BisqEasyContractVO = testBisqEasyContract(),
    tradeState: BisqEasyTradeStateEnum = BisqEasyTradeStateEnum.INIT,
    tradeRole: TradeRoleEnum = TradeRoleEnum.BUYER_AS_TAKER,
    id: String = "test-trade-1",
): BisqEasyTradeModel =
    BisqEasyTradeModel(
        BisqEasyTradeDto(
            contract = contract,
            id = id,
            tradeRole = tradeRole,
            myIdentity = IdentityVO(tag = "test", networkId = contract.taker.networkId),
            taker = BisqEasyTradePartyVO(contract.taker.networkId),
            maker = BisqEasyTradePartyVO(contract.maker.networkId),
            tradeState = tradeState,
            paymentAccountData = null,
            bitcoinPaymentData = null,
            paymentProof = null,
            interruptTradeInitiator = null,
            errorMessage = null,
            errorStackTrace = null,
            peersErrorMessage = null,
            peersErrorStackTrace = null,
        ),
    )
