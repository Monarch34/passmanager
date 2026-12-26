package com.passmanager.items

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.passmanager.design.CardFaces
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.Iban
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.RequiredField
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.password.PasswordGenerator
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.items.attachments.AttachmentDraft
import com.passmanager.items.attachments.AttachmentViewerScreen
import com.passmanager.ui.components.AddAttachmentPill
import com.passmanager.ui.components.AttachmentTiles
import com.passmanager.ui.components.BareField
import com.passmanager.ui.components.CardField
import com.passmanager.ui.components.CardFieldDivider
import com.passmanager.ui.components.CardGrouping
import com.passmanager.ui.components.BrandMark
import com.passmanager.ui.components.CardLook
import com.passmanager.ui.components.CardPrint
import com.passmanager.ui.components.CategoryChip
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.ExpiryField
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.FieldInput
import com.passmanager.ui.components.FieldOffers
import com.passmanager.ui.components.GeneratorSheet
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.components.HiddenField
import com.passmanager.ui.components.IbanGrouping
import com.passmanager.ui.components.IconAction
import com.passmanager.ui.components.Offer
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.PasswordField
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.ScreenScaffold
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.SectionHeader
import com.passmanager.ui.components.SmallVirtualCard
import com.passmanager.ui.components.TileRowInset
import com.passmanager.ui.components.inertWhile
import com.passmanager.ui.theme.ButtonShape
import com.passmanager.ui.theme.CategoryOrder
import com.passmanager.ui.theme.PillShape
import com.passmanager.ui.theme.label
import com.passmanager.vault.Attachment
import com.passmanager.vault.VaultSession

