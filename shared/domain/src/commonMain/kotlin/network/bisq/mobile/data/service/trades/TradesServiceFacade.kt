package network.bisq.mobile.data.service.trades

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import network.bisq.mobile.data.replicated.common.monetary.MonetaryVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.LifeCycleAware
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.core.pagination.PaginatedResponse
import network.bisq.mobile.domain.core.pagination.PaginationParams
import network.bisq.mobile.domain.model.trade.ClosedTradeListItem
import network.bisq.mobile.domain.model.trade.TradeOutcomeFilter
import network.bisq.mobile.domain.model.trade.TradeRoleFilter
import network.bisq.mobile.domain.model.trade.TradeSort

interface TradesServiceFacade : LifeCycleAware {
    val selectedTrade: StateFlow<TradeItemPresentationModel?>
    val openTradeItems: StateFlow<List<TradeItemPresentationModel>>

    /**
     * True once the open trades have been delivered at least once, so an [openTradeItems] that does not
     * hold a trade means the trade is gone rather than still on its way. Until then an empty list says
     * nothing, which is what [awaitOpenTrade] waits on.
     */
    val openTradesSynced: StateFlow<Boolean>

    /**
     * True while the open trades cannot be delivered at all: on the client, a TRADES subscribe that
     * failed, which is retried on the next reconnect or lifted by its snapshot arriving late.
     * [openTradesSynced] will not turn true until this clears, so a wait on it gives up instead and the
     * trade reads as absent. Never true on the node, whose trades come from its own store.
     */
    val openTradesSyncFailed: StateFlow<Boolean>

    /**
     * Change signal for closed trades. Increments whenever the server pushes a closed-trades update
     * or the local closed-trades collection mutates. Consumers should use this to trigger re-fetching
     * paginated closed-trade history.
     */
    val closedTradesChangeTick: StateFlow<Int>

    suspend fun takeOffer(
        bisqEasyOffer: BisqEasyOfferVO,
        takersBaseSideAmount: MonetaryVO,
        takersQuoteSideAmount: MonetaryVO,
        bitcoinPaymentMethod: String,
        fiatPaymentMethod: String,
        takeOfferStatus: MutableStateFlow<TakeOfferStatus?>,
        takeOfferErrorMessage: MutableStateFlow<String?>,
    ): Result<String>

    fun selectOpenTrade(tradeId: String)

    /**
     * Trade actions act on [tradeId], captured by the caller when the user initiated the action, never on
     * [selectedTrade]. A trade that is not open fails with [TradeNotFoundException] and nothing is sent.
     *
     * [reason] comes from the optional chips on the interrupt dialog — analytics only (#1711).
     */
    suspend fun rejectTrade(
        tradeId: String,
        reason: AnalyticsEvent.Trade.InterruptReason = AnalyticsEvent.Trade.InterruptReason.UNSPECIFIED,
    ): Result<Unit>

    /** [reason] comes from the optional chips on the interrupt dialog — analytics only (#1711). */
    suspend fun cancelTrade(
        tradeId: String,
        reason: AnalyticsEvent.Trade.InterruptReason = AnalyticsEvent.Trade.InterruptReason.UNSPECIFIED,
    ): Result<Unit>

    /** Cancels because the seller's account data is banned. Node cancels locally with no trade log message, as desktop does; on Connect the node API's cancel also sends its trade log message. On success the reason is saved on this device for the cancelled trade screen. */
    suspend fun cancelTradeForBannedAccountData(tradeId: String): Result<Unit>

    /** Whether [accountData] of [tradeId] matches the security manager's banned list. On Connect the node answers. */
    suspend fun isAccountDataBanned(
        tradeId: String,
        accountData: String,
    ): Boolean

    /** Unlike the other actions, Node also closes a finished trade, which has already left its open trades. */
    suspend fun closeTrade(tradeId: String): Result<Unit>

    suspend fun sellerSendsPaymentAccount(
        tradeId: String,
        paymentAccountData: String,
    ): Result<Unit>

    suspend fun buyerSendBitcoinPaymentData(
        tradeId: String,
        bitcoinPaymentData: String,
    ): Result<Unit>

    suspend fun sellerConfirmFiatReceipt(tradeId: String): Result<Unit>

    suspend fun buyerConfirmFiatSent(tradeId: String): Result<Unit>

    suspend fun sellerConfirmBtcSent(
        tradeId: String,
        paymentProof: String?,
    ): Result<Unit>

    suspend fun btcConfirmed(tradeId: String): Result<Unit>

    fun resetSelectedTradeToNull()

