package network.bisq.mobile.presentation.trade.trade_detail

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.test.presentation.compose.PresentationKoinComposeTestBase
import kotlin.test.Test
import kotlin.test.assertEquals

class TradeOutOfSyncPaneUiTest : PresentationKoinComposeTestBase() {
    private val headline get() = "mobile.bisqEasy.openTrades.outOfSync.headline".i18n()
    private val openChat get() = "mobile.bisqEasy.openTrades.outOfSync.openChat".i18n()
    private val reportToMediator get() = "bisqEasy.openTrades.reportToMediator".i18n()
    private val openSupportChannel get() = "mobile.community.support.openChannel".i18n()

    private val actions = mutableListOf<OpenTradeUiAction>()
    private var reportToMediatorClicks = 0

    private fun renderPane(
        isTradeOutOfSync: Boolean,
        isInMediation: Boolean = false,
        showSupportChannel: Boolean = true,
    ) {
        setTestContent {
            TradeOutOfSyncPane(
                uiState =
                    OpenTradeUiState(
                        isTradeOutOfSync = isTradeOutOfSync,
                        isInMediation = isInMediation,
                        isSupportChannelAvailable = showSupportChannel,
                    ),
                onAction = { actions += it },
                onReportToMediator = { reportToMediatorClicks++ },
            )
        }
    }

    @Test
    fun `an out of sync trade shows the pane with both actions`() {
        renderPane(isTradeOutOfSync = true)

        composeTestRule.onNodeWithText(headline).assertExists()

        composeTestRule.onNodeWithText(openChat).performClick()
        assertEquals(listOf<OpenTradeUiAction>(OpenTradeUiAction.OnOpenChat), actions)

        composeTestRule.onNodeWithText(reportToMediator).performClick()
        assertEquals(1, reportToMediatorClicks)
    }

    @Test
    fun `an out of sync trade opens the support channel`() {
        renderPane(isTradeOutOfSync = true)

        composeTestRule.onNodeWithText(openSupportChannel).performClick()
        assertEquals(listOf<OpenTradeUiAction>(OpenTradeUiAction.OnOpenSupportChannel), actions)
    }

    @Test
    fun `a trade in sync renders nothing`() {
        renderPane(isTradeOutOfSync = false)

        composeTestRule.onNodeWithText(headline).assertDoesNotExist()
    }

    @Test
    fun `the support channel is hidden when it is unavailable`() {
        renderPane(isTradeOutOfSync = true, showSupportChannel = false)

        composeTestRule.onNodeWithText(headline).assertExists()
        composeTestRule.onNodeWithText(openSupportChannel).assertDoesNotExist()
    }

    @Test
    fun `the mediator action is hidden once mediation is already active`() {
        renderPane(isTradeOutOfSync = true, isInMediation = true)

        composeTestRule.onNodeWithText(headline).assertExists()
        composeTestRule.onNodeWithText(reportToMediator).assertDoesNotExist()
        composeTestRule.onNodeWithText(openSupportChannel).assertDoesNotExist()
    }
}
