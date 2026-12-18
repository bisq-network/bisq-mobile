package network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.chat.ChatMessageTypeEnum
import network.bisq.mobile.data.replicated.chat.bisq_easy.open_trades.BisqEasyOpenTradeChannel
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.i18n.i18nEncode
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeStepPresenter

class SellerStateLightning3bPresenter(
    mainPresenter: MainPresenter,
    tradesServiceFacade: TradesServiceFacade,
    tradeId: String,
) : TradeStepPresenter(mainPresenter, tradesServiceFacade, tradeId) {
    private val _uiState = MutableStateFlow(SellerStateLightning3bUiState(trade = trade.value))
    val uiState: StateFlow<SellerStateLightning3bUiState> = _uiState.asStateFlow()

    private val _isSkipWaitingEnabled = MutableStateFlow(true)
    val isSkipWaitingEnabled: StateFlow<Boolean> = _isSkipWaitingEnabled.asStateFlow()

    override fun onViewAttached() {
        super.onViewAttached()
        whenTradeAvailable(::observeTrade)
    }

    private fun observeTrade(trade: TradeItemPresentationModel) {
        val bisqEasyOpenTradeChannelModel = trade.bisqEasyOpenTradeChannelModel
        _uiState.update { it.copy(trade = trade) }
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
        runTradeAction(_isSkipWaitingEnabled, "skipWaiting") { tradeId ->
            tradesServiceFacade.btcConfirmed(tradeId)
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
