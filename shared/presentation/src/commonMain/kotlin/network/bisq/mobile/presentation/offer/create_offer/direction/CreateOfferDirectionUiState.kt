package network.bisq.mobile.presentation.offer.create_offer.direction

data class CreateOfferDirectionUiState(
    val headline: String = "",
    /** Localized name to highlight inside [headline]; null when no market is preselected. */
    val marketName: String? = null,
    val stepsLength: Int = 7,
    val showSellerReputationWarning: Boolean = false,
)
