package network.bisq.mobile.presentation.common.ui.components.molecules

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.domain.utils.DeviceInfoProvider
import network.bisq.mobile.presentation.common.test_utils.MainPresenterTestFactory
import network.bisq.mobile.presentation.common.ui.animation.AnimationSettings
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.test.presentation.coroutines.PlatformPresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TopBarPresenterTest : PlatformPresentationKoinTestBase() {
    private fun device(ramBytes: Long): DeviceInfoProvider =
        object : DeviceInfoProvider {
            override fun getDeviceInfo(): String = ""

            override fun getTotalRamBytes(): Long = ramBytes
        }

    private fun animationSettings(
        userSetting: Boolean,
        applyDeviceLock: Boolean,
        ramBytes: Long,
    ): AnimationSettings {
        val settings = mockk<SettingsServiceFacade>(relaxed = true)
        every { settings.useAnimations } returns MutableStateFlow(userSetting)
        return AnimationSettings(settings, device(ramBytes), applyDeviceLock)
    }

    private fun presenter(animationSettings: AnimationSettings): TopBarPresenter =
        TopBarPresenter(
            userProfileServiceFacade = mockk(relaxed = true),
            settingsServiceFacade = mockk(relaxed = true),
            connectivityService = mockk(relaxed = true),
            animationSettings = animationSettings,
            mainPresenter = MainPresenterTestFactory.create(),
        )

    // 3GB device reports ~2.8 GiB (low-spec).
    private val lowSpecRam = 2_900_000_000L

    @Test
    fun `showAnimation follows the user setting when device is not locked`() {
        assertTrue(presenter(animationSettings(userSetting = true, applyDeviceLock = false, ramBytes = lowSpecRam)).showAnimation.value)
    }

    @Test
    fun `showAnimation is forced off on a low-spec locked device`() {
        // User setting is ON but the node-side device lock forces the avatar animation off.
        assertFalse(presenter(animationSettings(userSetting = true, applyDeviceLock = true, ramBytes = lowSpecRam)).showAnimation.value)
    }

    @Test
    fun `navigateToUserProfile opens the profile when it is not in the back stack`() {
        every { navigationManager.isInBackStack(NavRoute.UserProfile) } returns false

        presenter(animationSettings(userSetting = true, applyDeviceLock = false, ramBytes = lowSpecRam)).navigateToUserProfile()

        verify(exactly = 1) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }
        verify(exactly = 0) { navigationManager.navigateBackTo(any(), any(), any()) }
    }

    @Test
    fun `navigateToUserProfile returns to the open profile instead of stacking another`() {
        every { navigationManager.isInBackStack(NavRoute.UserProfile) } returns true

        presenter(animationSettings(userSetting = true, applyDeviceLock = false, ramBytes = lowSpecRam)).navigateToUserProfile()

        verify(exactly = 1) { navigationManager.navigateBackTo(NavRoute.UserProfile, false, any()) }
        verify(exactly = 0) { navigationManager.navigate(NavRoute.UserProfile, any(), any()) }
    }
}
