package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

import android.view.Window
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import network.bisq.mobile.test.presentation.compose.BisqComposeUiTestBase
import network.bisq.mobile.test.presentation.compose.CaptureHostWindow
import network.bisq.mobile.test.presentation.compose.isSecure
import org.junit.Test
import kotlin.test.assertTrue

class SellerState1UiTest : BisqComposeUiTestBase() {
    @Test
    fun `seller account data entry blocks screenshots`() {
        val presenter =
            mockk<SellerState1Presenter>(relaxed = true) {
                every { uiState } returns MutableStateFlow(SellerState1UiState())
                every { isSendPaymentDataEnabled } returns MutableStateFlow(true)
            }
        lateinit var window: Window

        setTestContent {
            CaptureHostWindow { window = it }
            SellerState1(presenter = presenter)
        }

        assertTrue(window.isSecure)
    }
}
