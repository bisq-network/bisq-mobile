package network.bisq.mobile.presentation.common.di

import network.bisq.mobile.domain.usecase.startup.ResolveStartupDestinationUseCase
import network.bisq.mobile.domain.usecase.trade.FilterOpenTradesUseCase
import network.bisq.mobile.domain.usecase.trade.GetPaginatedClosedTradesUseCase
import network.bisq.mobile.presentation.common.ui.alert.AlertNotificationBannerPresenter
import network.bisq.mobile.presentation.common.ui.base.GlobalUiManager
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.WebLinkConfirmationDialogPresenter
import network.bisq.mobile.presentation.common.ui.navigation.manager.NavigationManager
import network.bisq.mobile.presentation.common.ui.navigation.manager.NavigationManagerImpl
import network.bisq.mobile.presentation.common.ui.network_banner.NetworkStatusBannerPresenter
import network.bisq.mobile.presentation.common.ui.platform.getPlatformCurrentTimeProvider
import network.bisq.mobile.presentation.common.ui.utils.TimeProvider
import network.bisq.mobile.presentation.device_security.DeviceSecurityPresenter
import network.bisq.mobile.presentation.guide.trade_guide.TradeGuideOverviewPresenter
import network.bisq.mobile.presentation.guide.trade_guide.TradeGuideProcessPresenter
import network.bisq.mobile.presentation.guide.trade_guide.TradeGuideSecurityPresenter
import network.bisq.mobile.presentation.guide.trade_guide.TradeGuideTradeRulesPresenter
import network.bisq.mobile.presentation.guide.wallet_guide.WalletGuideDownloadPresenter
import network.bisq.mobile.presentation.guide.wallet_guide.WalletGuideIntroPresenter
import network.bisq.mobile.presentation.guide.wallet_guide.WalletGuideNewPresenter
import network.bisq.mobile.presentation.guide.wallet_guide.WalletGuideReceivingPresenter
import network.bisq.mobile.presentation.offer.create_offer.CreateOfferCoordinator
import network.bisq.mobile.presentation.offer.create_offer.amount.CreateOfferAmountPresenter
import network.bisq.mobile.presentation.offer.create_offer.direction.CreateOfferDirectionPresenter
import network.bisq.mobile.presentation.offer.create_offer.market.CreateOfferMarketPresenter
import network.bisq.mobile.presentation.offer.create_offer.payment_method.CreateOfferPaymentMethodPresenter
import network.bisq.mobile.presentation.offer.create_offer.price.CreateOfferPricePresenter
import network.bisq.mobile.presentation.offer.create_offer.review.CreateOfferReviewPresenter
import network.bisq.mobile.presentation.offer.take_offer.TakeOfferCoordinator
import network.bisq.mobile.presentation.offer.take_offer.amount.TakeOfferAmountPresenter
import network.bisq.mobile.presentation.offer.take_offer.btc_address.TakeOfferBtcAddressPresenter
import network.bisq.mobile.presentation.offer.take_offer.payment_method.TakeOfferPaymentMethodPresenter
import network.bisq.mobile.presentation.offer.take_offer.review.TakeOfferReviewPresenter
import network.bisq.mobile.presentation.peer_profile.PeerProfilePresenter
import network.bisq.mobile.presentation.private_chat.PrivateChatPresenter
import network.bisq.mobile.presentation.report_user.ReportUserPresenter
import network.bisq.mobile.presentation.settings.ignored_users.IgnoredUsersPresenter
import network.bisq.mobile.presentation.settings.payment_accounts.PaymentAccountsPresenter
import network.bisq.mobile.presentation.settings.reputation.ReputationPresenter
import network.bisq.mobile.presentation.settings.resources.ResourcesPresenter
import network.bisq.mobile.presentation.settings.settings.SettingsPresenter
import network.bisq.mobile.presentation.settings.support.SupportPresenter
import network.bisq.mobile.presentation.settings.user_profile.IUserProfilePresenter
import network.bisq.mobile.presentation.settings.user_profile.UserProfilePresenter
import network.bisq.mobile.presentation.shutdown.ShutdownCoordinator
import network.bisq.mobile.presentation.shutdown.ShutdownDialogPresenter
import network.bisq.mobile.presentation.startup.create_profile.CreateProfilePresenter
import network.bisq.mobile.presentation.startup.user_agreement.IAgreementPresenter
import network.bisq.mobile.presentation.startup.user_agreement.UserAgreementPresenter
import network.bisq.mobile.presentation.tabs.dashboard.DashboardPresenter
import network.bisq.mobile.presentation.tabs.dashboard.welcome_carousel.WelcomeCarouselPresenter
import network.bisq.mobile.presentation.tabs.my_trades.MyTradesPresenter
import network.bisq.mobile.presentation.tabs.my_trades.closed.ClosedTradeListPresenter
import network.bisq.mobile.presentation.tabs.my_trades.open.OpenTradeListPresenter
import network.bisq.mobile.presentation.tabs.offers.OfferbookMarketPresenter
import network.bisq.mobile.presentation.tabs.offers.usecase.ComputeOfferbookMarketListUseCase
import network.bisq.mobile.presentation.tabs.tab.ITabContainerPresenter
import network.bisq.mobile.presentation.tabs.tab.TabContainerPresenter
import network.bisq.mobile.presentation.trade.trade_chat.TradeChatPresenter
import network.bisq.mobile.presentation.trade.trade_detail.InterruptedTradePresenter
import network.bisq.mobile.presentation.trade.trade_detail.OpenTradePresenter
import network.bisq.mobile.presentation.trade.trade_detail.TradeDetailsHeaderPresenter
import network.bisq.mobile.presentation.trade.trade_detail.TradeFlowPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_1.state_a.BuyerState1aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_2.state_a.BuyerState2aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.buyer_state_3.state_b.BuyerStateMainChain3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.State4Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeStatesProvider
import network.bisq.mobile.presentation.trade.trade_detail.states.common.TradeWaitingStepPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_1.SellerState1Presenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_2.state_b.SellerState2bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_a.SellerState3aPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateLightning3bPresenter
import network.bisq.mobile.presentation.trade.trade_detail.states.seller_state_3.state_b.SellerStateMainChain3bPresenter
import org.koin.core.parameter.parametersOf
import org.koin.dsl.bind
import org.koin.dsl.module

