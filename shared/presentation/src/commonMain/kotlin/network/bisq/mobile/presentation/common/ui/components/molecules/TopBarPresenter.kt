package network.bisq.mobile.presentation.common.ui.components.molecules

import kotlinx.coroutines.flow.StateFlow
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.service.network.ConnectivityService
import network.bisq.mobile.data.service.settings.SettingsServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.presentation.common.ui.animation.AnimationSettings
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter

open class TopBarPresenter(
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val settingsServiceFacade: SettingsServiceFacade,
    protected val connectivityService: ConnectivityService,
    private val animationSettings: AnimationSettings,
    mainPresenter: MainPresenter,
) : BasePresenter(mainPresenter),
    ITopBarPresenter {
    override val userProfile: StateFlow<UserProfileVO?> get() = userProfileServiceFacade.selectedUserProfile
    override val userProfileIcon: StateFlow<PlatformImage?> get() = userProfileServiceFacade.selectedUserProfileIcon

    // Effective flag (user setting AND device not low-spec) so the avatar honours the device lock. #1293
    override val showAnimation: StateFlow<Boolean> get() = animationSettings.enabled

    override val connectivityStatus: StateFlow<ConnectivityService.ConnectivityStatus>
        get() = connectivityService.status

    // The profile is reachable from the avatar on many screens: return to an open profile rather than
    // stacking another one on top of the screens opened from it.
    override fun navigateToUserProfile() {
        if (navigationManager.isInBackStack(NavRoute.UserProfile)) {
            navigateBackTo(NavRoute.UserProfile)
        } else {
            navigateTo(NavRoute.UserProfile) { it.launchSingleTop = true }
        }
    }
}
