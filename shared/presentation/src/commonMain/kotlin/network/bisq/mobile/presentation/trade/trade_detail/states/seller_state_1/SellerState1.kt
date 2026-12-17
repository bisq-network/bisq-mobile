@file:Suppress("ktlint:compose:vm-forwarding-check")

package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.tooling.preview.Preview
import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccount
import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccountPayload
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqDropdown
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqTextFieldV0
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.security.SecureScreenEffect
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.utils.DataEntry
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle

@Composable
fun SellerState1(
    presenter: SellerState1Presenter,
) {
    RememberPresenterLifecycle(presenter)
    SecureScreenEffect()

    val uiState by presenter.uiState.collectAsState()
    val isSendPaymentDataEnabled by presenter.isSendPaymentDataEnabled.collectAsState()

    SellerState1Content(
        uiState = uiState,
        isSendPaymentDataEnabled = isSendPaymentDataEnabled,
        onAction = presenter::onAction,
    )
}

@Composable
fun SellerState1Content(
    uiState: SellerState1UiState,
    onAction: (SellerState1UiAction) -> Unit,
    isSendPaymentDataEnabled: Boolean = true,
) {
    val accounts = uiState.accounts
    val paymentAccountDataEntry = uiState.paymentAccountDataEntry
    Column {
        BisqGap.V1()
        BisqText.H5Light("bisqEasy.tradeState.info.seller.phase1.headline".i18n()) // Send your payment account data to the buyer

        BisqGap.V1()
        BisqText.BaseLightGrey(
            "bisqEasy.tradeState.info.seller.phase1.accountData.prompt".i18n(), // Fill in your payment account data. E.g. IBAN, BIC and account owner name
        )

        BisqGap.V1()
        if (accounts.isNotEmpty()) {
            BisqDropdown(
                options = accounts.map { it.accountName },
                selectedIndex = uiState.selectedAccountIndex,
                onOptionSelect = { onAction(SellerState1UiAction.OnAccountSelect(it)) },
                label = "paymentAccounts.headline".i18n(),
            )
        }
        BisqTextFieldV0(
            label = "bisqEasy.tradeState.info.seller.phase1.accountData".i18n(), // My payment account data
            value = paymentAccountDataEntry.value,
            onValueChange = { onAction(SellerState1UiAction.OnPaymentDataInput(it)) },
            minLines = 2,
            isError = paymentAccountDataEntry.errorMessage != null,
            bottomMessage = paymentAccountDataEntry.errorMessage,
        )

        BisqGap.V1()
        BisqButton(
            text = "bisqEasy.tradeState.info.seller.phase1.buttonText".i18n(), // Send account data
            onClick = { onAction(SellerState1UiAction.OnSendPaymentData) },
            disabled =
                !isSendPaymentDataEnabled ||
                    paymentAccountDataEntry.errorMessage != null ||
                    paymentAccountDataEntry.value.isEmpty(),
        )
    }
}

@Preview
@Composable
private fun SellerState1_WithAccountsAndDataPreview() {
    val sampleAccounts =
        listOf(
            UserDefinedFiatAccount(
                accountName = "PayPal Account",
                accountPayload =
                    UserDefinedFiatAccountPayload(
                        accountData = "user@example.com",
                        paymentMethodName = "PayPal",
                    ),
            ),
            UserDefinedFiatAccount(
                accountName = "Bank Transfer",
                accountPayload =
                    UserDefinedFiatAccountPayload(
                        accountData = "IBAN: DE89370400440532013000",
                        paymentMethodName = "Bank Transfer",
                    ),
            ),
            UserDefinedFiatAccount(
                accountName = "Revolut",
                accountPayload =
                    UserDefinedFiatAccountPayload(
                        accountData = "+1234567890",
                        paymentMethodName = "Revolut",
                    ),
            ),
        )

    BisqTheme.Preview {
        SellerState1Content(
            uiState =
                SellerState1UiState(
                    accounts = sampleAccounts,
                    paymentAccountDataEntry = DataEntry(value = "user@example.com"),
                    paymentAccountName = sampleAccounts[0].accountName,
                ),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun SellerState1_WithAccountsEmptyDataPreview() {
    val sampleAccounts =
        listOf(
            UserDefinedFiatAccount(
                accountName = "PayPal Account",
                accountPayload =
                    UserDefinedFiatAccountPayload(
                        accountData = "user@example.com",
                        paymentMethodName = "PayPal",
                    ),
            ),
            UserDefinedFiatAccount(
                accountName = "Bank Transfer",
                accountPayload =
                    UserDefinedFiatAccountPayload(
                        accountData = "IBAN: DE89370400440532013000",
                        paymentMethodName = "Bank Transfer",
                    ),
            ),
        )

    BisqTheme.Preview {
        SellerState1Content(
            uiState =
                SellerState1UiState(
                    accounts = sampleAccounts,
                    paymentAccountDataEntry = DataEntry(),
                    paymentAccountName = sampleAccounts[0].accountName,
                ),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun SellerState1_NoAccountsPreview() {
    BisqTheme.Preview {
        SellerState1Content(
            uiState =
                SellerState1UiState(
                    accounts = emptyList(),
                    paymentAccountDataEntry = DataEntry(),
                    paymentAccountName = "",
                ),
            onAction = {},
        )
    }
}
