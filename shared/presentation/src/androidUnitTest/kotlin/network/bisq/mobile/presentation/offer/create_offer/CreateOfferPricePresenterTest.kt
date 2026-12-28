package network.bisq.mobile.presentation.offer.create_offer

import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.model.TradeReadStateMap
import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.model.offerbook.MarketListItem
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.currency.MarketVOFactory
import network.bisq.mobile.data.replicated.common.monetary.MonetaryVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.MarketPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVOExtensions.getPriceQuoteVO
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.settings.settingsVODemoObj
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.service.ForegroundDetector
import network.bisq.mobile.data.service.chat.trade.TradeChatMessagesServiceFacade
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.OffersServiceFacade
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.data.service.trades.TakeOfferStatus
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.data.utils.UrlLauncher
import network.bisq.mobile.data.utils.createEmptyImage
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.core.pagination.PaginatedResponse
import network.bisq.mobile.domain.core.pagination.PaginationParams
import network.bisq.mobile.domain.model.trade.ClosedTradeListItem
import network.bisq.mobile.domain.model.trade.TradeOutcomeFilter
import network.bisq.mobile.domain.model.trade.TradeRoleFilter
import network.bisq.mobile.domain.model.trade.TradeSort
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.notification.ForegroundServiceController
import network.bisq.mobile.presentation.common.notification.NotificationController
import network.bisq.mobile.presentation.common.notification.model.NotificationConfig
import network.bisq.mobile.presentation.common.service.OpenTradesNotificationService
import network.bisq.mobile.presentation.common.test_utils.FakeMarketPriceServiceFacade
import network.bisq.mobile.presentation.common.test_utils.FakeTradesServiceFacade
import network.bisq.mobile.presentation.common.test_utils.TestApplicationLifecycleService
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.create_offer.price.CreateOfferPricePresenter
import network.bisq.mobile.test.mocks.SettingsRepositoryMock
import network.bisq.mobile.test.presentation.coroutines.PlatformPresentationKoinTestBase
import java.util.Locale
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CreateOfferPricePresenterTest : PlatformPresentationKoinTestBase() {
    // --- Fakes ---
    private class FakeSettingsServiceFacade : SettingsServiceFacade {
        override suspend fun getSettings() = Result.success(settingsVODemoObj)

        override suspend fun confirmTacAccepted(value: Boolean) = Result.success(Unit)

        override val tradeRulesConfirmed: StateFlow<Boolean> = MutableStateFlow(true)

        override suspend fun confirmTradeRules(value: Boolean) = Result.success(Unit)

        override val languageCode: StateFlow<String> = MutableStateFlow("en")

        override suspend fun setLanguageCode(value: String) = Result.success(Unit)

        override suspend fun setSupportedLanguageCodes(value: Set<String>) = Result.success(Unit)

        override suspend fun setCloseMyOfferWhenTaken(value: Boolean) = Result.success(Unit)

        override suspend fun setMaxTradePriceDeviation(value: Double) = Result.success(Unit)

        override val useAnimations: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun setUseAnimations(value: Boolean) = Result.success(Unit)

        override val difficultyAdjustmentFactor: StateFlow<Double> = MutableStateFlow(1.0)

        override suspend fun setDifficultyAdjustmentFactor(value: Double) = Result.success(Unit)

        override val ignoreDiffAdjustmentFromSecManager: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun setIgnoreDiffAdjustmentFromSecManager(value: Boolean) = Result.success(Unit)

        override suspend fun setNumDaysAfterRedactingTradeData(days: Int) = Result.success(Unit)

        override val showWebLinkConfirmation: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun setWebLinkDontShowAgain() = Result.success(Unit)

        override suspend fun resetAllDontShowAgainFlags() = Result.success(Unit)

        override val permitOpeningBrowser: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun setPermitOpeningBrowser(value: Boolean) = Result.success(Unit)
    }

    private class FakeUserProfileServiceFacade : UserProfileServiceFacade {
        override val userProfiles: StateFlow<List<UserProfileVO>> = MutableStateFlow(emptyList())
        override val selectedUserProfile: StateFlow<UserProfileVO?> = MutableStateFlow(null)
        override val selectedUserProfileIcon: StateFlow<PlatformImage?> = MutableStateFlow(null)
        override val ignoredProfileIds: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val numUserProfiles: StateFlow<Int> = MutableStateFlow(1)

        override suspend fun hasUserProfile(): Boolean = true

        override suspend fun generateKeyPair(
            imageSize: Int,
            result: (String, String, PlatformImage?) -> Unit,
        ) {}

        override suspend fun createAndPublishNewUserProfile(nickName: String) {}

        override suspend fun updateAndPublishUserProfile(
            profileId: String,
            statement: String?,
            terms: String?,
        ) = Result.success(createMockUserProfile("me"))

        override suspend fun getUserIdentityIds(): List<String> = emptyList()

        override suspend fun findUserProfile(profileId: String) = createMockUserProfile(profileId)

        override suspend fun findUserProfiles(ids: List<String>) = ids.map { createMockUserProfile(it) }

        override suspend fun getUserProfileIcon(
            userProfile: UserProfileVO,
            size: Number,
        ) = createEmptyImage()

        override suspend fun getUserProfileIcon(userProfile: UserProfileVO) = createEmptyImage()

        override suspend fun getUserPublishDate(): Long = 0L

        override suspend fun userActivityDetected() {}

        override suspend fun ignoreUserProfile(profileId: String) {}

        override suspend fun undoIgnoreUserProfile(profileId: String) {}

        override suspend fun isUserIgnored(profileId: String): Boolean = false

        override suspend fun getIgnoredUserProfileIds(): Set<String> = emptySet()

        override suspend fun reportUserProfile(
            accusedUserProfile: UserProfileVO,
            message: String,
        ): Result<Unit> = Result.failure(Exception("unused in test"))

        override suspend fun getOwnedUserProfiles(): Result<List<UserProfileVO>> = Result.failure(Exception("unused"))

        override suspend fun selectUserProfile(id: String): Result<UserProfileVO> = Result.failure(Exception("unused"))

        override suspend fun deleteUserProfile(id: String): Result<UserProfileVO> = Result.failure(Exception("unused"))
    }

    private class FakeNotificationController : NotificationController {
        override suspend fun hasPermission(): Boolean = true

        override fun notify(config: NotificationConfig) {}

        override fun cancel(id: String) {}

        override fun isAppInForeground(): Boolean = true
    }

    private class FakeForegroundServiceController : ForegroundServiceController {
        override fun startService() {}

        override fun stopService() {}

        override fun refreshNotification() {}

        override fun <T> registerObserver(
            flow: Flow<T>,
            onStateChange: suspend (T) -> Unit,
        ) {}

        override fun unregisterObserver(flow: Flow<*>) {}

        override fun unregisterObservers() {}

        override fun isServiceRunning(): Boolean = false

        override fun dispose() {}
    }

    private class FakeForegroundDetector : ForegroundDetector {
        private val _isForeground = MutableStateFlow(true)
        override val isForeground: StateFlow<Boolean> = _isForeground
    }

    private class FakeUrlLauncher : UrlLauncher {
        override suspend fun openUrl(url: String): Boolean = true
    }

    private class FakeTradeReadStateRepository : TradeReadStateRepository {
        override val data: Flow<TradeReadStateMap> = flowOf(TradeReadStateMap())

        override suspend fun setCount(
            tradeId: String,
            count: Int,
        ) {}

        override suspend fun clearId(tradeId: String) {}
    }

    private fun makeMainPresenter(): MainPresenter {
        val tradesServiceFacade = FakeTradesServiceFacade()
        val userProfileServiceFacade = FakeUserProfileServiceFacade()
        val notificationController = FakeNotificationController()
        val foregroundServiceController = FakeForegroundServiceController()
        val foregroundDetector = FakeForegroundDetector()
        val openTradesNotificationService =
            OpenTradesNotificationService(
                notificationController,
                foregroundServiceController,
                tradesServiceFacade,
                mockk<TradeChatMessagesServiceFacade>(relaxed = true),
                userProfileServiceFacade,
                foregroundDetector,
            )
        val settingsService = FakeSettingsServiceFacade()
        val tradeReadStateRepository = FakeTradeReadStateRepository()
        val urlLauncher = FakeUrlLauncher()
        return MainPresenter(
            tradesServiceFacade,
            userProfileServiceFacade,
            openTradesNotificationService,
            settingsService,
            tradeReadStateRepository,
            urlLauncher,
            TestApplicationLifecycleService(),
        )
    }

    private fun makeCreateOfferCoordinator(
        marketPriceServiceFacade: MarketPriceServiceFacade,
    ): CreateOfferCoordinator {
        val offersServiceFacade = mockk<OffersServiceFacade>(relaxed = true)
        return CreateOfferCoordinator(
            marketPriceServiceFacade,
            offersServiceFacade,
            FakeSettingsServiceFacade(),
        )
    }

    private fun makePricePresenter(
        mainPresenter: MainPresenter,
        marketPriceServiceFacade: MarketPriceServiceFacade,
        createOfferCoordinator: CreateOfferCoordinator,
    ): CreateOfferPricePresenter =
        CreateOfferPricePresenter(
            mainPresenter,
            marketPriceServiceFacade,
            createOfferCoordinator,
        )

    /**
     * When onFixPriceChanged receives isValid=true from TextField but the actual
     * percentage is out of the allowed [-10%, +50%] range, the presenter should
     * independently set formattedPercentagePriceValid to false.
     */
    @Test
    fun onFixPriceChanged_outOfRange_setsInvalid_evenWhenTextFieldSaysValid() {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val prices = mapOf(marketUSD to marketUSDItem)
        val settingsRepo = SettingsRepositoryMock()
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(settingsRepo, prices)

        val mainPresenter = makeMainPresenter()
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.BUY
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }

        val pricePresenter = makePricePresenter(mainPresenter, marketPriceServiceFacade, createOfferCoordinator)

        // Verify initial state is valid
        assertTrue(pricePresenter.formattedPercentagePriceValid.value)

        // Pass isValid=true from TextField, but the price is 200% above market ($300,000 vs $100,000)
        pricePresenter.onFixPriceChanged("300000", true)

        // The presenter should independently detect the percentage (2.0 = 200%) exceeds the 50% max
        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * A fixed price off by a power of ten (a digit too many or too few) must be out of range,
     * not passed off as close to the market price.
     */
    @Test
    fun onFixPriceChanged_powerOfTenOff_setsInvalid() {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(SettingsRepositoryMock(), mapOf(marketUSD to marketUSDItem))
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.SELL
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }
        val pricePresenter = makePricePresenter(makeMainPresenter(), marketPriceServiceFacade, createOfferCoordinator)

        for (input in listOf("1050000", "10500000", "9500")) {
            pricePresenter.onFixPriceChanged("105000", true)
            assertTrue(pricePresenter.formattedPercentagePriceValid.value, "precondition: 105000 is valid")

            pricePresenter.onFixPriceChanged(input, true)

            assertFalse(pricePresenter.formattedPercentagePriceValid.value, "'$input' must be out of range")
            assertFalse(abs(pricePresenter.percentagePriceValue) < 0.5, "'$input' shown as ${pricePresenter.percentagePriceValue}")
        }
    }

    /**
     * When onFixPriceChanged receives a price within the allowed range,
     * formattedPercentagePriceValid should be true.
     */
    @Test
    fun onFixPriceChanged_withinRange_setsValid() {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val prices = mapOf(marketUSD to marketUSDItem)
        val settingsRepo = SettingsRepositoryMock()
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(settingsRepo, prices)

        val mainPresenter = makeMainPresenter()
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.BUY
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }

        val pricePresenter = makePricePresenter(mainPresenter, marketPriceServiceFacade, createOfferCoordinator)

        // 10% above market: $110,000
        pricePresenter.onFixPriceChanged("110000", true)

        assertTrue(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * When onFixPriceChanged receives a price that's too far below market (>10% below),
     * formattedPercentagePriceValid should be false.
     */
    @Test
    fun onFixPriceChanged_tooFarBelowMarket_setsInvalid() {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val prices = mapOf(marketUSD to marketUSDItem)
        val settingsRepo = SettingsRepositoryMock()
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(settingsRepo, prices)

        val mainPresenter = makeMainPresenter()
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.BUY
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }

        val pricePresenter = makePricePresenter(mainPresenter, marketPriceServiceFacade, createOfferCoordinator)

        // 20% below market: $80,000 → percentage = -0.2 → -20% < -10% limit
        pricePresenter.onFixPriceChanged("80000", true)

        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * When onFixPriceChanged receives empty or blank input,
     * formattedPercentagePriceValid should be false.
     */
    @Test
    fun onFixPriceChanged_blankInput_setsInvalid() {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val prices = mapOf(marketUSD to marketUSDItem)
        val settingsRepo = SettingsRepositoryMock()
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(settingsRepo, prices)

        val mainPresenter = makeMainPresenter()
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.BUY
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }

        val pricePresenter = makePricePresenter(mainPresenter, marketPriceServiceFacade, createOfferCoordinator)

        pricePresenter.onFixPriceChanged("", true)

        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * A device in a comma-decimal language enters the fixed price the way it is formatted there.
     * The committed price must be the one entered, not a power of ten off it.
     */
    @Test
    fun onFixPriceChanged_commaDecimalLocale_commitsTheEnteredPrice() {
        val wrong = mutableListOf<String>()
        val cases =
            listOf(
                "en" to "105,000.00",
                "en" to "105000.00",
                "es" to "105.000,00",
                "es" to "105000,00",
                "de" to "105.000,00",
                "de" to "105000,00",
                "fr" to "105\u202F000,00",
                "fr" to "105000,00",
            )
        for ((tag, input) in cases) {
            val previous = Locale.getDefault()
            Locale.setDefault(Locale.forLanguageTag(tag))
            try {
                val marketUSD = MarketVOFactory.USD
                val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
                val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
                val marketPriceServiceFacade = FakeMarketPriceServiceFacade(SettingsRepositoryMock(), mapOf(marketUSD to marketUSDItem))
                val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
                createOfferCoordinator.createOfferModel =
                    CreateOfferCoordinator.CreateOfferModel().also { m ->
                        m.market = marketUSD
                        m.direction = DirectionEnum.SELL
                        val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                        m.priceQuote = mp
                        m.originalPriceQuote = mp
                    }
                val pricePresenter = makePricePresenter(makeMainPresenter(), marketPriceServiceFacade, createOfferCoordinator)

                pricePresenter.onFixPriceChanged(input, true)

                val expected = with(PriceQuoteVOFactory) { fromPrice(105_000.0, marketUSD) }.value
                val committed = pricePresenter.priceQuote.value
                val percentage = pricePresenter.percentagePriceValue
                if (committed != expected || abs(percentage - 0.05) > 1e-9) {
                    wrong += "[$tag] '$input' committed $committed (expected $expected) at ${percentage * 100}%, " +
                        "valid=${pricePresenter.formattedPercentagePriceValid.value}"
                }
            } finally {
                Locale.setDefault(previous)
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /**
     * The fixed price field shows the presenter's text. Rewriting it with the formatted price on
     * every keystroke moves the caret and turns what the user types into another number, and a
     * field that cannot become empty cannot be retyped.
     */
    @Test
    fun onFixPriceChanged_keepsTheTypedText() {
        val pricePresenter = makePresenterAtMarket100k()

        for (typed in listOf("1", "10", "105", "1050", "10500", "105000", "105000,", "105000,5", "")) {
            pricePresenter.onFixPriceChanged(typed, true)
            assertEquals(typed, pricePresenter.formattedPrice.value, "after typing '$typed'")
        }
        assertFalse(pricePresenter.formattedPercentagePriceValid.value, "an empty field is not a price")

        pricePresenter.onFixPriceChanged("105000,5", true)
        val expected = with(PriceQuoteVOFactory) { fromPrice(105_000.5, MarketVOFactory.USD) }.value
        assertEquals(expected, pricePresenter.priceQuote.value)
        assertTrue(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * Same for the percentage field: the typed text stays, the committed percentage follows it.
     */
    @Test
    fun onPercentagePriceChanged_keepsTheTypedText() {
        val pricePresenter = makePresenterAtMarket100k()

        for (typed in listOf("1", "12", "12,", "12,5", "-", "-5", "")) {
            pricePresenter.onPercentagePriceChanged(typed, true)
            assertEquals(typed, pricePresenter.formattedPercentagePrice.value, "after typing '$typed'")
        }

        pricePresenter.onPercentagePriceChanged("12,5", true)
        assertEquals(0.125, pricePresenter.percentagePriceValue, 1e-9)
        val expected = with(PriceQuoteVOFactory) { fromPrice(112_500.0, MarketVOFactory.USD) }.value
        assertEquals(expected, pricePresenter.priceQuote.value)
    }

    /**
     * The error under the fixed price field belongs to the presenter: it must follow the price
     * whoever changes it, not only the last keystroke.
     */
    @Test
    fun fixedPriceError_followsTheCurrentPrice() {
        val pricePresenter = makePresenterAtMarket100k()
        val tooHigh = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeLessThanMarketPrice".i18n()

        pricePresenter.onFixPriceChanged("1050000", true)
        assertEquals(tooHigh, pricePresenter.fixedPriceError.value)

        pricePresenter.onFixPriceChanged("105000", true)
        assertEquals(null, pricePresenter.fixedPriceError.value)

        pricePresenter.onFixPriceChanged("1050000", true)
        pricePresenter.onPercentagePriceChanged("5", true)
        assertEquals(null, pricePresenter.fixedPriceError.value)
    }

    /**
     * A market update must not replace a fixed price the user is still typing: an entry that is
     * already out of range stays as typed and stays invalid.
     */
    @Test
    fun marketUpdate_keepsAnOutOfRangeTypedPrice() =
        runTest {
            val market = MovableMarketPrice(100_000.0)
            val pricePresenter = makePresenterOn(market)
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            pricePresenter.onViewAttached()
            advanceUntilIdle()

            pricePresenter.onFixPriceChanged("494694", true)
            market.moveTo(101_000.0)
            advanceUntilIdle()

            assertEquals("494694", pricePresenter.formattedPrice.value)
            assertFalse(pricePresenter.formattedPercentagePriceValid.value)
            assertTrue(pricePresenter.fixedPriceError.value != null)
        }

    /**
     * A valid fixed price that a market move pushes out of range is still pulled back to the limit.
     */
    @Test
    fun marketUpdate_clampsAValidPriceTheMarketMovedOutOfRange() =
        runTest {
            val market = MovableMarketPrice(100_000.0)
            val pricePresenter = makePresenterOn(market)
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            pricePresenter.onViewAttached()
            advanceUntilIdle()

            pricePresenter.onFixPriceChanged("149000", true)
            assertTrue(pricePresenter.formattedPercentagePriceValid.value)
            market.moveTo(90_000.0)
            advanceUntilIdle()

            assertEquals(0.5, pricePresenter.percentagePriceValue, 1e-9)
            assertTrue(pricePresenter.formattedPercentagePriceValid.value)
            assertEquals(null, pricePresenter.fixedPriceError.value)
            val clamped = with(PriceQuoteVOFactory) { fromPrice(135_000.0, MarketVOFactory.USD) }.value
            assertEquals(clamped, pricePresenter.priceQuote.value)
        }

    /**
     * The slider is placed from the numeric percentage, not by reparsing the formatted text, which
     * carries grouping separators for large values ("10,400.00").
     */
    @Test
    fun percentagePrice_exposesTheNumericPercentageForTheSlider() {
        val pricePresenter = makePresenterAtMarket100k()

        pricePresenter.onFixPriceChanged("10500000", true)
        assertEquals(104.0, pricePresenter.percentagePrice.value, 1e-9)

        pricePresenter.onPercentagePriceChanged("12,5", true)
        assertEquals(0.125, pricePresenter.percentagePrice.value, 1e-9)
    }

    /**
     * A price that parses but cannot be turned into a quote (too large for the currency) is not an
     * acceptable price and gets an error under the field.
     */
    @Test
    fun fixedPriceInputError_flagsAPriceThatCannotBeCalculated() {
        val pricePresenter = makePresenterAtMarket100k()

        assertEquals("mobile.validation.invalidPrice".i18n(), pricePresenter.fixedPriceInputError("1000000000000000"))
        pricePresenter.onFixPriceChanged("1000000000000000", true)
        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
    }

    /**
     * The percentage field error is judged on the number the presenter commits, in any language.
     */
    @Test
    fun percentageError_judgesTheEnteredPercentageInAnyLanguage() {
        val empty = "mobile.validation.valueCannotBeEmpty".i18n()
        val tooLow = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeGreaterThanMarketPrice".i18n()
        val tooHigh = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeLessThanMarketPrice".i18n()
        val invalid = "mobile.validation.invalidPrice".i18n()
        val cases =
            listOf(
                Triple("en", "5,5", null),
                Triple("en", "5.5", null),
                Triple("es", "5.5", null),
                Triple("es", "5,5", null),
                Triple("en", "5%", null),
                Triple("en", "-10", null),
                Triple("en", "50", null),
                Triple("en", "60", tooHigh),
                Triple("es", "-10,5", tooLow),
                Triple("en", "", empty),
                Triple("en", "-", invalid),
                Triple("en", "abc", invalid),
            )
        val wrong = mutableListOf<String>()
        for ((tag, input, expected) in cases) {
            val previous = Locale.getDefault()
            Locale.setDefault(Locale.forLanguageTag(tag))
            try {
                val pricePresenter = makePresenterAtMarket100k()
                pricePresenter.onPercentagePriceChanged(input, true)
                val actual = pricePresenter.percentageError.value
                val valid = pricePresenter.formattedPercentagePriceValid.value
                if (actual != expected || valid != (expected == null)) {
                    wrong += "[$tag] '$input' gave error '$actual' valid=$valid, expected '$expected'"
                }
            } finally {
                Locale.setDefault(previous)
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /**
     * The tabs share one validity flag: switching to a tab must judge that tab's own entry, not
     * keep the other tab's failure.
     */
    @Test
    fun onSelectPriceType_judgesTheSelectedTabsEntry() =
        runTest {
            val market = MovableMarketPrice(100_000.0)
            val pricePresenter = makePresenterOn(market)
            pricePresenter.onViewAttached()
            advanceUntilIdle()
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            pricePresenter.onFixPriceChanged("105000", true)
            pricePresenter.onFixPriceChanged("abc", true)
            assertFalse(pricePresenter.formattedPercentagePriceValid.value)

            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.PERCENTAGE)
            assertTrue(pricePresenter.formattedPercentagePriceValid.value, "percentage tab entry is valid")

            market.moveTo(101_000.0)
            advanceUntilIdle()
            assertTrue(pricePresenter.formattedPercentagePriceValid.value, "a market update keeps it valid")

            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            pricePresenter.onFixPriceChanged("abc", true)
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            assertFalse(pricePresenter.formattedPercentagePriceValid.value, "fixed tab entry is still invalid")
        }

    /**
     * A percentage sets the fixed price shown on the other tab, so it must also set that field's error.
     */
    @Test
    fun onPercentagePriceChanged_setsTheFixedPriceErrorFromThePercentage() {
        val pricePresenter = makePresenterAtMarket100k()
        val tooLow = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeGreaterThanMarketPrice".i18n()

        pricePresenter.onFixPriceChanged("1050000", true)
        pricePresenter.onPercentagePriceChanged("-11", true)
        assertEquals(tooLow, pricePresenter.fixedPriceError.value)

        pricePresenter.onPercentagePriceChanged("5", true)
        assertEquals(null, pricePresenter.fixedPriceError.value)
    }

    /**
     * Text that is not a percentage must not replace the committed percentage with 0%, which Back
     * or Close would then save.
     */
    @Test
    fun onPercentagePriceChanged_keepsTheLastPercentageForUnparseableText() {
        val pricePresenter = makePresenterAtMarket100k()
        pricePresenter.onPercentagePriceChanged("5", true)
        val quote = pricePresenter.priceQuote.value

        pricePresenter.onPercentagePriceChanged("abc", true)

        assertEquals(0.05, pricePresenter.percentagePriceValue, 1e-9)
        assertEquals(quote, pricePresenter.priceQuote.value)
        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
        assertEquals("abc", pricePresenter.formattedPercentagePrice.value)
    }

    @Test
    fun fixedPriceInputError_flagsInputWithNoDigits() {
        val pricePresenter = makePresenterAtMarket100k()
        assertEquals("mobile.validation.invalidPrice".i18n(), pricePresenter.fixedPriceInputError("%"))
    }

    /**
     * The other tab shows a rounded projection of the committed price. Switching tabs must not
     * reparse that text and commit the rounded value.
     */
    @Test
    fun onSelectPriceType_keepsThePreciseCommittedPrice() {
        val pricePresenter = makePresenterAtMarket100k()
        pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
        pricePresenter.onFixPriceChanged("105123.45", true)
        val quote = pricePresenter.priceQuote.value
        val percentage = pricePresenter.percentagePriceValue

        pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.PERCENTAGE)
        assertEquals(quote, pricePresenter.priceQuote.value)
        assertEquals(percentage, pricePresenter.percentagePriceValue, 0.0)

        pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
        assertEquals(quote, pricePresenter.priceQuote.value)
        assertEquals(percentage, pricePresenter.percentagePriceValue, 0.0)
    }

    /**
     * A market move recomputes the quote from the committed percentage, also while the field
     * holds text that is not a percentage, so the quote never lags the market.
     */
    @Test
    fun marketUpdate_recomputesTheQuoteFromTheCommittedPercentage() =
        runTest {
            val market = MovableMarketPrice(100_000.0)
            val pricePresenter = makePresenterOn(market)
            pricePresenter.onViewAttached()
            advanceUntilIdle()
            pricePresenter.onPercentagePriceChanged("5", true)
            pricePresenter.onPercentagePriceChanged("abc", true)

            market.moveTo(110_000.0)
            advanceUntilIdle()

            assertEquals(with(PriceQuoteVOFactory) { fromPrice(115_500.0, MarketVOFactory.USD) }.value, pricePresenter.priceQuote.value)
            assertEquals(0.05, pricePresenter.percentagePriceValue, 1e-9)
            assertEquals("abc", pricePresenter.formattedPercentagePrice.value)
            assertFalse(pricePresenter.formattedPercentagePriceValid.value)
        }

    @Test
    fun fixedPriceInputError_doesNotChangeTheCommittedPrice() {
        val pricePresenter = makePresenterAtMarket100k()
        pricePresenter.onFixPriceChanged("105000", true)
        val quote = pricePresenter.priceQuote.value

        pricePresenter.fixedPriceInputError("120000")

        assertEquals(quote, pricePresenter.priceQuote.value)
        assertEquals(0.05, pricePresenter.percentagePriceValue, 1e-9)
    }

    /**
     * A market move in percentage mode rewrites the fixed price text, so it must also refresh that
     * field's error, which decides validity when switching back.
     */
    @Test
    fun marketUpdate_refreshesTheFixedPriceErrorWithItsText() =
        runTest {
            val market = MovableMarketPrice(100_000.0)
            val pricePresenter = makePresenterOn(market)
            pricePresenter.onViewAttached()
            advanceUntilIdle()
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            pricePresenter.onFixPriceChanged("105000", true)
            pricePresenter.onFixPriceChanged("abc", true)
            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.PERCENTAGE)

            market.moveTo(101_000.0)
            advanceUntilIdle()
            assertEquals(null, pricePresenter.fixedPriceError.value)

            pricePresenter.onSelectPriceType(CreateOfferCoordinator.PriceType.FIXED)
            assertTrue(pricePresenter.formattedPercentagePriceValid.value)
        }

    /**
     * A percentage that cannot be turned into a quote (below -100%) must not be committed apart
     * from its quote: the pair stays at the last valid entry.
     */
    @Test
    fun onPercentagePriceChanged_keepsTheCommittedPairWhenNoQuoteCanBeMade() {
        val pricePresenter = makePresenterAtMarket100k()
        pricePresenter.onPercentagePriceChanged("5", true)
        val quote = pricePresenter.priceQuote.value

        pricePresenter.onPercentagePriceChanged("-101", true)

        assertEquals(0.05, pricePresenter.percentagePriceValue, 1e-9)
        assertEquals(quote, pricePresenter.priceQuote.value)
        assertFalse(pricePresenter.formattedPercentagePriceValid.value)
        assertTrue(pricePresenter.percentageError.value != null)
    }

    private class MovableMarketPrice(
        price: Double,
    ) : MarketPriceServiceFacade(SettingsRepositoryMock()) {
        private var item = itemAt(price)

        fun moveTo(price: Double) {
            item = itemAt(price)
            _selectedMarketPriceItem.value = item
        }

        override fun findMarketPriceItem(marketVO: MarketVO): MarketPriceItem? = item.takeIf { marketVO.quoteCurrencyCode == "USD" }

        override fun findUSDMarketPriceItem(): MarketPriceItem = item

        override fun refreshSelectedFormattedMarketPrice() {}

        override fun selectMarket(marketListItem: MarketListItem): Result<Unit> = Result.success(Unit)

        private fun itemAt(price: Double): MarketPriceItem {
            val market = MarketVOFactory.USD
            return MarketPriceItem(market, with(PriceQuoteVOFactory) { fromPrice(price, market) }, formattedPrice = "$price USD")
        }
    }

    private fun makePresenterOn(marketPriceServiceFacade: MarketPriceServiceFacade): CreateOfferPricePresenter {
        val marketUSD = MarketVOFactory.USD
        val marketUSDItem = marketPriceServiceFacade.findMarketPriceItem(marketUSD)!!
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.SELL
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }
        return makePricePresenter(makeMainPresenter(), marketPriceServiceFacade, createOfferCoordinator)
    }

    private fun makePresenterAtMarket100k(): CreateOfferPricePresenter {
        val marketUSD = MarketVOFactory.USD
        val marketPriceQuote = with(PriceQuoteVOFactory) { fromPrice(100_000.0, marketUSD) }
        val marketUSDItem = MarketPriceItem(marketUSD, marketPriceQuote, formattedPrice = "100,000 USD")
        val marketPriceServiceFacade = FakeMarketPriceServiceFacade(SettingsRepositoryMock(), mapOf(marketUSD to marketUSDItem))
        val createOfferCoordinator = makeCreateOfferCoordinator(marketPriceServiceFacade)
        createOfferCoordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { m ->
                m.market = marketUSD
                m.direction = DirectionEnum.SELL
                val mp = MarketPriceSpecVO().getPriceQuoteVO(marketUSDItem)
                m.priceQuote = mp
                m.originalPriceQuote = mp
            }
        return makePricePresenter(makeMainPresenter(), marketPriceServiceFacade, createOfferCoordinator)
    }

    /**
     * The fixed price field shows this error under the input. It must judge the same number the
     * presenter commits, in any device language.
     */
    @Test
    fun fixedPriceInputError_judgesTheEnteredPriceInAnyLanguage() {
        val empty = "mobile.validation.valueCannotBeEmpty".i18n()
        val tooLow = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeGreaterThanMarketPrice".i18n()
        val tooHigh = "mobile.bisqEasy.tradeWizard.price.tradePrice.type.percentage.validation.shouldBeLessThanMarketPrice".i18n()
        val invalid = "mobile.validation.invalidPrice".i18n()
        val cases =
            listOf(
                Triple("en", "105,000.00", null),
                Triple("en", "105\u00A0000,00", null),
                Triple("es", "105.000,00", null),
                Triple("de", "105000,50", null),
                Triple("fr", "105\u202F000,00", null),
                Triple("es", "10.500.000,00", tooHigh),
                Triple("de", "1.050.000,00", tooHigh),
                Triple("en", "9500", tooLow),
                Triple("en", "0", tooLow),
                Triple("en", "", empty),
                Triple("en", "   ", empty),
                Triple("en", "abc", invalid),
                Triple("es", "105.0.00", invalid),
            )
        val wrong = mutableListOf<String>()
        for ((tag, input, expected) in cases) {
            val previous = Locale.getDefault()
            Locale.setDefault(Locale.forLanguageTag(tag))
            try {
                val actual = makePresenterAtMarket100k().fixedPriceInputError(input)
                if (actual != expected) wrong += "[$tag] '$input' gave '$actual', expected '$expected'"
            } finally {
                Locale.setDefault(previous)
            }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }
}
