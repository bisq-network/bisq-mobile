package network.bisq.mobile.data.service.chat.private_chat

import kotlinx.coroutines.flow.StateFlow
import network.bisq.mobile.data.replicated.chat.Citation
import network.bisq.mobile.data.replicated.chat.reactions.ReactionEnum
import network.bisq.mobile.data.replicated.chat.two_party.TwoPartyPrivateChatChannel
import network.bisq.mobile.data.replicated.chat.two_party.TwoPartyPrivateChatMessageReaction
import network.bisq.mobile.data.service.LifeCycleAware

/**
 * Two-party private chat (DM) with an arbitrary peer, outside of a trade.
 *
 * Every operation is addressed by channel id, deliberately unlike
 * [network.bisq.mobile.data.service.chat.trade.TradeChatMessagesServiceFacade], which reads the
 * currently selected trade as ambient state. Ambient selection cannot serve a channel that is not
 * on screen, which notifications need.
 *
 * The pairing may withhold the private-chat permission. The calls below then fail with
 * [PrivateChatNotPermittedException].
 *
 * On every node released so far that permission covers the REST routes and nothing else. Bisq 2
 * authenticates a WebSocket at the handshake but does not authorise it — `SubscriptionService` has
 * no permission check and there is no WebSocket counterpart to `RestApiAuthorizationFilter` — so a
 * pairing without the permission is refused every call below and still receives the DMs themselves
 * over the `PRIVATE_CHAT_*` topics. Pre-existing and true of every topic, trade chat included.
 * bisq2#4961 (`Authorize WebSocket subscriptions without breaking existing pairings`) closes it by
 * requiring a permission per topic: against a node carrying that fix the subscription is refused
 * outright, so the DMs stop arriving instead of arriving unasked. Both behaviours have to be
 * assumed until it ships and the paired nodes catch up — the app cannot tell which node it has.
 *
 * Nothing this layer can close, and gating on the permission here would make it worse. The app does
 * not keep the granted set at all — `PairingCode.grantedPermissions` is decoded at pairing and never
 * persisted — and a stored copy would go stale the moment the node revoked one, while the node kept
 * delivering either way. The 403 is the authoritative signal, which is why every call below
 * translates it: a pairing that lost the permission still reaches the chat screen through the
 * topics, so hiding the entry point would trade that message for silent failures.
 */
interface PrivateChatServiceFacade : LifeCycleAware {
    val channels: StateFlow<List<TwoPartyPrivateChatChannel>>

    /**
     * Finds the existing channel with the peer or creates one, and returns its id. Creating is a
     * purely local operation in Bisq 2 — nothing is sent until the first message, so the peer learns
     * nothing from this call.
     */
    suspend fun findOrCreateChannel(peerProfileId: String): Result<String>

    /**
     * Sending, adding and removing a reaction fail with [PrivateChatSendRefusedException] when Bisq 2
     * refuses the send for a banned profile — nothing was stored, so a retry changes nothing.
     */
    suspend fun sendChatMessage(
        channelId: String,
        text: String,
        citation: Citation?,
    ): Result<Unit>

    suspend fun addChatMessageReaction(
        channelId: String,
        messageId: String,
        reactionEnum: ReactionEnum,
    ): Result<Unit>

    /** @return false when the reaction is not ours to remove. */
    suspend fun removeChatMessageReaction(
        channelId: String,
        messageId: String,
        reaction: TwoPartyPrivateChatMessageReaction,
    ): Result<Boolean>

    /**
     * Leaves and deletes the channel locally. One-sided and irreversible: the peer keeps their copy of
     * the conversation and sees a "left" system message. Bisq 2 sends that message only when the
     * channel has messages — an empty channel never reached the peer in the first place.
     */
    suspend fun leaveChannel(channelId: String): Result<Unit>

    /** Marks every message in the channel as read. Backed by Bisq 2's persisted notification store. */
    suspend fun consumeNotifications(channelId: String)
}
