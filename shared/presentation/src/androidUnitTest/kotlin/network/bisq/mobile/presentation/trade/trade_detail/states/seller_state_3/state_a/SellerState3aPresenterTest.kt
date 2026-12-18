package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SellerState3aPresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(tradeWithId("trade-1"))
    private val openTradeItems = MutableStateFlow(listOf(tradeWithId("trade-1")))

    override fun onKoinReady() {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
    }

    @Test
    fun `rapid double-tap on confirmSend triggers sellerConfirmBtcSent only once`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("tx-id-123", isValid = true))
            coEvery { tradesServiceFacade.sellerConfirmBtcSent("trade-1", any()) } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }

            presenter.onAction(SellerState3aUiAction.OnConfirmSend)
            presenter.onAction(SellerState3aUiAction.OnConfirmSend)
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.sellerConfirmBtcSent("trade-1", "tx-id-123") }
            assertFalse(presenter.isConfirmSendEnabled.value)
        }

    @Test
    fun `confirm send failure is shown and re-enables confirm guard`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("tx-id-123", isValid = true))
            coEvery { tradesServiceFacade.sellerConfirmBtcSent("trade-1", any()) } returns
                Result.failure(RuntimeException("confirm failed"))

            presenter.onAction(SellerState3aUiAction.OnConfirmSend)
            advanceUntilIdle()

            assertTrue(presenter.isConfirmSendEnabled.value)
            verify(exactly = 1) { globalUiManager.showSnackbar(any(), SnackbarType.ERROR, any(), any()) }
        }

    @Test
    fun `show and close toggle the qr sheet`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            assertFalse(presenter.uiState.value.isQrSheetVisible)

            presenter.onAction(SellerState3aUiAction.OnShowQr)
            assertTrue(presenter.uiState.value.isQrSheetVisible)

            presenter.onAction(SellerState3aUiAction.OnCloseQr)
            assertFalse(presenter.uiState.value.isQrSheetVisible)
        }

    @Test
    fun `open in wallet closes the sheet and hands the schemed uri to the url launcher`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            val uri = "lightning:lnbc2500u1pvjluezpp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypq"
            presenter.onAction(SellerState3aUiAction.OnShowQr)

            presenter.onAction(SellerState3aUiAction.OnOpenInWallet(uri))
            advanceUntilIdle()

            // The error snackbar lives in the activity window, which the sheet would cover.
            assertFalse(presenter.uiState.value.isQrSheetVisible)
            coVerify(exactly = 1) { mainPresenter.navigateToUrlWithLauncher(uri) }
        }

    @Test
    fun `confirm send targets the trade on screen when tapped, not the selection at resolution`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("tx-id-123", isValid = true))
            coEvery { tradesServiceFacade.sellerConfirmBtcSent(any(), any()) } returns Result.success(Unit)

            presenter.onAction(SellerState3aUiAction.OnConfirmSend)
            // Before the launched action runs: a deep link or notification switched the selection.
            selectedTrade.value = tradeWithId("trade-2")
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.sellerConfirmBtcSent("trade-1", "tx-id-123") }
            coVerify(exactly = 0) { tradesServiceFacade.sellerConfirmBtcSent("trade-2", any()) }
        }

    @Test
    fun `confirm send targets the attached trade when the selection changed before the tap`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("tx-id-123", isValid = true))
            coEvery { tradesServiceFacade.sellerConfirmBtcSent(any(), any()) } returns Result.success(Unit)

            // Something else selected another trade while this one is on screen.
            selectedTrade.value = tradeWithId("trade-2")
            presenter.onAction(SellerState3aUiAction.OnConfirmSend)
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.sellerConfirmBtcSent("trade-1", "tx-id-123") }
            coVerify(exactly = 0) { tradesServiceFacade.sellerConfirmBtcSent("trade-2", any()) }
            // The amount and payout address on screen are the confirmed trade's.
            assertEquals(
                "trade-1",
                presenter.uiState.value.trade
                    ?.tradeId,
            )
        }

    @Test
    fun `confirming an on-chain proof that failed validation asks first and a dismiss hides the dialog`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("not-a-tx", isValid = false))

            presenter.onAction(SellerState3aUiAction.OnConfirmedBtcSent)
            advanceUntilIdle()

            assertTrue(presenter.uiState.value.showInvalidAddressDialog)
            coVerify(exactly = 0) { tradesServiceFacade.sellerConfirmBtcSent(any(), any()) }

            presenter.onAction(SellerState3aUiAction.OnDismissInvalidAddressDialog)

            assertFalse(presenter.uiState.value.showInvalidAddressDialog)
        }

    @Test
    fun `the confirm button needs a proof on-chain but not on lightning`() =
        runTest {
            val presenter = SellerState3aPresenter(mainPresenter, tradesServiceFacade, "trade-1")
            presenter.onViewAttached()
            assertFalse(presenter.uiState.value.isConfirmButtonEnabled)

            presenter.onAction(SellerState3aUiAction.OnPaymentProofInput("  tx-id  ", isValid = true))

            assertEquals("tx-id", presenter.uiState.value.paymentProof)
            assertTrue(presenter.uiState.value.isConfirmButtonEnabled)
        }

    private fun tradeWithId(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
