package network.bisq.mobile.presentation.community.contacts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import network.bisq.mobile.data.replicated.user.contact_list.ContactListEntryVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVO
import network.bisq.mobile.data.replicated.user.profile.UserProfileVOExtension.id
import network.bisq.mobile.data.service.contacts.ContactsServiceFacade
import network.bisq.mobile.data.service.user_profile.UserProfileServiceFacade
import network.bisq.mobile.data.utils.PlatformImage
import network.bisq.mobile.domain.analytics.AnalyticsEvent
import network.bisq.mobile.domain.utils.DateUtils
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.base.BasePresenter
import network.bisq.mobile.presentation.common.ui.components.organisms.SnackbarType
import network.bisq.mobile.presentation.common.ui.navigation.NavRoute
import network.bisq.mobile.presentation.main.MainPresenter

/**
 * Contacts tab of the Community hub. Renders straight from
 * [ContactsServiceFacade.contacts] — never a navigation-time snapshot — so a mutation made
 * elsewhere (remove on Peer Profile) is already reflected here on back-navigation.
 */
class ContactsPresenter(
    mainPresenter: MainPresenter,
    private val contactsServiceFacade: ContactsServiceFacade,
    private val userProfileServiceFacade: UserProfileServiceFacade,
) : BasePresenter(mainPresenter) {
    override fun analyticsScreenEvent(): AnalyticsEvent.ScreenOpened = AnalyticsEvent.ScreenOpened.CommunityContacts

    // Seeded synchronously from the facade's CURRENT value, so an already-loaded list renders
    // without an empty-state flash. isLoading comes from the facade's OWN loaded signal — a
    // StateFlow's first emission cannot distinguish "not loaded yet" from "genuinely empty"
    // (it replays its empty initial value immediately), which on Connect showed "no contacts
    // yet" for the seconds the subscription snapshot took to arrive over Tor.
    private val _uiState =
        MutableStateFlow(
            ContactsListUiState(
                contacts = contactsServiceFacade.contacts.value.map { it.toListItem() },
                isLoading = !contactsServiceFacade.isLoaded.value,
            ),
        )
    val uiState: StateFlow<ContactsListUiState> = _uiState.asStateFlow()

    val userProfileIconProvider: suspend (UserProfileVO) -> PlatformImage
        get() = userProfileServiceFacade::getUserProfileIcon

    override fun onViewAttached() {
        super.onViewAttached()
        contactsServiceFacade.contacts
            .combine(contactsServiceFacade.isLoaded) { entries, isLoaded ->
                entries.map { it.toListItem() } to isLoaded
            }.onEach { (items, isLoaded) ->
                _uiState.update { state ->
                    state.copy(
                        contacts = items,
                        isLoading = !isLoaded,
                        // An entry removed elsewhere (or by a re-pair) closes its pending dialog.
                        pendingRemoval = state.pendingRemoval?.let { pending -> items.firstOrNull { it.id == pending.id } },
                    )
                }
            }.launchIn(presenterScope)
    }

    fun onAction(action: ContactsUiAction) {
        when (action) {
            is ContactsUiAction.OnContactClick -> navigateTo(NavRoute.PeerProfile(action.profileId))

            is ContactsUiAction.OnContactLongClick ->
                _uiState.update { state ->
                    if (state.isRemoving) state else state.copy(pendingRemoval = state.contacts.firstOrNull { it.id == action.profileId })
                }

            ContactsUiAction.OnConfirmRemove -> onConfirmRemove()

            ContactsUiAction.OnDismissRemoveDialog ->
                _uiState.update { if (it.isRemoving) it else it.copy(pendingRemoval = null) }
        }
    }

    /**
     * Same contract as the Peer Profile removal: a `false` result means nothing changed (already
     * gone, or a demo-mode no-op the facade has already explained), so it is neither tracked nor
     * announced; the failure copy does not claim
     * the contact is unchanged, because on Connect a timed-out call may still have been applied by
     * the node. The list renders from [ContactsServiceFacade.contacts], so it settles on its own.
     */
    private fun onConfirmRemove() {
        val pending = _uiState.value.pendingRemoval ?: return
        if (_uiState.value.isRemoving) return
        _uiState.update { it.copy(isRemoving = true) }
        presenterScope.launch {
            // finally: a scope cancelled mid-call (view detached) must not leave the dialog locked.
            val result =
                try {
                    contactsServiceFacade.removeContact(pending.id)
                } finally {
                    _uiState.update { it.copy(pendingRemoval = null, isRemoving = false) }
                }
            result
                .onSuccess { changed ->
                    if (!changed) return@onSuccess
                    analyticsService.track(AnalyticsEvent.Contact.Removed)
                    showSnackbar("mobile.community.contacts.remove.success".i18n())
                }.onFailure {
                    log.e(it) { "Contact remove failed" }
                    analyticsService.track(AnalyticsEvent.Contact.ActionFailed(AnalyticsEvent.Contact.FailedAction.REMOVE))
                    showSnackbar("mobile.community.contacts.remove.failed".i18n(), type = SnackbarType.ERROR)
                }
        }
    }

    private fun ContactListEntryVO.toListItem(): ContactListItemUiState =
        ContactListItemUiState(
            id = userProfile.id,
            peerProfile = userProfile,
            trustScore = trustScore ?: 0.0,
            contactReason = contactReason,
            dateAddedLabel = DateUtils.toDateTime(date),
            tag = tag?.takeIf { it.isNotBlank() },
        )
}

sealed interface ContactsUiAction {
    data class OnContactClick(
        val profileId: String,
    ) : ContactsUiAction

    /** Long-press or the screen-reader action on a card: asks to confirm its removal. */
    data class OnContactLongClick(
        val profileId: String,
    ) : ContactsUiAction

    data object OnConfirmRemove : ContactsUiAction

    data object OnDismissRemoveDialog : ContactsUiAction
}
