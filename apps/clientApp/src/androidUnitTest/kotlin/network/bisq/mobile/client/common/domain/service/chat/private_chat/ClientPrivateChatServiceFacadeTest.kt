package network.bisq.mobile.client.common.domain.service.chat.private_chat

import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.client.common.di.clientJson
import network.bisq.mobile.client.common.domain.websocket.api_proxy.WebSocketRestApiException
import network.bisq.mobile.client.common.domain.websocket.messages.WebSocketEvent
import network.bisq.mobile.client.common.domain.websocket.subscription.ModificationType
import network.bisq.mobile.client.common.domain.websocket.subscription.Topic
import network.bisq.mobile.client.common.domain.websocket.subscription.WebSocketEventObserver
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.data.replicated.chat.ChatChannelDomainEnum
import network.bisq.mobile.data.replicated.chat.ChatMessageTypeEnum
import network.bisq.mobile.data.replicated.chat.reactions.ReactionEnum
import network.bisq.mobile.data.replicated.chat.two_party.TwoPartyPrivateChatMessageReaction
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.service.bootstrap.ApplicationBootstrapFacade
import network.bisq.mobile.data.service.chat.private_chat.PrivateChatNotPermittedException
import network.bisq.mobile.data.service.chat.private_chat.PrivateChatSendRefusedException
import network.bisq.mobile.data.service.chat.private_chat.PrivateChatSendRejection
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ClientPrivateChatServiceFacadeTest : ClientKoinIntegrationTestBase() {
    private val apiGateway: PrivateChatApiGateway = mockk(relaxed = true)
    private val globalUiManager: GlobalUiManager = mockk(relaxed = true)
    private val json = clientJson

    private val channelsObserver = WebSocketEventObserver()
    private val messagesObserver = WebSocketEventObserver()
    private val reactionsObserver = WebSocketEventObserver()

    private val me: UserProfileVO = createMockUserProfile("me")
    private val peer: UserProfileVO = createMockUserProfile("peer")

    private var channelSequence = 0
    private var messageSequence = 0
    private var reactionSequence = 0

    private lateinit var facade: ClientPrivateChatServiceFacade

    override fun onSetup() {
        coEvery { apiGateway.subscribeChannels() } returns channelsObserver
        coEvery { apiGateway.subscribeMessages() } returns messagesObserver
        coEvery { apiGateway.subscribeReactions() } returns reactionsObserver
        facade = ClientPrivateChatServiceFacade(apiGateway, json, globalUiManager, testDispatcher)
    }

    /** Opening a conversation consumes on its own, so in demo it is skipped without telling the user off. */
    @Test
    fun `consuming notifications in demo mode is skipped without a snackbar`() =
        runTest {
            ApplicationBootstrapFacade.isDemo = true
            try {
                facade.consumeNotifications("channel-id")

                coVerify(exactly = 0) { apiGateway.consumeNotifications(any()) }
                verify(exactly = 0) { globalUiManager.showSnackbar(any(), any(), any(), any()) }
            } finally {
                ApplicationBootstrapFacade.isDemo = false
            }
        }

    /**
     * A pairing without `PRIVATE_CHAT_CHANNELS` still reaches this call. Presenters live in
     * `:shared:presentation` and cannot see the HTTP types, so the distinction has to be made here
     * or not at all.
     */
    @Test
    fun `a forbidden channel creation is reported as a withheld permission, not a generic failure`() =
        runTest {
            coEvery { apiGateway.findOrCreateChannel(any()) } returns
                Result.failure(WebSocketRestApiException(HttpStatusCode.Forbidden, "Forbidden"))

            val result = facade.findOrCreateChannel("peer-profile-id")

            assertTrue(result.exceptionOrNull() is PrivateChatNotPermittedException)
        }

    /** bisq2 builds its 404/400 bodies with the channel or profile id inside, and `handleError` logs `message`. */
    @Test
    fun `other failures keep the status but not the node's body`() =
        runTest {
            coEvery { apiGateway.findOrCreateChannel(any()) } returns
                Result.failure(WebSocketRestApiException(HttpStatusCode.NotFound, "No user profile found for profile ID peer-profile-id"))

            val exception = facade.findOrCreateChannel("peer-profile-id").exceptionOrNull()

            assertNotNull(exception)
            assertFalse(exception.message.orEmpty().contains("peer-profile-id"), "the node's body names the peer")
            assertTrue(exception.message.orEmpty().contains("404"))
            assertNull(exception.cause, "the original exception would carry the body into the log through the cause chain")
        }

    @Test
    fun `a channel payload becomes a channel model carrying its unread count`() =
        runTest {
            activateAndSettle()

            emitChannel(unreadCount = 3)
            advanceUntilIdle()

            val channel = facade.channels.value.single()
            assertEquals(CHANNEL_ID, channel.id)
            assertEquals("peer", channel.peer.userName)
            assertEquals(3L, channel.unreadCount.value)
        }

    @Test
    fun `a re-sent channel updates the existing model rather than replacing it`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 3)
            emitMessage(messageId = "message-1", text = "hi")
            advanceUntilIdle()
            val model = facade.channels.value.single()

            emitChannel(unreadCount = 0)
            advanceUntilIdle()

            assertTrue(model === facade.channels.value.single(), "the channel model must survive an unread-count update")
            assertEquals(0L, model.unreadCount.value)
            assertEquals(1, model.chatMessages.value.size)
        }

    @Test
    fun `messages and reactions merge into the channel regardless of arrival order`() =
        runTest {
            activateAndSettle()

            // Reaction first: it references a message the client has not seen yet.
            emitReaction(messageId = "message-1", reactionId = 1)
            emitMessage(messageId = "message-1", text = "hi")
            emitChannel(unreadCount = 1)
            advanceUntilIdle()

            val message =
                facade.channels.value
                    .single()
                    .chatMessages.value
                    .single()
            assertEquals("hi", message.text)
            assertEquals(listOf(1), message.chatReactions.value.map { it.reactionId })
        }

    @Test
    fun `a removed reaction arriving with a fresh id still removes the original`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 0)
            emitMessage(messageId = "message-1", text = "hi")
            emitReaction(messageId = "message-1", reactionId = 1, id = "reaction-1")
            advanceUntilIdle()

            emitReaction(messageId = "message-1", reactionId = 1, id = "reaction-2", isRemoved = true)
            advanceUntilIdle()

            val message =
                facade.channels.value
                    .single()
                    .chatMessages.value
                    .single()
            assertTrue(message.chatReactions.value.isEmpty())
        }

    @Test
    fun `a channel removed by the node is dropped instead of being re-added`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 0)
            advanceUntilIdle()

            emitChannel(unreadCount = 0, modificationType = ModificationType.REMOVED)
            advanceUntilIdle()

            assertTrue(facade.channels.value.isEmpty())
        }

    /**
     * REPLACE never comes from the node, which only sends ADDED/REMOVED on these topics. It is the
     * snapshot `WebSocketClientImpl` synthesises from the subscription response, and
     * `WebSocketClientService` re-applies the subscription on every reconnect — so this is what a
     * client sees after being offline while the peer list changed elsewhere.
     */
    @Test
    fun `a resubscribe snapshot drops a channel that was left while this client was offline`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 0)
            advanceUntilIdle()
            assertEquals(1, facade.channels.value.size)

            emitChannelSnapshot(emptyList())
            advanceUntilIdle()

            assertTrue(facade.channels.value.isEmpty(), "the snapshot is authoritative about absence")
        }

    @Test
    fun `a resubscribe snapshot keeps the channels it still lists`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 3)
            advanceUntilIdle()

            emitChannelSnapshot(listOf(CHANNEL_ID))
            advanceUntilIdle()

            assertEquals(
                CHANNEL_ID,
                facade.channels.value
                    .single()
                    .id,
            )
        }

    /** The node filters removed reactions out of the snapshot, so an absent one is a withdrawn one. */
    @Test
    fun `a resubscribe snapshot drops a reaction withdrawn while this client was offline`() =
        runTest {
            activateAndSettle()
            emitChannel(unreadCount = 0)
            emitMessage(messageId = "message-1", text = "hi")
            emitReaction(messageId = "message-1", reactionId = 1)
            advanceUntilIdle()
            assertEquals(1, singleMessageReactions().size)

            emitReactionSnapshot()
            advanceUntilIdle()

            assertTrue(singleMessageReactions().isEmpty())
        }

    /**
     * The contract in `PrivateChatServiceFacade` is that a pairing without the permission is refused
     * *every* call, not only channel creation — and a pairing that lost it still reaches this screen,
     * because the DMs keep arriving over the `PRIVATE_CHAT_*` topics, which no released bisq 2
     * authorises.
     * Opening an existing conversation therefore skips `findOrCreateChannel` entirely, so the first
     * send used to be the first 403 and it surfaced as a generic connection error.
     *
     * All six routes sit under `private-chat-channels`, which bisq 2 maps to `PRIVATE_CHAT_CHANNELS`
     * for every method (`RestPermissionMapping`), so one 403 stands for all of them.
     */
    @Test
    fun `a forbidden private-chat call is reported as a withheld permission, whichever call it is`() =
        runTest {
            val forbidden = { Result.failure<Unit>(WebSocketRestApiException(HttpStatusCode.Forbidden, "permission_not_granted")) }
            coEvery { apiGateway.sendTextMessage(any(), any(), any()) } answers { forbidden() }
            coEvery { apiGateway.addChatMessageReaction(any(), any(), any()) } answers { forbidden() }
            coEvery { apiGateway.leaveChannel(any()) } answers { forbidden() }

            val results =
                listOf(
                    "sendChatMessage" to facade.sendChatMessage(CHANNEL_ID, "hello", null),
                    "addChatMessageReaction" to facade.addChatMessageReaction(CHANNEL_ID, "m1", ReactionEnum.THUMBS_UP),
                    "leaveChannel" to facade.leaveChannel(CHANNEL_ID),
                )

            results.forEach { (name, result) ->
                assertTrue(
                    result.exceptionOrNull() is PrivateChatNotPermittedException,
                    "$name must translate the 403 like findOrCreateChannel does",
                )
            }
        }

    /**
     * A 409 is the node refusing the send outright for a banned profile, and its body names the
     * `SendRejection`. It reaches here as the raw body: `WebSocketApiClient` only unwraps an
     * `{"error": …}` envelope, and this is not one.
     */
    @Test
    fun `a refused send names which profile is banned, whichever call it is`() =
        runTest {
            val refused = {
                Result.failure<Unit>(
                    WebSocketRestApiException(
                        HttpStatusCode.Conflict,
                        """{"rejection":"PEER_BANNED","message":"The peer's user profile is banned."}""",
                    ),
                )
            }
            coEvery { apiGateway.sendTextMessage(any(), any(), any()) } answers { refused() }
            coEvery { apiGateway.addChatMessageReaction(any(), any(), any()) } answers { refused() }
            coEvery { apiGateway.removeChatMessageReaction(any(), any(), any()) } answers { refused() }
            activateAndSettle()
            emitChannel(unreadCount = 0)
            advanceUntilIdle()

            val results =
                listOf(
                    "sendChatMessage" to facade.sendChatMessage(CHANNEL_ID, "hello", null),
                    "addChatMessageReaction" to facade.addChatMessageReaction(CHANNEL_ID, "m1", ReactionEnum.THUMBS_UP),
                    "removeChatMessageReaction" to facade.removeChatMessageReaction(CHANNEL_ID, "m1", myReaction),
                )

            results.forEach { (name, result) ->
                val exception = result.exceptionOrNull()
                assertTrue(exception is PrivateChatSendRefusedException, "$name must translate the 409")
                assertEquals(PrivateChatSendRejection.PEER_BANNED, exception.rejection, name)
            }
        }

    @Test
    fun `a refused send reports my own ban apart from the peer's`() =
        runTest {
            coEvery { apiGateway.sendTextMessage(any(), any(), any()) } returns
                Result.failure(
                    WebSocketRestApiException(
                        HttpStatusCode.Conflict,
                        """{"rejection":"MY_PROFILE_BANNED","message":"Your user profile is banned."}""",
                    ),
                )

            val exception = facade.sendChatMessage(CHANNEL_ID, "hello", null).exceptionOrNull()

            assertEquals(PrivateChatSendRejection.MY_PROFILE_BANNED, (exception as PrivateChatSendRefusedException).rejection)
        }

    /**
     * A node that still answers the 409 with prose, or with a rejection this build does not know, is
     * still a refusal — just one whose reason is unknown. The prose is deliberately not matched.
     */
    @Test
    fun `a refusal without a known rejection code is still reported as a refusal`() =
        runTest {
            coEvery { apiGateway.sendTextMessage(any(), any(), any()) } returnsMany
                listOf(
                    Result.failure(WebSocketRestApiException(HttpStatusCode.Conflict, "The peer's user profile is banned.")),
                    Result.failure(WebSocketRestApiException(HttpStatusCode.Conflict, """{"rejection":"SOMETHING_NEW","message":"x"}""")),
                )

            repeat(2) {
                val exception = facade.sendChatMessage(CHANNEL_ID, "hello", null).exceptionOrNull()
                assertEquals(PrivateChatSendRejection.UNKNOWN, (exception as PrivateChatSendRefusedException).rejection)
            }
        }

    /**
     * The other direction, so the translation cannot widen into "any failure is a permission problem"
     * — and the node's body stays out of it: a 404 here names the channel, i.e. both participants.
     */
    @Test
    fun `other private-chat failures keep the status but not the node's body`() =
        runTest {
            coEvery { apiGateway.sendTextMessage(any(), any(), any()) } returns
                Result.failure(WebSocketRestApiException(HttpStatusCode.NotFound, "No channel found for channel ID $CHANNEL_ID"))

            val exception = facade.sendChatMessage(CHANNEL_ID, "hello", null).exceptionOrNull()

            assertNotNull(exception)
            assertFalse(exception is PrivateChatNotPermittedException || exception is PrivateChatSendRefusedException)
            assertFalse(exception.message.orEmpty().contains(CHANNEL_ID))
            assertTrue(exception.message.orEmpty().contains("404"))
        }

    private val myReaction =
        TwoPartyPrivateChatMessageReaction(
            id = "reaction-mine",
            senderUserProfile = me,
            receiverUserProfileId = "receiver-1",
            receiverNetworkId = me.networkId,
            chatChannelId = CHANNEL_ID,
            chatChannelDomain = ChatChannelDomainEnum.DISCUSSION,
            chatMessageId = "m1",
            reactionId = ReactionEnum.THUMBS_UP.ordinal,
            date = 1234L,
            isRemoved = false,
        )

    private fun singleMessageReactions() =
        facade.channels.value
            .single()
            .chatMessages.value
            .single()
            .chatReactions.value

    private suspend fun emitChannelSnapshot(channelIds: List<String>) {
        val dtos =
            channelIds.map { channelId ->
                TwoPartyPrivateChatChannelDto(
                    id = channelId,
                    chatChannelDomain = ChatChannelDomainEnum.DISCUSSION,
                    peer = peer,
                    myUserProfile = me,
                    unreadCount = 0,
                )
            }
        channelsObserver.setEvent(
            WebSocketEvent(
                topic = Topic.PRIVATE_CHAT_CHANNELS,
                subscriberId = "channels",
                deferredPayload = json.encodeToString(dtos),
                modificationType = ModificationType.REPLACE,
                sequenceNumber = channelSequence++,
            ),
        )
    }

    private suspend fun emitReactionSnapshot() {
        reactionsObserver.setEvent(
            WebSocketEvent(
                topic = Topic.PRIVATE_CHAT_REACTIONS,
                subscriberId = "reactions",
                deferredPayload = json.encodeToString(emptyList<TwoPartyPrivateChatMessageReactionDto>()),
                modificationType = ModificationType.REPLACE,
                sequenceNumber = reactionSequence++,
            ),
        )
    }

    private suspend fun TestScope.activateAndSettle() {
        facade.activate()
        advanceUntilIdle()
    }

    private suspend fun emitChannel(
        unreadCount: Long,
        modificationType: ModificationType = ModificationType.ADDED,
    ) {
        val dto =
            TwoPartyPrivateChatChannelDto(
                id = CHANNEL_ID,
                chatChannelDomain = ChatChannelDomainEnum.DISCUSSION,
                peer = peer,
                myUserProfile = me,
                unreadCount = unreadCount,
            )
        channelsObserver.setEvent(
            WebSocketEvent(
                topic = Topic.PRIVATE_CHAT_CHANNELS,
                subscriberId = "channels",
                deferredPayload = json.encodeToString(listOf(dto)),
                modificationType = modificationType,
                sequenceNumber = channelSequence++,
            ),
        )
    }

    private suspend fun emitMessage(
        messageId: String,
        text: String,
    ) {
        val dto =
            TwoPartyPrivateChatMessageDto(
                messageId = messageId,
                channelId = CHANNEL_ID,
                senderUserProfile = peer,
                receiverUserProfileId = "receiver-1",
                receiverNetworkId = me.networkId,
                text = text,
                citation = null,
                date = 1234L,
                chatMessageType = ChatMessageTypeEnum.TEXT,
                chatMessageReactions = emptySet(),
                citationAuthorUserProfile = null,
            )
        messagesObserver.setEvent(
            WebSocketEvent(
                topic = Topic.PRIVATE_CHAT_MESSAGES,
                subscriberId = "messages",
                deferredPayload = json.encodeToString(listOf(dto)),
                modificationType = ModificationType.ADDED,
                sequenceNumber = messageSequence++,
            ),
        )
    }

    private suspend fun emitReaction(
        messageId: String,
        reactionId: Int,
        id: String = "reaction-$reactionId",
        isRemoved: Boolean = false,
    ) {
        val dto =
            TwoPartyPrivateChatMessageReactionDto(
                id = id,
                senderUserProfile = peer,
                receiverUserProfileId = "receiver-1",
                receiverNetworkId = me.networkId,
                chatChannelId = CHANNEL_ID,
                chatChannelDomain = ChatChannelDomainEnum.DISCUSSION,
                chatMessageId = messageId,
                reactionId = reactionId,
                date = 1234L,
                isRemoved = isRemoved,
            )
        reactionsObserver.setEvent(
            WebSocketEvent(
                topic = Topic.PRIVATE_CHAT_REACTIONS,
                subscriberId = "reactions",
                deferredPayload = json.encodeToString(listOf(dto)),
                modificationType = if (isRemoved) ModificationType.REMOVED else ModificationType.ADDED,
                sequenceNumber = reactionSequence++,
            ),
        )
    }

    private companion object {
        const val CHANNEL_ID = "discussion.a-b"
    }
}
