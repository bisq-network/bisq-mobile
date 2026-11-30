package network.bisq.mobile.presentation.community.contacts

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.mockk.mockk
import io.mockk.verify
import network.bisq.mobile.data.replicated.user.contact_list.ContactReasonEnum
import network.bisq.mobile.data.utils.createEmptyImage
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.Test

/** UI tests for [ContactsListContent]: loading vs empty vs populated, and click routing. */
class ContactsListContentUiTest : BisqComposeUiTestBase() {
    private fun entry(
        id: String,
        name: String,
    ) = sampleContact(
        id = id,
        peerName = name,
        trustScore = 0.5,
        contactReason = ContactReasonEnum.MANUALLY_ADDED,
        dateAddedLabel = "today",
    )

    @Test
    fun `loading state renders the loading indicator, not the empty state`() {
        setTestContent {
            ContactsListContent(
                uiState = ContactsListUiState(isLoading = true),
                userProfileIconProvider = { createEmptyImage() },
                onAction = {},
            )
        }

        composeTestRule.onNodeWithTag("loading_indicator").assertIsDisplayed()
    }

    @Test
    fun `empty state renders title and hint once loaded`() {
        setTestContent {
            ContactsListContent(
                uiState = ContactsListUiState(isLoading = false),
                userProfileIconProvider = { createEmptyImage() },
                onAction = {},
            )
        }

        composeTestRule.onNodeWithText("mobile.community.contacts.empty.title".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.community.contacts.empty.hint".i18n()).assertIsDisplayed()
    }

    @Test
    fun `populated list renders every contact and click routes the tapped id`() {
        val onAction = mockk<(ContactsUiAction) -> Unit>(relaxed = true)
        setTestContent {
            ContactsListContent(
                uiState = ContactsListUiState(contacts = listOf(entry("id-a", "Alice"), entry("id-b", "Bob"))),
                userProfileIconProvider = { createEmptyImage() },
                onAction = onAction,
            )
        }

        composeTestRule.onNodeWithText("Alice").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bob").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bob").performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onAction(ContactsUiAction.OnContactClick("id-b")) }
    }

    @Test
    fun `long-press routes the pressed id as a removal request`() {
        val onAction = mockk<(ContactsUiAction) -> Unit>(relaxed = true)
        setTestContent {
            ContactsListContent(
                uiState = ContactsListUiState(contacts = listOf(entry("id-a", "Alice"), entry("id-b", "Bob"))),
                userProfileIconProvider = { createEmptyImage() },
                onAction = onAction,
            )
        }

        composeTestRule.onNodeWithText("Alice").performTouchInput { longClick() }
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onAction(ContactsUiAction.OnContactLongClick("id-a")) }
        verify(exactly = 0) { onAction(ofType<ContactsUiAction.OnContactClick>()) }
    }

    @Test
    fun `a pending removal shows the confirmation naming the peer and confirm is routed`() {
        val onAction = mockk<(ContactsUiAction) -> Unit>(relaxed = true)
        val alice = entry("id-a", "Alice")
        setTestContent {
            ContactsListContent(
                uiState = ContactsListUiState(contacts = listOf(alice), pendingRemoval = alice),
                userProfileIconProvider = { createEmptyImage() },
                onAction = onAction,
            )
        }

        composeTestRule.onNodeWithText("mobile.community.contacts.remove.headline".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.community.contacts.remove.message".i18n("Alice")).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("dialog_confirm_yes").performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onAction(ContactsUiAction.OnConfirmRemove) }
    }
}
