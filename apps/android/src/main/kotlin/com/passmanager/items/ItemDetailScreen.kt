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

/**
 * One row of an entry. A secret row holds the field itself, not its text: the text is made when
 * the row is shown or copied, so an entry opened and left masked leaves none (ADR-0013).
 */
private class DetailField(
    val label: String,
    private val plain: String,
    private val hidden: SecretText?,
    /** The web page this value names, to be opened in the phone's browser. */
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
    // Which card, or which bank, is being asked: this entry's other half is chosen in a sheet.
    var linking by remember(item.id) { mutableStateOf(false) }
    // The attachment whose removal is being asked about. A bin beside every row, one tap
    // from the row that opens it, on a file that exists nowhere else: it asks first.
    var removing by remember(item.id) { mutableStateOf<Attachment?>(null) }
    var viewing by remember(item.id) { mutableStateOf<Attachment?>(null) }
    val fields = remember(item) { item.detailFields() }
    val attachments = remember(item.id) { mutableStateListOf<Attachment>() }

    // Loaded once per item. Every attachment on the device has its header read to find the
    // ones that belong here, which is the cost of an attachment naming its item rather than
    // the other way round — and the reason an item's attachments cannot be orphaned by an
    // edit to the item.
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

    // Held here rather than by the scaffold, so that the entry comes back where it was left once
    // an attachment it shows is closed (R-ATTACH-04).
    val scroll = rememberScrollState()
    // What went wrong is said at the top of the page; a card or a file is added from its end.
    LaunchedEffect(model.failures) { if (model.failureMessage != null) scroll.scrollTo(0) }

    // Full screen and inside this activity's window, so the attachment is covered by the
    // same FLAG_SECURE as everything else. A dialog would be its own window and would not be.
    // In place of the entry rather than over it, so nothing of the entry shows, answers a tap
    // or is read out behind it (R-ATTACH-04).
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
            // Without a card to choose there is no question to ask.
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
                // No back here: once the entry is gone its route pops itself, and only while it is
                // still where the owner is (MainActivity). A delete that failed leaves the owner
                // here, told why.
                model.delete(item.id)
            },
            onCancel = { confirmingDelete = false },
        )
    }
}

/**
 * The picture in an attachment's row, when it has one.
 *
 * Decoded from the header, which is already in hand — the attachment itself stays sealed.
 * Anything without one gets a placeholder rather than a shifting layout, because a list where
 * some rows are taller than others reads as broken.
 */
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

/**
 * The other entries this one is connected to: a bank's cards, or the bank that issued a card.
 *
 * [onLink] is the way to one more. A bank always has it. A card has it until a bank lists it, and
 * only when the vault has a bank to choose: the bank is what gives the card its colour and emblem.
 */
@Composable
private fun RelatedItems(model: ItemsModel, item: VaultItem, onOpen: (VaultItem) -> Unit, onLink: () -> Unit) {
    val related = when (val payload = item.payload) {
        // Identifiers that resolve to nothing are skipped rather than shown as a broken row.
        // A card deleted elsewhere leaves its bank dangling, which is expected and is not an
        // error to report to anyone.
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
 * The card, and under it the four things done with one.
 *
 * Whether it is open and which way up it lies is this composable's own state, so both go when the
 * page is left: a card left open behind a screen lock is a card open to whoever picks the phone up
 * next. Closed, it is drawn from what a closed card shows; the number and the code become text only
 * while the owner has them open or copies them (ADR-0013).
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
            // Without the spaces it is drawn with: a payment form that takes 16 characters would
            // cut the last three digits off a number pasted with them.
            CopyRoundAction("Number", "card number", number, sensitive = true, clipboard, each)
            // The two other things a payment form asks for, one tap each, without showing them.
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

/**
 * The first letter of a name the owner typed, capitalised the way the owner's language does
 * it — `istanbul` becomes İ under a Turkish locale, not I — and taken by code point, so a name
 * that starts outside the basic plane is not cut in half.
 */
internal fun initialOf(name: String, locale: Locale = Locale.getDefault()): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    val end = trimmed.offsetByCodePoints(0, 1)
    return trimmed.substring(0, end).uppercase(locale)
}

/** One place a card is saved, as a chip. */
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
                // Grows with the letter in it.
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

/**
 * The passwords this account used to have.
 *
 * Shown because the only reason to keep them is to answer "have I used this one before",
 * which cannot be answered by a list nobody can read. Hidden by default like every other
 * secret here — an old password is still a password, and on most accounts it is one the
 * owner has reused somewhere else.
 */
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
        // The field's name stays here. What the clip is labelled, which copies are marked
        // secret and when one is taken back are the clipboard's to decide, for every row.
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

/** Only the fields this kind actually has, and only the ones that are filled in. */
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
        // Nothing: a card's four printed fields are drawn on the card face above, where they
        // are in the places they are printed. Repeating them as labelled rows underneath would
        // be the same four facts twice.
        is ItemPayload.Card -> Unit
        is ItemPayload.Bank -> {
            if (!p.isNamedByItsBank()) plain("Bank", p.bankName)
            fields.add(DetailField("Account", "", p.accountNumber, drawn = Iban::spaced))
            hidden("Password", p.password)
        }
        // A person is drawn as a contact is, by PersonHero and PersonDetails, not as rows.
        is ItemPayload.Identity -> return emptyList()
        // A note's text is the note, drawn as a page above rather than as a row named Notes.
        is ItemPayload.Note -> return emptyList()
    }
    hidden("Notes", payload.notes)
    return fields.filter { !it.isEmpty }
}

