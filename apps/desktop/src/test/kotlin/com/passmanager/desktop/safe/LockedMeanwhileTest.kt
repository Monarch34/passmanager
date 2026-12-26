package com.passmanager.desktop.safe

import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.HeldWorker
import com.passmanager.domain.item.VaultItem
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The safe locked before it did something it was asked, or before the window heard that it was done. */
class LockedMeanwhileTest {

    private val worker = HeldWorker()
    private val main = HeldWorker()
    private val store = Fixtures.MemoryVaultStore()
    private val blobs = Fixtures.MemoryBlobStore()
    private val safe = Fixtures.holder(store, blobs, worker = worker, main = main)
    private val backup: File = Files.createTempFile("backup", ".pmvault").toFile()

    @AfterTest
    fun tearDown() {
        safe.close()
        backup.delete()
    }

    /** The window asks, the vault works, and the window hears of it. */
    private fun finish() {
        main.work()
        worker.work()
        main.work()
    }

    private fun open() {
        safe.unlocking.create(Fixtures.Passphrase)
        finish()
        assertEquals(SafeModel.Phase.Unlocked, safe.phase)
    }

    private fun lockedBefore(ask: () -> Unit) {
        ask()
        main.work()
        safe.lock()
        finish()
    }

    private fun lockedDuring(ask: () -> Unit) {
        ask()
        main.work()
        worker.work()
        safe.lock()
        main.work()
    }

    @Test
    fun `R-VAULT-17 the desktop safe stays locked when it was locked while it was being opened`() {
        open()
        safe.lock()
        lockedDuring { safe.unlocking.unlock(Fixtures.Passphrase) }
        assertEquals(SafeModel.Phase.Locked, safe.phase)
        assertTrue(safe.entries.items.isEmpty())
    }

    @Test
    fun `R-VAULT-17 the desktop safe takes a passphrase again after a lock ended the first try`() {
        open()
        safe.lock()
        lockedDuring { safe.unlocking.unlock(Fixtures.Passphrase) }
        safe.unlocking.unlock(Fixtures.Passphrase)
        finish()
        assertEquals(SafeModel.Phase.Unlocked, safe.phase)
    }

    @Test
    fun `R-VAULT-17 a wrong passphrase is not spoken of when the desktop safe was locked meanwhile`() {
        open()
        safe.lock()
        lockedDuring { safe.unlocking.unlock("not the passphrase") }
        assertNull(safe.outcome.failure)
    }

    @Test
    fun `R-VAULT-17 the desktop safe asks for its passphrase when it was locked while it was being created`() {
        lockedBefore { safe.unlocking.create(Fixtures.Passphrase) }
        assertEquals(SafeModel.Phase.Locked, safe.phase)
        safe.unlocking.unlock(Fixtures.Passphrase)
        finish()
        assertEquals(SafeModel.Phase.Unlocked, safe.phase)
    }

    @Test
    fun `R-DESKTOP-30 the lock screen says the passphrase was not changed when the desktop safe was locked first`() {
        open()
        lockedBefore { safe.settings.changePassphrase(Fixtures.Passphrase, "another long passphrase") {} }
        assertEquals("The passphrase couldn't be changed. Your current one still opens the safe.", safe.outcome.failure)
    }

    @Test
    fun `R-DESKTOP-30 the lock screen says the current passphrase was wrong when the desktop safe was locked meanwhile`() {
        open()
        lockedDuring { safe.settings.changePassphrase("not the passphrase", "another long passphrase") {} }
        assertEquals("That isn't your current passphrase.", safe.outcome.failure)
    }

    @Test
    fun `R-DESKTOP-30 the lock screen says an entry was not saved when the desktop safe was locked first`() {
        open()
        lockedBefore { safe.entries.save(Fixtures.sampleItems().first()) }
        assertEquals("This entry couldn't be saved. Check that the disk has free space, then try again.", safe.outcome.failure)
    }

