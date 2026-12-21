package network.bisq.mobile.presentation.offer.create_offer.direction

sealed interface CreateOfferDirectionUiAction {
    data object OnBuySelect : CreateOfferDirectionUiAction

    data object OnSellSelect : CreateOfferDirectionUiAction

    data object OnClose : CreateOfferDirectionUiAction

    data object OnNavigateToReputation : CreateOfferDirectionUiAction

    data object OnDismissSellerReputationWarning : CreateOfferDirectionUiAction
}
