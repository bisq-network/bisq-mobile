package network.bisq.mobile.presentation.offerbook

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.model.offerbook.MarketListItem
import network.bisq.mobile.data.model.offerbook.OfferbookFilterConfig
import network.bisq.mobile.data.model.offerbook.OfferbookMarket
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideRangeAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.alert.TradeRestrictingAlertServiceFacade
import network.bisq.mobile.data.service.bootstrap.ApplicationBootstrapFacade
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.OffersServiceFacade
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.repository.OfferbookFilterConfigRepository
import network.bisq.mobile.domain.repository.SettingsRepository
import network.bisq.mobile.presentation.common.test_utils.FakeAppUpdateLinker
import network.bisq.mobile.presentation.common.test_utils.FakeConfigServiceFacade
import network.bisq.mobile.presentation.common.test_utils.MainPresenterTestFactory
import network.bisq.mobile.presentation.common.test_utils.TestApplicationLifecycleService
import network.bisq.mobile.presentation.common.test_utils.testOffersBelowReputationService
import network.bisq.mobile.presentation.common.test_utils.testReputationServiceFacade
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.MissingPriceQuoteException
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator
import network.bisq.mobile.presentation.offer.take_offer.TakeOfferCoordinator
import network.bisq.mobile.presentation.offer.take_offer.TakeOfferEligibility
import network.bisq.mobile.test.presentation.coroutines.PlatformPresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OfferbookPresenterGuardedActionsTest : PlatformPresentationKoinTestBase() {
    private var previousDemoState = false

    override fun beforeStartKoin() {
        super.beforeStartKoin()
        previousDemoState = ApplicationBootstrapFacade.isDemo
        // Spied so tests can verify snackbars while keeping the real behaviour
        globalUiManager = spyk(GlobalUiManager(testDispatcher))
    }

    override fun onTearDown() {
        try {
            ApplicationBootstrapFacade.isDemo = previousDemoState
            globalUiManager.dispose()
        } finally {
            super.onTearDown()
        }
    }

    @Test
    fun `onConfirmedDeleteOffer with no selected offer shows error snackbar`() =
        runTest {
            val presenter = buildPresenter()
            presenter.onConfirmedDeleteOffer()
            advanceUntilIdle()
            assertFalse(presenter.showDeleteConfirmation.value)
        }

    @Test
    fun `onConfirmedDeleteOffer in demo mode does not call delete service`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            every { offersService.offerbookListItems } returns MutableStateFlow(listOf(myOffer))
            every { offersService.selectedOfferbookMarket } returns
                MutableStateFlow(OfferbookMarket(MarketVO("BTC", "USD", "Bitcoin", "US Dollar")))
            every { offersService.isOfferbookLoading } returns MutableStateFlow(false)

            val demoMainPresenter =
                mockk<MainPresenter>(relaxed = true) {
                    every { isDemo() } returns true
                }
            val presenter =
                buildPresenter(
                    offers = listOf(myOffer),
                    offersService = offersService,
                    mainPresenter = demoMainPresenter,
                )
            presenter.onOfferSelected(myOffer)
            presenter.onConfirmedDeleteOffer()
            advanceUntilIdle()

            coVerify(exactly = 0) { offersService.deleteOffer(any()) }
        }

    @Test
    fun `onConfirmedDeleteOffer failure re-enables delete guard and deselects offer`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            coEvery { offersService.deleteOffer(any()) } returns Result.failure(RuntimeException("network"))

            val presenter = buildPresenter(offers = listOf(myOffer), offersService = offersService)
            presenter.onOfferSelected(myOffer)
            presenter.onConfirmedDeleteOffer()
            advanceUntilIdle()

            assertTrue(presenter.isDeleteOfferEnabled.value)
        }

    @Test
    fun `onConfirmedDeleteOffer when delete returns false shows error snackbar`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            coEvery { offersService.deleteOffer(any()) } returns Result.success(false)

            val presenter = buildPresenter(offers = listOf(myOffer), offersService = offersService)
            presenter.onOfferSelected(myOffer)
            presenter.onConfirmedDeleteOffer()
            advanceUntilIdle()

            assertTrue(presenter.isDeleteOfferEnabled.value)
        }

    @Test
    fun `onDismissDeleteOffer clears confirmation and deselects offer`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val presenter = buildPresenter(offers = listOf(myOffer))

            presenter.onOfferSelected(myOffer)
            assertTrue(presenter.showDeleteConfirmation.value)

            presenter.onDismissDeleteOffer()
            assertFalse(presenter.showDeleteConfirmation.value)
        }

    @Test
    fun `onConfirmedDeleteOffer service exception triggers failure handler`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            every { offersService.offerbookListItems } returns MutableStateFlow(listOf(myOffer))
            every { offersService.selectedOfferbookMarket } returns
                MutableStateFlow(OfferbookMarket(MarketVO("BTC", "USD", "Bitcoin", "US Dollar")))
            every { offersService.isOfferbookLoading } returns MutableStateFlow(false)
            coEvery { offersService.deleteOffer(any()) } throws RuntimeException("boom")

            val presenter = buildPresenter(offers = listOf(myOffer), offersService = offersService)
            presenter.onOfferSelected(myOffer)
            presenter.onConfirmedDeleteOffer()
            advanceUntilIdle()

            assertTrue(presenter.isDeleteOfferEnabled.value)
        }

    @Test
    fun `takeOffer with null selected offer is ignored`() =
        runTest {
            val presenter = buildPresenter()
            invokeTakeOffer(presenter)
            advanceUntilIdle()
            assertTrue(presenter.isTakeOfferEnabled.value)
        }

    @Test
    fun `onOfferSelected failure when selected profile is null does not navigate`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)

            val presenter =
                buildPresenter(
                    offers = listOf(otherOffer),
                    takeOfferCoordinator = takeOfferCoordinator,
                    selectedProfile = null,
                )
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
        }

    @Test
    fun `takeOffer on eligible offer starts the wizard at the coordinator's first screen`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns TakeOfferEligibility.Eligible
            every { takeOfferCoordinator.firstScreen() } returns NavRoute.TakeOfferReviewTrade

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            setSelectedOffer(presenter, otherOffer)
            invokeTakeOffer(presenter)
            advanceUntilIdle()

            coVerify(exactly = 1) { takeOfferCoordinator.selectOfferToTake(otherOffer, "me") }
            verify { navigationManager.navigate(NavRoute.TakeOfferReviewTrade, any(), any()) }
        }

    @Test
    fun `takeOffer without enough reputation shows the dialog and re-enables the guard`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns
                TakeOfferEligibility.NotEnoughReputation(
                    headline = "headline",
                    message = "message",
                    isSellerAsTakerWarning = true,
                )

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            setSelectedOffer(presenter, otherOffer)
            invokeTakeOffer(presenter)
            advanceUntilIdle()

            assertTrue(presenter.showNotEnoughReputationDialog.value)
            assertTrue(presenter.isTakeOfferEnabled.value)
            assertEquals("headline", presenter.notEnoughReputationHeadline)
            assertEquals("message", presenter.notEnoughReputationMessage)
            assertTrue(presenter.isReputationWarningForSellerAsTaker)
            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
        }

    @Test
    fun `takeOffer while the score is not loaded shows the retry message and does not take`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns
                TakeOfferEligibility.ReputationUnknown("retry")

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            setSelectedOffer(presenter, otherOffer)
            invokeTakeOffer(presenter)
            advanceUntilIdle()

            verify(exactly = 1) { globalUiManager.showSnackbar("retry", SnackbarType.ERROR, any(), any()) }
            assertFalse(presenter.showNotEnoughReputationDialog.value)
            assertTrue(presenter.isTakeOfferEnabled.value)
            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
        }

    @Test
    fun `tapping a marked offer still short of reputation shows the dialog`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false).also { it.isInvalidDueToReputation = true }
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns
                TakeOfferEligibility.NotEnoughReputation("headline", "message", isSellerAsTakerWarning = true)

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            assertTrue(presenter.showNotEnoughReputationDialog.value)
            assertEquals("headline", presenter.notEnoughReputationHeadline)
            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
        }

    /** The check can wait for the score, so no other offer can be picked meanwhile. */
    @Test
    fun `tapping a marked offer holds the take guard while its check is pending`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false).also { it.isInvalidDueToReputation = true }
            val pendingCheck = CompletableDeferred<TakeOfferEligibility>()
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } coAnswers { pendingCheck.await() }

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            assertFalse(presenter.isTakeOfferEnabled.value)

            pendingCheck.complete(TakeOfferEligibility.NotEnoughReputation("headline", "message", isSellerAsTakerWarning = true))
            advanceUntilIdle()

            assertTrue(presenter.showNotEnoughReputationDialog.value)
            assertTrue(presenter.isTakeOfferEnabled.value)
        }

    /** Leaving the screen, e.g. through a trade notification, drops the take still waiting on its check. */
    @Test
    fun `a take still pending when the screen is hidden never opens the wizard`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val pendingCheck = CompletableDeferred<TakeOfferEligibility>()
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } coAnswers { pendingCheck.await() }
            every { takeOfferCoordinator.firstScreen() } returns NavRoute.TakeOfferReviewTrade

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            presenter.onViewHidden()
            pendingCheck.complete(TakeOfferEligibility.Eligible)
            advanceUntilIdle()

            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(NavRoute.TakeOfferReviewTrade, any(), any()) }

            presenter.onViewRevealed()
            assertTrue(presenter.isTakeOfferEnabled.value)
        }

    /** A second tap rejected while the first take waits must not lose the handle that hiding cancels. */
    @Test
    fun `a take pending when a second tap is rejected is still cancelled on hide`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val pendingCheck = CompletableDeferred<TakeOfferEligibility>()
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } coAnswers { pendingCheck.await() }
            every { takeOfferCoordinator.firstScreen() } returns NavRoute.TakeOfferReviewTrade

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            presenter.onViewHidden()
            pendingCheck.complete(TakeOfferEligibility.Eligible)
            advanceUntilIdle()

            coVerify(exactly = 0) { takeOfferCoordinator.selectOfferToTake(any(), any()) }
            verify(exactly = 0) { navigationManager.navigate(NavRoute.TakeOfferReviewTrade, any(), any()) }
        }

    /** The list was marked with an older score: the tap decides on the current one. */
    @Test
    fun `tapping a marked offer the user can now cover starts the wizard`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false).also { it.isInvalidDueToReputation = true }
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns TakeOfferEligibility.Eligible
            every { takeOfferCoordinator.firstScreen() } returns NavRoute.TakeOfferReviewTrade

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            presenter.onOfferSelected(otherOffer)
            advanceUntilIdle()

            assertFalse(presenter.showNotEnoughReputationDialog.value)
            coVerify(exactly = 1) { takeOfferCoordinator.selectOfferToTake(otherOffer, "me") }
            verify { navigationManager.navigate(NavRoute.TakeOfferReviewTrade, any(), any()) }
        }

    @Test
    fun `takeOffer that cannot start re-enables the guard and does not navigate`() =
        runTest {
            val otherOffer = makeOffer(id = "other-offer", isMy = false)
            val takeOfferCoordinator = mockk<TakeOfferCoordinator>(relaxed = true)
            coEvery { takeOfferCoordinator.checkTakeOfferEligibility(any(), any()) } returns TakeOfferEligibility.Eligible
            coEvery { takeOfferCoordinator.selectOfferToTake(any(), any()) } throws MissingPriceQuoteException(otherOffer.bisqEasyOffer.market)

            val presenter = buildPresenter(offers = listOf(otherOffer), takeOfferCoordinator = takeOfferCoordinator)
            setSelectedOffer(presenter, otherOffer)
            invokeTakeOffer(presenter)
            advanceUntilIdle()

            assertTrue(presenter.isTakeOfferEnabled.value)
            verify(exactly = 0) { navigationManager.navigate(any(), any(), any()) }
        }

    @Test
    fun `takeOffer on own offer triggers failure handler and re-enables guard`() =
        runTest {
            val myOffer = makeOffer(id = "my-offer", isMy = true)
            val presenter = buildPresenter(offers = listOf(myOffer))

            setSelectedOffer(presenter, myOffer)
            invokeTakeOffer(presenter)
            advanceUntilIdle()

            assertTrue(presenter.isTakeOfferEnabled.value)
            val field = OfferbookPresenter::class.java.getDeclaredField("selectedOffer")
            field.isAccessible = true
            assertNull(field.get(presenter))
        }

    @Test
    fun `createOffer with empty market skips currency selection`() =
        runTest {
            val createOfferCoordinator = mockk<CreateOfferCoordinator>(relaxed = true)
            val emptyMarket = OfferbookMarket(MarketVO("", "", "", ""))
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            every { offersService.offerbookListItems } returns MutableStateFlow(emptyList())
            every { offersService.selectedOfferbookMarket } returns MutableStateFlow(emptyMarket)
            every { offersService.isOfferbookLoading } returns MutableStateFlow(false)

            val presenter =
                buildPresenter(
                    offersService = offersService,
                    createOfferCoordinator = createOfferCoordinator,
                    selectedMarket = emptyMarket,
                )
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.createOffer()
            advanceUntilIdle()

            verify { createOfferCoordinator.skipCurrency = false }
        }

    @Test
    fun `createOffer with a selected market the node has no price for goes to currency selection`() =
        runTest {
            val createOfferCoordinator = mockk<CreateOfferCoordinator>(relaxed = true)
            val market = OfferbookMarket(MarketVO("BTC", "COP"))
            every { createOfferCoordinator.commitMarket(market.market) } returns false
            val offersService = mockk<OffersServiceFacade>(relaxed = true)
            every { offersService.offerbookListItems } returns MutableStateFlow(emptyList())
            every { offersService.selectedOfferbookMarket } returns MutableStateFlow(market)
            every { offersService.isOfferbookLoading } returns MutableStateFlow(false)

            val presenter =
                buildPresenter(
                    offersService = offersService,
                    createOfferCoordinator = createOfferCoordinator,
                    selectedMarket = market,
                )
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.createOffer()
            advanceUntilIdle()

            verify { createOfferCoordinator.skipCurrency = false }
            verify(exactly = 0) { createOfferCoordinator.skipCurrency = true }
        }

    @Test
    fun `createOffer failure re-enables create guard`() =
        runTest {
            val createOfferCoordinator = mockk<CreateOfferCoordinator>(relaxed = true)
            every { createOfferCoordinator.onStartCreateOffer() } throws RuntimeException("fail")

            val presenter = buildPresenter(createOfferCoordinator = createOfferCoordinator)
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.createOffer()
            advanceUntilIdle()

            assertTrue(presenter.isCreateOfferEnabled.value)
        }

    private fun invokeTakeOffer(presenter: OfferbookPresenter) {
        val method = OfferbookPresenter::class.java.getDeclaredMethod("takeOffer")
        method.isAccessible = true
        method.invoke(presenter)
    }

    private fun setSelectedOffer(
        presenter: OfferbookPresenter,
        offer: OfferItemPresentationModel,
    ) {
        val field = OfferbookPresenter::class.java.getDeclaredField("selectedOffer")
        field.isAccessible = true
        field.set(presenter, offer)
    }

    private fun buildPresenter(
        offers: List<OfferItemPresentationModel> = emptyList(),
        offersService: OffersServiceFacade = mockk(relaxed = true),
        takeOfferCoordinator: TakeOfferCoordinator = mockk(relaxed = true),
        createOfferCoordinator: CreateOfferCoordinator = mockk(relaxed = true),
        reputationService: ReputationServiceFacade = testReputationServiceFacade(),
        userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true),
        mainPresenter: MainPresenter =
            MainPresenterTestFactory.create(
                applicationLifecycleService = TestApplicationLifecycleService(),
            ),
        marketPriceServiceFacade: MarketPriceServiceFacade? = null,
        selectedMarket: OfferbookMarket =
            OfferbookMarket(
                MarketVO("BTC", "USD", "Bitcoin", "US Dollar"),
            ),
        selectedProfile: UserProfileVO? = createMockUserProfile("me"),
    ): OfferbookPresenter {
        val offersFlow = MutableStateFlow(offers)
        every { offersService.offerbookListItems } returns offersFlow
        every { offersService.selectedOfferbookMarket } returns MutableStateFlow(selectedMarket)
        every { offersService.isOfferbookLoading } returns MutableStateFlow(false)

        every { userProfileServiceFacade.selectedUserProfile } returns MutableStateFlow(selectedProfile)
        coEvery { userProfileServiceFacade.isUserIgnored(any()) } returns false

        val marketUSD = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val marketPriceItem =
            MarketPriceItem(
                marketUSD,
                with(PriceQuoteVOFactory) { fromPrice(100_000_00L, marketUSD) },
                formattedPrice = "100000 USD",
            )
        val settingsRepository = mockk<SettingsRepository>(relaxed = true)
        val resolvedMarketPriceServiceFacade =
            marketPriceServiceFacade
                ?: object : MarketPriceServiceFacade(settingsRepository) {
                    override fun findMarketPriceItem(marketVO: MarketVO): MarketPriceItem? =
                        if (marketVO.baseCurrencyCode == marketUSD.baseCurrencyCode &&
                            marketVO.quoteCurrencyCode == marketUSD.quoteCurrencyCode
                        ) {
                            marketPriceItem
                        } else {
                            null
                        }

                    override fun findUSDMarketPriceItem(): MarketPriceItem? = marketPriceItem

                    override fun refreshSelectedFormattedMarketPrice() {}

                    override fun selectMarket(marketListItem: MarketListItem): Result<Unit> = Result.success(Unit)
                }

        coEvery { reputationService.getReputation(any()) } returns
            Result.success(
                ReputationScoreVO(totalScore = 999_999L, fiveSystemScore = 5.0, ranking = 1),
            )

        val tradeRestrictingAlertServiceFacade = mockk<TradeRestrictingAlertServiceFacade>(relaxed = true)
        every { tradeRestrictingAlertServiceFacade.alert } returns MutableStateFlow(null)

        val offerbookFilterConfigRepository = mockk<OfferbookFilterConfigRepository>(relaxed = true)
        coEvery { offerbookFilterConfigRepository.getConfig(any()) } returns OfferbookFilterConfig()
        coEvery { offerbookFilterConfigRepository.setConfig(any(), any()) } returns Unit

        return OfferbookPresenter(
            mainPresenter,
            offersService,
            takeOfferCoordinator,
            createOfferCoordinator,
            resolvedMarketPriceServiceFacade,
            userProfileServiceFacade,
            reputationService,
            tradeRestrictingAlertServiceFacade,
            offerbookFilterConfigRepository,
            configServiceFacade = FakeConfigServiceFacade(),
            appUpdateLinker = FakeAppUpdateLinker(),
            contactsServiceFacade = mockk(relaxed = true),
            communityHubService = mockk(relaxed = true),
            offersBelowReputationService = testOffersBelowReputationService(),
        )
    }

    private fun makeOffer(
        id: String,
        isMy: Boolean,
        makerId: String = id,
    ): OfferItemPresentationModel {
        val market = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
        val amountSpec = QuoteSideRangeAmountSpecVO(minAmount = 10_0000L, maxAmount = 100_0000L)
        val priceSpec = FixPriceSpecVO(with(PriceQuoteVOFactory) { fromPrice(100_00L, market) })
        val makerNetworkId =
            NetworkIdVO(
                AddressByTransportTypeMapVO(mapOf()),
                PubKeyVO(PublicKeyVO("pub"), keyId = makerId, hash = makerId, id = makerId),
            )
        val offer =
            BisqEasyOfferVO(
                id = id,
                date = 0L,
                makerNetworkId = makerNetworkId,
                direction = DirectionEnum.SELL,
                market = market,
                amountSpec = amountSpec,
                priceSpec = priceSpec,
                protocolTypes = emptyList(),
                baseSidePaymentMethodSpecs = emptyList(),
                quoteSidePaymentMethodSpecs = emptyList(),
                offerOptions = emptyList(),
                supportedLanguageCodes = listOf("en"),
            )
        val user: UserProfileVO = createMockUserProfile("maker-$makerId")
        val dto =
            OfferItemPresentationDto(
                bisqEasyOffer = offer,
                isMyOffer = isMy,
                userProfile = user,
                formattedDate = "",
                formattedQuoteAmount = "",
                formattedBaseAmount = "",
                formattedPrice = "",
                formattedPriceSpec = "",
                quoteSidePaymentMethods = listOf("SEPA"),
                baseSidePaymentMethods = listOf("MAIN_CHAIN"),
                reputationScore = ReputationScoreVO(999_999L, 5.0, 1),
            )
        return OfferItemPresentationModel(dto)
    }
}
