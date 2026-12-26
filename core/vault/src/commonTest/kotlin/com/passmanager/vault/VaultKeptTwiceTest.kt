package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.format.VaultDescriptor
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A vault whose file goes bad, with a second one beside it. */
class VaultKeptTwiceTest {

    private val cheap = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    private val main = InMemoryVaultStore()
    private val copy = InMemoryVaultStore()
    private val store = VaultKeptTwice(main, copy)
    private val blobs = InMemoryBlobs()
    private val freshness = Remembered()

    private class Remembered : FreshnessRecord {
        private val highest = mutableMapOf<String, Long>()
        override fun highest(vaultId: String) = highest[vaultId]
        override fun record(vaultId: String, generation: Long) {
            highest[vaultId] = generation
        }
    }

    private fun note(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        payload = ItemPayload.Note(title = title, notes = SecretText.Empty),
    )

    /** A vault with an entry in it, open. */
    private fun vault(): VaultSession = Secret.ofUtf8(TestPassphrase)
        .use { Vault.create(store, blobs, it, cheap, freshness) }
        .apply { save(note("Passport")) }

    private fun unlock(passphrase: String = TestPassphrase) =
        Secret.ofUtf8(passphrase).use { Vault.unlock(store, blobs, it, freshness) }

    private fun InMemoryVaultStore.breakByte(at: (ByteArray) -> Int) {
        bytes = bytes!!.copyOf().also { it[at(it)] = (it[at(it)].toInt() xor 1).toByte() }
    }

    private fun assertOpensFromTheCopy() {
        val session = assertIs<UnlockResult.Unlocked>(unlock()).session

        assertTrue(session.openedFromCopy)
        assertEquals(1, session.items.size)
        assertContentEquals(copy.bytes, main.bytes)
        session.save(note("Visa"))
        session.lock()
        val again = assertIs<UnlockResult.Unlocked>(unlock()).session
        assertFalse(again.openedFromCopy)
        assertEquals(2, again.items.size)
    }

