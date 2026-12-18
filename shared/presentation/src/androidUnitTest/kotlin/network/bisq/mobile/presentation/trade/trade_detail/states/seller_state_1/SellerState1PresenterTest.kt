package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.accounts.UserDefinedAccountsServiceFacade
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccount
import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccountPayload
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.test.presentation.coroutines.PresentationKoinTestBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SellerState1PresenterTest : PresentationKoinTestBase() {
    private val mainPresenter: MainPresenter = mockk(relaxed = true)
    private val tradesServiceFacade: TradesServiceFacade = mockk(relaxed = true)
    private val selectedTrade = MutableStateFlow<TradeItemPresentationModel?>(tradeWithId("trade-1"))
    private val openTradeItems = MutableStateFlow(listOf(tradeWithId("trade-1")))
    private val userDefinedAccountsServiceFacade: UserDefinedAccountsServiceFacade = mockk(relaxed = true)

    override fun onKoinReady() {
        every { tradesServiceFacade.selectedTrade } returns selectedTrade
        every { tradesServiceFacade.openTradeItems } returns openTradeItems
        coEvery { userDefinedAccountsServiceFacade.getAccounts() } returns Result.success(emptyList())
    }

    @Test
    fun `rapid double-tap on onSendPaymentData triggers sellerSendsPaymentAccount only once`() =
        runTest {
            val presenter =
                SellerState1Presenter(
                    mainPresenter,
                    tradesServiceFacade,
                    userDefinedAccountsServiceFacade,
                    "trade-1",
                )
            presenter.onViewAttached()
            presenter.onAction(SellerState1UiAction.OnPaymentDataInput("IBAN DE89370400440532013000"))
            coEvery { tradesServiceFacade.sellerSendsPaymentAccount("trade-1", any()) } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }

            presenter.onAction(SellerState1UiAction.OnSendPaymentData)
            presenter.onAction(SellerState1UiAction.OnSendPaymentData)
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.sellerSendsPaymentAccount("trade-1", any()) }
            assertFalse(presenter.isSendPaymentDataEnabled.value)
        }

    @Test
    fun `failure path re-enables send button for retry`() =
        runTest {
            val presenter =
                SellerState1Presenter(
                    mainPresenter,
                    tradesServiceFacade,
                    userDefinedAccountsServiceFacade,
                    "trade-1",
                )
            presenter.onViewAttached()
            presenter.onAction(SellerState1UiAction.OnPaymentDataInput("IBAN DE89370400440532013000"))
            coEvery { tradesServiceFacade.sellerSendsPaymentAccount("trade-1", any()) } returns
                Result.failure(RuntimeException("network error"))

            presenter.onAction(SellerState1UiAction.OnSendPaymentData)
            advanceUntilIdle()

            assertTrue(presenter.isSendPaymentDataEnabled.value)
        }

    @Test
    fun `a send cancelled by a detach re-enables the button`() =
        runTest {
            val presenter = SellerState1Presenter(mainPresenter, tradesServiceFacade, userDefinedAccountsServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState1UiAction.OnPaymentDataInput("IBAN DE89370400440532013000"))
            coEvery { tradesServiceFacade.sellerSendsPaymentAccount("trade-1", any()) } coAnswers {
                delay(Long.MAX_VALUE)
                Result.success(Unit)
            }
            presenter.onAction(SellerState1UiAction.OnSendPaymentData)
            runCurrent()

            presenter.onViewUnattaching()
            advanceUntilIdle()

            assertTrue(presenter.isSendPaymentDataEnabled.value)
        }

    @Test
    fun `send payment data targets the trade on screen when tapped, not the selection at resolution`() =
        runTest {
            val presenter = SellerState1Presenter(mainPresenter, tradesServiceFacade, userDefinedAccountsServiceFacade, "trade-1")
            presenter.onViewAttached()
            presenter.onAction(SellerState1UiAction.OnPaymentDataInput("IBAN DE89370400440532013000"))
            coEvery { tradesServiceFacade.sellerSendsPaymentAccount(any(), any()) } returns Result.success(Unit)

            presenter.onAction(SellerState1UiAction.OnSendPaymentData)
            // Before the launched action runs: a deep link or notification switched the selection.
            selectedTrade.value = tradeWithId("trade-2")
            advanceUntilIdle()

            coVerify(exactly = 1) { tradesServiceFacade.sellerSendsPaymentAccount("trade-1", any()) }
            coVerify(exactly = 0) { tradesServiceFacade.sellerSendsPaymentAccount("trade-2", any()) }
        }

    @Test
    fun `selecting an account fills its name and payment data into the state`() =
        runTest {
            val account =
                UserDefinedFiatAccount(
                    accountName = "Bank",
                    accountPayload = UserDefinedFiatAccountPayload(accountData = "IBAN DE89", paymentMethodName = "SEPA"),
                )
            coEvery { userDefinedAccountsServiceFacade.getAccounts() } returns Result.success(listOf(account, account.copy(accountName = "Other")))
            val presenter = SellerState1Presenter(mainPresenter, tradesServiceFacade, userDefinedAccountsServiceFacade, "trade-1")
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(SellerState1UiAction.OnAccountSelect(1))

            assertEquals("Other", presenter.uiState.value.paymentAccountName)
            assertEquals("IBAN DE89", presenter.uiState.value.paymentAccountDataEntry.value)
            assertEquals(1, presenter.uiState.value.selectedAccountIndex)
        }

    @Test
    fun `selecting an index outside the accounts changes nothing`() =
        runTest {
            val presenter = SellerState1Presenter(mainPresenter, tradesServiceFacade, userDefinedAccountsServiceFacade, "trade-1")
            presenter.onViewAttached()
            advanceUntilIdle()

            presenter.onAction(SellerState1UiAction.OnAccountSelect(3))

            assertEquals("", presenter.uiState.value.paymentAccountName)
            assertEquals("", presenter.uiState.value.paymentAccountDataEntry.value)
        }

    private fun tradeWithId(id: String): TradeItemPresentationModel = mockk(relaxed = true) { every { tradeId } returns id }
}
