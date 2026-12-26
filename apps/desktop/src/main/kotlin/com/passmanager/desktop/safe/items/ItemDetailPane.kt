package com.passmanager.desktop.safe.items

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.readableSize
import com.passmanager.desktop.ui.components.ConfirmSheet
import com.passmanager.desktop.ui.components.CopyAction
import com.passmanager.desktop.ui.components.EndedText
import com.passmanager.desktop.ui.components.FieldCard
import com.passmanager.desktop.ui.components.FieldRow
import com.passmanager.desktop.ui.components.FileDialogs
import com.passmanager.desktop.ui.components.Glyph
import com.passmanager.desktop.ui.components.GlyphPlate
import com.passmanager.desktop.ui.components.IconAction
import com.passmanager.desktop.ui.components.ItemTile
import com.passmanager.desktop.ui.components.LocalWindowFrame
import com.passmanager.desktop.ui.components.MarkableText
import com.passmanager.desktop.ui.components.PaneHeader
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PanelRow
import com.passmanager.desktop.ui.components.PanelRowDivider
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.RevealToggle
import com.passmanager.desktop.ui.components.RowText
import com.passmanager.desktop.ui.components.ScrollPane
import com.passmanager.desktop.ui.components.SecondaryButton
import com.passmanager.desktop.ui.components.SectionFootnote
import com.passmanager.desktop.ui.components.SectionHeader
import com.passmanager.desktop.ui.components.cardNumberRow
import com.passmanager.desktop.ui.components.expiryDrawn
import com.passmanager.desktop.ui.components.label
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession

/**
 * One entry, read. Every secret starts hidden and every field can be copied; the copy of a
 * secret is taken back off the clipboard after the interval the settings name.
 */
