package com.passmanager.desktop.link.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.BrandMark
import com.passmanager.desktop.ui.components.CategoryTile
import com.passmanager.desktop.ui.components.EndedText
import com.passmanager.desktop.ui.components.FieldCard
import com.passmanager.desktop.ui.components.FieldRow
import com.passmanager.desktop.ui.components.GlyphPlate
import com.passmanager.desktop.ui.components.PaneHeader
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PrimaryButton
import com.passmanager.desktop.ui.components.ScrollPane
import com.passmanager.desktop.ui.components.SecondaryButton
import com.passmanager.desktop.ui.components.SectionFootnote
import com.passmanager.desktop.ui.components.cardNumberRow
import com.passmanager.desktop.ui.components.expiryDrawn
import com.passmanager.desktop.ui.components.label
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item

/** Where an entry's page stands with the phone. */
internal class PageLook(
    /** Every field, once the phone sent them. */
    val fetched: EntryFields?,
    /** Whether this phone can send them. */
    val wholeEntries: Boolean,
    /** They are being asked for. */
    val waiting: Boolean,
    /** Only the password is being asked for. */
    val asking: Boolean,
    /** Something is: one request at a time. */
    val busy: Boolean,
)

/**
 * One entry of the phone's. It opens with what the list already told and asks the phone nothing;
 * every other field comes with one request and is forgotten with the page.
 */
@Composable
internal fun EntryPage(
    entry: Item,
    brand: BrandMark?,
    look: PageLook,
    /** Set when the page is in the list's place. */
    onBack: (() -> Unit)?,
    onShowAll: () -> Unit,
    /** The keys go back to the page: a clicked button would keep Enter for itself. */
    afterClick: () -> Unit,
    actions: AgentActions,
) {
    val copy = { field: FieldRow, value: String -> actions.copy(field.label, value, field.secret) }
    ScrollPane {
        if (onBack != null) PaneHeader(title = "", onBack = onBack)
        Column(
            Modifier.padding(top = if (onBack == null) Metrics.Space.XL.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
                CategoryTile(entry.kind(), entry.title, brand, size = Metrics.Size.TILE_HERO)
                Column(Modifier.weight(1f)) {
                    EndedText(entry.title, MaterialTheme.typography.headlineSmall, Modifier.semantics { heading() }, maxLines = 2)
                    Text(
                        entry.kind().label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (look.fetched != null) {
                val rows = remember(look.fetched) { look.fetched.values.map(::rowOf) }
                if (rows.isEmpty()) SectionFootnote("Nothing filled in yet.") else FieldCard(rows, afterClick, copy)
                SectionFootnote(listOfNotNull(staysOnPhone(look.fetched), "These fields are forgotten when you leave this page.").joinToString(" "))
            } else {
                val known = remember(entry) {
                    listOf(FieldRow("Username", entry.username), FieldRow("Address", entry.url)).filter { !it.isEmpty }
                }
                if (known.isNotEmpty()) FieldCard(known, afterClick, copy)
                RestOnPhone(
                    if (known.isEmpty()) "The fields are on your phone" else "The rest is on your phone",
                    look,
                    onShowAll,
                    // Beside the list, the entry's row has this button already.
                    onCopyPassword = { actions.copyPassword(entry.id) }.takeIf { onBack != null && entry.hasPassword },
                )
            }
        }
    }
}

/** What is not here yet, and the one button that brings it. */
@Composable
private fun RestOnPhone(title: String, look: PageLook, onShowAll: () -> Unit, onCopyPassword: (() -> Unit)?) {
    PanelCard {
        Column(Modifier.padding(Metrics.Space.M.dp), verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
                GlyphPlate(Glyphs.LOCK)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (look.wholeEntries) "Your phone asks you, then sends every field."
                        else "Update PassManager on your phone to see every field here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (look.waiting || (look.asking && onCopyPassword != null)) {
                // As tall as the buttons it stands for, so the card keeps its height.
                Asking(Modifier.height(Metrics.Size.FIELD_DESKTOP.dp))
            } else if (look.wholeEntries || onCopyPassword != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp)) {
                    if (look.wholeEntries) PrimaryButton("Show all fields", onShowAll, enabled = !look.busy)
                    if (onCopyPassword != null) SecondaryButton("Copy password", onCopyPassword, enabled = !look.busy, glyph = Glyphs.COPY)
                }
            }
        }
    }
}

private fun rowOf(value: EntryFields.Value): FieldRow {
    val label = when (value.field) {
        EntryField.Username -> "Username"
        EntryField.Password -> "Password"
        EntryField.Address -> "Address"
        EntryField.Notes -> "Notes"
        EntryField.CardNumber -> return cardNumberRow(value.text)
        EntryField.CardExpiry -> return FieldRow("Expiry", value.text.reveal(::expiryDrawn))
        EntryField.CardCode -> "Security code (CVC)"
        EntryField.Cardholder -> "Cardholder"
        EntryField.UsedWith -> "Used with"
        EntryField.BankName -> "Bank"
        EntryField.AccountNumber -> "Account"
        EntryField.PersonName -> "Name"
        EntryField.Email -> "Email"
        EntryField.Phone -> "Phone"
        EntryField.Company -> "Company"
    }
    return if (value.field.secret) FieldRow(label, value.text) else FieldRow(label, value.text.reveal { it })
}

/** What of the entry was not sent; null when all of it was. */
private fun staysOnPhone(entry: EntryFields): String? {
    val parts = listOfNotNull(
        when (entry.previousPasswords) {
            0 -> null
            1 -> "the previous password"
            else -> "previous passwords"
        },
        when (entry.attachments) {
            0 -> null
            1 -> "1 attachment"
            else -> "${entry.attachments} attachments"
        },
    )
    if (parts.isEmpty()) return null
    val one = parts.size == 1 && entry.previousPasswords + entry.attachments == 1
    return parts.joinToString(" and ").replaceFirstChar(Char::uppercase) + (if (one) " stays" else " stay") + " on your phone."
}