val presentationModule =
    module {
        // Global UI state manager - uses its own scope for UI operations
        single<GlobalUiManager> { GlobalUiManager() }

        factory<NetworkStatusBannerPresenter> { NetworkStatusBannerPresenter(get(), get()) }
        factory<AlertNotificationBannerPresenter> { AlertNotificationBannerPresenter(get(), get(), get()) }
        single { ShutdownCoordinator(get(), get()) }
        factory { ShutdownDialogPresenter(get(), get(), get()) }

        factory { ResolveStartupDestinationUseCase(get(), get()) }
        factory<UserAgreementPresenter> {
            UserAgreementPresenter(
                get(),
                get(),
                get(),
            )
        } bind IAgreementPresenter::class

        factory { TabContainerPresenter(get(), get(), get(), get(), get(), get(), get(), get(), get()) } bind ITabContainerPresenter::class

        factory<ReputationPresenter> { ReputationPresenter(get(), get()) }

        factory<SupportPresenter> { SupportPresenter(get(), get(), get(), get(), get()) }

        factory<ResourcesPresenter> { ResourcesPresenter(get(), get(), get()) }

        factory<UserProfilePresenter> {
            UserProfilePresenter(
                get(),
                get(),
                get(),
            )
        } bind IUserProfilePresenter::class

        factory<DashboardPresenter> {
            DashboardPresenter(
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(), // pushNotificationServiceFacade
            )
        }

        factory {
            DeviceSecurityPresenter(
                mainPresenter = get(),
                deviceSecurityService = get(),
                settingsRepository = get(),
                appVariant = get(),
            )
        }

        factory<WelcomeCarouselPresenter> {
            WelcomeCarouselPresenter(
                mainPresenter = get(),
                settingsRepository = get(),
                pushNotificationServiceFacade = get(),
            )
        }

        factory {
            CreateProfilePresenter(
                get(),
                get(),
            )
        }

        factory { SettingsPresenter(get(), get(), get(), get(), get(), get()) }

        factory { IgnoredUsersPresenter(get(), get()) }

        factory { PaymentAccountsPresenter(get(), get()) }

        factory { ComputeOfferbookMarketListUseCase(get()) }

        // Offerbook
        factory<OfferbookMarketPresenter> { OfferbookMarketPresenter(get(), get(), get(), get(), get(), get(), get()) }

        // Take offer
        single { TakeOfferCoordinator(get(), get(), get(), get(), get()) }
        factory { TakeOfferAmountPresenter(get(), get(), get(), get()) }
        factory { TakeOfferPaymentMethodPresenter(get(), get()) }
        factory { TakeOfferBtcAddressPresenter(get(), get()) }
        factory { TakeOfferReviewPresenter(get(), get(), get(), get()) }

        // Create offer
        single { CreateOfferCoordinator(get(), get(), get()) }
        factory { CreateOfferDirectionPresenter(get(), get(), get(), get()) }
        factory { CreateOfferMarketPresenter(get(), get(), get(), get()) }
        factory { CreateOfferPricePresenter(get(), get(), get()) }
        factory { CreateOfferAmountPresenter(get(), get(), get(), get(), get(), get()) }
        factory { CreateOfferPaymentMethodPresenter(get(), get()) }
        factory { CreateOfferReviewPresenter(get(), get()) }

        // Trade steps: each is built for the trade id of the screen it shows on, passed as a parameter.
        // Trade Seller
        factory { params -> SellerState1Presenter(get(), get(), get(), params.get()) }
        factory { params -> SellerState2bPresenter(get(), get(), params.get()) }
        factory { params -> SellerState3aPresenter(get(), get(), params.get()) }
        factory { params -> SellerStateMainChain3bPresenter(get(), get(), get(), params.get()) }
        factory { params -> SellerStateLightning3bPresenter(get(), get(), params.get()) }

        // Trade Buyer
        factory { params -> BuyerState1aPresenter(get(), get(), get(), params.get()) }
        // BuyerState1bPresenter does not exist as it a static UI
        factory { params -> BuyerState2aPresenter(get(), get(), get(), params.get()) }
        factory { params -> BuyerStateMainChain3bPresenter(get(), get(), get(), params.get()) }
        factory { params -> BuyerStateLightning3bPresenter(get(), get(), params.get()) }

        // Trade, both roles
        factory { params -> TradeWaitingStepPresenter(get(), get(), params.get()) }
        factory { params -> State4Presenter(get(), get(), get(), get(), get(), params.get()) }

        // Trade General process
        factory { params ->
            val tradeId: String = params.get()
            TradeStatesProvider(
                sellerState1Presenter = get { parametersOf(tradeId) },
                sellerState2aPresenter = get { parametersOf(tradeId) },
                sellerState2bPresenter = get { parametersOf(tradeId) },
                sellerState3aPresenter = get { parametersOf(tradeId) },
                sellerStateMainChain3bPresenter = get { parametersOf(tradeId) },
                sellerStateLightning3bPresenter = get { parametersOf(tradeId) },
                state4Presenter = get { parametersOf(tradeId) },
                buyerState1aPresenter = get { parametersOf(tradeId) },
                buyerState2aPresenter = get { parametersOf(tradeId) },
                buyerState2bPresenter = get { parametersOf(tradeId) },
                buyerState3aPresenter = get { parametersOf(tradeId) },
                buyerStateMainChain3bPresenter = get { parametersOf(tradeId) },
                buyerStateLightning3bPresenter = get { parametersOf(tradeId) },
            )
        }
        single { FilterOpenTradesUseCase() }
        factory { OpenTradeListPresenter(get(), get(), get(), get(), get()) }
        factory { MyTradesPresenter(get()) }
        // Trade history dependencies
        factory { GetPaginatedClosedTradesUseCase(get()) }
        factory { ClosedTradeListPresenter(get(), get(), get(), get()) }
        factory { params -> TradeDetailsHeaderPresenter(get(), get(), get(), get(), get(), params.get()) }
        factory { params -> InterruptedTradePresenter(get(), get(), get(), get(), get(), params.get()) }
        factory { params ->
            val tradeId: String = params.get()
            TradeFlowPresenter(get(), get(), tradeId, get { parametersOf(tradeId) })
        }
        factory { params ->
            val tradeId: String = params.get()
            OpenTradePresenter(
                get(),
                get(),
                get(),
                get(),
                get(),
                headerPresenter = get { parametersOf(tradeId) },
                tradeFlowPresenter = get { parametersOf(tradeId) },
                interruptedTradePresenter = get { parametersOf(tradeId) },
            )
        }

        factory { TradeChatPresenter(get(), get(), get(), get(), get(), get(), get(), get()) }

        factory { TradeGuideOverviewPresenter(get()) } bind TradeGuideOverviewPresenter::class
        factory { TradeGuideSecurityPresenter(get()) } bind TradeGuideSecurityPresenter::class
        factory { TradeGuideProcessPresenter(get()) } bind TradeGuideProcessPresenter::class
        factory { TradeGuideTradeRulesPresenter(get(), get()) } bind TradeGuideTradeRulesPresenter::class
        factory { WalletGuideIntroPresenter(get()) } bind WalletGuideIntroPresenter::class
        factory { WalletGuideDownloadPresenter(get()) } bind WalletGuideDownloadPresenter::class
        factory { WalletGuideNewPresenter(get()) } bind WalletGuideNewPresenter::class
        factory { WalletGuideReceivingPresenter(get()) } bind WalletGuideReceivingPresenter::class

        factory<TimeProvider> { getPlatformCurrentTimeProvider() }

        single<NavigationManager> { NavigationManagerImpl(get()) }

        factory { ReportUserPresenter(get(), get()) }

        factory { PeerProfilePresenter(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }

        factory { PrivateChatPresenter(get(), get(), get(), get(), get(), get()) }

        factory { WebLinkConfirmationDialogPresenter(get(), get()) }
    }
