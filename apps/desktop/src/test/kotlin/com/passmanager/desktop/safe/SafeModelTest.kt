package com.passmanager.desktop.safe

import com.passmanager.crypto.Secret
import com.passmanager.desktop.safe.data.ChosenFiles
import com.passmanager.desktop.safe.data.JvmVaultFileStore
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.vault.Attachment
import com.passmanager.vault.ImportRead
import com.passmanager.vault.Vault
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SafeModelTest {

    @Test
    fun createSaveLockUnlockRoundTrip() {
        val store = Fixtures.MemoryVaultStore()
        val vault = Fixtures.holder(store)
        assertEquals(SafeModel.Phase.Empty, vault.phase)

        vault.unlocking.create(Fixtures.Passphrase)
        assertEquals(SafeModel.Phase.Unlocked, vault.phase)
        assertFalse(vault.unlocking.busy)

        Fixtures.sampleItems().forEach(vault.entries::save)
        assertEquals(6, vault.entries.items.size)

        vault.lock()
        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertTrue(vault.entries.items.isEmpty(), "a locked vault shows nothing")

        vault.unlocking.unlock("not the passphrase")
        assertEquals(SafeModel.Phase.Locked, vault.phase)
        assertNotNull(vault.outcome.failure)

        vault.unlocking.unlock(Fixtures.Passphrase)
        assertEquals(SafeModel.Phase.Unlocked, vault.phase)
        assertNull(vault.outcome.failure, "a successful unlock clears the earlier failure")
        assertEquals(6, vault.entries.items.size)
    }

    @Test
    fun searchFindsByUsernameAndSurvivesTurkishCase() {
        val vault = Fixtures.openVault()
        vault.entries.query = "ayse.y"
        assertEquals(listOf("Wikipedia"), vault.entries.visibleItems.map { it.payload.title })
        vault.entries.query = "YILMAZ"
        assertTrue(vault.entries.visibleItems.any { it.payload.title == "Passport" })
        vault.entries.query = ""
        assertEquals(6, vault.entries.visibleItems.size)
    }

    @Test
    fun deleteLeavesATombstoneAndDropsAttachments() {
        val blobs = Fixtures.MemoryBlobStore()
        val vault = Fixtures.holder(blobs = blobs)
        vault.unlocking.create(Fixtures.Passphrase)
        val item = Fixtures.sampleItems().first()
        vault.entries.save(item)

        val scan = Files.createTempFile("scan", ".bin")
        Files.write(scan, ByteArray(2048) { it.toByte() })
        vault.entries.attachments.attach(item, scan.toFile())
        assertNull(vault.outcome.failure)
        assertEquals(1, vault.attachmentsOf(item).size)
        assertEquals(1, blobs.files.size)

        vault.entries.delete(item.id)
        assertTrue(vault.entries.items.isEmpty())
        assertTrue(blobs.files.isEmpty(), "deleting the item deletes what belongs to it")
    }

    @Test
    fun attachmentRoundTripsThroughTheSeal() {
        val vault = Fixtures.openVault()
        val item = vault.entries.items.first()
        val bytes = ByteArray(10_000) { (it * 7).toByte() }
        val file = Files.createTempFile("attachment", ".dat")
        Files.write(file, bytes)

        vault.entries.attachments.attach(item, file.toFile())
        val attachment = vault.attachmentsOf(item).single()
        assertEquals(file.fileName.toString(), attachment.filename)
        assertEquals(bytes.size.toLong(), attachment.size)

        val copy = Files.createTempFile("copy", ".dat")
        vault.entries.attachments.saveCopy(attachment, copy.toFile())
        assertContentEquals(bytes, Files.readAllBytes(copy))
    }

    @Test
    fun `R-FLOW-20 a backup restores everything after a mistyped passphrase without being chosen again`() {
        val source = Fixtures.openVault()
        source.settings.transfer.export("export-passphrase")
        assertNotNull(source.settings.transfer.pendingExport)
        val file = Files.createTempFile("export", ".pmvault")
        source.settings.transfer.writeExport(file.toFile())

        val target = Fixtures.holder()
        target.unlocking.create("another passphrase")
        target.settings.transfer.pickImport(file.toFile())
        Files.delete(file)
        target.settings.transfer.readImport("wrong")
        assertNull(target.settings.transfer.importPreview)
        assertEquals("That passphrase doesn't open this file.", target.settings.transfer.passphraseProblem)

        target.settings.transfer.readImport("export-passphrase")
        val preview = assertNotNull(target.settings.transfer.importPreview)
        assertEquals(6, preview.added.size)
        target.settings.transfer.applyImport()
        assertEquals(6, target.entries.items.size)
        assertEquals(source.entries.items.map { it.id }.toSet(), target.entries.items.map { it.id }.toSet())
    }

    @Test
    fun `R-DESKTOP-31 the list shows the entries a restore brought when it failed at their attachments`() {
        val source = Fixtures.openVault()
        val file = Files.createTempFile("export", ".pmvault").toFile()
        source.entries.attachments.attach(source.entries.items.first(), file)
        source.settings.transfer.export("export-passphrase")
        source.settings.transfer.writeExport(file)
        val blobs = Fixtures.MemoryBlobStore()
        val target = Fixtures.openVault(emptyList(), Fixtures.holder(blobs = blobs))

        target.readBackup(file, "export-passphrase")
        blobs.failure = "No space left on device"
        target.settings.transfer.applyImport()

        assertEquals(6, target.entries.items.size)
        assertEquals(
            "The backup couldn't be restored in full. Check that the disk has free space, then restore it again.",
            target.outcome.failure,
        )
        file.delete()
    }

    @Test
    fun `R-DESKTOP-32 a backup takes the place of an older one whole`() {
        val folder = Files.createTempDirectory("backups")
        val destination = folder.resolve("PassManager.pmvault")
        // A second name for the older file: writing into it would show here.
        Files.writeString(destination, "older")
        val older = Files.createLink(Files.createTempDirectory("older").resolve("older"), destination)
        val vault = Fixtures.openVault()

        vault.settings.transfer.export("export-passphrase")
        vault.settings.transfer.writeExport(destination.toFile())

        assertEquals("older", Files.readString(older))
        assertEquals(listOf("PassManager.pmvault"), folder.toFile().list()?.toList())
        assertEquals("Exported to PassManager.pmvault.", vault.outcome.notice)
    }

    @Test
    fun `R-EXPORT-01 the export says one attachment was left out when it is damaged`() {
        val blobs = Fixtures.MemoryBlobStore()
        val vault = Fixtures.holder(blobs = blobs)
        vault.unlocking.create(Fixtures.Passphrase)
        vault.entries.save(Fixtures.sampleItems().first())
        val item = vault.entries.items.single()
        val scan = Files.createTempFile("attachment", ".dat")
        Files.write(scan, ByteArray(100))
        vault.entries.attachments.attach(item, scan.toFile())
        blobs.files.entries.single().value.let { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        val destination = Files.createTempFile("export", ".pmvault").toFile()

        vault.settings.transfer.export("export-passphrase")
        vault.settings.transfer.writeExport(destination)

        assertEquals(
            "Exported to ${destination.name}, without 1 damaged attachment that can't be read.",
            vault.outcome.failure,
        )
    }

    @Test
    fun changePassphraseNeedsTheCurrentOne() {
        val store = Fixtures.MemoryVaultStore()
        val vault = Fixtures.holder(store)
        vault.unlocking.create(Fixtures.Passphrase)

        vault.settings.changePassphrase("wrong", "a brand new passphrase") {}
        assertEquals("That isn't your current passphrase.", vault.outcome.failure)

        vault.settings.changePassphrase(Fixtures.Passphrase, "a brand new passphrase") {}
        assertEquals("Passphrase changed.", vault.outcome.notice)

        vault.lock()
        vault.unlocking.unlock("a brand new passphrase")
        assertEquals(SafeModel.Phase.Unlocked, vault.phase)
    }

    @Test
    fun editKeepsBankPasswordHistory() {
        val vault = Fixtures.openVault()
        val bank = vault.entries.items.first { it.payload is ItemPayload.Bank }
        val earlier = bank.payload as ItemPayload.Bank
        val edited = earlier.copy(password = SecretText.of("bank-pass-2027")).withHistoryFrom(earlier)
        vault.entries.save(bank.edited(edited, System.currentTimeMillis()))

        val saved = vault.entries.item(bank.id.value)!!.payload as ItemPayload.Bank
        assertEquals(2, saved.previousPasswords.size)
        saved.previousPasswords.first().reveal { assertEquals("bank-pass-2026", it) }
    }

    @Test
    fun startOverDestroysTheVault() {
        val store = Fixtures.MemoryVaultStore()
        val vault = Fixtures.holder(store)
        vault.unlocking.create(Fixtures.Passphrase)
        vault.unlocking.startOver()
        assertEquals(SafeModel.Phase.Empty, vault.phase)
        assertFalse(store.exists())
    }

    // ── Import limits (ADR-0010 §4, §5) ─────────────────────────────────────

    private fun limitedVault(maxImportBytes: Int): SafeModel =
        Fixtures.holder(maxImportBytes = maxImportBytes).apply { unlocking.create(Fixtures.Passphrase) }

    @Test
    fun `R-IMPORT-02 an import file longer than the limit is refused before it is read`() {
        val vault = limitedVault(maxImportBytes = 1024 * 1024)
        val big = Files.createTempFile("big", ".pmvault")
        Files.write(big, ByteArray(3 * 1024 * 1024))

        vault.settings.transfer.pickImport(big.toFile())

        assertEquals("This file is larger than the 1\u00A0MB a backup may be.", vault.outcome.failure)
        assertFalse(vault.settings.transfer.asksPassphrase)
    }

    @Test
    fun `R-IMPORT-12 a file that can't be restored is refused before its passphrase is asked for on the desktop`() {
        val vault = Fixtures.openVault()
        val file = Files.createTempFile("export", ".pmvault")
        vault.settings.transfer.export("export-passphrase")
        vault.settings.transfer.writeExport(file.toFile())
        val backup = Files.readAllBytes(file)

        for ((bytes, sentence) in listOf(
            "a holiday picture".encodeToByteArray() to "That file isn't a PassManager backup.",
            backup.copyOf(backup.size / 2) to "This file is damaged, so it can't be restored.",
        )) {
            Files.write(file, bytes)
            vault.settings.transfer.pickImport(file.toFile())
            assertEquals(sentence, vault.outcome.failure)
            assertFalse(vault.settings.transfer.asksPassphrase)
        }
    }

    @Test
    fun `R-IMPORT-03 a costlier import file asks first, and opens only after the owner agrees`() {
        val file = Fixtures.costlyBackup("the file's passphrase")
        val vault = limitedVault(maxImportBytes = 1024 * 1024)

        vault.readBackup(file, "the file's passphrase")
        assertEquals(Fixtures.MorePasses, vault.settings.transfer.askedCost)
        assertNull(vault.settings.transfer.importPreview, "nothing is derived before the answer")

        vault.settings.transfer.refuseCost()
        assertNull(vault.settings.transfer.askedCost)

        vault.readBackup(file, "the file's passphrase")
        vault.settings.transfer.agreeToCost()
        assertNull(vault.settings.transfer.askedCost)
        assertNotNull(vault.settings.transfer.importPreview, vault.outcome.failure)
        vault.settings.transfer.applyImport()
        assertEquals(1, vault.entries.items.size)
    }

    // ── Big backups ─────────────────────────────────────────────────────────

    /** A backup with an entry and its two scans, and a safe that has it on its screen. */
    private fun previewing(blobs: Fixtures.MemoryBlobStore, worker: CoroutineDispatcher): SafeModel {
        val source = Fixtures.holder().apply { unlocking.create(Fixtures.Passphrase) }
        source.entries.save(Fixtures.sampleItems().first())
        val scan = Files.createTempFile("attachment", ".dat").also { Files.write(it, ByteArray(100)) }.toFile()
        repeat(2) { source.entries.attachments.attach(source.entries.items.single(), scan) }
        val file = Files.createTempFile("export", ".pmvault").toFile()
        source.settings.transfer.export("export-passphrase")
        source.settings.transfer.writeExport(file)
        val safe = Fixtures.holder(blobs = blobs, worker = worker)
        safe.unlocking.create(Fixtures.Passphrase)
        until { safe.isOpen }
        safe.settings.transfer.pickImport(file)
        until { safe.settings.transfer.asksPassphrase }
        safe.settings.transfer.readImport("export-passphrase")
        until { safe.settings.transfer.importPreview != null }
        return safe
    }

    private fun until(happened: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!happened()) {
            check(System.nanoTime() < deadline) { "it did not happen" }
            Thread.sleep(5)
        }
    }

    @Test
    fun `R-EXPORT-02 a backup leaves no file of its own on the disk while it waits for its place`() {
        val safe = Fixtures.openVault()

        safe.settings.transfer.export("export-passphrase")

        assertTrue(assertNotNull(safe.settings.transfer.pendingExport).file.size > 0)
        assertEquals(emptyList(), Fixtures.transferFolder.list()?.toList())
    }

    /** A restore stopped before its first attachment, for as long as [meanwhile] runs; then it goes on. */
    private fun whileRestoring(meanwhile: (SafeModel, Fixtures.MemoryBlobStore, goOn: () -> Unit) -> Unit) {
        val blobs = Fixtures.MemoryBlobStore()
        val safe = previewing(blobs, Dispatchers.IO)
        val begun = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        blobs.beforeWrite = {
            begun.countDown()
            goOn.await()
        }
        safe.settings.transfer.applyImport()
        begun.await()
        try {
            meanwhile(safe, blobs, goOn::countDown)
        } finally {
            goOn.countDown()
        }
        until { blobs.files.size == 2 }
    }

    @Test
    fun `R-IMPORT-08 closing the window waits for a backup that is being restored`() = whileRestoring { safe, blobs, goOn ->
        val closing = CompletableFuture.runAsync { safe.close() }

        assertFalse(runCatching { closing.get(100, TimeUnit.MILLISECONDS) }.isSuccess, "it closed over the restore")
        goOn()
        closing.get(10, TimeUnit.SECONDS)
        assertEquals(2, blobs.files.size)
    }

    @Test
    fun `R-IMPORT-08 the desktop safe locks and opens again while a backup is still being restored`() = whileRestoring { safe, _, _ ->
        CompletableFuture.runAsync { safe.lock() }.get(10, TimeUnit.SECONDS)
        safe.unlocking.unlock(Fixtures.Passphrase)
        until { safe.isOpen }
    }

    @Test
    fun `R-IMPORT-08 the restored entries are on the screen while their attachments are still being written`() =
        whileRestoring { safe, _, _ -> until { safe.entries.items.size == 1 } }

    @Test
    fun `R-IMPORT-08 the passphrase is not changed while a backup is being restored`() = whileRestoring { safe, _, _ ->
        assertTrue(safe.settings.busy)
    }

    @Test
    fun `R-IMPORT-08 an open entry lists its attachments again when they have been restored`() {
        val safe = previewing(Fixtures.MemoryBlobStore(), Dispatchers.Unconfined)
        val before = safe.entries.attachments.changes

        safe.settings.transfer.applyImport()

        assertTrue(safe.entries.attachments.changes > before)
    }

    @Test
    fun `R-IMPORT-08 an entry is saved without waiting for the attachments being restored`() {
        val folder = Files.createTempDirectory("safe").toFile()
        val from = Fixtures.MemoryBlobStore()
        val cheap = Fixtures.CheapKdf
        fun <T> passphrase(use: (Secret) -> T) = Secret.ofUtf8(Fixtures.Passphrase).use(use)
        val source = passphrase { Vault.create(Fixtures.MemoryVaultStore(), from, it, cheap) }
        repeat(25) { n ->
            val item = Fixtures.sampleItems().first().copy(id = ItemId.random())
            source.save(item)
            repeat(8) { Secret.of(ByteArray(1)).use { source.attach(item.id, "$n", "", it, createdAt = 1) } }
        }
        val file = passphrase { source.export(it, cheap).file }
        val blobs = Fixtures.MemoryBlobStore()
        val target = passphrase { Vault.create(JvmVaultFileStore(folder), blobs, it, cheap) }
        val ready = passphrase { target.read(file, it, 1) } as ImportRead.Ready
        // As long as a phone takes to see one through to the disk.
        blobs.beforeWrite = { Thread.sleep(25) }

        val restore = CompletableFuture.runAsync { ready.apply() }
        until { blobs.files.isNotEmpty() }
        repeat(5) { target.save(Fixtures.sampleItems().last()) }

        assertTrue(blobs.files.size < 100, "five saves waited for ${blobs.files.size} attachments")
        blobs.beforeWrite = {}
        restore.get(30, TimeUnit.SECONDS)
        assertEquals(200, blobs.files.size)
    }

    @Test
    fun `R-IMPORT-08 a file of the owner's is written while a backup is being restored`() {
        val files = ChosenFiles()
        val destination = Files.createTempFile("copy", ".dat").toFile()

        files.seenThrough {
            CompletableFuture.runAsync { files.write(destination, ByteArray(9)) }.get(10, TimeUnit.SECONDS)
        }

        assertEquals(9, destination.length())
    }

    @Test
    fun `R-IMPORT-10 the opened safe says that the last restore was cut off`() {
        val safe = Fixtures.openVault()
        safe.lock()
        Fixtures.transferFolder.resolve("restore.unfinished").createNewFile()

        safe.unlocking.unlock(Fixtures.Passphrase)

        assertEquals(
            "The last restore was cut off, so some attachments may be missing. Restore the same backup again to add them.",
            safe.outcome.failure,
        )
        safe.lock()
        safe.unlocking.unlock(Fixtures.Passphrase)
        assertNull(safe.outcome.failure)
    }

    private fun SafeModel.readBackup(file: File, passphrase: String) {
        settings.transfer.pickImport(file)
        settings.transfer.readImport(passphrase)
    }

    private fun SafeModel.attachmentsOf(item: VaultItem): List<Attachment> {
        var listed = emptyList<Attachment>()
        entries.attachments.list(item) { listed = it }
        return listed
    }
}
