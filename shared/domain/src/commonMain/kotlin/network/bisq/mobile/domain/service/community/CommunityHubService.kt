package network.bisq.mobile.domain.service.community

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for which Community hub segments are live, and for the hub's
 * aggregate unread count.
 *
 * Every segment ships in every build and every node the app connects to serves them, so all
 * segments are live. A segment that later depends on a recent backend feature filters
 * [liveSegments] on [network.bisq.mobile.domain.service.capabilities.BackendCapabilitiesService]
 * here, failing closed, so the hub, the More menu and the badge agree on it.
 */
class CommunityHubService(
    // Test seam only: production constructs this with the default (all segments); tests narrow it
    // to isolate one segment's behaviour, or move it to exercise a segment coming and going.
    val liveSegments: StateFlow<Set<CommunitySegment>> = MutableStateFlow(CommunitySegment.entries.toSet()),
) {
    private val _unreadCount = MutableStateFlow(0)

    /**
     * The GLOBAL community unread count shown by the hub's entry-point badge: the sum of
     * [segmentUnreadCounts]. The Support channel is deliberately and permanently excluded:
     * Support is not a segment, and the aggregate stays a strict Discussions+Messages sum.
     * A single aggregate number is ambiguous about WHICH source needs attention — accepted by
     * design; the hub's per-segment tab pills and per-conversation rows resolve it one tap in
     * (the convention mainstream messengers use for their outermost badge).
     *
     * Fed by [CommunityUnreadCountAggregator], which is the single writer.
     */
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    private val _segmentUnreadCounts = MutableStateFlow<Map<CommunitySegment, Int>>(emptyMap())

    /**
     * Per-segment unread counts for the hub's tab pills — the "where" to [unreadCount]'s
     * "whether". A segment that is not live is ABSENT, not zero, so the tab row never reserves
     * badge space for a tab it does not render.
     */
    val segmentUnreadCounts: StateFlow<Map<CommunitySegment, Int>> = _segmentUnreadCounts.asStateFlow()

    /**
     * The single write seam for both flows: the aggregate is derived here from the per-segment
     * map, so the entry badge and the tab pills can never disagree. Per-segment values clamp at
     * zero; the sum clamps at Int.MAX_VALUE rather than wrapping.
     */
    fun setUnreadCounts(counts: Map<CommunitySegment, Int>) {
        val clamped = counts.mapValues { (_, count) -> count.coerceAtLeast(0) }
        _segmentUnreadCounts.value = clamped
        _unreadCount.value =
            clamped.values
                .sumOf { it.toLong() }
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
    }
}
