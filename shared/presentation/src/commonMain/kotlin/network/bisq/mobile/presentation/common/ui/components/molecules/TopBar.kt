package network.bisq.mobile.presentation.common.ui.components.molecules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.service.network.ConnectivityService
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.presentation.common.ui.base.ViewPresenter
import network.bisq.mobile.presentation.common.ui.components.BackHandler
import network.bisq.mobile.presentation.common.ui.components.atoms.AutoResizeText
import network.bisq.mobile.presentation.common.ui.components.atoms.debouncedClickable
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.BisqLogoSmall
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.MyUserProfileIcon
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.navigation.manager.NavigationManager
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import org.koin.compose.koinInject

interface ITopBarPresenter : ViewPresenter {
    val userProfileIcon: StateFlow<PlatformImage?>
    val userProfile: StateFlow<UserProfileVO?>
    val showAnimation: StateFlow<Boolean>
    val connectivityStatus: StateFlow<ConnectivityService.ConnectivityStatus>

    fun navigateToUserProfile()
}

/**
 * Stateful TopBar with dependencies - for production use
 * @param avatarEnabled whether a tap on the avatar opens the user profile. Pass a value derived from
 * observed state only: a value read from the navigation controller during composition is not tracked,
 * so the avatar would keep whatever answer it got at its last recomposition.
 * @param extraActions will be rendered before user avatar
 */
@Composable
fun TopBar(
    title: String = "",
    isHome: Boolean = false,
    backBehavior: (() -> Unit)? = null,
    showUserAvatar: Boolean = true,
    avatarEnabled: Boolean = true,
    extraActions: @Composable (RowScope.() -> Unit)? = null,
) {
    val navigationManager: NavigationManager = koinInject()
    val presenter: ITopBarPresenter = koinInject()
    RememberPresenterLifecycle(presenter)

    val showAnimation by presenter.showAnimation.collectAsState()
    val userProfile by presenter.userProfile.collectAsState()
    val userProfileIcon by presenter.userProfileIcon.collectAsState()

    TopBarContent(
        title = title,
        isHome = isHome,
        showBackButton = navigationManager.showBackButton(),
        onBackClick = { presenter.onMainBackNavigation() },
        showUserAvatar = showUserAvatar,
        userProfile = userProfile,
        userProfileIcon = userProfileIcon,
        connectivityStatusFlow = presenter.connectivityStatus,
        showAnimation = showAnimation,
        avatarEnabled = avatarEnabled,
        onAvatarClick = { presenter.navigateToUserProfile() },
        extraActions = extraActions,
    )

    if (backBehavior != null) {
        BackHandler(onBackPress = { backBehavior.invoke() })
    }
}

/**
 * Stateless TopBar content - for previews and testing
 * @param extraActions will be rendered before user avatar
 * @param connectivityStatusFlow StateFlow for connectivity status (for production use)
 * @param connectivityStatus Static connectivity status (for previews only, ignored if connectivityStatusFlow is provided)
 */
@OptIn(ExperimentalMaterial3Api::class)
@ExcludeFromCoverage
@Composable
fun TopBarContent(
    title: String = "",
    isHome: Boolean = false,
    showBackButton: Boolean = false,
    onBackClick: () -> Unit = {},
    showUserAvatar: Boolean = true,
    userProfile: UserProfileVO? = null,
    userProfileIcon: PlatformImage? = null,
    connectivityStatusFlow: StateFlow<ConnectivityService.ConnectivityStatus>? = null,
    connectivityStatus: ConnectivityService.ConnectivityStatus = ConnectivityService.ConnectivityStatus.CONNECTED_AND_DATA_RECEIVED,
    showAnimation: Boolean = false,
    avatarEnabled: Boolean = true,
    onAvatarClick: () -> Unit = {},
    extraActions: @Composable (RowScope.() -> Unit)? = null,
) {
    // Collect the flow if provided, otherwise use the static value (for previews)
    val currentConnectivityStatus = connectivityStatusFlow?.collectAsState()?.value ?: connectivityStatus
    TopAppBar(
        navigationIcon = {
            if (showBackButton) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = BisqTheme.colors.mid_grey30,
                    )
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = BisqTheme.colors.backgroundColor,
            ),
        title = {
            if (isHome) {
                BisqLogoSmall(modifier = Modifier.height(34.dp))
            } else {
                // we will allow overflow to 2 lines here, for better accessibility
                AutoResizeText(
                    text = title,
                    textStyle = BisqTheme.typography.h4Regular,
                    color = BisqTheme.colors.white,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                )
            }
        },
        actions = {
            Row(
                modifier = Modifier.padding(end = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (extraActions != null) {
                    extraActions()
                }

                if (showUserAvatar) {
                    val userIconModifier =
                        Modifier
                            .size(BisqUIConstants.topBarAvatarSize)
                            .debouncedClickable(enabled = avatarEnabled) {
                                onAvatarClick()
                            }.semantics { contentDescription = "top_bar_avatar" }

                    BisqGap.H1()
                    MyUserProfileIcon(
                        userProfile,
                        userProfileIcon,
                        modifier = userIconModifier,
                        connectivityStatus = currentConnectivityStatus,
                        showAnimations = showAnimation,
                    )
                }
            }
        },
    )
}

@Preview
@Composable
private fun TopBarContent_HomePreview() {
    BisqTheme.Preview {
        TopBarContent(
            title = "",
            isHome = true,
            showBackButton = false,
            showUserAvatar = true,
        )
    }
}

@Preview
@Composable
private fun TopBarContent_WithTitlePreview() {
    BisqTheme.Preview {
        TopBarContent(
            title = "Payment Accounts",
            isHome = false,
            showBackButton = true,
            showUserAvatar = true,
        )
    }
}

@Preview
@Composable
private fun TopBarContent_WithBackButtonPreview() {
    BisqTheme.Preview {
        TopBarContent(
            title = "Settings",
            isHome = false,
            showBackButton = true,
            showUserAvatar = true,
        )
    }
}

@Preview
@Composable
private fun TopBarContent_LongTitlePreview() {
    BisqTheme.Preview {
        TopBarContent(
            title = "This is a Very Long Title That Should Wrap to Multiple Lines",
            isHome = false,
            showBackButton = true,
            showUserAvatar = true,
        )
    }
}

@Preview
@Composable
private fun TopBarContent_NoAvatarPreview() {
    BisqTheme.Preview {
        TopBarContent(
            title = "Private Trades",
            isHome = false,
            showBackButton = true,
            showUserAvatar = false,
        )
    }
}
