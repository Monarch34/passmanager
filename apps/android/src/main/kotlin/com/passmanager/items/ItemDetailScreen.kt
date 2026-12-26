package com.passmanager.items

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.readableSize
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.Iban
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CardLook
import com.passmanager.ui.components.CardPrint
import com.passmanager.ui.components.CategoryTile
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.CopyAction
import com.passmanager.ui.components.CopyRoundAction
import com.passmanager.ui.components.CopyTarget
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.components.IconAction
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.RoundAction
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.SectionHeader
import com.passmanager.ui.components.VirtualCard
import com.passmanager.ui.components.inertWhile
import com.passmanager.ui.components.notices
import com.passmanager.ui.theme.CodeStyle
import com.passmanager.ui.theme.PillShape
import com.passmanager.ui.theme.atDrawingSize
import com.passmanager.ui.theme.isNamedByItsBank
import com.passmanager.ui.theme.label
import com.passmanager.ui.theme.tint
import com.passmanager.items.attachments.AttachmentViewerScreen
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.QuietButton
import com.passmanager.ui.components.ScreenScaffold

/** A secret row holds the field and not its text, which is made only when it is shown or copied (ADR-0013). */
private class DetailField(
    val label: String,
    private val plain: String,
    private val hidden: SecretText?,
    /** Set when the value is a web page the phone's browser can open. */
    val site: String? = null,
    /** How the value is laid out to be read. A copy is of the value itself. */
    val drawn: (String) -> String = { it },
) {
    val secret: Boolean get() = hidden != null
    val isEmpty: Boolean get() = hidden?.isEmpty ?: plain.isEmpty()
    fun value(): String = hidden?.reveal { it } ?: plain
}

