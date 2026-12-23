package network.bisq.mobile.presentation.offerbook

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import network.bisq.mobile.data.model.offerbook.OfferbookFilterConfig
import network.bisq.mobile.data.model.offerbook.OfferbookMarket
import network.bisq.mobile.data.replicated.common.currency.MarketVOExtensions.marketCodes
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory
import network.bisq.mobile.data.replicated.common.monetary.FiatVOFactory.from
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.DirectionEnumExtensions.mirror
import network.bisq.mobile.data.replicated.offer.amount.spec.FixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.amount.spec.RangeAmountSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.alert.TradeRestrictingAlertServiceFacade
import network.bisq.mobile.data.service.config.ConfigServiceFacade
import network.bisq.mobile.data.service.contacts.ContactsServiceFacade
import network.bisq.mobile.data.service.market_price.MarketPriceServiceFacade
import network.bisq.mobile.data.service.offers.OffersServiceFacade
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.data.utils.AppUpdateLinker
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.formatters.AmountFormatter
import network.bisq.mobile.domain.formatters.PriceSpecFormatter
import network.bisq.mobile.domain.repository.OfferbookFilterConfigRepository
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.domain.service.offers.OffersBelowReputationService
import network.bisq.mobile.domain.utils.BisqEasyTradeAmountLimits
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.reputation.resolveReputation
import network.bisq.mobile.presentation.common.ui.alert.AlertNotificationUiAction
import network.bisq.mobile.presentation.common.ui.alert.AlertNotificationUiState
import network.bisq.mobile.presentation.common.ui.alert.toAlertNotificationUiState
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.common.ui.utils.BisqLinks
import network.bisq.mobile.presentation.common.ui.utils.EMPTY_STRING
import network.bisq.mobile.presentation.common.ui.utils.i18NPaymentMethod
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator
import network.bisq.mobile.presentation.offer.take_offer.TakeOfferCoordinator
import network.bisq.mobile.presentation.offer.take_offer.TakeOfferEligibility
import network.bisq.mobile.presentation.offer.take_offer.takeOfferStartFailureMessage