@Composable
fun AddEditItemScreen(
    model: ItemsModel,
    existing: VaultItem?,
    onDone: () -> Unit,
    startAs: ItemCategory? = null,
    forBank: String? = null,
    title: String = "",
) {
    // Asked of the model rather than remembered here (R-FLOW-12): the screen is built again on
    // a turn, a new font size or theme, and when a window grows to two panes, and the draft has
    // to be there each time. The model lets it go when the editor closes and when the vault locks.
    val editor = remember(model, existing?.id, startAs, forBank, title) {
        model.editors.draft(EditorKey(existing?.id?.value, startAs, forBank, title)) { EditorDraft(existing, startAs, title) }
    }
    var category by editor::category
    val fields = editor.fields
    val required = editor.required
    var generating by editor::generating
    var discarding by editor::discarding
    var linking by editor::linking
    var opening by editor::opening
    val draft = editor.attachments
    val newId = editor.newId

    LaunchedEffect(existing?.id, model.restores) {
        if (existing != null) {
            model.attachments(existing) {
                draft.saved.clear()
                draft.saved.addAll(it)
            }
        }
    }

    val images = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        model.pickerClosed()
        if (uri != null) model.readPicked(uri, draft::add)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        model.pickerClosed()
        if (uri != null) model.readPicked(uri, draft::add)
    }

    val covered = generating || discarding || linking

    // One rule for both buttons (R-BANK-04): a new card written from a bank belongs to it. The
    // editor closes only once the entry is saved (R-FLOW-07).
    fun save() {
        fields.addDraftedApp()
        // Every gap is named at once and the cursor goes to the first (R-FLOW-09): one at a time
        // would send the owner back to Save once for each field.
        val gaps = required.gaps(category)
        if (gaps.isNotEmpty()) {
            required.named = true
            required.focus(gaps.first()).requestFocus()
            return
        }
        model.saveFromEditor(
            fields.toItem(category, existing, newId),
            forBank = forBank.takeIf { existing == null },
            draft = draft,
            picked = if (category == ItemCategory.BANK) fields.pickedCards else emptySet(),
            onSaved = onDone,
        )
    }

    fun leave() {
        if (fields.dirty || draft.changed) discarding = true else onDone()
    }

    // Back means the same as the arrow, including the question it may raise. Without this it
    // would fall through to the route stack and the typed form would be gone with no warning.
    BackHandler(enabled = !covered) { leave() }

    // Held here rather than by the scaffold, so that an attachment opened from the bottom of the
    // form gives the form back where it was left (R-ATTACH-04).
    val scroll = rememberScrollState()

    // In place of the editor, not over it: drawn over a form that is still there, the form
    // showed through the attachment, took its taps and was read out under it (R-ATTACH-04). What
    // was typed lives in [fields], above this, and so does not go with the form.
    opening?.let { open ->
        val picked = draft.picked(open)
        AttachmentViewerScreen(
            open,
            preview = { if (picked != null) model.preview(picked) else model.preview(open) },
            onBack = { opening = null },
        )
        return
    }

    // Not dimmed while something is missing: a grey button says no without saying why, and a
    // press is what names the gaps (R-FLOW-08).
    val canSave = !model.saving
    ScreenScaffold(
        title = when {
            existing != null -> "Edit entry"
            forBank != null -> "New card"
            else -> "New ${category.label.lowercase()}"
        },
        onBack = { leave() },
        modifier = Modifier.inertWhile(covered),
        scroll = scroll,
        backGlyph = Glyphs.CLOSE,
        backLabel = "Close",
        actions = { SaveAction(enabled = canSave, onClick = ::save) },
    ) {
        FailureLine(model.failureMessage, onDismiss = model::dismissFailure)
        if (existing == null && startAs == null) {
            // Wrapped rather than scrolled: five kinds fit in two short lines on the narrowest
            // phone, and a kind that has to be scrolled to is a kind nobody finds.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
            ) {
                CategoryOrder.forEach { option ->
                    CategoryChip(option.label, category == option) {
                        category = option
                        // Gaps are named once Save finds them, and Save has not looked at this kind.
                        required.named = false
                    }
                }
            }
        }
        when (category) {
            // A note is a page and an identity is a person; each has a form of its own. Every
            // other kind is a title, the fields it holds, then its notes.
            ItemCategory.NOTE -> NoteForm(fields, required)
            ItemCategory.IDENTITY -> IdentityForm(fields, required)
            else -> {
                var typingCode by remember { mutableStateOf(false) }
                if (category == ItemCategory.CARD) {
                    CardLooks(model, fields, existing?.id ?: forBank?.let(model::item)?.id, typingCode)
                }
                PanelCard {
                    if (category == ItemCategory.LOGIN) {
                        // First, because it gives the title. A web address here; identity has a field
                        // with the same label and the same backing property, and there it is a street.
                        CardField(
                            Glyphs.WEB,
                            "Address",
                            fields.address,
                            {
                                fields.address = it
                                model.nameSite(it, fields::nameAfterSite)
                            },
                            input = FieldInput.WebAddress,
                        )
                        CardFieldDivider()
                    }
                    CardField(
                        Glyphs.LABEL,
                        "Title",
                        fields.title,
                        { fields.title = it },
                        error = required.problem(RequiredField.TITLE),
                        focus = required.focus(RequiredField.TITLE),
                    )
                }
                when (category) {
                    ItemCategory.LOGIN -> PanelCard {
                        CardField(
                            Glyphs.PERSON,
                            "Username",
                            fields.username,
                            { fields.username = it },
                            input = FieldInput.Email,
                        ) {
                            if (fields.username.isEmpty()) {
                                val common = remember(model.items) { model.commonUsernames() }
                                if (common.isNotEmpty()) {
                                    FieldOffers { common.forEach { Offer(it) { fields.username = it } } }
                                }
                            }
                        }
                        CardFieldDivider()
                        PasswordField(
                            "Password",
                            fields.password,
                            { fields.password = it },
                            error = required.problem(RequiredField.PASSWORD),
                            focus = required.focus(RequiredField.PASSWORD),
                            onSuggest = {
                                fields.password = PasswordGenerator.generate(PasswordRecipe()).reveal { it }
                            }.takeIf { existing == null },
                        ) { generating = true }
                    }
                    ItemCategory.CARD -> {
                        val securityCode = remember { FocusRequester() }
                        PanelCard {
                            // In the order they are read off a card.
                            CardField(
                                Glyphs.CREDIT_CARD,
                                "Number",
                                fields.cardNumber,
                                { fields.cardNumber = CardNumber.digitsOf(it) },
                                secret = true,
                                revealed = true,
                                error = required.problem(RequiredField.CARD_NUMBER),
                                supporting = "The check digit of this number doesn't match. Look for a wrong or missing digit."
                                    .takeIf { CardNumber.isMistyped(fields.cardNumber) },
                                focus = required.focus(RequiredField.CARD_NUMBER),
                                input = FieldInput.Digits,
                                // Digits are stored; the grouping is drawn. Keeping the separators out
                                // of the value is what lets the field regroup a number the moment it
                                // turns out to be an Amex, and what keeps the vault free of typography.
                                transform = CardGrouping,
                            )
                            CardFieldDivider()
                            ExpiryField(
                                fields.cardExpiry,
                                { fields.cardExpiry = it },
                                onWhole = securityCode::requestFocus,
                                focus = required.focus(RequiredField.CARD_EXPIRY),
                                error = required.problem(RequiredField.CARD_EXPIRY),
                            )
                            CardFieldDivider()
                            HiddenField(
                                Glyphs.LOCK,
                                "Security code (CVC)",
                                fields.cardCvc,
                                { fields.cardCvc = it.filter(Char::isDigit).take(4) },
                                called = "security code",
                                modifier = Modifier.onFocusChanged { typingCode = it.hasFocus },
                                input = FieldInput.Digits,
                                // Said rather than enforced, and only of a code that was left: every
                                // one is too short until its third digit.
                                supporting = "Security codes are 3 or 4 digits."
                                    .takeIf { !typingCode && fields.cardCvc.isNotEmpty() && fields.cardCvc.length !in 3..4 },
                                focus = securityCode,
                            )
                            CardFieldDivider()
                            CardField(
                                Glyphs.PERSON,
                                "Cardholder",
                                fields.cardholderName,
                                { fields.cardholderName = it },
                                input = FieldInput.Name,
                            )
                        }
                    }
                    ItemCategory.BANK -> PanelCard {
                        CardField(Glyphs.BANK, "Bank", fields.bankName, { fields.bankName = it }, input = FieldInput.Name)
                        CardFieldDivider()
                        // Secret, but not Digits: an IBAN starts with letters, and a keypad would
                        // make one impossible to type.
                        HiddenField(
                            Glyphs.NUMBER,
                            "Account",
                            fields.accountNumber,
                            { fields.accountNumber = it },
                            called = "account number",
                            transform = IbanGrouping,
                            supporting = "The check digits of this IBAN don't match. Look for a wrong or missing character."
                                .takeIf { Iban.isMistyped(fields.accountNumber) },
                            error = required.problem(RequiredField.ACCOUNT_NUMBER),
                            focus = required.focus(RequiredField.ACCOUNT_NUMBER),
                        )
                        CardFieldDivider()
                        PasswordField("Password", fields.password, { fields.password = it }) { generating = true }
                    }
                    else -> Unit
                }
                PanelCard { NotesField(fields) }
                // What the entry is linked to comes after everything typed into it, as a section
                // of its own, so the notes above are never read as part of it.
                when (category) {
                    ItemCategory.CARD -> LinkedApps(fields)
                    ItemCategory.BANK -> CardLinks(model, fields) { linking = true }
                    else -> Unit
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
            SectionHeader("Attachments")
            val shown = draft.shown
            if (shown.isNotEmpty()) {
                // Removed without a question: like a cleared field, it is only gone once
                // the entry is saved, and closing without saving brings it back (R-ATTACH-06).
                AttachmentTiles(shown, onOpen = { opening = it }, onRemove = draft::remove)
            }
            if (shown.size < VaultSession.MaxAttachmentsPerItem) {
                Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
                    AddAttachmentPill("Add image", Glyphs.IMAGE, {
                        model.pickerOpened()
                        images.launch("image/*")
                    })
                    AddAttachmentPill("Add file", Glyphs.ATTACH, {
                        model.pickerOpened()
                        files.launch("*/*")
                    })
                }
            } else {
                SectionFootnote("An entry holds at most ${VaultSession.MaxAttachmentsPerItem} attachments.")
            }
            SectionFootnote(AttachmentsKept)
        }
    }

    if (generating) {
        GeneratorSheet(
            onUse = {
                fields.password = it
                generating = false
            },
            onCancel = { generating = false },
        )
    }

    if (linking) {
        val bank = existing?.id ?: newId
        LinkSheet(
            title = "Add a card",
            choices = model.items.cardsFor(bank, fields.cardIds),
            model = model,
            bank = bank,
            onPick = {
                fields.pick(it.id)
                linking = false
            },
            onCancel = { linking = false },
        )
    }

    if (discarding) {
        ConfirmSheet(
            title = "Discard changes?",
            body = "Your changes haven't been saved and will be lost.",
            confirm = "Discard",
            destructive = true,
            onConfirm = {
                discarding = false
                onDone()
            },
            onCancel = { discarding = false },
            cancel = "Keep editing",
        )
    }
}