@Composable
fun ItemDetailScreen(
    model: ItemsModel,
    item: VaultItem,
    onEdit: () -> Unit,
    onOpen: (VaultItem) -> Unit,
    onBack: () -> Unit,
    /** A bank's "Add a card": a new card, already linked to this bank. */
    onAddCard: () -> Unit = {},
) {
    var confirmingDelete by remember { mutableStateOf(false) }
    var linking by remember(item.id) { mutableStateOf(false) }
    var removing by remember(item.id) { mutableStateOf<Attachment?>(null) }
    var viewing by remember(item.id) { mutableStateOf<Attachment?>(null) }
    val fields = remember(item) { item.detailFields() }
    val attachments = remember(item.id) { mutableStateListOf<Attachment>() }

    fun reloadAttachments() = model.attachments(item) {
        attachments.clear()
        attachments.addAll(it)
    }
    LaunchedEffect(item.id, model.restores) { reloadAttachments() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        model.pickerClosed()
        if (uri != null) {
            model.attach(item, uri) { reloadAttachments() }
        }
    }

    // Held here, so that the entry comes back where it was after an attachment is closed (R-ATTACH-04).
    val scroll = rememberScrollState()
    // The failure is said at the top of the page; a card or a file is added from its end.
    LaunchedEffect(model.failures) { if (model.failureMessage != null) scroll.scrollTo(0) }

    // Not a dialog, whose window would lack FLAG_SECURE. In place of the entry and not over it, so that nothing
    // of the entry shows or answers a tap behind it (R-ATTACH-04).
    viewing?.let { open ->
        AttachmentViewerScreen(open, preview = { model.preview(open) }, onBack = { viewing = null })
        return
    }

    ScreenScaffold(
        title = item.heading(),
        onBack = onBack,
        modifier = Modifier.inertWhile(confirmingDelete || linking || removing != null),
        heroTitle = true,
        scroll = scroll,
        actions = {
            IconAction(Glyphs.EDIT, "Edit entry", onEdit)
            IconAction(Glyphs.DELETE, "Delete entry", { confirmingDelete = true })
        },
    ) {
        FailureLine(model.failureMessage, onDismiss = model::dismissFailure)
        when (val payload = item.payload) {
            is ItemPayload.Identity -> {
                PersonHero(payload)
                PersonDetails(payload, model.clipboard)
            }
            is ItemPayload.Card -> {
                val look = model.brands.look(payload.colour, CardNumber.closedView(payload.cardNumber), model.brands.of(item.id))
                CardSection(payload, look, model.clipboard)
            }
            else -> Hero(item, model.brands.of(item.id))
        }
        (item.payload as? ItemPayload.Note)?.notes?.takeUnless { it.isEmpty }?.let { body ->
            NoteBody(body, model.clipboard)
        }
        if (fields.isNotEmpty()) {
            PanelCard {
                fields.forEachIndexed { index, field ->
                    DetailRow(field, model.clipboard)
                    if (index < fields.size - 1) PanelRowDivider()
                }
            }
        }
        (item.payload as? ItemPayload.Card)?.linkedApps?.takeIf { it.isNotEmpty() }?.let { apps ->
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
                SectionHeader("Used with")
                PanelCard {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp),
                        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
                        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
                    ) {
                        apps.forEach { AppChip(it) }
                    }
                }
            }
        }
        RelatedItems(model, item, onOpen) {
            // Without a card to choose there is nothing to ask.
            val bank = item.payload as? ItemPayload.Bank
            if (bank != null && model.items.cardsFor(item.id, bank.cardIds).isEmpty()) onAddCard() else linking = true
        }
        (item.payload as? ItemPayload.Bank)?.previousPasswords?.takeIf { it.isNotEmpty() }?.let {
            PreviousPasswords(it)
        }
        Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
            val full = attachments.size >= VaultSession.MaxAttachmentsPerItem
            SectionHeader("Attachments") {
                if (!full) {
                    QuietButton("Add", {
                        model.pickerOpened()
                        picker.launch("*/*")
                    }, glyph = Glyphs.ATTACH)
                }
            }
            if (attachments.isEmpty()) {
                SectionFootnote(AttachmentsKept)
            } else {
                PanelCard {
                    attachments.forEachIndexed { index, attachment ->
                        val name = attachment.filename.ifEmpty { "Attachment" }
                        PanelRow(onClick = { viewing = attachment }) {
                            AttachmentThumbnail(attachment)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                )
                                Text(
                                    readableSize(attachment.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconAction(
                                Glyphs.DELETE,
                                "Remove $name",
                                onClick = { removing = attachment },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (index < attachments.size - 1) PanelRowDivider(TileRowInset)
                    }
                }
            }
            if (full) {
                SectionFootnote("An entry holds at most ${VaultSession.MaxAttachmentsPerItem} attachments.")
            }
        }
    }

    removing?.let { attachment ->
        ConfirmSheet(
            title = "Remove this attachment?",
            body = "\u201c${attachment.filename.ifEmpty { "Attachment" }}\u201d is removed from the " +
                "entry. This can't be undone.",
            confirm = "Remove",
            destructive = true,
            onConfirm = {
                removing = null
                model.deleteAttachment(attachment.id) { reloadAttachments() }
            },
            onCancel = { removing = null },
        )
    }

    if (linking) {
        val bank = item.payload as? ItemPayload.Bank
        LinkSheet(
            title = if (bank != null) "Add a card" else "Which bank is it from?",
            choices = if (bank != null) model.items.cardsFor(item.id, bank.cardIds) else model.items.filter { it.payload is ItemPayload.Bank },
            model = model,
            bank = item.id,
            onPick = {
                linking = false
                if (bank != null) model.linkCard(it.id, item.id) else model.linkCard(item.id, it.id)
            },
            onCancel = { linking = false },
            onNew = if (bank == null) null else {
                {
                    linking = false
                    onAddCard()
                }
            },
        )
    }

    if (confirmingDelete) {
        ConfirmSheet(
            title = "Delete \u201c${item.payload.title}\u201d?",
            body = "The entry and its attachments are deleted from this vault. This can't be undone.",
            confirm = "Delete",
            destructive = true,
            onConfirm = {
                confirmingDelete = false
                // No onBack(): once the entry is gone its route pops itself. After a failure the owner stays here, told why.
                model.delete(item.id)
            },
            onCancel = { confirmingDelete = false },
        )
    }
}

