package network.bisq.mobile.client.common.domain.service.chat.trade

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.Json
import network.bisq.mobile.client.common.domain.websocket.WebSocketClientService
import network.bisq.mobile.client.common.test_utils.ClientKoinIntegrationTestBase
import network.bisq.mobile.data.model.Settings
import network.bisq.mobile.data.model.TradeReadStateMap
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannel
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeMessage
import network.bisq.mobile.data.replicated.chat.reactions.BisqEasyOpenTradeMessageReaction
import network.bisq.mobile.data.replicated.chat.reactions.ReactionEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.message_delivery.MessageDeliveryServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.repository.SettingsRepository
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.presentation.common.notification.NotificationController
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_chat.TradeChatPresenter
import network.bisq.mobile.presentation.trade.trade_chat.TradeChatUiAction
import network.bisq.mobile.test.coroutines.StandardTestDispatcherProvider
import org.junit.Test
import kotlin.test.assertEquals

/**
 * The trade chat screen shows the trade of its route, and what the user sends or reacts with there has to
 * reach that trade's peer, whatever else moved the shared trade selection meanwhile. A take-offer that
 * completes while its review screen is still composed under the chat (the enter transition of a chat
 * notification tap) selects the new trade after the chat selected its own.
 *
 * Real presenter on the real Connect facade: the presenter knows which trade the screen shows, the facade
 * decides which channel a message goes to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClientTradeChatTradeSwitchTest : ClientKoinIntegrationTestBase() {
    private val tradeA = openTrade(TRADE_A)
    private val tradeC = openTrade(TRADE_C)
    private val openTradeItems = MutableStateFlow(listOf(tradeA, tradeC))
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(null)

    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)
    private val apiGateway: TradeChatMessagesApiGateway = mockk(relaxed = true)
    private val settingsRepository: SettingsRepository = mockk(relaxed = true)
    private val tradeReadStateRepository: TradeReadStateRepository = mockk(relaxed = true)

    private lateinit var presenter: TradeChatPresenter

    override fun onSetup() {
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
        coEvery { apiGateway.sendTextMessage(any(), any(), any()) } returns Result.success(Unit)
        coEvery { apiGateway.addChatMessageReaction(any(), any(), any()) } returns Result.success(Unit)
        coEvery { apiGateway.removeChatMessageReaction(any(), any(), any()) } returns Result.success(Unit)

        val chatFacade =
            ClientTradeChatMessagesServiceFacade(
                tradesServiceFacade,
                userProfileServiceFacade,
                apiGateway,
                Json { ignoreUnknownKeys = true },
                mockk<GlobalUiManager>(relaxed = true),
                mockk<WebSocketClientService>(relaxed = true),
                StandardTestDispatcherProvider(testDispatcher),
            )
        presenter =
            TradeChatPresenter(
                mainPresenter = mockk<MainPresenter>(relaxed = true),
                tradesServiceFacade = tradesServiceFacade,
                tradeChatMessagesServiceFacade = chatFacade,
                settingsRepository = settingsRepository,
                tradeReadStateRepository = tradeReadStateRepository,
                userProfileServiceFacade = userProfileServiceFacade,
                notificationController = mockk<NotificationController>(relaxed = true),
                messageDeliveryServiceFacade = mockk<MessageDeliveryServiceFacade>(relaxed = true),
            )
        presenter.onViewAttached()
    }

    override fun onTearDown() {
        try {
            presenter.onViewUnattaching()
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

            coVerify(exactly = 1) { apiGateway.sendTextMessage(channelId(TRADE_A), "hello", null) }
            coVerify(exactly = 0) { apiGateway.sendTextMessage(channelId(TRADE_C), any(), any()) }
        }

    @Test
    fun `a reaction added on trade A's chat reaches trade A after another trade is selected`() =
        runTest {
            openChatOnTradeAThenSelectTradeC()

            presenter.onAction(TradeChatUiAction.OnAddReaction(message(), ReactionEnum.THUMBS_UP))
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.addChatMessageReaction(channelId(TRADE_A), MESSAGE_ID, ReactionEnum.THUMBS_UP) }
            coVerify(exactly = 0) { apiGateway.addChatMessageReaction(channelId(TRADE_C), any(), any()) }
        }

    @Test
    fun `a reaction removed on trade A's chat is removed on trade A after another trade is selected`() =
        runTest {
            openChatOnTradeAThenSelectTradeC()
            val reaction = mockk<BisqEasyOpenTradeMessageReaction>(relaxed = true)

            presenter.onAction(TradeChatUiAction.OnRemoveReaction(message(), reaction))
            advanceUntilIdle()

            coVerify(exactly = 1) { apiGateway.removeChatMessageReaction(channelId(TRADE_A), MESSAGE_ID, reaction) }
            coVerify(exactly = 0) { apiGateway.removeChatMessageReaction(channelId(TRADE_C), any(), any()) }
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
