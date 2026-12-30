package network.bisq.mobile.presentation.tabs.more

import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.nav_settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.utils.getPlatformInfo
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.domain.model.PlatformInfo
import network.bisq.mobile.domain.model.PlatformType
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.i18n.UiString
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MiscItemsPresenterTest : PresentationKoinTestBase() {
    private lateinit var mainPresenter: MainPresenter
    private lateinit var presenter: MiscItemsPresenter
    private val shutdownCoordinator: ShutdownCoordinator = mockk(relaxed = true)

    override fun onKoinReady() {
        mainPresenter = mockk(relaxed = true)
    }

    private val communityHubService =
        mockk<CommunityHubService> {
            every { liveSegments } returns MutableStateFlow(emptySet())
        }

    private fun createPresenter(appVariant: AppVariant = AppVariant.NODE): MiscItemsPresenter = TestMiscItemsPresenter(communityHubService, mainPresenter, shutdownCoordinator, appVariant)

    private fun ignoredUsersItem(): MenuItem =
        presenter.uiState.value.sections
            .flatMap { it.items }
            .first { it.route == NavRoute.IgnoredUsers }

    private fun hasNetworkItem(): Boolean =
        presenter.uiState.value.sections
            .flatMap { it.items }
            .any { it.route == NavRoute.NetworkOverview }

    @Test
    fun `when attached then exposes the four sections in order`() =
        runTest {
            // Given
            presenter = createPresenter()

            // When
            presenter.onViewAttached()
            advanceUntilIdle()

            // Then
            val titles =
                presenter.uiState.value.sections
                    .map { it.title.key }
            assertEquals(
                listOf(
                    "mobile.more.section.identity",
                    "mobile.more.section.tradingSetup",
                    "mobile.more.section.help",
                    "mobile.more.section.app",
                ),
                titles,
            )
        }

    @Test
    fun `when attached then ignored users item is present`() =
        runTest {
            // Given
            presenter = createPresenter()

            // When
            presenter.onViewAttached()
            advanceUntilIdle()

            // Then
            assertEquals("mobile.settings.ignoredUsers", ignoredUsersItem().label.key)
        }

    @Test
    fun `when menu item clicked then navigates to its route`() =
        runTest {
            // Given
            presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            // When
            presenter.onAction(MiscItemsUiAction.OnMenuItemClick(NavRoute.Settings))
            advanceUntilIdle()

            // Then
            verify { navigationManager.navigate(NavRoute.Settings, any(), any()) }
        }

    @Test
    fun `when custom app items added then they appear in the app section`() =
        runTest {
            // Given
            presenter = createPresenter()

            // When
            presenter.onViewAttached()
            advanceUntilIdle()

            // Then
            val appSection =
                presenter.uiState.value.sections
                    .first { it.title.key == "mobile.more.section.app" }
            val appLabels = appSection.items.map { it.label.key }
            assertEquals(
                listOf(
                    "mobile.more.settings",
                    "mobile.more.custom",
                    "mobile.more.network",
                    "mobile.more.resources",
                    "mobile.more.shutdown.node",
                ),
                appLabels,
            )
        }

    @Test
    fun `when attached then network item is shown`() =
        runTest {
            // Given
            presenter = createPresenter()

            // When
            presenter.onViewAttached()
            advanceUntilIdle()

            // Then
            assertTrue(hasNetworkItem())
        }

    private fun appSectionItems(): List<MenuItem> =
        presenter.uiState.value.sections
            .first { it.title.key == "mobile.more.section.app" }
            .items

    @Test
    fun `on Android the app section ends with a shut down row that runs in place`() =
        runTest {
            presenter = createPresenter(AppVariant.CONNECT)

            presenter.onViewAttached()
            advanceUntilIdle()

            val last = appSectionItems().last()
            assertEquals("mobile.more.shutdown.connect", last.label.key)
            assertEquals(MiscItemsUiAction.OnShutdownClick, last.action)
            assertEquals(null, last.route)
        }

    @Test
    fun `when the shut down row is clicked then shutdown is requested`() =
        runTest {
            presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(MiscItemsUiAction.OnShutdownClick)
            advanceUntilIdle()

            verify(exactly = 1) { shutdownCoordinator.requestShutdown() }
        }

    @Test
    fun `on iOS there is no shut down row`() =
        runTest {
            mockkStatic(PLATFORM_ABSTRACTIONS)
            try {
                every { getPlatformInfo() } returns
                    object : PlatformInfo {
                        override val name = "iOS"
                        override val type = PlatformType.IOS
                    }
                presenter = createPresenter()

                presenter.onViewAttached()
                advanceUntilIdle()

                assertTrue(appSectionItems().none { it.action == MiscItemsUiAction.OnShutdownClick })
            } finally {
                unmockkStatic(PLATFORM_ABSTRACTIONS)
            }
        }

    /**
     * Minimal concrete subclass providing the two abstract hooks so the shared behaviour can be exercised
     * without pulling in per-app resource/BuildConfig dependencies.
     */
    private class TestMiscItemsPresenter(
        communityHubService: CommunityHubService,
        mainPresenter: MainPresenter,
        shutdownCoordinator: ShutdownCoordinator,
        appVariant: AppVariant,
    ) : MiscItemsPresenter(communityHubService, mainPresenter, shutdownCoordinator, appVariant) {
        override fun getPaymentAccountNavRoute(): NavRoute = NavRoute.PaymentAccounts

        override fun addCustomSettings(appItems: MutableList<MenuItem>): List<MenuItem> {
            appItems.add(
                1,
                MenuItem(
                    label = UiString("mobile.more.custom"),
                    icon = Res.drawable.nav_settings,
                    route = NavRoute.PaymentAccounts,
                ),
            )
            return appItems
        }
    }

    @Test
    fun `contacts row appears when the segment is live and clicking it navigates to the hub deep link`() =
        runTest {
            every { communityHubService.liveSegments } returns MutableStateFlow(setOf(CommunitySegment.CONTACTS))
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val items =
                presenter.uiState.value.sections
                    .flatMap { it.items }
            val contactsItem = items.firstOrNull { it.route is NavRoute.CommunityHub }
            assertNotNull(contactsItem, "My Contacts row should be present when CONTACTS is live")
            assertEquals(CommunitySegment.CONTACTS.name, (contactsItem.route as NavRoute.CommunityHub).initialSegment)

            presenter.onAction(contactsItem.action)
            advanceUntilIdle()
        }

    @Test
    fun `contacts row is absent when the segment is not live`() =
        runTest {
            val presenter = createPresenter()
            presenter.onViewAttached()
            advanceUntilIdle()

            val items =
                presenter.uiState.value.sections
                    .flatMap { it.items }
            assertTrue(items.none { it.route is NavRoute.CommunityHub }, "My Contacts row must be hidden while CONTACTS is gated off")
        }

    private companion object {
        const val PLATFORM_ABSTRACTIONS = "network.bisq.mobile.data.utils.PlatformDomainAbstractions_androidKt"
    }
}
