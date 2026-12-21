package network.bisq.mobile.presentation.offer.create_offer.direction

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.molecules.ITopBarPresenter
import network.bisq.mobile.presentation.common.ui.components.molecules.PreviewTopBarPresenter
import network.bisq.mobile.test.presentation.compose.PresentationKoinComposeTestBase
import org.junit.Test
import org.koin.core.module.Module
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class CreateOfferDirectionContentUiTest : PresentationKoinComposeTestBase() {
    private val onAction: (CreateOfferDirectionUiAction) -> Unit = mockk(relaxed = true)

    override fun additionalModules(): List<Module> =
        listOf(
            module {
                single<ITopBarPresenter> { PreviewTopBarPresenter() }
            },
        )

    @Test
    fun `when market is preselected then shows the headline with its name`() {
        render(CreateOfferDirectionUiState(headline = "Trade with US Dollar?", marketName = "US Dollar"))

        composeTestRule.onNodeWithText("Trade with US Dollar?").assertIsDisplayed()
    }

    @Test
    fun `when buy and sell are tapped then emits the matching actions`() {
        render(CreateOfferDirectionUiState(headline = "Headline"))

        composeTestRule.onNodeWithText("bisqEasy.tradeWizard.directionAndMarket.buy".i18n()).performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { onAction(CreateOfferDirectionUiAction.OnBuySelect) }

        composeTestRule.onNodeWithText("bisqEasy.tradeWizard.directionAndMarket.sell".i18n()).performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { onAction(CreateOfferDirectionUiAction.OnSellSelect) }
    }

    @Test
    fun `when the reputation warning is shown then its buttons emit the matching actions`() {
        render(CreateOfferDirectionUiState(headline = "Headline", showSellerReputationWarning = true))

        composeTestRule.onNodeWithText("bisqEasy.tradeWizard.directionAndMarket.feedback.gainReputation".i18n()).performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { onAction(CreateOfferDirectionUiAction.OnNavigateToReputation) }

        composeTestRule.onNodeWithText("action.back".i18n()).performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { onAction(CreateOfferDirectionUiAction.OnDismissSellerReputationWarning) }
    }

    private fun render(uiState: CreateOfferDirectionUiState) {
        setTestContent { CreateOfferDirectionContent(uiState = uiState, onAction = onAction) }
    }
}
