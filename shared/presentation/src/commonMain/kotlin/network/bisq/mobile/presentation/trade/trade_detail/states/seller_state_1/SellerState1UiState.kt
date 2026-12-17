package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1

import network.bisq.mobile.domain.model.account.fiat.UserDefinedFiatAccount
import network.bisq.mobile.presentation.common.ui.utils.DataEntry

/**
 * @property accounts the seller's user-defined fiat accounts offered for selection.
 * @property paymentAccountDataEntry the payment account data to send to the buyer, with its validation state.
 * @property paymentAccountName the name of the selected account, empty when none is selected.
 */
data class SellerState1UiState(
    val accounts: List<UserDefinedFiatAccount> = emptyList(),
    val paymentAccountDataEntry: DataEntry = DataEntry(),
    val paymentAccountName: String = "",
) {
    /** Index of the selected account within [accounts], or -1 when none matches [paymentAccountName]. */
    val selectedAccountIndex: Int
        get() = accounts.indexOfFirst { it.accountName == paymentAccountName }
}
