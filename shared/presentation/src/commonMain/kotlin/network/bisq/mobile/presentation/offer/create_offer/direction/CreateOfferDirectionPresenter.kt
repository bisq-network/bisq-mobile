package network.bisq.mobile.presentation.offer.create_offer.direction

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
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

    @OptIn(ExperimentalCoroutinesApi::class)
    private val reputationTotalScore =
        userProfileServiceFacade.selectedUserProfile
            .mapLatest { profile ->
                profile
                    ?.let {
                        reputationServiceFacade.getReputation(it.id).also { result ->
                            result.onFailure { throwable ->
                                log.w(
                                    throwable,
                                    "CreateOfferDirectionPresenter",
                                ) { "Exception at reputationServiceFacade.getReputation" }
                            }
                        }
                    }?.let { it.getOrNull()?.totalScore } ?: 0L
            }.stateIn(
                presenterScope,
                SharingStarted.WhileSubscribed(5000),
                0L,
            )

    private var reputationCollectorJob: Job? = null
    private var languageJob: Job? = null

    override fun onViewAttached() {
        super.onViewAttached()
        reputationCollectorJob?.cancel()
        reputationCollectorJob = reputationTotalScore.launchIn(presenterScope)
        observeLanguage()
    }

    override fun onViewUnattaching() {
        super.onViewUnattaching()
        reputationCollectorJob?.cancel()
        reputationCollectorJob = null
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
        direction = DirectionEnum.BUY
        navigateNext()
    }

    private fun onSellSelect() {
        val userReputation = reputationTotalScore.value
        if (userReputation == 0L) {
            setSellerReputationWarning(true)
        } else {
            direction = DirectionEnum.SELL
            navigateNext()
        }
    }

    private fun onClose() {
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
