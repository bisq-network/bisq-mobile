package network.bisq.mobile.presentation.tabs.my_trades

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.Test
import kotlin.test.assertEquals

class MyTradesContentUiTest : BisqComposeUiTestBase() {
    private fun setTestContent(
        uiState: MyTradesUiState,
        onAction: (MyTradesUiAction) -> Unit = {},
    ) {
        setTestContent {
            MyTradesContent(
                uiState = uiState,
                onAction = onAction,
                openTrades = { Text(OPEN_LIST) },
                closedTrades = { Text(CLOSED_LIST) },
            )
        }
    }

    @Test
    fun `both tabs are shown and the open list is selected by default`() {
        setTestContent(MyTradesUiState())

        composeTestRule.onNodeWithText("mobile.myTrades.tab.open".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.myTrades.tab.history".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText(OPEN_LIST).assertIsDisplayed()
        composeTestRule.onNodeWithText(CLOSED_LIST).assertDoesNotExist()
    }

    @Test
    fun `the history tab shows the closed list`() {
        setTestContent(MyTradesUiState(selectedTab = 1))

        composeTestRule.onNodeWithText(CLOSED_LIST).assertIsDisplayed()
        composeTestRule.onNodeWithText(OPEN_LIST).assertDoesNotExist()
    }

    @Test
    fun `tapping the history tab selects index 1`() {
        val actions = mutableListOf<MyTradesUiAction>()
        setTestContent(MyTradesUiState(), onAction = { actions += it })

        composeTestRule.onNodeWithText("mobile.myTrades.tab.history".i18n()).performClick()

        assertEquals(listOf<MyTradesUiAction>(MyTradesUiAction.OnSelectTab(1)), actions)
    }

    private companion object {
        const val OPEN_LIST = "open trades list"
        const val CLOSED_LIST = "closed trades list"
    }
}