/**
 * The bank's own cards, each with the way to take it off, and the way to another of the vault's.
 *
 * A card is only ever picked: a link is an identifier, and one typed by hand would name nothing.
 * It is not made here either, because the bank it would be linked to may not be saved yet.
 */
@Composable
private fun CardLinks(model: ItemsModel, fields: EditableFields, onAdd: () -> Unit) {
    val cards = model.items.filter { it.category == ItemCategory.CARD }
    val linked = fields.cardIds.mapNotNull { id -> cards.firstOrNull { it.id == id } }
    val more = linked.size < cards.size

    SectionHeader("Cards")
    if (cards.isEmpty()) {
        SectionFootnote("Save the bank, then add its cards from its page.")
        return
    }
    PanelCard {
        linked.forEachIndexed { index, card ->
            LinkedRow(card, model.brands) {
                IconAction(Glyphs.DISCONNECT, "Unlink ${card.payload.title}", onClick = { fields.unlink(card.id) })
            }
            if (more || index < linked.lastIndex) PanelRowDivider(TileRowInset)
        }
        if (more) AddRow("Add a card", onAdd)
    }
}

/** Which editor a draft belongs to: the entry it edits, or what a new one starts as. */
internal data class EditorKey(val id: String?, val startAs: ItemCategory?, val forBank: String?, val title: String)

