package network.bisq.mobile.presentation.common.ui.components.molecules

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.service.network.ConnectivityService
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.utils.DeviceInfoProvider
import network.bisq.mobile.presentation.common.test_utils.MainPresenterTestFactory
import network.bisq.mobile.presentation.common.ui.animation.AnimationSettings
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.common.ui.navigation.TabNavRoute
import network.bisq.mobile.presentation.tabs.tab.isTopBarAvatarEnabled
import network.bisq.mobile.test.presentation.compose.PlatformPresentationKoinComposeTestBase
import org.junit.Test
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * The stateful [TopBar] with the real [TopBarPresenter]: a tap on the avatar must open the user
 * profile whenever the avatar is enabled, whatever the root back stack reports at composition time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopBarUiTest : PlatformPresentationKoinComposeTestBase() {
    override fun additionalModules(): List<Module> =
        listOf(
            module {
                single<ITopBarPresenter> { topBarPresenter() }
            },
        )

    override fun onKoinReady() {
        every { navigationManager.isInBackStack(any()) } returns false
    }

    private fun topBarPresenter(): TopBarPresenter {
        val userProfileServiceFacade = mockk<UserProfileServiceFacade>(relaxed = true)
        every { userProfileServiceFacade.selectedUserProfile } returns MutableStateFlow(null)
        every { userProfileServiceFacade.selectedUserProfileIcon } returns MutableStateFlow(null)
        val connectivityService = mockk<ConnectivityService>(relaxed = true)
        every { connectivityService.status } returns
            MutableStateFlow(ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED)
        val settings = mockk<SettingsServiceFacade>(relaxed = true)
        every { settings.useAnimations } returns MutableStateFlow(false)
        val device =
            object : DeviceInfoProvider {
                override fun getDeviceInfo(): String = ""

                override fun getTotalRamBytes(): Long = 8_000_000_000L
            }
        return TopBarPresenter(
            userProfileServiceFacade = userProfileServiceFacade,
            settingsServiceFacade = settings,
            connectivityService = connectivityService,
            animationSettings = AnimationSettings(settings, device, applyDeviceLock = false),
            mainPresenter = MainPresenterTestFactory.create(),
        )
    }

    private fun clickAvatar() {
        composeTestRule.onNodeWithContentDescription("top_bar_avatar").performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun `the avatar opens the profile while the root back stack does not report the main screen`() {
        // The root back stack is read outside snapshot state, so it can lag behind what is shown:
        // the avatar must not depend on it.
        every { navigationManager.isAtMainScreen() } returns false

        setTestContent { TopBar(isHome = true) }
        clickAvatar()

        verify(exactly = 1) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }
    }

    @Test
    fun `a disabled avatar ignores the tap`() {
        setTestContent { TopBar(isHome = true, avatarEnabled = false) }
        clickAvatar()

        verify(exactly = 0) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }
    }

    @Test
    fun `a hidden avatar is not rendered`() {
        setTestContent { TopBar(title = "Title", showUserAvatar = false) }

        composeTestRule.onNodeWithContentDescription("top_bar_avatar").assertDoesNotExist()
    }

    @Test
    fun `the tab rule disables the avatar on the More tab and re-enables it on leaving`() {
        val currentTab = MutableStateFlow<TabNavRoute?>(NavRoute.TabMiscItems)
        setTestContent {
            val tab by currentTab.collectAsState()
            TopBar(avatarEnabled = isTopBarAvatarEnabled(tab))
        }

        clickAvatar()
        verify(exactly = 0) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }

        currentTab.value = NavRoute.TabHome
        composeTestRule.waitForIdle()
        clickAvatar()
        verify(exactly = 1) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }
    }
}
