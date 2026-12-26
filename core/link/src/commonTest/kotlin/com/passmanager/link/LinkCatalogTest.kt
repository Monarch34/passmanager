package com.passmanager.link

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.Item
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkCatalogTest {

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload = payload)

    private val login = item(
        ItemPayload.Login(
            title = "GitHub",
            notes = SecretText.of("recovery codes in the safe"),
            username = "ayse",
            address = "https://github.com",
            password = SecretText.of("hunter2"),
        )
    )
    private val bank = item(
        ItemPayload.Bank(
            title = "Demo Bank",
            bankName = "Demo",
            accountNumber = SecretText.of("TR00 0000"),
            password = SecretText.of("1234-abcd"),
        )
    )
    private val card = item(ItemPayload.Card(title = "Visa", cardNumber = SecretText.of("4111111111111111"), cardCvc = SecretText.of("123")))
    private val note = item(ItemPayload.Note(title = "Wi-Fi", notes = SecretText.of("the router password")))
    private val identity = item(ItemPayload.Identity(title = "Passport"))

    private fun fields(item: VaultItem, attachments: Int = 0) =
        LinkCatalog.fields(item, attachments).let { sent -> sent.values.map { it.field to it.text.revealed() } }

    @Test
    fun `R-LINK-18 every kind is listed and says whether it has a password`() {
        val listed = LinkCatalog.entries(listOf(login, card, note, identity, bank))
        assertEquals(listOf("login", "card", "note", "identity", "bank"), listed.map { it.category })
        assertEquals(listOf("login", "bank"), listed.filter { it.hasPassword }.map { it.category })
    }

    @Test
    fun `R-LINK-18 a card and a note and an identity are listed by title and kind alone`() {
        assertEquals(Item(card.id.value, "Visa", category = "card", hasPassword = false), LinkCatalog.entry(card))
        assertEquals(Item(note.id.value, "Wi-Fi", category = "note", hasPassword = false), LinkCatalog.entry(note))
        assertEquals(Item(identity.id.value, "Passport", category = "identity", hasPassword = false), LinkCatalog.entry(identity))
    }

    @Test
    fun `R-LINK-18 a whole entry is every filled field in the order it is read`() {
        assertEquals(
            listOf(
                EntryField.Username to "ayse",
                EntryField.Password to "hunter2",
                EntryField.Address to "https://github.com",
                EntryField.Notes to "recovery codes in the safe",
            ),
            fields(login),
        )
        val fullCard = ItemPayload.Card(
            title = "Visa", notes = SecretText.of("n"), cardholderName = "AYSE", cardNumber = SecretText.of("4111"),
            cardCvc = SecretText.of("123"), cardExpiry = "1228", linkedApps = listOf("Netflix", "Spotify"),
        )
        assertEquals(
            listOf(
                EntryField.CardNumber to "4111",
                EntryField.CardExpiry to "1228",
                EntryField.CardCode to "123",
                EntryField.Cardholder to "AYSE",
                EntryField.UsedWith to "Netflix, Spotify",
                EntryField.Notes to "n",
            ),
            fields(item(fullCard)),
        )
        assertEquals(
            listOf(EntryField.BankName to "Demo", EntryField.AccountNumber to "TR00 0000", EntryField.Password to "1234-abcd"),
            fields(bank),
        )
        val person = ItemPayload.Identity(
            title = "Me", firstName = "Ayşe", lastName = "Demir", email = "a@b.c", phone = "1", address = "Ankara", company = "X",
        )
        assertEquals(
            listOf(
                EntryField.PersonName to "Ayşe Demir",
                EntryField.Email to "a@b.c",
                EntryField.Phone to "1",
                EntryField.Address to "Ankara",
                EntryField.Company to "X",
            ),
            fields(item(person)),
        )
        assertEquals(listOf(EntryField.Notes to "the router password"), fields(note))
        assertEquals(emptyList(), fields(identity))
    }

    @Test
    fun `R-LINK-18 a bank's old passwords and an entry's attachments are counted and not sent`() {
        val old = ItemPayload.Bank(
            title = "B", password = SecretText.of("new"), previousPasswords = listOf(SecretText.of("old-1"), SecretText.of("old-2")),
        )
        val sent = LinkCatalog.fields(item(old), attachments = 3)
        assertEquals(listOf("new"), sent.values.map { it.text.revealed() })
        assertEquals(2, sent.previousPasswords)
        assertEquals(3, sent.attachments)
    }

    @Test
    fun `R-LINK-18 what is sent is a copy and the vault keeps its own`() {
        LinkCatalog.fields(login, attachments = 0).destroy()
        assertEquals("hunter2", (login.payload as ItemPayload.Login).password.revealed())
    }

    @Test
    fun `a login is shown as the phone shows it and nothing more`() {
        val entry = LinkCatalog.entry(login)
        assertEquals(Item(login.id.value, "GitHub", "ayse", "https://github.com", "login"), entry)
    }

    @Test
    fun `a bank shows its title and kind only`() {
        val entry = LinkCatalog.entry(bank)
        assertEquals(Item(bank.id.value, "Demo Bank", "", "", "bank"), entry)
    }

    @Test
    fun `R-LINK-18 a login without a password is listed as having none`() {
        val empty = item(ItemPayload.Login(title = "Forum", username = "ayse"))
        assertTrue(!LinkCatalog.entry(empty).hasPassword)
        assertNull(LinkCatalog.password(empty))
    }

    @Test
    fun `the password is the bytes of the field`() {
        val secret = assertNotNull(LinkCatalog.password(login))
        assertContentEquals("hunter2".encodeToByteArray(), secret.toByteArray())
        secret.destroy()
        val second = assertNotNull(LinkCatalog.password(bank))
        assertContentEquals("1234-abcd".encodeToByteArray(), second.toByteArray())
        second.destroy()
    }

    @Test
    fun `kinds without a password give nothing`() {
        for (other in listOf(card, note, identity)) {
            assertNull(LinkCatalog.password(other))
        }
    }

    @Test
    fun `an oversized title is cut rather than dropping the entry`() {
        val long = item(ItemPayload.Login(title = "x".repeat(1000), password = SecretText.of("p")))
        val entry = LinkCatalog.entry(long)
        assertEquals(Item.MaxTitleLength, entry.title.length)
        assertTrue(entry.isWellFormed())
    }

    @Test
    fun `every listed entry passes the wire bounds`() {
        assertTrue(LinkCatalog.entries(listOf(login, bank)).all { it.isWellFormed() })
    }
}
