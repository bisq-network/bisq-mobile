package network.bisq.mobile.presentation.trade.trade_detail

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.mediation.MediationServiceFacade
import network.bisq.mobile.data.service.offers.MediatorNotAvailableException
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.formatters.TradeDurationFormatter
import network.bisq.mobile.domain.repository.SettingsRepository
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter

class TradeDetailsHeaderPresenter(
    private val mainPresenter: MainPresenter,
    var tradesServiceFacade: TradesServiceFacade,
    var mediationServiceFacade: MediationServiceFacade,
    val userProfileServiceFacade: UserProfileServiceFacade,
    private val settingsRepository: SettingsRepository,
) : BasePresenter(mainPresenter) {
    enum class TradeCloseType {
        REJECT,
        CANCEL,
        COMPLETED,
    }

    // The trade this header shows and acts on: the one selected when it attached, which is the trade on
    // screen. A later selection belongs to another screen and must change neither what the header shows
    // nor the trade a reject, cancel or mediation reaches; showing one trade while acting on another would
    // be worse than either.
    private var attachedTrade: TradeItemPresentationModel? = null

    private val _uiState = MutableStateFlow(TradeDetailsHeaderUiState())
    val uiState: StateFlow<TradeDetailsHeaderUiState> = _uiState.asStateFlow()

    // Guards for guardedSuspendAction; the view reads them as separate flows.
    private val _isInterruptTradeEnabled = MutableStateFlow(true)
    val isInterruptTradeEnabled: StateFlow<Boolean> = _isInterruptTradeEnabled.asStateFlow()

    private val _isOpenMediationEnabled = MutableStateFlow(true)
    val isOpenMediationEnabled: StateFlow<Boolean> = _isOpenMediationEnabled.asStateFlow()

    val userProfileIconProvider: suspend (UserProfileVO) -> PlatformImage get() = userProfileServiceFacade::getUserProfileIcon

    override fun onViewAttached() {
        super.onViewAttached()

        presenterScope.launch {
            settingsRepository.data.collect { settings ->
                _uiState.update { it.copy(isAnalyticsEnabled = settings.analyticsEnabled) }
            }
        }

        require(tradesServiceFacade.selectedTrade.value != null)
        val openTradeItemModel = tradesServiceFacade.selectedTrade.value!!
        attachedTrade = openTradeItemModel

        presenterScope.launch {
            combine(
                I18nSupport.currentLanguage,
                mainPresenter.isSmallScreen,
            ) { _, isSmall ->
                openTradeItemModel.toHeaderTradeUiState(isSmall)
            }.distinctUntilChanged()
                .collect { state ->
                    _uiState.update { it.copy(trade = state) }
                }
        }

        val directionEnum = if (openTradeItemModel.bisqEasyTradeModel.isSeller) DirectionEnum.SELL else DirectionEnum.BUY
        _uiState.update { it.copy(directionEnum = directionEnum) }

        presenterScope.launch {
            openTradeItemModel.bisqEasyTradeModel.tradeState.collect {
                tradeStateChanged(it)
            }
        }

        presenterScope.launch {
            openTradeItemModel.bisqEasyOpenTradeChannelModel.isInMediation.collect {
                _uiState.update { state -> state.copy(session = state.session.copy(isInMediation = it)) }
            }
        }

        presenterScope.launch {
            val tradeModel = openTradeItemModel.bisqEasyTradeModel
            val paymentDataFlow =
                combine(tradeModel.paymentProof, tradeModel.bitcoinPaymentData) { paymentProof, receiverAddress ->
                    PaymentData(paymentProof, receiverAddress)
                }
            val formattedTradeDurationFlow =
                combine(
                    I18nSupport.currentLanguage,
                    tradeModel.tradeState,
                    tradeModel.tradeCompletedDate,
                ) { _: String, _: BisqEasyTradeStateEnum, completedDate: Long? ->
                    TradeDurationFormatter.formatAge(
                        tradeCompletedDate = completedDate,
                        takeOfferDate = tradeModel.takeOfferDate,
                    )
                }
            combine(paymentDataFlow, formattedTradeDurationFlow) { payment, formattedTradeDuration ->
                _uiState.update { state ->
                    state.copy(
                        session =
                            state.session.copy(
                                paymentProof = payment.paymentProof,
                                receiverAddress = payment.receiverAddress,
                                formattedTradeDuration = formattedTradeDuration,
                            ),
                    )
                }
            }.collect { }
        }
    }

    fun onAction(action: TradeDetailsHeaderUiAction) {
        when (action) {
            TradeDetailsHeaderUiAction.ToggleHeader ->
                _uiState.update { it.copy(session = it.session.copy(showDetails = !it.session.showDetails)) }
            TradeDetailsHeaderUiAction.OpenInterruptionConfirmationDialog ->
                _uiState.update { it.copy(showInterruptionConfirmationDialog = true) }
            TradeDetailsHeaderUiAction.DismissInterruptionConfirmationDialog ->
                _uiState.update { it.copy(showInterruptionConfirmationDialog = false) }
            is TradeDetailsHeaderUiAction.ConfirmInterruptTrade -> onInterruptTrade(action.confirmedCloseType, action.reason)
            TradeDetailsHeaderUiAction.OpenMediationConfirmationDialog ->
                _uiState.update { it.copy(showMediationConfirmationDialog = true) }
            TradeDetailsHeaderUiAction.DismissMediationConfirmationDialog ->
                _uiState.update { it.copy(showMediationConfirmationDialog = false) }
            TradeDetailsHeaderUiAction.ConfirmOpenMediation -> onOpenMediation()
            TradeDetailsHeaderUiAction.DismissMediationError -> _uiState.update { it.copy(mediationError = "") }
            TradeDetailsHeaderUiAction.OpenPeerProfile -> onOpenPeerProfile()
        }
    }

    private fun onOpenPeerProfile() {
        val peersProfileId = attachedTrade?.peersUserProfile?.id ?: return
        navigateTo(NavRoute.PeerProfile(peersProfileId))
    }

    override fun onViewUnattaching() {
        reset()
        super.onViewUnattaching()
    }

    private fun tradeStateChanged(state: BisqEasyTradeStateEnum?) {
        var closeType: TradeCloseType? = null
        var interruptTradeButtonText = ""
        var openMediationButtonText = ""

        if (state == null) {
            publishTradeState(closeType, interruptTradeButtonText, openMediationButtonText)
            return
        }

        when (state) {
            BisqEasyTradeStateEnum.INIT,
            BisqEasyTradeStateEnum.TAKER_SENT_TAKE_OFFER_REQUEST,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            -> {
                // Before account data are exchange we use `Report to mediator`, after that `Request mediation`
                openMediationButtonText = "bisqEasy.tradeState.reportToMediator".i18n() // Report to mediator
            }

            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_DID_NOT_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA_,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,

            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_DID_NOT_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS_,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,

            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_DID_NOT_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS_,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,

            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_DID_NOT_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA_,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,

            BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.SELLER_RECEIVED_FIAT_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.SELLER_CONFIRMED_FIAT_RECEIPT,
            BisqEasyTradeStateEnum.BUYER_RECEIVED_SELLERS_FIAT_RECEIPT_CONFIRMATION,
            BisqEasyTradeStateEnum.SELLER_SENT_BTC_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.BUYER_RECEIVED_BTC_SENT_CONFIRMATION,
            -> {
                openMediationButtonText = "bisqEasy.tradeState.requestMediation".i18n() // Request mediator
            }

            BisqEasyTradeStateEnum.BTC_CONFIRMED,
            BisqEasyTradeStateEnum.REJECTED,
            BisqEasyTradeStateEnum.PEER_REJECTED,
            BisqEasyTradeStateEnum.CANCELLED,
            BisqEasyTradeStateEnum.PEER_CANCELLED,
            BisqEasyTradeStateEnum.FAILED,
            BisqEasyTradeStateEnum.FAILED_AT_PEER,
            -> {
            }
        }

        when (state) {
            BisqEasyTradeStateEnum.INIT,
            BisqEasyTradeStateEnum.TAKER_SENT_TAKE_OFFER_REQUEST,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_DID_NOT_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_DID_NOT_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_DID_NOT_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_DID_NOT_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            -> {
                closeType = TradeCloseType.REJECT
                interruptTradeButtonText = "bisqEasy.openTrades.rejectTrade".i18n() // Reject trade
            }

            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,

            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS_,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_DID_NOT_RECEIVED_BTC_ADDRESS_,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_DID_NOT_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__SELLER_SENT_ACCOUNT_DATA__SELLER_RECEIVED_BTC_ADDRESS,
            BisqEasyTradeStateEnum.SELLER_RECEIVED_FIAT_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.SELLER_CONFIRMED_FIAT_RECEIPT,
            BisqEasyTradeStateEnum.SELLER_SENT_BTC_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA_,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.TAKER_RECEIVED_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_DID_NOT_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_DID_NOT_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA_,
            BisqEasyTradeStateEnum.MAKER_SENT_TAKE_OFFER_RESPONSE__BUYER_SENT_BTC_ADDRESS__BUYER_RECEIVED_ACCOUNT_DATA,
            BisqEasyTradeStateEnum.BUYER_SENT_FIAT_SENT_CONFIRMATION,
            BisqEasyTradeStateEnum.BUYER_RECEIVED_SELLERS_FIAT_RECEIPT_CONFIRMATION,
            BisqEasyTradeStateEnum.BUYER_RECEIVED_BTC_SENT_CONFIRMATION,
            -> {
                closeType = TradeCloseType.CANCEL
                interruptTradeButtonText = "bisqEasy.openTrades.cancelTrade".i18n()
            }

            BisqEasyTradeStateEnum.BTC_CONFIRMED -> {
                closeType = TradeCloseType.COMPLETED
            }

            BisqEasyTradeStateEnum.REJECTED,
            BisqEasyTradeStateEnum.PEER_REJECTED,
            BisqEasyTradeStateEnum.CANCELLED,
            BisqEasyTradeStateEnum.PEER_CANCELLED,
            BisqEasyTradeStateEnum.FAILED,
            BisqEasyTradeStateEnum.FAILED_AT_PEER,
            -> {
            }
        }

        publishTradeState(closeType, interruptTradeButtonText, openMediationButtonText)
    }

    private fun publishTradeState(
        closeType: TradeCloseType?,
        interruptTradeButtonText: String,
        openMediationButtonText: String,
    ) {
        _uiState.update {
            it.copy(
                tradeCloseType = closeType,
                session =
                    it.session.copy(
                        interruptTradeButtonText = interruptTradeButtonText,
                        openMediationButtonText = openMediationButtonText,
                        isCompleted = closeType == TradeCloseType.COMPLETED,
                    ),
            )
        }
    }

    /** [confirmedCloseType] is the type the dialog showed when the user confirmed. */
    private fun onInterruptTrade(
        confirmedCloseType: TradeCloseType?,
        reason: AnalyticsEvent.Trade.InterruptReason = AnalyticsEvent.Trade.InterruptReason.UNSPECIFIED,
    ) {
        _uiState.update { it.copy(showInterruptionConfirmationDialog = false) }
        val tradeId = attachedTrade?.tradeId ?: return
        guardedSuspendAction(_isInterruptTradeEnabled, "onInterruptTrade") {
            val closeType = _uiState.value.tradeCloseType
            if (closeType != confirmedCloseType) {
                // The trade moved on since the dialog was shown: ask again with the current type, if any.
                val reopen = closeType == TradeCloseType.REJECT || closeType == TradeCloseType.CANCEL
                _uiState.update { it.copy(showInterruptionConfirmationDialog = reopen) }
                return@guardedSuspendAction
            }
            when (confirmedCloseType) {
                TradeCloseType.REJECT -> {
                    tradesServiceFacade
                        .rejectTrade(tradeId, reason)
                        .onFailure { exception ->
                            handleError(exception)
                        }
                }

                TradeCloseType.CANCEL -> {
                    tradesServiceFacade
                        .cancelTrade(tradeId, reason)
                        .onFailure { exception ->
                            handleError(exception)
                        }
                }

                else -> Unit
            }
            _uiState.update { it.copy(showInterruptionConfirmationDialog = false) }
        }
    }

    private fun onOpenMediation() {
        val trade = attachedTrade
        if (trade == null) {
            _uiState.update { it.copy(mediationError = "mobile.bisqEasy.tradeState.mediationFailed".i18n()) }
            return
        }
        guardedSuspendAction(_isOpenMediationEnabled, "onOpenMediation") {
            _uiState.update { it.copy(showMediationConfirmationDialog = false) }
            mediationServiceFacade
                .reportToMediator(trade)
                .onFailure { exception ->
                    when (exception) {
                        is MediatorNotAvailableException -> {
                            _uiState.update { it.copy(mediationError = "mobile.takeOffer.noMediatorAvailable.warning".i18n()) }
                        }

                        else -> {
                            _uiState.update { it.copy(mediationError = "mobile.bisqEasy.tradeState.mediationFailed".i18n()) }
                        }
                    }
                }
        }
    }

    private fun reset() {
        // Keeps the analytics opt-in and the direction: the settings collector owns the first, and both
        // are only ever re-set on attach.
        _uiState.update { TradeDetailsHeaderUiState(directionEnum = it.directionEnum, isAnalyticsEnabled = it.isAnalyticsEnabled) }
        attachedTrade = null
    }

    private data class PaymentData(
        val paymentProof: String?,
        val receiverAddress: String?,
    )
}
