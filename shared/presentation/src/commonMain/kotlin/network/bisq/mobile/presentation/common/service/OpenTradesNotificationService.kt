package network.bisq.mobile.presentation.common.service

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import network.bisq.mobile.data.replicated.chat.ChatMessageTypeEnum
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeMessage
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.ForegroundDetector
import network.bisq.mobile.data.service.chat.trade.TradeChatMessagesServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.utils.Logging
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.notification.ForegroundServiceController
import network.bisq.mobile.presentation.common.notification.NotificationChannels
import network.bisq.mobile.presentation.common.notification.NotificationController
import network.bisq.mobile.presentation.common.notification.NotificationIds
import network.bisq.mobile.presentation.common.notification.NotificationRedactions
import network.bisq.mobile.presentation.common.notification.model.NotificationPressAction
import network.bisq.mobile.presentation.common.notification.model.android.AndroidNotificationCategory
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/**
 * Service to manage notifications for open trades
 * Will update the user on important trade progress and new trades
 * whilst the bisq notification service is running (e.g. background app)
 *
 * The foreground service is started immediately on app initialization (before heavy work)
 * to avoid Android's ForegroundServiceDidNotStartInTimeException. Observers are
 * registered/unregistered based on foreground/background state to manage resources.
 */
class OpenTradesNotificationService(
    private val notificationController: NotificationController,
    private val foregroundServiceController: ForegroundServiceController,
    private val tradesServiceFacade: TradesServiceFacade,
    private val tradeChatMessagesServiceFacade: TradeChatMessagesServiceFacade,
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val appForegroundController: ForegroundDetector,
    // Injectable so tests can drive the debounce and the observers on their virtual-time dispatcher.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Logging {
    private val observedTradeIds = mutableSetOf<String>()

    // Payment account info can trigger notifications via both trade state transitions and data changes
    // This set prevents duplicate notifications for the same trade
    private val notifiedPaymentInfo = mutableSetOf<String>()
    private val perTradeFlows = mutableMapOf<String, MutableList<Flow<*>>>()

    // Absent until the first synced snapshot for the trade has been seen; see observeChatMessages.
    private val perTradePeerMessageCount = mutableMapOf<String, Int>()
    private val stateMutex = Mutex()

    // Replaced on every stop, which the lifecycle restart follows with a start
    @Volatile
    private var scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var lifecycleObserverJob: Job? = null

    @Volatile
    private var isServiceStarted = false

    /**
     * When true, the local Android foreground service is suppressed. Reasons:
     *  - The user opted in to relayed (FCM/APNs) notifications, so the trusted
     *    node delivers via the relay and the local path would compete.
     *  - The OS-level `POST_NOTIFICATIONS` permission is denied, so even if
     *    the local service ran, its `notify(...)` calls would be dropped.
     *
     * Toggled by [setLocalDeliverySuppressed] from the app's lifecycle
     * orchestrator after it has read the relevant flags.
     */
    @Volatile
    private var isLocalDeliverySuppressed = false

    companion object {
        private const val FOREGROUND_DEBOUNCE_MS = 1000L
    }

    init {
        setupLifecycleObserver()
    }

    /**
     * Starts the foreground service immediately. Should be called during app initialization
     * before any heavy work to avoid ForegroundServiceDidNotStartInTimeException.
     *
     * Thin alias for [setKeepProcessAlive] with `true` — kept for backward compatibility
     * with callers (e.g. the nodeApp lifecycle service) that don't differentiate between
     * "keep process alive" and "post local notifications", which are independent on the
     * client app.
     */
    fun startService() {
        setKeepProcessAlive(true)
    }

    /**
     * Controls whether the Android foreground service is running, independent of whether
     * local notifications should post. Decoupled from [setLocalDeliverySuppressed]
     * because the foreground service has two distinct purposes:
     *
     *  1. Keep the process (and the WebSocket connection) alive while the app is
     *     backgrounded — useful for "keep-connected-in-background" even when the
     *     relayed (FCM/APNs) path is the sole notification channel.
     *  2. Host the [registerObservers] background flow observers that fire
     *     `notify(...)` calls for local trade-state / chat events.
     *
     * On the client app, purpose 1 may apply WITHOUT purpose 2 (relayed mode + keep
     * connected on). On the nodeApp both apply together since there's no relay.
     *
     *  - `true`  → starts the FG service if not already running.
     *  - `false` → stops the FG service AND unregisters observers (no process means
     *              no observers can run usefully). Used when the user opts into pure
     *              relayed mode (no keep-connected) or has revoked notification
     *              permission entirely.
     *
     * Idempotent.
     */
    fun setKeepProcessAlive(keepAlive: Boolean) {
        // Every activation calls this or setLocalDeliverySuppressed, so a lifecycle restart re-arms what
        // the stop cancelled. A no-op while the observer runs.
        setupLifecycleObserver()
        if (isServiceStarted == keepAlive) return
        if (keepAlive) {
            log.i { "Starting foreground service (keep process alive)" }
            foregroundServiceController.startService()
            isServiceStarted = true
        } else {
            log.i { "Stopping foreground service — process no longer needs to stay alive" }
            scope.launch { unregisterObservers() }
            foregroundServiceController.stopService()
            isServiceStarted = false
        }
    }

    /**
     * Re-posts the foreground service notification if the service is running. See
     * [ForegroundServiceController.refreshNotification] — used after a POST_NOTIFICATIONS
     * grant so the service becomes visible in the status bar without an app restart.
     */
    fun refreshServiceNotification() {
        foregroundServiceController.refreshNotification()
    }

    /**
     * Suppresses or resumes local notification posting. Controls observer
     * registration (so peer-chat / trade-state observers don't fire `notify(...)`
     * calls that would duplicate the relayed path) but does NOT touch the
     * foreground service lifecycle — that's [setKeepProcessAlive]'s job.
     *
     *  - `true`  → unregisters observers and prevents the lifecycle observer
     *              from re-arming them on the next background transition. Used
     *              when the relayed path handles delivery, or when the OS has
     *              revoked / not granted POST_NOTIFICATIONS.
     *  - `false` → flag-flip only. The lifecycle observer will register
     *              observers on the next background transition.
     *
     * Idempotent. Safe to call independently of [setKeepProcessAlive]:
     *  - keep=true,  suppressed=true  → FG runs (WS alive), no local notifications.
     *  - keep=true,  suppressed=false → FG runs, observers post locally (default).
     *  - keep=false, suppressed=true  → fully off (pure relayed mode without
     *                                   keep-connected, or permission denied).
     *  - keep=false, suppressed=false → not a meaningful combination — without
     *                                   FG, observers can't outlive the process,
     *                                   so the suppression flag has no effect.
     */
    fun setLocalDeliverySuppressed(suppressed: Boolean) {
        // Re-arms after a stop too: in relayed mode nothing else does, and it still clears notifications on foreground
        setupLifecycleObserver()
        if (isLocalDeliverySuppressed == suppressed) return
        isLocalDeliverySuppressed = suppressed
        if (suppressed) {
            log.i { "Suppressing local notification posting — unregistering observers" }
            scope.launch { unregisterObservers() }
        } else {
            log.i { "Resuming local notification posting — observers will re-arm on next background transition" }
        }
    }

    @OptIn(FlowPreview::class)
    private fun setupLifecycleObserver() {
        if (lifecycleObserverJob?.isActive == true) {
            log.d { "Lifecycle observer is already running." }
            return
        }

        lifecycleObserverJob =
            appForegroundController.isForeground
                .debounce(FOREGROUND_DEBOUNCE_MS)
                .distinctUntilChanged()
                .onEach { isForeground ->
                    if (isForeground) {
                        log.d { "App entered foreground (debounced). Unregistering observers." }
                        notificationController.clearPreRenderedNotifications()
                        unregisterObservers()
                        // Android 14+ lets the user swipe the service notification away, and its shut down
                        // action with it; coming back to the app puts it back.
                        refreshServiceNotification()
                    } else if (isLocalDeliverySuppressed) {
                        // Local delivery is suppressed (relayed mode is on, or
                        // notification permission isn't granted): skip arming
                        // the flow observers — they'd either double-notify with
                        // FCM/APNs or post notifications the OS would silently
                        // drop.
                        log.d { "App entered background; local delivery suppressed — skipping observer registration." }
                    } else {
                        log.d { "App entered background (debounced). Registering observers." }
                        registerObservers()
                    }
                }.launchIn(scope)
    }

    private fun getIgnoredProfileIds() = userProfileServiceFacade.ignoredProfileIds.value

    suspend fun stopNotificationService() {
        log.d { "Stopping OpenTradesNotificationService." }
        // Joined: a background transition still running would register the trades observer after the unregister
        lifecycleObserverJob?.cancelAndJoin()
        lifecycleObserverJob = null
        unregisterObservers()

        stateMutex.withLock {
            perTradeFlows.clear()
            perTradePeerMessageCount.clear()
            observedTradeIds.clear()
            notifiedPaymentInfo.clear()
        }

        foregroundServiceController.stopService()
        isServiceStarted = false
        foregroundServiceController.dispose()
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + dispatcher)

        log.d { "OpenTradesNotificationService stopped" }
    }

    /**
     * Registers observers for trade updates. Called when app enters background.
     */
    private fun registerObservers() {
        runCatching {
            foregroundServiceController.registerObserver(tradesServiceFacade.openTradeItems) { trades ->
                log.d { "open trades in total: ${trades.size}" }
                cleanupOrphanedTrades()
                trades
                    .sortedByDescending { it.bisqEasyTradeModel.takeOfferDate }
                    .forEach { trade -> onTradeUpdate(trade) }
            }
        }.onFailure {
            log.e(it) { "Failed to register observer for openTradeItems" }
        }
    }

    /**
     * Unregisters all observers. Called when app enters foreground.
     * The service continues running to maintain process priority.
     */
    private suspend fun unregisterObservers() {
        stateMutex.withLock {
            // Cancelled under the lock that registerTradeFlowObserver checks, so no callback can register after it
            foregroundServiceController.unregisterObservers()
            perTradeFlows.clear()
            perTradePeerMessageCount.clear()
            observedTradeIds.clear()
            notifiedPaymentInfo.clear()
        }

        log.d { "All observers unregistered and tracking sets cleared" }
    }

    /**
     * Takes [stateMutex] for a write that adds tracking state or registers an observer. A callback cancelled by
     * [unregisterObservers] runs on until it suspends, and a write past that unregister's clear would carry into
     * the next session: a trade marked as observed or notified there is skipped. The unregister cancels under the
     * same lock, so checking cancellation inside it rejects every such write.
     */
    private suspend inline fun <T> withTrackingLock(block: () -> T): T =
        stateMutex.withLock {
            currentCoroutineContext().ensureActive()
            block()
        }

    /**
     * Clean up orphaned trade IDs that are no longer in the active trades list.
     * This prevents memory leaks from trades that were removed from the system.
     */
    private suspend fun cleanupOrphanedTrades() {
        val currentTradeIds =
            tradesServiceFacade.openTradeItems.value
                .map { it.shortTradeId }
                .toSet()

        val flowsToUnregister = mutableListOf<Flow<*>>()
        val orphanedObserved: Set<String>
        stateMutex.withLock {
            orphanedObserved = observedTradeIds - currentTradeIds
            val orphanedPayment = notifiedPaymentInfo - currentTradeIds

            if (orphanedObserved.isNotEmpty()) {
                notifiedPaymentInfo.removeAll(orphanedPayment)
                observedTradeIds.removeAll(orphanedObserved)

                // Clean up orphaned per-trade flows
                orphanedObserved.forEach { tradeId ->
                    perTradePeerMessageCount.remove(tradeId)
                    perTradeFlows.remove(tradeId)?.let { flowList ->
                        flowsToUnregister += flowList
                    }
                }
            }
        }

        if (orphanedObserved.isNotEmpty()) {
            flowsToUnregister.forEach { foregroundServiceController.unregisterObserver(it) }
            log.d { "Cleaned up orphaned trades - observed: $orphanedObserved" }
        }
    }

    /**
     * Check if the trade was taken within the last 10 seconds
     */
    private fun isTradeRecentlyTaken(trade: TradeItemPresentationModel): Boolean =
        try {
            val takeOfferDate = trade.bisqEasyTradeModel.takeOfferDate
            val currentTime = Clock.System.now().toEpochMilliseconds()
            val timeDifference = currentTime - takeOfferDate
            val isRecent = timeDifference < 10_000 // 10 seconds in milliseconds

            log.d {
                "Trade ${trade.shortTradeId} taken at $takeOfferDate (formatted: ${trade.formattedDate} ${trade.formattedTime}), " +
                    "current time: $currentTime, difference: ${timeDifference}ms, isRecent: $isRecent"
            }

            isRecent
        } catch (e: Exception) {
            log.e(e) { "Error checking if trade ${trade.shortTradeId} is recently taken" }
            false
        }

    /**
     * Register to observe open trade state. Unregister when the trade concludes
     * Triggers push notifications for important trade state changes
     */
    private suspend fun onTradeUpdate(trade: TradeItemPresentationModel) {
        val currentState = trade.bisqEasyTradeModel.tradeState.value
        log.d { "onTradeUpdate called for trade ${trade.shortTradeId}: $currentState" }

        // Only trigger initial state notification if trade was taken within last 10 seconds
        if (isTradeRecentlyTaken(trade)) {
            log.d { "Trade ${trade.shortTradeId} is recent (within 10s), triggering initial state notification" }
            handleTradeStateNotification(trade, currentState)
        } else {
            log.d { "Trade ${trade.shortTradeId} is not recent, skipping initial state notification" }
        }

        // Register observers for this trade if not already done
        var shouldRegister = false
        withTrackingLock {
            shouldRegister = observedTradeIds.add(trade.shortTradeId)
        }
        if (shouldRegister) {
            observeFutureStateChanges(trade)
            observePaymentAccountData(trade)
            observeBitcoinPaymentData(trade)
            observeChatMessages(trade)
        } else {
            log.d { "Observers already registered for trade ${trade.shortTradeId}" }
        }
    }

    /**
     * Helper function to register a flow observer for a specific trade
     * Only emits on actual changes, and by default skips the current value as well: for trade state
     * and payment data the current value is what the user already saw. Chat is the exception, its
     * first value is the baseline the later counts are compared against (see [observeChatMessages]).
     */
    private suspend fun <T> registerTradeFlowObserver(
        trade: TradeItemPresentationModel,
        flow: Flow<T>,
        skipCurrentValue: Boolean = true,
        onStateChange: suspend (T) -> Unit,
    ) {
        val changeFlow =
            flow
                .distinctUntilChanged() // Only emit when state actually changes
                .drop(if (skipCurrentValue) 1 else 0)
        withTrackingLock {
            // The trade was removed concurrently
            if (trade.shortTradeId !in observedTradeIds) return
            foregroundServiceController.registerObserver(changeFlow, onStateChange)
            perTradeFlows.getOrPut(trade.shortTradeId) { mutableListOf() }.add(changeFlow)
        }
    }

    private suspend fun observeFutureStateChanges(trade: TradeItemPresentationModel) {
        // Register observer for trade state changes
        registerTradeFlowObserver(trade, trade.bisqEasyTradeModel.tradeState) { newState ->
            log.d { "Trade State Changed to: $newState for trade ${trade.shortTradeId}" }
            handleTradeStateNotification(trade, newState)

            // Clean up when trade concludes
            if (newState.isFinalState) {
                val flowsToUnregister: List<Flow<*>>
                stateMutex.withLock {
                    observedTradeIds.remove(trade.shortTradeId)
                    perTradePeerMessageCount.remove(trade.shortTradeId)
                    notifiedPaymentInfo.remove(trade.shortTradeId)
                    flowsToUnregister = perTradeFlows.remove(trade.shortTradeId)?.toList() ?: emptyList()
                }
                flowsToUnregister.forEach { foregroundServiceController.unregisterObserver(it) }
                log.d { "Trade ${trade.shortTradeId} completed and unregistered for notification updates" }
            }
        }
    }

    private suspend fun observeBitcoinPaymentData(trade: TradeItemPresentationModel) {
        // Register observer for bitcoin payment data changes
        registerTradeFlowObserver(
            trade,
            trade.bisqEasyTradeModel.bitcoinPaymentData,
        ) { bitcoinData ->
            log.d { "Bitcoin payment data changed for trade ${trade.shortTradeId}: ${bitcoinData?.isNotEmpty()}" }
            // Determine if user sent or received bitcoin info based on trade role
            val (titleKey, messageKey) =
                if (trade.bisqEasyTradeModel.isBuyer) {
                    // User is buyer -> they sent bitcoin info
                    "mobile.openTradeNotifications.bitcoinInfoSent.title" to "mobile.openTradeNotifications.bitcoinInfoSent.message"
                } else {
                    // User is seller -> they received bitcoin info
                    "mobile.openTradeNotifications.bitcoinInfoReceived.title" to "mobile.openTradeNotifications.bitcoinInfoReceived.message"
                }

            notify(
                trade,
                NotificationIds.getBitcoinPaymentUpdatedId(trade.shortTradeId),
                titleKey.i18n(trade.shortTradeId),
                messageKey.i18n(trade.peersUserName),
            )
        }
    }

    private suspend fun observePaymentAccountData(trade: TradeItemPresentationModel) {
        registerTradeFlowObserver(
            trade,
            trade.bisqEasyTradeModel.paymentAccountData,
        ) { paymentData ->
            val wasAdded = withTrackingLock { notifiedPaymentInfo.add(trade.shortTradeId) }
            if (wasAdded) {
                log.d { "Payment account data changed for trade ${trade.shortTradeId}: ${paymentData?.isNotEmpty()}" }
                // Determine if user sent or received payment info based on trade role
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isSeller) {
                        // User is seller -> they sent payment info
                        "mobile.openTradeNotifications.paymentInfoSent.title" to "mobile.openTradeNotifications.paymentInfoSent.message"
                    } else {
                        // User is buyer -> they received payment info
                        "mobile.openTradeNotifications.paymentInfoReceived.title" to "mobile.openTradeNotifications.paymentInfoReceived.message"
                    }

                notify(
                    trade,
                    NotificationIds.getPaymentUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }
        }
    }

    /**
     * Notifies on an increase in peer messages over the last count seen, where the first count is
     * taken from the first synced snapshot rather than from whatever the channel holds when the
     * observer is registered. On a cold start the trades arrive before their chat history does, so a
     * baseline taken at registration reads 0 and the history landing seconds later would notify once
     * per trade. Everything present when the data layer first reports sync is history; every increase
     * after that is new.
     *
     * While sync is off (not yet delivered, or failed) the channel is not observed at all, so nothing
     * can be counted against a baseline that does not exist yet. A failed sync therefore only pauses
     * notifications: the observer resumes as soon as sync later succeeds, and the count kept across
     * the gap means messages that arrived during it still notify.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observeChatMessages(trade: TradeItemPresentationModel) {
        val syncedChatMessages =
            tradeChatMessagesServiceFacade.chatMessagesSynced.flatMapLatest { synced ->
                if (synced) trade.bisqEasyOpenTradeChannelModel.chatMessages else emptyFlow()
            }
        registerTradeFlowObserver(
            trade,
            syncedChatMessages,
            skipCurrentValue = false,
        ) { newChatMessages ->
            log.d { "Chat messages updated for trade ${trade.shortTradeId}" }
            val currentPeerMsgCount = getUnignoredMessageCount(newChatMessages)

            val shouldNotify =
                withTrackingLock {
                    val lastCount = perTradePeerMessageCount[trade.shortTradeId]
                    perTradePeerMessageCount[trade.shortTradeId] = currentPeerMsgCount
                    lastCount != null && currentPeerMsgCount > lastCount
                }

            if (shouldNotify) {
                notify(
                    trade,
                    NotificationIds.getNewChatMessageId(trade.shortTradeId),
                    "mobile.openTradeNotifications.newMessage.title".i18n(trade.shortTradeId),
                    "mobile.openTradeNotifications.newMessage.message".i18n(trade.peersUserName),
                    true,
                )
            }
        }
    }

    private fun getUnignoredMessageCount(chatMessages: Set<BisqEasyOpenTradeMessage>): Int {
        val ignoredIds = getIgnoredProfileIds()
        return chatMessages
            .filter {
                it.chatMessageType == ChatMessageTypeEnum.TEXT && !it.isMyMessage && it.senderUserProfileId !in ignoredIds
            }.size
    }

    /**
     * Handle trade state notifications for both initial states and state changes
     */
    internal suspend fun handleTradeStateNotification(
        trade: TradeItemPresentationModel,
        state: BisqEasyTradeStateEnum,
    ) {
        log.d { "handleTradeStateNotification - trade: ${trade.shortTradeId}, state: $state" }

        // Send notifications for important intermediate states
        when (state) {
            // Payment related states
            BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION -> {
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isBuyer) {
                        // User is buyer -> they confirmed sending payment
                        "mobile.openTradeNotifications.youSentFiat.title" to "mobile.openTradeNotifications.youSentFiat.message"
                    } else {
                        // User is seller -> peer (buyer) confirmed sending payment
                        "mobile.openTradeNotifications.peerSentFiat.title" to "mobile.openTradeNotifications.peerSentFiat.message"
                    }

                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }

            BisqEasyTradeStateEnum.SELLER_RECEIVED_FIAT_SENT_CONFIRMATION -> {
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isSeller) {
                        // User is seller -> they received confirmation that buyer sent payment
                        "mobile.openTradeNotifications.youReceivedFiatConfirmation.title" to "mobile.openTradeNotifications.youReceivedFiatConfirmation.message"
                    } else {
                        // User is buyer -> seller received their payment confirmation (from buyer's perspective, they sent it)
                        "mobile.openTradeNotifications.youSentFiat.title" to "mobile.openTradeNotifications.youSentFiat.message"
                    }

                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }

            BisqEasyTradeStateEnum.BUYER_RECEIVED_SELLERS_FIAT_RECEIPT_CONFIRMATION,
            BisqEasyTradeStateEnum.SELLER_CONFIRMED_FIAT_RECEIPT,
            -> {
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isBuyer) {
                        // User is buyer -> peer (seller) confirmed receiving the payment
                        "mobile.openTradeNotifications.peerReceivedFiat.title" to "mobile.openTradeNotifications.peerReceivedFiat.message"
                    } else {
                        // User is seller -> they confirmed receiving payment
                        "mobile.openTradeNotifications.youReceivedFiat.title" to "mobile.openTradeNotifications.youReceivedFiat.message"
                    }

                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }

            BisqEasyTradeStateEnum.SELLER_SENT_BTC_SENT_CONFIRMATION -> {
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isSeller) {
                        // User is seller -> they confirmed sending Bitcoin
                        "mobile.openTradeNotifications.youSentBtc.title" to "mobile.openTradeNotifications.youSentBtc.message"
                    } else {
                        // User is buyer -> peer (seller) confirmed sending Bitcoin
                        "mobile.openTradeNotifications.peerSentBtc.title" to "mobile.openTradeNotifications.peerSentBtc.message"
                    }

                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }

            BisqEasyTradeStateEnum.BUYER_RECEIVED_BTC_SENT_CONFIRMATION -> {
                val (titleKey, messageKey) =
                    if (trade.bisqEasyTradeModel.isBuyer) {
                        // User is buyer -> they received confirmation that seller sent Bitcoin
                        "mobile.openTradeNotifications.youReceivedBtc.title" to "mobile.openTradeNotifications.youReceivedBtc.message"
                    } else {
                        // User is seller -> buyer received their Bitcoin confirmation (from seller's perspective, they sent it)
                        "mobile.openTradeNotifications.youSentBtc.title" to "mobile.openTradeNotifications.youSentBtc.message"
                    }

                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    titleKey.i18n(trade.shortTradeId),
                    messageKey.i18n(trade.peersUserName),
                )
            }

            // Early trade states that might be missed - offer taking notifications
            // Only notify the maker — the taker already knows since they initiated the action
            BisqEasyTradeStateEnum.TAKER_SENT_TAKE_OFFER_REQUEST -> {
                if (trade.bisqEasyTradeModel.isMaker) {
                    notify(
                        trade,
                        NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                        "mobile.openTradeNotifications.offerTaken.title".i18n(trade.shortTradeId),
                        "mobile.openTradeNotifications.offerTaken.message".i18n(trade.peersUserName),
                    )
                }
            }

            // Maker states - when someone takes the user's offer (user is maker)
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            -> {
                notify(
                    trade,
                    NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                    "mobile.openTradeNotifications.offerTaken.title".i18n(trade.shortTradeId),
                    "mobile.openTradeNotifications.offerTaken.message".i18n(trade.peersUserName),
                )
            }

            // States where payment account info is exchanged
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS_,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            -> {
                val wasAdded = withTrackingLock { notifiedPaymentInfo.add(trade.shortTradeId) }
                if (wasAdded) {
                    // Determine if user sent or received payment info based on trade role
                    val (titleKey, messageKey) =
                        if (trade.bisqEasyTradeModel.isSeller) {
                            // User is seller -> they sent payment info
                            "mobile.openTradeNotifications.paymentInfoSent.title" to "mobile.openTradeNotifications.paymentInfoSent.message"
                        } else {
                            // User is buyer -> they received payment info
                            "mobile.openTradeNotifications.paymentInfoReceived.title" to "mobile.openTradeNotifications.paymentInfoReceived.message"
                        }

                    notify(
                        trade,
                        NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                        titleKey.i18n(trade.shortTradeId),
                        messageKey.i18n(trade.peersUserName),
                    )
                }
            }

            else -> {
                if (state.isFinalState) {
                    val translatedState = translatedI18N(state)
                    notify(
                        trade,
                        NotificationIds.getTradeStateUpdatedId(trade.shortTradeId),
                        "mobile.openTradeNotifications.tradeCompleted.title".i18n(trade.shortTradeId),
                        "mobile.openTradeNotifications.tradeCompleted.message".i18n(
                            trade.peersUserName,
                            translatedState,
                        ),
                    )
                }
            }
        }
    }

    private fun translatedI18N(state: BisqEasyTradeStateEnum): String =
        when (state) {
            BisqEasyTradeStateEnum.BTC_CONFIRMED -> "mobile.tradeState.completed".i18n()
            BisqEasyTradeStateEnum.REJECTED -> "mobile.tradeState.rejected".i18n()
            BisqEasyTradeStateEnum.PEER_REJECTED -> "mobile.tradeState.peerRejected".i18n()
            BisqEasyTradeStateEnum.CANCELLED -> "mobile.tradeState.cancelled".i18n()
            BisqEasyTradeStateEnum.PEER_CANCELLED -> "mobile.tradeState.peerCancelled".i18n()
            BisqEasyTradeStateEnum.FAILED -> "mobile.tradeState.failed".i18n()
            BisqEasyTradeStateEnum.FAILED_AT_PEER -> "mobile.tradeState.failedAtPeer".i18n()
            else -> state.toString() // Fallback to raw state if no translation available
        }.replaceFirstChar { it.titlecase() }

    private fun notify(
        trade: TradeItemPresentationModel,
        id: String,
        title: String,
        body: String,
        isChatNotif: Boolean = false,
    ) {
        notificationController.notify {
            this.id = id
            this.title = title
            this.body = body
            android {
                channelId =
                    if (isChatNotif) {
                        NotificationChannels.USER_MESSAGES
                    } else {
                        NotificationChannels.TRADE_UPDATES
                    }
                // Every notification this service raises interpolates `trade.peersUserName` into its
                // body, the trade updates as much as the chat copy, so neither may be shown in full.
                // The default already redacts, so these two lines are not what makes that safe — they
                // only buy better copy than "something arrived" on the lock screen.
                if (isChatNotif) {
                    category = AndroidNotificationCategory.CATEGORY_MESSAGE
                    lockScreen = NotificationRedactions.chatMessage()
                } else {
                    category = AndroidNotificationCategory.CATEGORY_PROGRESS
                    lockScreen = NotificationRedactions.tradeUpdate()
                }
                pressAction =
                    if (isChatNotif) {
                        NotificationPressAction.Route(NavRoute.TradeChat(trade.tradeId))
                    } else {
                        NotificationPressAction.Route(NavRoute.OpenTrade(trade.tradeId))
                    }
                group = trade.shortTradeId
            }
            ios {
                categoryId =
                    if (isChatNotif) {
                        NotificationRedactions.CHAT_MESSAGE_CATEGORY
                    } else {
                        NotificationRedactions.TRADE_UPDATE_CATEGORY
                    }
                pressAction =
                    if (isChatNotif) {
                        NotificationPressAction.Route(NavRoute.TradeChat(trade.tradeId))
                    } else {
                        NotificationPressAction.Route(NavRoute.OpenTrade(trade.tradeId))
                    }
            }
        }
    }
}
