@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE1A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE1B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE3A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE4
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE_LIGHTNING3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.BUYER_STATE_MAIN_CHAIN3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE1
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE2A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE2B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE3A
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE4
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE_LIGHTNING3B
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter.TradePhaseState.SELLER_STATE_MAIN_CHAIN3B
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1a
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_b.BuyerState1b
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_a.BuyerState2a
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_a.BuyerState2aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_b.BuyerState2b
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_a.BuyerState3a
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateLightning3b
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateMainChain3b
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateMainChain3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_a.SellerState2a
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b.SellerState2b
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b.SellerState2bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3a
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateLightning3b
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateMainChain3b
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateMainChain3bPresenter

@Composable
fun TradeFlowPane(presenter: TradeFlowPresenter) {
    val uiState by presenter.uiState.collectAsState()
    RememberPresenterLifecycle(presenter)

    TradeFlowContent(
        uiState = uiState,
        state4Presenter = presenter.state4Presenter,
        presenterForPhase = presenter.presenterForPhase(uiState.phase),
    )
}

/**
 * Renders the stepper for [TradeFlowUiState.phase]. The phase presenters are composition plumbing
 * handed down by [TradeFlowPane]: [presenterForPhase] is the one belonging to the current phase.
 */
@Composable
fun TradeFlowContent(
    uiState: TradeFlowUiState,
    state4Presenter: State4Presenter,
    presenterForPhase: BasePresenter?,
) {
    val tradePhaseState = uiState.phase
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        when (tradePhaseState) {
            SELLER_STATE4, BUYER_STATE4 -> {
                State4(state4Presenter)
            }
            else -> {
                uiState.steps.forEachIndexed { index, step ->
                    val isActive = tradePhaseState.index == index
                    val isVisited = index < tradePhaseState.index
                    val isOpen = index > tradePhaseState.index
                    val isLastIndex = index == uiState.steps.size - 1
                    val titleColor = if (isOpen) BisqTheme.colors.mid_grey20 else BisqTheme.colors.white
                    val title = "bisqEasy.tradeState.phase${index + 1}".i18n().uppercase()
                    TradeFlowItem(
                        index = index,
                        isVisited = isVisited,
                        isActive = isActive,
                        isLastIndex = isLastIndex,
                    ) { modifier ->
                        Column(modifier = modifier) {
                            BisqText.BaseRegular(
                                text = title,
                                color = titleColor,
                            )

                            AnimatedVisibility(visible = isActive) {
                                when (step) {
                                    TradeFlowPresenter.TradeFlowStep.ACCOUNT_DETAILS -> {
                                        when (tradePhaseState) {
                                            SELLER_STATE1 -> SellerState1(presenterForPhase as SellerState1Presenter)
                                            BUYER_STATE1A -> BuyerState1a(presenterForPhase as BuyerState1aPresenter)
                                            BUYER_STATE1B -> BuyerState1b() // static screen
                                            else -> {
                                                // Raw INIT (and any unmapped phase) used to render a fully
                                                // blank step, leaving a stuck trade with no feedback at all.
                                                BisqText.SmallRegularGrey(
                                                    text = "mobile.bisqEasy.openTrades.waitingForTradeData".i18n(),
                                                )
                                            }
                                        }
                                    }

                                    TradeFlowPresenter.TradeFlowStep.FIAT_PAYMENT -> {
                                        when (tradePhaseState) {
                                            SELLER_STATE2A -> SellerState2a(presenterForPhase as TradeWaitingStepPresenter)
                                            SELLER_STATE2B -> SellerState2b(presenterForPhase as SellerState2bPresenter)
                                            TradeFlowPresenter.TradePhaseState.BUYER_STATE2A ->
                                                BuyerState2a(
                                                    presenterForPhase as BuyerState2aPresenter,
                                                )

                                            TradeFlowPresenter.TradePhaseState.BUYER_STATE2B ->
                                                BuyerState2b(
                                                    presenterForPhase as TradeWaitingStepPresenter,
                                                )

                                            else -> {}
                                        }
                                    }

                                    TradeFlowPresenter.TradeFlowStep.BITCOIN_TRANSFER -> {
                                        when (tradePhaseState) {
                                            SELLER_STATE3A -> SellerState3a(presenterForPhase as SellerState3aPresenter)
                                            SELLER_STATE_MAIN_CHAIN3B ->
                                                SellerStateMainChain3b(
                                                    presenterForPhase as SellerStateMainChain3bPresenter,
                                                )

                                            SELLER_STATE_LIGHTNING3B ->
                                                SellerStateLightning3b(
                                                    presenterForPhase as SellerStateLightning3bPresenter,
                                                )

                                            BUYER_STATE3A -> BuyerState3a(presenterForPhase as TradeWaitingStepPresenter)
                                            BUYER_STATE_MAIN_CHAIN3B ->
                                                BuyerStateMainChain3b(
                                                    presenterForPhase as BuyerStateMainChain3bPresenter,
                                                )

                                            BUYER_STATE_LIGHTNING3B ->
                                                BuyerStateLightning3b(
                                                    presenterForPhase as BuyerStateLightning3bPresenter,
                                                )

                                            else -> {}
                                        }
                                    }

                                    TradeFlowPresenter.TradeFlowStep.TRADE_COMPLETED -> {
                                        // We hide the steppers once done
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
