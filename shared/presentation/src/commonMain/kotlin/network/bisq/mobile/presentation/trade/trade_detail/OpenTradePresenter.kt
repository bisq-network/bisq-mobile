package network.bisq.mobile.presentation.trade.trade_detail

import androidx.compose.foundation.ScrollState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.chat.ChatMessageTypeEnum
import network.bisq.mobile.data.replicated.presentation.open_trades.TradeItemPresentationModel
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.BTC_CONFIRMED
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.CANCELLED
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.FAILED
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.FAILED_AT_PEER
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.PEER_CANCELLED
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.PEER_REJECTED
import network.bisq.mobile.data.replicated.trade.bisq_easy.protocol.BisqEasyTradeStateEnum.REJECTED
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.trades.TradesServiceFacade
import network.bisq.mobile.data.service.trades.selectOpenTradeWhenSynced
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.repository.TradeReadStateRepository
import network.bisq.mobile.domain.service.community.CommunityHubService
import network.bisq.mobile.domain.service.community.CommunitySegment
import network.bisq.mobile.domain.utils.TimeUtils
import network.bisq.mobile.domain.utils.TradeOutOfSyncDetector
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter

@OptIn(ExperimentalCoroutinesApi::class)
class OpenTradePresenter(
    mainPresenter: MainPresenter,
    tradeReadStateRepository: TradeReadStateRepository,
    private val tradesServiceFacade: TradesServiceFacade,
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val communityHubService: CommunityHubService,
    val tradeFlowPresenter: TradeFlowPresenter,
) : BasePresenter(mainPresenter) {
    private companion object {
        const val OUT_OF_SYNC_RECHECK_MS = 30_000L
    }

    private val _uiState =
        MutableStateFlow(
            OpenTradeUiState(
                isSupportChannelAvailable = CommunitySegment.DISCUSSIONS in communityHubService.liveSegments.value,
            ),
        )
    val uiState: StateFlow<OpenTradeUiState> = _uiState.asStateFlow()

    // Guard for guardedSuspendAction; the view reads it as a separate flow.
    private val _isUndoIgnoreEnabled = MutableStateFlow(true)
    val isUndoIgnoreEnabled: StateFlow<Boolean> = _isUndoIgnoreEnabled.asStateFlow()

    private val tradeFlow: Flow<TradeItemPresentationModel?> = _uiState.map { it.trade }.distinctUntilChanged()

    private val readCount: Flow<Int> =
        tradeFlow.combine(tradeReadStateRepository.data.map { it.map }) { trade, readStates ->
            if (trade?.tradeId != null) {
                readStates.getOrElse(trade.tradeId) { 0 }
            } else {
                0
            }
        }

    private val msgCount: MutableStateFlow<Int> = MutableStateFlow(0)

    private val isUserIgnored: StateFlow<Boolean> =
        tradeFlow
            .combine(userProfileServiceFacade.ignoredProfileIds) { trade, ignoredIds ->
                trade?.peersUserProfile?.id?.let { ignoredIds.contains(it) } ?: false
            }.stateIn(
                scope = presenterScope,
                started = SharingStarted.Eagerly,
                initialValue = false,
            )

    private val _tradePaneScrollState: MutableStateFlow<ScrollState?> = MutableStateFlow(null)

    private var _coroutineScope: CoroutineScope? = null

    private var tradeJob: Job? = null

    init {
        presenterScope.launch {
            communityHubService.liveSegments
                .map { CommunitySegment.DISCUSSIONS in it }
                .collect { available -> _uiState.update { it.copy(isSupportChannelAvailable = available) } }
        }
        presenterScope.launch {
            readCount
                .combine(msgCount) { readCount, msgCount -> (msgCount - readCount).coerceAtLeast(0) }
                .collect { count -> _uiState.update { it.copy(newMsgCount = count) } }
        }
        presenterScope.launch {
            isUserIgnored.collect { ignored -> _uiState.update { it.copy(isUserIgnored = ignored) } }
        }
    }

    /**
     * Binds the screen to the trade of [tradeId]; driven by the screen's effect, not a user intent.
     * Resets everything the previous trade left behind before the new one resolves.
     */
    fun initialize(
        tradeId: String,
        scrollState: ScrollState,
        uiScope: CoroutineScope,
    ) {
        _tradePaneScrollState.value = scrollState
        _coroutineScope = uiScope

        // Reset with the job: re-initialising resolves another trade, and until it does, the previous
        // trade's details and its not-found dialog do not describe what the screen is showing.
        // A singleTop re-navigation from a rejected trade to another would otherwise show the first
        // one's interrupted pane on the second until its state collector fires.
        // The chat row renders as soon as the trade is published, which happens before its collector
        // runs, so the last message and count would carry the previous trade's into the new one.
        _uiState.update {
            it.copy(
                showTradeNotFoundDialog = false,
                trade = null,
                isInMediation = false,
                isTradeOutOfSync = false,
                isTradeAbortedBoxVisible = false,
                isTradeProcessBoxVisible = false,
                lastChatMsg = null,
            )
        }
        msgCount.value = 0

        tradeJob?.cancel()
        tradeJob =
            presenterScope.launch {
                val currentTrade = tradesServiceFacade.selectOpenTradeWhenSynced(tradeId)
                _uiState.update { it.copy(trade = currentTrade) }
                if (currentTrade == null) {
                    log.w { "OpenTradePresenter.initialize could not resolve trade ${tradeId.take(8)}: absent from the synced open trades, or the sync failed - skipping flow collection" }
                    _uiState.update { it.copy(showTradeNotFoundDialog = true) }
                    return@launch
                }

                // Children of the trade's job, not of presenterScope: re-initialising with another
                // trade cancels them along with the wait that started them.
                launch {
                    currentTrade.bisqEasyTradeModel.tradeState.collect(::tradeStateChanged)
                }

                launch {
                    // The ticker keeps re-evaluating while the trade sits in INIT, so a trade that
                    // crosses the threshold with the screen open starts showing the pane without a
                    // state change; a trade stuck for days shows it immediately.
                    currentTrade.bisqEasyTradeModel.tradeState
                        .combine(TimeUtils.tickerFlow(OUT_OF_SYNC_RECHECK_MS)) { state, _ -> state }
                        .collect {
                            val outOfSync = TradeOutOfSyncDetector.isOutOfSync(currentTrade.bisqEasyTradeModel)
                            _uiState.update { state -> state.copy(isTradeOutOfSync = outOfSync) }
                        }
                }

                launch {
                    isUserIgnored
                        .combine(currentTrade.bisqEasyOpenTradeChannelModel.chatMessages) { isIgnored, messages ->
                            if (isIgnored) {
                                messages.filter {
                                    when (it.chatMessageType) {
                                        ChatMessageTypeEnum.TEXT, ChatMessageTypeEnum.TAKE_BISQ_EASY_OFFER ->
                                            it.senderUserProfileId != currentTrade.peersUserProfile.id
                                        else -> true
                                    }
                                }
                            } else {
                                messages
                            }
                        }.collect { messages ->
                            msgCount.value = messages.size
                            _uiState.update { it.copy(lastChatMsg = messages.maxByOrNull { msg -> msg.date }) }
                        }
                }

                launch {
                    currentTrade.bisqEasyOpenTradeChannelModel.isInMediation.collect { inMediation ->
                        _uiState.update { it.copy(isInMediation = inMediation) }
                    }
                }
            }
    }

    override fun onViewUnattaching() {
        _uiState.update {
            it.copy(
                isTradeAbortedBoxVisible = false,
                isTradeProcessBoxVisible = false,
                isInMediation = false,
                isTradeOutOfSync = false,
            )
        }

        super.onViewUnattaching()
    }

    fun onAction(action: OpenTradeUiAction) {
        when (action) {
            OpenTradeUiAction.OnOpenChat -> onOpenChat()
            OpenTradeUiAction.OnOpenSupportChannel -> navigateTo(NavRoute.SupportChannel)
            OpenTradeUiAction.OnOpenUndoIgnoreDialog -> _uiState.update { it.copy(showUndoIgnoreDialog = true) }
            OpenTradeUiAction.OnDismissUndoIgnoreDialog -> hideUndoIgnoreDialog()
            OpenTradeUiAction.OnConfirmUndoIgnoreUser -> onConfirmedUndoIgnoreUser()
            OpenTradeUiAction.OnDismissTradeNotFoundDialog -> {
                _uiState.update { it.copy(showTradeNotFoundDialog = false) }
                navigateBack()
            }
            OpenTradeUiAction.OnBackPressed -> navigateBack()
        }
    }

    private fun onOpenChat() {
        _uiState.value.trade?.tradeId?.let { tradeId ->
            if (tradeId.isNotBlank()) {
                navigateTo(NavRoute.TradeChat(tradeId))
            } else {
                log.w { "onOpenChat: tradeId is blank, ignoring navigation" }
            }
        } ?: log.w { "onOpenChat: tradeId is null, ignoring navigation" }
    }

    private fun tradeStateChanged(state: BisqEasyTradeStateEnum?) {
        _uiState.update { it.copy(isTradeAbortedBoxVisible = false, isTradeProcessBoxVisible = true) }

        if (state == null) {
            return
        }

        _coroutineScope?.launch {
            val scrollState = _tradePaneScrollState.value
            if (scrollState != null) {
                delay(500)
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }

        when (state) {
            BTC_CONFIRMED -> {
                //  model.getInterruptTradeButtonVisible().set(false)
                //  model.getIsTradeCompleted().set(true)
            }

            REJECTED, PEER_REJECTED -> {
                showAbortedBox()
                /*   model.getPhaseAndInfoVisible().set(false)
                   model.getInterruptedTradeInfo().set(true)
                   model.getInterruptTradeButtonVisible().set(false)
                   applyTradeInterruptedInfo(trade, false)*/
            }

            CANCELLED, PEER_CANCELLED -> {
                showAbortedBox()
                /* model.getPhaseAndInfoVisible().set(false)
                 model.getInterruptedTradeInfo().set(true)
                 model.getInterruptTradeButtonVisible().set(false)
                 applyTradeInterruptedInfo(trade, true)*/
            }

            FAILED -> {
                showAbortedBox()
                /*  model.getPhaseAndInfoVisible().set(false)
                  model.getError().set(true)
                  model.getInterruptTradeButtonVisible().set(false)
                  model.getShowReportToMediatorButton().set(false)
                  model.getErrorMessage().set(
                      Res.get(
                          "bisqEasy.openTrades.failed",
                          model.getBisqEasyTrade().get().getErrorMessage()
                      )
                  )*/
            }

            FAILED_AT_PEER -> {
                showAbortedBox()

                /* model.getPhaseAndInfoVisible().set(false)
                 model.getInterruptTradeButtonVisible().set(false)
                 model.getShowReportToMediatorButton().set(false)
                 model.getError().set(true)
                 model.getErrorMessage().set(
                     Res.get(
                         "bisqEasy.openTrades.failedAtPeer",
                         model.getBisqEasyTrade().get().getPeersErrorMessage()
                     )
                 )*/
            }

            else -> {}
        }
    }

    private fun showAbortedBox() {
        _uiState.update { it.copy(isTradeAbortedBoxVisible = true, isTradeProcessBoxVisible = false) }
    }

    private fun hideUndoIgnoreDialog() {
        _uiState.update { it.copy(showUndoIgnoreDialog = false) }
    }

    private fun onConfirmedUndoIgnoreUser() {
        val id =
            _uiState.value.trade
                ?.peersUserProfile
                ?.id
        if (id == null) {
            log.e { "Expected user profile id to not be null when undoing ignore, but was null" }
            return
        }
        guardedSuspendAction(_isUndoIgnoreEnabled, "onConfirmedUndoIgnoreUser") {
            try {
                userProfileServiceFacade.undoIgnoreUserProfile(id)
                hideUndoIgnoreDialog()
            } catch (e: Exception) {
                log.e(e) { "Failed to undo ignore user $id" }
            }
        }
    }
}
