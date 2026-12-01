package network.bisq.mobile.node.common.domain.service.chat.trade

import bisq.chat.ChatService
import bisq.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannelService
import bisq.chat.reactions.Reaction
import bisq.common.observable.collection.ObservableSet
import bisq.network.SendMessageResult
import bisq.user.UserService
import bisq.user.identity.UserIdentity
import bisq.user.identity.UserIdentityService
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.model.Settings
import network.bisq.mobile.data.model.TradeReadStateMap
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannel
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeMessage
import network.bisq.mobile.data.replicated.chat.reactions.BisqEasyOpenTradeMessageReaction
import network.bisq.mobile.data.replicated.chat.reactions.ReactionEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.service.message_delivery.MessageDeliveryServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.repository.SettingsRepository
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.node.common.domain.service.AndroidApplicationService
import network.bisq.mobile.node.common.test_utils.NodeKoinIntegrationTestBase
import network.bisq.mobile.presentation.common.notification.NotificationController
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_chat.TradeChatPresenter
import network.bisq.mobile.presentation.trade.trade_chat.TradeChatUiAction
import org.junit.Test
import java.util.Optional
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import bisq.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannel as Bisq2BisqEasyOpenTradeChannel
import bisq.chat.bisq_easy.open_trades.BisqEasyOpenTradeMessage as Bisq2BisqEasyOpenTradeMessage

