package com.passmanager.desktop.safe.data

import com.passmanager.desktop.data.AppDirectories
import com.passmanager.vault.VaultLockAttempt
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileStoresTest {

    private fun directory() = Files.createTempDirectory("passmanager-test").toFile()

    @Test
    fun vaultStoreWritesReplaceWholeAndLeaveNoTemporary() {
        val dir = directory()
        val store = JvmVaultFileStore(dir)
        assertFalse(store.exists())

        store.write(byteArrayOf(1, 2, 3))
        assertTrue(store.exists())
        assertContentEquals(byteArrayOf(1, 2, 3), store.read())

        store.write(byteArrayOf(9))
        assertContentEquals(byteArrayOf(9), store.read())
        assertEquals(listOf("vault.pmvault"), dir.list()!!.toList(), "no .writing file survives a save")

        store.delete()
        assertFalse(store.exists())
    }

    @Test
    fun `R-VAULT-19 the holder of the lock clears what a dead writer of the copy left`() {
        val dir = directory()
        val store = vaultFiles(dir)
        store.write(byteArrayOf(1))
        File(dir, "vault.pmvault.copy.0123456789abcdef.writing").writeText("half")

        (store.lock(0) as VaultLockAttempt.Acquired).lock.release()

        assertEquals(setOf("vault.lock", "vault.pmvault", "vault.pmvault.copy"), dir.list()!!.toSet())
    }

    @Test
    fun vaultFileIsOwnerOnlyOnPosix() {
        val dir = directory()
        val store = JvmVaultFileStore(dir)
        store.write(byteArrayOf(1))
        val path = dir.toPath().resolve("vault.pmvault")
        val permissions = runCatching { Files.getPosixFilePermissions(path) }.getOrNull() ?: return
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(permissions))
    }

    @Test
    fun blobStoreListsOnlyFinishedFilesAndReadsPrefixes() {
        val dir = directory()
        val store = JvmBlobFileStore(dir)
        val id = "0123456789abcdef0123456789abcdef"
        val bytes = ByteArray(5000) { it.toByte() }
        store.write(id, bytes)
        Files.write(dir.toPath().resolve("blobs").resolve("deadbeef.writing"), byteArrayOf(1))
        Files.write(dir.toPath().resolve("blobs").resolve(".directory"), byteArrayOf(1))

        assertEquals(listOf(id), store.list(), "only what this store wrote is an attachment")
        assertContentEquals(bytes.copyOf(100), store.readPrefix(id, 100))
        assertContentEquals(bytes, store.readPrefix(id, 1_000_000))
        assertContentEquals(bytes, store.read(id))

        store.delete(id)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `R-ATTACH-07 blob store keeps only finished files when unfinished ones are swept`() {
        val dir = directory()
        val store = JvmBlobFileStore(dir)
        store.write("0123456789abcdef", byteArrayOf(1))
        val blobs = dir.toPath().resolve("blobs")
        Files.write(blobs.resolve("deadbeef.writing"), byteArrayOf(1))

        store.sweepUnfinished()

        assertEquals(listOf("0123456789abcdef"), blobs.toFile().list()!!.toList())
    }

    @Test
    fun blobStoreRefusesIdentifiersThatCouldEscapeTheDirectory() {
        val store = JvmBlobFileStore(directory())
        assertFailsWith<IllegalArgumentException> { store.read("../vault.pmvault") }
        assertFailsWith<IllegalArgumentException> { store.delete("ABCDEF") }
        assertFailsWith<IllegalArgumentException> { store.write("", byteArrayOf()) }
    }

    @Test
    fun `R-DESKTOP-49 on Windows the safe is outside AppData, which an uninstall empties`() {
        assertEquals(File("home/PassManager"), AppDirectories.dataDirectory(os = "Windows 11", home = "home"))
    }

    @Test
    fun dataDirectoryHonoursTheOverride() {
        val previous = System.getProperty("passmanager.data")
        try {
            System.setProperty("passmanager.data", "/tmp/somewhere-else")
            assertEquals(File("/tmp/somewhere-else"), AppDirectories.dataDirectory())
        } finally {
            if (previous == null) System.clearProperty("passmanager.data") else System.setProperty("passmanager.data", previous)
        }
    }
}
