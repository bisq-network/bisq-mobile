package network.bisq.mobile.presentation.trade.trade_detail.states.common

import androidx.annotation.CallSuper
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.trades.observeOpenTrade
import network.bisq.mobile.domain.utils.resultCatching
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

/**
 * Base of every trade step presenter, and of the trade screen's other parts that show one trade (the
 * header, the interrupted pane): one rule for which trade a step shows and acts on, the open trade of the
 * [tradeId] the step was built for. A step never reads another trade or the shared selection, so a second
 * trade opening, or the selection moving on, cannot reach a step already on screen.
 *
 * [trade] starts from the open trades when the presenter is built, so the first frame already shows it,
 * and follows new models of the same trade while the view is attached. Once the trade leaves the open
 * trades, as it does when it closes, [trade] keeps the last model: a closing step must not go blank
 * under the user.
 */
abstract class TradeStepPresenter(
    mainPresenter: MainPresenter,
    protected val tradesServiceFacade: TradesServiceFacade,
    protected val tradeId: String,
) : BasePresenter(mainPresenter) {
    private val _trade =
        MutableStateFlow(tradesServiceFacade.openTradeItems.value.find { it.tradeId == tradeId })
    protected val trade: StateFlow<TradeItemPresentationModel?> = _trade.asStateFlow()

    @CallSuper
    override fun onViewAttached() {
        super.onViewAttached()
        presenterScope.launch {
            tradesServiceFacade.observeOpenTrade(tradeId).filterNotNull().collect { _trade.value = it }
        }
    }

    /**
     * Runs [block] once with this step's trade: at once when it is already known, which it is whenever the
     * step was built after the open trades synced, else once it arrives. For the setup a step does with its
     * trade when it attaches; call it from [onViewAttached] after `super`.
     */
    protected fun whenTradeAvailable(block: (TradeItemPresentationModel) -> Unit) {
        val known = trade.value
        if (known != null) {
            block(known)
        } else {
            presenterScope.launch { block(trade.filterNotNull().first()) }
        }
    }

    /**
     * Runs a trade action on this step's [tradeId] behind [guard]. A success keeps [guard] off: the trade
     * moves on to its next step, and the button must not be tapped again meanwhile. A failure or a
     * cancellation turns [guard] back on so the user can retry. A thrown exception counts as a failure: it
     * must not escape to the scope's handler, which would only log it.
     *
     * Every failure reaches [onFailure], which by default tells the user the action did not go through: a
     * trade action that fails silently leaves the user believing the trade moved on. A cancellation is not
     * a failure and shows nothing.
     *
     * @return null when [guard] rejects the call because the action is already running, else its [Job].
     */
    protected fun runTradeAction(
        guard: MutableStateFlow<Boolean>,
        actionName: String,
        onFailure: (Throwable) -> Unit = { handleError(it) },
        action: suspend (tradeId: String) -> Result<Unit>,
    ): Job? =
        guardedSuspendAction(guard, actionName, reEnableGuardOnComplete = false) {
            resultCatching { action(tradeId).getOrThrow() }.onFailure {
                guard.value = true
                onFailure(it)
            }
        }?.also { job ->
            job.invokeOnCompletion { cause -> if (cause != null) guard.value = true }
        }
}
