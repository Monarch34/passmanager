package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.BlobHeader
import com.passmanager.format.BlobId
import com.passmanager.format.PmBlob
import com.passmanager.format.PmVault
import com.passmanager.format.VaultSource
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A backup larger than the memory there is for it: written and read one attachment at a time. */
class BigBackupTest {

    private val cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

    private val blobs = InMemoryBlobs()
    private val phone = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), blobs, it, cheap) }

    private val passport = VaultItem(ItemId.random(), T0, T0, ItemPayload.Note("Passport", notes = SecretText.of("")))

    /** What each scan holds: too long to travel with another, or with the entries, in one read. */
    private fun content(n: Int) = ByteArray(ScanSize) { (it * 31 + n).toByte() }

    private fun addScans(count: Int) {
        phone.save(passport)
        repeat(count) { n ->
            Secret.of(content(n)).use { phone.attach(passport.id, "scan$n.png", "image/png", it, createdAt = T0 + n) }
        }
    }

    private fun VaultSession.exportTo(maxBytes: Int = VaultSession.MaxImportBytes, out: (ByteArray) -> Unit) =
        Secret.ofUtf8(OtherPassphrase).use { export(it, cheap, maxBytes, out) }

    private fun backup(): ByteArray {
        var file = ByteArray(0)
        phone.exportTo { file += it }
        return file
    }

    private fun VaultSession.preview(source: VaultSource) =
        assertIs<ImportRead.Ready>(Secret.ofUtf8(OtherPassphrase).use { read(source, it, T0) })

    @Test
    fun `R-EXPORT-02 a backup hands on each attachment before it reads the next one`() {
        addScans(3)
        val order = mutableListOf<String>()
        blobs.beforeRead = { order += "read" }

        phone.exportTo { if (it.size > ScanSize) order += "written" }

        // Once each to see that it is whole, which the entries have to say before any is written.
        val checked = List(3) { "read" }
        assertEquals(checked + List(3) { listOf("read", "written") }.flatten(), order)
    }

    @Test
    fun `R-EXPORT-02 restoring a backup reads no more than one attachment at a time`() {
        addScans(3)
        val source = FileInMemory(backup())
        val restored = InMemoryBlobs()
        val other = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), restored, it, cheap) }

        other.preview(source).apply()

        val sealedScan = restored.files.values.maxOf { it.size }
        assertTrue(source.largestRead <= sealedScan, "read ${source.largestRead} of ${source.size} bytes at once")
        val opened = other.attachments(passport.id).map { assertNotNull(other.openAttachment(it.id)).toByteArray() }
        assertEquals(3, opened.size)
        opened.forEachIndexed { n, bytes -> assertContentEquals(content(n), bytes) }
    }

    @Test
    fun `R-EXPORT-02 a backup is not finished when an attachment goes missing while it is written`() {
        addScans(2)
        var reads = 0
        blobs.beforeRead = { if (++reads == 4) blobs.files.clear() }

        assertFailsWith<AttachmentDeleted> { phone.exportTo { } }
    }

    @Test
    fun `R-EXPORT-01 an attachment deleted while the backup is made is not called damaged`() {
        addScans(2)
        val deleted = blobs.list().last()
        var reads = 0
        blobs.beforeRead = { if (++reads == 1) blobs.files.remove(deleted) }

        assertEquals(0, phone.exportTo { })
    }

    @Test
    fun `R-EXPORT-03 a backup too large to be restored is refused`() {
        addScans(2)
        val size = backup().size

        assertEquals(0, phone.exportTo(maxBytes = size) { })
        assertFailsWith<BackupTooLarge> { phone.exportTo(maxBytes = size - 1) { } }
    }

    @Test
    fun `R-EXPORT-03 a backup of more attachments than a restore accepts is refused`() {
        phone.save(passport)
        phone.useVaultKey { key ->
            repeat(PmVault.MaxAttachmentRecords + 1) {
                val id = BlobId.random()
                blobs.files[id.hex] = Secret.of(ByteArray(1)).use { PmBlob.create(key, id, BlobHeader(passport.id), it) }
            }
        }

        assertFailsWith<BackupTooLarge> { phone.exportTo { } }
    }

    @Test
    fun `R-IMPORT-08 every attachment arrives when the vault is locked while they are written`() {
        addScans(3)
        val source = FileInMemory(backup())
        val store = InMemoryVaultStore()
        val restored = InMemoryBlobs()
        val other = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, restored, it, cheap) }
        restored.beforeWrite = { other.lock() }

        other.preview(source).apply()

        val again = assertIs<UnlockResult.Unlocked>(
            Secret.ofUtf8(TestPassphrase).use { Vault.unlock(store, restored, it) },
        ).session
        assertEquals(3, again.attachments(passport.id).count { again.openAttachment(it.id)?.destroy() != null })
    }

    /** A new vault with the three scans' backup previewed, and what is done as each scan is read again. */
    private fun restoring(asEachIsRead: (InMemoryVaultStore, InMemoryBlobs, VaultSession) -> Unit): Pair<ImportRead.Ready, InMemoryBlobs> {
        addScans(3)
        val source = FileInMemory(backup())
        val store = InMemoryVaultStore()
        val restored = InMemoryBlobs()
        val other = Secret.ofUtf8(TestPassphrase).use { Vault.create(store, restored, it, cheap) }
        val ready = other.preview(source)
        source.beforeRead = { if (it > ScanSize) asEachIsRead(store, restored, other) }
        return ready to restored
    }

    @Test
    fun `R-IMPORT-08 no attachment is left behind when the vault is deleted while they are written`() {
        val (ready, restored) = restoring { store, blobs, _ -> Vault.destroy(store, blobs) }

        assertFailsWith<IllegalStateException> { ready.apply() }

        assertEquals(emptyList(), restored.list())
    }

    @Test
    fun `R-IMPORT-08 no attachment reaches a vault made in the place of the one it was restored to`() {
        val (ready, restored) = restoring { store, blobs, _ ->
            Vault.destroy(store, blobs)
            Secret.ofUtf8(TestPassphrase).use { Vault.create(store, blobs, it, cheap) }
        }

        assertFailsWith<IllegalStateException> { ready.apply() }

        assertEquals(emptyList(), restored.list())
    }

    @Test
    fun `R-IMPORT-08 a vault is deleted even where no lock can be had`() {
        val store = InMemoryVaultStore()
        val unlockable = object : VaultFileStore by store {
            override fun lock(timeoutMillis: Long): VaultLockAttempt = error("no lock file")
        }
        Secret.ofUtf8(TestPassphrase).use { Vault.create(unlockable, InMemoryBlobs(), it, cheap) }

        Vault.destroy(unlockable, InMemoryBlobs())

        assertFalse(store.exists())
    }

    @Test
    fun `R-IMPORT-08 an entry deleted while its attachments are restored leaves none of them behind`() {
        val (ready, restored) = restoring { _, _, session -> session.delete(passport.id, T0 + 1) }

        ready.apply()

        assertEquals(emptyList(), restored.list())
    }

    @Test
    fun `R-IMPORT-08 the entries are there before the first attachment is written`() {
        val order = mutableListOf<String>()
        val (ready, restored) = restoring { _, _, _ -> }
        restored.beforeWrite = { order += "attachment" }

        ready.apply { order += "entries" }

        assertEquals(listOf("entries", "attachment", "attachment", "attachment"), order)
    }

    @Test
    fun `R-IMPORT-10 a restore cut short does not say that nothing was written`() {
        val (ready, _) = restoring { store, _, _ -> store.lock(0) }

        val said = assertFailsWith<IllegalStateException> { ready.apply() }

        // What an application answers with "Nothing was written": here the entries were.
        assertFalse(said is VaultBusy)
    }

    @Test
    fun `R-IMPORT-07 a backup is read no further when the vault is locked meanwhile`() {
        addScans(3)
        val source = FileInMemory(backup())
        val other = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap) }
        var scansRead = 0
        source.beforeRead = {
            if (it > ScanSize) {
                scansRead++
                other.lock()
            }
        }

        other.preview(source).discard()

        assertEquals(1, scansRead)
    }

    private companion object {
        const val T0 = 1_700_000_000_000L

        /** Longer than the padded entries of a small vault, so that it is always the largest record. */
        const val ScanSize = 100_000
    }
}
