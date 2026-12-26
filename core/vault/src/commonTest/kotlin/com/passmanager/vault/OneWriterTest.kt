package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Two sessions on one vault (ADR-0006), interleaved by hand on one thread. */
class OneWriterTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)
    private val passphrase = TestPassphrase

    private class Vaults(val store: InMemoryVaultStore, val blobs: InMemoryBlobs, val first: VaultSession) {
        fun second(passphrase: String): VaultSession =
            assertIs<UnlockResult.Unlocked>(Secret.ofUtf8(passphrase).use { Vault.unlock(store, blobs, it) }).session

        fun reopen(passphrase: String): List<String> =
            second(passphrase).items.map { it.payload.title }.sorted()
    }

    private fun vault(): Vaults {
        val store = InMemoryVaultStore()
        val blobs = InMemoryBlobs()
        val session = Secret.ofUtf8(passphrase).use { Vault.create(store, blobs, it, cheap) }
        return Vaults(store, blobs, session)
    }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        payload = ItemPayload.Note(title = title, notes = SecretText.of("")),
    )

    @Test
    fun `R-VAULT-06 both items are on disk when two sessions save different items`() {
        val vaults = vault()
        val other = vaults.second(passphrase)

        vaults.first.save(note("from the first"))
        other.save(note("from the second"))

        assertEquals(listOf("from the first", "from the second"), vaults.reopen(passphrase))
    }

    @Test
    fun `R-VAULT-06 a session sees the other session's item after its own next save`() {
        val vaults = vault()
        val other = vaults.second(passphrase)

        other.save(note("from the second"))
        vaults.first.save(note("from the first"))

        assertEquals(
            listOf("from the first", "from the second"),
            vaults.first.items.map { it.payload.title }.sorted(),
        )
    }

    @Test
    fun `R-VAULT-06 refresh loads the other session's item and reports the change`() {
        val vaults = vault()
        val other = vaults.second(passphrase)
        other.save(note("from the second"))

        assertTrue(vaults.first.refresh())
        assertFalse(vaults.first.refresh())
        assertEquals(listOf("from the second"), vaults.first.items.map { it.payload.title })
    }

    @Test
    fun `R-VAULT-06 save fails visibly and changes nothing when another writer holds the vault`() {
        val vaults = vault()
        val before = vaults.store.bytes?.copyOf()
        val held = assertIs<VaultLockAttempt.Acquired>(vaults.store.lock(timeoutMillis = 0))

        assertFailsWith<VaultBusy> { vaults.first.save(note("blocked")) }

        held.lock.release()
        assertContentEquals(before, vaults.store.bytes)
    }

    @Test
    fun `R-BANK-06 a change to several entries is one write and is made to what is on disk`() {
        val vaults = vault()
        val entries = listOf("a", "b", "c").map(::note)
        entries.forEach(vaults.first::save)
        val other = vaults.second(passphrase)
        other.save(entries[1].edited(ItemPayload.Note("b2", SecretText.of("")), now = 2))
        val before = vaults.store.writes

        vaults.first.save { items -> items.drop(1).map { it.edited(ItemPayload.Note(it.payload.title + "!", SecretText.of("")), now = 3) } + note("new") }

        assertEquals(before + 1, vaults.store.writes)
        assertEquals(listOf("a", "b2!", "c!", "new"), vaults.first.items.map { it.payload.title })
    }

    @Test
    fun `R-VAULT-06 session locks rather than write over a different vault`() {
        val vaults = vault()
        Secret.ofUtf8(passphrase).use { Vault.create(vaults.store, vaults.blobs, it, cheap) }
        val replacement = vaults.store.bytes?.copyOf()

        assertFailsWith<VaultReplaced> { vaults.first.save(note("would overwrite")) }

        assertTrue(vaults.first.isLocked)
        assertContentEquals(replacement, vaults.store.bytes)
    }

    @Test
    fun `R-VAULT-06 import keeps an item another session saved after the preview`() {
        val vaults = vault()
        val other = vaults.second(passphrase)
        val file = exportOf(note("from the file"))

        val read = Secret.ofUtf8(OtherPassphrase).use { vaults.first.read(file, it, now = 1_800_000_000_000) }
        other.save(note("saved meanwhile"))
        assertIs<ImportRead.Ready>(read).apply()

        assertEquals(listOf("from the file", "saved meanwhile"), vaults.reopen(passphrase))
    }

    @Test
    fun `R-CRYPTO-05 locking erases also the entries another session's change replaced`() {
        val vaults = vault()
        vaults.first.save(note("mine"))
        val shown = vaults.first.items
        vaults.second(passphrase).save(note("theirs"))
        assertTrue(vaults.first.refresh())

        vaults.first.lock()

        assertTrue(shown.all { it.payload.notes.isDestroyed })
    }

    @Test
    fun `R-VAULT-09 attachment stays when a stale session sweeps for orphans`() {
        val vaults = vault()
        val stale = vaults.second(passphrase)
        val owner = note("has a scan")
        vaults.first.save(owner)
        val scan = Secret.ofUtf8("scan bytes").use {
            vaults.first.attach(owner.id, "scan.txt", "text/plain", it, createdAt = 1_700_000_000_000)
        }

        stale.sweepOrphanedAttachments()

        assertEquals(listOf(scan.id), vaults.blobs.list())
    }

    @Test
    fun `R-VAULT-07 item saved while the passphrase changes is kept`() {
        val vaults = vault()
        val other = vaults.second(passphrase)
        vaults.store.afterNextRead = { other.save(note("saved during the change")) }

        val changed = Secret.ofUtf8(passphrase).use { current ->
            Secret.ofUtf8(OtherPassphrase).use { next ->
                vaults.first.changePassphrase(current, next, cheap)
            }
        }

        assertTrue(changed)
        assertEquals(listOf("saved during the change"), vaults.reopen(OtherPassphrase))
    }

    @Test
    fun `R-VAULT-06 export holds the item another session saved`() {
        val vaults = vault()
        vaults.second(passphrase).save(note("from the second"))

        val file = Secret.ofUtf8(OtherPassphrase).use { vaults.first.export(it, cheap).file }

        val elsewhere = vault()
        val read = Secret.ofUtf8(OtherPassphrase).use { elsewhere.first.read(file, it, now = 1_800_000_000_000) }
        assertIs<ImportRead.Ready>(read).apply()
        assertEquals(listOf("from the second"), elsewhere.reopen(passphrase))
    }

    /** From a vault of its own. */
    private fun exportOf(item: VaultItem): ByteArray {
        val source = Secret.ofUtf8(TestPassphrase).use {
            Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap)
        }
        source.save(item)
        return Secret.ofUtf8(OtherPassphrase).use { source.export(it, cheap).file }
    }
}
