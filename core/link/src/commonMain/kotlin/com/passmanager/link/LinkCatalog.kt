package com.passmanager.link

import com.passmanager.crypto.Secret
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item

/**
 * What of a vault the desktop may see, and which secret answers a request.
 *
 * Here rather than in each phone application, for the reason `Bank.withHistoryFrom` is in the
 * domain rather than in each editor: it is a rule two applications must apply identically, and
 * a rule written twice eventually disagrees with itself. Android and iOS both hand their
 * unlocked items to this object and send what it returns.
 *
 * ### The rule
 *
 * Every entry is listed, and says whether it has a password: that is what
 * the desktop may ask for alone (`GetPassword`). Everything else an entry holds leaves only as
 * the whole of it (`GetEntry`), which the owner approves on the phone each time. A desktop too
 * old to ask for that is not sent the entries without a password; `PhoneLink` sees to it.
 *
 * What is shown about an entry is what the phone's own list shows on an unlocked screen:
 * title, username, address, kind. Never a [SecretText], never the notes.
 */
public object LinkCatalog {

    /** The entries to list, in the order given. */
    public fun entries(items: List<VaultItem>): List<Item> = items.map(::entry)

    /** One entry as the desktop's list shows it. */
    public fun entry(item: VaultItem): Item {
        val payload = item.payload
        val login = payload as? ItemPayload.Login
        return Item(
            id = item.id.value,
            title = payload.title.take(Item.MaxTitleLength),
            username = login?.username.orEmpty().take(Item.MaxTitleLength),
            url = login?.address.orEmpty().take(Item.MaxUrlLength),
            category = payload.category.key,
            hasPassword = passwordOf(payload) != null,
        )
    }

    /**
     * The password of [item] as bytes the caller owns, or null if it has none.
     *
     * The caller passes the result to `PhoneLink.approve`, which seals it into the frame and
     * destroys it. It never becomes a `String` on the way.
     */
    public fun password(item: VaultItem): Secret? = passwordOf(item.payload)?.toSecret()

    /**
     * Every filled field of [item], in the order they are read, as copies the caller owns, for
     * `PhoneLink.approveEntry`. A bank's earlier passwords and the [attachments] are only counted.
     */
    public fun fields(item: VaultItem, attachments: Int): EntryFields {
        val payload = item.payload
        val filled = ArrayList<EntryFields.Value>()
        fun add(field: EntryField, text: String) {
            if (text.isNotBlank()) filled += EntryFields.Value(field, SecretText.of(text))
        }
        fun add(field: EntryField, text: SecretText) {
            if (!text.isEmpty) filled += EntryFields.Value(field, SecretText.adopt(text.toSecret()))
        }
        when (payload) {
            is ItemPayload.Login -> {
                add(EntryField.Username, payload.username)
                add(EntryField.Password, payload.password)
                add(EntryField.Address, payload.address)
            }
            is ItemPayload.Card -> {
                add(EntryField.CardNumber, payload.cardNumber)
                add(EntryField.CardExpiry, payload.cardExpiry)
                add(EntryField.CardCode, payload.cardCvc)
                add(EntryField.Cardholder, payload.cardholderName)
                add(EntryField.UsedWith, payload.linkedApps.joinToString(", "))
            }
            is ItemPayload.Bank -> {
                add(EntryField.BankName, payload.bankName)
                add(EntryField.AccountNumber, payload.accountNumber)
                add(EntryField.Password, payload.password)
            }
            is ItemPayload.Identity -> {
                add(EntryField.PersonName, "${payload.firstName} ${payload.lastName}".trim())
                add(EntryField.Email, payload.email)
                add(EntryField.Phone, payload.phone)
                add(EntryField.Address, payload.address)
                add(EntryField.Company, payload.company)
            }
            is ItemPayload.Note -> Unit
        }
        add(EntryField.Notes, payload.notes)
        return EntryFields(filled, (payload as? ItemPayload.Bank)?.previousPasswords.orEmpty().size, attachments)
    }

    private fun passwordOf(payload: ItemPayload): SecretText? = when (payload) {
        is ItemPayload.Login -> payload.password
        is ItemPayload.Bank -> payload.password
        is ItemPayload.Card, is ItemPayload.Note, is ItemPayload.Identity -> null
    }?.takeUnless { it.isEmpty }
}
