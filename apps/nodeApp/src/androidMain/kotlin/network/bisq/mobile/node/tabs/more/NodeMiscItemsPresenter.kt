package network.bisq.mobile.node.tabs.more

import bisqapps.shared.presentation.generated.resources.Res
import bisqapps.shared.presentation.generated.resources.backup
import network.bisq.mobile.domain.model.AppVariant
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.i18n.UiString
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator
import network.bisq.mobile.presentation.tabs.more.MenuItem
import network.bisq.mobile.presentation.tabs.more.MiscItemsPresenter

class NodeMiscItemsPresenter(
    communityHubService: CommunityHubService,
    mainPresenter: MainPresenter,
    shutdownCoordinator: ShutdownCoordinator,
    appVariant: AppVariant,
) : MiscItemsPresenter(communityHubService, mainPresenter, shutdownCoordinator, appVariant) {
    override fun getPaymentAccountNavRoute(): NavRoute = NavRoute.PaymentAccounts

    override fun addCustomSettings(appItems: MutableList<MenuItem>): List<MenuItem> {
        appItems.add(
            appItems.size.coerceAtMost(1),
            MenuItem(
                label = UiString("mobile.more.backupAndRestore"),
                icon = Res.drawable.backup,
                route = NavRoute.BackupAndRestore,
            ),
        )
        return appItems
    }
}
