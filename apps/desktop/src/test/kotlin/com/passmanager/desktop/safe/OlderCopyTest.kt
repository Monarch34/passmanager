package com.passmanager.desktop.safe

import com.passmanager.desktop.safe.data.JvmFreshnessRecord
import com.passmanager.desktop.safe.data.vaultFiles
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.vault.VaultFileStore
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop safe and a vault file replaced by an older copy of itself (ADR-0014). */
class OlderCopyTest {

    private val store = Fixtures.MemoryVaultStore()
    private val freshness = Fixtures.MemoryFreshness()

    /** A safe saved to twice, locked, and its file put back to the copy from before both saves. */
    private fun rolledBack(): Pair<SafeModel, ByteArray> {
        val vault = Fixtures.holder(store, freshness = freshness)
        vault.unlocking.create(Fixtures.Passphrase)
        val oldCopy = store.bytes!!.copyOf()
        Fixtures.sampleItems().take(2).forEach(vault.entries::save)
        vault.lock()
        store.bytes = oldCopy
        return vault to oldCopy
    }

    @Test
    fun `R-VAULT-14 an older copy is asked about in the window and nothing is written`() {
        val (vault, oldCopy) = rolledBack()
        val writes = store.writes

        vault.unlocking.unlock(Fixtures.Passphrase)

        val older = assertNotNull(vault.unlocking.olderCopy)
        assertEquals(1, older.generation)
        assertEquals(3, older.remembered)
        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertEquals(writes, store.writes)

        vault.unlocking.keepOlderCopyLocked()
        assertNull(vault.unlocking.olderCopy)
        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertContentEquals(oldCopy, store.bytes)
        assertEquals(3, freshness.remembered.values.single())
    }

    @Test
    fun `R-VAULT-19 a damaged safe opens from its copy, is repaired, and the owner is told`() {
        val folder = Files.createTempDirectory("safe").toFile()
        val file = File(folder, "vault.pmvault")
        val vault = Fixtures.holder(vaultFiles(folder), freshness = freshness)
        vault.unlocking.create(Fixtures.Passphrase)
        vault.entries.save(Fixtures.sampleItems().first())
        vault.lock()
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf(whole.size / 2))

        vault.unlocking.unlock(Fixtures.Passphrase)

        assertEquals(SafeModel.Phase.Unlocked, vault.phase)
        assertEquals(1, vault.entries.items.size)
        assertContentEquals(whole, file.readBytes())
        assertEquals(
            "The safe's file was damaged, so its second copy was opened. Make a new backup to be safe.",
            vault.outcome.failure,
        )
    }

    @Test
    fun `R-VAULT-20 a safe that cannot be deleted says so`() {
        val stuck = object : VaultFileStore by store {
            override fun delete() = Unit
        }
        val vault = Fixtures.holder(stuck, freshness = freshness)
        vault.unlocking.create(Fixtures.Passphrase)
        vault.lock()

        vault.unlocking.startOver()

        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertNotNull(vault.outcome.failure)
    }

    @Test
    fun `R-VAULT-14 the owner can open the older copy`() {
        val (vault, _) = rolledBack()
        vault.unlocking.unlock(Fixtures.Passphrase)
        assertNotNull(vault.unlocking.olderCopy)

        vault.unlocking.openOlderCopy()

        assertEquals(SafeModel.Phase.Unlocked, vault.phase)
        assertTrue(vault.entries.items.isEmpty(), "the older copy holds what it held")
        assertEquals(1, freshness.remembered.values.single())
    }

    @Test
    fun `R-VAULT-14 locking while asked leaves the older copy locked`() {
        val (vault, oldCopy) = rolledBack()
        vault.unlocking.unlock(Fixtures.Passphrase)
        assertNotNull(vault.unlocking.olderCopy)

        vault.lock()

        assertNull(vault.unlocking.olderCopy)
        assertContentEquals(oldCopy, store.bytes)
    }

    @Test
    fun `R-VAULT-15 a save onto an older copy locks the window and writes nothing`() {
        val vault = Fixtures.holder(store, freshness = freshness)
        vault.unlocking.create(Fixtures.Passphrase)
        val oldCopy = store.bytes!!.copyOf()
        vault.entries.save(Fixtures.sampleItems()[0])
        store.bytes = oldCopy

        vault.entries.save(Fixtures.sampleItems()[1])

        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertEquals(
            "The safe on this computer was replaced by an older copy of itself. Nothing was written. Unlock it again.",
            vault.outcome.failure,
        )
        assertContentEquals(oldCopy, store.bytes)
    }

    @Test
    fun `R-VAULT-14 the machine's record is one owner-only file per vault`() {
        val directory = Files.createTempDirectory("freshness").toFile()
        try {
            val record = JvmFreshnessRecord(directory)
            val id = "0123456789abcdef0123456789abcdef"
            assertNull(record.highest(id))

            record.record(id, 7)
            record.record(id, 8)

            assertEquals(8, record.highest(id))
            val file = File(directory, "freshness/$id")
            assertEquals(listOf(id), File(directory, "freshness").list()!!.toList())
            runCatching { Files.getPosixFilePermissions(file.toPath()) }.getOrNull()?.let {
                assertEquals(PosixFilePermissions.fromString("rw-------"), it)
            }
            // Only the core's ids name a file.
            record.record("../vault.pmvault", 1)
            assertNull(record.highest("../vault.pmvault"))
            assertEquals(listOf(id), File(directory, "freshness").list()!!.toList())
        } finally {
            directory.deleteRecursively()
        }
    }
}
