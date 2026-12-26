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
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A vault replaced by an older copy of itself (ADR-0014). */
class FreshnessTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private val store = InMemoryVaultStore()
    private val blobs = InMemoryBlobs()
    private val record = MemoryFreshness()

    private fun create(): VaultSession =
        Secret.ofUtf8(TestPassphrase).use { Vault.create(store, blobs, it, cheap, record) }

    private fun unlock(passphrase: String = TestPassphrase): UnlockResult =
        Secret.ofUtf8(passphrase).use { Vault.unlock(store, blobs, it, record) }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_000_000,
        payload = ItemPayload.Note(title = title, notes = SecretText.of("")),
    )

    private fun VaultSession.attachTo(item: VaultItem): Attachment =
        Secret.adopt(byteArrayOf(1, 2, 3)).use { attach(item.id, "scan.pdf", "application/pdf", it, createdAt = 1) }

    @Test
    fun `R-VAULT-15 each write numbers the vault one past what it read`() {
        val session = create()
        assertEquals(1, record.only, "create")
        val item = note("a")
        session.save(item)
        assertEquals(2, record.only, "save")
        session.delete(item.id, now = 1_700_000_000_000)
        assertEquals(3, record.only, "delete")
        Secret.ofUtf8(TestPassphrase).use { current ->
            Secret.ofUtf8(OtherPassphrase).use { next -> assertTrue(session.changePassphrase(current, next, cheap)) }
        }
        assertEquals(4, record.only, "passphrase change")
    }

    @Test
    fun `R-VAULT-15 an open session does not write over an older copy and locks`() {
        val session = create()
        session.save(note("before the change"))
        val oldCopy = store.bytes!!.copyOf()
        Secret.ofUtf8(TestPassphrase).use { current ->
            Secret.ofUtf8(OtherPassphrase).use { next -> assertTrue(session.changePassphrase(current, next, cheap)) }
        }
        session.save(note("after the change"))

        store.bytes = oldCopy.copyOf()
        assertFailsWith<VaultRolledBack> { session.save(note("would be sealed under the old passphrase")) }

        assertContentEquals(oldCopy, store.bytes, "the copy on disk is untouched")
        assertTrue(session.isLocked)
        val reopened = assertIs<UnlockResult.Older>(unlock(TestPassphrase))
        reopened.keepLocked()
    }

    @Test
    fun `R-VAULT-15 refreshing onto an older copy locks the session`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        session.save(note("newer"))
        store.bytes = oldCopy

        assertFailsWith<VaultReplaced> { session.refresh() }
        assertTrue(session.isLocked)
    }

    @Test
    fun `R-VAULT-14 an older copy at unlock waits for the owner and writes nothing`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        session.save(note("newer"))
        session.save(note("newest"))
        session.lock()
        store.bytes = oldCopy
        val writes = store.writes
        val recorded = record.writes

        val older = assertIs<UnlockResult.Older>(unlock())
        assertEquals(1, older.generation)
        assertEquals(3, older.remembered)
        assertEquals(writes, store.writes, "the vault was written")
        assertEquals(recorded, record.writes, "the device's record was written")
        assertEquals(3, record.only)

        older.keepLocked()
        assertFailsWith<IllegalStateException> { older.open() }
        assertContentEquals(oldCopy, store.bytes)
        assertEquals(3, record.only)
    }

    @Test
    fun `R-VAULT-14 the stored key meets the same question`() {
        val session = create()
        val key = session.useVaultKey { Secret.adopt(it.reveal { bytes -> bytes.copyOf() }) }
        val oldCopy = store.bytes!!.copyOf()
        session.save(note("newer"))
        session.lock()
        store.bytes = oldCopy

        val older = assertIs<UnlockResult.Older>(Vault.unlockWithVaultKey(store, blobs, key, record))
        older.keepLocked()
    }

    @Test
    fun `R-VAULT-14 opening the older copy makes it this device's newest`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        session.save(note("newer"))
        session.lock()
        store.bytes = oldCopy

        val opened = assertIs<UnlockResult.Older>(unlock()).open()
        assertEquals(1, record.only)
        opened.save(note("written on the older copy"))
        assertEquals(2, record.only)
        opened.lock()
        assertIs<UnlockResult.Unlocked>(unlock()).session.lock()
    }

    @Test
    fun `R-VAULT-14 a vault this device has not opened opens and is remembered`() {
        create().lock()
        record.remembered.clear()

        assertIs<UnlockResult.Unlocked>(unlock()).session.lock()
        assertEquals(1, record.only)
    }

    @Test
    fun `R-VAULT-14 without a record nothing is asked`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        session.save(note("newer"))
        session.lock()
        store.bytes = oldCopy

        val unlocked = Secret.ofUtf8(TestPassphrase).use { Vault.unlock(store, blobs, it) }
        assertIs<UnlockResult.Unlocked>(unlocked).session.lock()
    }

    @Test
    fun `R-VAULT-16 opening an older copy deletes no attachment of the items it lacks`() {
        val session = create()
        val kept = note("in both copies")
        session.save(kept)
        session.attachTo(kept)
        val oldCopy = store.bytes!!.copyOf()
        val newer = note("only in the newer copy")
        session.save(newer)
        val newerAttachment = session.attachTo(newer)
        session.lock()
        store.bytes = oldCopy

        val opened = assertIs<UnlockResult.Older>(unlock()).open()
        opened.sweepOrphanedAttachments()
        opened.save(note("an edit on the older copy"))

        assertTrue(newerAttachment.id in blobs.files.keys, "the newer item's attachment was deleted")
        assertEquals(2, blobs.files.size)
        opened.lock()
    }

    @Test
    fun `R-VAULT-16 the attachments an older copy lacks the entry of outlive the unlocks after it`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        val newer = note("only in the newer copy")
        session.save(newer)
        session.attachTo(newer)
        val newCopy = store.bytes!!.copyOf()
        session.lock()
        store.bytes = oldCopy
        assertIs<UnlockResult.Older>(unlock()).open().lock()

        val next = assertIs<UnlockResult.Unlocked>(unlock()).session
        next.sweepOrphanedAttachments()
        next.lock()

        store.bytes = newCopy
        val back = assertIs<UnlockResult.Unlocked>(unlock()).session
        assertEquals(1, back.attachments(newer.id).size)
        back.lock()
    }

    @Test
    fun `R-VAULT-16 a backup does not carry the attachments no entry shows`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        val newer = note("only in the newer copy")
        session.save(newer)
        Secret.adopt(ByteArray(100_000)).use { session.attach(newer.id, "scan.pdf", "application/pdf", it, createdAt = 1) }
        session.lock()
        store.bytes = oldCopy
        val opened = assertIs<UnlockResult.Older>(unlock()).open()

        val backup = Secret.ofUtf8(OtherPassphrase).use { opened.export(it, cheap) }

        assertTrue(backup.file.size < 100_000, "the backup is ${backup.file.size} bytes")
        assertEquals(0, backup.attachmentsLeftOut)
        opened.lock()
    }

    @Test
    fun `R-VAULT-16 an older copy that is refused sweeps nothing either`() {
        val session = create()
        val oldCopy = store.bytes!!.copyOf()
        val newer = note("only in the newer copy")
        session.save(newer)
        session.attachTo(newer)
        session.lock()
        store.bytes = oldCopy

        assertIs<UnlockResult.Older>(unlock()).keepLocked()
        assertEquals(1, blobs.files.size)
    }
}