    @Test
    fun `R-DESKTOP-30 a change that was not made is said when a wrong passphrase was typed meanwhile`() {
        open()
        safe.entries.save(Fixtures.sampleItems().first())
        main.work()
        safe.lock()
        safe.unlocking.unlock("not the passphrase")
        main.work()
        worker.workNewest()
        main.work()
        finish()
        assertEquals("This entry couldn't be saved. Check that the disk has free space, then try again.", safe.outcome.failure)
    }

    @Test
    fun `R-DESKTOP-30 an entry saved while the passphrase is being changed does not wait for it`() {
        open()
        lockedDuring {
            safe.settings.changePassphrase(Fixtures.Passphrase, "another long passphrase") {}
            safe.entries.save(Fixtures.sampleItems().first())
        }
        finish()
        assertNull(safe.outcome.failure)
    }

    @Test
    fun `R-EXPORT-01 the lock screen says an attachment was left out when the desktop safe was locked during the export`() {
        open()
        safe.entries.save(Fixtures.sampleItems().first())
        finish()
        backup.writeBytes(ByteArray(100))
        safe.entries.attachments.attach(safe.entries.items.single(), backup)
        finish()
        blobs.files.values.single().let { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        safe.settings.transfer.export(Fixtures.Passphrase)
        finish()
        lockedDuring { safe.settings.transfer.writeExport(backup) }
        assertEquals("Exported to ${backup.name}, without 1 damaged attachment that can't be read.", safe.outcome.failure)
    }

    @Test
    fun `R-VAULT-15 the lock screen says the vault was replaced when a save was waiting behind the change that found out`() {
        open()
        val older = store.bytes!!.copyOf()
        safe.entries.save(Fixtures.sampleItems().first())
        finish()
        store.bytes = older
        safe.entries.save(Fixtures.sampleItems()[1])
        safe.entries.attachments.attach(safe.entries.items.single(), backup)
        finish()
        finish()
        assertEquals(
            "The safe on this computer was replaced by an older copy of itself. Nothing was written. Unlock it again.",
            safe.outcome.failure,
        )
    }

    @Test
    fun `R-VAULT-17 an export is let go of when the desktop safe was locked while it was made`() {
        open()
        lockedDuring { safe.settings.transfer.export(Fixtures.Passphrase) }
        assertNull(safe.settings.transfer.pendingExport)
    }

    /** The open safe, asking for the passphrase of a backup of another one with [entries]. */
    private fun askingForABackupOf(entries: List<VaultItem>) {
        val elsewhere = Fixtures.openVault(entries)
        elsewhere.settings.transfer.export(Fixtures.Passphrase)
        elsewhere.settings.transfer.writeExport(backup)
        open()
        safe.settings.transfer.pickImport(backup)
        finish()
        assertTrue(safe.settings.transfer.asksPassphrase)
    }

    @Test
    fun `R-IMPORT-07 a backup is let go of when the desktop safe was locked while it was read`() {
        askingForABackupOf(Fixtures.sampleItems())
        lockedDuring { safe.settings.transfer.readImport(Fixtures.Passphrase) }
        assertNull(safe.settings.transfer.importPreview)
        assertFalse(safe.settings.transfer.asksPassphrase)
    }

    @Test
    fun `R-IMPORT-07 a backup is let go of when the desktop safe was locked before its passphrase was typed`() {
        askingForABackupOf(Fixtures.sampleItems())
        safe.lock()
        assertFalse(safe.settings.transfer.asksPassphrase)
    }

    @Test
    fun `R-FLOW-33 the desktop says nothing of a restore while a backup that brings nothing is gone through`() {
        askingForABackupOf(emptyList())
        safe.settings.transfer.readImport(Fixtures.Passphrase)
        finish()
        assertEquals(true, safe.settings.transfer.importPreview?.isEmpty)
        safe.settings.transfer.applyImport()
        assertFalse(safe.settings.transfer.busy)
        finish()
        assertNull(safe.outcome.notice)
    }
}
