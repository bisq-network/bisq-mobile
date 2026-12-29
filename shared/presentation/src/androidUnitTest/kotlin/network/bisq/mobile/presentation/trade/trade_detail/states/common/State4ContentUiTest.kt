package network.bisq.mobile.presentation.trade.trade_detail.states.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * UI tests for [State4Content] (Robolectric). Verifies rendering per [State4UiState] and action dispatch.
 *
 * Native graphics (SDK 26+) measures real glyph widths; the legacy mode counts one pixel per character,
 * so text would never wrap and the button layout tests could not fail.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class State4ContentUiTest : BisqComposeUiTestBase() {
    private lateinit var mockOnAction: (State4UiAction) -> Unit

    @Before
    fun setup() {
        mockOnAction = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        I18nSupport.setLanguage()
    }

    @Test
    fun when_trade_is_null_then_completed_header_not_displayed() {
        setTestContent {
            State4Content(
                uiState = State4UiState(trade = null),
                onAction = mockOnAction,
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("bisqEasy.tradeCompleted.title".i18n())
            .assertDoesNotExist()
    }

    @Test
    fun when_trade_present_then_shows_title_labels_amounts_and_buttons() {
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        // BtcSatsText parses a decimal BTC amount only (suffix is added by the component).
        every { trade.formattedBaseAmount } returns "0.01500000"
        every { trade.quoteAmountWithCode } returns "1,500.00 USD"

        val uiState =
            State4UiState(
                trade = trade,
                myDirectionLabel = "I bought",
                myOutcomeLabel = "I paid",
            )

        setTestContent {
            State4Content(uiState = uiState, onAction = mockOnAction)
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("bisqEasy.tradeCompleted.title".i18n()).assertIsDisplayed()
        composeTestRule
            .onNodeWithText("I bought", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("BTC", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("1,500.00 USD").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("bisqEasy.tradeState.info.phase4.exportTrade".i18n())
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("bisqEasy.tradeState.info.phase4.leaveChannel".i18n())
            .assertIsDisplayed()
    }

    @Test
    fun when_export_clicked_then_dispatches_OnExportTradeClick() {
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        every { trade.formattedBaseAmount } returns "0.01"
        every { trade.quoteAmountWithCode } returns "100 USD"

        setTestContent {
            State4Content(
                uiState =
                    State4UiState(
                        trade = trade,
                        myDirectionLabel = "d",
                        myOutcomeLabel = "o",
                    ),
                onAction = mockOnAction,
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("bisqEasy.tradeState.info.phase4.exportTrade".i18n())
            .performClick()

        verify(exactly = 1) { mockOnAction(State4UiAction.OnExportTradeClick) }
    }

    @Test
    fun when_close_trade_clicked_then_dispatches_OnCloseTradeClick() {
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        every { trade.formattedBaseAmount } returns "0.01"
        every { trade.quoteAmountWithCode } returns "100 USD"

        setTestContent {
            State4Content(
                uiState =
                    State4UiState(
                        trade = trade,
                        myDirectionLabel = "d",
                        myOutcomeLabel = "o",
                    ),
                onAction = mockOnAction,
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("bisqEasy.tradeState.info.phase4.leaveChannel".i18n())
            .performClick()

        verify(exactly = 1) { mockOnAction(State4UiAction.OnCloseTradeClick) }
    }

    @Test
    fun when_spanish_on_narrow_screen_then_button_labels_do_not_break_mid_word() {
        assertButtonLabelsKeepWordsWhole("es")
    }

    @Test
    fun when_german_on_narrow_screen_then_button_labels_do_not_break_mid_word() {
        assertButtonLabelsKeepWordsWhole("de")
    }

    @Test
    fun when_portuguese_on_narrow_screen_then_button_labels_do_not_break_mid_word() {
        assertButtonLabelsKeepWordsWhole("pt-BR")
    }

    @Test
    fun when_english_on_wide_screen_then_buttons_share_one_row_export_first() {
        setState4Content(width = WIDE_CONTENT_WIDTH)

        assertExportThenCloseOnOneRow()
    }

    @Test
    fun when_one_label_wraps_then_both_buttons_have_the_same_height() {
        I18nSupport.setLanguage("es")
        setState4Content(width = NARROW_CONTENT_WIDTH)

        val export = buttonBounds("bisqEasy.tradeState.info.phase4.exportTrade".i18n())
        val close = buttonBounds("bisqEasy.tradeState.info.phase4.leaveChannel".i18n())
        assertEquals(export.height, close.height)
    }

    private fun assertButtonLabelsKeepWordsWhole(language: String) {
        I18nSupport.setLanguage(language)
        setState4Content(width = NARROW_CONTENT_WIDTH)

        assertNoWordBrokenAcrossLines(language, "bisqEasy.tradeState.info.phase4.exportTrade".i18n())
        assertNoWordBrokenAcrossLines(language, "bisqEasy.tradeState.info.phase4.leaveChannel".i18n())
        assertExportThenCloseOnOneRow()
    }

    private fun setState4Content(width: Dp) {
        val trade = mockk<TradeItemPresentationModel>(relaxed = true)
        every { trade.formattedBaseAmount } returns "0.01"
        every { trade.quoteAmountWithCode } returns "100 USD"

        setTestContent {
            Box(Modifier.width(width)) {
                State4Content(
                    uiState = State4UiState(trade = trade, myDirectionLabel = "d", myOutcomeLabel = "o"),
                    onAction = mockOnAction,
                )
            }
        }
    }

    private fun assertExportThenCloseOnOneRow() {
        val export = buttonBounds("bisqEasy.tradeState.info.phase4.exportTrade".i18n())
        val close = buttonBounds("bisqEasy.tradeState.info.phase4.leaveChannel".i18n())
        assertTrue("buttons are not on one row: export=$export close=$close", export.top < close.bottom && close.top < export.bottom)
        assertTrue("export is not before close: export=$export close=$close", export.right <= close.left)
    }

    private fun buttonBounds(label: String): DpRect = composeTestRule.onNodeWithText(label).getBoundsInRoot()

    private fun assertNoWordBrokenAcrossLines(
        language: String,
        label: String,
    ) {
        val layout = textLayout(label)
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            val breaksAtSpace = label[end - 1].isWhitespace() || label[end].isWhitespace()
            assertTrue("[$language] \"$label\" broke mid-word after \"${label.substring(0, end)}\"", breaksAtSpace)
        }
    }

    private fun textLayout(label: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeTestRule
            .onNodeWithText(label, useUnmergedTree = true)
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.single()
    }

    private companion object {
        // Width left for step content on a narrow phone (iPhone 16e) after screen and stepper padding.
        val NARROW_CONTENT_WIDTH = 300.dp
        val WIDE_CONTENT_WIDTH = 400.dp
    }
}
