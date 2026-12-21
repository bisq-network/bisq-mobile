package network.bisq.mobile.presentation.trade.trade_detail.states.common

import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE1A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE1B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE2A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE2B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE3A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE4
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE_LIGHTNING3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE_MAIN_CHAIN3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.INIT
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE1
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE2A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE2B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE3A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE4
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE_LIGHTNING3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE_MAIN_CHAIN3B
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_a.BuyerState2aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateMainChain3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b.SellerState2bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateMainChain3bPresenter

/**
 * A group class to join all related trade states presenters. The waiting steps (seller 2a, buyer 2b and 3a)
 * share one presenter class but each has its own instance: buyer 2b hands over to 3a in one frame, and an
 * instance detached and re-attached that fast would start its collector on the scope its own asynchronous
 * dispose then cancels.
 */
class TradeStatesProvider(
    val sellerState1Presenter: SellerState1Presenter,
    val sellerState2aPresenter: TradeWaitingStepPresenter,
    val sellerState2bPresenter: SellerState2bPresenter,
    val sellerState3aPresenter: SellerState3aPresenter,
    val sellerStateMainChain3bPresenter: SellerStateMainChain3bPresenter,
    val sellerStateLightning3bPresenter: SellerStateLightning3bPresenter,
    /** The completed trade, for both roles. */
    val state4Presenter: State4Presenter,
    val buyerState1aPresenter: BuyerState1aPresenter,
    val buyerState2aPresenter: BuyerState2aPresenter,
    val buyerState2bPresenter: TradeWaitingStepPresenter,
    val buyerState3aPresenter: TradeWaitingStepPresenter,
    val buyerStateMainChain3bPresenter: BuyerStateMainChain3bPresenter,
    val buyerStateLightning3bPresenter: BuyerStateLightning3bPresenter,
) {
    /**
     * @return the presenter corresponding to the given phase
     * @throws IllegalArgumentException if no presenter is available for the given phase
     */
    fun presenterForPhase(phase: TradeFlowPresenter.TradePhaseState): BasePresenter =
        (
            when (phase) {
                INIT, SELLER_STATE1 -> sellerState1Presenter
                SELLER_STATE2A -> sellerState2aPresenter
                SELLER_STATE2B -> sellerState2bPresenter
                SELLER_STATE3A -> sellerState3aPresenter
                SELLER_STATE_MAIN_CHAIN3B -> sellerStateMainChain3bPresenter
                SELLER_STATE_LIGHTNING3B -> sellerStateLightning3bPresenter
                SELLER_STATE4 -> state4Presenter
                BUYER_STATE1A -> buyerState1aPresenter
                BUYER_STATE1B -> buyerState1aPresenter // not used
                BUYER_STATE2A -> buyerState2aPresenter
                BUYER_STATE2B -> buyerState2bPresenter
                BUYER_STATE3A -> buyerState3aPresenter
                BUYER_STATE_MAIN_CHAIN3B -> buyerStateMainChain3bPresenter
                BUYER_STATE_LIGHTNING3B -> buyerStateLightning3bPresenter
                BUYER_STATE4 -> state4Presenter
            }
        )

    /**
     * Releases every step once the trade screen closes. All of them are built with the screen but only the
     * steps the trade reached were ever shown, and a presenter stays registered until it is released.
     * Releasing a shown step again is harmless.
     */
    fun releaseAll() {
        TradeFlowPresenter.TradePhaseState.entries
            .map(::presenterForPhase)
            .distinct()
            .forEach { it.onViewUnattaching() }
    }
}
