package network.bisq.mobile.presentation.tabs.more

import network.bisq.mobile.i18n.UiString
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import org.jetbrains.compose.resources.DrawableResource

data class MiscItemsUiState(
    val sections: List<MenuSection> = emptyList(),
)

data class MenuSection(
    val title: UiString,
    val items: List<MenuItem>,
)

/** A row of the More tab; tapping it dispatches [action]. */
data class MenuItem(
    val label: UiString,
    val icon: DrawableResource,
    val action: MiscItemsUiAction,
) {
    constructor(
        label: UiString,
        icon: DrawableResource,
        route: NavRoute,
    ) : this(label, icon, MiscItemsUiAction.OnMenuItemClick(route))

    /** Where the row navigates to, or null when it runs an action in place. */
    val route: NavRoute?
        get() = (action as? MiscItemsUiAction.OnMenuItemClick)?.route
}