open class OfferbookPresenter(
    private val mainPresenter: MainPresenter,
    private val offersServiceFacade: OffersServiceFacade,
    private val takeOfferCoordinator: TakeOfferCoordinator,
    private val createOfferCoordinator: CreateOfferCoordinator,
    private val marketPriceServiceFacade: MarketPriceServiceFacade,
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val reputationServiceFacade: ReputationServiceFacade,
    private val tradeRestrictingAlertServiceFacade: TradeRestrictingAlertServiceFacade,
    private val offerbookFilterConfigRepository: OfferbookFilterConfigRepository,
    private val configServiceFacade: ConfigServiceFacade,
    private val appUpdateLinker: AppUpdateLinker,
    private val contactsServiceFacade: ContactsServiceFacade,
    private val communityHubService: CommunityHubService,
    private val offersBelowReputationService: OffersBelowReputationService,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : BasePresenter(mainPresenter) {
    private val _showTradeRestrictedDialog = MutableStateFlow<AlertNotificationUiState?>(null)
    val showTradeRestrictedDialog: StateFlow<AlertNotificationUiState?> = _showTradeRestrictedDialog.asStateFlow()
    private val _selectedDirection = MutableStateFlow(DirectionEnum.BUY)
    val selectedDirection: StateFlow<DirectionEnum> = _selectedDirection.asStateFlow()

    private val _selectedPaymentMethodIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedPaymentMethodIds: StateFlow<Set<String>> = _selectedPaymentMethodIds.asStateFlow()
    private val _selectedSettlementMethodIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedSettlementMethodIds: StateFlow<Set<String>> = _selectedSettlementMethodIds.asStateFlow()
    private val _onlyMyOffers = MutableStateFlow(false)
    val onlyMyOffers: StateFlow<Boolean> = _onlyMyOffers.asStateFlow()

    private val _sortedFilteredOffers = MutableStateFlow<List<OfferItemPresentationModel>>(emptyList())
    val sortedFilteredOffers: StateFlow<List<OfferItemPresentationModel>> = _sortedFilteredOffers.asStateFlow()

    // BUY offers my score cannot cover. Published apart from the list: the mark is set on the same
    // offer objects, and a list equal to the previous one would not reach the screen again.
    private val _reputationGatedOfferIds = MutableStateFlow<Set<String>>(emptySet())
    val reputationGatedOfferIds: StateFlow<Set<String>> = _reputationGatedOfferIds.asStateFlow()

    // A take still waiting on the eligibility check; cancelled on hide so a late verdict cannot
    // open the wizard over whatever screen the user moved to.
    private var pendingTakeJob: Job? = null

    private val _contactTags = MutableStateFlow<Map<String, String>>(emptyMap())
    val contactTags: StateFlow<Map<String, String>> = _contactTags.asStateFlow()

    // My offers whose amount my reputation no longer covers; their cards carry a badge.
    private val _offendingOfferIds = MutableStateFlow<Set<String>>(emptySet())
    val offendingOfferIds: StateFlow<Set<String>> = _offendingOfferIds.asStateFlow()

    // Offers that would show on the OTHER direction tab under the current filters. Drives the
    // direction-aware empty state: a market can advertise offers while the selected tab is
    // legitimately empty (e.g. all offers are sell-side and the user lands on Buy) — without this
    // hint the screen reads as broken until the user happens to flip the toggle.
    private val _oppositeDirectionOffersCount = MutableStateFlow(0)
    val oppositeDirectionOffersCount: StateFlow<Int> = _oppositeDirectionOffersCount.asStateFlow()

    // True while the filtering pipeline is recomputing for changed inputs (market/direction/filter
    // change). Guards the empty state: without it, the screen keeps rendering the PREVIOUS run's
    // state until the new run emits — including a stale, mislabeled direction-switch hint.
    private val _isRefilteringOffers = MutableStateFlow(false)
    val isRefilteringOffers: StateFlow<Boolean> = _isRefilteringOffers.asStateFlow()

    // Baseline available method sets (direction+ignored-user filtered, independent of method selections)
    private val _availablePaymentMethodIds = MutableStateFlow<Set<String>>(emptySet())
    val availablePaymentMethodIds: StateFlow<Set<String>> = _availablePaymentMethodIds.asStateFlow()
    private val _availableSettlementMethodIds = MutableStateFlow<Set<String>>(emptySet())
    val availableSettlementMethodIds: StateFlow<Set<String>> = _availableSettlementMethodIds.asStateFlow()

    // Presenter-provided UI state for the filter controller
    private val _filterUiState =
        MutableStateFlow(
            OfferbookFilterUiState(
                payment = emptyList(),
                settlement = emptyList(),
                onlyMyOffers = false,
                hasActiveFilters = false,
            ),
        )
    val filterUiState: StateFlow<OfferbookFilterUiState> = _filterUiState.asStateFlow()

    private var currentFilterMarketKey: String? = null

    private var isInitialFilterRestored = false
    private var onlyMyOffersOnArrivalAsked = false
    private var hasPendingOnlyMyOffersOnArrival = false

    // While only my offers is on because of an arrival: the market's saved value, persisted in its place.
    private var savedOnlyMyOffersDuringArrival: Boolean? = null

    // While an arrival lifted a manual method filter: that filter, persisted in place of the lifted one
    // until the user changes a method by hand.
    private var savedMethodFilterDuringArrival: OfferbookFilterConfig? = null
    private var hasManualPaymentFilter: Boolean = false
    private var hasManualSettlementFilter: Boolean = false

    private val _showDeleteConfirmation = MutableStateFlow(false)
    val showDeleteConfirmation: StateFlow<Boolean> = _showDeleteConfirmation.asStateFlow()

    private val _showNotEnoughReputationDialog = MutableStateFlow(false)
    val showNotEnoughReputationDialog: StateFlow<Boolean> = _showNotEnoughReputationDialog.asStateFlow()

    private val _isCreateOfferEnabled = MutableStateFlow(true)
    val isCreateOfferEnabled: StateFlow<Boolean> = _isCreateOfferEnabled.asStateFlow()

    private val _isDeleteOfferEnabled = MutableStateFlow(true)
    val isDeleteOfferEnabled: StateFlow<Boolean> = _isDeleteOfferEnabled.asStateFlow()

    private val _isTakeOfferEnabled = MutableStateFlow(true)
    val isTakeOfferEnabled: StateFlow<Boolean> = _isTakeOfferEnabled.asStateFlow()

    val selectedMarket get() = marketPriceServiceFacade.selectedMarketPriceItem

    val userProfileIconProvider: suspend (UserProfileVO) -> PlatformImage get() = userProfileServiceFacade::getUserProfileIcon

    var notEnoughReputationHeadline: String = ""
    var notEnoughReputationMessage: String = ""
    var isReputationWarningForSellerAsTaker: Boolean = false

    private var selectedOffer: OfferItemPresentationModel? = null

    val selectedUserProfile get() = userProfileServiceFacade.selectedUserProfile
    val isLoading get() = offersServiceFacade.isOfferbookLoading
    val isSyncingMarketOffers get() = offersServiceFacade.isSyncingSelectedMarketOffers

    override fun onViewAttached() {
        super.onViewAttached()

        resetTransientViewState()
        launchMarketFilterRestore()
        launchOfferFiltering()
        launchFilterUiStateDerivation()
        launchSlowLoadingHint()
        launchMyReputationWarmup()
        launchFirstTimeTraderWarmup()
        launchContactTagsObservation()
        launchOffendingOffersObservation()
    }

    /**
     * Under [RememberPresenterLifecycleBackStackAware] the scope stays alive while the screen sits on
     * the back stack (e.g. behind the take/create-offer wizard), so [onViewAttached] runs only once.
     * The `launch*` subscriptions above therefore must NOT be re-launched here — the scope was never
     * disposed and re-subscribing would double them. Only the per-visit resets run on every reveal.
     */
    override fun onViewRevealed() {
        super.onViewRevealed()
        resetTransientViewState()
    }

    /**
     * The take's eligibility check can wait for the score, and this scope outlives the screen on
     * the back stack. Without the cancel, a verdict arriving after the user left (e.g. through a
     * trade notification) would open the take wizard on top of that screen, and a second tap after
     * coming back — the guard re-arms on reveal — would start a second take alongside it.
     */
    override fun onViewHidden() {
        super.onViewHidden()
        pendingTakeJob?.cancel()
        pendingTakeJob = null
    }

    /**
     * Resets that must run every time the screen becomes visible, not just on first attach.
     * [takeOffer]/[createOffer] deliberately leave their guards disabled after navigating into their
     * wizards ([guardedSuspendAction] with `reEnableGuardOnComplete = false`); re-enabling them on
     * reveal is what keeps the Create FAB and Take action usable after backing out of a wizard.
     *
     * We also clear [_showDeleteConfirmation] here to keep it consistent with the [selectedOffer] it
     * refers to. On a configuration change (rotation, dark mode, language) while the delete dialog is
     * open, [RememberPresenterLifecycleBackStackAware] fires onViewHidden → onViewRevealed on the
     * surviving presenter; nulling [selectedOffer] without also hiding the dialog would leave it
     * visible against a null selection, so confirming would fall into the failure branch of
     * [onConfirmedDeleteOffer]. Dismissing the dialog on reveal avoids that inconsistent state.
     */
    private fun resetTransientViewState() {
        resetActionGuards()
        selectedOffer = null
        _showDeleteConfirmation.value = false
    }

    /**
     * If the offerbook stays in the loading state for more than [SLOW_LOADING_HINT_DELAY_MS], nudge
     * the user with a snackbar — the OFFERS snapshot can lag on slow/Tor connections (it is queued
     * behind other subscriptions on a cold start). collectLatest cancels the pending delay whenever
     * the loading flag changes, so the hint only fires once per sustained loading episode.
     */
    private fun launchSlowLoadingHint() {
        presenterScope.launch {
            offersServiceFacade.isOfferbookLoading.collectLatest { isLoading ->
                if (isLoading) {
                    delay(SLOW_LOADING_HINT_DELAY_MS)
                    showSnackbar("mobile.offerbook.slowLoadingHint".i18n(), type = SnackbarType.WARNING)
                }
            }
        }
    }

    private fun launchMarketFilterRestore() {
        presenterScope.launch {
            val initialMarketKey = getCurrentFilterMarketKey()
            restoreFilterConfig(initialMarketKey)
            isInitialFilterRestored = true
            if (hasPendingOnlyMyOffersOnArrival) {
                hasPendingOnlyMyOffersOnArrival = false
                applyOnlyMyOffersOnArrival()
            }
            launchAutoSelectWatchers()

            offersServiceFacade.selectedOfferbookMarket.collectLatest { selectedMarket ->
                val marketKey = selectedMarket.filterMarketKey()
                if (marketKey != currentFilterMarketKey) {
                    persistCurrentFilterConfig()
                    restoreFilterConfig(marketKey)
                }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun launchOfferFiltering() {
        presenterScope.launch {
            // pack strongly-typed, use vararg combine -> Array, then map
            combine(
                offersServiceFacade.offerbookListItems,
                selectedDirection,
                offersServiceFacade.selectedOfferbookMarket,
                I18nSupport.currentLanguage, // included to refresh formatting when language changes
                userProfileServiceFacade.selectedUserProfile,
                selectedPaymentMethodIds,
                selectedSettlementMethodIds,
                onlyMyOffers,
                // Only a trigger: re-marks the BUY offers when my score arrives or changes
                mySnapshotEntryChanges(),
            ) { values: Array<Any?> ->
                @Suppress("UNCHECKED_CAST")
                OfferbookPresenterInputs(
                    offers = values[0] as List<OfferItemPresentationModel>,
                    direction = values[1] as DirectionEnum,
                    selectedMarket = values[2] as OfferbookMarket,
                    selectedProfile = values[4] as UserProfileVO?,
                    payments = values[5] as Set<String>,
                    settlements = values[6] as Set<String>,
                    onlyMine = values[7] as Boolean,
                )
            }.onEach {
                // Mark the recompute in flight BEFORE mapLatest starts (and possibly suspends on the
                // one-off reputation fetch), so the UI can guard against rendering stale state.
                _isRefilteringOffers.value = true
            }.mapLatest { inp ->
                val offers = inp.offers
                val direction = inp.direction
                val selectedMarket = inp.selectedMarket
                val selectedProfile = inp.selectedProfile
                val payments = inp.payments
                val settlements = inp.settlements
                val onlyMine = inp.onlyMine

                log.d { "OfferbookPresenter filtering - Market: ${selectedMarket.market.quoteCurrencyCode}, Dir: $direction, In: ${offers.size}, paySel=${payments.size}, setSel=${settlements.size}, onlyMine=$onlyMine" }

                val filtered = mutableListOf<OfferItemPresentationModel>()
                if (selectedProfile == null) return@mapLatest null
                var directionFilteredCount = 0
                var methodFilteredCount = 0
                var onlyMyFilteredCount = 0

                // Baseline availability (direction + only-my if enabled), independent of method selections
                val availablePayments = mutableSetOf<String>()
                val availableSettlements = mutableSetOf<String>()

                var oppositeDirectionCount = 0
                for (item in offers) {
                    val offerCurrency = item.bisqEasyOffer.market.quoteCurrencyCode
                    val offerDirection = item.bisqEasyOffer.direction.mirror

                    log.v { "Offer ${item.offerId} - Currency: $offerCurrency, Direction: $offerDirection, isMy=${item.isMyOffer}" }

                    // Offers from ignored makers never get here: both flavours drop them in their
                    // OffersServiceFacade, where the ignore set is also watched for changes.
                    if (onlyMine && !item.isMyOffer) {
                        onlyMyFilteredCount++
                        log.v { "Offer ${item.offerId} filtered out (only my offers enabled)" }
                        continue
                    }

                    if (offerDirection != direction) {
                        // Count what the OTHER tab would show under the same filters, so the empty
                        // state can honestly offer the switch (see oppositeDirectionOffersCount).
                        val oppositePaymentOk =
                            if (payments.isEmpty() && !hasManualPaymentFilter) true else item.quoteSidePaymentMethods.any { it in payments }
                        val oppositeSettlementOk =
                            if (settlements.isEmpty() && !hasManualSettlementFilter) true else item.baseSidePaymentMethods.any { it in settlements }
                        if (oppositePaymentOk && oppositeSettlementOk) {
                            oppositeDirectionCount++
                        }
                        log.v { "Offer ${item.offerId} filtered out (wrong direction: $offerDirection != $direction)" }
                        continue
                    }
                    directionFilteredCount++

                    // Contribute to baseline availability regardless of current method selections
                    availablePayments.addAll(item.quoteSidePaymentMethods)
                    availableSettlements.addAll(item.baseSidePaymentMethods)

                    // Method filter: empty selections mean "no filter" unless the user manually customized this filter
                    val paymentOk =
                        if (payments.isEmpty() && !hasManualPaymentFilter) true else item.quoteSidePaymentMethods.any { it in payments }
                    val settlementOk =
                        if (settlements.isEmpty() && !hasManualSettlementFilter) true else item.baseSidePaymentMethods.any { it in settlements }
                    if (!paymentOk || !settlementOk) {
                        methodFilteredCount++
                        log.v { "Offer ${item.offerId} filtered out (methods) payOk=$paymentOk setOk=$settlementOk" }
                        continue
                    }

                    filtered += item
                    log.v { "Offer ${item.offerId} included - Currency: $offerCurrency, Amount: ${item.formattedQuoteAmount}" }
                }

                // Publish baseline availability independent of current method selections
                _availablePaymentMethodIds.value = availablePayments
                _availableSettlementMethodIds.value = availableSettlements

                log.d { "OfferbookPresenter filtering results - Market: ${selectedMarket.market.quoteCurrencyCode}, Dir matches: $directionFilteredCount, OnlyMy: $onlyMyFilteredCount, Methods: $methodFilteredCount, Final: ${filtered.size}" }
                // Every BUY-direction offer's validity check needs the SAME score (mine, as
                // prospective seller), so fetch it once per pipeline run instead of once per offer:
                // on the client, getReputation can be a full websocket round trip (debug builds
                // bypass the local cache), and per-offer fetching serialized N network calls here —
                // the list stayed blank for seconds although the offers were already cached.
                val myReputation =
                    if (filtered.any { it.bisqEasyOffer.direction == DirectionEnum.BUY }) {
                        getMyReputation(selectedProfile.id)
                    } else {
                        null
                    }
                val processed = filtered.map { offer -> processOffer(offer, myReputation) }
                val sorted =
                    processed.sortedWith(compareByDescending<OfferItemPresentationModel> { it.bisqEasyOffer.date }.thenBy { it.bisqEasyOffer.id })
                sorted to oppositeDirectionCount
            }.flowOn(computationDispatcher)
                .collectLatest { result ->
                    if (result != null) {
                        val (sorted, oppositeCount) = result
                        _sortedFilteredOffers.value = sorted
                        _reputationGatedOfferIds.value =
                            sorted.filter { it.isInvalidDueToReputation }.mapTo(mutableSetOf()) { it.offerId }
                        _oppositeDirectionOffersCount.value = oppositeCount
                        log.d { "OfferbookPresenter final result - ${sorted.size} offers displayed for market (other direction: $oppositeCount)" }
                    }
                    // The run for the latest inputs has landed (or was skipped for lack of a
                    // profile) — the published state is current again.
                    _isRefilteringOffers.value = false
                }
        }
    }

    private fun launchFilterUiStateDerivation() {
        presenterScope.launch {
            combine(
                availablePaymentMethodIds,
                availableSettlementMethodIds,
                selectedPaymentMethodIds,
                selectedSettlementMethodIds,
                onlyMyOffers,
            ) { payAvail, setAvail, paySel, setSel, onlyMine ->
                val paymentUi =
                    payAvail.toList().sorted().map { id ->
                        MethodIconState(
                            id = id,
                            label = humanizePaymentId(id),
                            iconPath = paymentIconPath(id),
                            selected = id in paySel,
                        )
                    }
                val settlementUi =
                    setAvail.toList().sorted().map { id ->
                        val label = settlementLabelFor(id)
                        MethodIconState(
                            id = id,
                            label = label,
                            iconPath = settlementIconPath(id),
                            selected = id in setSel,
                        )
                    }
                val hasActive = onlyMine || paymentUi.any { !it.selected } || settlementUi.any { !it.selected }
                OfferbookFilterUiState(
                    payment = paymentUi,
                    settlement = settlementUi,
                    onlyMyOffers = onlyMine,
                    hasActiveFilters = hasActive,
                )
            }.flowOn(computationDispatcher).collectLatest { ui ->
                _filterUiState.value = ui
            }
        }
    }

    private fun launchAutoSelectWatchers() {
        launchPaymentAutoSelectWatcher()
        launchSettlementAutoSelectWatcher()
    }

    private fun launchPaymentAutoSelectWatcher() {
        presenterScope.launch {
            availablePaymentMethodIds.collectLatest { avail ->
                if (!hasManualPaymentFilter && _selectedPaymentMethodIds.value != avail) {
                    _selectedPaymentMethodIds.value = avail
                    persistCurrentFilterConfig()
                }
            }
        }
    }

    private fun launchSettlementAutoSelectWatcher() {
        presenterScope.launch {
            availableSettlementMethodIds.collectLatest { avail ->
                if (!hasManualSettlementFilter && _selectedSettlementMethodIds.value != avail) {
                    _selectedSettlementMethodIds.value = avail
                    persistCurrentFilterConfig()
                }
            }
        }
    }

    private fun OfferbookMarket.filterMarketKey(): String = market.marketCodes

    private fun getCurrentFilterMarketKey(): String = offersServiceFacade.selectedOfferbookMarket.value.filterMarketKey()

    private fun getCurrentFilterConfig(): OfferbookFilterConfig {
        val current =
            OfferbookFilterConfig(
                selectedPaymentMethodIds = _selectedPaymentMethodIds.value,
                selectedSettlementMethodIds = _selectedSettlementMethodIds.value,
                onlyMyOffers = savedOnlyMyOffersDuringArrival ?: _onlyMyOffers.value,
                hasManualPaymentFilter = hasManualPaymentFilter,
                hasManualSettlementFilter = hasManualSettlementFilter,
            )
        // While an arrival has a method filter lifted, that filter is what gets persisted.
        return savedMethodFilterDuringArrival?.copy(onlyMyOffers = current.onlyMyOffers) ?: current
    }

    private suspend fun restoreFilterConfig(marketKey: String) {
        val config =
            runCatching { offerbookFilterConfigRepository.getConfig(marketKey) }
                .onFailure { log.w(it) { "Failed to restore offerbook filter config for market $marketKey" } }
                .getOrDefault(OfferbookFilterConfig())
        currentFilterMarketKey = marketKey
        savedOnlyMyOffersDuringArrival = null
        savedMethodFilterDuringArrival = null
        hasManualPaymentFilter = config.hasManualPaymentFilter
        hasManualSettlementFilter = config.hasManualSettlementFilter
        _selectedPaymentMethodIds.value = config.selectedPaymentMethodIds
        _selectedSettlementMethodIds.value = config.selectedSettlementMethodIds
        _onlyMyOffers.value = config.onlyMyOffers
    }

    private fun persistCurrentFilterConfig() {
        if (currentFilterMarketKey == null) {
            currentFilterMarketKey = getCurrentFilterMarketKey()
        }
        val marketKey = currentFilterMarketKey ?: return
        val config = getCurrentFilterConfig()
        presenterScope.launch {
            runCatching { offerbookFilterConfigRepository.setConfig(marketKey, config) }
                .onFailure { log.w(it) { "Failed to persist offerbook filter config for market $marketKey" } }
        }
    }

    // Known scores are memoized per profile: the score feeds a coarse eligibility flag only, and
    // re-fetching on every filter/direction change made each tab toggle pay a network round trip on
    // client debug builds. A memoized score holds only while the profile's snapshot entry it was
    // looked up with is unchanged, so a score that grows is picked up. An unknown score (nothing
    // loaded yet on a cold backend) is deliberately not memoized so the next pipeline run can recover.
    private val myReputationByProfileId = mutableMapOf<String, MemoizedReputation>()

    private data class MemoizedReputation(
        val reputation: ReputationScoreVO,
        val snapshotEntry: ReputationSnapshotEntry,
    )

    /** This profile's score in the snapshot, and whether any snapshot has arrived. */
    private data class ReputationSnapshotEntry(
        val score: Long?,
        val hasSnapshot: Boolean,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun mySnapshotEntryChanges(): Flow<ReputationSnapshotEntry?> =
        userProfileServiceFacade.selectedUserProfile
            .flatMapLatest { profile ->
                reputationServiceFacade.scoreByUserProfileId.map { profile?.let { snapshotEntryOf(it.id) } }
            }.distinctUntilChanged()

    private fun snapshotEntryOf(profileId: String): ReputationSnapshotEntry {
        val scores = reputationServiceFacade.scoreByUserProfileId.value
        return ReputationSnapshotEntry(scores[profileId], scores.isNotEmpty())
    }

    // Warm the memoized score before the user reaches a tab that needs it: the first pipeline run
    // over BUY-direction offers otherwise pays the fetch (a websocket round trip on the client)
    // while the UI sits on the previous run's state. Idempotent — getMyReputation memoizes.
    private fun launchMyReputationWarmup() {
        presenterScope.launch {
            val profile = userProfileServiceFacade.selectedUserProfile.filterNotNull().first()
            getMyReputation(profile.id)
        }
    }

    // Off the take-offer tap path on purpose: on Connect the history read is a node round trip.
    private fun launchFirstTimeTraderWarmup() {
        presenterScope.launch {
            val profile = userProfileServiceFacade.selectedUserProfile.filterNotNull().first()
            takeOfferCoordinator.warmUpFirstTimeTraderFlag(profile.id)
        }
    }

    private fun launchOffendingOffersObservation() {
        presenterScope.launch {
            offersBelowReputationService.state
                .map { state -> state.offendingOffers.map { it.offerId }.toSet() }
                .collect { _offendingOfferIds.value = it }
        }
    }

    private fun launchContactTagsObservation() {
        presenterScope.launch {
            combine(contactsServiceFacade.contacts, communityHubService.liveSegments) { contacts, liveSegments ->
                if (CommunitySegment.CONTACTS in liveSegments) {
                    contacts.associate { it.userProfile.id to it.tag.orEmpty().trim() }
                } else {
                    emptyMap()
                }
            }.collect { _contactTags.value = it }
        }
    }

    // Serializes cache access AND coalesces concurrent lookups: the warmup (presenter scope) and
    // the filtering pipeline (computationDispatcher) can race on a cold cache — without the lock
    // they issue duplicate network fetches and share a plain map across dispatchers. Holding the
    // lock across the fetch is deliberate: a concurrent caller waits for the in-flight result and
    // then hits the cache, paying no more latency than its own fetch would have cost.
    private val myReputationMutex = Mutex()

    /**
     * Null while the score is not known yet. A failed lookup must never kill the filtering pipeline
     * (it runs inside the mapLatest collector, and an escaped exception stops offer display for the
     * rest of the session); [resolveReputation] turns it into "unknown" and lets only a genuine
     * cancellation of this pipeline run (mapLatest supersession) propagate.
     */
    private suspend fun getMyReputation(profileId: String): ReputationScoreVO? =
        myReputationMutex.withLock {
            // Read before the lookup: a snapshot landing during it then invalidates the result
            val snapshotEntry = snapshotEntryOf(profileId)
            myReputationByProfileId[profileId]
                ?.takeIf { it.snapshotEntry == snapshotEntry }
                ?.let { return@withLock it.reputation }
            val reputation = reputationServiceFacade.resolveReputation(profileId)
            if (reputation != null) {
                myReputationByProfileId[profileId] = MemoizedReputation(reputation, snapshotEntry)
            } else {
                log.w { "My reputation is not known yet; buy offers are not marked until it is" }
            }
            reputation
        }

    private fun processOffer(
        item: OfferItemPresentationModel,
        myReputation: ReputationScoreVO?,
    ): OfferItemPresentationModel {
        val offer = item.bisqEasyOffer

        // todo: Reformatting should ideally only happen with language change
        val formattedQuoteAmount =
            when (val amountSpec = offer.amountSpec) {
                is FixedAmountSpecVO -> {
                    val fiatVO = FiatVOFactory.from(amountSpec.amount, offer.market.quoteCurrencyCode)
                    AmountFormatter.formatAmount(fiatVO, true, true)
                }

                is RangeAmountSpecVO -> {
                    val minFiatVO =
                        FiatVOFactory.from(
                            amountSpec.minAmount,
                            offer.market.quoteCurrencyCode,
                        )
                    val maxFiatVO =
                        FiatVOFactory.from(
                            amountSpec.maxAmount,
                            offer.market.quoteCurrencyCode,
                        )
                    AmountFormatter.formatRangeAmount(minFiatVO, maxFiatVO, true, true)
                }
            }

        val formattedPrice = PriceSpecFormatter.getFormattedPriceSpec(offer.priceSpec)

        val isInvalid =
            if (offer.direction == DirectionEnum.BUY) {
                BisqEasyTradeAmountLimits.isBuyOfferInvalid(
                    item = item,
                    marketPriceServiceFacade = marketPriceServiceFacade,
                    myReputation = myReputation,
                    limits = configServiceFacade.tradeAmountLimits.value,
                )
            } else {
                false
            }

        // Not doing copyWith of item to assign these properties.
        // Because `OfferItemPresentationModel` class has StateFlow props
        // and so creating a new object of it, breaks the flow listeners
        item.formattedQuoteAmount = formattedQuoteAmount
        item.formattedPriceSpec = formattedPrice
        item.isInvalidDueToReputation = isInvalid

        return item
    }

    fun onOfferSelected(item: OfferItemPresentationModel) {
        selectedOffer = item
        if (item.isMyOffer) {
            _showDeleteConfirmation.value = true
        } else {
            // Also for an offer marked as short of reputation: the mark may be older than the
            // score, so the guarded take re-checks it and shows the dialog when it still applies.
            takeOffer()
        }
    }

    private fun humanizePaymentId(id: String): String {
        val (name, missing) = i18NPaymentMethod(id)
        if (!missing) return name
        val acronyms = setOf("SEPA", "SWIFT", "ACH", "UPI", "PIX", "ZELLE", "F2F")
        return id.split('_', '-').joinToString(" ") { part ->
            val up = part.uppercase()
            if (up in acronyms) up else part.lowercase().replaceFirstChar { it.titlecase() }
        }
    }

    private fun settlementLabelFor(id: String): String =
        when (id.uppercase()) {
            "BTC", "MAIN_CHAIN", "ONCHAIN", "ON_CHAIN" -> "mobile.settlement.bitcoin".i18n()
            "LIGHTNING", "LN" -> "mobile.settlement.lightning".i18n()
            else -> id
        }

    fun onConfirmedDeleteOffer() {
        val selectedOffer = this.selectedOffer
        if (selectedOffer == null) {
            _showDeleteConfirmation.value = false
            showSnackbar("mobile.bisqEasy.offerbook.failedToDeleteOffer".i18n(EMPTY_STRING), type = SnackbarType.ERROR)
            return
        }
        guardedSuspendAction(_isDeleteOfferEnabled, "onConfirmedDeleteOffer") {
            runCatching {
                _showDeleteConfirmation.value = false
                require(selectedOffer.isMyOffer)
                if (isDemo()) {
                    showSnackbar("mobile.demo.action.disabled".i18n(), type = SnackbarType.ERROR)
                    return@runCatching
                }
                val result =
                    offersServiceFacade
                        .deleteOffer(selectedOffer.offerId)
                        .getOrDefault(false)
                log.d { "delete offer success $result" }
                if (result) {
                    analyticsService.track(AnalyticsEvent.Offer.Deleted)
                    offersBelowReputationService.markRemoved(selectedOffer.offerId)
                    deselectOffer()
                } else {
                    log.w { "Failed to delete offer ${selectedOffer.offerId}" }
                    showSnackbar(
                        "mobile.bisqEasy.offerbook.failedToDeleteOffer".i18n(
                            selectedOffer.offerId,
                        ),
                        type = SnackbarType.ERROR,
                    )
                }
            }.onFailure {
                log.e(it) { "Failed to delete offer ${selectedOffer.offerId}" }
                showSnackbar(
                    "mobile.bisqEasy.offerbook.unableToDeleteOffer".i18n(selectedOffer.offerId),
                    type = SnackbarType.ERROR,
                )
                deselectOffer()
            }
        }
    }

    fun onDismissDeleteOffer() {
        _showDeleteConfirmation.value = false
        deselectOffer()
    }

    private fun takeOffer() {
        val activeAlert = tradeRestrictingAlertServiceFacade.alert.value
        if (activeAlert != null) {
            _showTradeRestrictedDialog.value = activeAlert.toAlertNotificationUiState()
            return
        }
        val item = selectedOffer
        if (item == null) {
            log.w { "takeOffer called with no selected offer; ignoring" }
            return
        }
        pendingTakeJob =
            guardedSuspendAction(
                _isTakeOfferEnabled,
                "takeOffer",
                reEnableGuardOnComplete = false,
            ) {
                runCatching {
                    require(!item.isMyOffer)
                    val selectedProfile = selectedUserProfile.value
                    require(selectedProfile != null)
                    try {
                        when (val eligibility = takeOfferCoordinator.checkTakeOfferEligibility(item, selectedProfile)) {
                            is TakeOfferEligibility.Eligible -> {
                                takeOfferCoordinator.selectOfferToTake(item, selectedProfile.id)
                                navigateTo(takeOfferCoordinator.firstScreen())
                            }
                            is TakeOfferEligibility.NotEnoughReputation -> {
                                applyNotEnoughReputation(eligibility)
                                _showNotEnoughReputationDialog.value = true
                                _isTakeOfferEnabled.value = true
                            }
                            is TakeOfferEligibility.ReputationUnknown -> {
                                showSnackbar(eligibility.message, type = SnackbarType.ERROR)
                                _isTakeOfferEnabled.value = true
                            }
                        }
                    } catch (e: Exception) {
                        // Cancellation must propagate — swallowing it here would keep a dead
                        // coroutine's error handling running (and hide the cancellation itself).
                        if (e is CancellationException) throw e
                        log.e("Failed to start taking offer ${item.offerId}", e)
                        showSnackbar(
                            takeOfferStartFailureMessage(e, item.offerId),
                            type = SnackbarType.ERROR,
                        )
                        _isTakeOfferEnabled.value = true
                    }
                }.onFailure {
                    if (it is CancellationException) throw it
                    log.e(it) { "Failed to take offer ${item.offerId}" }
                    showSnackbar(
                        "mobile.bisqEasy.offerbook.unableToTakeOffer".i18n(item.offerId),
                        type = SnackbarType.ERROR,
                    )
                    deselectOffer()
                    _isTakeOfferEnabled.value = true
                }
            }
    }

    private fun applyNotEnoughReputation(result: TakeOfferEligibility.NotEnoughReputation) {
        notEnoughReputationHeadline = result.headline
        notEnoughReputationMessage = result.message
        isReputationWarningForSellerAsTaker = result.isSellerAsTakerWarning
    }

    private fun deselectOffer() {
        selectedOffer = null
    }

    fun onSelectDirection(direction: DirectionEnum) {
        _selectedDirection.value = direction
    }

    /**
     * For an arrival that asks for only my offers. Applied after the initial filter restore, which
     * would otherwise overwrite it, and only once: the screen asks again every time it comes back.
     * Not saved for the market: it is a one-off look, not the user's choice. For the same reason a
     * manual method filter is lifted meanwhile, or it could hide the very offers this arrival is for.
     */
    fun showOnlyMyOffersOnArrival() {
        if (onlyMyOffersOnArrivalAsked) return
        onlyMyOffersOnArrivalAsked = true
        if (isInitialFilterRestored) applyOnlyMyOffersOnArrival() else hasPendingOnlyMyOffersOnArrival = true
    }

    private fun applyOnlyMyOffersOnArrival() {
        savedOnlyMyOffersDuringArrival = _onlyMyOffers.value
        if (hasManualPaymentFilter || hasManualSettlementFilter) {
            savedMethodFilterDuringArrival = getCurrentFilterConfig()
            hasManualPaymentFilter = false
            hasManualSettlementFilter = false
            _selectedPaymentMethodIds.value = _availablePaymentMethodIds.value
            _selectedSettlementMethodIds.value = _availableSettlementMethodIds.value
        }
        _onlyMyOffers.value = true
    }

    fun setOnlyMyOffers(enabled: Boolean) {
        savedOnlyMyOffersDuringArrival = null
        // The arrival is over: the method filter it lifted comes back. Flags first, as only the flows re-run the filter.
        savedMethodFilterDuringArrival?.let { saved ->
            savedMethodFilterDuringArrival = null
            hasManualPaymentFilter = saved.hasManualPaymentFilter
            hasManualSettlementFilter = saved.hasManualSettlementFilter
            _selectedPaymentMethodIds.value = saved.selectedPaymentMethodIds
            _selectedSettlementMethodIds.value = saved.selectedSettlementMethodIds
        }
        _onlyMyOffers.value = enabled
        persistCurrentFilterConfig()
    }

    fun setSelectedPaymentMethodIds(ids: Set<String>) {
        val avail = _availablePaymentMethodIds.value
        val clamped = ids intersect avail
        savedMethodFilterDuringArrival = null
        hasManualPaymentFilter = clamped != avail
        _selectedPaymentMethodIds.value = clamped
        persistCurrentFilterConfig()
    }

    fun setSelectedSettlementMethodIds(ids: Set<String>) {
        val avail = _availableSettlementMethodIds.value
        val clamped = ids intersect avail
        savedMethodFilterDuringArrival = null
        hasManualSettlementFilter = clamped != avail
        _selectedSettlementMethodIds.value = clamped
        persistCurrentFilterConfig()
    }

    fun togglePaymentMethod(id: String) {
        val avail = _availablePaymentMethodIds.value
        if (id !in avail) return
        val current = _selectedPaymentMethodIds.value
        val next = if (id in current) current - id else current + id
        savedMethodFilterDuringArrival = null
        hasManualPaymentFilter = true
        _selectedPaymentMethodIds.value = next
        persistCurrentFilterConfig()
    }

    fun toggleSettlementMethod(id: String) {
        val avail = _availableSettlementMethodIds.value
        if (id !in avail) return
        val current = _selectedSettlementMethodIds.value
        val next = if (id in current) current - id else current + id
        savedMethodFilterDuringArrival = null
        hasManualSettlementFilter = true
        _selectedSettlementMethodIds.value = next
        persistCurrentFilterConfig()
    }

    fun clearAllFilters() {
        savedMethodFilterDuringArrival = null
        hasManualPaymentFilter = false
        hasManualSettlementFilter = false
        _selectedPaymentMethodIds.value = _availablePaymentMethodIds.value
        _selectedSettlementMethodIds.value = _availableSettlementMethodIds.value
        savedOnlyMyOffersDuringArrival = null
        _onlyMyOffers.value = false
        persistCurrentFilterConfig()
    }

    fun setPaymentSelection(ids: Set<String>) {
        setSelectedPaymentMethodIds(ids)
    }

    fun setSettlementSelection(ids: Set<String>) {
        setSelectedSettlementMethodIds(ids)
    }

    fun createOffer() {
        val activeAlert = tradeRestrictingAlertServiceFacade.alert.value
        if (activeAlert != null) {
            _showTradeRestrictedDialog.value = activeAlert.toAlertNotificationUiState()
            return
        }
        guardedSuspendAction(
            _isCreateOfferEnabled,
            "createOffer",
            showLoadingOverlay = false,
            reEnableGuardOnComplete = false,
        ) {
            try {
                val selectedMarket = offersServiceFacade.selectedOfferbookMarket.value.market
                createOfferCoordinator.onStartCreateOffer()

                // Check if a market is already selected (not EMPTY)

                val hasValidMarket = selectedMarket.baseCurrencyCode.isNotEmpty() && selectedMarket.quoteCurrencyCode.isNotEmpty()

                if (hasValidMarket && createOfferCoordinator.commitMarket(selectedMarket)) {
                    // Use the already selected market
                    createOfferCoordinator.skipCurrency = true
                } else {
                    // No market selected, or the node has no price for it: go to market selection
                    createOfferCoordinator.skipCurrency = false
                }

                navigateTo(NavRoute.CreateOfferDirection)
            } catch (e: Exception) {
                _isCreateOfferEnabled.value = true
                log.e(e) { "Failed to create offer" }
                showSnackbar(if (isDemo()) "mobile.demo.action.disabled".i18n() else "mobile.bisqEasy.offerbook.cannotCreateOffer".i18n(), type = SnackbarType.ERROR)
            }
        }
    }

    fun onDismissNotEnoughReputationDialog() {
        _showNotEnoughReputationDialog.value = false
    }

    fun onPeerProfileClick(profileId: String) {
        navigateTo(NavRoute.PeerProfile(profileId))
    }

    fun onNavigateToReputation() {
        navigateTo(NavRoute.Reputation)
        _showNotEnoughReputationDialog.value = false
    }

    fun onOpenReputationWiki() {
        _showNotEnoughReputationDialog.value = false
        navigateToUrl(BisqLinks.BUILD_REPUTATION_WIKI_URL)
    }

    fun onTradeRestrictingAlertAction(action: AlertNotificationUiAction) {
        when (action) {
            AlertNotificationUiAction.OnUpdateNow -> {
                _showTradeRestrictedDialog.value = null
                navigateToUrl(appUpdateLinker.getUpdateUrl())
            }
            AlertNotificationUiAction.OnCloseDialog -> _showTradeRestrictedDialog.value = null
            else -> Unit
        }
    }

    private fun resetActionGuards() {
        _isCreateOfferEnabled.value = true
        _isDeleteOfferEnabled.value = true
        _isTakeOfferEnabled.value = true
    }

    private companion object {
        private const val SLOW_LOADING_HINT_DELAY_MS = 5000L
    }
}
