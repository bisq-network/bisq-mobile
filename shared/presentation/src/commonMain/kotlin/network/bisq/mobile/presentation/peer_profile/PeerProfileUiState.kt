package network.bisq.mobile.presentation.peer_profile

import network.bisq.mobile.data.replicated.common.currency.MarketVOExtensions.marketCodes
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.presentation.common.ui.components.molecules.trade_terms.TradeTermsUiState

/**
 * State of the peer profile screen (issue #545).
 *
 * Note on i18n: the reputation score is held here as a raw scalar, not as a pre-built `UiString`.
 * It is rendered through a key that takes an argument, and a `UiString` built in the presenter would
 * freeze that argument at load time and go stale when the user switches language in-app. The
 * composable resolves it with `i18nText(key, arg)`, which re-remembers on `LocalLanguageCode`.
 *
 * "Traded with you N times" from the design spec is intentionally absent: no backend exposes a
 * per-peer trade count (`TradesServiceFacade.getClosedTradesPaginated` has no peer filter), and
 * counting only the in-memory open trades would under-report. Tracked as a follow-up.
 */
data class PeerProfileUiState(
    /** Kept for the avatar renderer and the report dialog, both of which need the full VO. */
    val userProfile: UserProfileVO? = null,
    val displayName: String = "",
    val starRating: Double = 0.0,
    val reputationScore: Long = 0L,
    val isReputationUnknown: Boolean = false,
    val isIgnored: Boolean = false,
    /** Whether this peer is in My Contacts. Only meaningful while [showContactAction]. */
    val isContact: Boolean = false,
    /**
     * True until the contact list snapshot has arrived (`ContactsServiceFacade.isLoaded`), and
     * again while it is re-fetched after a re-pair. While true, [isContact] is a guess from an
     * empty list — the action button locks rather than invite an "Add" for a peer who may
     * already be a contact.
     */
    val isContactStateLoading: Boolean = true,
    /** The user's private annotations for this contact; null while the peer is not a contact. */
    val contactDetails: ContactDetailsUiState? = null,
    /**
     * The profile snapshot stored in the contact entry; null while the peer is not a contact. It is
     * what identifies the peer when the network lookup returns nothing or fails.
     */
    val contactProfile: UserProfileVO? = null,
    /** Removal of a contact is destructive (tag and notes are lost), so it is confirmed first. */
    val showRemoveContactDialog: Boolean = false,
    /** The peer's current profile trade terms; null when they have none. */
    val tradeTerms: TradeTermsUiState? = null,
    val showEditContactDetailsDialog: Boolean = false,
    /** Working copy while the edit dialog is open; committed atomically on Save. */
    val contactDraft: ContactDetailsUiState? = null,
    /** Contacts action rendered only while the hub's CONTACTS segment is live (feature-gated). */
    val showContactAction: Boolean = false,
    val isOwnProfile: Boolean = false,
    /**
     * False for own or ignored profiles, and on Bisq Connect when the paired node is too old to
     * advertise the private-chat capability. The button is then absent rather than disabled — a
     * permanently dead control reads worse than no control.
     */
    val canSendPrivateMessage: Boolean = false,
    val isOpeningPrivateChat: Boolean = false,
    val isLoading: Boolean = true,
    /**
     * The lookup completed and the network returned nothing. Not necessarily permanent: bisq2 drops a
     * profile its owner has not republished within its TTL (offline peer), and a node that is still
     * syncing has not received it yet. A retry is therefore offered, and for a contact, removal.
     */
    val isNotFound: Boolean = false,
    /**
     * The lookup itself failed. Kept separate from [isNotFound] because on the client flavour
     * `findUserProfile` is a round-trip to the trusted node, and a dropped connection must not be
     * reported to the user as "this peer does not exist".
     */
    val isLoadFailed: Boolean = false,
    val showIgnoreConfirmDialog: Boolean = false,
    val showReportDialog: Boolean = false,
    /**
     * Survives a failed report so reopening the dialog restores what the user typed, mirroring
     * `TradeChatPresenter.onReportUserError`. Null rather than empty on purpose: `ReportUserDialog`
     * only seeds its field for a non-null value, so null leaves an in-progress edit untouched if the
     * dialog recomposes.
     */
    val reportDraft: String? = null,
    /** True once any open or closed trade with this peer is found; drives the "Trade again" header. */
    val hasTradedBefore: Boolean = false,
    /** The peer's live offers, grouped per market, both levels ordered by most recent offer first. */
    val peerOffers: List<PeerOffersMarketGroupUiState> = emptyList(),
    /** Ids of the BUY offers my score cannot cover; their rows render muted with the reason. */
    val reputationGatedOfferIds: Set<String> = emptySet(),
    /**
     * True while the local offers view may still be incomplete — on Bisq Connect the all-markets
     * cache can lag over a cold Tor connection. The section then shows a syncing row rather than a
     * false "no offers".
     */
    val isPeerOffersSyncing: Boolean = false,
    /** Non-null shows the reputation-requirement dialog for a take attempt that cannot proceed. */
    val notEnoughReputation: NotEnoughReputationUiState? = null,
) {
    /**
     * Whether the lookup failure belongs to a saved contact, so the screen can still show who the
     * peer is (and, for [isNotFound], offer removal). Waits for the contact list snapshot: before
     * it arrives an absent entry does not mean "not a contact".
     */
    val showContactFallback: Boolean
        get() = showContactAction && !isContactStateLoading && isContact && contactProfile != null

    /**
     * The relationship gate for the "Trade again" section: only peers the user has actually traded
     * with, or added as a contact, get it — absent, not disabled, for everyone else, same
     * convention as [canSendPrivateMessage]. A gated peer WITHOUT live offers still gets the
     * section with an explicit "no active offers" state: the original hidden-when-empty design
     * read as breakage in field testing (a traded peer with no section looked like a missing
     * feature, not an empty list).
     */
    val showPeerOffersSection: Boolean
        get() = (hasTradedBefore || isContact) && !isOwnProfile && !isIgnored

    val peerOffersTotalCount: Int get() = peerOffers.sumOf { it.offers.size }

    /**
     * The capped inline view: the [PEER_OFFERS_PREVIEW_CAP] most recent offers across ALL markets,
     * re-grouped, so a many-offer peer cannot bury the action stack below the section. A market
     * only keeps its header when one of its offers survives the cap; the "View all" affordance
     * (shown when [peerOffersTotalCount] exceeds the cap) covers the rest. The full list lives on
     * the dedicated peer-offers screen.
     */
    val peerOffersPreview: List<PeerOffersMarketGroupUiState>
        get() =
            if (peerOffersTotalCount <= PEER_OFFERS_PREVIEW_CAP) {
                peerOffers
            } else {
                PeerOffersMarketGroupUiState.groupByMarket(
                    peerOffers
                        .flatMap { it.offers }
                        .sortedByDescending { it.bisqEasyOffer.date }
                        .take(PEER_OFFERS_PREVIEW_CAP),
                )
            }

    companion object {
        const val PEER_OFFERS_PREVIEW_CAP = 3
    }
}

