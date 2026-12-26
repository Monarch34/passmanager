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
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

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

    private val store = InMemoryVaultStore()
    private val record = MemoryFreshness()

    private fun empty() = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, InMemoryBlobs(), it, cheap, record) }

    private fun note(text: String) = item(ItemPayload.Note("Wi-Fi", notes = SecretText.of(text)))

    private val VaultItem.erased: Boolean get() = payload.secretFields().all { it.isDestroyed }

    @Test
    fun `R-CRYPTO-05 locking erases what this session replaced and deleted but not before`() {
        val session = empty()
        val first = note("first")
        val second = first.copy(payload = ItemPayload.Note("Wi-Fi", notes = SecretText.of("second")))
        val deleted = note("deleted")
        session.save(first)
        session.save(second)
        session.save(deleted)
        session.delete(deleted.id, now = 2)
        // A screen may still draw them.
        assertTrue(listOf(first, second, deleted).none { it.erased })
        session.lock()
        assertEquals(listOf(true, true, true), listOf(first, second, deleted).map { it.erased })
    }

    @Test
    fun `R-CRYPTO-05 locking erases what could not be saved and lets it be tried again before`() {
        val session = empty()
        val alone = note("alone")
        val changed = note("changed")
        store.full = true
        assertFails { session.save(alone) }
        assertFails { session.save { listOf(changed) } }
        store.full = false
        assertTrue(listOf(alone, changed).none { it.erased })
        session.lock()
        assertEquals(listOf(true, true), listOf(alone, changed).map { it.erased })

        val late = note("late")
        assertFailsWith<IllegalStateException> { session.save(late) }
        assertTrue(late.erased, "the lock came first")
    }

    @Test
    fun `R-CRYPTO-05 an older file that locks the session leaves nothing of the change that found it`() {
        val session = empty()
        val old = store.bytes!!.copyOf()
        session.save(note("newer"))
        store.bytes = old
        val refused = note("refused")
        assertFailsWith<VaultRolledBack> { session.save(refused) }
        assertTrue(refused.erased)
    }

    @Test
    fun `R-CRYPTO-05 locking erases what was read from a backup whether restored or not`() {
        val other = empty()
        other.save(note("in the backup"))
        val file = Secret.ofUtf8(OtherPassphrase).use { other.export(it, cheap).file }
        fun preview(session: VaultSession) =
            assertIs<ImportRead.Ready>(Secret.ofUtf8(OtherPassphrase).use { session.read(file, it, now = 1_800_000_000_000) })

        val session = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap) }
        val refused = preview(session)
        refused.discard()
        val restored = preview(session)
        restored.apply()
        val read = listOf(refused, restored).map { it.preview.added.single() }
        assertTrue(read.none { it.erased })
        session.lock()
        assertEquals(listOf(true, true), read.map { it.erased })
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