    suspend fun getClosedTradesPaginated(
        params: PaginationParams,
        search: String? = null,
        sortBy: TradeSort? = null,
        outcomeFilter: TradeOutcomeFilter = TradeOutcomeFilter.ALL,
        roleFilter: TradeRoleFilter = TradeRoleFilter.ALL,
    ): Result<PaginatedResponse<ClosedTradeListItem>>
}

/**
 * The open trade [tradeId], waiting while the open trades sync in. A deep link or a notification tap
 * opens a trade right after the app connects, when the list can still be arriving, so a plain snapshot
 * read reports a trade that does exist as missing. Returns null once the trades have synced without it,
 * which means genuinely absent, or once the sync has failed and is not coming; both are what the
 * callers' not-found dialog is for. The wait has no bound: the data layer knows when the trades have
 * arrived and when they are not going to, and a duration would only be wrong in one of the two
 * directions.
 *
 * Read-only: it never writes [TradesServiceFacade.selectedTrade], so screens resolving different trades
 * at once cannot disturb each other.
 */
suspend fun TradesServiceFacade.awaitOpenTrade(tradeId: String): TradeItemPresentationModel? =
    // Every flow replays its current value, so a trade already in the list resolves without waiting.
    combine(openTradeItems, openTradesSynced, openTradesSyncFailed) { items, synced, failed ->
        items.find { it.tradeId == tradeId } to (synced || failed)
    }.first { (found, settled) -> found != null || settled }
        .first

/**
 * The open trade [tradeId] as the open trades change: the trade while it is open, null while it is not,
 * including once it has closed. Changes to other trades do not emit, so a trade screen following its
 * route trade only reacts to its own.
 *
 * Read-only, like [awaitOpenTrade]: it never touches [TradesServiceFacade.selectedTrade]. It does not
 * wait for the open trades to sync either; resolve the trade with [awaitOpenTrade] first when an empty
 * list must not read as absent.
 */
fun TradesServiceFacade.observeOpenTrade(tradeId: String): Flow<TradeItemPresentationModel?> =
    openTradeItems
        .map { items -> items.find { it.tradeId == tradeId } }
        .distinctUntilChanged()

/**
 * [awaitOpenTrade], then selects the trade once it resolved. Selecting only at the end matters: two
 * screens waiting on different trades (a deep link and a chat notification) would otherwise overwrite
 * each other's selection on every emission, and the trade screens render that one global.
 */
suspend fun TradesServiceFacade.selectOpenTradeWhenSynced(tradeId: String): TradeItemPresentationModel? {
    val trade = awaitOpenTrade(tradeId) ?: return null
    selectOpenTrade(trade.tradeId)
    return trade
}

/**
 * Whether this user has ever traded with [profileId] — open trades first (in memory, free), then
 * the closed-trade history through [TradesServiceFacade.getClosedTradesPaginated], newest page
 * first, stopping at the first match.
 *
 * Degrades to false rather than failing: on Bisq Connect the closed-trades API is capability-gated,
 * so an old trusted node answers the paginated call with a failure — the caller's gate (the peer
 * profile also admits contacts) is designed to tolerate that under-report. The page cap
 * ([HAS_TRADED_WITH_MAX_PAGES] × the max page size, i.e. 5000 closed trades — far beyond any
 * realistic mobile history) bounds the scan; a peer beyond it reads as not-traded, which errs the
 * same harmless direction.
 */
suspend fun TradesServiceFacade.hasTradedWith(profileId: String): Boolean {
    // Wait for the TRADES snapshot (or its definitive failure) before reading, same as
    // [awaitOpenTrade]: on a cold start an empty list means "not arrived yet",
    // not "never traded", and a snapshot read here would under-report against both sources
    // at once when the closed-trades API is absent too.
    val openTrades =
        combine(openTradeItems, openTradesSynced, openTradesSyncFailed) { items, synced, failed ->
            items to (synced || failed)
        }.first { (_, settled) -> settled }.first
    if (openTrades.any { it.peersUserProfile.id == profileId }) return true
    var page = PaginationParams.DEFAULT_PAGE
    while (page <= HAS_TRADED_WITH_MAX_PAGES) {
        val response =
            getClosedTradesPaginated(PaginationParams(page, PaginationParams.MAX_PAGE_SIZE))
                .getOrNull() ?: return false
        if (response.items.any { it.peersUserProfile.id == profileId }) return true
        if (response.items.isEmpty() || page >= response.totalPages) return false
        page++
    }
    return false
}

private const val HAS_TRADED_WITH_MAX_PAGES = 50
