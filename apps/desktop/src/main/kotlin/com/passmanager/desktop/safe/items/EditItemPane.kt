package com.passmanager.desktop.safe.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.CategoryChip
import com.passmanager.desktop.ui.components.CategoryOrder
import com.passmanager.desktop.ui.components.ChipGap
import com.passmanager.desktop.ui.components.FieldLabel
import com.passmanager.desktop.ui.components.ItemTile
import com.passmanager.desktop.ui.components.PaneHeader
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PanelField
import com.passmanager.desktop.ui.components.PanelRow
import com.passmanager.desktop.ui.components.PanelRowDivider
import com.passmanager.desktop.ui.components.PasswordField
import com.passmanager.desktop.ui.components.PrimaryButton
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.RevealToggle
import com.passmanager.desktop.ui.components.RowText
import com.passmanager.desktop.ui.components.ScrollPane
import com.passmanager.desktop.ui.components.expiryStored
import com.passmanager.desktop.ui.components.label
import com.passmanager.desktop.ui.components.rememberFirstField
import com.passmanager.desktop.ui.components.stillWhile
import com.passmanager.domain.item.CardNumber
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem

@Composable
fun EditItemPane(
    model: ItemsModel,
    fields: EditableFields,
    onCancel: () -> Unit,
    onSaved: (VaultItem) -> Unit,
) {
    val existing = fields.existing
    val title = rememberFirstField()
    var titleAsked by remember { mutableStateOf(false) }
    val untitled = titleAsked && fields.title.isBlank()
    val expiry = remember { FocusRequester() }
    var expiryRefused by remember { mutableStateOf(false) }

    fun save() {
        titleAsked = true
        // What an older entry already held must not stop the rest from being changed.
        val before = (existing?.payload as? ItemPayload.Card)?.cardExpiry
        expiryRefused =
            fields.category == ItemCategory.CARD && !isExpiryOrNone(fields.cardExpiry) && fields.cardExpiry != before
        when {
            fields.title.isBlank() -> title.requestFocus()
            expiryRefused -> expiry.requestFocus()
            else -> fields.toItem(model.now()).let { item -> model.save(item, from = existing) { onSaved(item) } }
        }
    }

    ScrollPane {
        PaneHeader(
            title = if (existing == null) "New entry" else "Edit entry",
            onBack = onCancel,
            backGlyph = Glyphs.CLOSE,
            backLabel = "Close",
        ) {
            PrimaryButton("Save", ::save, enabled = !model.saving, glyph = Glyphs.DONE)
        }

        Column(
            // Anything typed during a save would be lost when the editor closes.
            Modifier.padding(top = Metrics.Space.XS.dp).stillWhile(model.isSaving(fields.id)),
            verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
        ) {
            // Fixed once the entry exists: another kind has other fields.
            if (existing == null) {
                Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
                    FieldLabel("Kind")
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ChipGap.dp),
                        verticalArrangement = Arrangement.spacedBy(ChipGap.dp),
                    ) {
                        CategoryOrder.forEach { option ->
                            CategoryChip(option.label, fields.category == option) { fields.category = option }
                        }
                    }
                }
            }

            PanelField(
                "Title",
                fields.title,
                { fields.title = it },
                supporting = "Give this entry a title.".takeIf { untitled },
                error = untitled,
                focusRequester = title,
                onSubmit = ::save,
            )

            when (fields.category) {
                ItemCategory.LOGIN -> LoginFields(fields, ::save)
                ItemCategory.CARD -> CardFields(fields, ::save) { m ->
                    ExpiryField(fields.cardExpiry, { fields.cardExpiry = it }, expiryRefused, expiry, ::save, m)
                }
                ItemCategory.BANK -> BankFields(fields, ::save) { CardLinks(model.items, fields) }
                ItemCategory.IDENTITY -> IdentityFields(fields, ::save)
                ItemCategory.NOTE -> Unit
            }

            PanelField("Notes", fields.notes, { fields.notes = it }, copiedAsSecret = true, singleLine = false)
        }
    }
}

@Composable
private fun LoginFields(fields: EditableFields, save: () -> Unit) {
    PanelField("Username", fields.username, { fields.username = it }, onSubmit = save)
    PasswordField("Password", fields.password, { fields.password = it })
    PanelField("Address", fields.address, { fields.address = it }, onSubmit = save)
}

@Composable
private fun CardFields(fields: EditableFields, save: () -> Unit, expiry: @Composable (Modifier) -> Unit) {
    SecretField("Number", fields.cardNumber, { fields.cardNumber = CardNumber.withoutSeparators(it) }, "card number", drawnAs = CardGroups)
    SideBySide(
        expiry,
        { m -> SecretField("Security code (CVC)", fields.cardCvc, { fields.cardCvc = it }, "security code", m) },
    )
    PanelField("Cardholder", fields.cardholderName, { fields.cardholderName = it }, onSubmit = save)
}

@Composable
private fun BankFields(fields: EditableFields, save: () -> Unit, links: @Composable () -> Unit) {
    PanelField("Bank", fields.bankName, { fields.bankName = it }, onSubmit = save)
    SecretField("Account", fields.accountNumber, { fields.accountNumber = it }, "account number")
    PasswordField("Password", fields.password, { fields.password = it })
    links()
}

