package network.bisq.mobile.presentation.offer.create_offer.direction

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import network.bisq.mobile.data.replicated.common.currency.MarketVOFactory
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.OffersServiceFacade
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.utils.CurrencyUtils
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.test_utils.MainPresenterTestFactory
import network.bisq.mobile.presentation.common.test_utils.TestApplicationLifecycleService
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator
import network.bisq.mobile.test.presentation.coroutines.PlatformPresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class CreateOfferDirectionPresenterTest : PlatformPresentationKoinTestBase() {
    private companion object {
        val ZERO_SCORE = ReputationScoreVO(totalScore = 0L, fiveSystemScore = 0.0, ranking = 0)
        val HIGH_SCORE = ReputationScoreVO(totalScore = 30_000L, fiveSystemScore = 5.0, ranking = 1)
    }

    private val sellerProfile = createMockUserProfile("seller-profile")
    private lateinit var mainPresenter: MainPresenter
    private lateinit var userProfileServiceFacade: UserProfileServiceFacade
    private lateinit var reputationServiceFacade: ReputationServiceFacade
    private lateinit var reputationScores: MutableStateFlow<Map<String, Long>>

    override fun onKoinReady() {
        I18nSupport.initialize("en")
        mainPresenter =
            MainPresenterTestFactory.create(
                applicationLifecycleService = TestApplicationLifecycleService(),
            )
        userProfileServiceFacade = mockk(relaxed = true)
        reputationScores = MutableStateFlow(emptyMap())
        reputationServiceFacade =
            mockk(relaxed = true) {
                every { scoreByUserProfileId } returns reputationScores
            }
        every { userProfileServiceFacade.selectedUserProfile } returns MutableStateFlow(sellerProfile)
        coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.success(ZERO_SCORE)
    }

    @Test
    fun `when no market set then headline uses no-market copy`() =
        runTest {
            val presenter = createPresenter(market = null)
            advanceUntilIdle()

            assertEquals(
                "mobile.bisqEasy.tradeWizard.directionAndMarket.headlineNoMarket".i18n(),
                presenter.uiState.value.headline,
            )
            assertEquals(null, presenter.uiState.value.marketName)
        }

    @Test
    fun `when market set then headline includes localized market name`() =
        runTest {
            val market = MarketVOFactory.USD
            val presenter = createPresenter(market = market)
            advanceUntilIdle()

            val localizedMarketName =
                CurrencyUtils.getLocaleFiatCurrencyName(
                    market.quoteCurrencyCode,
                    market.quoteCurrencyName,
                )
            assertEquals(localizedMarketName, presenter.uiState.value.marketName)
            assertEquals(
                "mobile.bisqEasy.tradeWizard.directionAndMarket.headlineWithMarket".i18n(localizedMarketName),
                presenter.uiState.value.headline,
            )
        }

    @Test
    fun `when language changes then headline is localized again`() =
        runTest {
            val presenter = createPresenter(market = null)
            presenter.onViewAttached()
            advanceUntilIdle()
            val englishHeadline = presenter.uiState.value.headline

            try {
                I18nSupport.setLanguage("de")
                advanceUntilIdle()

                val headline = presenter.uiState.value.headline
                assertEquals("mobile.bisqEasy.tradeWizard.directionAndMarket.headlineNoMarket".i18n(), headline)
                assertNotEquals(englishHeadline, headline)
            } finally {
                I18nSupport.setLanguage("en")
            }
        }

    @Test
    fun `steps length depends on whether the currency step is skipped`() =
        runTest {
            assertEquals(7, createPresenter(coordinator = makeCoordinator(skipCurrency = false)).uiState.value.stepsLength)
            assertEquals(6, createPresenter(coordinator = makeCoordinator(skipCurrency = true)).uiState.value.stepsLength)
        }

    @Test
    fun `when buy selected then commits buy and navigates to market step`() =
        runTest {
            val coordinator = makeCoordinator()
            val presenter = createPresenter(coordinator = coordinator)
            advanceUntilIdle()

            presenter.onAction(CreateOfferDirectionUiAction.OnBuySelect)
            advanceUntilIdle()

            assertEquals(DirectionEnum.BUY, coordinator.createOfferModel.direction)
            verify { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when buy selected and currency skipped then navigates to amount step`() =
        runTest {
            val coordinator = makeCoordinator(skipCurrency = true)
            val presenter = createPresenter(coordinator = coordinator)
            advanceUntilIdle()

            presenter.onAction(CreateOfferDirectionUiAction.OnBuySelect)
            advanceUntilIdle()

            assertEquals(DirectionEnum.BUY, coordinator.createOfferModel.direction)
            verify { navigationManager.navigate(NavRoute.CreateOfferAmount, any(), any()) }
        }

    @Test
    fun `when sell selected with zero reputation then shows warning and does not navigate`() =
        runTest {
            val coordinator = makeCoordinator()
            val presenter = createPresenter(coordinator = coordinator)
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.showSellerReputationWarning)
            assertEquals(DirectionEnum.BUY, coordinator.createOfferModel.direction)
            verify(exactly = 0) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(NavRoute.CreateOfferAmount, any(), any()) }
        }

    @Test
    fun `when sell selected with reputation then commits sell and navigates`() =
        runTest {
            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.success(HIGH_SCORE)

            val coordinator = makeCoordinator()
            val presenter = createPresenter(coordinator = coordinator)
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            assertEquals(DirectionEnum.SELL, coordinator.createOfferModel.direction)
            verify { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when sell selected before the score arrives then waits for it and navigates`() =
        runTest {
            givenSlowHighScore()
            val coordinator = makeCoordinator()
            val presenter = createPresenter(coordinator = coordinator)
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            runCurrent()
            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }

            advanceUntilIdle()
            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            assertEquals(DirectionEnum.SELL, coordinator.createOfferModel.direction)
            verify(exactly = 1) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when the first reputation snapshot lands after the sell tap then navigates`() =
        runTest {
            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.failure(NoSuchElementException())
            val presenter = createPresenter()
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            runCurrent()
            assertFalse(presenter.uiState.value.showSellerReputationWarning)

            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.success(HIGH_SCORE)
            reputationScores.value = mapOf(sellerProfile.id to HIGH_SCORE.totalScore)
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            verify(exactly = 1) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when the snapshot does not contain the seller then shows the warning`() =
        runTest {
            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.failure(NoSuchElementException())
            reputationScores.value = mapOf("someone-else" to 500L)
            val presenter = createPresenter()
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.showSellerReputationWarning)
        }

    @Test
    fun `when the score stays unknown then asks to retry and a later sell tap works`() =
        runTest {
            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.failure(NoSuchElementException())
            val presenter = createPresenter()
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
            verify(exactly = 1) {
                globalUiManager.showSnackbar(
                    "mobile.bisqEasy.tradeWizard.direction.sell.reputationNotLoaded".i18n(),
                    SnackbarType.ERROR,
                    any(),
                    any(),
                )
            }

            coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } returns Result.success(HIGH_SCORE)
            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            verify(exactly = 1) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when sell is tapped twice while the score loads then navigates once`() =
        runTest {
            givenSlowHighScore()
            val presenter = createPresenter()
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            runCurrent()
            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()

            verify(exactly = 1) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when buy is selected while the score loads then the pending sell is dropped`() =
        runTest {
            givenSlowHighScore()
            val coordinator = makeCoordinator()
            val presenter = createPresenter(coordinator = coordinator)
            presenter.onViewAttached()

            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            runCurrent()
            presenter.onAction(CreateOfferDirectionUiAction.OnBuySelect)
            advanceUntilIdle()

            assertEquals(DirectionEnum.BUY, coordinator.createOfferModel.direction)
            verify(exactly = 1) { navigationManager.navigate(NavRoute.CreateOfferMarket, any(), any()) }
        }

    @Test
    fun `when closed or left while the score loads then the pending sell does not navigate`() =
        runTest {
            givenSlowHighScore()
            val leaveActions =
                listOf<(CreateOfferDirectionPresenter) -> Unit>(
                    { it.onAction(CreateOfferDirectionUiAction.OnClose) },
                    { it.onViewUnattaching() },
                )
            leaveActions.forEach { leave ->
                val presenter = createPresenter()
                presenter.onViewAttached()
                presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
                runCurrent()

                leave(presenter)
                advanceUntilIdle()
            }

            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
        }

    private fun givenSlowHighScore() {
        coEvery { reputationServiceFacade.getReputation(sellerProfile.id) } coAnswers {
            delay(2.seconds)
            Result.success(HIGH_SCORE)
        }
    }

    @Test
    fun `when close clicked then commits direction and navigates to offerbook tab`() =
        runTest {
            val coordinator = makeCoordinator(initialDirection = DirectionEnum.SELL)
            val presenter = createPresenter(coordinator = coordinator)
            advanceUntilIdle()

            presenter.onAction(CreateOfferDirectionUiAction.OnClose)
            advanceUntilIdle()

            assertEquals(DirectionEnum.SELL, coordinator.createOfferModel.direction)
            verify { navigationManager.navigateBackTo(NavRoute.TabContainer, any(), any()) }
            verify { navigationManager.navigateToTab(NavRoute.TabOfferbookMarket, any(), any(), any()) }
        }

    @Test
    fun `when navigate to reputation then navigates and dismisses warning`() =
        runTest {
            val presenter = createPresenter()
            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.showSellerReputationWarning)

            presenter.onAction(CreateOfferDirectionUiAction.OnNavigateToReputation)
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.showSellerReputationWarning)
            verify { navigationManager.navigate(NavRoute.Reputation, any(), any()) }
        }

    @Test
    fun `when dismiss seller reputation warning then hides warning`() =
        runTest {
            val presenter = createPresenter()
            presenter.onAction(CreateOfferDirectionUiAction.OnSellSelect)
            advanceUntilIdle()
            assertTrue(presenter.uiState.value.showSellerReputationWarning)

            presenter.onAction(CreateOfferDirectionUiAction.OnDismissSellerReputationWarning)
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.showSellerReputationWarning)
        }

    private fun makeCoordinator(
        market: network.bisq.mobile.data.replicated.common.currency.MarketVO? = null,
        initialDirection: DirectionEnum = DirectionEnum.BUY,
        skipCurrency: Boolean = false,
    ): CreateOfferCoordinator {
        val coordinator =
            CreateOfferCoordinator(
                mockk<MarketPriceServiceFacade>(relaxed = true),
                mockk<OffersServiceFacade>(relaxed = true),
                mockk<SettingsServiceFacade>(relaxed = true),
            )
        coordinator.createOfferModel =
            CreateOfferCoordinator.CreateOfferModel().also { model ->
                model.market = market
                model.direction = initialDirection
            }
        coordinator.skipCurrency = skipCurrency
        return coordinator
    }

    private fun createPresenter(
        coordinator: CreateOfferCoordinator = makeCoordinator(),
        market: network.bisq.mobile.data.replicated.common.currency.MarketVO? = null,
    ): CreateOfferDirectionPresenter {
        if (market != null) {
            coordinator.createOfferModel.market = market
        }
        return CreateOfferDirectionPresenter(
            mainPresenter = mainPresenter,
            createOfferCoordinator = coordinator,
            userProfileServiceFacade = userProfileServiceFacade,
            reputationServiceFacade = reputationServiceFacade,
        )
    }
}