/**
 * Everything an open editor holds that the screen drawing it must not take with it
 * (R-FLOW-12): the fields, the files picked for it, and which sheet was open over it. Held by
 * [OpenEditors], never by the composition and never in the instance state.
 */
internal class EditorDraft(existing: VaultItem?, startAs: ItemCategory?, title: String) {
    var category by mutableStateOf(existing?.category ?: startAs ?: ItemCategory.LOGIN)
    val fields = EditableFields(existing, title)
    val required = RequiredCheck(fields)

    // Both kinds that have a password have exactly one, so one flag is enough to say which
    // field a generated password belongs to.
    var generating by mutableStateOf(false)
    var discarding by mutableStateOf(false)
    var linking by mutableStateOf(false)
    var opening by mutableStateOf<Attachment?>(null)

    /** Files are held here until Save, like every field (R-ATTACH-06), and let go with the editor. */
    val attachments = AttachmentDraft()

    /**
     * The name a new entry will have, chosen once: a save that fails after the entry went in
     * is tried again onto the same entry, not onto a second one.
     */
    val newId = ItemId.random()

    /** The editor has closed: the files it was holding go now, not when the draft is collected. */
    fun close() = attachments.close()
}

/**
 * What a save found missing (R-FLOW-08, R-FLOW-09), read off [fields] as they are typed.
 *
 * Nothing is named until Save is pressed: a form that opens covered in red for fields not yet
 * reached is a form telling the owner off for starting. From the first press on, each gap is
 * named under its field and the name goes the moment the field is filled.
 */
internal class RequiredCheck(private val fields: EditableFields) {
    var named by mutableStateOf(false)
    private val cursor = RequiredField.entries.associateWith { FocusRequester() }

    fun gaps(category: ItemCategory): List<RequiredField> =
        RequiredField.of(category).filterNot { it.isFilledBy(valueOf(it)) }

    fun focus(field: RequiredField): FocusRequester = cursor.getValue(field)

    fun problem(field: RequiredField): String? {
        val value = valueOf(field)
        if (!named || field.isFilledBy(value)) return null
        return when (field) {
            RequiredField.TITLE -> "Give this entry a title."
            RequiredField.PASSWORD -> "Enter the password."
            RequiredField.CARD_NUMBER ->
                if (value.isEmpty()) "Enter the card number." else "A card number has 12 to 19 digits."
            RequiredField.CARD_EXPIRY ->
                if (value.isEmpty()) {
                    "Enter the month and year it expires."
                } else {
                    "Use the month and year printed on the card, like 08/29."
                }
            RequiredField.NOTE -> "Write the note."
            RequiredField.FIRST_NAME -> "Enter a first name."
            RequiredField.ACCOUNT_NUMBER -> "Enter the account number or IBAN."
        }
    }