/** Drawn from the header; the attachment itself stays sealed. */
@Composable
internal fun AttachmentThumbnail(attachment: Attachment) {
    val image = remember(attachment.id) {
        attachment.thumbnail?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }?.asImageBitmap()
    }

    Box(
        Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, ThumbnailShape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(ThumbnailShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                attachment.filename.substringAfterLast('.', "").take(4).uppercase()
                    .ifEmpty { "FILE" },
                style = MaterialTheme.typography.labelSmall.atDrawingSize(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private val ThumbnailShape = RoundedCornerShape(8.dp)

/** A card has [onLink] until a bank lists it, and only when the vault has a bank to choose. */
@Composable
private fun RelatedItems(model: ItemsModel, item: VaultItem, onOpen: (VaultItem) -> Unit, onLink: () -> Unit) {
    val related = when (val payload = item.payload) {
        // One that names nothing is skipped: a card deleted elsewhere leaves its identifier in the bank.
        is ItemPayload.Bank -> payload.cardIds.mapNotNull { id -> model.items.firstOrNull { it.id == id } }
        is ItemPayload.Card -> model.items.banksOf(item.id)
        else -> return
    }
    val bank = item.payload is ItemPayload.Bank
    val canLink = bank || related.isEmpty() && model.items.any { it.payload is ItemPayload.Bank }
    if (related.isEmpty() && !canLink) return

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader(if (bank) "Cards" else "Issued by")
        PanelCard {
            related.forEachIndexed { index, other ->
                LinkedRow(other, model.brands, onClick = { onOpen(other) }) {
                    Glyph(
                        Glyphs.CHEVRON,
                        label = null,
                        size = Metrics.Size.GLYPH_INLINE,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = Metrics.Alpha.TRAILING / 100f),
                    )
                }
                if (index < related.size - 1) PanelRowDivider(TileRowInset)
            }
            if (canLink) {
                if (related.isNotEmpty()) PanelRowDivider(TileRowInset)
                AddRow(if (bank) "Add a card" else "Choose the bank", onLink)
            }
        }
    }
}

/**
 * [open] and [back] are kept here, so that both go when the page is left. A closed card is drawn without
 * making text of its number or its code (ADR-0013).
 */
@Composable
private fun CardSection(card: ItemPayload.Card, look: CardLook, clipboard: CopyTarget) {
    var open by remember(card) { mutableStateOf(false) }
    var back by remember(card) { mutableStateOf(false) }
    val closed = CardNumber.closedView(card.cardNumber)
    val number = { card.cardNumber.reveal { CardNumber.withoutSeparators(it) } }
    val print = CardPrint(
        title = card.title,
        number = if (open) CardNumber.groups(number()) else CardNumber.masked(closed),
        expiry = CardNumber.expiry(card.cardExpiry),
        holder = card.cardholderName,
        code = if (open) card.cardCvc.reveal { it } else "•".repeat(card.cardCvc.length),
        codeOnFront = CardNumber.codeOnFront(closed),
    )
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) {
        VirtualCard(look, print, back, onTurn = { back = !back })
        // Two to a row when larger text leaves four of them no room for their words; three have it.
        val actions = 2 + (if (card.cardExpiry.isNotEmpty()) 1 else 0) + (if (card.cardCvc.isEmpty) 0 else 1)
        FlowRow(
            Modifier.widthIn(max = Metrics.Size.CARD_FACE_MAX.dp),
            maxItemsInEachRow = if (actions == 4 && LocalDensity.current.fontScale > WordsFitFourAcross) 2 else 4,
        ) {
            val each = Modifier.weight(1f)
            val toggle = if (open) "Hide" else "Show"
            RoundAction(if (open) Glyphs.HIDE else Glyphs.SHOW, toggle, "$toggle the card's details", { open = !open }, each)
            // Without spaces: a form that takes 16 characters would cut the last three digits off.
            CopyRoundAction("Number", "card number", number, sensitive = true, clipboard, each)
            if (card.cardExpiry.isNotEmpty()) {
                CopyRoundAction("Expiry", "expiry date", { print.expiry }, sensitive = true, clipboard, each)
            }
            if (!card.cardCvc.isEmpty) {
                CopyRoundAction("CVC", "security code", { card.cardCvc.reveal { it } }, sensitive = true, clipboard, each)
            }
        }
    }
}

private const val WordsFitFourAcross = 1.4f

/** Upper case as the owner's language has it (`i` is `İ` in Turkish), and never half of a surrogate pair. */
internal fun initialOf(name: String, locale: Locale = Locale.getDefault()): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    val end = trimmed.offsetByCodePoints(0, 1)
    return trimmed.substring(0, end).uppercase(locale)
}

