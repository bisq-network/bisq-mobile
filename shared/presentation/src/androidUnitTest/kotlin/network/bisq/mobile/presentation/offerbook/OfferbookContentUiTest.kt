package network.bisq.mobile.presentation.offerbook

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.model.market.MarketPriceItem
import network.bisq.mobile.data.replicated.common.currency.MarketVO
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory
import network.bisq.mobile.data.replicated.common.monetary.PriceQuoteVOFactory.fromPrice
import network.bisq.mobile.data.replicated.common.network.AddressByTransportTypeMapVO
import network.bisq.mobile.data.replicated.network.identity.NetworkIdVO
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.offer.amount.spec.QuoteSideFixedAmountSpecVO
import network.bisq.mobile.data.replicated.offer.bisq_easy.BisqEasyOfferVO
import network.bisq.mobile.data.replicated.offer.price.spec.FixPriceSpecVO
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationDto
import network.bisq.mobile.data.replicated.presentation.offerbook.OfferItemPresentationModel
import network.bisq.mobile.data.replicated.security.keys.PubKeyVO
import network.bisq.mobile.data.replicated.security.keys.PublicKeyVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.replicated.user.profile.createMockUserProfile
import network.bisq.mobile.data.replicated.user.reputation.ReputationScoreVO
import network.bisq.mobile.data.service.network.ConnectivityService
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.data.utils.createEmptyImage
import network.bisq.mobile.domain.model.alert.AlertType
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.alert.AlertNotificationUiAction
import network.bisq.mobile.presentation.common.ui.alert.AlertNotificationUiState
import network.bisq.mobile.presentation.common.ui.components.molecules.ITopBarPresenter
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.WebLinkConfirmationDialogPresenter
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.compose.PresentationKoinComposeTestBase
import org.junit.Test
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Compose UI tests for the stateless [OfferbookContent] (the body of [OfferbookScreen]).
 *
 * Covers the states the content is responsible for: the delete-confirmation and trade-restriction
 * dialogs, the not-enough-reputation dialog (both the seller-as-taker and web-link variants), the
 * filter controller, and the offer list/card selection.
 *
 * The content is driven through [RenderOfferbookContent], which defaults every value/callback so a
 * test overrides only what its behavior claim depends on. `OfferbookContent`'s `TopBar` injects an
 * [ITopBarPresenter] via `koinInject()`
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OfferbookContentUiTest : PresentationKoinComposeTestBase() {
    override fun additionalModules(): List<Module> =
        listOf(
            module {
                single<MainPresenter> { mockk(relaxed = true) }
                single<ITopBarPresenter> {
                    mockk<ITopBarPresenter>(relaxed = true).also { m ->
                        every { m.userProfile } returns MutableStateFlow(null)
                        every { m.userProfileIcon } returns MutableStateFlow(null)
                        every { m.showAnimation } returns MutableStateFlow(false)
                        every { m.connectivityStatus } returns
                            MutableStateFlow(ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED)
                    }
                }
                // WebLinkConfirmationDialog (not-enough-reputation, non-seller variant) resolves this
                // BasePresenter via koinInject(); showWebLinkConfirmation must be true for the
                // dialog to actually render rather than silently open the link.
                single<SettingsServiceFacade> {
                    mockk<SettingsServiceFacade>(relaxed = true).also {
                        every { it.showWebLinkConfirmation } returns MutableStateFlow(true)
                    }
                }
                factory { WebLinkConfirmationDialogPresenter(get(), get()) }
            },
        )

    private fun sampleAlert(headline: String = "Trading restricted — update required") =
        AlertNotificationUiState(
            id = "screen-test-alert",
            type = AlertType.EMERGENCY,
            headline = headline,
            message = "Update the app to continue trading.",
            haltTrading = true,
        )

    private fun sampleOffer(
        id: String = "offer-123",
        isMyOffer: Boolean = false,
    ): OfferItemPresentationModel {
        val market = MarketVO("BTC", "EUR", "Bitcoin", "Euro")
        val makerNetworkId =
            NetworkIdVO(
                AddressByTransportTypeMapVO(mapOf()),
                PubKeyVO(PublicKeyVO("pub"), keyId = "key", hash = "hash", id = "id"),
            )
        val offer =
            BisqEasyOfferVO(
                id = id,
                date = 0L,
                makerNetworkId = makerNetworkId,
                direction = DirectionEnum.SELL,
                market = market,
                amountSpec = QuoteSideFixedAmountSpecVO(500_0000L),
                priceSpec = FixPriceSpecVO(PriceQuoteVOFactory.fromPrice(50_000_0000L, market)),
                protocolTypes = emptyList(),
                baseSidePaymentMethodSpecs = emptyList(),
                quoteSidePaymentMethodSpecs = emptyList(),
                offerOptions = emptyList(),
                supportedLanguageCodes = listOf("en"),
            )
        val dto =
            OfferItemPresentationDto(
                bisqEasyOffer = offer,
                isMyOffer = isMyOffer,
                userProfile = createMockUserProfile("Satoshi"),
                formattedDate = "2024-01-15",
                formattedQuoteAmount = "500 EUR",
                formattedBaseAmount = "0.01 BTC",
                formattedPrice = "50,000",
                formattedPriceSpec = "Fix",
                quoteSidePaymentMethods = listOf("SEPA"),
                baseSidePaymentMethods = listOf("MAIN_CHAIN"),
                reputationScore = ReputationScoreVO(totalScore = 1000L, fiveSystemScore = 5.0, ranking = 42),
            )
        return OfferItemPresentationModel(dto)
    }

    private fun emptyOfferbookFilterUiState() =
        OfferbookFilterUiState(
            payment = emptyList(),
            settlement = emptyList(),
            onlyMyOffers = false,
            hasActiveFilters = false,
        )

    /**
     * Renders the stateless [OfferbookContent] with every value/callback defaulted, so a test
     * overrides only what its behavior claim depends on. The default [userProfileIconProvider]
     * throws — pass real offers only together with a provider such as `{ createEmptyImage() }`.
     * Theme and [network.bisq.mobile.presentation.common.ui.utils.LocalIsTest] come from
     * [setTestContent].
     */
    @Composable
    private fun RenderOfferbookContent(
        sortedFilteredOffers: List<OfferItemPresentationModel> = emptyList(),
        contactTags: Map<String, String> = emptyMap(),
        selectedDirection: DirectionEnum = DirectionEnum.BUY,
        selectedMarket: MarketPriceItem? = null,
        filterUiState: OfferbookFilterUiState = emptyOfferbookFilterUiState(),
        showLoading: Boolean = false,
        showSyncing: Boolean = false,
        showRefiltering: Boolean = false,
        oppositeDirectionOffersCount: Int = 0,
        showDeleteConfirmation: Boolean = false,
        showNotEnoughReputationDialog: Boolean = false,
        showTradeRestrictedDialog: AlertNotificationUiState? = null,
        isCreateOfferEnabled: Boolean = true,
        isDeleteOfferEnabled: Boolean = true,
        isTakeOfferEnabled: Boolean = true,
        isDemo: Boolean = false,
        userProfileIconProvider: suspend (UserProfileVO) -> PlatformImage = { error("icon provider not used without offers") },
        isReputationWarningForSellerAsTaker: Boolean = false,
        notEnoughReputationHeadline: String = "",
        notEnoughReputationMessage: String = "",
        onSelectDirection: (DirectionEnum) -> Unit = {},
        onCreateOffer: () -> Unit = {},
        onOfferSelect: (OfferItemPresentationModel) -> Unit = {},
        onTogglePayment: (String) -> Unit = {},
        onToggleSettlement: (String) -> Unit = {},
        onOnlyMyOffersChange: (Boolean) -> Unit = {},
        onClearAllFilters: () -> Unit = {},
        onSetPaymentSelection: (Set<String>) -> Unit = {},
        onSetSettlementSelection: (Set<String>) -> Unit = {},
        onConfirmDeleteOffer: () -> Unit = {},
        onDismissDeleteOffer: () -> Unit = {},
        onNavigateToReputation: () -> Unit = {},
        onOpenReputationWiki: () -> Unit = {},
        onDismissNotEnoughReputationDialog: () -> Unit = {},
        onTradeRestrictingAlertAction: (AlertNotificationUiAction) -> Unit = {},
        onPeerProfileClick: (String) -> Unit = {},
        offendingOfferIds: Set<String> = emptySet(),
    ) {
        OfferbookContent(
            sortedFilteredOffers = sortedFilteredOffers,
            contactTags = contactTags,
            selectedDirection = selectedDirection,
            selectedMarket = selectedMarket,
            filterUiState = filterUiState,
            showLoading = showLoading,
            showSyncing = showSyncing,
            showRefiltering = showRefiltering,
            oppositeDirectionOffersCount = oppositeDirectionOffersCount,
            showDeleteConfirmation = showDeleteConfirmation,
            showNotEnoughReputationDialog = showNotEnoughReputationDialog,
            showTradeRestrictedDialog = showTradeRestrictedDialog,
            isCreateOfferEnabled = isCreateOfferEnabled,
            isDeleteOfferEnabled = isDeleteOfferEnabled,
            isTakeOfferEnabled = isTakeOfferEnabled,
            isDemo = isDemo,
            userProfileIconProvider = userProfileIconProvider,
            isReputationWarningForSellerAsTaker = isReputationWarningForSellerAsTaker,
            notEnoughReputationHeadline = notEnoughReputationHeadline,
            notEnoughReputationMessage = notEnoughReputationMessage,
            onSelectDirection = onSelectDirection,
            onCreateOffer = onCreateOffer,
            onOfferSelect = onOfferSelect,
            onTogglePayment = onTogglePayment,
            onToggleSettlement = onToggleSettlement,
            onOnlyMyOffersChange = onOnlyMyOffersChange,
            onClearAllFilters = onClearAllFilters,
            onSetPaymentSelection = onSetPaymentSelection,
            onSetSettlementSelection = onSetSettlementSelection,
            onConfirmDeleteOffer = onConfirmDeleteOffer,
            onDismissDeleteOffer = onDismissDeleteOffer,
            onNavigateToReputation = onNavigateToReputation,
            onOpenReputationWiki = onOpenReputationWiki,
            onDismissNotEnoughReputationDialog = onDismissNotEnoughReputationDialog,
            onTradeRestrictingAlertAction = onTradeRestrictingAlertAction,
            onPeerProfileClick = onPeerProfileClick,
            offendingOfferIds = offendingOfferIds,
        )
    }

    // -------------------------------------------------------------------------
    // Delete-confirmation dialog
    // -------------------------------------------------------------------------

    @Test
    fun `when delete guard disabled then confirm button shows loading and is not enabled`() {
        var confirmCount = 0
        setTestContent {
            RenderOfferbookContent(
                showDeleteConfirmation = true,
                isDeleteOfferEnabled = false,
                onConfirmDeleteOffer = { confirmCount++ },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("bisqEasy.offerbook.chatMessage.deleteOffer.confirmation".i18n())
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("dialog_confirm_yes")
            .assertIsNotEnabled()

        assertEquals(0, confirmCount)
    }

    @Test
    fun `when confirm clicked then onConfirmDeleteOffer dispatched`() {
        var confirmCount = 0
        setTestContent {
            RenderOfferbookContent(
                showDeleteConfirmation = true,
                isDeleteOfferEnabled = true,
                onConfirmDeleteOffer = { confirmCount++ },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithContentDescription("dialog_confirm_yes")
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, confirmCount)
    }

    // -------------------------------------------------------------------------
    // Trade-restriction dialog
    // -------------------------------------------------------------------------

    @Test
    fun `when showTradeRestrictedDialog is null then no dialog headline shown`() {
        setTestContent {
            RenderOfferbookContent(showTradeRestrictedDialog = null)
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onAllNodesWithText("Trading restricted — update required")
            .assertCountEquals(0)
    }

    @Test
    fun `when showTradeRestrictedDialog is non-null then dialog is displayed`() {
        setTestContent {
            RenderOfferbookContent(showTradeRestrictedDialog = sampleAlert())
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Trading restricted — update required").assertIsDisplayed()
    }

    @Test
    fun `when close button clicked then OnCloseDialog dispatched`() {
        var captured: AlertNotificationUiAction? = null
        setTestContent {
            RenderOfferbookContent(
                showTradeRestrictedDialog = sampleAlert("Alert to dismiss"),
                onTradeRestrictingAlertAction = { captured = it },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Alert to dismiss").assertIsDisplayed()

        composeTestRule
            .onNodeWithContentDescription("mobile.alert.actions.dismiss.description".i18n())
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(AlertNotificationUiAction.OnCloseDialog, captured)
    }

    // -------------------------------------------------------------------------
    // Not-enough-reputation dialog
    // -------------------------------------------------------------------------

    @Test
    fun `when reputation dialog shown for seller as taker then confirmation dialog is displayed`() {
        var dismissCount = 0
        setTestContent {
            RenderOfferbookContent(
                showNotEnoughReputationDialog = true,
                isReputationWarningForSellerAsTaker = true,
                notEnoughReputationHeadline = "Not enough reputation",
                notEnoughReputationMessage = "You need more reputation to sell.",
                onDismissNotEnoughReputationDialog = { dismissCount++ },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Not enough reputation").assertIsDisplayed()
        composeTestRule.onNodeWithText("You need more reputation to sell.").assertIsDisplayed()

        composeTestRule.onNodeWithText("action.cancel".i18n()).performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun `when reputation dialog shown for non seller as taker then web link dialog is displayed`() {
        setTestContent {
            RenderOfferbookContent(
                showNotEnoughReputationDialog = true,
                isReputationWarningForSellerAsTaker = false,
                notEnoughReputationHeadline = "Seller lacks reputation",
                notEnoughReputationMessage = "The seller does not have enough reputation.",
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Seller lacks reputation").assertIsDisplayed()
        composeTestRule.onNodeWithText("The seller does not have enough reputation.").assertIsDisplayed()
    }

    // -------------------------------------------------------------------------
    // Below-reputation badge
    // -------------------------------------------------------------------------

    @Test
    fun `only my offers below reputation show the badge`() {
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(sampleOffer(id = "a", isMyOffer = true), sampleOffer(id = "b", isMyOffer = true)),
                userProfileIconProvider = { createEmptyImage() },
                offendingOfferIds = setOf("a"),
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onAllNodesWithContentDescription("mobile.bisqEasy.offerbook.offersBelowReputation.badge.contentDescription".i18n())
            .assertCountEquals(1)
    }

    // -------------------------------------------------------------------------
    // Filter controller + offer list
    // -------------------------------------------------------------------------

    @Test
    fun `when filters are active then filter controller is shown`() {
        setTestContent {
            RenderOfferbookContent(
                filterUiState =
                    OfferbookFilterUiState(
                        payment = listOf(MethodIconState(id = "SEPA", label = "SEPA", iconPath = "", selected = false)),
                        settlement = emptyList(),
                        onlyMyOffers = false,
                        hasActiveFilters = true,
                    ),
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("offerbook_filters_header").assertIsDisplayed()
    }

    @Test
    fun `when an offer is present and tapped then onOfferSelect is dispatched`() {
        val offer = sampleOffer()
        var selected: OfferItemPresentationModel? = null
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                userProfileIconProvider = { createEmptyImage() },
                onOfferSelect = { selected = it },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("500.00 EUR").performClick()
        composeTestRule.waitForIdle()

        assertEquals(offer.offerId, selected?.offerId)
    }

    @Test
    fun `when the maker avatar is tapped then onPeerProfileClick is dispatched`() {
        val offer = sampleOffer()
        var selected: OfferItemPresentationModel? = null
        var peerProfileId: String? = null
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                userProfileIconProvider = { createEmptyImage() },
                onOfferSelect = { selected = it },
                onPeerProfileClick = { peerProfileId = it },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("mobile.createProfile.iconGenerated".i18n()).performClick()
        composeTestRule.waitForIdle()

        assertEquals(offer.makersUserProfile.id, peerProfileId)
        assertNull(selected)
    }

    /**
     * The card is the take-offer target, and has been since long before the peer profile screen
     * existed. Only the avatar may divert a tap — a profile link spanning the maker's whole column
     * would silently eat taps users make to take an offer.
     */
    @Test
    fun `when the maker column is tapped outside the avatar then the offer is selected`() {
        val offer = sampleOffer()
        var selected: OfferItemPresentationModel? = null
        var peerProfileId: String? = null
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                userProfileIconProvider = { createEmptyImage() },
                onOfferSelect = { selected = it },
                onPeerProfileClick = { peerProfileId = it },
            )
        }
        composeTestRule.waitForIdle()

        // The supported-languages row, directly under the avatar and well inside the old tap target.
        composeTestRule.onNodeWithText("EN").performClick()
        composeTestRule.waitForIdle()

        assertEquals(offer.offerId, selected?.offerId)
        assertNull(peerProfileId)
    }

    // -------------------------------------------------------------------------
    // Direction-aware empty state
    // -------------------------------------------------------------------------

    /**
     * A market can advertise offers while the selected tab is legitimately empty (all offers on the
     * other side). The empty state must name the situation and offer the switch instead of a bare
     * "there are no offers" that reads as broken against the market list's count.
     */
    @Test
    fun `when tab is empty but other direction has offers then switch hint is shown and dispatches direction change`() {
        var switched: DirectionEnum? = null
        setTestContent {
            RenderOfferbookContent(
                selectedDirection = DirectionEnum.BUY,
                oppositeDirectionOffersCount = 6,
                onSelectDirection = { switched = it },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("mobile.offerbook.noOffersToBuy".i18n()).assertIsDisplayed()
        composeTestRule
            .onNodeWithText("mobile.offerbook.showSellOffers".i18n(6))
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(DirectionEnum.SELL, switched)
    }

    @Test
    fun `when tab is empty and other direction is empty too then plain no-offers state is shown`() {
        setTestContent {
            RenderOfferbookContent(
                selectedDirection = DirectionEnum.BUY,
                oppositeDirectionOffersCount = 0,
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("mobile.offerBookScreen.noOffersSection.thereAreNoOffers".i18n()).assertIsDisplayed()
        composeTestRule.onNodeWithText("mobile.offerbook.showSellOffers".i18n(0)).assertDoesNotExist()
    }

    /**
     * When the market advertises more offers than are cached (snapshot still inbound over Tor),
     * data IS coming — the empty tab must show progress, never a "no offers" state that contradicts
     * the count the market list just promised.
     */
    @Test
    fun `when market offers are still syncing then empty tab shows progress instead of no-offers state`() {
        setTestContent {
            RenderOfferbookContent(
                selectedDirection = DirectionEnum.BUY,
                showSyncing = true,
                oppositeDirectionOffersCount = 0,
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("mobile.offerBookScreen.noOffersSection.thereAreNoOffers".i18n()).assertDoesNotExist()
        composeTestRule.onNodeWithText("mobile.offerbook.noOffersToBuy".i18n()).assertDoesNotExist()
        composeTestRule.onNodeWithText("offer.create".i18n()).assertDoesNotExist()
    }

    /**
     * While the pipeline recomputes (direction/market/filter change), the on-screen state belongs
     * to the PREVIOUS run — rendering it as an empty state would flash stale, mislabeled content
     * (e.g. the opposite direction's switch hint). Progress must show instead.
     */
    @Test
    fun `when refiltering then empty tab shows progress instead of stale empty state`() {
        setTestContent {
            RenderOfferbookContent(
                selectedDirection = DirectionEnum.SELL,
                showRefiltering = true,
                oppositeDirectionOffersCount = 1,
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("mobile.offerbook.noOffersToSell".i18n()).assertDoesNotExist()
        composeTestRule.onNodeWithText("mobile.offerbook.showBuyOffers".i18n(1)).assertDoesNotExist()
        composeTestRule.onNodeWithText("offer.create".i18n()).assertDoesNotExist()
    }

    // -------------------------------------------------------------------------
    // Contact indicator (#1792)
    // -------------------------------------------------------------------------

    @Test
    fun `when the maker is a tagged contact then the tag pill is shown on the card`() {
        val offer = sampleOffer()
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                contactTags = mapOf(offer.makersUserProfile.id to "Reliable SEPA trader"),
                userProfileIconProvider = { createEmptyImage() },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Reliable SEPA trader").assertIsDisplayed()
    }

    @Test
    fun `when the maker is a contact without a tag then the generic label is shown`() {
        val offer = sampleOffer()
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                contactTags = mapOf(offer.makersUserProfile.id to ""),
                userProfileIconProvider = { createEmptyImage() },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("mobile.bisqEasy.offerbook.offerCard.contact.genericLabel".i18n())
            .assertIsDisplayed()
    }

    @Test
    fun `when the maker is not a contact then no contact pill is shown`() {
        val offer = sampleOffer()
        setTestContent {
            RenderOfferbookContent(
                sortedFilteredOffers = listOf(offer),
                contactTags = emptyMap(),
                userProfileIconProvider = { createEmptyImage() },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onAllNodesWithText("mobile.bisqEasy.offerbook.offerCard.contact.genericLabel".i18n())
            .assertCountEquals(0)
    }
}
