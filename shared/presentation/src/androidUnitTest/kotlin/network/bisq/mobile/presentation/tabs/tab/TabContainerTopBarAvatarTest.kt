package network.bisq.mobile.presentation.tabs.tab

import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabContainerTopBarAvatarTest {
    @Test
    fun `the avatar is enabled on the home offerbook and trades tabs`() {
        assertTrue(isTopBarAvatarEnabled(NavRoute.TabHome))
        assertTrue(isTopBarAvatarEnabled(NavRoute.TabOfferbookMarket))
        assertTrue(isTopBarAvatarEnabled(NavRoute.TabMyTrades()))
    }

    @Test
    fun `the avatar is disabled on the More tab which already lists the profile`() {
        assertFalse(isTopBarAvatarEnabled(NavRoute.TabMiscItems))
    }

    @Test
    fun `the avatar is enabled before the tab host reports a tab`() {
        assertTrue(isTopBarAvatarEnabled(null))
    }
}
