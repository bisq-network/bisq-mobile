package network.bisq.mobile.presentation.trade.trade_detail.states.common

import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.presentation.common.ui.utils.EMPTY_STRING

/**
 * State of the main-chain "waiting for blockchain confirmation" step, shared by buyer and seller.
 *
 * @property trade the selected trade, null until one is selected.
 * @property buttonText label of the call-to-action button.
 * @property txConfirmationState progress of the block explorer lookup of the payment transaction.
 * @property blockExplorer the block explorer the lookup goes to.
 * @property balanceFromTx the formatted amount the explorer reports for the payment address.
 * @property errorMessage a lookup or amount-mismatch error to show, null when there is none.
 * @property skip whether the call-to-action skips waiting for confirmation instead of continuing.
 * @property amountNotMatchingDialogText the text of the amount-mismatch dialog, null while it is hidden.
 */
data class MainChain3bUiState(
    val trade: TradeItemPresentationModel? = null,
    val buttonText: String = EMPTY_STRING,
    val txConfirmationState: TxConfirmationState = TxConfirmationState.IDLE,
    val blockExplorer: String = EMPTY_STRING,
    val balanceFromTx: String = EMPTY_STRING,
    val errorMessage: String? = null,
    val skip: Boolean = false,
    val amountNotMatchingDialogText: String? = null,
)