    @Test
    fun `R-VAULT-19 a vault whose body was damaged opens from its copy and is repaired`() {
        vault().lock()
        main.breakByte { it.size - 1 }

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a vault cut short opens from its copy and is repaired`() {
        vault().lock()
        main.bytes = main.bytes!!.copyOf(100)

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a vault overwritten with zeros opens from its copy and is repaired`() {
        vault().lock()
        main.bytes = ByteArray(main.bytes!!.size)

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a vault whose file is gone opens from its copy and is repaired`() {
        vault().lock()
        main.bytes = null

        assertTrue(store.exists())
        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a vault with a damaged salt opens from its copy and is repaired`() {
        vault().lock()
        main.breakByte { 20 }

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a mistyped passphrase is not taken for damage while the copy is whole`() {
        vault().lock()
        main.bytes = main.bytes!!.copyOf(100)

        assertIs<UnlockResult.WrongPassphrase>(unlock(OtherPassphrase))

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a repair that failed is made up for by the next change`() {
        vault().lock()
        main.bytes = main.bytes!!.copyOf(100)
        main.full = true
        val session = assertIs<UnlockResult.Unlocked>(unlock()).session
        assertEquals(1, session.items.size)
        assertFalse(session.refresh())
        assertFailsWith<IllegalStateException> { session.save(note("Visa")) }

        main.full = false
        session.save(note("Visa"))

        assertEquals(2, session.items.size)
        assertContentEquals(main.bytes, copy.bytes)
    }

    @Test
    fun `R-VAULT-19 the passphrase can be changed after a repair that failed`() {
        vault().lock()
        main.bytes = null
        main.full = true
        val session = assertIs<UnlockResult.Unlocked>(unlock()).session
        main.full = false

        assertTrue(session.moveTo(OtherPassphrase))
    }

    private fun VaultSession.moveTo(next: String) =
        Secret.ofUtf8(TestPassphrase).use { a -> Secret.ofUtf8(next).use { b -> changePassphrase(a, b, cheap) } }

    @Test
    fun `R-VAULT-20 the copy is gone before the vault has its new passphrase`() {
        val session = vault()
        var left: ByteArray? = null
        main.beforeWrite = { left = copy.bytes }

        session.moveTo(OtherPassphrase)

        assertNull(left)
        assertContentEquals(main.bytes, copy.bytes)
    }

    @Test
    fun `R-VAULT-20 the passphrase stays when the copy that it opens cannot be deleted`() {
        val session = vault()
        copy.stuck = true
        val before = main.bytes

        assertFailsWith<IllegalStateException> { session.moveTo(OtherPassphrase) }

        assertContentEquals(before, main.bytes)
    }

    @Test
    fun `R-VAULT-19 the stored key opens the copy too`() {
        val session = vault()
        val key = session.useVaultKey { Secret.of(it.toByteArray()) }
        session.lock()
        main.breakByte { it.size - 1 }

        val opened = assertIs<UnlockResult.Unlocked>(Vault.unlockWithVaultKey(store, blobs, key, freshness)).session

        assertTrue(opened.openedFromCopy)
        assertContentEquals(copy.bytes, main.bytes)
    }

    @Test
    fun `R-VAULT-19 a vault from before there were copies gets one when it opens`() {
        vault().lock()
        copy.bytes = null

        assertFalse(assertIs<UnlockResult.Unlocked>(unlock()).session.openedFromCopy)

        assertContentEquals(main.bytes, copy.bytes)
    }

    @Test
    fun `R-VAULT-19 an entry is saved when its copy cannot be and no older copy stays`() {
        val session = vault()
        copy.full = true

        session.save(note("Visa"))

        assertNull(copy.bytes)
        session.lock()
        assertEquals(2, assertIs<UnlockResult.Unlocked>(unlock()).session.items.size)
    }

    @Test
    fun `R-VAULT-19 both damaged is said to be damaged`() {
        vault().lock()
        main.bytes = main.bytes!!.copyOf(100)
        copy.bytes = copy.bytes!!.copyOf(90)

        assertIs<UnlockResult.Damaged>(unlock())
    }

    @Test
    fun `R-VAULT-19 a damaged version number is not taken for a newer version`() {
        vault().lock()
        main.breakByte { 4 }

        assertOpensFromTheCopy()
    }

    @Test
    fun `R-VAULT-19 a backup can be made of a vault that cannot be repaired`() {
        vault().lock()
        main.bytes = main.bytes!!.copyOf(100)
        main.full = true
        val session = assertIs<UnlockResult.Unlocked>(unlock()).session

        val backup = Secret.ofUtf8(OtherPassphrase).use { session.export(it, cheap) }.file

        val other = Secret.ofUtf8(TestPassphrase).use { Vault.create(InMemoryVaultStore(), InMemoryBlobs(), it, cheap) }
        val read = assertIs<ImportRead.Ready>(Secret.ofUtf8(OtherPassphrase).use { other.read(backup, it, 1) })
        read.apply()
        assertEquals(1, other.items.size)
    }

    @Test
    fun `R-VAULT-16 a copy one save behind deletes no attachment of the entry it lacks`() {
        val session = vault()
        val old = copy.bytes
        val visa = note("Visa")
        session.save(visa)
        Secret.of(ByteArray(8)).use { session.attach(visa.id, "scan", "", it, createdAt = 1) }
        val id = session.vaultId
        session.lock()
        // The power went after the vault's file was written and before anything else was.
        copy.bytes = old
        freshness.record(id, 2)
        main.bytes = main.bytes!!.copyOf(100)

        val opened = assertIs<UnlockResult.Unlocked>(unlock()).session
        opened.sweepOrphanedAttachments()

        assertEquals(1, blobs.list().size)
    }

    @Test
    fun `R-VAULT-20 a vault deleted while its repair waits does not come back`() {
        vault().lock()
        main.bytes = null
        main.full = true
        val session = assertIs<UnlockResult.Unlocked>(unlock()).session
        Vault.destroy(store, blobs)
        main.full = false

        assertFailsWith<IllegalStateException> { session.save(note("Visa")) }

        assertFalse(store.exists())
    }

    @Test
    fun `R-VAULT-20 a vault whose copy cannot be deleted is not half deleted`() {
        val session = vault()
        Secret.of(ByteArray(8)).use { session.attach(session.items.single().id, "scan", "", it, createdAt = 1) }
        session.lock()
        copy.stuck = true

        Vault.destroy(store, blobs)

        assertNotNull(main.bytes)
        assertEquals(1, blobs.list().size)
    }

    @Test
    fun `R-VAULT-19 a vault of a newer version is not replaced by its copy`() {
        vault().lock()
        val newer = main.bytes!!.copyOf().also {
            it[4] = 99
            it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte()
        }
        main.bytes = newer

        assertIs<UnlockResult.Unsupported>(unlock())

        assertContentEquals(newer, main.bytes)
    }

    @Test
    fun `R-VAULT-14 a copy older than the vault was is asked about before it takes its place`() {
        val session = vault()
        val old = copy.bytes
        session.save(note("Visa"))
        session.lock()
        copy.bytes = old
        main.bytes = main.bytes!!.copyOf(100)
        val broken = main.bytes

        val older = assertIs<UnlockResult.Older>(unlock())
        assertContentEquals(broken, main.bytes)

        val opened = older.open()
        assertTrue(opened.openedFromCopy)
        assertContentEquals(old, main.bytes)
        opened.save(note("Visa"))
    }

    @Test
    fun `R-VAULT-20 a passphrase that was replaced does not open a copy left behind`() {
        val session = vault()
        val old = copy.bytes
        session.moveTo(OtherPassphrase)
        assertContentEquals(main.bytes, copy.bytes)
        session.lock()
        copy.bytes = old

        assertIs<UnlockResult.WrongPassphrase>(unlock(TestPassphrase))

        assertIs<UnlockResult.Unlocked>(unlock(OtherPassphrase))
        assertContentEquals(main.bytes, copy.bytes)
    }

    @Test
    fun `R-VAULT-20 a deleted vault leaves no copy`() {
        vault().lock()

        Vault.destroy(store, blobs)

        assertNull(main.bytes)
        assertNull(copy.bytes)
        assertFalse(store.exists())
    }
}
