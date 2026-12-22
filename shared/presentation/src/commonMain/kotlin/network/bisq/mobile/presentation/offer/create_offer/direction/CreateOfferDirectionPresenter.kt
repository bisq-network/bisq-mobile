package network.bisq.mobile.presentation.offer.create_offer.direction

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.offer.DirectionEnum
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.reputation.ReputationServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.utils.CurrencyUtils
import network.bisq.mobile.i18n.I18nSupport
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.reputation.awaitReputation
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter
import network.bisq.mobile.presentation.offer.OfferFlowPresenter
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator

class CreateOfferDirectionPresenter(
    mainPresenter: MainPresenter,
    private val createOfferCoordinator: CreateOfferCoordinator,
    private val userProfileServiceFacade: UserProfileServiceFacade,
    private val reputationServiceFacade: ReputationServiceFacade,
) : OfferFlowPresenter(mainPresenter) {
    override fun analyticsScreenEvent(): AnalyticsEvent.ScreenOpened = AnalyticsEvent.ScreenOpened.CreateOfferDirection

    private var direction: DirectionEnum = createOfferCoordinator.createOfferModel.direction

    private val _uiState =
        MutableStateFlow(
            CreateOfferDirectionUiState(
                stepsLength = if (createOfferCoordinator.skipCurrency) 6 else 7,
            ).withLocalizedTexts(),
        )
    val uiState: StateFlow<CreateOfferDirectionUiState> = _uiState.asStateFlow()

    private val isSellSelectEnabled = MutableStateFlow(true)
    private var sellSelectJob: Job? = null
    private var languageJob: Job? = null

    override fun onViewAttached() {
        super.onViewAttached()
        observeLanguage()
    }

    override fun onViewUnattaching() {
        super.onViewUnattaching()
        cancelPendingSellSelect()
        languageJob?.cancel()
        languageJob = null
    }

    fun onAction(action: CreateOfferDirectionUiAction) {
        when (action) {
            CreateOfferDirectionUiAction.OnBuySelect -> onBuySelect()
            CreateOfferDirectionUiAction.OnSellSelect -> onSellSelect()
            CreateOfferDirectionUiAction.OnClose -> onClose()
            CreateOfferDirectionUiAction.OnNavigateToReputation -> onNavigateToReputation()
            CreateOfferDirectionUiAction.OnDismissSellerReputationWarning -> setSellerReputationWarning(false)
        }
    }

    private fun onBuySelect() {
        cancelPendingSellSelect()
        direction = DirectionEnum.BUY
        navigateNext()
    }

    private fun onSellSelect() {
        // Null means a lookup is already running, which must stay cancellable
        guardedSuspendAction(isSellSelectEnabled, "sellSelect") {
            val score = findMyReputationScore()
            when {
                score == null ->
                    showSnackbar(
                        "mobile.bisqEasy.tradeWizard.direction.sell.reputationNotLoaded".i18n(),
                        type = SnackbarType.ERROR,
                    )

                score == 0L -> setSellerReputationWarning(true)

                else -> {
                    direction = DirectionEnum.SELL
                    navigateNext()
                }
            }
        }?.let { sellSelectJob = it }
    }

    /** Null when the score is not known, as opposed to known to be zero. */
    private suspend fun findMyReputationScore(): Long? {
        val profile = userProfileServiceFacade.selectedUserProfile.value ?: return null
        return reputationServiceFacade.awaitReputation(profile.id)?.totalScore
    }

    /** The user moved on, so a score arriving later must not navigate anymore. */
    private fun cancelPendingSellSelect() {
        sellSelectJob?.cancel()
        sellSelectJob = null
    }

    private fun onClose() {
        cancelPendingSellSelect()
        commitToModel()
        navigateToOfferbookTab()
    }

    private fun onNavigateToReputation() {
        navigateTo(NavRoute.Reputation)
        setSellerReputationWarning(false)
    }

    private fun setSellerReputationWarning(show: Boolean) {
        _uiState.update { it.copy(showSellerReputationWarning = show) }
    }

    private fun observeLanguage() {
        languageJob?.cancel()
        languageJob =
            presenterScope.launch {
                I18nSupport.currentLanguage.collect { _uiState.update { it.withLocalizedTexts() } }
            }
    }

    private fun CreateOfferDirectionUiState.withLocalizedTexts(): CreateOfferDirectionUiState {
        val marketName =
            createOfferCoordinator.createOfferModel.market?.let { market ->
                CurrencyUtils.getLocaleFiatCurrencyName(market.quoteCurrencyCode, market.quoteCurrencyName)
            }
        val headline =
            if (marketName != null) {
                "mobile.bisqEasy.tradeWizard.directionAndMarket.headlineWithMarket".i18n(marketName)
            } else {
                "mobile.bisqEasy.tradeWizard.directionAndMarket.headlineNoMarket".i18n()
            }
        return copy(marketName = marketName, headline = headline)
    }

    private fun navigateNext() {
        commitToModel()
        if (createOfferCoordinator.skipCurrency) {
            navigateTo(NavRoute.CreateOfferAmount)
        } else {
            navigateTo(NavRoute.CreateOfferMarket)
        }
    }

    private fun commitToModel() {
        createOfferCoordinator.commitDirection(direction)
    }
}
