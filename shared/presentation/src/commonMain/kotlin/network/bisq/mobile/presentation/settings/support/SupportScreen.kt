package network.bisq.mobile.presentation.settings.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButtonType
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.button.LinkButton
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.ChatIcon
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.WebLinkIcon
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqHDivider
import network.bisq.mobile.presentation.common.ui.components.layout.BisqScrollScaffold
import network.bisq.mobile.presentation.common.ui.components.molecules.TopBar
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.BisqLinks
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import org.koin.compose.koinInject

@Composable
fun SupportScreen() {
    val presenter: SupportPresenter = koinInject()
    RememberPresenterLifecycle(presenter)

    val uiState by presenter.uiState.collectAsState()
    val reportUrl = uiState.reportUrl
    val isSupportChannelAvailable = uiState.isSupportChannelAvailable

    BisqScrollScaffold(
        topBar = { TopBar("mobile.more.support".i18n(), showUserAvatar = false) },
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(BisqUIConstants.Zero),
    ) {
        BisqText.H2Light("mobile.support.headline".i18n())
        BisqGap.V2()

        BisqText.BaseLight(
            text = "mobile.support.intro".i18n(),
            color = BisqTheme.colors.light_grey50,
        )
        if (isSupportChannelAvailable) {
            BisqGap.V2()
            SupportChannelLink(onClick = { presenter.onAction(SupportUiAction.OnOpenSupportChannel) })
        }
        BisqGap.V2()
        // Caption so the external links read as one named, secondary group — with or without the
        // in-app button above them.
        BisqText.SmallRegularGrey("mobile.support.communityChannels".i18n())
        Column(verticalArrangement = Arrangement.spacedBy(BisqUIConstants.Zero)) {
            SupportWeblink(
                text = "mobile.support.matrix".i18n(),
                link = BisqLinks.MATRIX,
            )
            SupportWeblink(
                text = "mobile.support.forum".i18n(),
                link = BisqLinks.FORUM,
            )
            SupportWeblink(
                text = "mobile.support.telegram".i18n(),
                link = BisqLinks.TELEGRAM,
            )
            SupportWeblink(
                text = "mobile.support.reddit".i18n(),
                link = BisqLinks.REDDIT,
            )
        }

        BisqGap.V2()

        BisqText.BaseLight(
            text = "mobile.support.learnMore".i18n(),
            color = BisqTheme.colors.light_grey50,
        )
        LinkButton(
            text = "mobile.support.wiki".i18n(),
            link = BisqLinks.BISQ_EASY_WIKI_URL,
            color = BisqTheme.colors.primary,
            padding = PaddingValues(all = BisqUIConstants.Zero),
        )

        BisqHDivider(modifier = Modifier.padding(top = BisqUIConstants.ScreenPadding2X, bottom = BisqUIConstants.ScreenPadding3X))

        // AI support
        // Not ready for release, but keep it for later

        /* BisqText.h3Light("mobile.support.ai.headline".i18n())
         BisqGap.V2()
         BisqText.baseLight(
             text = "mobile.support.ai.info".i18n() + " ",
             color = BisqTheme.colors.light_grey50,
         )
         LinkButton(
             text = "mobile.support.ai.open".i18n(),
             link = BisqLinks.BISQ_AI,
             onClick = { presenter.onOpenWebUrl(BisqLinks.BISQ_AI) },
             color = BisqTheme.colors.primary,
             padding = PaddingValues(all = BisqUIConstants.Zero),
         )

         BisqHDivider(modifier = Modifier.padding(top = BisqUIConstants.ScreenPadding2X, bottom = BisqUIConstants.ScreenPadding3X))*/

        // troubleShooting
        BisqText.H3Light("mobile.support.troubleShooting.headline".i18n())
        BisqGap.V2()
        BisqText.BaseLight(
            text = "mobile.support.troubleShooting.report".i18n() + " ",
            color = BisqTheme.colors.light_grey50,
        )
        LinkButton(
            text = "mobile.support.troubleShooting.github".i18n(),
            link = reportUrl,
            color = BisqTheme.colors.primary,
            padding = PaddingValues(all = BisqUIConstants.Zero),
        )

        // Restart / Shutdown is only supported on Android
        if (!presenter.isIOS()) {
            BisqHDivider(modifier = Modifier.padding(top = BisqUIConstants.ScreenPadding2X, bottom = BisqUIConstants.ScreenPadding3X))

            // connectivity
            BisqText.H3Light("mobile.support.connectivity.headline".i18n())
            BisqGap.V2()
            BisqText.BaseLight(
                text = "mobile.support.connectivity.info".i18n(),
                color = BisqTheme.colors.light_grey50,
            )
            BisqGap.V1()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.spacedBy(
                        BisqUIConstants.ScreenPadding,
                        Alignment.CenterHorizontally,
                    ),
            ) {
                BisqButton(
                    text = "mobile.support.connectivity.restart".i18n(),
                    onClick = { presenter.onAction(SupportUiAction.OnRestartApp) },
                    type = BisqButtonType.Outline,
                )
                BisqButton(
                    text = "mobile.support.connectivity.shutdown".i18n(),
                    onClick = { presenter.onAction(SupportUiAction.OnShutdownClick) },
                    type = BisqButtonType.Outline,
                )
            }
        }
    }
}

/**
 * The in-app Support channel — the one route that stays in the app, so it gets button affordance
 * the external links deliberately lack: `Outline` is what this screen already uses for real actions
 * (Restart/Shutdown), while grey underline is its vocabulary for passive links. Not a
 * [SupportWeblink] — there is no URL to open, so there is no leaving-the-app confirmation to show.
 */
@Composable
fun SupportChannelLink(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BisqButton(
        modifier = modifier,
        text = "mobile.community.support.openChannel".i18n(),
        onClick = onClick,
        type = BisqButtonType.Outline,
        fullWidth = true,
        leftIcon = { ChatIcon(modifier = Modifier.size(32.dp)) },
    )
}

@Composable
fun SupportWeblink(
    text: String,
    link: String,
    onClick: (() -> Unit)? = null,
) {
    LinkButton(
        text,
        link = link,
        onClick = onClick,
        leftIcon = { WebLinkIcon(modifier = Modifier.size(16.dp).alpha(0.5f)) },
        color = BisqTheme.colors.mid_grey20,
        padding =
            PaddingValues(
                horizontal = BisqUIConstants.ScreenPaddingHalf,
                vertical = BisqUIConstants.Zero,
            ),
    )
}
