package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.item.secretFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a session leaves of its secrets, and how it searches them without text (ADR-0013). */
class SecretsAfterLockTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), 1_700_000_000_000, 1_700_000_000_000, payload)

    private fun session(): VaultSession {
        val session = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap) }
        session.save(item(ItemPayload.Login("Mail", SecretText.of("recovery: Kadıköy"), "ayse", password = SecretText.of("s3cret-token"))))
        session.save(item(ItemPayload.Card("Card", cardNumber = SecretText.of("5100 2233 4455 6677"), cardCvc = SecretText.of("447"))))
        session.save(
            item(
                ItemPayload.Bank(
                    "Bank", accountNumber = SecretText.of("TR33 0006"), password = SecretText.of("current"),
                    previousPasswords = listOf(SecretText.of("hunter2")),
                ),
            ),
        )
        return session
    }

    private fun VaultSession.titles(query: String) = search(query).map { it.payload.title }

    @Test
    fun `R-CRYPTO-05 search finds a password and a card number and a previous password but not a security code`() {
        val session = session()
        assertEquals(listOf("Mail"), session.titles("s3cret"))
        assertEquals(listOf("Card"), session.titles("4455"))
        assertEquals(listOf("Bank"), session.titles("tr33"))
        assertEquals(listOf("Bank"), session.titles("hunter2"))
        assertEquals(listOf("Mail"), session.titles("KADIKOY"), "notes, folded")
        assertEquals(emptyList(), session.titles("447"), "the security code")
    }

    @Test
    fun `R-CRYPTO-05 a query does not match across two fields`() {
        // Each secret is compared on its own: the end of the account number and the start of
        // the password are two fields, not one text.
        val session = session()
        assertEquals(listOf("Bank"), session.titles("0006"))
        assertEquals(listOf("Bank"), session.titles("current"))
        assertEquals(emptyList(), session.titles("0006 current"))
    }

    @Test
    fun `R-CRYPTO-05 locking destroys every secret field the session held`() {
        val session = session()
        val held = session.search("")
        val fields = held.flatMap { it.payload.secretFields() }
        assertTrue(fields.none { it.isDestroyed })
        session.lock()
        val alive = held.flatMap { item -> item.payload.secretFields().filter { !it.isDestroyed }.map { item.payload.title } }
        assertEquals(emptyList(), alive, "secret fields still readable after the lock")
    }

    @Test
    fun `R-CRYPTO-05 a vault locked and opened again reads its secrets back`() {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val first = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, blobs, it, cheap) }
        first.save(item(ItemPayload.Login("Mail", password = SecretText.of("s3cret \"quoted\" \\ line\nbreak"))))
        first.lock()
        val again = Secret.ofUtf8(TestPassphrase).use { (Vault.unlock(store, blobs, it) as UnlockResult.Unlocked).session }
        val login = again.items.single().payload as ItemPayload.Login
        assertEquals("s3cret \"quoted\" \\ line\nbreak", login.password.revealed())
    }
}
