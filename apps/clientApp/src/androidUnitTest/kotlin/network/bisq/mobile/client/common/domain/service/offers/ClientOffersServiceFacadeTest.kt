package network.bisq.mobile.client.common.domain.service.offers

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import network.bisq.mobile.client.common.domain.websocket.ConnectionState
import network.bisq.mobile.client.common.domain.websocket.WebSocketClientService
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketEvent
import network.bisq.mobile.client.common.domain.websocket.subscription.ModificationType
import network.bisq.mobile.client.common.domain.websocket.subscription.Topic
import network.bisq.mobile.client.common.domain.websocket.subscription.WebSocketEventObserver
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.model.offerbook.MarketListItem
import network.bisq.mobile.data.model.offerbook.OfferbookMarket
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.FloatPriceSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.OfferFormattingUtil
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.test.coroutines.StandardTestDispatcherProvider
import network.bisq.mobile.test.coroutines.TrackingDefaultDispatcherProvider
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ClientOffersServiceFacadeTest : ClientKoinIntegrationTestBase() {
    private val marketPriceServiceFacade =
        object : MarketPriceServiceFacade(mockk(relaxed = true)) {
            override fun findMarketPriceItem(marketVO: MarketVO) = null

            override fun findUSDMarketPriceItem() = null

            override fun refreshSelectedFormattedMarketPrice() {}

            override fun selectMarket(marketListItem: MarketListItem) = Result.success(Unit)

            fun setSelectedMarketPrice(item: MarketPriceItem) {
                _selectedMarketPriceItem.value = item
            }
        }
    private val apiGateway: OfferbookApiGateway = mockk(relaxed = true)
    private val json = Json { ignoreUnknownKeys = true }
    private val webSocketClientService: WebSocketClientService = mockk(relaxed = true)
    private val connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected())
    private val ignoredProfileIds = MutableStateFlow<Set<String>>(emptySet())
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)
    private lateinit var facade: ClientOffersServiceFacade

    /** Set by [activateWithOffers], for the tests that need to deliver a second NUM_OFFERS event. */
    private lateinit var numOffersObserver: WebSocketEventObserver

    private val usdMarket = MarketVO("BTC", "USD", "Bitcoin", "US Dollar")
    private val brlMarket = MarketVO("BTC", "BRL", "Bitcoin", "Brazilian Real")

    override fun onSetup() {
        every { webSocketClientService.connectionState } returns connectionState
        // Neutral default for the REST fast-path so existing tests are unaffected; an empty result
        // is a no-op (the subscription remains the source of truth for empty markets).
        coEvery { apiGateway.getOffers(any()) } returns Result.success(emptyList())
        coEvery { apiGateway.subscribeOffers() } returns WebSocketEventObserver()
        every { userProfileServiceFacade.ignoredProfileIds } returns ignoredProfileIds
        facade =
            ClientOffersServiceFacade(
                marketPriceServiceFacade = marketPriceServiceFacade,
                apiGateway = apiGateway,
                json = json,
                webSocketClientService = webSocketClientService,
                userProfileServiceFacade = userProfileServiceFacade,
                // Everything the facade launches lands on [testDispatcher]: `serviceScope` already
                // did via `Dispatchers.setMain`, and this closes the last hole — the markets job and
                // the price-refresh debounce used to run on a real `Dispatchers.Default` thread, so
                // their `offersMutex` acquisitions were ordered by the wall clock and no amount of
                // virtual-time control could settle them.
                dispatcherProvider = StandardTestDispatcherProvider(testDispatcher),
            )
    }

    @Test
    fun `activate subscribes to num offers`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver

            facade.activate()
            advanceUntilIdle()

            coVerify { apiGateway.subscribeNumOffers() }
        }

    @Test
    fun `activate subscribes to offers`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.subscribeOffers() }
        }

    @Test
    fun `selectOfferbookMarket does not re-subscribe when offers subscription started at activate`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.subscribeOffers() }
        }

    @Test
    fun `activate tolerates num offers subscription failure`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } throws RuntimeException("subscribe failed")

            facade.activate()
            advanceUntilIdle()
        }

    @Test
    fun `activate tolerates offers subscription failure`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } throws RuntimeException("subscribe failed")

            facade.activate()
            advanceUntilIdle()
        }

    @Test
    fun `malformed offers event is skipped and the subscription keeps delivering later events`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            offersObserver.setEvent(offersEvent("not-a-valid-offers-payload", sequenceNumber = 1))
            advanceUntilIdle()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "good-offer"), sequenceNumber = 2))
            advanceUntilIdle()

            // The malformed event must not tear down the subscription (no re-subscribe) and the
            // following valid event must still populate the offerbook.
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }
            assertEquals(
                "good-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
        }

    @Test
    fun `failed offers subscription at activate allows retry on market select`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } throws RuntimeException("subscribe failed") andThen offersObserver

            facade.activate()
            advanceUntilIdle()
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            coVerify(exactly = 2) { apiGateway.subscribeOffers() }
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "retry-offer")))
            advanceUntilIdle()

            assertEquals(1, facade.offerbookListItems.value.size)
            assertEquals(
                "retry-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
        }

    @Test
    fun `num offers websocket event updates market list`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket))

            facade.activate()
            advanceUntilIdle()

            connectionState.value = ConnectionState.Connected
            waitUntil { facade.offerbookMarketItems.value.isNotEmpty() }

            numOffersObserver.setEvent(numOffersEvent("""{"USD": 5}"""))
            advanceUntilIdle()

            assertEquals(
                5,
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers,
            )
        }

    @Test
    fun `cached num offers replayed when markets load after websocket snapshot`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket))

            facade.activate()
            advanceUntilIdle()

            numOffersObserver.setEvent(numOffersEvent("""{"USD": 7}"""))
            advanceUntilIdle()

            connectionState.value = ConnectionState.Connected
            waitUntil { facade.offerbookMarketItems.value.isNotEmpty() }

            assertEquals(
                7,
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers,
            )
        }

    @Test
    fun `offers of the previous node are gone after a restart`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver andThen WebSocketEventObserver()
            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "previous-node-offer")))
            advanceUntilIdle()
            assertEquals(1, facade.offerbookListItems.value.size)

            facade.deactivate()

            assertTrue(facade.offerbookListItems.value.isEmpty())
            assertFalse(facade.isOfferbookLoading.value)

            // Reselecting the market reads the cache, which must not still hold the previous node's offers
            facade.activate()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 0))
            advanceUntilIdle()

            assertTrue(facade.offerbookListItems.value.isEmpty())
        }

    @Test
    fun `deactivate clears offerbook markets`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver

            facade.activate()
            advanceUntilIdle()
            numOffersObserver.setEvent(numOffersEvent("""{"USD": 3}"""))
            advanceUntilIdle()

            facade.deactivate()
            advanceUntilIdle()

            assertTrue(facade.offerbookMarketItems.value.isEmpty())
        }

    @Test
    fun `sorted market list keeps following the market list after a restart`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket, brlMarket))
            backgroundScope.launch(testDispatcher) { facade.sortedOfferbookMarketItems.collect {} }
            facade.activate()
            advanceUntilIdle()

            facade.deactivate()
            facade.activate()
            connectionState.value = ConnectionState.Connected
            advanceUntilIdle()

            assertEquals(
                setOf(usdMarket, brlMarket),
                facade.sortedOfferbookMarketItems.value
                    .map { it.market }
                    .toSet(),
            )
        }

    @Test
    fun `market list shows only the new node's markets after a restart`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket, brlMarket))
            connectionState.value = ConnectionState.Connected
            facade.activate()
            advanceUntilIdle()

            facade.deactivate()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket))
            facade.activate()
            advanceUntilIdle()

            assertEquals(listOf(usdMarket), facade.offerbookMarketItems.value.map { it.market })
        }

    @Test
    fun `selected market the new node does not offer is dropped after a restart`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket, brlMarket))
            connectionState.value = ConnectionState.Connected
            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, 0))
            advanceUntilIdle()

            facade.deactivate()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket))
            facade.activate()
            advanceUntilIdle()

            assertEquals(OfferbookMarket.EMPTY, facade.selectedOfferbookMarket.value)
        }

    @Test
    fun `selected market the new node offers stays after a restart`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(usdMarket, brlMarket))
            connectionState.value = ConnectionState.Connected
            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, 0))
            advanceUntilIdle()

            facade.deactivate()
            facade.activate()
            advanceUntilIdle()

            assertEquals(brlMarket, facade.selectedOfferbookMarket.value.market)
        }

    /** A publisher still running when deactivate starts must not refill the market list it clears. */
    @Test
    fun `deactivate leaves the market list empty when a markets fetch finishes during it`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.getMarkets() } coAnswers {
                withContext(NonCancellable) { delay(1_000) }
                Result.success(listOf(usdMarket))
            }
            facade.activate()
            advanceUntilIdle()
            connectionState.value = ConnectionState.Connected
            runCurrent()

            facade.deactivate()
            advanceUntilIdle()

            assertTrue(facade.offerbookMarketItems.value.isEmpty())
        }

    /**
     * After the loading timeout fires, the OFFERS subscription must stay alive and the guard must
     * stay set: re-selecting a market must NOT re-subscribe. Re-subscribing would cancel the
     * in-flight subscription that is about to deliver its snapshot — which is exactly why, before
     * this fix, offers only appeared after navigating back and forth on a slow Tor cold start.
     */
    @Test
    fun `loading timeout keeps the subscription alive and re-selection does not re-subscribe`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }

            // Loading timeout (30s) fires — spinner stops but the subscription stays alive
            advanceTimeBy(31_000L)
            advanceUntilIdle()
            assertEquals(false, facade.isOfferbookLoading.value)

            // Re-selecting the same market must not trigger a second subscription
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }

            // The late snapshot still lands on the original (alive) subscription and populates
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "late-offer")))
            advanceUntilIdle()
            assertEquals(1, facade.offerbookListItems.value.size)
        }

    /**
     * Distinguishes "NUM_OFFERS not received yet" (unknown) from "confirmed zero": an empty OFFERS
     * snapshot for a market whose count we don't know yet must keep the spinner, not flash a false
     * "no offers".
     */
    @Test
    fun `empty offers snapshot keeps loading while numOffers is unknown`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()

            // No NUM_OFFERS event delivered → count for BRL is unknown
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            runCurrent()

            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 1))
            runCurrent()

            assertTrue(facade.isOfferbookLoading.value)
        }

    /**
     * Happy path control: when the subscription is alive and serving data, switching
     * markets must NOT re-subscribe (filters are applied in-process against the cache).
     */
    @Test
    fun `subsequent selectOfferbookMarket does not re-subscribe while subscription is alive`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()
            // NUM_OFFERS explicitly reports zero for BRL, so an empty snapshot is authoritative.
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}"""))
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 0))
            // runCurrent() processes the launches without advancing the virtual clock past
            // the loading timeout — otherwise the timeout would fire first, muddying this
            // happy-path test.
            runCurrent()

            // Delivering an event causes applyOffersToSelectedMarket to set isLoading=false
            // and cancel the timeout, so the timeout will not fire even after advanceUntilIdle.
            offersObserver.setEvent(offersEvent("[]"))
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(usdMarket, numOffers = 82))
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.subscribeOffers() }
        }

    /**
     * The subscription collector job and loading timeout job must be cancelled on
     * `deactivate()` so they don't linger past the facade's lifecycle.
     */
    @Test
    fun `deactivate cancels active subscription so re-activate cleanly re-subscribes`() =
        runTest {
            val firstObserver = WebSocketEventObserver()
            val secondObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returnsMany listOf(firstObserver, secondObserver)

            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()
            coVerify(exactly = 1) { apiGateway.subscribeOffers() }

            facade.deactivate()
            advanceUntilIdle()

            facade.activate()
            advanceUntilIdle()
            facade.selectOfferbookMarket(MarketListItem.from(usdMarket, numOffers = 82))
            advanceUntilIdle()

            coVerify(exactly = 2) { apiGateway.subscribeOffers() }
        }

    /**
     * Core regression for the "empty offers after cold start over Tor" bug: the initial OFFERS
     * snapshot can arrive AFTER the loading timeout on a slow Tor connection. The timeout must
     * only stop the spinner — it must NOT tear down the subscription — so a late snapshot still
     * populates the list reactively without the user having to re-enter the market.
     */
    @Test
    fun `offers delivered after loading timeout still populate because subscription stays alive`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            // advanceUntilIdle drives past the loading timeout, which must fire and stop the spinner
            advanceUntilIdle()
            assertEquals(false, facade.isOfferbookLoading.value)

            // Late snapshot arrives well after the timeout — the still-alive collector must consume it
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "late-offer")))
            advanceUntilIdle()

            assertEquals(1, facade.offerbookListItems.value.size)
            assertEquals(
                "late-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
        }

    /**
     * Count-aware loading: when the OFFERS snapshot slice for the selected market is empty but
     * NUM_OFFERS says the market has offers, we keep the spinner instead of flashing a false
     * "no offers" — then clear it once the real offers land.
     */
    @Test
    fun `empty offers snapshot keeps loading while numOffers indicates offers exist`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(brlMarket))

            facade.activate()
            advanceUntilIdle()
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 15}"""))
            connectionState.value = ConnectionState.Connected
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            // runCurrent processes the subscribe launch without advancing the virtual clock
            // past the loading timeout, so the timeout does not pre-empt the count-aware check.
            runCurrent()

            // Empty snapshot slice for BRL, but NUM_OFFERS says 15 → keep the spinner
            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 1))
            runCurrent()
            assertTrue(facade.isOfferbookLoading.value)

            // Real offers arrive → loading clears and the list populates
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o1"), sequenceNumber = 2))
            runCurrent()
            assertEquals(false, facade.isOfferbookLoading.value)
            assertEquals(1, facade.offerbookListItems.value.size)
        }

    /**
     * Control for the count-aware guard: when NUM_OFFERS says the market has no offers, an empty
     * snapshot is authoritative — loading must clear so the "no offers" state can render.
     */
    @Test
    fun `empty offers snapshot clears loading when numOffers indicates no offers`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(brlMarket))

            facade.activate()
            advanceUntilIdle()
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}"""))
            connectionState.value = ConnectionState.Connected
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 0))
            runCurrent()

            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 1))
            runCurrent()

            assertEquals(false, facade.isOfferbookLoading.value)
        }

    // -------------------------------------------------------------------------
    // Ignored makers
    //
    // An ignored maker's offer is not a valid offerbook entry — the same rule the node applies in
    // `isValidOfferbookMessage`. Filtering here rather than in the presenter is what makes ignoring
    // take effect immediately, since the presenter's pipeline has no reason to re-run on its own.
    // -------------------------------------------------------------------------

    /**
     * Drives the facade to "market selected, offers delivered", in the order the longer-form tests
     * in this class use: the markets collector only starts once the test dispatcher has run, so
     * `advanceUntilIdle` has to come before anything that reads what it publishes.
     */
    private suspend fun TestScope.activateWithOffers(
        payload: String,
        numOffers: Int,
    ): WebSocketEventObserver {
        val numOffersObserver = WebSocketEventObserver().also { this@ClientOffersServiceFacadeTest.numOffersObserver = it }
        val offersObserver = WebSocketEventObserver()
        coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
        coEvery { apiGateway.subscribeOffers() } returns offersObserver
        coEvery { apiGateway.getMarkets() } returns Result.success(listOf(brlMarket))

        facade.activate()
        advanceUntilIdle()
        connectionState.value = ConnectionState.Connected
        waitUntil { facade.offerbookMarketItems.value.isNotEmpty() }
        numOffersObserver.setEvent(numOffersEvent("""{"BRL": $numOffers}"""))
        advanceUntilIdle()

        facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = numOffers))
        runCurrent()
        offersObserver.setEvent(offersEvent(payload, sequenceNumber = 1))
        return offersObserver
    }

    /**
     * The node leaves ignored makers out of NUM_OFFERS but still sends their offers on OFFERS. The
     * offer is hidden and the market keeps the node's count, which already matches the list.
     */
    @Test
    fun `offers from an already ignored maker are never published and the count is the node's`() =
        runTest {
            ignoredProfileIds.value = setOf("maker-a")

            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a", "o2" to "maker-b"), numOffers = 1)
            advanceUntilIdle()

            // `waitUntil` rather than a bare assertion throughout these tests: the facade publishes
            // from its own (real) scope, which advanceUntilIdle does not settle, so sampling races
            // the publish.
            waitUntil { facade.offerbookListItems.value.map { it.offerId } == listOf("o2") }
            waitUntil {
                facade.offerbookMarketItems.value
                    .singleOrNull()
                    ?.numOffers == 1
            }
        }

    @Test
    fun `ignoring a maker removes their offer from the published list`() =
        runTest {
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a", "o2" to "maker-b"), numOffers = 2)
            advanceUntilIdle()
            waitUntil { facade.offerbookListItems.value.size == 2 }

            ignoredProfileIds.value = setOf("maker-a")
            advanceUntilIdle()

            waitUntil { facade.offerbookListItems.value.map { it.offerId } == listOf("o2") }
        }

    /**
     * The per-market cache keeps every offer and the filter is applied on publish, so un-ignoring
     * restores the offer immediately rather than waiting for the next snapshot or refetch.
     */
    @Test
    fun `un-ignoring a maker restores their offer`() =
        runTest {
            ignoredProfileIds.value = setOf("maker-a")
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a", "o2" to "maker-b"), numOffers = 2)
            advanceUntilIdle()
            waitUntil { facade.offerbookListItems.value.size == 1 }

            ignoredProfileIds.value = emptySet()
            advanceUntilIdle()

            waitUntil {
                facade.offerbookListItems.value
                    .map { it.offerId }
                    .sorted() == listOf("o1", "o2")
            }
        }

    /**
     * The count-aware spinner is judged on the unfiltered snapshot. Here the node's recount after
     * the ignore has not reached us yet, so NUM_OFFERS still says 1; judging arrival on the filtered
     * list would keep the spinner up instead of showing "no offers".
     */
    @Test
    fun `loading clears even when every offer in the market is from an ignored maker`() =
        runTest {
            ignoredProfileIds.value = setOf("maker-a")

            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a"), numOffers = 1)
            advanceUntilIdle()

            waitUntil { !facade.isOfferbookLoading.value }
            assertTrue(facade.offerbookListItems.value.isEmpty())
        }

    /**
     * The cache holds an ignored maker's offer that NUM_OFFERS leaves out. That difference alone must
     * not make every reselect reconcile the market over REST: the comparison is against the offers
     * this device shows. The opposite case is covered by `reselecting a market with a stale cache
     * count reconciles via rest`.
     */
    @Test
    fun `reselecting a market whose only extra cached offer is ignored does not reconcile via rest`() =
        runTest {
            ignoredProfileIds.value = setOf("maker-a")
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a", "o2" to "maker-b"), numOffers = 1)
            advanceUntilIdle()
            waitUntil { facade.offerbookListItems.value.map { it.offerId } == listOf("o2") }
            // The cold select prefetched once, before anything was cached.
            coVerify(exactly = 1) { apiGateway.getOffers("BRL") }

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.getOffers("BRL") }
        }

    /**
     * REST fast-path: on market selection we fetch the market's offers directly, which returns
     * without waiting for the OFFERS subscription snapshot.
     */
    @Test
    fun `rest prefetch populates offers before the subscription snapshot arrives`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns WebSocketEventObserver() // never delivers
            coEvery { apiGateway.getOffers("BRL") } returns Result.success(listOf(buildOfferDto("rest-offer", brlMarket)))

            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            assertEquals(1, facade.offerbookListItems.value.size)
            assertEquals(
                "rest-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
            assertEquals(false, facade.isOfferbookLoading.value)
        }

    @Test
    fun `market dependent offers show the current market price as soon as they are listed`() =
        runTest {
            val marketPrice = PriceQuoteVOFactory.fromPrice(100_000_0000L, brlMarket)
            marketPriceServiceFacade.setSelectedMarketPrice(MarketPriceItem(brlMarket, marketPrice, ""))
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns WebSocketEventObserver() // never delivers
            coEvery { apiGateway.getOffers("BRL") } returns
                Result.success(listOf(buildOfferDto("float-offer", brlMarket, priceSpec = FloatPriceSpecVO(0.0))))

            facade.activate()
            runCurrent()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            // Not past the price tick debounce: the list itself must apply the known market price
            runCurrent()

            val offer = facade.offerbookListItems.value.single()
            assertEquals(OfferFormattingUtil.formatPrice(marketPrice), offer.formattedPrice.value)
        }

    @Test
    fun `a language change reformats fixed prices without a market price update`() =
        runTest {
            val originalLocale = Locale.getDefault()
            val originalLanguage = I18nSupport.currentLanguage.value
            try {
                I18nSupport.setLanguage("en")
                val marketPrice = PriceQuoteVOFactory.fromPrice(100_000_0000L, brlMarket)
                marketPriceServiceFacade.setSelectedMarketPrice(MarketPriceItem(brlMarket, marketPrice, ""))
                coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
                coEvery { apiGateway.subscribeOffers() } returns WebSocketEventObserver() // never delivers
                val fixedPrice = PriceQuoteVOFactory.fromPrice(1_234_5678L, brlMarket)
                coEvery { apiGateway.getOffers("BRL") } returns
                    Result.success(listOf(buildOfferDto("fixed-offer", brlMarket, priceSpec = FixPriceSpecVO(fixedPrice))))
                facade.activate()
                runCurrent()
                facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
                runCurrent()
                val offer = facade.offerbookListItems.value.single()
                assertEquals("1,234.57 BTC/BRL", offer.formattedPrice.value)

                I18nSupport.setLanguage("es")
                runCurrent()

                assertEquals("1.234,57 BTC/BRL", offer.formattedPrice.value)
            } finally {
                I18nSupport.setLanguage(originalLanguage)
                Locale.setDefault(originalLocale)
            }
        }

    /**
     * The REST fast-path is best-effort: if the endpoint fails (e.g. not supported by the node),
     * we fall back to the OFFERS subscription exactly as before.
     */
    @Test
    fun `rest prefetch failure is tolerated and the subscription still populates`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getOffers("BRL") } throws RuntimeException("endpoint not available")

            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "sub-offer")))
            advanceUntilIdle()

            assertEquals(1, facade.offerbookListItems.value.size)
            assertEquals(
                "sub-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
        }

    /**
     * The OFFERS subscription remains the source of truth: when its snapshot arrives it replaces the
     * REST-prefetched head-start data for that market.
     */
    @Test
    fun `subscription snapshot overrides the rest prefetched offers`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getOffers("BRL") } returns Result.success(listOf(buildOfferDto("rest-offer", brlMarket)))

            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 15))
            advanceUntilIdle()

            // REST head-start populated first
            assertEquals(
                "rest-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )

            // Authoritative subscription snapshot (REPLACE) supersedes the REST data
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "sub-offer")))
            advanceUntilIdle()

            assertEquals(1, facade.offerbookListItems.value.size)
            assertEquals(
                "sub-offer",
                facade.offerbookListItems.value
                    .single()
                    .offerId,
            )
        }

    /**
     * The node sends a REPLACE only as the snapshot of the subscription, which holds the offers of every market. A
     * market it leaves out has no offers, so the offers cached for it while the client was offline must go.
     */
    @Test
    fun `resubscribe snapshot without the selected market clears its offers`() =
        runTest {
            val offersObserver = activateWithOffers(offersPayload(brlMarket, "o1"), numOffers = 1)
            advanceUntilIdle()
            assertEquals(listOf("o1"), facade.offerbookListItems.value.map { it.offerId })

            // Reconnect: the offer was taken meanwhile, so the market is empty
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}""", sequenceNumber = 2))
            offersObserver.resetSequence()
            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 0))
            advanceUntilIdle()

            assertTrue(facade.offerbookListItems.value.isEmpty())
            assertFalse(facade.isOfferbookLoading.value)
        }

    @Test
    fun `resubscribe snapshot drops the cached markets it does not hold`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            facade.activate()
            advanceUntilIdle()
            offersObserver.setEvent(
                offersEvent(
                    json.encodeToString(listOf(buildOfferDto("brl-1", brlMarket, makerId = "makerA"), buildOfferDto("usd-1", usdMarket, makerId = "makerA"))),
                    sequenceNumber = 0,
                ),
            )
            advanceUntilIdle()

            offersObserver.resetSequence()
            offersObserver.setEvent(offersEvent(offersPayloadByMaker(brlMarket, "brl-1" to "makerA"), sequenceNumber = 0))
            advanceUntilIdle()

            assertEquals(listOf("brl-1"), facade.offersByAuthor("makerA").offers.map { it.offerId })
        }

    /**
     * A REST response requested before a reconnect snapshot may predate it: the snapshot, not the older response,
     * decides what the market holds.
     */
    @Test
    fun `rest response requested before a snapshot does not restore offers it removed`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            val restResponse = CompletableDeferred<Result<List<OfferItemPresentationDto>>>()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getOffers("BRL") } coAnswers { restResponse.await() }
            facade.activate()
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            advanceUntilIdle()

            // The offer is taken before the snapshot is built, so the snapshot holds no BRL offers
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}""", sequenceNumber = 0))
            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 0))
            advanceUntilIdle()

            restResponse.complete(Result.success(listOf(buildOfferDto("taken-offer", brlMarket))))
            advanceUntilIdle()

            assertTrue(facade.offerbookListItems.value.isEmpty())
            assertFalse(facade.isOfferbookLoading.value)
        }

    /**
     * Regression for "created offer not visible until re-entering the market": NUM_OFFERS bumps the
     * count promptly, but the OFFERS ADDED push can lag on a slow connection. On reselect, a count
     * mismatch (cached offers != NUM_OFFERS) reconciles the cache via REST so the new offer shows.
     */
    @Test
    fun `reselecting a market with a stale cache count reconciles via rest`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            advanceUntilIdle()

            // First cold select: the subscription delivers a single offer for BRL
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            advanceUntilIdle()
            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o1"), sequenceNumber = 1))
            advanceUntilIdle()
            assertEquals(1, facade.offerbookListItems.value.size)

            // NUM_OFFERS now reports 2 (an offer was just created) but the OFFERS ADDED hasn't arrived
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 2}"""))
            advanceUntilIdle()

            // Reselect → count mismatch (cached 1 vs numOffers 2) → REST reconcile returns the real 2
            coEvery { apiGateway.getOffers("BRL") } returns
                Result.success(listOf(buildOfferDto("o1", brlMarket), buildOfferDto("o2", brlMarket)))
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 2))
            advanceUntilIdle()

            assertEquals(2, facade.offerbookListItems.value.size)
            assertEquals(
                setOf("o1", "o2"),
                facade.offerbookListItems.value
                    .map { it.offerId }
                    .toSet(),
            )
        }

    /**
     * The market list advertises NUM_OFFERS; entering a market whose OFFERS snapshot hasn't landed
     * yet must expose a syncing state (drives an honest loading UI instead of a false "no offers"
     * against the advertised count), clearing once the cached offers catch up.
     */
    @Test
    fun `syncing state is exposed while advertised count exceeds cached offers and clears when they arrive`() =
        runTest {
            val numOffersObserver = WebSocketEventObserver()
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getMarkets() } returns Result.success(listOf(brlMarket))

            facade.activate()
            advanceUntilIdle()
            connectionState.value = ConnectionState.Connected
            waitUntil { facade.offerbookMarketItems.value.isNotEmpty() }
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 1}"""))
            advanceUntilIdle()

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            runCurrent()
            // Advertised 1, cached 0 -> the snapshot is pending and the syncing state must expose it
            facade.isSyncingSelectedMarketOffers
                .filter { it }
                .first()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o1"), sequenceNumber = 1))
            advanceUntilIdle()
            // Cached offers caught up with the advertised count -> syncing clears
            facade.isSyncingSelectedMarketOffers
                .filter { !it }
                .first()
        }

    /**
     * Ignoring a maker hides their offers at once, but the market count stays the node's: the node
     * recounts NUM_OFFERS without that maker and the count follows when the recount arrives. Same
     * in reverse for un-ignoring.
     *
     * Asserted on the two inputs rather than on [isSyncingSelectedMarketOffers] itself, which is
     * `advertised > offers.size` (`OffersServiceFacade`) and therefore false exactly when these are
     * equal. Its `WhileSubscribed` sharing resets it to the initial `false` between collections, so
     * an assertion on it would pass whatever the inputs are. The wiring of the flow itself is covered
     * by `syncing state is exposed while advertised count exceeds cached offers…` above.
     */
    @Test
    fun `market count follows the node's recount when a maker is ignored and un-ignored`() =
        runTest {
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a", "o2" to "maker-b"), numOffers = 2)
            advanceUntilIdle()
            waitUntil { facade.offerbookListItems.value.size == 2 }

            ignoredProfileIds.value = setOf("maker-a")
            advanceUntilIdle()
            waitUntil { facade.offerbookListItems.value.map { it.offerId } == listOf("o2") }
            // Not corrected locally: the node's recount is still on its way.
            assertEquals(
                2,
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers,
            )

            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 1}""", sequenceNumber = 2))
            waitUntil {
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers == 1
            }

            ignoredProfileIds.value = emptySet()
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 2}""", sequenceNumber = 3))
            waitUntil { facade.offerbookListItems.value.size == 2 }
            waitUntil {
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers == 2
            }
        }

    @Test
    fun `market with only ignored makers reports zero offers and clears loading`() =
        runTest {
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "maker-a"), numOffers = 1)
            advanceUntilIdle()

            ignoredProfileIds.value = setOf("maker-a")
            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}""", sequenceNumber = 2))
            advanceUntilIdle()

            waitUntil { facade.offerbookListItems.value.isEmpty() }
            waitUntil {
                facade.offerbookMarketItems.value
                    .single()
                    .numOffers == 0
            }
            waitUntil { !facade.isOfferbookLoading.value }
        }

    /**
     * Building a model per offer for a large snapshot stalls the UI when done on main, so the OFFERS
     * collector applies on the default dispatcher. Observed through the ignore-set read every apply
     * makes, which records whether the default dispatcher is the one running it.
     */
    @Test
    fun `offers events are applied on the default dispatcher`() =
        runTest {
            val dispatchers = TrackingDefaultDispatcherProvider(testDispatcher)
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            val readsOnDefault = mutableListOf<Boolean>()
            every { userProfileServiceFacade.ignoredProfileIds } answers {
                readsOnDefault += dispatchers.isRunningOnDefault
                ignoredProfileIds
            }
            facade =
                ClientOffersServiceFacade(
                    marketPriceServiceFacade = marketPriceServiceFacade,
                    apiGateway = apiGateway,
                    json = json,
                    webSocketClientService = webSocketClientService,
                    userProfileServiceFacade = userProfileServiceFacade,
                    dispatcherProvider = dispatchers,
                )
            facade.activate()
            advanceUntilIdle()
            readsOnDefault.clear()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o1")))
            advanceUntilIdle()

            assertTrue(readsOnDefault.isNotEmpty())
            assertTrue(readsOnDefault.all { it })
        }

    /** The collector starts once the default dispatcher picks it up; the replay must still hand it the snapshot. */
    @Test
    fun `offers snapshot followed at once by a delta keeps both`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } answers {
                // Queued now, so it runs before anything the facade schedules after subscribing.
                launch {
                    offersObserver.setEvent(
                        offersEvent(json.encodeToString(listOf(buildOfferDto("o1", brlMarket, makerId = "makerA", date = 1L))), sequenceNumber = 1),
                    )
                    offersObserver.setEvent(
                        offersEvent(
                            json.encodeToString(listOf(buildOfferDto("o2", brlMarket, makerId = "makerA", date = 2L))),
                            sequenceNumber = 2,
                            modificationType = ModificationType.ADDED,
                        ),
                    )
                }
                offersObserver
            }

            facade.activate()
            advanceUntilIdle()

            assertEquals(listOf("o2", "o1"), facade.offersByAuthor("makerA").offers.map { it.offerId })
        }

    /** A zero count that lands after the empty snapshot is what confirms the market empty. */
    @Test
    fun `zero numOffers arriving after an empty snapshot clears loading`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            val numOffersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns numOffersObserver
            coEvery { apiGateway.subscribeOffers() } returns offersObserver

            facade.activate()
            runCurrent()
            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 0))
            runCurrent()
            offersObserver.setEvent(offersEvent("[]", sequenceNumber = 1))
            runCurrent()
            assertTrue(facade.isOfferbookLoading.value)

            numOffersObserver.setEvent(numOffersEvent("""{"BRL": 0}"""))
            runCurrent()

            assertFalse(facade.isOfferbookLoading.value)
        }

    /** A caller cancelled mid-deactivate must still leave the facade deactivated, so it can activate again. */
    @Test
    fun `deactivate from a cancelled caller still completes`() =
        runTest {
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            facade.activate()
            advanceUntilIdle()

            launch {
                cancel()
                facade.deactivate()
            }
            advanceUntilIdle()

            facade.activate()
            advanceUntilIdle()
        }

    private fun offersEvent(
        payload: String,
        sequenceNumber: Int = 1,
        modificationType: ModificationType = ModificationType.REPLACE,
    ) = WebSocketEvent(
        topic = Topic.OFFERS,
        subscriberId = "offers-test",
        deferredPayload = payload,
        modificationType = modificationType,
        sequenceNumber = sequenceNumber,
    )

    // ---- offersByAuthor: the peer profile's "Trade again" data source ----

    @Test
    fun `offersByAuthor filters by maker across the cache and sorts newest first`() =
        runTest {
            val payload =
                json.encodeToString(
                    listOf(
                        buildOfferDto("old-brl", brlMarket, makerId = "makerA", date = 1_000L),
                        buildOfferDto("other-maker", brlMarket, makerId = "makerB", date = 5_000L),
                        buildOfferDto("new-brl", brlMarket, makerId = "makerA", date = 9_000L),
                    ),
                )
            activateWithOffers(payload, numOffers = 3)
            advanceUntilIdle()

            val snapshot = facade.offersByAuthor("makerA")

            assertEquals(listOf("new-brl", "old-brl"), snapshot.offers.map { it.offerId })
            assertFalse(snapshot.mayBeIncomplete)
        }

    /** Advertised 5 vs 1 cached: the OFFERS snapshot has not caught up (Tor cold start). */
    @Test
    fun `offersByAuthor is honest about an incomplete cache`() =
        runTest {
            activateWithOffers(offersPayloadByMaker(brlMarket, "o1" to "makerA"), numOffers = 5)
            advanceUntilIdle()

            val snapshot = facade.offersByAuthor("makerA")

            assertEquals(listOf("o1"), snapshot.offers.map { it.offerId })
            assertTrue(snapshot.mayBeIncomplete)
        }

    @Test
    fun `offersByAuthor before any subscription reports possibly incomplete`() =
        runTest {
            val snapshot = facade.offersByAuthor("makerA")

            assertTrue(snapshot.offers.isEmpty())
            assertTrue(snapshot.mayBeIncomplete)
        }

    // ---- Seller reputation verdict: the node judges, the phone reads (bisq2#5095) ----

    /** The node re-sends ADDED with the same offer id when the verdict flips; the item is replaced. */
    @Test
    fun `an added event for a known offer id replaces the cached item`() =
        runTest {
            val offersObserver =
                activateWithOffers(
                    json.encodeToString(listOf(buildOfferDto("o1", brlMarket, makerId = "makerA", verdict = true))),
                    numOffers = 1,
                )
            advanceUntilIdle()
            assertEquals(
                true,
                facade
                    .offersByAuthor("makerA")
                    .offers
                    .single()
                    .hasSellerSufficientReputation,
            )

            offersObserver.setEvent(
                offersEvent(
                    json.encodeToString(listOf(buildOfferDto("o1", brlMarket, makerId = "makerA", verdict = false))),
                    sequenceNumber = 2,
                    modificationType = ModificationType.ADDED,
                ),
            )
            advanceUntilIdle()

            val offers = facade.offersByAuthor("makerA").offers
            assertEquals(listOf("o1"), offers.map { it.offerId })
            assertEquals(false, offers.single().hasSellerSufficientReputation)
        }

    /** A node before bisq2#5095 sends no verdict: the item still decodes and carries no verdict. */
    @Test
    fun `an offer payload without the verdict decodes with a null verdict`() =
        runTest {
            val item = json.encodeToJsonElement(buildOfferDto("o1", brlMarket, makerId = "makerA", verdict = true)).jsonObject
            val payload = json.encodeToString(listOf(JsonObject(item - "hasSellerSufficientReputation")))
            activateWithOffers(payload, numOffers = 1)
            advanceUntilIdle()

            assertNull(
                facade
                    .offersByAuthor("makerA")
                    .offers
                    .single()
                    .hasSellerSufficientReputation,
            )
        }

    @Test
    fun `offers revision advances on snapshot, delta, removal and rest prefetch`() =
        runTest {
            val offersObserver = WebSocketEventObserver()
            coEvery { apiGateway.subscribeNumOffers() } returns WebSocketEventObserver()
            coEvery { apiGateway.subscribeOffers() } returns offersObserver
            coEvery { apiGateway.getOffers("BRL") } returns Result.success(listOf(buildOfferDto("rest-offer", brlMarket)))
            facade.activate()
            advanceUntilIdle()
            var revision = facade.offersRevision.value

            fun assertAdvanced() {
                val now = facade.offersRevision.value
                assertTrue(now > revision, "revision $now did not advance past $revision")
                revision = now
            }

            facade.selectOfferbookMarket(MarketListItem.from(brlMarket, numOffers = 1))
            advanceUntilIdle()
            assertAdvanced()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o1"), sequenceNumber = 1))
            advanceUntilIdle()
            assertAdvanced()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o2"), sequenceNumber = 2, modificationType = ModificationType.ADDED))
            advanceUntilIdle()
            assertAdvanced()

            offersObserver.setEvent(offersEvent(offersPayload(brlMarket, "o2"), sequenceNumber = 3, modificationType = ModificationType.REMOVED))
            advanceUntilIdle()
            assertAdvanced()
        }

    private fun offersPayload(
        market: MarketVO,
        vararg offerIds: String,
    ): String = json.encodeToString(offerIds.map { buildOfferDto(it, market) })

    /** Payload where each offer is authored by its own maker, so ignoring can be targeted. */
    private fun offersPayloadByMaker(
        market: MarketVO,
        vararg offerIdToMakerId: Pair<String, String>,
    ): String = json.encodeToString(offerIdToMakerId.map { (offerId, makerId) -> buildOfferDto(offerId, market, makerId) })

    private fun buildOfferDto(
        id: String,
        market: MarketVO,
        makerId: String = "id",
        date: Long = 0L,
        verdict: Boolean? = null,
        priceSpec: PriceSpecVO = FixPriceSpecVO(PriceQuoteVOFactory.fromPrice(100_00L, market)),
    ): OfferItemPresentationDto {
        val makerNetworkId =
            NetworkIdVO(
                AddressByTransportTypeMapVO(mapOf()),
                PubKeyVO(PublicKeyVO("pub"), keyId = "key", hash = "hash", id = makerId),
            )
        val offer =
            BisqEasyOfferVO(
                id = id,
                date = date,
                makerNetworkId = makerNetworkId,
                direction = DirectionEnum.BUY,
                market = market,
                amountSpec = QuoteSideFixedAmountSpecVO(100_00L),
                priceSpec = priceSpec,
                protocolTypes = emptyList(),
                baseSidePaymentMethodSpecs = emptyList(),
                quoteSidePaymentMethodSpecs = emptyList(),
                offerOptions = emptyList(),
                supportedLanguageCodes = emptyList(),
            )
        return OfferItemPresentationDto(
            bisqEasyOffer = offer,
            isMyOffer = false,
            userProfile = createMockUserProfile("Alice"),
            formattedDate = "",
            formattedQuoteAmount = "",
            formattedBaseAmount = "",
            formattedPrice = "",
            formattedPriceSpec = "",
            quoteSidePaymentMethods = emptyList(),
            baseSidePaymentMethods = emptyList(),
            reputationScore = ReputationScoreVO(0, 0.0, 0),
            hasSellerSufficientReputation = verdict,
        )
    }

    /**
     * [WebSocketEventObserver.setEvent] drops anything whose sequence number does not advance, so a
     * test delivering a second NUM_OFFERS must bump this — otherwise the event is silently ignored.
     */
    private fun numOffersEvent(
        payload: String,
        sequenceNumber: Int = 1,
    ) = WebSocketEvent(
        topic = Topic.NUM_OFFERS,
        subscriberId = "num-offers-test",
        deferredPayload = payload,
        modificationType = ModificationType.REPLACE,
        sequenceNumber = sequenceNumber,
    )

    /**
     * Settles the facade's work, then checks [condition]. Every coroutine it starts now runs on
     * [testDispatcher] — `serviceScope` via `Dispatchers.setMain`, and the markets and price-refresh
     * jobs via the injected [StandardTestDispatcherProvider] — so settling is `advanceUntilIdle()`.
     *
     * This used to poll the wall clock with `Thread.sleep`, which was the only way to observe work
     * the facade ran on a real `Dispatchers.Default` thread; that polling is also what made the
     * class flaky on loaded CI runners. Kept as a named helper rather than inlining
     * `advanceUntilIdle()` at 28 call sites so the "settle, then assert" intent stays explicit.
     *
     * Note `advanceUntilIdle()` runs the 30s loading timeout too, so a test asserting that the
     * spinner *stays* up must use `runCurrent()` instead — see the count-aware loading tests.
     */
    private fun TestScope.waitUntil(condition: () -> Boolean) {
        advanceUntilIdle()
        check(condition()) { "Condition still false after the facade's work settled" }
    }
}
