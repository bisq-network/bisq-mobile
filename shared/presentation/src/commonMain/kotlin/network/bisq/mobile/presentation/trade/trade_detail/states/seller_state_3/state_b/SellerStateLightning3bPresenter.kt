package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.chat.ChatMessageTypeEnum
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.i18n.i18nEncode
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.main.MainPresenter

class SellerStateLightning3bPresenter(
    mainPresenter: MainPresenter,
    private val tradesServiceFacade: TradesServiceFacade,
) : BasePresenter(mainPresenter) {
    private val _uiState = MutableStateFlow(SellerStateLightning3bUiState(trade = tradesServiceFacade.selectedTrade.value))
    val uiState: StateFlow<SellerStateLightning3bUiState> = _uiState.asStateFlow()

    private val _isSkipWaitingEnabled = MutableStateFlow(true)
    val isSkipWaitingEnabled: StateFlow<Boolean> = _isSkipWaitingEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        val selectedTrade = tradesServiceFacade.selectedTrade.value!!
        val bisqEasyOpenTradeChannelModel = selectedTrade.bisqEasyOpenTradeChannelModel
        _uiState.update { it.copy(trade = selectedTrade) }
        val peersUserName = bisqEasyOpenTradeChannelModel.getPeer().userName

        presenterScope.launch {
            bisqEasyOpenTradeChannelModel.chatMessages.collect { messages ->
                for (message in messages) {
                    if (message.chatMessageType == ChatMessageTypeEnum.PROTOCOL_LOG_MESSAGE && message.textString.isNotEmpty()) {
                        val encodedLogMessage = message.textString
                        val encodedWithUserName =
                            "bisqEasy.tradeState.info.buyer.phase3b.tradeLogMessage.ln".i18nEncode(
                                peersUserName,
                            )
                        val encodedWithNickName = getEncodedWithNickName(bisqEasyOpenTradeChannelModel)

                        if (encodedLogMessage.equals(encodedWithUserName) ||
                            encodedLogMessage.equals(
                                encodedWithNickName,
                            )
                        ) {
                            _uiState.update { it.copy(buyerHasConfirmedBitcoinReceipt = true) }
                        }
                    }
                }
            }
        }
    }

    fun onAction(action: SellerStateLightning3bUiAction) {
        when (action) {
            SellerStateLightning3bUiAction.OnSkipWaiting -> skipWaiting()
            SellerStateLightning3bUiAction.OnCompleteTrade -> completeTrade()
        }
    }

    private fun skipWaiting() {
        val tradeId = _uiState.value.trade?.tradeId ?: return
        guardedSuspendAction(
            _isSkipWaitingEnabled,
            "skipWaiting",
            reEnableGuardOnComplete = false,
        ) {
            tradesServiceFacade.btcConfirmed(tradeId).onFailure {
                _isSkipWaitingEnabled.value = true
            }
        }
    }

    private fun completeTrade() {
        skipWaiting()
    }

    private fun getEncodedWithNickName(bisqEasyOpenTradeChannel: BisqEasyOpenTradeChannel): String =
        "bisqEasy.tradeState.info.buyer.phase3b.tradeLogMessage.ln".i18nEncode(
            bisqEasyOpenTradeChannel.getPeer().nickName,
        )
}