@Composable
private fun IdentityFields(fields: EditableFields, save: () -> Unit) {
    SideBySide(
        { m -> PanelField("First name", fields.firstName, { fields.firstName = it }, m, onSubmit = save) },
        { m -> PanelField("Last name", fields.lastName, { fields.lastName = it }, m, onSubmit = save) },
    )
    SideBySide(
        { m -> PanelField("Email", fields.email, { fields.email = it }, m, onSubmit = save) },
        { m -> PanelField("Phone", fields.phone, { fields.phone = it }, m, onSubmit = save) },
    )
    PanelField("Address", fields.address, { fields.address = it }, onSubmit = save)
    PanelField("Company", fields.company, { fields.company = it }, onSubmit = save)
}

@Composable
private fun SideBySide(start: @Composable (Modifier) -> Unit, end: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= PairMinWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
                start(Modifier.weight(1f))
                end(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
                start(Modifier)
                end(Modifier)
            }
        }
    }
}

private val PairMinWidth = Metrics.Layout.FORM.dp

@Composable
private fun SecretField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    what: String,
    modifier: Modifier = Modifier,
    drawnAs: VisualTransformation = VisualTransformation.None,
) {
    var revealed by remember { mutableStateOf(false) }
    PanelField(
        label,
        value,
        onValueChange,
        modifier,
        secret = true,
        revealed = revealed,
        drawnAs = drawnAs,
        trailing = { RevealToggle(revealed, what) { revealed = !revealed } },
    )
}

/** No free text: a link is an identifier. */
@Composable
private fun CardLinks(entries: List<VaultItem>, fields: EditableFields) {
    val cards = entries.filter { it.category == ItemCategory.CARD }
    val linked = fields.cardIds.mapNotNull { id -> cards.firstOrNull { it.id == id } }
    val unlinked = cards.filterNot { it.id in fields.cardIds }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        FieldLabel("Cards")
        if (cards.isEmpty()) {
            Text(
                "Add a card entry first, then it can be linked to this account.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        PanelCard {
            val rows = linked.map { it to true } + unlinked.map { it to false }
            rows.forEachIndexed { index, (card, isLinked) ->
                PanelRow {
                    ItemTile(card)
                    RowText(
                        card.payload.title,
                        if (isLinked) "Linked" else null,
                        Modifier.weight(1f),
                        titleColour = if (isLinked) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (isLinked) {
                        QuietButton("Unlink", { fields.unlink(card.id) }, destructive = true)
                    } else {
                        QuietButton("Link", { fields.link(card.id) })
                    }
                }
                if (index < rows.size - 1) PanelRowDivider(TileRowInset)
            }
        }
    }
}

/** One holder for the fields of every kind, so that switching kind keeps what was typed. */
class EditableFields(val existing: VaultItem?) {
    /** Set from the start, so that a save under way is known to be this editor's. */
    val id: ItemId = existing?.id ?: ItemId.random()

    var category by mutableStateOf(existing?.category ?: ItemCategory.LOGIN)
    var title by mutableStateOf(existing?.payload?.title.orEmpty())
    var notes by mutableStateOf(existing?.payload?.notes?.reveal { it }.orEmpty())

    var username by mutableStateOf("")
    var address by mutableStateOf("")
    var password by mutableStateOf("")
    var cardholderName by mutableStateOf("")
    var cardNumber by mutableStateOf("")
    var cardCvc by mutableStateOf("")
    var cardExpiry by mutableStateOf("")
    var bankName by mutableStateOf("")
    var accountNumber by mutableStateOf("")
    var firstName by mutableStateOf("")
    var lastName by mutableStateOf("")
    var email by mutableStateOf("")
    var phone by mutableStateOf("")
    var company by mutableStateOf("")

    /** Keeps identifiers that name nothing in this vault: dropping them would cut links to cards deleted elsewhere. */
    var cardIds by mutableStateOf((existing?.payload as? ItemPayload.Bank)?.cardIds.orEmpty())
        private set

    private val earlierBank = existing?.payload as? ItemPayload.Bank

    fun link(id: ItemId) {
        if (id !in cardIds) cardIds = cardIds + id
    }

    fun unlink(id: ItemId) {
        cardIds = cardIds - id
    }

    init {
        when (val p = existing?.payload) {
            is ItemPayload.Login -> {
                username = p.username
                address = p.address
                password = p.password.reveal { it }
            }
            is ItemPayload.Card -> {
                cardholderName = p.cardholderName
                cardNumber = p.cardNumber.reveal(CardNumber::withoutSeparators)
                cardCvc = p.cardCvc.reveal { it }
                cardExpiry = expiryStored(p.cardExpiry)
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
    }

    private fun held(): List<Any> = listOf(
        title, notes, username, address, password, cardholderName, cardNumber, cardCvc, cardExpiry,
        bankName, accountNumber, firstName, lastName, email, phone, company, cardIds,
    )

    private val opened = held()

    val changed: Boolean get() = held() != opened

    fun toItem(now: Long): VaultItem {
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
            ).withColourAndAppsFrom(existing?.payload as? ItemPayload.Card)
            // This screen does not show the history, so it carries the old one over.
            ItemCategory.BANK -> ItemPayload.Bank(
                title = title, notes = secretNotes,
                bankName = bankName,
                accountNumber = SecretText.of(accountNumber),
                password = SecretText.of(password),
                cardIds = cardIds,
            ).withHistoryFrom(earlierBank)
            ItemCategory.IDENTITY -> ItemPayload.Identity(
                title = title, notes = secretNotes,
                firstName = firstName, lastName = lastName,
                email = email, phone = phone, address = address, company = company,
            )
            ItemCategory.NOTE -> ItemPayload.Note(title = title, notes = secretNotes)
        }
        return existing?.edited(payload, now)
            ?: VaultItem(id = id, createdAt = now, updatedAt = now, payload = payload)
    }
}
