package network.bisq.mobile.presentation.trade.trade_detail.states.common

import androidx.annotation.CallSuper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.trades.observeOpenTrade
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

/**
 * Base of every trade step presenter: one rule for which trade a step shows and acts on, the open trade
 * of the [tradeId] the step was built for. A step never reads another trade or the shared selection, so
 * a second trade opening, or the selection moving on, cannot reach a step already on screen.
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
}
