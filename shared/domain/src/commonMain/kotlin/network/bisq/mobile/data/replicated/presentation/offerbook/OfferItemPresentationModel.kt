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
package network.bisq.mobile.data.replicated.presentation.offerbook

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.offers.OfferFormattingUtil
import network.bisq.mobile.domain.formatters.PriceSpecFormatter

/**
 * This model is used in the UI and will get the mutual fields updated from domain services.
 */
class OfferItemPresentationModel(
    offerItemPresentationDto: OfferItemPresentationDto,
) {
    // Delegates
    val bisqEasyOffer = offerItemPresentationDto.bisqEasyOffer
    val isMyOffer = offerItemPresentationDto.isMyOffer
    val makersUserProfile = offerItemPresentationDto.userProfile
    val quoteSidePaymentMethods = offerItemPresentationDto.quoteSidePaymentMethods
    val baseSidePaymentMethods = offerItemPresentationDto.baseSidePaymentMethods
    val hasSellerSufficientReputation = offerItemPresentationDto.hasSellerSufficientReputation

    // convenience fields
    val offerId = bisqEasyOffer.id

    // Display values are formatted on this device (its locale), not taken from the node's strings.
    // A base-side amount needs the price to convert, so it keeps the node's converted value.
    private val givenFormattedQuoteAmount = offerItemPresentationDto.formattedQuoteAmount
    val formattedQuoteAmount: String
        get() = OfferFormattingUtil.formatQuoteAmount(bisqEasyOffer) ?: givenFormattedQuoteAmount
    val formattedPriceSpec: String get() = PriceSpecFormatter.getFormattedPriceSpec(bisqEasyOffer.priceSpec)

    // A fixed price is known from the offer. A market or float price needs the market price, so it
    // starts from the given value and the facades replace it on market price updates. Offer data is
    // external input: a malformed price falls back to the given value instead of failing.
    private val fixedPriceQuote = (bisqEasyOffer.priceSpec as? FixPriceSpecVO)?.priceQuote

    private val _formattedPrice =
        MutableStateFlow(
            fixedPriceQuote?.let { runCatching { OfferFormattingUtil.formatPrice(it) }.getOrNull() }
                ?: offerItemPresentationDto.formattedPrice,
        )
    val formattedPrice: StateFlow<String> = _formattedPrice.asStateFlow()

    private val _formattedBaseAmount =
        MutableStateFlow(
            fixedPriceQuote?.let { runCatching { OfferFormattingUtil.formatBaseAmount(bisqEasyOffer, it) }.getOrNull() }
                ?: offerItemPresentationDto.formattedBaseAmount,
        )
    val formattedBaseAmount: StateFlow<String> = _formattedBaseAmount.asStateFlow()

    // The user name is the nickname and the nym in case there are multiple nicknames in the network.
    // We get that set by the backend in the makersUserProfile but we need to update it after initial retrieval by websocket events.
    // At Bisq Easy the UserNameLookup class handles that.
    // TODO not updated when there is a duplicated nickname, though rather rare moments that it gets updated
    private val _userName = MutableStateFlow(offerItemPresentationDto.userProfile.userName)
    val userName: StateFlow<String> = _userName.asStateFlow()

    // TODO not updated, though rather rare moments that it gets updated
    private val _makersReputationScore = MutableStateFlow(offerItemPresentationDto.reputationScore)
    val makersReputationScore: StateFlow<ReputationScoreVO> = _makersReputationScore.asStateFlow()

    var isInvalidDueToReputation: Boolean = false

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as OfferItemPresentationModel

        return bisqEasyOffer == other.bisqEasyOffer
    }

    override fun hashCode(): Int = bisqEasyOffer.hashCode()

    // Updates from services
    fun updateFormattedPrice(value: String) {
        if (value.isNotEmpty() && value != _formattedPrice.value) {
            _formattedPrice.value = value
        }
    }

    fun updateFormattedBaseAmount(value: String) {
        if (value.isNotEmpty() && value != _formattedBaseAmount.value) {
            _formattedBaseAmount.value = value
        }
    }

    fun updateFormattedValues(
        price: String,
        baseAmount: String,
    ) {
        updateFormattedPrice(price)
        updateFormattedBaseAmount(baseAmount)
    }
}
