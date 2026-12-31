package network.bisq.mobile.client.common.domain.service.offers

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import network.bisq.mobile.client.common.domain.websocket.ConnectionState
import network.bisq.mobile.client.common.domain.websocket.WebSocketClientService
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketEvent
import network.bisq.mobile.client.common.domain.websocket.subscription.ModificationType
import network.bisq.mobile.client.common.domain.websocket.subscription.WebSocketEventObserver
import network.bisq.mobile.client.common.domain.websocket.subscription.collectPayloads
import network.bisq.mobile.data.model.offerbook.MarketListItem
import network.bisq.mobile.data.model.offerbook.OfferbookMarket
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.AmountSpecVO
import network.bisq.mobile.data.replicated.offer.price.spec.PriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.AuthorOffersSnapshot
import network.bisq.mobile.data.service.offers.OfferFormattingUtil
import network.bisq.mobile.data.service.offers.OffersServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.coroutines.DispatcherProvider
import network.bisq.mobile.domain.utils.redactedSummary
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.i18n.I18nSupport
import kotlin.concurrent.Volatile
import kotlin.coroutines.EmptyCoroutineContext

class ClientOffersServiceFacade(
    private val marketPriceServiceFacade: MarketPriceServiceFacade,
    private val apiGateway: OfferbookApiGateway,
    private val json: Json,
    private val webSocketClientService: WebSocketClientService,
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val dispatcherProvider: DispatcherProvider,
) : OffersServiceFacade() {
    private companion object {
        // Upper bound for how long we show the blocking spinner while waiting for the initial
        // OFFERS snapshot. Aligned with the WebSocket request round-trip timeout (30s): on a cold
        // Tor connection the OFFERS snapshot can still take well over 10s to arrive. This is only
        // a spinner cap — the subscription is kept alive past it (see [startLoadingTimeout]), so a
        // late snapshot still populates.
        private const val LOADING_TIMEOUT_MS = 30000L
    }

    private var marketPriceUpdateJob: Job? = null

    // Cancelled from the OFFERS collector, which runs off main.
    @Volatile
    private var loadingTimeoutJob: Job? = null

    private var ignoredIdsJob: Job? = null

    // Misc
    // Guards offerbookListItemsByMarket and the publish of the selected market's offers. The OFFERS
    // collector applies off main, so every read of the map takes it too, and publishing under it keeps
    // a slower apply from overwriting the list with an older snapshot.
    private val offersMutex = Mutex()
    private var offerbookListItemsByMarket: MutableMap<String, MutableMap<String, OfferItemPresentationModel>> = mutableMapOf()

    // Advanced under offersMutex by every OFFERS snapshot. A REST response requested before the latest snapshot may
    // predate it, so it is dropped.
    private var snapshotGeneration = 0L

    /**
     * Guards the single OFFERS WebSocket subscription for the facade lifetime. Set only after
     * [apiGateway.subscribeOffers] succeeds so market selection applies filters against the cache
     * instead of re-subscribing. Released on collector failure (see [resetOffersSubscriptionState])
     * or on [deactivate].
     */
    private var hasSubscribedToOffers = atomic(false)

    private val offersSubscriptionMutex = Mutex()

    /**
     * Coroutine handle for the active OFFERS subscription collector. Captured so it can be
     * cancelled cleanly on reset / deactivate without leaving orphan collectors attached
     * to stale observers.
     */
    @Volatile
    private var offersSubscriptionJob: Job? = null

    private var getMarketsJob: Job? = null

    // Serialises the NUM_OFFERS apply with [fillMarketListItems], which runs on another dispatcher:
    // without it the market list built from a count read just before a NUM_OFFERS event overwrites
    // that event's counts.
    private val marketListMutex = Mutex()

    /** Latest NUM_OFFERS payload; replayed when [fillMarketListItems] runs after an early WS snapshot. */
    @Volatile
    private var cachedNumOffersByMarketCode: Map<String, Int>? = null

    // Life cycle
    override suspend fun activate() {
        super.activate()

        observeMarketPrice()
        observeLanguage()
        observeAvailableMarkets()
        observeNumOffers()
        observeOffers()
        observeIgnoredProfiles()
    }

    override suspend fun clearState() {
        offersSubscriptionJob = null
        loadingTimeoutJob = null
        ignoredIdsJob = null
        hasSubscribedToOffers.value = false
        marketListMutex.withLock {
            _offerbookMarketItems.value = emptyList()
            cachedNumOffersByMarketCode = null
        }
        // The selected market stays: it is the user's choice, and the next node's offers fill it,
        // unless that node does not offer it (see fillMarketListItems)
        offersMutex.withLock {
            offerbookListItemsByMarket.clear()
            _offerbookListItems.value = emptyList()
        }
        _isOfferbookLoading.value = false
        markOffersChanged()
    }

    // API
    override fun selectOfferbookMarket(marketListItem: MarketListItem): Result<Unit> =
        runCatching<Unit> {
            log.d { "Selecting offerbook market - Currency: ${marketListItem.market.quoteCurrencyCode}, Name: ${marketListItem.market.quoteCurrencyName}, NumOffers: ${marketListItem.numOffers}" }

            marketPriceServiceFacade.selectMarket(marketListItem).getOrThrow()
            _selectedOfferbookMarket.value = OfferbookMarket(marketListItem.market)

            val code = marketListItem.market.quoteCurrencyCode
            if (hasSubscribedToOffers.value) {
                log.d { "Already subscribed to offers, applying filters for market ${marketListItem.market.quoteCurrencyCode}" }
                serviceScope.launch {
                    try {
                        checkCachedOffers(code)
                        applyOffersToSelectedMarket()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        log.e(t) { "Error applying offers to selected market" }
                        _isOfferbookLoading.value = false
                        loadingTimeoutJob?.cancel()
                    }
                }
            } else {
                log.d { "Subscribing to offers for market ${marketListItem.market.quoteCurrencyCode}" }
                serviceScope.launch {
                    try {
                        checkCachedOffers(code)
                        startOffersSubscription("market select")
                        applyOffersToSelectedMarket()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        log.e(t) { "Error subscribing to offers for selected market" }
                        _isOfferbookLoading.value = false
                        loadingTimeoutJob?.cancel()
                    }
                }
            }
        }.onFailure { e ->
            log.e("Failed to select offerbook market: ${marketListItem.market}", e)
        }

    /**
     * Marks the market loading when nothing is cached for it yet, and reconciles a cache that looks
     * stale. Runs in the launch of [selectOfferbookMarket] because reading the cache needs
     * [offersMutex]; on `Main.immediate` an uncontended lock does not suspend, so the spinner still
     * shows before the launch returns.
     */
    private suspend fun checkCachedOffers(code: String) {
        val ignored = userProfileServiceFacade.ignoredProfileIds.value
        val shownCount: Int? =
            offersMutex.withLock {
                offerbookListItemsByMarket[code]
                    ?.takeIf { it.isNotEmpty() }
                    ?.values
                    ?.count { isShownInOfferbook(it, ignored) }
            }
        if (shownCount == null) {
            // No cached offers for the selected market yet: mark loading
            _isOfferbookLoading.value = true
            startLoadingTimeout()
            prefetchOffersViaRest(code)
        } else {
            // We have cached offers, but if NUM_OFFERS reports a different count our cached
            // offers are stale — e.g. an offer the user just created (count already bumped)
            // whose OFFERS ADDED push hasn't arrived yet on a slow/Tor connection. Reconcile
            // via REST in the background (no spinner); the corrected list updates in place.
            // Compared against the offers this device shows, since the node's count leaves out
            // ignored makers too.
            val knownCount = cachedNumOffersByMarketCode?.get(code)
            if (knownCount != null && knownCount != shownCount) {
                log.d { "Cached offers for $code look stale (shown=$shownCount, numOffers=$knownCount); reconciling via REST" }
                prefetchOffersViaRest(code, replaceExisting = true)
            }
        }
    }

    /**
     * Answered from the all-markets offers cache (the OFFERS subscription registered at activate
     * covers every market, not just the selected one), so no extra round trip is needed.
     *
     * mayBeIncomplete when the cache cannot yet vouch for the whole offerbook: no subscription,
     * no NUM_OFFERS baseline, or a market whose advertised count exceeds what the cache holds —
     * on a cold Tor start the snapshot can land well after this is first asked.
     */
    override suspend fun offersByAuthor(authorProfileId: String): AuthorOffersSnapshot {
        val (authorOffers, cachedCountByMarket) =
            offersMutex.withLock {
                val matches =
                    offerbookListItemsByMarket.values
                        .flatMap { it.values }
                        .filter { it.bisqEasyOffer.makerNetworkId.pubKey.id == authorProfileId }
                matches to offerbookListItemsByMarket.mapValues { (_, offersById) -> offersById.size }
            }
        val advertised = cachedNumOffersByMarketCode
        val mayBeIncomplete =
            !hasSubscribedToOffers.value ||
                advertised == null ||
                advertised.any { (code, count) -> count > (cachedCountByMarket[code] ?: 0) }
        return AuthorOffersSnapshot(
            offers = authorOffers.sortedByDescending { it.bisqEasyOffer.date },
            mayBeIncomplete = mayBeIncomplete,
        )
    }

    override suspend fun deleteOffer(offerId: String): Result<Boolean> {
        val result: Result<Unit> = apiGateway.deleteOffer(offerId)
        if (result.isSuccess) {
            return Result.success(true)
        } else {
            throw result.exceptionOrNull() ?: IllegalStateException("No Exception is set in result failure")
        }
    }

    override suspend fun createOffer(
        direction: DirectionEnum,
        market: MarketVO,
        bitcoinPaymentMethods: Set<String>,
        fiatPaymentMethods: Set<String>,
        amountSpec: AmountSpecVO,
        priceSpec: PriceSpecVO,
        supportedLanguageCodes: Set<String>,
    ): Result<String> {
        val apiResult =
            apiGateway.publishOffer(
                direction,
                market,
                bitcoinPaymentMethods,
                fiatPaymentMethods,
                amountSpec,
                priceSpec,
                supportedLanguageCodes,
            )
        if (apiResult.isSuccess) {
            return Result.success(apiResult.getOrThrow().offerId)
        } else {
            return Result.failure(apiResult.exceptionOrNull()!!)
        }
    }

    private fun observeAvailableMarkets() {
        serviceScope.launch {
            offersMutex.withLock {
                getMarketsJob?.cancel()
                getMarketsJob =
                    // Through the provider rather than `Dispatchers.Default` directly: a hard-wired real
                    // dispatcher puts this job's timing against the subscription collectors on the
                    // wall clock, which no test can control — that is what made
                    // `ClientOffersServiceFacadeTest` flaky on loaded CI runners. Production is
                    // unchanged: `AppDispatcherProvider.default` is `Dispatchers.Default`.
                    serviceScope.launch(dispatcherProvider.default) {
                        webSocketClientService.connectionState.collect { state ->
                            if (state is ConnectionState.Connected) {
                                val result = apiGateway.getMarkets()
                                if (result.isFailure) {
                                    result
                                        .exceptionOrNull()
                                        ?.let { log.e { "GetMarkets request failed: ${it.redactedSummary()}" } }
                                    log.w { "GetMarkets failed, market list will remain empty" }
                                } else {
                                    val markets = result.getOrThrow()
                                    fillMarketListItems(markets)
                                    getMarketsJob?.cancel() // we only need this once
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun observeMarketPrice() {
        serviceScope.launch {
            resultCatching {
                marketPriceServiceFacade.selectedMarketPriceItem.collectLatest { marketPriceItem ->
                    if (marketPriceItem != null) {
                        _selectedOfferbookMarket.value.setFormattedPrice(marketPriceItem.formattedPrice)
                        // Debounced per-offer updates when market price changes
                        scheduleOffersPriceRefresh()
                    }
                }
            }.onFailure {
                log.e(it) { "Error at marketPriceServiceFacade.selectedMarketPriceItem.collectLatest" }
            }
        }
    }

    private fun observeNumOffers() {
        serviceScope.launch {
            try {
                collectNumOffers(apiGateway.subscribeNumOffers())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Failed to subscribe to numOffers" }
            }
        }
    }

    /**
     * Registers the all-markets OFFERS subscription at activate so it joins the connect-time
     * subscription batch and the collector is ready before the first market is selected.
     * Launched instead of awaited: when the WS is already connected (lifecycle restart),
     * subscribing performs an immediate round-trip that can take ~30s over Tor and must not
     * block the serial facade-activation chain.
     */
    private fun observeOffers() {
        serviceScope.launch {
            try {
                startOffersSubscription("activate")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Failed to subscribe to offers at activate" }
            }
        }
    }

    private suspend fun startOffersSubscription(source: String) {
        offersSubscriptionMutex.withLock {
            if (hasSubscribedToOffers.value) {
                return
            }

            offersSubscriptionJob?.cancel()
            offersSubscriptionJob = null

            log.d { "Subscribing to offers at $source" }
            val observer = apiGateway.subscribeOffers()
            hasSubscribedToOffers.value = true

            // Applied off main: building a model per offer for a large snapshot would otherwise stall
            // the UI. One collector, so events still apply in arrival order; the observer replays everything
            // since the snapshot, so it may start late.
            offersSubscriptionJob =
                serviceScope.launch(dispatcherProvider.default) {
                    try {
                        collectOffers(observer)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.e(e) { "Offers subscription collector failed" }
                        resetOffersSubscriptionState()
                    }
                }
        }
    }

    private suspend fun collectOffers(observer: WebSocketEventObserver) {
        // Decoded in place: the collector already runs off main.
        observer.webSocketEvent
            .collectPayloads<List<OfferItemPresentationDto>>(json, EmptyCoroutineContext) { payload, webSocketEvent ->
                resultCatching {
                    log.d { "WebSocket offer update - Type: ${webSocketEvent.modificationType}, Count: ${payload.size}" }
                    updateOffersByMarket(webSocketEvent, payload)
                    applyOffersToSelectedMarket()
                }.onFailure { e ->
                    // Log and skip: one event that fails to apply must not tear down the subscription
                    // for all markets (undecodable events are already skipped by collectPayloads).
                    // Genuine collector failures reset via the catch in [startOffersSubscription] so
                    // the next market select can re-subscribe.
                    log.e(e) { "Error processing offers WebSocket event (seq=${webSocketEvent.sequenceNumber}); skipping event" }
                }
            }
    }

    private suspend fun collectNumOffers(observer: WebSocketEventObserver) {
        observer.collectPayloads<Map<String, Int>>(json, dispatcherProvider.default) { numOffersByMarketCode, _ ->
            try {
                marketListMutex.withLock {
                    cachedNumOffersByMarketCode = numOffersByMarketCode
                    _offerbookMarketItems.update { list ->
                        applyNumOffersToMarketList(list, numOffersByMarketCode)
                    }
                }
                // The OFFERS snapshot may have applied before this count, keeping the spinner while the
                // count was unknown; a zero now is what confirms the market empty.
                val selectedCurrency = selectedOfferbookMarket.value.market.quoteCurrencyCode
                if (_isOfferbookLoading.value && numOffersByMarketCode[selectedCurrency] == 0) {
                    applyOffersToSelectedMarket()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Error processing numOffers WebSocket event" }
            }
        }
    }

    /**
     * Best-effort REST fast-path for the selected market. A direct REST request does not wait on
     * the OFFERS subscription snapshot and typically returns in a few seconds on slow connections.
     * This is purely additive: on failure we simply keep waiting for the subscription (unchanged
     * behaviour), and we never overwrite data the subscription has already delivered.
     */
    private fun prefetchOffersViaRest(
        code: String,
        replaceExisting: Boolean = false,
    ) {
        serviceScope.launch {
            val requestGeneration = offersMutex.withLock { snapshotGeneration }
            resultCatching { apiGateway.getOffers(code).getOrThrow() }
                .onSuccess { offers -> applyRestPrefetchedOffers(code, offers, replaceExisting, requestGeneration) }
                .onFailure { e -> log.w(e) { "REST offers prefetch failed for $code; relying on the OFFERS subscription" } }
        }
    }

    private suspend fun applyRestPrefetchedOffers(
        code: String,
        offers: List<OfferItemPresentationDto>,
        replaceExisting: Boolean,
        requestGeneration: Long,
    ) {
        // Let the OFFERS subscription be the source of truth for genuinely-empty markets; only the
        // subscription snapshot (or its REMOVED events) can authoritatively confirm "no offers".
        if (offers.isEmpty()) return

        val models =
            offers.associate { dto ->
                val model = OfferItemPresentationModel(dto)
                model.offerId to model
            }

        var applied = false
        offersMutex.withLock {
            if (requestGeneration != snapshotGeneration) {
                log.d { "Dropped the REST offers for $code: a newer snapshot replaced the cache meanwhile" }
                return
            }
            val marketMap = offerbookListItemsByMarket.getOrPut(code) { mutableMapOf() }
            when {
                // Reconcile: authoritative REST result replaces a stale cache (count mismatch).
                replaceExisting -> {
                    marketMap.clear()
                    marketMap.putAll(models)
                    applied = true
                }
                // Cold prefetch: only populate if the subscription hasn't delivered anything yet,
                // so we never clobber fresher subscription data.
                marketMap.isEmpty() -> {
                    marketMap.putAll(models)
                    applied = true
                }
            }
        }

        if (applied) {
            log.d { "REST prefetch (${if (replaceExisting) "reconcile" else "cold"}) populated ${models.size} offers for $code" }
            markOffersChanged()
            applyOffersToSelectedMarket()
        }
    }

    /**
     * Releases the offers subscription guard and cancels the collector. The next
     * [selectOfferbookMarket] call will trigger a fresh subscribe attempt.
     */
    private fun resetOffersSubscriptionState() {
        _isOfferbookLoading.value = false
        loadingTimeoutJob?.cancel()
        offersSubscriptionJob?.cancel()
        offersSubscriptionJob = null
        hasSubscribedToOffers.value = false
    }

    private suspend fun updateOffersByMarket(
        webSocketEvent: WebSocketEvent,
        payload: List<OfferItemPresentationDto>,
    ) {
        val modelsByMarket =
            payload
                .groupBy { it.bisqEasyOffer.market.quoteCurrencyCode }
                .mapValues { (_, items) ->
                    items.associate { item ->
                        val model = OfferItemPresentationModel(item)
                        model.offerId to model
                    }
                }

        offersMutex.withLock {
            when (webSocketEvent.modificationType) {
                ModificationType.REPLACE -> replaceAllMarketsLocked(modelsByMarket)
                ModificationType.ADDED -> addToMarketsLocked(modelsByMarket)
                ModificationType.REMOVED -> removeFromMarketsLocked(modelsByMarket)
            }
            log.d { "After ${webSocketEvent.modificationType} - Markets with offers: ${offerbookListItemsByMarket.mapValues { it.value.size }}" }
        }
        markOffersChanged()
    }

    /**
     * The node sends a REPLACE only as the snapshot of the subscription, which has no market parameter and so holds
     * the offers of every market. A market it leaves out has none, also one whose offers went while the client was
     * offline, so the snapshot replaces the whole cache.
     */
    private fun replaceAllMarketsLocked(modelsByMarket: Map<String, Map<String, OfferItemPresentationModel>>) {
        offerbookListItemsByMarket.clear()
        snapshotGeneration++
        addToMarketsLocked(modelsByMarket)
    }

    private fun addToMarketsLocked(modelsByMarket: Map<String, Map<String, OfferItemPresentationModel>>) {
        modelsByMarket.forEach { (quoteCurrencyCode, models) ->
            offerbookListItemsByMarket.getOrPut(quoteCurrencyCode) { mutableMapOf() }.putAll(models)
            log.v { "Added ${models.size} offers to market $quoteCurrencyCode" }
        }
    }

    private fun removeFromMarketsLocked(modelsByMarket: Map<String, Map<String, OfferItemPresentationModel>>) {
        modelsByMarket.forEach { (quoteCurrencyCode, models) ->
            val marketMap = offerbookListItemsByMarket[quoteCurrencyCode] ?: return@forEach
            models.keys.forEach(marketMap::remove)
            log.v { "Removed ${models.size} offers from market $quoteCurrencyCode" }
            if (marketMap.isEmpty()) {
                offerbookListItemsByMarket.remove(quoteCurrencyCode)
                log.d { "Removed empty market $quoteCurrencyCode from cache" }
            }
        }
    }

    /**
     * Re-publishes the selected market whenever the ignore set changes, so ignoring a user hides
     * their offers straight away instead of leaving them on screen until some unrelated input
     * happens to refresh the list. Counterpart of `NodeOffersServiceFacade.observeIgnoredProfiles`.
     *
     * The market counts follow on their own: the ignore is sent to the node, which recounts
     * NUM_OFFERS without that maker's offers.
     */
    private fun observeIgnoredProfiles() {
        ignoredIdsJob?.cancel()
        ignoredIdsJob =
            serviceScope.launch {
                userProfileServiceFacade.ignoredProfileIds.collectLatest {
                    applyOffersToSelectedMarket()
                }
            }
    }

    /**
     * Publishes the selected market's offers. Every path that mutates [offerbookListItemsByMarket] ends
     * here. Read and published under [offersMutex], since callers run on main and off it.
     */
    private suspend fun applyOffersToSelectedMarket() {
        offersMutex.withLock {
            val selectedCurrency = selectedOfferbookMarket.value.market.quoteCurrencyCode
            val list = offerbookListItemsByMarket[selectedCurrency]?.values?.toList()
            val ignoredProfileIds = userProfileServiceFacade.ignoredProfileIds.value

            log.d { "Applying offers to selected market - Selected: $selectedCurrency" }
            log.d { "Available markets in cache: ${offerbookListItemsByMarket.keys}" }
            log.d { "Offers found for $selectedCurrency: ${list?.size ?: 0}" }

            if (list.isNullOrEmpty()) {
                log.w { "No offers found for selected market $selectedCurrency. Available markets: ${offerbookListItemsByMarket.keys}" }
            }

            _offerbookListItems.value = list.orEmpty().filter { isShownInOfferbook(it, ignoredProfileIds) }
            // Market and float prices otherwise keep the node's strings until the next price tick
            refreshOffersFormattedValues()

            // Count-aware loading: NUM_OFFERS (from a separate, eagerly-subscribed topic) is the source
            // of truth for how many offers a market has. We only clear the spinner once the result is
            // authoritative: either the market has offers, or NUM_OFFERS explicitly reports zero for it.
            // A missing NUM_OFFERS entry means "not received yet" (unknown) — NOT zero — so in that case
            // we keep the spinner rather than flashing a false "no offers", and likewise while the count
            // says there are offers but the OFFERS snapshot slice hasn't caught up. The loading timeout
            // stays armed as a safety net for both.
            val knownNumOffers: Int? = cachedNumOffersByMarketCode?.get(selectedCurrency)
            // Deliberately the UNFILTERED list: the question is whether the market's offers have arrived,
            // not whether any are shown. Judging it on the filtered list would keep the spinner up in a
            // market where every offer comes from an ignored maker, until the node's recount reaches us.
            val hasOffers = !list.isNullOrEmpty()
            val confirmedEmpty = knownNumOffers == 0
            if (hasOffers || confirmedEmpty) {
                _isOfferbookLoading.value = false
                loadingTimeoutJob?.cancel()
            } else {
                log.d { "Keeping loading state for $selectedCurrency (knownNumOffers=$knownNumOffers, offers=${list?.size ?: 0})" }
            }
        }
    }

    // Prices and base amounts are stored formatted, so a language change must reformat them
    private fun observeLanguage() {
        serviceScope.launch(dispatcherProvider.default) {
            I18nSupport.currentLanguage.collect { refreshOffersFormattedValues() }
        }
    }

    private fun scheduleOffersPriceRefresh() {
        marketPriceUpdateJob?.cancel()
        marketPriceUpdateJob =
            serviceScope.launch(dispatcherProvider.default) {
                try {
                    // Debounce to avoid UI churn during high-frequency price ticks
                    delay(MARKET_TICK_DEBOUNCE_MS)
                    refreshOffersFormattedValues()
                } catch (e: CancellationException) {
                    // Every re-schedule cancels the pending job, so this fires on any burst of price
                    // ticks: that is the debounce working, not a failure. Swallowing it logged an
                    // error each time and left the job reported as completed rather than cancelled.
                    throw e
                } catch (e: Exception) {
                    log.e(e) { "Error scheduling offers price refresh (client)" }
                }
            }
    }

    private fun refreshOffersFormattedValues() {
        val marketItem = marketPriceServiceFacade.selectedMarketPriceItem.value ?: return
        val currentOffers = _offerbookListItems.value
        if (currentOffers.isEmpty()) return

        OfferFormattingUtil.updateOffersFormattedValues(currentOffers, marketItem)
    }

    private fun startLoadingTimeout() {
        loadingTimeoutJob?.cancel()
        loadingTimeoutJob =
            serviceScope.launch {
                try {
                    delay(LOADING_TIMEOUT_MS)
                } catch (_: Exception) {
                    // job cancelled
                }
                if (_isOfferbookLoading.value) {
                    log.w { "Offerbook loading timed out for market ${selectedOfferbookMarket.value.market.quoteCurrencyCode}; keeping subscription alive for a late snapshot" }
                    // Only stop the blocking spinner. We deliberately KEEP the OFFERS subscription
                    // collector alive AND keep the subscription guard set:
                    //  - On a slow Tor cold start the OFFERS snapshot is queued behind the other
                    //    topics and can arrive well after this timeout; the alive collector then
                    //    populates the list reactively with no user action.
                    //  - We must NOT release the guard here: doing so lets a re-selection call
                    //    subscribeOffers() again, whose first act is to cancel the in-flight
                    //    subscription — throwing away the snapshot that is about to land. That churn
                    //    was exactly why offers only appeared after going back and forth.
                    // Recovery when the node genuinely never answers happens at the connection layer:
                    // a reconnect re-applies all registered subscriptions (incl. OFFERS) to the same
                    // observer, so the alive collector still receives the snapshot.
                    _isOfferbookLoading.value = false
                }
            }
    }

    private suspend fun fillMarketListItems(markets: List<MarketVO>) {
        marketListMutex.withLock {
            val numOffersByMarketCode = cachedNumOffersByMarketCode
            _offerbookMarketItems.value =
                markets.map { marketVO ->
                    MarketListItem.from(marketVO, numOffersByMarketCode?.get(marketVO.quoteCurrencyCode) ?: 0)
                }
            // A market kept from the previous node that this node lacks has no offers and no price here
            val selected = _selectedOfferbookMarket.value
            val isOffered =
                markets.any {
                    it.baseCurrencyCode == selected.market.baseCurrencyCode && it.quoteCurrencyCode == selected.market.quoteCurrencyCode
                }
            // Compare-and-set: a market the user selects meanwhile is not ours to clear
            if (selected != OfferbookMarket.EMPTY && !isOffered && _selectedOfferbookMarket.compareAndSet(selected, OfferbookMarket.EMPTY)) {
                log.i { "Selected market ${selected.market} is not offered by this node, cleared the selection" }
            }
        }
    }

    /**
     * Offers from ignored makers are hidden, as the node's `isValid` does for desktop. Applied on
     * publish rather than on the way into [offerbookListItemsByMarket] so the cache stays complete
     * and un-ignoring restores the offers without waiting for a refetch.
     *
     * The node already leaves ignored makers out of NUM_OFFERS, so market counts need no correction.
     *
     * TODO drop this filter once the node leaves ignored makers out of the OFFERS topic and the
     *  offers REST list, as it already does for NUM_OFFERS.
     */
    private fun isShownInOfferbook(
        item: OfferItemPresentationModel,
        ignoredProfileIds: Set<String>,
    ): Boolean = item.bisqEasyOffer.makerNetworkId.pubKey.id !in ignoredProfileIds

    private fun applyNumOffersToMarketList(
        list: List<MarketListItem>,
        numOffersByMarketCode: Map<String, Int>,
    ): List<MarketListItem> =
        list.map { marketListItem ->
            numOffersByMarketCode[marketListItem.market.quoteCurrencyCode]
                ?.let { marketListItem.copy(numOffers = it) }
                ?: marketListItem
        }
}
