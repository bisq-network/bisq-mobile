package network.bisq.mobile.presentation.community.contacts

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import network.bisq.mobile.i18n.i18n
import network.bisq.mobile.presentation.common.ui.components.atoms.icons.WarningIcon
import network.bisq.mobile.presentation.common.ui.components.molecules.dialog.ConfirmationDialog
import network.bisq.mobile.presentation.common.ui.i18n.i18nText
import network.bisq.mobile.presentation.common.ui.theme.BisqTheme
import network.bisq.mobile.presentation.common.ui.utils.ExcludeFromCoverage

/**
 * Confirmation before removing a contact, shared by every entry point that removes one.
 *
 * Confirm rather than undo: removal discards the user's tag and notes, and re-adding resolves the
 * profile through the same network lookup that may just have failed, so an undo cannot be
 * guaranteed.
 */
@Composable
fun RemoveContactDialog(
    peerName: String,
    isRemoving: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmationDialog(
        headline = "mobile.community.contacts.remove.headline".i18n(),
        headlineColor = BisqTheme.colors.warning,
        headlineLeftIcon = { WarningIcon() },
        message = i18nText("mobile.community.contacts.remove.message", peerName),
        confirmButtonText = "mobile.community.contacts.remove.confirm".i18n(),
        dismissButtonText = "action.cancel".i18n(),
        confirmButtonLoading = isRemoving,
        verticalButtonPlacement = true,
        onConfirm = onConfirm,
        onDismiss = { onDismiss() },
    )
}

@ExcludeFromCoverage
@Preview
@Composable
private fun RemoveContactDialogPreview() {
    BisqTheme.Preview {
        RemoveContactDialog(peerName = "SatoshiFan#1234", isRemoving = false, onConfirm = {}, onDismiss = {})
    }
}
