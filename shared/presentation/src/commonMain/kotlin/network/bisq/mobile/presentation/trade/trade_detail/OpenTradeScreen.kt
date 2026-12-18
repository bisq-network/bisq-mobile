package network.bisq.mobile.presentation.trade.trade_detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import network.bisq.mobile.data.replicated.offer.DirectionEnumExtensions.isBuy
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.BarcodeScannerView
import network.bisq.mobile.presentation.common.ui.components.LoadingState
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButton
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqButtonType
import network.bisq.mobile.presentation.common.ui.components.atoms.BisqText
import network.bisq.mobile.presentation.common.ui.components.atoms.layout.BisqGap
import network.bisq.mobile.presentation.common.ui.components.layout.BisqStaticScaffold
import network.bisq.mobile.presentation.common.ui.components.molecules.TopBar
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.ConfirmationDialog
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.WarningConfirmationDialog
import network.bisq.mobile.presentation.common.ui.components.molecules.inputfield.PaymentProofType
import network.bisq.mobile.presentation.common.ui.components.organisms.chat.UndoIgnoreDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.dialogs.BisqGeneralErrorDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.CancelTradeDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.CloseTradeDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.InvalidAddressConfirmationDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.InvalidPaymentProofConfirmationDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.OpenMediationDialog
import network.bisq.mobile.presentation.common.ui.components.organisms.trades.OtherAmountWarningDialog
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.theme.BisqUIConstants
import network.bisq.mobile.presentation.common.ui.utils.EMPTY_STRING
import network.bisq.mobile.presentation.common.ui.utils.RememberPresenterLifecycle
import network.bisq.mobile.presentation.common.ui.utils.spaceBetweenWithMin
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aUiAction
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4UiAction
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aUiAction
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

/**
 * Keyed on [tradeId]: the same screen can be handed another trade while it stays composed, and every
 * presenter below, the dialogs they hold open and the trade each one bound when it attached belong to the
 * trade the screen was showing. A new trade gets them all new.
 */
@Composable
fun OpenTradeScreen(tradeId: String) {
    key(tradeId) {
        OpenTradeContent(tradeId)
    }
}

