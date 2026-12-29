package network.bisq.mobile.presentation.settings.support

import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.domain.utils.DeviceInfoProvider
import network.bisq.mobile.domain.utils.VersionProvider
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator
import network.bisq.mobile.test.fixtures.testCommunityHubService
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Help screen's in-app Support entry. The external links it lists always work; the in-app one
 * only does in a build that serves public chat, so availability is the part worth covering.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SupportPresenterTest : PresentationKoinTestBase() {
    private lateinit var mainPresenter: MainPresenter
    private val shutdownCoordinator: ShutdownCoordinator = mockk(relaxed = true)

    override fun onKoinReady() {
        // onViewAttached resolves the GitHub issue body, and PresentationKoinTestBase does not set
        // up i18n the way the Compose bases do.
        I18nSupport.setLanguage()
        mainPresenter = mockk(relaxed = true)
    }

    private fun TestScope.createPresenter(
        enabled: Set<CommunitySegment>,
        liveSegments: MutableStateFlow<Set<CommunitySegment>> = MutableStateFlow(enabled),
    ): SupportPresenter {
        val hubService = testCommunityHubService(liveSegments = liveSegments)
        return SupportPresenter(
            mainPresenter,
            mockk<VersionProvider>(relaxed = true),
            mockk<DeviceInfoProvider>(relaxed = true),
            hubService,
            shutdownCoordinator,
        )
    }

    private fun TestScope.createAttachedPresenter(
        enabled: Set<CommunitySegment>,
        liveSegments: MutableStateFlow<Set<CommunitySegment>> = MutableStateFlow(enabled),
    ): SupportPresenter =
        createPresenter(enabled, liveSegments).also {
            it.onViewAttached()
            advanceUntilIdle()
        }

    @Test
    fun `the support channel is offered when discussions is live`() =
        runTest {
            val presenter = createAttachedPresenter(enabled = setOf(CommunitySegment.DISCUSSIONS))

            assertTrue(presenter.uiState.value.isSupportChannelAvailable)
        }

    /**
     * Availability has to be right on the first frame, not one recomposition later. `SupportPresenter`
     * is a Koin `factory` behind `RememberPresenterLifecycle`, so the Help screen builds a fresh one
     * every time it enters composition — every return from the Support channel included. A flag that
     * only fills in `onViewAttached` makes the entry pop in after the list has already been laid out
     * without it. `liveSegments` is `stateIn(Eagerly)` and has a value at construction, so there is
     * nothing to wait for.
     */
    @Test
    fun `the support channel is offered before the view attaches`() =
        runTest {
            val presenter = createPresenter(enabled = setOf(CommunitySegment.DISCUSSIONS))

            assertTrue(presenter.uiState.value.isSupportChannelAvailable)
        }

    /**
     * Discussions carries the public chat rollout, so without it the link would push a thread the
     * app cannot fill — a spinner, not an error.
     */
    @Test
    fun `the support channel is withheld when discussions is not live`() =
        runTest {
            val presenter = createAttachedPresenter(enabled = setOf(CommunitySegment.CONTACTS))

            assertFalse(presenter.uiState.value.isSupportChannelAvailable)
        }

    /**
     * The flag has to follow the flow, not sample it once. `isSupportChannelAvailable` starts false,
     * so the withheld case alone would pass just as well on a presenter that never collected —
     * dropping the segment out from under an attached one is what separates the two.
     */
    @Test
    fun `the support channel is withdrawn when discussions stops being live`() =
        runTest {
            val liveSegments = MutableStateFlow(setOf(CommunitySegment.DISCUSSIONS))
            val presenter = createAttachedPresenter(enabled = liveSegments.value, liveSegments = liveSegments)
            assertTrue(presenter.uiState.value.isSupportChannelAvailable)

            liveSegments.value = emptySet()
            advanceUntilIdle()

            assertFalse(presenter.uiState.value.isSupportChannelAvailable)
        }

    @Test
    fun `opening the support channel navigates to it`() =
        runTest {
            val presenter = createAttachedPresenter(enabled = setOf(CommunitySegment.DISCUSSIONS))

            presenter.onAction(SupportUiAction.OnOpenSupportChannel)
            advanceUntilIdle()

            verify { navigationManager.navigate(NavRoute.SupportChannel, any(), any()) }
        }

    @Test
    fun `shutting down goes through the shutdown coordinator`() =
        runTest {
            val presenter = createAttachedPresenter(enabled = setOf(CommunitySegment.DISCUSSIONS))

            presenter.onAction(SupportUiAction.OnShutdownClick)
            advanceUntilIdle()

            verify(exactly = 1) { shutdownCoordinator.requestShutdown() }
            verify(exactly = 0) { mainPresenter.onTerminateApp() }
        }
}
