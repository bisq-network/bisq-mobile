package network.bisq.mobile.test.fixtures

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.domain.service.community.CommunitySegment

/**
 * A real [CommunityHubService] — the service is cheap, so tests exercise it rather than mock it.
 *
 * @param enabled the live segments; defaults to none so a test names the segments it is about.
 * @param liveSegments pass a `MutableStateFlow` to move the live segments mid-test.
 */
fun testCommunityHubService(
    enabled: Set<CommunitySegment> = emptySet(),
    liveSegments: StateFlow<Set<CommunitySegment>> = MutableStateFlow(enabled),
): CommunityHubService = CommunityHubService(liveSegments = liveSegments)
