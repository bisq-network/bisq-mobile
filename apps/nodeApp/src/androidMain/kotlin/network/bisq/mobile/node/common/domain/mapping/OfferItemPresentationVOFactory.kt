/*
 * This file is part of Bisq.
 *
 * Bisq is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * Bisq is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with Bisq. If not, see <http://www.gnu.org/licenses/>.
 */
package network.bisq.mobile.node.common.domain.mapping

import bisq.bonded_roles.market_price.MarketPriceService
import bisq.chat.bisq_easy.offerbook.BisqEasyOfferbookMessage
import bisq.offer.amount.OfferAmountFormatter
import bisq.offer.amount.spec.RangeAmountSpec
import bisq.offer.price.PriceUtil
import bisq.offer.price.spec.PriceSpecFormatter
import bisq.presentation.formatters.PriceFormatter
import bisq.user.identity.UserIdentityService
import bisq.user.profile.UserProfileService
import bisq.user.reputation.ReputationService
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto

object OfferItemPresentationVOFactory {
    fun create(
        userProfileService: UserProfileService,
        userIdentityService: UserIdentityService,
        marketPriceService: MarketPriceService,
        reputationService: ReputationService,
        hasSellerSufficientReputation: Boolean,
        bisqEasyOfferbookMessage: BisqEasyOfferbookMessage,
    ): OfferItemPresentationDto? {
        val bisqEasyOffer = bisqEasyOfferbookMessage.bisqEasyOffer.get()
        val bisqEasyOfferVO = Mappings.BisqEasyOfferMapping.fromBisq2Model(bisqEasyOffer)
        val isMyOffer = bisqEasyOfferbookMessage.isMyMessage(userIdentityService)

        val authorUserProfileId = bisqEasyOfferbookMessage.authorUserProfileId
        val optionalAuthorUserProfile = userProfileService.findUserProfile(authorUserProfileId)
        if (!optionalAuthorUserProfile.isPresent) {
            // User profile not yet synced from P2P network — skip this offer for now
            return null
        }
        val userProfile = optionalAuthorUserProfile.get()
        val authorUserProfile = Mappings.UserProfileMapping.fromBisq2Model(userProfile)

        // Initial values: the model formats what it can itself and falls back to these only for a
        // market dependent price until the market price is known.
        val amountSpec = bisqEasyOffer.amountSpec
        val priceSpec = bisqEasyOffer.priceSpec
        val hasAmountRange = amountSpec is RangeAmountSpec
        val market = bisqEasyOffer.market
        val formattedQuoteAmount =
            OfferAmountFormatter.formatQuoteAmount(
                marketPriceService,
                amountSpec,
                priceSpec,
                market,
                hasAmountRange,
                true,
            )
        val formattedBaseAmount =
            OfferAmountFormatter.formatBaseAmount(
                marketPriceService,
                amountSpec,
                priceSpec,
                market,
                hasAmountRange,
                true,
                false,
            )
        val formattedPrice =
            PriceUtil
                .findQuote(marketPriceService, bisqEasyOffer)
                .map { PriceFormatter.format(it) }
                .orElse("")
        val formattedPriceSpec = PriceSpecFormatter.getFormattedPriceSpec(priceSpec, false)
        val quoteSidePaymentMethods: List<String> =
            bisqEasyOffer.quoteSidePaymentMethodSpecs
                .map { it.paymentMethod.paymentRailName }
        val baseSidePaymentMethods: List<String> =
            bisqEasyOffer.baseSidePaymentMethodSpecs
                .map { it.paymentMethod.paymentRailName }

        val reputationScore = reputationService.getReputationScore(authorUserProfileId)
        val reputationScoreVO = Mappings.ReputationScoreMapping.fromBisq2Model(reputationScore)

        return OfferItemPresentationDto(
            bisqEasyOffer = bisqEasyOfferVO,
            isMyOffer = isMyOffer,
            userProfile = authorUserProfile,
            formattedQuoteAmount = formattedQuoteAmount,
            formattedBaseAmount = formattedBaseAmount,
            formattedPrice = formattedPrice,
            formattedPriceSpec = formattedPriceSpec,
            quoteSidePaymentMethods = quoteSidePaymentMethods,
            baseSidePaymentMethods = baseSidePaymentMethods,
            reputationScore = reputationScoreVO,
            hasSellerSufficientReputation = hasSellerSufficientReputation,
        )
    }
}