/**
 * One market group in the "Trade again" section. Rows reuse [OfferItemPresentationModel] — it is
 * already the render model the offerbook consumes (formatted amounts, reputation-gate flag).
 */
data class PeerOffersMarketGroupUiState(
    val marketCodes: String,
    val offers: List<OfferItemPresentationModel>,
) {
    companion object {
        /**
         * The one grouping/ordering rule for peer offers — groups and the offers within them both
         * newest-first by offer date. Shared by the presenter, the capped preview, and the full
         * peer-offers screen so the three views can never drift.
         */
        fun groupByMarket(offers: List<OfferItemPresentationModel>): List<PeerOffersMarketGroupUiState> =
            offers
                .groupBy { it.bisqEasyOffer.market.marketCodes }
                .map { (codes, grouped) ->
                    PeerOffersMarketGroupUiState(codes, grouped.sortedByDescending { it.bisqEasyOffer.date })
                }.sortedByDescending { group ->
                    group.offers
                        .first()
                        .bisqEasyOffer.date
                }
    }
}

/** Copy for the reputation-requirement dialog, produced by the shared take-offer eligibility gate. */
data class NotEnoughReputationUiState(
    val headline: String,
    val message: String,
    val isSellerAsTakerWarning: Boolean,
)

/**
 * The user's own, device-local annotations about a contact (bisq2 core contract: tag <= 30
 * chars, notes <= 600 chars, trust score 0..1). The trust score is the user's PRIVATE rating,
 * deliberately distinct from the peer's network-wide reputation shown at the top of the screen.
 */
data class ContactDetailsUiState(
    val tag: String = "",
    val notes: String = "",
    val trustScore: Double = 0.0,
)