@Composable
fun ItemDetailPane(
    model: ItemsModel,
    item: VaultItem,
    onEdit: () -> Unit,
    onOpen: (VaultItem) -> Unit,
    onBack: (() -> Unit)?,
    onDeleted: () -> Unit,
) {
    var confirmingDelete by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    val fields = remember(item) { item.detailFields() }

    viewing?.let { open ->
        AttachmentPane(model.attachments, open) { viewing = null }
        return
    }

    ScrollPane {
        if (onBack != null) PaneHeader(title = "", onBack = onBack)

        Column(
            Modifier.padding(top = if (onBack == null) Metrics.Space.XL.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
            ) {
                ItemTile(item, model.brands.of(item.id.value), size = Metrics.Size.TILE_HERO)
                Column(Modifier.weight(1f)) {
                    EndedText(item.payload.title, MaterialTheme.typography.headlineSmall, Modifier.semantics { heading() }, maxLines = 2)
                    Text(
                        item.category.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SecondaryButton("Edit", onEdit, glyph = Glyphs.EDIT)
                IconAction(
                    Glyphs.DELETE,
                    "Delete entry",
                    onClick = { confirmingDelete = true },
                    tint = MaterialTheme.colorScheme.error,
                )
            }

            if (fields.isEmpty()) {
                SectionFootnote("Nothing filled in yet.")
            } else {
                FieldCard(fields) { field, value -> model.copy(value, field.secret) }
            }

            RelatedItems(model, item, onOpen)

            (item.payload as? ItemPayload.Bank)?.previousPasswords?.takeIf { it.isNotEmpty() }?.let {
                PreviousPasswords(it, model::copy)
            }

            Attachments(model.attachments, item, onView = { viewing = it })
        }
    }

    if (confirmingDelete) {
        ConfirmSheet(
            title = "Delete “${item.payload.title}”?",
            body = "The entry and its attachments are removed from this safe.\nThis can't be undone.",
            confirm = "Delete",
            onConfirm = {
                confirmingDelete = false
                model.delete(item.id, onDeleted)
            },
            onCancel = { confirmingDelete = false },
            destructive = true,
        )
    }
}

/** The other entries this one is connected to: a bank's cards, or the banks that issued a card. */
@Composable
private fun RelatedItems(model: ItemsModel, item: VaultItem, onOpen: (VaultItem) -> Unit) {
    val related = model.relatedTo(item)
    if (related.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader(if (item.payload is ItemPayload.Bank) "Cards" else "Issued by")
        PanelCard {
            related.forEachIndexed { index, other ->
                PanelRow(onClick = { onOpen(other) }) {
                    ItemTile(other, model.brands.of(other.id.value))
                    RowText(other.payload.title, other.category.label, Modifier.weight(1f))
                    Glyph(
                        Glyphs.CHEVRON,
                        label = null,
                        size = Metrics.Size.GLYPH_INLINE,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (index < related.size - 1) PanelRowDivider(TileRowInset)
            }
        }
    }
}

/** The passwords this account used to have, hidden by default like every other secret here. */
@Composable
private fun PreviousPasswords(passwords: List<SecretText>, copy: (value: String, sensitive: Boolean) -> Unit) {
    var shown by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader("Previous passwords")
        PanelCard {
            PanelRow {
                Text(
                    if (shown) "Kept for banks that refuse a password used before." else "${passwords.size} saved",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                RevealToggle(shown, "previous passwords") { shown = !shown }
            }
            if (shown) {
                passwords.forEach { password ->
                    PanelRowDivider()
                    PanelRow {
                        Box(Modifier.weight(1f)) {
                            // Shown because the owner asked to see them; gone with the pane.
                            MarkableText(password.reveal { it }, CodeStyle) { copy(it, true) }
                        }
                        CopyAction("this password") { password.reveal { copy(it, true) } }
                    }
                }
            }
        }
    }
}

/**
 * The files kept with the entry. Removing one asks first: there is no undo here, and an icon
 * beside a row is an easy thing to hit on the way to the row.
 */
@Composable
private fun Attachments(model: AttachmentsModel, item: VaultItem, onView: (Attachment) -> Unit) {
    // Null until they have been read, so that an entry that has some is never said to have none.
    var listed by remember(item.id) { mutableStateOf<List<Attachment>?>(null) }
    var removing by remember(item.id) { mutableStateOf<Attachment?>(null) }
    val frame = LocalWindowFrame.current

    LaunchedEffect(item.id, model.changes) { model.list(item) { listed = it } }

    val attachments = listed ?: return
    val canAdd = attachments.size < VaultSession.MaxAttachmentsPerItem
    Column {
        SectionHeader("Attachments", Modifier.padding(bottom = Metrics.Space.XXS.dp)) {
            if (canAdd) {
                QuietButton("Add", {
                    val chosen = FileDialogs.open(frame, "Attach a file") ?: return@QuietButton
                    model.attach(item, chosen)
                }, glyph = Glyphs.ATTACH)
            }
        }
        PanelCard {
            if (attachments.isEmpty()) {
                PanelRow {
                    Text(
                        "Nothing attached yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                attachments.forEachIndexed { index, attachment ->
                    PanelRow(onClick = { onView(attachment) }) {
                        AttachmentThumbnail(attachment)
                        RowText(
                            attachment.filename.ifEmpty { "Attachment" },
                            readableSize(attachment.size),
                            Modifier.weight(1f),
                        )
                        IconAction(
                            Glyphs.DELETE,
                            "Remove ${attachment.filename.ifEmpty { "this attachment" }}",
                            onClick = { removing = attachment },
                        )
                    }
                    if (index < attachments.size - 1) PanelRowDivider(TileRowInset)
                }
            }
        }
        if (!canAdd) {
            SectionFootnote(
                "An entry holds at most ${VaultSession.MaxAttachmentsPerItem} attachments.",
                Modifier.padding(top = Metrics.Space.XS.dp),
            )
        }
    }

    removing?.let { attachment ->
        ConfirmSheet(
            title = "Remove “${attachment.filename.ifEmpty { "Attachment" }}”?",
            body = "The file is removed from this entry. This can't be undone.",
            confirm = "Remove",
            onConfirm = {
                removing = null
                model.delete(attachment)
            },
            onCancel = { removing = null },
            destructive = true,
        )
    }
}

/** Where a divider starts under a row that begins with a tile: under the row's text. */
internal val TileRowInset = (Metrics.Space.M + Metrics.Size.TILE_DESKTOP + Metrics.Space.S).dp

/**
 * One attachment, opened.
 *
 * An image is shown here, decrypted into memory and nowhere else. Anything else has no
 * viewer in this application and is offered as a copy to save where the user chooses — which
 * is the one place this application writes plaintext to disk, and it says so.
 */
@Composable
private fun AttachmentPane(model: AttachmentsModel, attachment: Attachment, onClose: () -> Unit) {
    val frame = LocalWindowFrame.current
    val isImage = attachment.mimeType.startsWith("image/")
    var image by remember(attachment.id) { mutableStateOf<ImageBitmap?>(null) }
    // Until a picture has been opened, nothing is said about it: it is neither drawn nor undrawable.
    var opened by remember(attachment.id) { mutableStateOf(!isImage) }
    LaunchedEffect(attachment.id) {
        if (isImage) {
            model.image(attachment) {
                image = it
                opened = true
            }
        }
    }

    ScrollPane(spacing = Metrics.Space.M) {
        PaneHeader(
            title = attachment.filename.ifEmpty { "Attachment" },
            onBack = onClose,
            backGlyph = Glyphs.CLOSE,
            backLabel = "Close",
        ) {
            SecondaryButton("Save a copy", {
                val target = FileDialogs.save(frame, "Save a copy", attachment.filename.ifEmpty { "attachment" })
                    ?: return@SecondaryButton
                // Written because the owner chose a place for it; the footnote says it is plain.
                model.saveCopy(attachment, target)
            }, glyph = Glyphs.EXPORT)
        }

        val picture = image
        if (picture != null) {
            Image(
                bitmap = picture,
                contentDescription = attachment.filename,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = ImageMaxHeight.dp)
                    .clip(ImageShape)
                    .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outlineVariant, ImageShape),
                contentScale = ContentScale.Fit,
            )
        } else if (opened) {
            PanelCard {
                PanelRow {
                    GlyphPlate(if (isImage) Glyphs.IMAGE else Glyphs.ATTACH)
                    RowText(
                        if (isImage) "This image can't be shown here" else "This file can't be shown here",
                        "Save a copy to open it in another app.",
                        Modifier.weight(1f),
                    )
                }
            }
        }
        SectionFootnote("A saved copy isn't encrypted. It's yours to delete when you're done with it.")
    }
}

private const val ImageMaxHeight = 900
private val ImageShape = RoundedCornerShape(Metrics.Radius.FIELD.dp)

@Composable
private fun AttachmentThumbnail(attachment: Attachment) {
    val image = remember(attachment.id) {
        attachment.thumbnail?.let(::imageBitmap)
    }

    Box(
        Modifier
            .size(Metrics.Size.TILE_DESKTOP.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, ThumbnailShape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.size(Metrics.Size.TILE_DESKTOP.dp).clip(ThumbnailShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                attachment.filename.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val ThumbnailShape = RoundedCornerShape(Metrics.Radius.TILE.dp)

/** Only the fields this kind actually has, and only the ones that are filled in. */
private fun VaultItem.detailFields(): List<FieldRow> {
    val fields = mutableListOf<FieldRow>()
    fun plain(label: String, value: String) = fields.add(FieldRow(label, value))
    fun hidden(label: String, value: SecretText) = fields.add(FieldRow(label, value))

    when (val p = payload) {
        is ItemPayload.Login -> {
            plain("Username", p.username)
            hidden("Password", p.password)
            plain("Address", p.address)
        }
        is ItemPayload.Card -> {
            fields += cardNumberRow(p.cardNumber)
            plain("Expiry", expiryDrawn(p.cardExpiry))
            hidden("Security code (CVC)", p.cardCvc)
            plain("Cardholder", p.cardholderName)
        }
        is ItemPayload.Bank -> {
            plain("Bank", p.bankName)
            hidden("Account", p.accountNumber)
            hidden("Password", p.password)
        }
        is ItemPayload.Identity -> {
            plain("Name", "${p.firstName} ${p.lastName}".trim())
            plain("Email", p.email)
            plain("Phone", p.phone)
            plain("Address", p.address)
            plain("Company", p.company)
        }
        is ItemPayload.Note -> Unit
    }
    hidden("Notes", payload.notes)
    return fields.filter { !it.isEmpty }
}
