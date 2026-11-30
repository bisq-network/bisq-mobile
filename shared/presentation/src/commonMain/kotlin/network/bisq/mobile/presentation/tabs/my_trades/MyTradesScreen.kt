package network.bisq.mobile.presentation.tabs.my_trades

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.layout.BisqStaticLayout
import network.bisq.mobile.presentation.common.ui.components.molecules.ToggleTab
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.tabs.my_trades.closed.ClosedTradeListScreen
import network.bisq.mobile.presentation.tabs.my_trades.open.OpenTradeListScreen
import org.koin.compose.koinInject

@Composable
fun MyTradesScreen(initialTab: Int = 0) {
    val presenter: MyTradesPresenter = koinInject()
    RememberPresenterLifecycle(presenter)

    LaunchedEffect(initialTab) { presenter.setInitialTab(initialTab) }

    val uiState by presenter.uiState.collectAsState()

    MyTradesContent(
        uiState = uiState,
        onAction = presenter::onAction,
        openTrades = { OpenTradeListScreen() },
        closedTrades = { ClosedTradeListScreen() },
    )
}

/** The tab row and the selected list; the lists are slots so the tabs render without their presenters. */
@Composable
internal fun MyTradesContent(
    uiState: MyTradesUiState,
    onAction: (MyTradesUiAction) -> Unit,
    openTrades: @Composable () -> Unit,
    closedTrades: @Composable () -> Unit,
) {
    val tabOptions = listOf("mobile.myTrades.tab.open".i18n(), "mobile.myTrades.tab.history".i18n())

    BisqStaticLayout(
        contentPadding = PaddingValues(all = BisqUIConstants.Zero),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ToggleTab(
                options = tabOptions,
                selectedOption = tabOptions.getOrElse(uiState.selectedTab) { tabOptions.first() },
                onOptionSelect = { option -> onAction(MyTradesUiAction.OnSelectTab(tabOptions.indexOf(option))) },
                getDisplayString = { it },
            )

            when (uiState.selectedTab) {
                1 -> closedTrades()
                else -> openTrades()
            }
        }
    }
}