    private fun valueOf(field: RequiredField): String = when (field) {
        RequiredField.TITLE -> fields.title
        RequiredField.PASSWORD -> fields.password
        RequiredField.CARD_NUMBER -> fields.cardNumber
        RequiredField.CARD_EXPIRY -> fields.cardExpiry
        RequiredField.NOTE -> fields.notes
        RequiredField.FIRST_NAME -> fields.firstName
        RequiredField.ACCOUNT_NUMBER -> fields.accountNumber
    }
}

/** One holder for every field any kind might use, so switching kind keeps what was typed. */
internal class EditableFields(existing: VaultItem?, title: String = "") {
    var title by mutableStateOf(existing?.payload?.title ?: title)
    var notes by mutableStateOf(existing?.payload?.notes?.reveal { it }.orEmpty())

    var username by mutableStateOf("")
    var address by mutableStateOf("")
    var password by mutableStateOf("")
    var cardholderName by mutableStateOf("")
    var cardNumber by mutableStateOf("")
    var cardCvc by mutableStateOf("")
    var cardExpiry by mutableStateOf("")
    var cardColour by mutableIntStateOf(0)
    var linkedApps by mutableStateOf(emptyList<String>())

    /** An app typed but not yet added. Kept here so that it outlives the form while a file is open. */
    var appDraft by mutableStateOf("")
    var bankName by mutableStateOf("")
    var accountNumber by mutableStateOf("")
    var firstName by mutableStateOf("")
    var lastName by mutableStateOf("")
    var email by mutableStateOf("")
    var phone by mutableStateOf("")
    var company by mutableStateOf("")

    /**
     * The cards this account issues.
     *
     * Held whole, including identifiers that name nothing in this vault. Those are never
     * rendered — there is nothing to render — and [pick] and [unlink] cannot reach them,
     * which is the point: a card deleted on another device leaves every bank that names it
     * dangling here, and an editor that saved only what it could resolve would delete those
     * links permanently the first time anyone opened this screen.
     */
    var cardIds by mutableStateOf((existing?.payload as? ItemPayload.Bank)?.cardIds.orEmpty())
        private set

    private val earlierBank = existing?.payload as? ItemPayload.Bank

    /** Those of [cardIds] picked in this form. Saved, they leave the bank they were with (R-BANK-08). */
    var pickedCards = emptySet<ItemId>()
        private set

    fun pick(id: ItemId) {
        link(id)
        pickedCards = pickedCards + id
    }

    private fun link(id: ItemId) {
        if (id !in cardIds) cardIds = cardIds + id
    }

    /** The vault linked [id], [here] or to another bank, while this form was open: part of what was loaded, not a change made here. */
    fun linkedMeanwhile(id: ItemId, here: Boolean) {
        if (here) link(id) else unlink(id)
        loaded = (loaded - id.value).let { if (here) it + id.value else it }
    }

    fun unlink(id: ItemId) {
        cardIds = cardIds - id
        pickedCards = pickedCards - id
    }