@Composable
private fun AppChip(name: String) {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, PillShape)
            .padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(with(LocalDensity.current) { 22.sp.toDp() })
                .background(MaterialTheme.colorScheme.secondaryContainer, PillShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initialOf(name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

/** Hidden by default: an old password is often still used somewhere else. */
@Composable
private fun PreviousPasswords(passwords: List<SecretText>) {
    var shown by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader("Previous passwords")
        PanelCard {
            PanelRow {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (shown) "Kept for banks that refuse a password used before."
                        else "${passwords.size} saved",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RevealAction(shown, "previous passwords") { shown = !shown }
            }
            if (shown) {
                passwords.forEach { password ->
                    PanelRowDivider()
                    PanelRow {
                        Text(
                            password.reveal { it },
                            Modifier.fillMaxWidth(0.86f),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(field: DetailField, clipboard: CopyTarget) {
    var shown by remember { mutableStateOf(false) }

    PanelRow {
        Column(Modifier.weight(1f)) {
            Text(
                field.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (field.secret && !shown) {
                MaskedValue(CodeStyle)
            } else {
                Text(
                    field.drawn(field.value()),
                    style = if (field.secret) CodeStyle else MaterialTheme.typography.bodyLarge,
                )
            }
        }
        if (field.secret) {
            RevealAction(shown, field.label.lowercase()) { shown = !shown }
        }
        if (field.site != null) OpenSiteAction(field.site)
        CopyAction(field.label.lowercase(), field::value, field.secret, clipboard)
    }
}

/** Hands [site] to the phone's browser. The application itself never loads it. */
@Composable
private fun OpenSiteAction(site: String) {
    val browser = LocalUriHandler.current
    val notices = notices()
    IconAction(
        Glyphs.WEB,
        "Open the site",
        onClick = {
            try {
                browser.openUri(site)
            } catch (_: IllegalArgumentException) {
                notices.say("No app on this phone can open that address.")
            }
        },
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun VaultItem.detailFields(): List<DetailField> {
    val fields = mutableListOf<DetailField>()
    fun plain(label: String, value: String) = fields.add(DetailField(label, value, null))
    fun hidden(label: String, value: SecretText) = fields.add(DetailField(label, "", value))

    when (val p = payload) {
        is ItemPayload.Login -> {
            plain("Username", p.username)
            hidden("Password", p.password)
            fields.add(DetailField("Address", p.address, null, site = webPage(p.address)))
        }
        // Drawn on the card, by CardSection.
        is ItemPayload.Card -> Unit
        is ItemPayload.Bank -> {
            if (!p.isNamedByItsBank()) plain("Bank", p.bankName)
            fields.add(DetailField("Account", "", p.accountNumber, drawn = Iban::spaced))
            hidden("Password", p.password)
        }
        // Drawn by PersonHero and PersonDetails.
        is ItemPayload.Identity -> return emptyList()
        // Drawn by NoteBody.
        is ItemPayload.Note -> return emptyList()
    }
    hidden("Notes", payload.notes)
    return fields.filter { !it.isEmpty }
}

@Composable
private fun RevealAction(shown: Boolean, what: String, onToggle: () -> Unit) {
    IconAction(
        glyph = if (shown) Glyphs.HIDE else Glyphs.SHOW,
        label = if (shown) "Hide the $what" else "Show the $what",
        onClick = onToggle,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Always the same number of dots: a mask as long as the value would publish its length. */
@Composable
private fun MaskedValue(shownAs: TextStyle) {
    Box(contentAlignment = Alignment.CenterStart) {
        // An empty line of the text it stands for, so that showing the value moves nothing.
        Text("", Modifier.clearAndSetSemantics {}, style = shownAs)
        Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Mask.GAP.dp)) {
            val colour = MaterialTheme.colorScheme.onSurface
            repeat(Metrics.Mask.DOTS) {
                Box(Modifier.size(Metrics.Mask.DOT.dp).background(colour, CircleShape))
            }
        }
    }
}

@Composable
private fun Hero(item: VaultItem, brand: BrandMark?) {
    Row(
        Modifier.fillMaxWidth().padding(top = Metrics.Space.XXS.dp),
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryTile(
            item.category,
            item.payload.title,
            brand,
            size = HeroTile,
            glyphSize = Metrics.Size.GLYPH_TILE_HERO + 4,
            shape = RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                item.payload.title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            // Not in the kind's colour, which does not reach 4.5:1 on the light theme.
            Text(
                item.category.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PersonHero(person: ItemPayload.Identity) {
    val name = fullNameOf(person.firstName, person.lastName)
    Column(
        Modifier.fillMaxWidth().padding(top = Metrics.Space.XS.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PersonAvatar(initialsOf(person.firstName, person.lastName, ""), size = PersonHeroSize)
        Text(
            name.ifEmpty { person.title },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = Metrics.Space.M.dp).semantics { heading() },
        )
        if (person.company.isNotBlank()) {
            Text(
                person.company,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Metrics.Space.XXS.dp),
            )
        }
        if (name.isNotEmpty() && !name.equals(person.title.trim(), ignoreCase = true)) {
            Box(Modifier.padding(top = Metrics.Space.S.dp)) { EntryNameTag(person.title) }
        }
    }
}

@Composable
private fun PersonDetails(person: ItemPayload.Identity, clipboard: CopyTarget) {
    val lines = listOf(
        Glyphs.PHONE to DetailField("Phone", person.phone, null),
        Glyphs.EMAIL to DetailField("Email", person.email, null),
        Glyphs.PLACE to DetailField("Address", person.address, null),
    ).filter { (_, field) -> !field.isEmpty }
    if (lines.isNotEmpty()) {
        PanelCard(Modifier.padding(top = Metrics.Space.XS.dp)) {
            Column(Modifier.padding(vertical = Metrics.Space.XS.dp)) {
                lines.forEach { (glyph, field) -> ContactRow(glyph, field, clipboard) }
            }
        }
    }
    if (!person.notes.isEmpty) {
        PanelCard {
            Column(Modifier.padding(vertical = Metrics.Space.XS.dp)) {
                ContactRow(Glyphs.NOTE, DetailField("Notes", "", person.notes), clipboard)
            }
        }
    }
}

@Composable
private fun ContactRow(glyph: String, field: DetailField, clipboard: CopyTarget) {
    var shown by remember { mutableStateOf(false) }
    PanelRow {
        Glyph(glyph, label = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = Metrics.Space.XXS.dp)) {
            if (field.secret && !shown) {
                MaskedValue(MaterialTheme.typography.bodyLarge)
            } else {
                Text(field.value(), style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                field.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (field.secret) {
            RevealAction(shown, field.label.lowercase()) { shown = !shown }
        }
        CopyAction(field.label.lowercase(), field::value, field.secret, clipboard)
    }
}

/**
 * Kept back like every secret here: notes are where recovery codes end up. The cover is the same whatever the
 * note says, since one that followed the text would publish its length.
 */
@Composable
private fun NoteBody(body: SecretText, clipboard: CopyTarget) {
    var shown by remember(body) { mutableStateOf(false) }
    val colours = MaterialTheme.colorScheme
    PanelCard {
        Row(
            Modifier.fillMaxWidth().padding(start = Metrics.Space.M.dp, end = Metrics.Space.XXS.dp),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Glyphs.NOTE, label = null, size = Metrics.Size.GLYPH_INLINE, tint = colours.onSurfaceVariant)
            Text(
                "Note",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = colours.onSurfaceVariant,
            )
            RevealAction(shown, "note") { shown = !shown }
            CopyAction("note", { body.reveal { it } }, sensitive = true, clipboard = clipboard)
        }
        PanelRowDivider(inset = 0.dp)
        if (shown) {
            Text(
                body.reveal { it },
                Modifier.fillMaxWidth().heightIn(min = NotePageHeight).padding(Metrics.Space.M.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            CoveredPage { shown = true }
        }
    }
}

@Composable
private fun CoveredPage(onShow: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = NotePageHeight)
            .clickable(role = Role.Button, onClick = onShow)
            .padding(Metrics.Space.M.dp),
        verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph(Glyphs.HIDE, label = null, tint = quiet)
        Text("Hidden. Tap to read it.", style = MaterialTheme.typography.bodyMedium, color = quiet)
    }
}

// So that showing a short note does not make the card jump.
private val NotePageHeight = 140.dp

private fun VaultItem.heading(): String = when (val p = payload) {
    is ItemPayload.Identity -> fullNameOf(p.firstName, p.lastName).ifEmpty { p.title }
    else -> p.title
}

private const val HeroTile = 56

// The same as on the editor, so that the person does not change size on save.
private const val PersonHeroSize = 88
