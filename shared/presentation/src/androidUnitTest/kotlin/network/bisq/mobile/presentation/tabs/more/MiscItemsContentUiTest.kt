package network.bisq.mobile.presentation.tabs.more

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.nav_ignored_users
import bisqapps.shared.presentation.generated.resources.nav_settings
import bisqapps.shared.presentation.generated.resources.nav_user
import network.bisq.mobile.i18n.UiString
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.Test
import kotlin.test.assertEquals

class MiscItemsContentUiTest : BisqComposeUiTestBase() {
    private fun setTestContent(
        uiState: MiscItemsUiState,
        onAction: (MiscItemsUiAction) -> Unit = {},
    ) {
        setTestContent {
            MiscItemsContent(uiState = uiState, onAction = onAction)
        }
    }

    @Test
    fun `when rendered then shows section headers in uppercase`() {
        setTestContent(uiState = sampleUiState())
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.more.section.identity".i18n().uppercase())
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("mobile.more.section.app".i18n().uppercase())
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `when rendered then shows item labels`() {
        setTestContent(uiState = sampleUiState())
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.more.userProfile".i18n())
            .assertIsDisplayed()
    }

    @Test
    fun `when item clicked then dispatches OnMenuItemClick with its route`() {
        var capturedAction: MiscItemsUiAction? = null
        setTestContent(uiState = sampleUiState(), onAction = { capturedAction = it })
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.more.userProfile".i18n())
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(MiscItemsUiAction.OnMenuItemClick(NavRoute.UserProfile), capturedAction)
    }

    @Test
    fun `when ignored users item clicked then dispatches its route`() {
        var capturedAction: MiscItemsUiAction? = null
        setTestContent(uiState = sampleUiState(), onAction = { capturedAction = it })
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.settings.ignoredUsers".i18n())
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(MiscItemsUiAction.OnMenuItemClick(NavRoute.IgnoredUsers), capturedAction)
    }

    @Test
    fun `when an in-place action row is clicked then dispatches its action`() {
        var capturedAction: MiscItemsUiAction? = null
        setTestContent(uiState = singleItemUiState(shutdownItem()), onAction = { capturedAction = it })
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.more.shutdown.node".i18n())
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(MiscItemsUiAction.OnShutdownClick, capturedAction)
    }

    @Test
    fun `an in-place action row shows no chevron`() {
        setTestContent(uiState = singleItemUiState(shutdownItem()))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(CHEVRON).assertDoesNotExist()
    }

    @Test
    fun `a navigation row shows a chevron`() {
        setTestContent(uiState = singleItemUiState(MenuItem(UiString("mobile.more.settings"), Res.drawable.nav_settings, NavRoute.Settings)))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(CHEVRON).assertIsDisplayed()
    }

    private fun shutdownItem() =
        MenuItem(
            label = UiString("mobile.more.shutdown.node"),
            icon = Res.drawable.nav_settings,
            action = MiscItemsUiAction.OnShutdownClick,
        )

    private fun singleItemUiState(item: MenuItem) =
        MiscItemsUiState(
            sections = listOf(MenuSection(title = UiString("mobile.more.section.app"), items = listOf(item))),
        )

    private fun sampleUiState() =
        MiscItemsUiState(
            sections =
                listOf(
                    MenuSection(
                        title = UiString("mobile.more.section.identity"),
                        items =
                            listOf(
                                MenuItem(
                                    label = UiString("mobile.more.userProfile"),
                                    icon = Res.drawable.nav_user,
                                    route = NavRoute.UserProfile,
                                ),
                                MenuItem(
                                    label = UiString("mobile.settings.ignoredUsers"),
                                    icon = Res.drawable.nav_ignored_users,
                                    route = NavRoute.IgnoredUsers,
                                ),
                            ),
                    ),
                    MenuSection(
                        title = UiString("mobile.more.section.app"),
                        items =
                            listOf(
                                MenuItem(
                                    label = UiString("mobile.more.settings"),
                                    icon = Res.drawable.nav_settings,
                                    route = NavRoute.Settings,
                                ),
                            ),
                    ),
                ),
        )

    private companion object {
        const val CHEVRON = "Right arrow icon"
    }
}
