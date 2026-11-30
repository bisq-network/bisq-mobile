package network.bisq.mobile.presentation.tabs.my_trades

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

class MyTradesPresenter(
    mainPresenter: MainPresenter,
) : BasePresenter(mainPresenter) {
    override fun analyticsScreenEvent(): AnalyticsEvent.ScreenOpened = AnalyticsEvent.ScreenOpened.MyTrades

    companion object {
        private const val LAST_TAB = 1
    }

    private val _uiState = MutableStateFlow(MyTradesUiState())
    val uiState: StateFlow<MyTradesUiState> = _uiState.asStateFlow()

    fun setInitialTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index.coerceIn(0, LAST_TAB)) }
    }

    fun onAction(action: MyTradesUiAction) {
        when (action) {
            is MyTradesUiAction.OnSelectTab ->
                _uiState.update { it.copy(selectedTab = action.index.coerceIn(0, LAST_TAB)) }
        }
    }
}
