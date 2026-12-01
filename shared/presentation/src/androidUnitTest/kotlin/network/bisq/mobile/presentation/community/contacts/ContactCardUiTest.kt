package network.bisq.mobile.presentation.community.contacts

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import io.mockk.mockk
import io.mockk.verify
import network.bisq.mobile.data.replicated.user.contact_list.ContactReasonEnum
import network.bisq.mobile.data.utils.createEmptyImage
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import org.junit.Test

/** UI tests for [ContactCard]: render contract of the directory row and its tap target. */
class ContactCardUiTest : BisqComposeUiTestBase() {
    private fun tagged() =
        sampleContact(
            id = "c1",
            peerName = "SatoshiFan#1234",
            trustScore = 0.92,
            contactReason = ContactReasonEnum.MANUALLY_ADDED,
            dateAddedLabel = "12 Jul 2026",
            tag = "Reliable SEPA trader",
        )

    @Test
    fun `tagged card renders name, date, tag pill, reason label and trust percentage`() {
        setTestContent {
            ContactCard(
                contact = tagged(),
                userProfileIconProvider = { createEmptyImage() },
                onClick = {},
            )
        }

        composeTestRule.onNodeWithText("SatoshiFan#1234").assertIsDisplayed()
        composeTestRule.onNodeWithText("12 Jul 2026").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reliable SEPA trader").assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.community.contacts.reason.manuallyAdded".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("92%").assertIsDisplayed()
    }

    @Test
    fun `blank tag is treated as untagged and still shows the reason`() {
        setTestContent {
            ContactCard(
                contact =
                    sampleContact(
                        id = "c-blank",
                        peerName = "Alice_Black",
                        trustScore = 0.0,
                        contactReason = ContactReasonEnum.BISQ_EASY_TRADE,
                        dateAddedLabel = "9 Sep 2026",
                        tag = "",
                    ),
                userProfileIconProvider = { createEmptyImage() },
                onClick = {},
            )
        }

        composeTestRule.onNodeWithText("Alice_Black").assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.community.contacts.reason.bisqEasyTrade".i18n()).assertIsDisplayed()
    }

    @Test
    fun `untagged card renders without a tag pill and still shows the reason`() {
        setTestContent {
            ContactCard(
                contact =
                    sampleContact(
                        id = "c2",
                        peerName = "NewTrader#0007",
                        trustScore = 0.0,
                        contactReason = ContactReasonEnum.PRIVATE_CHAT,
                        dateAddedLabel = "2 days ago",
                    ),
                userProfileIconProvider = { createEmptyImage() },
                onClick = {},
            )
        }

        composeTestRule.onNodeWithText("NewTrader#0007").assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.community.contacts.reason.privateChat".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("0%").assertIsDisplayed()
    }

    @Test
    fun `tapping anywhere on the card fires onClick`() {
        val onClick = mockk<() -> Unit>(relaxed = true)
        setTestContent {
            ContactCard(
                contact = tagged(),
                userProfileIconProvider = { createEmptyImage() },
                onClick = onClick,
            )
        }

        composeTestRule.onNodeWithText("SatoshiFan#1234").performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onClick() }
    }

    @Test
    fun `long-pressing the card requests removal without opening it`() {
        val onClick = mockk<() -> Unit>(relaxed = true)
        val onRemoveRequest = mockk<() -> Unit>(relaxed = true)
        setTestContent {
            ContactCard(
                contact = tagged(),
                userProfileIconProvider = { createEmptyImage() },
                onClick = onClick,
                onRemoveRequest = onRemoveRequest,
            )
        }

        composeTestRule.onNodeWithText("SatoshiFan#1234").performTouchInput { longClick() }
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onRemoveRequest() }
        verify(exactly = 0) { onClick() }
    }

    @Test
    fun `removal is reachable through a screen-reader custom action`() {
        val onRemoveRequest = mockk<() -> Unit>(relaxed = true)
        setTestContent {
            ContactCard(
                contact = tagged(),
                userProfileIconProvider = { createEmptyImage() },
                onClick = {},
                onRemoveRequest = onRemoveRequest,
            )
        }

        val label = "mobile.community.contacts.remove.a11yAction".i18n()
        val node = composeTestRule.onNode(hasCustomAction(label))
        node
            .fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .first { it.label == label }
            .action()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { onRemoveRequest() }
    }

    @Test
    fun `without a remove handler the card offers no removal action`() {
        setTestContent {
            ContactCard(
                contact = tagged(),
                userProfileIconProvider = { createEmptyImage() },
                onClick = {},
            )
        }

        composeTestRule.onNode(hasCustomAction("mobile.community.contacts.remove.a11yAction".i18n())).assertDoesNotExist()
    }

    private fun hasCustomAction(label: String) =
        SemanticsMatcher("has custom action '$label'") { node ->
            node.config.getOrNull(SemanticsActions.CustomActions)?.any { it.label == label } == true
        }
}
