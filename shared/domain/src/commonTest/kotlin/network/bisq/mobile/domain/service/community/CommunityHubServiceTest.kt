package network.bisq.mobile.domain.service.community

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pins segment liveness and the unread-count slot. */
class CommunityHubServiceTest {
    @Test
    fun `no enabled segments means nothing is live`() =
        runTest {
            val state = CommunityHubService(MutableStateFlow(emptySet()))
            assertEquals(emptySet(), state.liveSegments.value)
        }

    @Test
    fun `an enabled segment is live`() =
        runTest {
            val state = CommunityHubService(MutableStateFlow(setOf(CommunitySegment.DISCUSSIONS)))
            assertEquals(setOf(CommunitySegment.DISCUSSIONS), state.liveSegments.value)
        }

    @Test
    fun `multiple enabled segments are all live`() =
        runTest {
            val state = CommunityHubService(MutableStateFlow(setOf(CommunitySegment.DISCUSSIONS, CommunitySegment.MESSAGES)))
            assertEquals(setOf(CommunitySegment.DISCUSSIONS, CommunitySegment.MESSAGES), state.liveSegments.value)
        }

    @Test
    fun `per-segment counts drive the aggregate clamped and never negative`() =
        runTest {
            val state = CommunityHubService(MutableStateFlow(emptySet()))
            assertEquals(0, state.unreadCount.value)
            assertEquals(emptyMap(), state.segmentUnreadCounts.value)

            state.setUnreadCounts(mapOf(CommunitySegment.DISCUSSIONS to 7, CommunitySegment.MESSAGES to 5))
            assertEquals(12, state.unreadCount.value)
            assertEquals(7, state.segmentUnreadCounts.value[CommunitySegment.DISCUSSIONS])

            // A negative per-segment count clamps to zero rather than eating into the sum.
            state.setUnreadCounts(mapOf(CommunitySegment.DISCUSSIONS to -3, CommunitySegment.MESSAGES to 5))
            assertEquals(5, state.unreadCount.value)
            assertEquals(0, state.segmentUnreadCounts.value[CommunitySegment.DISCUSSIONS])

            state.setUnreadCounts(emptyMap())
            assertEquals(0, state.unreadCount.value)
        }

    /** Two segments each near Int.MAX must clamp the aggregate instead of wrapping negative. */
    @Test
    fun `the aggregate clamps instead of overflowing`() =
        runTest {
            val state = CommunityHubService(MutableStateFlow(emptySet()))
            state.setUnreadCounts(mapOf(CommunitySegment.DISCUSSIONS to Int.MAX_VALUE, CommunitySegment.MESSAGES to Int.MAX_VALUE))
            assertEquals(Int.MAX_VALUE, state.unreadCount.value)
        }

    @Test
    fun `production defaults make every segment live`() {
        assertEquals(CommunitySegment.entries.toSet(), CommunityHubService().liveSegments.value)
    }
}
