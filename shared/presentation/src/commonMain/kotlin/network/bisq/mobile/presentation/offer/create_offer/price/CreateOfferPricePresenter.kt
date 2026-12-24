package network.bisq.mobile.presentation.offer.create_offer.price

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.common.currency.MarketVOExtensions.marketCodes
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.offer.DirectionEnumExtensions.isBuy
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.formatters.PercentageFormatter
import network.bisq.mobile.domain.formatters.PriceQuoteFormatter
import network.bisq.mobile.domain.parser.PercentageParser
import network.bisq.mobile.domain.parser.PriceParser
import network.bisq.mobile.domain.utils.PriceUtil
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.OfferFlowPresenter
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator.PriceType

class CreateOfferPricePresenter(
    mainPresenter: MainPresenter,
    private val marketPriceServiceFacade: MarketPriceServiceFacade,
    private val createOfferCoordinator: CreateOfferCoordinator,
) : OfferFlowPresenter(mainPresenter) {
    override fun analyticsScreenEvent(): AnalyticsEvent.ScreenOpened = AnalyticsEvent.ScreenOpened.CreateOfferPrice

    var priceTypeTitle: String
    var fixPriceDescription: String
    var priceTypes: List<PriceType> = PriceType.entries.toList()
    var priceQuote: PriceQuoteVO

    /** The committed percentage as a fraction; [percentagePrice] observes it. */
    var percentagePriceValue: Double
        get() = _percentagePrice.value
        set(value) {
            _percentagePrice.value = value
        }
    private val _formattedPercentagePrice = MutableStateFlow("")
    val formattedPercentagePrice: StateFlow<String> = _formattedPercentagePrice.asStateFlow()
    private val _formattedPercentagePriceValid = MutableStateFlow(true)
    val formattedPercentagePriceValid: StateFlow<Boolean> = _formattedPercentagePriceValid.asStateFlow()

    private val _formattedPrice = MutableStateFlow("")
    val formattedPrice: StateFlow<String> = _formattedPrice.asStateFlow()
    private val _formattedPriceValid = MutableStateFlow(true)
    private val _fixedPriceError = MutableStateFlow<String?>(null)
    val fixedPriceError: StateFlow<String?> = _fixedPriceError.asStateFlow()
    private val _percentageError = MutableStateFlow<String?>(null)
    val percentageError: StateFlow<String?> = _percentageError.asStateFlow()
    private val _percentagePrice = MutableStateFlow(0.0)
    val percentagePrice: StateFlow<Double> = _percentagePrice.asStateFlow()

    private val _priceType = MutableStateFlow(PriceType.PERCENTAGE)
    val priceType: StateFlow<PriceType> = _priceType.asStateFlow()

    private val _isBuy: MutableStateFlow<Boolean> = MutableStateFlow(true)
    val isBuy: StateFlow<Boolean> = _isBuy.asStateFlow()
    private val _hintText = MutableStateFlow("")
    val hintText: StateFlow<String> = _hintText.asStateFlow()

    private var createOfferModel: CreateOfferCoordinator.CreateOfferModel

    private val _showWhyPopup: MutableStateFlow<Boolean> = MutableStateFlow(false)
    val showWhyPopup: StateFlow<Boolean> = _showWhyPopup.asStateFlow()

    fun setShowWhyPopup(newValue: Boolean) {
        _showWhyPopup.value = newValue
    }

    init {
        createOfferModel = createOfferCoordinator.createOfferModel

        _priceType.value = createOfferModel.priceType
        priceQuote = createOfferModel.priceQuote
        percentagePriceValue = createOfferModel.percentagePriceValue
        _formattedPercentagePrice.value = PercentageFormatter.format(percentagePriceValue, false)
        _formattedPrice.value = PriceQuoteFormatter.format(priceQuote)
        priceTypeTitle =
            if (priceType.value == PriceType.PERCENTAGE) {
                "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage".i18n()
            } else {
                "mobile.bisqEasy.tradeWizard.price.tradePrice.type.fixed".i18n()
            }

        fixPriceDescription = "bisqEasy.price.tradePrice.inputBoxText".i18n(createOfferModel.market!!.marketCodes)

        _isBuy.value = createOfferModel.direction.isBuy

        if (isBuy.value) {
            updateHintText(percentagePriceValue)
        }
    }

    override fun onViewAttached() {
        super.onViewAttached()
        observeMarketPriceChanges()
    }

    private fun observeMarketPriceChanges() {
        presenterScope.launch {
            marketPriceServiceFacade.selectedMarketPriceItem.collect { marketPriceItem ->
                runCatching {
                    if (marketPriceItem != null) {
                        revalidateCurrentPrices()
                    }
                }.onFailure { e ->
                    log.e(e) { "Failed to process market price change" }
                    showSnackbar("mobile.bisqEasy.tradeWizard.price.updateError".i18n(), type = SnackbarType.ERROR)
                }
            }
        }
    }

    /**
     * Recomputes the price against the new market price. A percentage is judged from its own text,
     * as its range does not depend on the market. A fixed price that was valid and that the move pushed out of
     * range is pulled back to the nearest limit; one that was already invalid is being typed and
     * is left as the user typed it.
     */
    private fun revalidateCurrentPrices() {
        try {
            val wasValid = _formattedPercentagePriceValid.value
            if (priceType.value == PriceType.PERCENTAGE) {
                // The typed percentage and its validity do not depend on the market; only the quote follows it.
                val marketPriceQuote = createOfferCoordinator.getMostRecentPriceQuote(createOfferModel.market!!)
                priceQuote = PriceUtil.fromMarketPriceMarkup(marketPriceQuote, percentagePriceValue)
                _formattedPrice.value = PriceQuoteFormatter.format(priceQuote)
                _fixedPriceError.value = rangeError(percentagePriceValue)
                if (isBuy.value) updateHintText(percentagePriceValue)
                return
            }

            onFixPriceChanged(_formattedPrice.value, true)
            if (wasValid && !isValid(percentagePriceValue)) {
                val adjustedPercentage = percentagePriceValue.coerceIn(MIN_PERCENTAGE, MAX_PERCENTAGE)
                log.i { "Auto-adjusting price from ${percentagePriceValue * 100}% to ${adjustedPercentage * 100}% due to market price change" }
                onPercentagePriceChanged(PercentageFormatter.format(adjustedPercentage, false), true)
                showSnackbar("mobile.bisqEasy.tradeWizard.price.adjustedDueToMarketChange".i18n(), type = SnackbarType.ERROR)
            }
        } catch (e: Exception) {
            log.e(e) { "Failed to revalidate prices after market price change" }
        }
    }

    fun getPriceTypeDisplayString(priceType: PriceType): String =
        if (priceType == PriceType.PERCENTAGE) {
            "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage".i18n()
        } else {
            "mobile.bisqEasy.tradeWizard.price.tradePrice.type.fixed".i18n()
        }

    fun onSelectPriceType(value: PriceType) {
        _priceType.value = value
        // Both tabs share one validity flag: judge the selected tab's own entry from its error,
        // without reparsing its text, which may be a rounded projection of the committed price.
        val error = if (value == PriceType.PERCENTAGE) _percentageError.value else _fixedPriceError.value
        _formattedPercentagePriceValid.value = error == null
        _formattedPriceValid.value = error == null
    }

    fun onPercentagePriceChanged(
        value: String,
        isValid: Boolean,
    ) {
        // The field shows exactly what was typed; only the parsed percentage is committed.
        _formattedPercentagePrice.value = value
        val error = percentageInputError(value)
        _percentageError.value = error
        val valid = isValid && error == null
        val parsed = PercentageParser.parseOrNull(value)
        if (parsed == null) {
            // Keep the last committed percentage: 0% here would be saved by Back or Close.
            _formattedPercentagePriceValid.value = false
            _formattedPriceValid.value = false
            return
        }
        try {
            // Build the quote first so the percentage and its quote are committed together or not at all.
            val marketPriceQuote = createOfferCoordinator.getMostRecentPriceQuote(createOfferModel.market!!)
            val quote = PriceUtil.fromMarketPriceMarkup(marketPriceQuote, parsed)
            percentagePriceValue = parsed
            priceQuote = quote
            _formattedPrice.value = PriceQuoteFormatter.format(priceQuote)
        } catch (e: Exception) {
            log.e(e) { "Failed to process percentage price change" }
            _formattedPercentagePriceValid.value = false
            _formattedPriceValid.value = false
            return
        }

        _formattedPercentagePriceValid.value = valid
        _formattedPriceValid.value = valid
        _fixedPriceError.value = rangeError(percentagePriceValue)

        if (isBuy.value) {
            updateHintText(percentagePriceValue)
        }
    }

    fun onFixPriceChanged(
        value: String,
        isValid: Boolean,
    ) {
        // The field shows exactly what was typed; only the parsed price is committed.
        _formattedPrice.value = value
        _fixedPriceError.value = fixedPriceInputError(value)
        try {
            // Validate input and market
            if (value.isBlank()) {
                log.w { "Empty value provided to onFixPriceChanged" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            val market = createOfferModel.market
            if (market == null) {
                log.e { "Market is null in onFixPriceChanged" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            // Use safe parsing
            val valueAsDouble = PriceParser.parseOrNull(value)
            if (valueAsDouble == null) {
                log.w { "Invalid price format: $value" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            if (valueAsDouble <= 0.0 || !valueAsDouble.isFinite()) {
                log.w { "Invalid price value: $valueAsDouble" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            // Create price quote and calculate percentage
            priceQuote = PriceQuoteVOFactory.fromPrice(valueAsDouble, market)

            val marketPriceQuote = createOfferCoordinator.getMostRecentPriceQuote(market)
            if (marketPriceQuote.value <= 0) {
                log.e { "Invalid market price: ${marketPriceQuote.value}" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            percentagePriceValue = PriceUtil.getPercentageToMarketPrice(marketPriceQuote, priceQuote)
            if (!percentagePriceValue.isFinite()) {
                log.e { "Invalid percentage calculation result: $percentagePriceValue" }
                _formattedPercentagePriceValid.value = false
                _formattedPriceValid.value = false
                return
            }

            _formattedPercentagePrice.value = PercentageFormatter.format(percentagePriceValue, false)
            _percentageError.value = rangeError(percentagePriceValue)
            val rangeValid = isValid(percentagePriceValue)
            _formattedPercentagePriceValid.value = isValid && rangeValid
            _formattedPriceValid.value = isValid && rangeValid

            if (isBuy.value) {
                val percentageValue =
                    PriceUtil.findPercentFromMarketPrice(
                        marketPriceServiceFacade,
                        FixPriceSpecVO(priceQuote),
                        market,
                    )

                updateHintText(percentageValue)
            }
        } catch (e: Exception) {
            log.e(e) { "Failed to process fixed price change" }
            _formattedPercentagePriceValid.value = false
            _formattedPriceValid.value = false
        }
    }

    /**
     * The error shown under the fixed price field, or null when the entered price is acceptable.
     * Parses like [onFixPriceChanged] so the field never judges a different number than the one
     * committed.
     */
    fun fixedPriceInputError(value: String): String? {
        if (value.isBlank()) return "mobile.validation.valueCannotBeEmpty".i18n()
        if (value.none { it.isDigit() }) return "mobile.validation.invalidPrice".i18n()
        val price = PriceParser.parseOrNull(value)
        val percentage =
            when {
                price == null -> return "mobile.validation.invalidPrice".i18n()
                price <= 0.0 -> -1.0
                else -> calculatePercentageForFixedValue(value) ?: return "mobile.validation.invalidPrice".i18n()
            }
        return rangeError(percentage)
    }

    /**
     * The error shown under the percentage field, or null when the entered percentage is
     * acceptable. Parses like [onPercentagePriceChanged].
     */
    private fun percentageInputError(value: String): String? {
        if (value.replace("%", "").isBlank()) return "mobile.validation.valueCannotBeEmpty".i18n()
        val percentage = PercentageParser.parseOrNull(value) ?: return "mobile.validation.invalidPrice".i18n()
        return rangeError(percentage)
    }

    private fun rangeError(percentage: Double): String? =
        when {
            percentage < MIN_PERCENTAGE -> "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeGreaterThanMarketPrice".i18n()
            percentage > MAX_PERCENTAGE -> "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeLessThanMarketPrice".i18n()
            else -> null
        }

    /** The percentage of the entered fixed price to the market price, or null when it cannot be calculated. Read-only: validation must not change the committed price. */
    private fun calculatePercentageForFixedValue(value: String): Double? {
        try {
            if (value.isBlank()) {
                log.w { "Empty value provided to calculatePercentageForFixedValue" }
                return null
            }
            val market = createOfferModel.market
            if (market == null) {
                log.e { "Market is null in calculatePercentageForFixedValue" }
                return null
            }
            val valueAsDouble = PriceParser.parseOrNull(value)
            if (valueAsDouble == null) {
                log.w { "Invalid price format: $value" }
                return null
            }
            if (valueAsDouble <= 0.0 || !valueAsDouble.isFinite()) {
                log.w { "Invalid price value: $valueAsDouble" }
                return null
            }

            val quote = PriceQuoteVOFactory.fromPrice(valueAsDouble, market)
            val marketPriceQuote = createOfferCoordinator.getMostRecentPriceQuote(market)
            if (marketPriceQuote.value <= 0) {
                log.e { "Invalid market price: ${marketPriceQuote.value}" }
                return null
            }

            val percentage = PriceUtil.getPercentageToMarketPrice(marketPriceQuote, quote)
            if (!percentage.isFinite()) {
                log.e { "Invalid percentage calculation result: $percentage" }
                return null
            }

            return percentage
        } catch (e: Exception) {
            log.e(e) { "Failed to calculate percentage for fixed value" }
            return null
        }
    }

    private fun updateHintText(percentageValue: Double) {
        val feedbackRating =
            if (percentageValue < -0.05) {
                "bisqEasy.price.feedback.sentence.veryLow".i18n()
            } else if (percentageValue < 0) {
                "bisqEasy.price.feedback.sentence.low".i18n()
            } else if (percentageValue < 0.05) {
                "bisqEasy.price.feedback.sentence.some".i18n()
            } else if (percentageValue < 0.15) {
                "bisqEasy.price.feedback.sentence.good".i18n()
            } else {
                "bisqEasy.price.feedback.sentence.veryGood".i18n()
            }

        _hintText.value = "bisqEasy.price.feedback.buyOffer.sentence".i18n(feedbackRating)
    }

    fun onBack() {
        if (isValid(percentagePriceValue)) {
            commitToModel()
        }
        navigateBack()
    }

    fun onClose() {
        if (isValid(percentagePriceValue)) {
            commitToModel()
        }
        navigateToOfferbookTab()
    }

    fun onNext() {
        if (isValid(percentagePriceValue)) {
            commitToModel()
            navigateTo(NavRoute.CreateOfferPaymentMethod)
        }
    }

    private fun commitToModel() {
        createOfferCoordinator.commitPrice(
            priceType.value,
            percentagePriceValue,
            priceQuote,
        )
    }

    private fun isValid(percentagePriceValue: Double): Boolean = percentagePriceValue >= MIN_PERCENTAGE && percentagePriceValue <= MAX_PERCENTAGE

    private companion object {
        const val MIN_PERCENTAGE = -0.1
        const val MAX_PERCENTAGE = 0.5
    }
}
