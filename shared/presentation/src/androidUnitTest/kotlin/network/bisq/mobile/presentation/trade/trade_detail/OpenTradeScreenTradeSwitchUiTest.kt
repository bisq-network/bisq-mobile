package network.bisq.mobile.presentation.trade.trade_detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithText
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import network.bisq.mobile.data.model.TradeCancelReasonMap
import network.bisq.mobile.data.replicated.contract.RoleEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.service.mediation.MediationServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.repository.TradeCancelReasonRepository
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.domain.utils.TimeUtils
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.test_utils.FakeTradesServiceFacade
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.components.molecules.ITopBarPresenter
import network.bisq.mobile.presentation.common.ui.components.molecules.PreviewTopBarPresenter
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aUiState
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4UiState
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeStatesProvider
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aUiState
import network.bisq.mobile.test.fixtures.testCommunityHubService
import network.bisq.mobile.test.mocks.SettingsRepositoryMock
import network.bisq.mobile.test.presentation.compose.PresentationKoinComposeTestBase
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The trade screen handed another trade id while it stays composed, which a singleTop navigation to
 * another trade used to do: nothing from the first trade may survive into the second. These render the
 * whole screen with its real presenters, switch the id from trade A to trade B, and check what the screen
 * then shows and acts on.
 *
 * Both trades are buyer trades the header offers to cancel, so the close-type re-check cannot tell them
 * apart, and they sit on different steps (A on 2b, B on 3a), so the step the flow shows says which trade
 * it follows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenTradeScreenTradeSwitchUiTest : PresentationKoinComposeTestBase() {
    private val harnessA = buyerTrade(TRADE_A, BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION)
    private val tradeA = harnessA.trade
    private val tradeB = buyerTrade(TRADE_B, BisqEasyTradeStateEnum.BUYER_RECEIVED_SELLERS_FIAT_RECEIPT_CONFIRMATION).trade
    private val tradesServiceFacade = RecordingTradesServiceFacade(listOf(tradeA, tradeB))

    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val userProfileServiceFacade: UserProfileServiceFacade = mockk(relaxed = true)

    private lateinit var openTradePresenter: OpenTradePresenter
    private lateinit var headerPresenter: TradeDetailsHeaderPresenter

    override fun onKoinReady() {
        // The open trade's out-of-sync re-check ticks forever, which would keep waitForIdle from ever
        // settling; one tick is all the screen needs.
        mockkObject(TimeUtils)
        every { TimeUtils.tickerFlow(any()) } returns flowOf(Unit)
        every { mainPresenter.isSmallScreen } returns MutableStateFlow(false)
        every { userProfileServiceFacade.ignoredProfileIds } returns MutableStateFlow(emptySet())
    }

    override fun onTearDown() {
        unmockkObject(TimeUtils)
        super.onTearDown()
    }

    override fun additionalModules(): List<Module> =
        listOf(
            module {
                single<ITopBarPresenter> { PreviewTopBarPresenter() }
                // Factories taking the route's trade id, as in production: a screen rebuilt for another trade
                // gets new presenters, and these fields follow the latest one.
                factory { params ->
                    val tradeId: String = params.get()
                    OpenTradePresenter(
                        mainPresenter,
                        mockk<TradeReadStateRepository>(relaxed = true),
                        tradesServiceFacade,
                        userProfileServiceFacade,
                        testCommunityHubService(enabled = setOf(CommunitySegment.DISCUSSIONS)),
                        headerPresenter(tradeId),
                        TradeFlowPresenter(mainPresenter, tradesServiceFacade, tradeId, tradeStatesProvider(tradeId)),
                        interruptedTradePresenter(tradeId),
                    ).also { openTradePresenter = it }
                }
            },
        )

    @Test
    fun `a cancel dialog opened on trade A is gone once the screen switches to trade B`() {
        val cancelWarning = "bisqEasy.openTrades.cancelTrade.warning.buyer".i18n("bisqEasy.openTrades.cancelTrade.warning.part2".i18n())
        var routeTradeId by mutableStateOf(TRADE_A)
        setTestContent { OpenTradeScreen(routeTradeId) }
        assertEquals(
            TRADE_A,
            openTradePresenter.uiState.value.trade
                ?.tradeId,
        )

        // The user opens the cancel dialog on trade A.
        headerPresenter.onAction(TradeDetailsHeaderUiAction.OpenInterruptionConfirmationDialog)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(cancelWarning).assertExists()

        // The screen switches to trade B while the dialog is open.
        routeTradeId = TRADE_B
        composeTestRule.waitForIdle()
        assertEquals(
            TRADE_B,
            openTradePresenter.uiState.value.trade
                ?.tradeId,
        )

        // The dialog was trade A's: it cannot be confirmed against trade B, and nothing was sent.
        composeTestRule.onNodeWithText(cancelWarning).assertDoesNotExist()
        assertEquals(emptyList(), tradesServiceFacade.cancelledTradeIds)
    }

    @Test
    fun `after the screen switches from trade A to trade B the trade flow shows trade B's step`() {
        var routeTradeId by mutableStateOf(TRADE_A)
        setTestContent { OpenTradeScreen(routeTradeId) }
        assertEquals(TradeFlowPresenter.TradePhaseState.BUYER_STATE2B, openTradePresenter.tradeFlowPresenter.uiState.value.phase)

        routeTradeId = TRADE_B
        composeTestRule.waitForIdle()

        assertEquals(
            TRADE_B,
            openTradePresenter.uiState.value.trade
                ?.tradeId,
        )
        assertEquals(
            TradeFlowPresenter.TradePhaseState.BUYER_STATE3A,
            openTradePresenter.tradeFlowPresenter.uiState.value.phase,
            "the trade flow still follows trade A while the screen shows trade B",
        )
    }

    /**
     * The node drops a trade from the open trades as soon as it ends, before the screen swaps the steps for
     * the interrupted pane, so the pane must not depend on finding the trade there.
     */
    @Test
    fun `a trade cancelled by the peer while on screen explains it after leaving the open trades`() {
        setTestContent { OpenTradeScreen(TRADE_A) }
        composeTestRule.waitForIdle()

        // The buyer took the offer, so an interruption by the maker is the peer's.
        harnessA.interruptTradeInitiatorFlow.value = RoleEnum.MAKER
        tradesServiceFacade.openTradeItems.value = listOf(tradeB)
        harnessA.tradeStateFlow.value = BisqEasyTradeStateEnum.PEER_CANCELLED
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("action.close".i18n()).assertExists()
        composeTestRule.onNodeWithText("bisqEasy.openTrades.cancelled.peer".i18n()).assertExists()
    }

    /**
     * The presenters are built before the open trades arrive, and the trade ends and leaves them again before
     * the header and the flow are on screen. Composition pauses in the background, so that gap can be long.
     */
    @Test
    fun `a trade that completes between resolving and showing still shows its header and completed step`() {
        tradesServiceFacade.openTradeItems.value = emptyList()
        tradesServiceFacade.openTradesSynced.value = false
        setTestContent { OpenTradeScreen(TRADE_A) }
        composeTestRule.waitForIdle()

        // The trade resolves while no frame is drawn, so the header and the flow are not on screen yet.
        composeTestRule.mainClock.autoAdvance = false
        tradesServiceFacade.openTradeItems.value = listOf(tradeA)
        testDispatcher.scheduler.runCurrent()
        assertNotNull(openTradePresenter.uiState.value.trade)
        assertNull(headerPresenter.uiState.value.trade)

        harnessA.tradeStateFlow.value = BisqEasyTradeStateEnum.BTC_CONFIRMED
        tradesServiceFacade.openTradeItems.value = emptyList()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        assertEquals(TradeFlowPresenter.TradePhaseState.BUYER_STATE4, openTradePresenter.tradeFlowPresenter.uiState.value.phase)
        assertNotNull(headerPresenter.uiState.value.trade)
    }

    /**
     * A presenter registers with the app-wide main presenter when it is built, and only its release takes it
     * off again. Most parts of the trade screen never show in a visit, so the screen has to release them.
     */
    @Test
    fun `closing the screen leaves no presenter registered, including the ones that never showed`() {
        val registered = trackRegisteredPresenters()
        var isOpen by mutableStateOf(true)
        setTestContent { if (isOpen) OpenTradeScreen(TRADE_A) }
        composeTestRule.waitForIdle()
        assertTrue(openTradePresenter.interruptedTradePresenter in registered)

        isOpen = false
        composeTestRule.waitForIdle()

        assertEquals(emptyList(), registered.map { it::class.simpleName })
    }

    @Test
    fun `a step failing to release does not keep the screen's own presenter registered`() {
        val registered = trackRegisteredPresenters()
        var isOpen by mutableStateOf(true)
        setTestContent { if (isOpen) OpenTradeScreen(TRADE_A) }
        composeTestRule.waitForIdle()
        val step = openTradePresenter.tradeFlowPresenter.tradeStatesProvider.sellerState1Presenter
        every { step.onViewUnattaching() } throws IllegalStateException("release failed")

        isOpen = false
        composeTestRule.waitForIdle()

        assertFalse(openTradePresenter in registered)
    }

    /** The presenters currently registered with the main presenter, kept up to date. */
    private fun trackRegisteredPresenters(): List<BasePresenter> {
        val registered = mutableListOf<BasePresenter>()
        every { mainPresenter["registerChild"](any<BasePresenter>()) } answers { registered.add(firstArg()) }
        every { mainPresenter["unregisterChild"](any<BasePresenter>()) } answers { registered.remove(firstArg<BasePresenter>()) }
        return registered
    }

    private fun headerPresenter(tradeId: String) =
        TradeDetailsHeaderPresenter(
            mainPresenter,
            tradesServiceFacade,
            mockk<MediationServiceFacade>(relaxed = true),
            userProfileServiceFacade,
            SettingsRepositoryMock(),
            tradeId,
        ).also { headerPresenter = it }

    private fun interruptedTradePresenter(tradeId: String) =
        InterruptedTradePresenter(
            mainPresenter,
            tradesServiceFacade,
            mockk<MediationServiceFacade>(relaxed = true),
            mockk<TradeReadStateRepository>(relaxed = true),
            mockk<TradeCancelReasonRepository>(relaxed = true) { every { data } returns flowOf(TradeCancelReasonMap()) },
            tradeId,
        )

    /**
     * Step presenters are stubs, except the display-only ones bound to the route's trade: these tests are about which trade the screen and its flow are bound to,
     * not what a step renders.
     */
    private fun tradeStatesProvider(tradeId: String): TradeStatesProvider {
        val buyerState2b = TradeWaitingStepPresenter(mainPresenter, tradesServiceFacade, tradeId)
        val buyerState3a = TradeWaitingStepPresenter(mainPresenter, tradesServiceFacade, tradeId)
        val buyerState1a = mockk<BuyerState1aPresenter>(relaxed = true)
        every { buyerState1a.uiState } returns MutableStateFlow(BuyerState1aUiState())
        val sellerState3a = mockk<SellerState3aPresenter>(relaxed = true)
        every { sellerState3a.uiState } returns MutableStateFlow(SellerState3aUiState(showInvalidAddressDialog = false, isLightning = true))
        val state4 = mockk<State4Presenter>(relaxed = true)
        every { state4.uiState } returns MutableStateFlow(State4UiState())

        return TradeStatesProvider(
            sellerState1Presenter = mockk(relaxed = true),
            sellerState2aPresenter = mockk(relaxed = true),
            sellerState2bPresenter = mockk(relaxed = true),
            sellerState3aPresenter = sellerState3a,
            sellerStateMainChain3bPresenter = mockk(relaxed = true),
            sellerStateLightning3bPresenter = mockk(relaxed = true),
            state4Presenter = state4,
            buyerState1aPresenter = buyerState1a,
            buyerState2aPresenter = mockk(relaxed = true),
            buyerState2bPresenter = buyerState2b,
            buyerState3aPresenter = buyerState3a,
            buyerStateMainChain3bPresenter = mockk(relaxed = true),
            buyerStateLightning3bPresenter = mockk(relaxed = true),
        )
    }

    private class RecordingTradesServiceFacade(
        trades: List<TradeItemPresentationModel>,
    ) : FakeTradesServiceFacade() {
        override val openTradeItems: MutableStateFlow<List<TradeItemPresentationModel>> = MutableStateFlow(trades)
        override val openTradesSynced: MutableStateFlow<Boolean> = MutableStateFlow(true)

        val cancelledTradeIds = mutableListOf<String>()

        override suspend fun cancelTrade(
            tradeId: String,
            reason: AnalyticsEvent.Trade.InterruptReason,
        ): Result<Unit> {
            cancelledTradeIds += tradeId
            return Result.success(Unit)
        }
    }

    private companion object {
        const val TRADE_A = "trade-A"
        const val TRADE_B = "trade-B"

        fun buyerTrade(
            tradeId: String,
            state: BisqEasyTradeStateEnum,
        ): TradeDetailsHeaderTestHarness {
            val harness = createTradeDetailsHeaderTestHarness(isSeller = false)
            harness.tradeStateFlow.value = state
            val trade = harness.trade
            every { trade.tradeId } returns tradeId
            every { trade.shortTradeId } returns tradeId
            return harness
        }
    }
}
