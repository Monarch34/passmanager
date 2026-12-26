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
 * Drawn over whatever screen is showing, in the activity's own window: a dialog would be outside that
 * window's defences. Send is dead for the first moments ([rememberArmed]), because the desktop chooses when
 * a request comes, and a finger may be on its way down.
 */
@Composable
fun ApprovalSheet(model: PairingModel) {
    val approval = model.approval ?: return

    BackHandler { model.deny() }

    ApprovalSheetContent(approval, armed = rememberArmed(approval.req), onDeny = model::deny, onSend = model::approve)
}

@Composable
internal fun ApprovalSheetContent(approval: PairingModel.Approval, armed: Boolean, onDeny: () -> Unit, onSend: () -> Unit) {
    val whole = approval.whole
    Sheet(
        title = if (whole == null) "Send this password?" else "Send this whole entry?",
        // Back denies.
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
                    // Not side by side: large text would leave the name no room.
                    Column(Modifier.weight(1f)) {
                        Text(
                            approval.desktop,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(approval.sas, style = CodeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(
                if (whole == null) {
                    // How long it stays there is that computer's setting, which this phone does not know.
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

/** As a sentence starts: "Username, password and notes". */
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