@Composable
private fun OpenTradeContent(tradeId: String) {
    val presenter: OpenTradePresenter = koinInject { parametersOf(tradeId) }
    val headerPresenter: TradeDetailsHeaderPresenter = koinInject { parametersOf(tradeId) }
    val buyerState1aPresenter = presenter.tradeFlowPresenter.tradeStatesProvider.buyerState1aPresenter
    val sellerState3aPresenter = presenter.tradeFlowPresenter.tradeStatesProvider.sellerState3aPresenter
    val state4Presenter = presenter.tradeFlowPresenter.state4Presenter

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    RememberPresenterLifecycle(presenter)
    LaunchedEffect(presenter, tradeId) {
        presenter.initialize(tradeId, scrollState, scope)
    }

    val focusManager = LocalFocusManager.current

    val uiState by presenter.uiState.collectAsState()
    val isUndoIgnoreEnabled by presenter.isUndoIgnoreEnabled.collectAsState()
    val headerUiState by headerPresenter.uiState.collectAsState()

    val buyerState1aUi by buyerState1aPresenter.uiState.collectAsState()
    val sellerState3aUi by sellerState3aPresenter.uiState.collectAsState()
    val state4Ui by state4Presenter.uiState.collectAsState()

    val shouldBlurBg by remember {
        derivedStateOf {
            headerUiState.showInterruptionConfirmationDialog ||
                headerUiState.showMediationConfirmationDialog ||
                headerUiState.mediationError.isNotBlank() ||
                buyerState1aUi.showInvalidAddressDialog ||
                buyerState1aUi.showOtherAmountWarning ||
                sellerState3aUi.showInvalidAddressDialog ||
                state4Ui.showCloseTradeDialog ||
                uiState.showUndoIgnoreDialog
        }
    }

    BisqStaticScaffold(
        topBar = {
            TopBar(
                "mobile.bisqEasy.openTrades.title".i18n(
                    uiState.trade?.shortTradeId ?: "",
                ),
                backBehavior = {
                    when {
                        buyerState1aUi.showBarcodeView -> buyerState1aPresenter.onAction(BuyerState1aUiAction.OnBarcodeDismiss)
                        else -> presenter.onAction(OpenTradeUiAction.OnBackPressed)
                    }
                },
            )
        },
        shouldBlurBg = shouldBlurBg,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = MutableInteractionSource(),
                        indication = null,
                    ) {
                        focusManager.clearFocus()
                    },
        ) {
            // initialize() waits out an open-trades sync that can still be arriving after a cold-start
            // deep link, so the trade is null for a moment before it resolves or the not-found dialog
            // takes over. Outside the scrolling Column: LoadingState fills its parent, which needs the
            // bounded height only the Box has. The Column renders nothing meanwhile.
            if (uiState.trade == null && !uiState.showTradeNotFoundDialog) {
                LoadingState()
            }

            Column(
                modifier =
                    Modifier
                        .verticalScroll(scrollState)
                        .fillMaxSize(),
            ) {
                if (uiState.trade != null) {
                    TradeDetailsHeader(presenter = headerPresenter)

                    if (uiState.isUserIgnored) {
                        BisqGap.V2()
                        Row(
                            horizontalArrangement = Arrangement.spaceBetweenWithMin(BisqUIConstants.ScreenPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BisqText.BaseRegular(
                                modifier = Modifier.weight(1f),
                                text = "mobile.bisqEasy.openTrades.warnIgnoredUser".i18n(),
                                color = BisqTheme.colors.warning,
                            )
                            BisqButton(
                                text = "user.profileCard.userActions.undoIgnore".i18n(),
                                type = BisqButtonType.GreyOutline,
                                padding =
                                    PaddingValues(
                                        horizontal = BisqUIConstants.ScreenPaddingHalf,
                                        vertical = BisqUIConstants.ScreenPaddingHalf,
                                    ),
                                disabled = !isUndoIgnoreEnabled,
                                onClick = { presenter.onAction(OpenTradeUiAction.OnOpenUndoIgnoreDialog) },
                            )
                        }
                    }

                    if (uiState.isInMediation) {
                        BisqGap.V2()
                        MediationBanner(
                            showSupportChannel = uiState.isSupportChannelAvailable,
                            onOpenSupportChannel = { presenter.onAction(OpenTradeUiAction.OnOpenSupportChannel) },
                        )
                    }

                    TradeOutOfSyncPane(
                        uiState = uiState,
                        onAction = presenter::onAction,
                        onReportToMediator = { headerPresenter.onAction(TradeDetailsHeaderUiAction.OpenMediationConfirmationDialog) },
                    )

                    if (uiState.isTradeAbortedBoxVisible) {
                        BisqGap.V2()
                        InterruptedTradePane(
                            tradeId = tradeId,
                            showSupportChannel = uiState.isSupportChannelAvailable,
                            onOpenSupportChannel = { presenter.onAction(OpenTradeUiAction.OnOpenSupportChannel) },
                        )
                    }

                    if (uiState.isTradeProcessBoxVisible) {
                        BisqGap.V2()
                        TradeFlowPane(presenter.tradeFlowPresenter)
                    }

                    BisqGap.V2()

                    TradeChatRow(
                        selectedTrade = uiState.trade,
                        onOpenChat = { presenter.onAction(OpenTradeUiAction.OnOpenChat) },
                        lastChatMsg = uiState.lastChatMsg,
                        newMsgCount = uiState.newMsgCount,
                    )
                }
            }
        }
    }

    if (buyerState1aUi.showBarcodeView) {
        BarcodeScannerView(
            onCancel = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnBarcodeDismiss) },
            onFail = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnBarcodeFail) },
        ) {
            buyerState1aPresenter.onAction(BuyerState1aUiAction.OnBarcodeResult(it.data))
        }
    }

    if (buyerState1aUi.showBarcodeError) {
        BisqGeneralErrorDialog(
            errorTitle = "mobile.barcode.error.title".i18n(),
            errorMessage = "mobile.barcode.error.message".i18n(),
            onClose = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnBarcodeErrorClose) },
        )
    }

    if (uiState.showTradeNotFoundDialog) {
        ConfirmationDialog(
            headline = "mobile.openTrades.tradeNotFoundDialog.title".i18n(),
            message = "mobile.openTrades.tradeNotFoundDialog.text".i18n(),
            confirmButtonText = "confirmation.ok".i18n(),
            dismissButtonText = EMPTY_STRING,
            onConfirm = { presenter.onAction(OpenTradeUiAction.OnDismissTradeNotFoundDialog) },
        )
    }

    if (headerUiState.showInterruptionConfirmationDialog) {
        // Read once per composition: inside the lambda the delegate would return the type at click time, not the one shown.
        val shownCloseType = headerUiState.tradeCloseType
        CancelTradeDialog(
            onCancelConfirm = { reason ->
                headerPresenter.onAction(TradeDetailsHeaderUiAction.ConfirmInterruptTrade(shownCloseType, reason))
            },
            onDismiss = { headerPresenter.onAction(TradeDetailsHeaderUiAction.DismissInterruptionConfirmationDialog) },
            isBuyer = headerUiState.directionEnum.isBuy,
            isRejection = shownCloseType == TradeDetailsHeaderPresenter.TradeCloseType.REJECT,
            showReasonChips = headerUiState.isAnalyticsEnabled,
        )
    }

    if (headerUiState.showMediationConfirmationDialog) {
        OpenMediationDialog(
            onCancelConfirm = { headerPresenter.onAction(TradeDetailsHeaderUiAction.ConfirmOpenMediation) },
            onDismiss = { headerPresenter.onAction(TradeDetailsHeaderUiAction.DismissMediationConfirmationDialog) },
        )
    }

    if (headerUiState.mediationError.isNotBlank()) {
        WarningConfirmationDialog(
            message = headerUiState.mediationError,
            dismissButtonText = "",
            onConfirm = { headerPresenter.onAction(TradeDetailsHeaderUiAction.DismissMediationError) },
            onDismiss = { headerPresenter.onAction(TradeDetailsHeaderUiAction.DismissMediationError) },
        )
    }

    if (buyerState1aUi.showInvalidAddressDialog) {
        InvalidAddressConfirmationDialog(
            addressType = buyerState1aUi.addressFieldType,
            onConfirm = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnSendAnyway) },
            onDismiss = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnDismissInvalidAddressDialog) },
        )
    }

    if (buyerState1aUi.showOtherAmountWarning) {
        OtherAmountWarningDialog(
            tradeAmountWithCode = buyerState1aUi.tradeAmountWithCode,
            onDismiss = { buyerState1aPresenter.onAction(BuyerState1aUiAction.OnDismissOtherAmountWarning) },
        )
    }

    if (sellerState3aUi.showInvalidAddressDialog) {
        InvalidPaymentProofConfirmationDialog(
            paymentProofType = if (sellerState3aUi.isLightning) PaymentProofType.LightningPreImage else PaymentProofType.BitcoinTx,
            onDismiss = { sellerState3aPresenter.onAction(SellerState3aUiAction.OnDismissInvalidAddressDialog) },
            onConfirm = { sellerState3aPresenter.onAction(SellerState3aUiAction.OnConfirmSend) },
        )
    }

    if (state4Ui.showCloseTradeDialog) {
        CloseTradeDialog(
            onDismiss = { state4Presenter.onAction(State4UiAction.OnDismissCloseTrade) },
            onConfirm = { state4Presenter.onAction(State4UiAction.OnConfirmCloseTrade) },
        )
    }

    if (uiState.showUndoIgnoreDialog) {
        UndoIgnoreDialog(
            onConfirm = { presenter.onAction(OpenTradeUiAction.OnConfirmUndoIgnoreUser) },
            onDismiss = { presenter.onAction(OpenTradeUiAction.OnDismissUndoIgnoreDialog) },
            confirmButtonLoading = !isUndoIgnoreEnabled,
        )
    }
}
