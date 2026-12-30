package network.bisq.mobile.presentation.shutdown

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.mockk
import io.mockk.verify
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.i18n.i18nPlural
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.Before
import org.junit.Test

class ShutdownDialogUiTest : BisqComposeUiTestBase() {
    private lateinit var mockOnAction: (ShutdownDialogUiAction) -> Unit

    @Before
    fun setup() {
        mockOnAction = mockk(relaxed = true)
    }

    private fun setDialog(uiState: ShutdownDialogUiState) {
        setTestContent {
            ShutdownDialogContent(uiState = uiState, onAction = mockOnAction)
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun when_node_has_one_active_trade_then_shows_singular_node_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true, activeTradeCount = 1))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.title.node".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.node".i18nPlural(1)).assertIsDisplayed()
    }

    @Test
    fun when_node_has_several_active_trades_then_shows_plural_node_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true, activeTradeCount = 3))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.node".i18nPlural(3)).assertIsDisplayed()
    }

    @Test
    fun when_connect_has_several_active_trades_then_shows_plural_connect_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.CONNECT, isConfirming = true, activeTradeCount = 2))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.title.connect".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.connect".i18nPlural(2)).assertIsDisplayed()
    }

    @Test
    fun when_connect_has_one_active_trade_then_shows_singular_connect_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.CONNECT, isConfirming = true, activeTradeCount = 1))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.connect".i18nPlural(1)).assertIsDisplayed()
    }

    @Test
    fun when_node_trades_have_not_loaded_then_shows_node_loading_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.title.node".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.loading.node".i18n()).assertIsDisplayed()
    }

    @Test
    fun when_connect_trades_have_not_loaded_then_shows_connect_loading_copy() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.CONNECT, isConfirming = true))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.title.connect".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.body.loading.connect".i18n()).assertIsDisplayed()
    }

    @Test
    fun when_shut_down_clicked_then_dispatches_shutdown() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true, activeTradeCount = 1))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.shutdown".i18n()).performClick()

        verify(exactly = 1) { mockOnAction(ShutdownDialogUiAction.OnShutdownClick) }
    }

    @Test
    fun when_keep_running_clicked_then_dispatches_keep_running() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isConfirming = true, activeTradeCount = 1))

        composeTestRule.onNodeWithText("mobile.shutdown.confirm.keepRunning".i18n()).performClick()

        verify(exactly = 1) { mockOnAction(ShutdownDialogUiAction.OnKeepRunningClick) }
    }

    @Test
    fun when_shutting_down_then_shows_progress_text_and_no_buttons() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE, isShuttingDown = true))

        composeTestRule.onNodeWithText("mobile.shutdown.inProgress".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.keepRunning".i18n()).assertDoesNotExist()
    }

    @Test
    fun when_idle_then_shows_nothing() {
        setDialog(ShutdownDialogUiState(appVariant = AppVariant.NODE))

        composeTestRule.onNodeWithText("mobile.shutdown.inProgress".i18n()).assertDoesNotExist()
        composeTestRule.onNodeWithText("mobile.shutdown.confirm.keepRunning".i18n()).assertDoesNotExist()
    }
}
