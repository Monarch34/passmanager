package com.passmanager.pairing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.passmanager.design.Glyphs
import com.passmanager.ui.components.GlyphTile
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.Sheet
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.SheetCancel
import com.passmanager.ui.components.SheetConfirm
import com.passmanager.ui.components.rememberArmed
import com.passmanager.ui.theme.CodeStyle
import com.passmanager.ui.theme.style
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.passmanager.link.wire.EntryField
import com.passmanager.pairing.PairingModel

/**
 * "Send this password?", or "Send this whole entry?" — the one question the whole link exists
 * to ask.
 *
 * Drawn over whatever screen is showing, because a request can arrive while the owner is
 * looking at the vault rather than at the session. Everything about how it is drawn is a
 * decision about who can press Send:
 *
 * - **It is part of the activity's own window, not a dialog.** A dialog is a second window,
 *   and the defences set on the activity's — `FLAG_SECURE`, hidden overlays, touches dropped
 *   while something covers the screen — are per window. The button that releases a password
 *   is the last place to be standing outside them.
 * - **The entry's name comes from this phone's vault** ([PairingModel] looks it up), never
 *   from the desktop, so what is named is what is sent.
 * - **Send is dead for the first moments.** A request is timed by the other end. A desktop
 *   that wanted a password could wait until a finger was already coming down on that part of
 *   the screen; a button that ignores the first moments ([rememberArmed]) gives the eye time to
 *   arrive before the finger counts.
 * - **There is no way to dismiss it by accident into a yes.** Touches outside the sheet are
 *   swallowed, Back means Deny, and an unanswered request denies itself after thirty seconds
 *   (the machine's rule, not this screen's).
 */
@Composable
fun ApprovalSheet(model: PairingModel) {
    val approval = model.approval ?: return

    BackHandler { model.deny() }

    ApprovalSheetContent(approval, armed = rememberArmed(approval.req), onDeny = model::deny, onSend = model::approve)
}

/** The sheet itself, from plain values. */
@Composable
internal fun ApprovalSheetContent(approval: PairingModel.Approval, armed: Boolean, onDeny: () -> Unit, onSend: () -> Unit) {
    val whole = approval.whole
    Sheet(
        title = if (whole == null) "Send this password?" else "Send this whole entry?",
        // Back denies. It is the safe answer, and it is the same answer a request gets if it
        // is left alone: an unanswered one denies itself after thirty seconds.
        onCancel = onDeny,
        content = {
            PanelCard {
                PanelRow {
                    GlyphTile(whole?.category?.style?.glyph ?: Glyphs.KEY, MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(
                            approval.title.ifEmpty { "Untitled entry" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (approval.subtitle.isNotEmpty()) {
                            Text(
                                approval.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (whole != null) {
                    PanelRowDivider(TileRowInset)
                    PanelRow {
                        GlyphTile(Glyphs.SHOW, MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(sentence(whole.fields), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                PanelRowDivider(TileRowInset)
                PanelRow {
                    GlyphTile(Glyphs.DESKTOP, MaterialTheme.colorScheme.onSurfaceVariant)
                    // One under the other: side by side, large text leaves the name no room.
                    Column(Modifier.weight(1f)) {
                        Text(
                            approval.desktop,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // The same style the pairing screens show the check number in, because it is
                        // the same number and it is compared by eye against the computer's screen.
                        Text(approval.sas, style = CodeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(
                if (whole == null) {
                    // How long it stays there is that computer's setting, which this phone is not
                    // told; a promise about it here could be false.
                    "It's copied to that computer's clipboard. If you didn't just ask for it there, deny it."
                } else {
                    "All of these are shown on that computer until you leave the entry there. " +
                        "If you didn't just ask for them there, deny it."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        actions = {
            SheetCancel(onDeny, label = "Deny")
            SheetConfirm(if (whole == null) "Send" else "Send all", onSend, enabled = armed)
        },
    )
}

/** The fields that would go, as a sentence starts: "Username, password and notes". */
private fun sentence(fields: List<EntryField>): String {
    val names = fields.map(::nameOf).ifEmpty { listOf("only its title") }
    val list = if (names.size == 1) names.single() else names.dropLast(1).joinToString(", ") + " and " + names.last()
    return list.replaceFirstChar(Char::uppercaseChar)
}

private fun nameOf(field: EntryField): String = when (field) {
    EntryField.Username -> "username"
    EntryField.Password -> "password"
    EntryField.Address -> "address"
    EntryField.Notes -> "notes"
    EntryField.CardNumber -> "number"
    EntryField.CardExpiry -> "expiry"
    EntryField.CardCode -> "security code"
    EntryField.Cardholder -> "cardholder"
    EntryField.UsedWith -> "where it is used"
    EntryField.BankName -> "bank"
    EntryField.AccountNumber -> "account"
    EntryField.PersonName -> "name"
    EntryField.Email -> "email"
    EntryField.Phone -> "phone"
    EntryField.Company -> "company"
}