    /** Names are kept as typed but matched case-insensitively, so "Steam" is not added twice. */
    fun linkApp(name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty() && linkedApps.none { it.equals(trimmed, ignoreCase = true) }) {
            linkedApps = linkedApps + trimmed
        }
    }

    /** The title last taken from the address. It follows the address until the owner writes one (R-FLOW-24). */
    private var siteTitle = ""

    fun nameAfterSite(site: String) {
        if (title.isNotEmpty() && title != siteTitle) return
        title = site
        siteTitle = site
    }

    /** Links [appDraft]: at its own button, at the keyboard's key, and at Save, which would drop it. */
    fun addDraftedApp() {
        linkApp(appDraft)
        appDraft = ""
    }

    fun unlinkApp(name: String) {
        linkedApps = linkedApps - name
    }

    /** What was loaded, so that Back can tell a typed-in form from an untouched one. */
    private var loaded: List<String>

    /** Every field this screen can write, in one order, for comparing against [loaded]. */
    private fun snapshot() = listOf(
        title, notes, username, address, password, cardholderName, cardNumber, cardCvc,
        cardExpiry, bankName, accountNumber, firstName, lastName, email, phone, company,
        cardColour.toString(), appDraft,
    ) + cardIds.map { it.value } + linkedApps

    /** True once anything at all has been typed or linked. Read on Back, and nowhere else. */
    val dirty: Boolean get() = snapshot() != loaded

    init {
        when (val p = existing?.payload) {
            is ItemPayload.Login -> {
                username = p.username
                address = p.address
                password = p.password.reveal { it }
            }
            is ItemPayload.Card -> {
                cardholderName = p.cardholderName
                cardNumber = p.cardNumber.reveal { CardNumber.withoutSeparators(it) }
                cardCvc = p.cardCvc.reveal { it }
                cardExpiry = CardNumber.expiryDigits(p.cardExpiry)
                cardColour = p.colour
                linkedApps = p.linkedApps
            }
            is ItemPayload.Bank -> {
                bankName = p.bankName
                accountNumber = p.accountNumber.reveal { it }
                password = p.password.reveal { it }
            }
            is ItemPayload.Identity -> {
                firstName = p.firstName
                lastName = p.lastName
                email = p.email
                phone = p.phone
                address = p.address
                company = p.company
            }
            else -> Unit
        }
        loaded = snapshot()
    }

    fun toItem(category: ItemCategory, existing: VaultItem?, newId: ItemId): VaultItem {
        val now = System.currentTimeMillis()
        val secretNotes = SecretText.of(notes)
        val payload = when (category) {
            ItemCategory.LOGIN -> ItemPayload.Login(
                title = title, notes = secretNotes,
                username = username, address = address,
                password = SecretText.of(password),
            )
            ItemCategory.CARD -> ItemPayload.Card(
                title = title, notes = secretNotes,
                cardholderName = cardholderName,
                cardNumber = SecretText.of(cardNumber),
                cardCvc = SecretText.of(cardCvc),
                cardExpiry = cardExpiry,
                colour = cardColour,
                linkedApps = linkedApps,
            )
            // The history is not a field this screen renders, so it is not one this screen
            // decides. withHistoryFrom carries the old list forward and captures the password
            // being replaced, in the model, where both applications reach the same answer.
            ItemCategory.BANK -> ItemPayload.Bank(
                title = title, notes = secretNotes,
                bankName = bankName,
                accountNumber = SecretText.of(accountNumber),
                password = SecretText.of(password),
                cardIds = cardIds,
            ).withHistoryFrom(earlierBank)
            ItemCategory.IDENTITY -> ItemPayload.Identity(
                title = ItemPayload.Identity.titleOr(title, firstName, lastName), notes = secretNotes,
                firstName = firstName, lastName = lastName,
                email = email, phone = phone, address = address, company = company,
            )
            ItemCategory.NOTE -> ItemPayload.Note(title = title, notes = secretNotes)
        }
        // An edit keeps the identity, the creation time, and the modification time of an
        // entry nothing was actually typed into. All three rules live on the item.
        return existing?.edited(payload, now)
            ?: VaultItem(id = newId, createdAt = now, updatedAt = now, payload = payload)
    }
}

/**
 * The card as it is being typed, small, and the colours it can wear beside it.
 *
 * Small, because a face the width of the screen pushed the fields off the first one; and drawn at
 * all, because a colour is chosen by how the card looks in it. It turns to its back for as long as
 * the security code is typed. Its bank is the one [from], the card or the bank entry it is made for,
 * says; else the one its name is, found while the name is typed (R-CARD-06).
 */
@Composable
private fun CardLooks(model: ItemsModel, fields: EditableFields, from: ItemId?, typingCode: Boolean) {
    var named by remember { mutableStateOf(from?.let(model.brands::of)) }
    LaunchedEffect(fields.title) { model.bankNamed(fields.title) { named = it } }
    val bank = from?.let(model.brands::bankOf) ?: named
    // As the card's page reads it, which has only the digits of a number written with words.
    val digits = CardNumber.digitsOf(fields.cardNumber)
    val look = model.brands.look(fields.cardColour, digits, bank)
    val print = CardPrint(
        title = fields.title.ifBlank { "New card" },
        number = CardNumber.groups(fields.cardNumber),
        expiry = CardNumber.expiry(fields.cardExpiry),
        holder = fields.cardholderName,
        code = "•".repeat(fields.cardCvc.length.coerceAtLeast(if (typingCode) 3 else 0)),
        codeOnFront = CardNumber.codeOnFront(digits),
    )
    BoxWithConstraints {
        // The card gives way to the colours on a narrow phone: they have to answer a finger.
        val gap = Metrics.Space.S.dp
        val card = minOf(152.dp, maxWidth - gap - Metrics.Size.TOUCH_TARGET.dp * SwatchColumns)
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            SmallVirtualCard(look, print, back = typingCode, width = card)
            CardColours(fields.cardColour, bank, Modifier.weight(1f, fill = false)) { fields.cardColour = it }
        }
    }
}

