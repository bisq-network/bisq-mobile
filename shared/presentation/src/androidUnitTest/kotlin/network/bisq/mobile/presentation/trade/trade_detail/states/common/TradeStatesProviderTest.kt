package network.bisq.mobile.presentation.trade.trade_detail.states.common

import io.mockk.mockk
import io.mockk.verify
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState
import kotlin.test.Test
import kotlin.test.assertSame

class TradeStatesProviderTest {
    private val sellerState2aPresenter = mockk<TradeWaitingStepPresenter>(relaxed = true)
    private val buyerState2bPresenter = mockk<TradeWaitingStepPresenter>(relaxed = true)
    private val buyerState3aPresenter = mockk<TradeWaitingStepPresenter>(relaxed = true)
    private val state4Presenter = mockk<State4Presenter>(relaxed = true)

    private val provider =
        TradeStatesProvider(
            sellerState1Presenter = mockk(relaxed = true),
            sellerState2aPresenter = sellerState2aPresenter,
            sellerState2bPresenter = mockk(relaxed = true),
            sellerState3aPresenter = mockk(relaxed = true),
            sellerStateMainChain3bPresenter = mockk(relaxed = true),
            sellerStateLightning3bPresenter = mockk(relaxed = true),
            state4Presenter = state4Presenter,
            buyerState1aPresenter = mockk(relaxed = true),
            buyerState2aPresenter = mockk(relaxed = true),
            buyerState2bPresenter = buyerState2bPresenter,
            buyerState3aPresenter = buyerState3aPresenter,
            buyerStateMainChain3bPresenter = mockk(relaxed = true),
            buyerStateLightning3bPresenter = mockk(relaxed = true),
        )

    /**
     * Each waiting step has its own instance. Buyer 2b hands over to 3a in one frame, and a presenter detached
     * and re-attached that fast would start its collector on the scope its own asynchronous dispose then cancels.
     */
    @Test
    fun `each waiting step is served by its own waiting step presenter`() {
        assertSame(sellerState2aPresenter, provider.presenterForPhase(TradePhaseState.SELLER_STATE2A))
        assertSame(buyerState2bPresenter, provider.presenterForPhase(TradePhaseState.BUYER_STATE2B))
        assertSame(buyerState3aPresenter, provider.presenterForPhase(TradePhaseState.BUYER_STATE3A))
    }

    @Test
    fun `releasing all releases every step once`() {
        provider.releaseAll()

        with(provider) {
            listOf(
                sellerState1Presenter,
                sellerState2aPresenter,
                sellerState2bPresenter,
                sellerState3aPresenter,
                sellerStateMainChain3bPresenter,
                sellerStateLightning3bPresenter,
                state4Presenter,
                buyerState1aPresenter,
                buyerState2aPresenter,
                buyerState2bPresenter,
                buyerState3aPresenter,
                buyerStateMainChain3bPresenter,
                buyerStateLightning3bPresenter,
            )
        }.forEach { step -> verify(exactly = 1) { step.onViewUnattaching() } }
    }

    @Test
    fun `both completed phases are served by the one state 4 presenter`() {
        assertSame(state4Presenter, provider.presenterForPhase(TradePhaseState.SELLER_STATE4))
        assertSame(state4Presenter, provider.presenterForPhase(TradePhaseState.BUYER_STATE4))
    }
}
