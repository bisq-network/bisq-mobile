package network.bisq.mobile.client.common.domain.websocket

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import network.bisq.mobile.client.common.domain.service.chat.public_chat.CommonPublicChatChannelDto
import network.bisq.mobile.client.common.domain.service.trades.AccountDataBannedResponse
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketRestApiRequest
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketRestApiResponse
import network.bisq.mobile.client.common.domain.websocket.subscription.Topic
import network.bisq.mobile.client.common.domain.websocket.subscription.WebSocketEventObserver
import network.bisq.mobile.data.replicated.chat.ChatChannelDomainEnum
import network.bisq.mobile.data.replicated.common.currency.marketListDemoObj
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.settings.apiVersionSettingsVO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class WebSocketClientDemoTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val demoClient = WebSocketClientDemo(json)

    @Test
    fun `FakeSubscriptionData offers use valid market codes matching marketListDemoObj`() {
        val validBaseCurrencyCodes = marketListDemoObj.map { it.baseCurrencyCode }.toSet()
        val validQuoteCurrencyCodes = marketListDemoObj.map { it.quoteCurrencyCode }.toSet()

        FakeSubscriptionData.offers.forEach { offer ->
            val market = offer.bisqEasyOffer.market
            assertTrue(
                validBaseCurrencyCodes.contains(market.baseCurrencyCode),
                "Offer ${offer.bisqEasyOffer.id} has invalid baseCurrencyCode: ${market.baseCurrencyCode}. " +
                    "Expected one of: $validBaseCurrencyCodes",
            )
            assertTrue(
                validQuoteCurrencyCodes.contains(market.quoteCurrencyCode),
                "Offer ${offer.bisqEasyOffer.id} has invalid quoteCurrencyCode: ${market.quoteCurrencyCode}. " +
                    "Expected one of: $validQuoteCurrencyCodes",
            )
        }
    }

    @Test
    fun `FakeSubscriptionData offers priceSpec markets use valid market codes`() {
        val validBaseCurrencyCodes = marketListDemoObj.map { it.baseCurrencyCode }.toSet()

        FakeSubscriptionData.offers.forEach { offer ->
            val priceSpec = offer.bisqEasyOffer.priceSpec
            // Check if priceSpec has a market (FixPriceSpecVO has priceQuote with market)
            val priceSpecMarket =
                when (priceSpec) {
                    is FixPriceSpecVO ->
                        priceSpec.priceQuote.market
                    else -> null
                }

            priceSpecMarket?.let { market ->
                assertTrue(
                    validBaseCurrencyCodes.contains(market.baseCurrencyCode),
                    "Offer ${offer.bisqEasyOffer.id} priceSpec has invalid baseCurrencyCode: ${market.baseCurrencyCode}. " +
                        "Expected one of: $validBaseCurrencyCodes",
                )
            }
        }
    }

    @Test
    fun `FakeSubscriptionData market prices are at the four decimal wire scale`() {
        // 95,000 USD per BTC, as a real node sends it
        assertEquals(95_000_0000L, FakeSubscriptionData.marketPrice.getValue("USD").value)
        FakeSubscriptionData.marketPrice.values.forEach { quote ->
            assertEquals(quote.value, quote.quoteSideMonetary.value)
            assertEquals(4, quote.precision)
        }
    }

    @Test
    fun `FakeSubscriptionData offers carry amounts and prices at the four decimal wire scale`() {
        val usdSell = FakeSubscriptionData.offers.first { it.bisqEasyOffer.id == "demo-offer-0" }.bisqEasyOffer

        // 100.00 USD at 95,000 USD per BTC
        assertEquals(100_0000L, (usdSell.amountSpec as QuoteSideFixedAmountSpecVO).amount)
        assertEquals(95_000_0000L, (usdSell.priceSpec as FixPriceSpecVO).priceQuote.value)
    }

    @Test
    fun `FakeSubscriptionData marketPrice uses valid market codes`() {
        val validBaseCurrencyCodes = marketListDemoObj.map { it.baseCurrencyCode }.toSet()
        val validQuoteCurrencyCodes = marketListDemoObj.map { it.quoteCurrencyCode }.toSet()

        FakeSubscriptionData.marketPrice.forEach { (currencyCode, priceQuote) ->
            assertTrue(
                validQuoteCurrencyCodes.contains(currencyCode),
                "MarketPrice key '$currencyCode' is not a valid quote currency code. " +
                    "Expected one of: $validQuoteCurrencyCodes",
            )
            assertTrue(
                validBaseCurrencyCodes.contains(priceQuote.market.baseCurrencyCode),
                "MarketPrice for $currencyCode has invalid baseCurrencyCode: ${priceQuote.market.baseCurrencyCode}. " +
                    "Expected one of: $validBaseCurrencyCodes",
            )
        }
    }

    @Test
    fun `FakeSubscriptionData numOffers keys match valid quote currency codes`() {
        val validQuoteCurrencyCodes = marketListDemoObj.map { it.quoteCurrencyCode }.toSet()

        FakeSubscriptionData.numOffers.keys.forEach { currencyCode ->
            assertTrue(
                validQuoteCurrencyCodes.contains(currencyCode),
                "NumOffers key '$currencyCode' is not a valid quote currency code. " +
                    "Expected one of: $validQuoteCurrencyCodes",
            )
        }
    }

    @Test
    fun `FakeSubscriptionData offers can be serialized and deserialized`() {
        val serialized = json.encodeToString(FakeSubscriptionData.offers)
        val deserialized = json.decodeFromString<List<OfferItemPresentationDto>>(serialized)

        assertEquals(FakeSubscriptionData.offers.size, deserialized.size)
        deserialized.forEachIndexed { index, dto ->
            assertEquals(FakeSubscriptionData.offers[index].bisqEasyOffer.id, dto.bisqEasyOffer.id)
        }
    }

    @Test
    fun `FakeSubscriptionData has at least one offer`() {
        assertTrue(
            FakeSubscriptionData.offers.isNotEmpty(),
            "FakeSubscriptionData.offers should not be empty",
        )
    }

    @Test
    fun `FakeSubscriptionData offers baseCurrencyCode should be BTC not Bitcoin`() {
        FakeSubscriptionData.offers.forEach { offer ->
            assertEquals(
                "BTC",
                offer.bisqEasyOffer.market.baseCurrencyCode,
                "Offer ${offer.bisqEasyOffer.id} should use 'BTC' as baseCurrencyCode, not '${offer.bisqEasyOffer.market.baseCurrencyCode}'",
            )
        }
    }

    // ========== fakeResponse tests (via sendRequestAndAwaitResponse) ==========

    private fun createRequest(path: String) = WebSocketRestApiRequest(requestId = "test-id", method = "GET", path = path, body = "")

    @Test
    fun `fakeResponse returns settings for settings endpoint`() =
        runTest {
            val request = createRequest("/api/v1/settings")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            // Settings response should contain isTacAccepted field
            assertTrue(response.body.contains("isTacAccepted"), "Expected settings response, got: ${response.body}")
        }

    @Test
    fun `fakeResponse returns version for settings version endpoint`() =
        runTest {
            val request = createRequest("/api/v1/settings/version")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.isNotEmpty())
        }

    @Test
    fun `fakeResponse returns identities for user-identities ids endpoint`() =
        runTest {
            val request = createRequest("/api/v1/user-identities/ids")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.startsWith("["))
        }

    @Test
    fun `fakeResponse returns user profile for owned-profiles endpoint`() =
        runTest {
            val request = createRequest("/api/v1/owned-profiles")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.contains("nickName"))
        }

    @Test
    fun `fakeResponse returns user profile for selected user-profile endpoint`() =
        runTest {
            val request = createRequest("/api/v1/selected/user-profile")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.contains("nickName"))
        }

    @Test
    fun `fakeResponse returns empty array for user-profiles ignored endpoint`() =
        runTest {
            val request = createRequest("/api/v1/user-profiles/ignored")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertEquals("[]", response.body)
        }

    @Test
    fun `fakeResponse returns user profiles for user-profiles with ids query`() =
        runTest {
            val request = createRequest("/api/v1/user-profiles?ids=abc,def")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.contains("nickName"))
        }

    @Test
    fun `fakeResponse returns markets for offerbook markets endpoint`() =
        runTest {
            val request = createRequest("/api/v1/offerbook/markets")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.contains("baseCurrencyCode"))
        }

    @Test
    fun `fakeResponse returns seeded payment accounts for payment-accounts fiat endpoint`() =
        runTest {
            // Demo mode seeds a Zelle + custom account so the Settings → Payment Accounts
            // screen is populated for App Review (was previously returning an empty list).
            // Assert on account-name fields (always serialized as top-level strings) rather
            // than on rail discriminator values, which depend on polymorphic serializer
            // behaviour for the PaymentAccountDto interface.
            val request = createRequest("/api/v1/payment-accounts/fiat")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(
                response.body.contains("My Zelle"),
                "Expected seeded Zelle account in body, got: ${response.body}",
            )
            assertTrue(
                response.body.contains("Bank transfer"),
                "Expected seeded custom account in body, got: ${response.body}",
            )
        }

    @Test
    fun `fakeResponse returns zero for reputation profile-age endpoint`() =
        runTest {
            val request = createRequest("/api/v1/reputation/profile-age/some-id")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertEquals("0", response.body)
        }

    @Test
    fun `fakeResponse returns reputation score for reputation score endpoint`() =
        runTest {
            val request = createRequest("/api/v1/reputation/score/some-id")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertTrue(response.body.contains("totalScore"))
        }

    @Test
    fun `fakeResponse reports demo account data as not banned`() =
        runTest {
            val request = createRequest("/api/v1/trades/some-trade/account-data-banned")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertEquals(AccountDataBannedResponse(banned = false), Json.decodeFromString<AccountDataBannedResponse>(response.body))
        }

    @Test
    fun `fakeResponse returns empty array for unhandled path`() =
        runTest {
            val request = createRequest("/api/v1/unknown/endpoint")
            val response = demoClient.sendRequestAndAwaitResponse(request) as WebSocketRestApiResponse
            assertEquals(200, response.statusCode)
            assertEquals("[]", response.body)
        }

    // ========== getFakeSubscription tests (via subscribe) ==========

    @Test
    fun `subscribe returns fake data for MARKET_PRICE topic`() =
        runTest {
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.MARKET_PRICE, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event)
            assertEquals(Topic.MARKET_PRICE, event.topic)
            assertNotNull(event.deferredPayload)
        }

    @Test
    fun `an observer left by a previous client still receives the demo snapshot`() =
        runTest {
            // Switching the trusted node to the demo URL keeps the observers, which expect the old client's subscriber.
            val observer = WebSocketEventObserver()
            observer.awaitSnapshot("previous-client")
            val result = demoClient.subscribe(Topic.MARKET_PRICE, null, observer)
            val event = result.webSocketEvent.first()
            assertNotNull(event)
            assertEquals(0, event.sequenceNumber)
        }

    @Test
    fun `subscribe returns fake data for OFFERS topic`() =
        runTest {
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.OFFERS, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event)
            assertEquals(Topic.OFFERS, event.topic)
        }

    @Test
    fun `subscribe returns fake data for NUM_OFFERS topic`() =
        runTest {
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.NUM_OFFERS, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event)
            assertEquals(Topic.NUM_OFFERS, event.topic)
        }

    @Test
    fun `subscribe returns fake data for NUM_USER_PROFILES topic`() =
        runTest {
            // Bootstrap progress UI hangs forever in demo mode unless this topic emits —
            // it's one of the three subscriptions tracked by initialSubscriptionsReceivedData.
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.NUM_USER_PROFILES, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event, "NUM_USER_PROFILES must emit a payload — bootstrap depends on it")
            assertEquals(Topic.NUM_USER_PROFILES, event.topic)
            // Payload must deserialize to Int — the consumer in ClientUserProfileServiceFacade
            // reads it as WebSocketEventPayload<Int>. Verifying the contract here, not just
            // that a non-null string was emitted.
            val rawPayload = event.deferredPayload
            assertNotNull(rawPayload)
            val decoded = json.decodeFromString<Int>(rawPayload)
            assertTrue(decoded > 0, "Demo NUM_USER_PROFILES count should be a positive Int")
        }

    @Test
    fun `FakeSubscriptionData offers cover multiple markets for a populated screenshot`() {
        // Each market in marketListDemoObj should have at least one demo offer so the
        // App Store screenshots show market diversity rather than a single-currency app.
        val coveredMarkets =
            FakeSubscriptionData.offers
                .map { it.bisqEasyOffer.market.quoteCurrencyCode }
                .toSet()
        assertTrue(
            coveredMarkets.size >= 5,
            "Expected demo offers to span at least 5 quote currencies; got: $coveredMarkets",
        )
    }

    @Test
    fun `FakeSubscriptionData offers have unique maker pubKey hashes for distinct avatars`() {
        // The cat-hash service generates a per-user avatar from pubKey.hash. If makers
        // share a hash, the offerbook screenshot shows duplicate avatars.
        val makerHashes =
            FakeSubscriptionData.offers.map { it.userProfile.networkId.pubKey.hash }
        // Allow some duplication (a maker may post multiple offers) but not collapse to 1.
        val uniqueRatio = makerHashes.toSet().size.toDouble() / makerHashes.size
        assertTrue(
            uniqueRatio > 0.5,
            "Expected demo offers to have varied maker hashes; got ${makerHashes.toSet().size} unique of ${makerHashes.size}",
        )
    }

    @Test
    fun `subscribe returns fake data for TRADES topic`() =
        runTest {
            // Demo mode seeds open trades so the My Trades tab is populated for App Review.
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.TRADES, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event, "TRADES must emit a payload — My Trades screen depends on it")
            assertEquals(Topic.TRADES, event.topic)
            val payload = event.deferredPayload
            assertNotNull(payload)
            // Sanity check: seeded list contains a recognisable trade marker.
            assertTrue(payload.contains("demo-trade-"))
        }

    @Test
    fun `subscribe returns fake data for TRADE_CHAT_MESSAGES topic`() =
        runTest {
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.TRADE_CHAT_MESSAGES, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event, "TRADE_CHAT_MESSAGES must emit a payload for the trade-chat surface")
            assertEquals(Topic.TRADE_CHAT_MESSAGES, event.topic)
            val payload = event.deferredPayload
            assertNotNull(payload)
            assertTrue(payload.contains("demo-chat-"))
        }

    @Test
    fun `subscribe returns empty array for TRADE_PROPERTIES topic`() =
        runTest {
            // TRADE_PROPERTIES is incremental state; demo trades carry initial state in
            // BisqEasyTradeDto so we emit "[]" to satisfy the consumer's collect() loop.
            val observer = WebSocketEventObserver()
            val result = demoClient.subscribe(Topic.TRADE_PROPERTIES, null, observer)
            assertNotNull(result)
            val event = result.webSocketEvent.first()
            assertNotNull(event)
            assertEquals(Topic.TRADE_PROPERTIES, event.topic)
            assertEquals("[]", event.deferredPayload)
        }

    /** Each Community screen waits for its first snapshot, so a missing one leaves it on its spinner. */
    @Test
    fun `subscribe returns empty snapshots for the community topics`() =
        runTest {
            listOf(
                Topic.PUBLIC_CHAT_MESSAGES,
                Topic.PUBLIC_CHAT_REACTIONS,
                Topic.PRIVATE_CHAT_CHANNELS,
                Topic.PRIVATE_CHAT_MESSAGES,
                Topic.PRIVATE_CHAT_REACTIONS,
                Topic.CONTACTS,
            ).forEach { topic ->
                val event = demoClient.subscribe(topic, null, WebSocketEventObserver()).webSocketEvent.first()
                assertNotNull(event, "no snapshot for $topic")
                assertEquals("[]", event.deferredPayload, "unexpected snapshot for $topic")
            }
        }

    /** Public chat waits for the channel of its domain, so both channels have to be in the snapshot. */
    @Test
    fun `subscribe returns the discussion and support channels for PUBLIC_CHAT_CHANNELS`() =
        runTest {
            val event = demoClient.subscribe(Topic.PUBLIC_CHAT_CHANNELS, null, WebSocketEventObserver()).webSocketEvent.first()
            assertNotNull(event)
            val channels = Json.decodeFromString<List<CommonPublicChatChannelDto>>(event.deferredPayload!!)
            assertEquals(setOf(ChatChannelDomainEnum.DISCUSSION, ChatChannelDomainEnum.SUPPORT), channels.map { it.chatChannelDomain }.toSet())
        }

    @Test
    fun `subscribe returns observer without event for unsupported topic`() =
        runTest {
            val observer = WebSocketEventObserver()
            // CHAT_REACTIONS is not seeded in demo mode (no fake payload defined).
            val result = demoClient.subscribe(Topic.CHAT_REACTIONS, null, observer)
            assertNotNull(result)
            // Covers the early-return branch in WebSocketClientDemo.getFakeSubscription:
            // when there is no fake payload for the topic, no event must be set on the observer.
            assertNull(withTimeoutOrNull(1.seconds) { result.webSocketEvent.first() })
        }

    // ========== WebSocketClientDemo basic tests ==========

    @Test
    fun `isDemo returns true`() {
        assertTrue(demoClient.isDemo())
    }

    @Test
    fun `demo client has null session credentials`() {
        assertNull(demoClient.sessionId)
        assertNull(demoClient.clientId)
    }

    @Test
    fun `connect returns null and sets Connected state`() =
        runTest {
            val error = demoClient.connect()
            assertEquals(null, error)
            assertTrue(demoClient.isConnected())
        }

    @Test
    fun `disconnect sets Disconnected state`() =
        runTest {
            demoClient.connect()
            demoClient.disconnect()
            assertTrue(demoClient.webSocketClientStatus.value is ConnectionState.Disconnected)
        }

    @Test
    fun `disconnect clears the node info`() =
        runTest {
            demoClient.connect()
            demoClient.disconnect()
            assertNull(demoClient.nodeInfo.value)
        }

    @Test
    fun `dispose clears the node info`() =
        runTest {
            demoClient.connect()
            demoClient.dispose()
            assertNull(demoClient.nodeInfo.value)
        }

    @Test
    fun `connect publishes node info without features`() =
        runTest {
            assertNull(demoClient.nodeInfo.value)

            demoClient.connect()

            val expected = ApiInfoDto(apiVersionSettingsVO.version, features = emptyList())
            assertEquals(expected, demoClient.nodeInfo.value)
        }
}