/**
 * The six faces a card can wear, as swatches. The first is the one nobody has to choose: the
 * [bank]'s own colour when the bank is known.
 *
 * Six and no picker: a free colour is one the owner sets once and never matches again, and what
 * a card face has to be is *distinct from the other cards*, not exact. The chosen one is marked
 * with a tick as well as a ring, because a ring around one of six colours is the kind of state
 * that disappears in sunlight and in a screenshot.
 */
@Composable
private fun CardColours(selected: Int, bank: BrandMark?, modifier: Modifier, onPick: (Int) -> Unit) {
    FlowRow(modifier.widthIn(max = 240.dp), maxItemsInEachRow = SwatchColumns) {
        CardFaces.all.indices.forEach { index ->
            val on = index == selected
            val banks = index == 0 && bank != null
            Box(
                Modifier
                    .weight(1f)
                    .height(Metrics.Size.TOUCH_TARGET.dp)
                    .clip(PillShape)
                    .clickable(role = Role.Button, onClick = { onPick(index) })
                    .semantics {
                        contentDescription =
                            if (banks) "The bank's own colour" else "Card colour ${index + 1} of ${CardFaces.all.size}"
                        this.selected = on
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(PillShape)
                        .background(Color(CardFaces.of(index, bank?.own)))
                        .border(
                            if (on) 2.dp else 0.dp,
                            MaterialTheme.colorScheme.onSurface,
                            PillShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = Color(CardFaces.ON_FACE)
                    if (on) {
                        Glyph(Glyphs.DONE, label = null, size = Metrics.Size.GLYPH_INLINE, tint = ink)
                    } else if (banks && bank.vector != null) {
                        Icon(bank.vector, contentDescription = null, Modifier.size(16.dp), tint = ink)
                    }
                }
            }
        }
    }
}

private const val SwatchColumns = 3

/**
 * Where this card is on file.
 *
 * Typed by hand and kept as text, because the alternative — offering a list of shops — would
 * either be a list this application ships and ages, or a list it fetches, and a password manager
 * asking a server which shops exist is a password manager telling a server about its owner.
 */
@Composable
private fun LinkedApps(fields: EditableFields) {
    SectionHeader("Used with")
    if (fields.linkedApps.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
        ) {
            fields.linkedApps.forEach { name ->
                Row(
                    Modifier
                        .clip(PillShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(role = Role.Button) { fields.unlinkApp(name) }
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                        .semantics { contentDescription = "Remove $name" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Glyph(
                        Glyphs.CLOSE,
                        label = null,
                        size = Metrics.Size.GLYPH_INLINE,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    PanelCard {
        CardField(
            Glyphs.APPS,
            "Add an app or site",
            fields.appDraft,
            { fields.appDraft = it },
            onDone = fields::addDraftedApp,
            trailing = {
                IconAction(
                    Glyphs.ADD,
                    "Add this app",
                    onClick = fields::addDraftedApp,
                    enabled = fields.appDraft.isNotBlank(),
                    size = Metrics.Size.GLYPH_INLINE,
                )
            },
        )
    }
}

/**
 * A note, written on the page itself, the way a notes app opens a new one: the title in large
 * type and the text under it, with no boxes, no rule and no frame. The placeholders are the only
 * marks on an empty page, and they say what goes where.
 *
 * The body is tall enough to be somewhere to write before anything is on it, and all of it is
 * the body: a tap anywhere under the title puts the cursor in the text.
 */
@Composable
private fun NoteForm(fields: EditableFields, required: RequiredCheck) {
    // One sheet of paper: the title at its head, a hairline, and the page under it. On the bare
    // background the two fields read as loose text with no edge to write inside; a card of their
    // own gives the note the same white page it has on the entry, so it does not change shape
    // when it is saved.
    PanelCard {
        BareField(
            label = "Title",
            placeholder = "Title",
            value = fields.title,
            onValueChange = { fields.title = it },
            style = MaterialTheme.typography.titleLarge,
            padding = NotePaperPadding,
            error = required.problem(RequiredField.TITLE),
            focus = required.focus(RequiredField.TITLE),
        )
        PanelRowDivider(inset = 0.dp)
        BareField(
            label = "Note",
            placeholder = "Write your note…",
            value = fields.notes,
            onValueChange = { fields.notes = it },
            style = MaterialTheme.typography.bodyLarge,
            singleLine = false,
            minHeight = NotePageHeight.dp,
            padding = NotePaperPadding,
            error = required.problem(RequiredField.NOTE),
            focus = required.focus(RequiredField.NOTE),
        )
    }
}

// The paper's margin: the card's own inset at the sides, a little more air above and below.
private val NotePaperPadding = PaddingValues(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp)

/**
 * An identity, laid out the way a phone's contact editor lays out a person: the person's circle
 * in the middle at the top, then the fields in cards — the entry's name, who the person is, how
 * to reach them, notes. The initials in the circle follow the name as it is typed.
 *
 * The entry's own name is "Entry name" here rather than "Title": on a form about a person,
 * "Title" reads as Mr or Dr.
 */
@Composable
private fun IdentityForm(fields: EditableFields, required: RequiredCheck) {
    Box(Modifier.fillMaxWidth().padding(vertical = Metrics.Space.XS.dp), contentAlignment = Alignment.Center) {
        PersonAvatar(initialsOf(fields.firstName, fields.lastName, ""), size = AvatarSize)
    }
    PanelCard {
        // Not required: left empty, the entry takes the person's name, and says so here once there
        // is a name to take (R-FLOW-08).
        val named = ItemPayload.Identity.titleOr(fields.title, fields.firstName, fields.lastName)
        CardField(
            Glyphs.LABEL,
            "Entry name",
            fields.title,
            { fields.title = it },
            supporting = "If left empty, this entry is named $named.".takeIf { fields.title.isBlank() && named.isNotEmpty() },
        )
    }
    PanelCard {
        CardField(
            Glyphs.PERSON,
            "First name",
            fields.firstName,
            { fields.firstName = it },
            input = FieldInput.Name,
            error = required.problem(RequiredField.FIRST_NAME),
            focus = required.focus(RequiredField.FIRST_NAME),
        )
        CardFieldDivider()
        CardField(null, "Last name", fields.lastName, { fields.lastName = it }, input = FieldInput.Name)
        CardFieldDivider()
        CardField(Glyphs.BUSINESS, "Company", fields.company, { fields.company = it }, input = FieldInput.Name)
    }
    PanelCard {
        CardField(Glyphs.PHONE, "Phone", fields.phone, { fields.phone = it }, input = FieldInput.Phone)
        CardFieldDivider()
        CardField(Glyphs.EMAIL, "Email", fields.email, { fields.email = it }, input = FieldInput.Email)
        CardFieldDivider()
        // A street here, which is prose and may take more than one line. A login has a field with
        // the same backing property, and there it is a web address.
        CardField(Glyphs.PLACE, "Address", fields.address, { fields.address = it }, singleLine = false)
    }
    PanelCard { NotesField(fields) }
}

/** Said under an entry's attachments, on its page and on its form. */
internal const val AttachmentsKept = "Encrypted in the vault. Other apps can't read them."

/** The notes every kind but a note has, as somewhere to write rather than one more line. */
@Composable
private fun NotesField(fields: EditableFields) {
    CardField(
        Glyphs.NOTE,
        "Notes",
        fields.notes,
        { fields.notes = it },
        singleLine = false,
        minHeight = NotesHeight.dp,
    )
}

// About three lines of body text under the name: room to start writing without scrolling.
private const val NotesHeight = 120

// Tall enough to read as a page with nothing on it yet: about eleven lines of body text.
private const val NotePageHeight = 280

// The size a contact editor draws the person at: the one large thing on the form, and the same
// size as on the entry itself, so the person does not change size when the form is saved.
private const val AvatarSize = 88

/**
 * Save, in the bar: the one thing a form is for, where the eye ends up after the last field and
 * where it stays reachable with the keyboard up.
 */
@Composable
private fun SaveAction(enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = PaddingValues(horizontal = 20.dp),
        modifier = Modifier
            // With the bar's own margin, on the edge the cards under it end on.
            .padding(end = (Metrics.Space.GUTTER - Metrics.Space.XXS).dp)
            .heightIn(min = 40.dp)
            .semantics { contentDescription = "Save entry" },
    ) { Text("Save", style = MaterialTheme.typography.labelLarge) }
}