/**
 * The trade chat screen shows the trade of its route, and what the user sends or reacts with there has to
 * reach that trade's peer, whatever else moved the shared trade selection meanwhile. A take-offer that
 * completes while its review screen is still composed under the chat (the enter transition of a chat
 * notification tap) selects the new trade after the chat selected its own.
 *
 * Real presenter on the real embedded-node facade: the presenter knows which trade the screen shows, the
 * facade decides which Bisq 2 channel a message goes to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NodeTradeChatTradeSwitchTest : NodeKoinIntegrationTestBase() {
    private val bisq2MessageA = bisq2Message()
    private val bisq2MessageC = bisq2Message()
    private val bisq2ChannelA = bisq2Channel(bisq2MessageA)
    private val bisq2ChannelC = bisq2Channel(bisq2MessageC)

    private val openTradeItems = MutableStateFlow(listOf(openTrade(TRADE_A), openTrade(TRADE_C)))
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    private val channelService: BisqEasyOpenTradeChannelService = mockk(relaxed = true)
    private val userIdentityService: UserIdentityService = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)
    private val settingsRepository: SettingsRepository = mockk(relaxed = true)
    private val tradeReadStateRepository: TradeReadStateRepository = mockk(relaxed = true)

    private lateinit var presenter: TradeChatPresenter

    override fun onSetup() {
        // Production sends on Dispatchers.Default; route it onto the shared test dispatcher.
        mockkStatic(Dispatchers::class)
        every { Dispatchers.Default } returns testDispatcher

        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        every { tradesServiceFacade.openTradesSynced } returns MutableStateFlow(true)
        every { tradesServiceFacade.openTradesSyncFailed } returns MutableStateFlow(false)
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.selectOpenTrade(any()) } answers {
            selectedTrade.value = openTradeItems.value.find { it.tradeId == firstArg<String>() }
        }
        every { userProfileServiceFacade.userProfiles } returns MutableStateFlow(emptyList())
        every { userProfileServiceFacade.ignoredProfileIds } returns MutableStateFlow(emptySet())
        every { settingsRepository.data } returns MutableStateFlow(Settings())
        every { tradeReadStateRepository.data } returns MutableStateFlow(TradeReadStateMap())

        every { channelService.findChannel(channelId(TRADE_A)) } returns Optional.of(bisq2ChannelA)
        every { channelService.findChannel(channelId(TRADE_C)) } returns Optional.of(bisq2ChannelC)
        every { channelService.sendTextMessage(any(), any(), any()) } returns
            CompletableFuture.completedFuture(mockk<SendMessageResult>(relaxed = true))
        // The reaction being removed is this user's own.
        every { userIdentityService.findUserIdentity(any()) } returns Optional.of(mockk<UserIdentity>(relaxed = true))

        val chatService = mockk<ChatService>()
        every { chatService.bisqEasyOpenTradeChannelService } returns channelService
        val userService = mockk<UserService>(relaxed = true)
        every { userService.userIdentityService } returns userIdentityService
        val applicationService = mockk<AndroidApplicationService>(relaxed = true)
        every { applicationService.chatService } returns chatService
        every { applicationService.userService } returns userService
        val provider = AndroidApplicationService.Provider()
        provider.applicationService = applicationService

        val messageDeliveryServiceFacade = mockk<MessageDeliveryServiceFacade>(relaxed = true)
        val chatFacade = NodeTradeChatMessagesServiceFacade(provider, tradesServiceFacade, messageDeliveryServiceFacade)
        presenter =
            TradeChatPresenter(
                mainPresenter = mockk<MainPresenter>(relaxed = true),
                tradesServiceFacade = tradesServiceFacade,
                tradeChatMessagesServiceFacade = chatFacade,
                settingsRepository = settingsRepository,
                tradeReadStateRepository = tradeReadStateRepository,
                userProfileServiceFacade = userProfileServiceFacade,
                notificationController = mockk<NotificationController>(relaxed = true),
                messageDeliveryServiceFacade = messageDeliveryServiceFacade,
            )
        presenter.onViewAttached()
    }

    override fun onTearDown() {
        try {
            presenter.onViewUnattaching()
            unmockkStatic(Dispatchers::class)
        } finally {
            super.onTearDown()
        }
    }

    @Test
    fun `a message sent on trade A's chat reaches trade A after another trade is selected`() =
        runTest {
            openChatOnTradeAThenSelectTradeC()

            presenter.onAction(TradeChatUiAction.OnSendMessage("hello"))
            advanceUntilIdle()

            verify(exactly = 1) { channelService.sendTextMessage("hello", any(), bisq2ChannelA) }
            verify(exactly = 0) { channelService.sendTextMessage(any(), any(), bisq2ChannelC) }
        }

    @Test
    fun `a reaction added on trade A's chat reaches trade A after another trade is selected`() =
        runTest {
            openChatOnTradeAThenSelectTradeC()

            presenter.onAction(TradeChatUiAction.OnAddReaction(message(), ReactionEnum.THUMBS_UP))
            advanceUntilIdle()

            verify(exactly = 1) { channelService.sendTextMessageReaction(bisq2MessageA, bisq2ChannelA, Reaction.THUMBS_UP, false) }
            verify(exactly = 0) { channelService.sendTextMessageReaction(any(), bisq2ChannelC, any(), any()) }
        }

    @Test
    fun `a reaction removed on trade A's chat is removed on trade A after another trade is selected`() =
        runTest {
            openChatOnTradeAThenSelectTradeC()
            val reaction =
                mockk<BisqEasyOpenTradeMessageReaction>(relaxed = true) {
                    every { reactionId } returns ReactionEnum.THUMBS_UP.ordinal
                    every { senderUserProfile } returns createMockUserProfile("me")
                }

            presenter.onAction(TradeChatUiAction.OnRemoveReaction(message(), reaction))
            advanceUntilIdle()

            verify(exactly = 1) { channelService.sendTextMessageReaction(bisq2MessageA, bisq2ChannelA, Reaction.THUMBS_UP, true) }
            verify(exactly = 0) { channelService.sendTextMessageReaction(any(), bisq2ChannelC, any(), any()) }
        }

    /** The chat opens on trade A, then a completed take-offer selects its new trade C, as `TakeOfferCoordinator` does. */
    private fun TestScope.openChatOnTradeAThenSelectTradeC() {
        presenter.initialize(TRADE_A)
        advanceUntilIdle()
        assertEquals(
            TRADE_A,
            presenter.uiState.value.selectedTrade
                ?.tradeId,
        )

        tradesServiceFacade.selectOpenTrade(TRADE_C)
        advanceUntilIdle()
    }

    private fun message(): BisqEasyOpenTradeMessage = mockk(relaxed = true) { every { id } returns MESSAGE_ID }

    private companion object {
        const val TRADE_A = "trade-A"
        const val TRADE_C = "trade-C"
        const val MESSAGE_ID = "message-1"

        fun channelId(tradeId: String) = "channel-$tradeId"

        /** Both trades hold a message with the same id, so only the channel tells them apart. */
        fun bisq2Message(): Bisq2BisqEasyOpenTradeMessage = mockk(relaxed = true) { every { id } returns MESSAGE_ID }

        fun bisq2Channel(message: Bisq2BisqEasyOpenTradeMessage): Bisq2BisqEasyOpenTradeChannel {
            val messages = mockk<ObservableSet<Bisq2BisqEasyOpenTradeMessage>>()
            every { messages.iterator() } answers { mutableListOf(message).iterator() }
            return mockk(relaxed = true) { every { chatMessages } returns messages }
        }

        fun openTrade(tradeId: String): TradeItemPresentationModel {
            val channel =
                mockk<BisqEasyOpenTradeChannel>(relaxed = true) {
                    every { id } returns channelId(tradeId)
                    every { chatMessages } returns MutableStateFlow(emptySet())
                    every { traders } returns emptySet()
                    every { mediator } returns null
                }
            return mockk(relaxed = true) {
                every { this@mockk.tradeId } returns tradeId
                every { shortTradeId } returns tradeId
                every { bisqEasyOpenTradeChannelModel } returns channel
            }
        }
    }
}