/** The eye beside a value that is being kept back. Says what it will do, and to [what]. */
@Composable
private fun RevealAction(shown: Boolean, what: String, onToggle: () -> Unit) {
    IconAction(
        glyph = if (shown) Glyphs.HIDE else Glyphs.SHOW,
        label = if (shown) "Hide the $what" else "Show the $what",
        onClick = onToggle,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A value that is being kept back, drawn rather than typed.
 *
 * Always [Metrics.Mask.DOTS] dots, whatever the value's length: a mask that tracks the length
 * publishes it, and the length is most of what a guess needs. Circles rather than a bullet
 * character, so the shape does not change with the face that happens to be loaded and cannot be
 * reordered by a right-to-left language.
 */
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

/**
 * What the entry is, above what it holds: its kind as a tile, its name, and its kind as a word.
 *
 * The kind is said twice on purpose — as the tile's colour, and as a word under the name —
 * because the colour is quick and the word is certain, and one of the two is unavailable to
 * whoever cannot see the other. The tile wears the same logo or letter it wears in the list,
 * so the entry that was tapped is recognisably the one that opened. The name here is the
 * screen's title; the bar shows it only once this has scrolled away.
 */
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
            // The surface's own quiet ink, not the kind's colour: the tile beside it already
            // says the colour, and a word in the tint does not reach 4.5:1 on the light theme.
            Text(
                item.category.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A person at the top of their identity, the way a contact opens: the circle with their
 * initials, their name as the screen's heading, where they work under it, and the name the
 * entry goes by in the list as a tag, when it is not simply their name.
 *
 * An identity with no name yet is headed by the entry's name instead, and has no tag.
 */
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

/**
 * The ways of reaching a person, in one card, the way a contact lists them: the value first and
 * large, what it is under it and small, its glyph at the start and its copy at the end. No rules
 * between the lines — the glyphs already make the column.
 *
 * The notes are a card of their own under it: they are kept back, and they are not a way of
 * reaching anyone.
 */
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
 * A note's text, on a page of its own: a card with a bar along its top — what it is, then show
 * and copy, where every other kept-back value has them — and the text under it at reading size
 * and the width of the card.
 *
 * Kept back until asked for, like every secret on this screen: notes are where recovery codes
 * end up. Kept back, the page says so and all of it is a place to tap. It looks the same whatever
 * the note says: a cover that followed the text would publish its length and its shape.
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

/** What a kept-back note shows in place of its text: that it is hidden, and how to see it. */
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

// Showing a short note does not make the card jump.
private val NotePageHeight = 140.dp

/** What the screen is headed by: an identity's person when it names one, else the entry. */
private fun VaultItem.heading(): String = when (val p = payload) {
    is ItemPayload.Identity -> fullNameOf(p.firstName, p.lastName).ifEmpty { p.title }
    else -> p.title
}

/** The tile beside an entry's name: larger than a row's, so the screen has a clear top. */
private const val HeroTile = 56

// The same size as on the editor, so the person does not change size when the form is saved.
private const val PersonHeroSize = 88
