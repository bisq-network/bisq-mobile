package network.bisq.mobile.domain.service.community

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import network.bisq.mobile.data.model.CommunityNotificationLevel
import network.bisq.mobile.data.model.Settings
import network.bisq.mobile.data.replicated.chat.ChatChannelDomainEnum
import network.bisq.mobile.data.replicated.chat.Citation
import network.bisq.mobile.data.replicated.chat.common.CommonPublicChatChannel
import network.bisq.mobile.data.replicated.chat.common.createMockCommonPublicChatMessage
import network.bisq.mobile.data.replicated.chat.reactions.CommonPublicChatMessageReaction
import network.bisq.mobile.data.replicated.chat.reactions.ReactionEnum
import network.bisq.mobile.data.replicated.chat.two_party.TwoPartyPrivateChatChannel
import network.bisq.mobile.data.replicated.chat.two_party.TwoPartyPrivateChatMessageReaction
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.service.chat.private_chat.PrivateChatServiceFacade
import network.bisq.mobile.data.service.chat.public_chat.PublicChatServiceFacade
import network.bisq.mobile.test.mocks.SettingsRepositoryMock
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Two rules are load-bearing rather than defensive. The facade really does serve Support, and #1746
 * requires the aggregate to exclude it; and the hub's entry icon appears whenever *any* segment is
 * live, so without the liveness gate a build shipping only Contacts would badge the icon for a
 * segment the user cannot open.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityUnreadCountAggregatorTest {
    @Test
    fun `the discussions unread count reaches the hub`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub = startAggregator(listOf(discussion))

            discussion.setUnreadCount(7)

            assertEquals(7, hub.unreadCount.value)
        }

    @Test
    fun `the support unread count does not`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val support = channel(ChatChannelDomainEnum.SUPPORT)
            val hub = startAggregator(listOf(discussion, support))

            support.setUnreadCount(4)

            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `nothing is published while discussions is not live`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub = startAggregator(listOf(discussion), liveSegments = setOf(CommunitySegment.CONTACTS))

            discussion.setUnreadCount(7)

            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `a later count change is republished`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub = startAggregator(listOf(discussion))

            discussion.setUnreadCount(7)
            discussion.setUnreadCount(2)

            assertEquals(2, hub.unreadCount.value)
        }

    /** `ChatChannel.unreadCount` is a Long and `setUnreadCount` takes an Int; `toInt()` alone wraps negative. */
    @Test
    fun `a count above the Int range clamps instead of wrapping`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub = startAggregator(listOf(discussion))

            discussion.setUnreadCount(Int.MAX_VALUE.toLong() + 1)

            assertEquals(Int.MAX_VALUE, hub.unreadCount.value)
        }

    /**
     * The other direction, which the hub's own `coerceAtLeast(0)` cannot catch: a Long that far
     * below the Int range narrows back to a *positive* Int, so it arrives already past that clamp
     * and badges a false maximum.
     */
    @Test
    fun `a count below the Int range clamps instead of wrapping`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub = startAggregator(listOf(discussion))

            discussion.setUnreadCount(Int.MIN_VALUE.toLong() - 1)

            assertEquals(0, hub.unreadCount.value)
        }

    /**
     * `activateServiceFacades()` is not a once-per-process call — a Tor bootstrap retry deactivates
     * and activates the same singleton — so a second `start()` must not add a second collector.
     */
    @Test
    fun `starting twice collects once`() =
        runTest {
            val facade = FakePublicChatServiceFacade(listOf(channel(ChatChannelDomainEnum.DISCUSSION)))
            val aggregator = aggregator(hubService(), facade)

            aggregator.start()
            aggregator.start()

            assertEquals(1, facade.channels.subscriptionCount.value)
        }

    @Test
    fun `stopping releases the collector and clears the badge`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val facade = FakePublicChatServiceFacade(listOf(discussion))
            val hub = hubService()
            val aggregator = aggregator(hub, facade)
            aggregator.start()
            discussion.setUnreadCount(7)

            aggregator.stop()

            assertEquals(0, facade.channels.subscriptionCount.value)
            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `starting again after a stop republishes`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val facade = FakePublicChatServiceFacade(listOf(discussion))
            val hub = hubService()
            val aggregator = aggregator(hub, facade)
            aggregator.start()
            aggregator.stop()

            aggregator.start()
            discussion.setUnreadCount(3)

            assertEquals(3, hub.unreadCount.value)
        }

    @Test
    fun `the private chats unread count reaches the hub when messages is live`() =
        runTest {
            val dm = privateChannel("discussion.a-b")
            val hub =
                startAggregator(
                    emptyList(),
                    privateChannels = listOf(dm),
                    liveSegments = setOf(CommunitySegment.MESSAGES),
                )

            dm.setUnreadCount(5)

            assertEquals(5, hub.unreadCount.value)
        }

    @Test
    fun `the private chats unread count is withheld while messages is not live`() =
        runTest {
            val dm = privateChannel("discussion.a-b")
            val hub =
                startAggregator(
                    emptyList(),
                    privateChannels = listOf(dm),
                    liveSegments = setOf(CommunitySegment.DISCUSSIONS),
                )

            dm.setUnreadCount(5)

            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `per-segment counts reach the hub individually alongside the sum`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val dm = privateChannel("discussion.a-b")
            val hub =
                startAggregator(
                    listOf(discussion),
                    privateChannels = listOf(dm),
                    liveSegments = setOf(CommunitySegment.DISCUSSIONS, CommunitySegment.MESSAGES),
                )

            discussion.setUnreadCount(7)
            dm.setUnreadCount(5)

            assertEquals(
                mapOf(CommunitySegment.DISCUSSIONS to 7, CommunitySegment.MESSAGES to 5),
                hub.segmentUnreadCounts.value,
            )
        }

    /**
     * Absent vs zero is the load-bearing distinction: a GATED segment is absent (its tab does not
     * render, so it must not badge anything), while a LIVE segment with nothing unread is present
     * as zero (its tab renders, the zero just hides the pill).
     */
    @Test
    fun `a gated segment is absent from the map while a live one reports zero`() =
        runTest {
            val dm = privateChannel("discussion.a-b")
            val hub =
                startAggregator(
                    emptyList(),
                    privateChannels = listOf(dm),
                    liveSegments = setOf(CommunitySegment.DISCUSSIONS),
                )

            dm.setUnreadCount(5)

            assertEquals(mapOf(CommunitySegment.DISCUSSIONS to 0), hub.segmentUnreadCounts.value)
            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `stopping clears the per-segment counts with the badge`() =
        runTest {
            val dm = privateChannel("discussion.a-b")
            val facade = FakePublicChatServiceFacade(emptyList())
            val privateFacade = FakePrivateChatServiceFacade(listOf(dm))
            val hub = hubService(setOf(CommunitySegment.MESSAGES))
            val aggregator = aggregator(hub, facade, privateFacade)
            aggregator.start()
            dm.setUnreadCount(5)

            aggregator.stop()

            assertEquals(emptyMap(), hub.segmentUnreadCounts.value)
            assertEquals(0, hub.unreadCount.value)
        }

    @Test
    fun `discussions and messages sum into one badge`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val dm = privateChannel("discussion.a-b")
            val hub =
                startAggregator(
                    listOf(discussion),
                    privateChannels = listOf(dm),
                    liveSegments = setOf(CommunitySegment.DISCUSSIONS, CommunitySegment.MESSAGES),
                )

            discussion.setUnreadCount(7)
            dm.setUnreadCount(5)

            assertEquals(12, hub.unreadCount.value)
        }

    /** User reproduced it in the field: mentions-only set, a plain Discussions message still badged the hub. */
    @Test
    fun `mentions level badges only the unread messages about me`() =
        runTest {
            val me = createMockUserProfile("Alice")
            val peer = createMockUserProfile("Bob")
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            discussion.addChatMessage(peerMessage("m1", "plain talk", date = 1, peer = peer, me = me))
            discussion.addChatMessage(peerMessage("m2", "hey @${me.userName}", date = 2, peer = peer, me = me))
            val hub =
                startAggregator(
                    listOf(discussion),
                    settingsRepository = SettingsRepositoryMock(Settings(communityNotificationLevel = CommunityNotificationLevel.MENTIONS_AND_REPLIES)),
                    ownProfiles = listOf(me),
                )

            discussion.setUnreadCount(2)

            assertEquals(1, hub.unreadCount.value)
        }

    @Test
    fun `off level keeps discussions out of the badge entirely`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub =
                startAggregator(
                    listOf(discussion),
                    settingsRepository = SettingsRepositoryMock(Settings(communityNotificationLevel = CommunityNotificationLevel.OFF)),
                )

            discussion.setUnreadCount(3)

            assertEquals(0, hub.unreadCount.value)
        }

    /** The preference is live for the badge like it is for notifications — no restart needed. */
    @Test
    fun `raising the level to all mid session republishes the full count`() =
        runTest {
            val me = createMockUserProfile("Alice")
            val peer = createMockUserProfile("Bob")
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            discussion.addChatMessage(peerMessage("m1", "plain talk", date = 1, peer = peer, me = me))
            val settingsRepository = SettingsRepositoryMock(Settings(communityNotificationLevel = CommunityNotificationLevel.MENTIONS_AND_REPLIES))
            val hub = startAggregator(listOf(discussion), settingsRepository = settingsRepository, ownProfiles = listOf(me))
            discussion.setUnreadCount(1)
            assertEquals(0, hub.unreadCount.value)

            settingsRepository.setNotificationLevel(ChatChannelDomainEnum.DISCUSSION, CommunityNotificationLevel.ALL)

            assertEquals(1, hub.unreadCount.value)
        }

    @Test
    fun `the discussions level governs the badge instead of the legacy level`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val hub =
                startAggregator(
                    listOf(discussion),
                    settingsRepository =
                        SettingsRepositoryMock(
                            Settings(
                                communityNotificationLevel = CommunityNotificationLevel.OFF,
                                discussionsNotificationLevel = CommunityNotificationLevel.ALL,
                            ),
                        ),
                )

            discussion.setUnreadCount(3)

            assertEquals(3, hub.unreadCount.value)
        }

    @Test
    fun `discussions off keeps it out of the badge even with support on all`() =
        runTest {
            val discussion = channel(ChatChannelDomainEnum.DISCUSSION)
            val support = channel(ChatChannelDomainEnum.SUPPORT)
            val hub =
                startAggregator(
                    listOf(discussion, support),
                    settingsRepository =
                        SettingsRepositoryMock(
                            Settings(
                                discussionsNotificationLevel = CommunityNotificationLevel.OFF,
                                supportNotificationLevel = CommunityNotificationLevel.ALL,
                            ),
                        ),
                )

            discussion.setUnreadCount(3)
            support.setUnreadCount(2)

            assertEquals(0, hub.unreadCount.value)
        }

    private fun peerMessage(
        id: String,
        text: String,
        date: Long,
        peer: UserProfileVO,
        me: UserProfileVO,
    ) = createMockCommonPublicChatMessage(
        id = id,
        text = text,
        date = date,
        senderUserProfile = peer,
        myUserProfile = me,
    )

    private fun channel(domain: ChatChannelDomainEnum) =
        CommonPublicChatChannel(
            id = "${domain.name.lowercase()}.channel",
            chatChannelDomain = domain,
            channelTitle = "title",
        )

    private fun privateChannel(id: String) =
        TwoPartyPrivateChatChannel(
            id = id,
            chatChannelDomain = ChatChannelDomainEnum.DISCUSSION,
            peer = createMockUserProfile("Alice"),
            myUserProfile = createMockUserProfile("Bob"),
        )

    private fun TestScope.startAggregator(
        channels: List<CommonPublicChatChannel>,
        privateChannels: List<TwoPartyPrivateChatChannel> = emptyList(),
        liveSegments: Set<CommunitySegment> = setOf(CommunitySegment.DISCUSSIONS),
        settingsRepository: SettingsRepositoryMock = SettingsRepositoryMock(),
        ownProfiles: List<UserProfileVO> = emptyList(),
    ): CommunityHubService {
        val hub = hubService(liveSegments)
        aggregator(
            hub,
            FakePublicChatServiceFacade(channels),
            FakePrivateChatServiceFacade(privateChannels),
            settingsRepository,
            ownProfiles,
        ).start()
        return hub
    }

    private fun TestScope.hubService(liveSegments: Set<CommunitySegment> = setOf(CommunitySegment.DISCUSSIONS)) = CommunityHubService(MutableStateFlow(liveSegments))

    private fun TestScope.aggregator(
        hub: CommunityHubService,
        facade: PublicChatServiceFacade,
        privateFacade: PrivateChatServiceFacade = FakePrivateChatServiceFacade(emptyList()),
        settingsRepository: SettingsRepositoryMock = SettingsRepositoryMock(),
        ownProfiles: List<UserProfileVO> = emptyList(),
    ) = CommunityUnreadCountAggregator(
        publicChatServiceFacade = facade,
        privateChatServiceFacade = privateFacade,
        communityHubService = hub,
        settingsRepository = settingsRepository,
        ownProfiles = MutableStateFlow(ownProfiles),
        dispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    /** Only [channels] is read; the mutations exist because the interface has them. */
    private class FakePublicChatServiceFacade(
        channels: List<CommonPublicChatChannel>,
    ) : PublicChatServiceFacade {
        /** Mutable so a test can read `subscriptionCount`, which is how a stacked collector shows up. */
        override val channels: MutableStateFlow<List<CommonPublicChatChannel>> = MutableStateFlow(channels)

        override suspend fun sendChatMessage(
            channelId: String,
            text: String,
            citation: Citation?,
        ) = Result.success(Unit)

        override suspend fun editChatMessage(
            channelId: String,
            messageId: String,
            text: String,
        ) = Result.success(Unit)

        override suspend fun deleteChatMessage(
            channelId: String,
            messageId: String,
        ) = Result.success(Unit)

        override suspend fun addChatMessageReaction(
            channelId: String,
            messageId: String,
            reactionEnum: ReactionEnum,
        ) = Result.success(Unit)

        override suspend fun removeChatMessageReaction(
            channelId: String,
            messageId: String,
            reaction: CommonPublicChatMessageReaction,
        ) = Result.success(Unit)

        override suspend fun consumeNotifications(channelId: String) = Unit
    }

    /** Only [channels] is read; the mutations exist because the interface has them. */
    private class FakePrivateChatServiceFacade(
        channels: List<TwoPartyPrivateChatChannel>,
    ) : PrivateChatServiceFacade {
        override val channels: MutableStateFlow<List<TwoPartyPrivateChatChannel>> = MutableStateFlow(channels)

        override suspend fun findOrCreateChannel(peerProfileId: String) = Result.success("discussion.a-b")

        override suspend fun sendChatMessage(
            channelId: String,
            text: String,
            citation: Citation?,
        ) = Result.success(Unit)

        override suspend fun addChatMessageReaction(
            channelId: String,
            messageId: String,
            reactionEnum: ReactionEnum,
        ) = Result.success(Unit)

        override suspend fun removeChatMessageReaction(
            channelId: String,
            messageId: String,
            reaction: TwoPartyPrivateChatMessageReaction,
        ) = Result.success(true)

        override suspend fun leaveChannel(channelId: String) = Result.success(Unit)

        override suspend fun consumeNotifications(channelId: String) = Unit
    }
}
