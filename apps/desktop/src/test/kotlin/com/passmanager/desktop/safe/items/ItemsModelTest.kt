package com.passmanager.desktop.safe.items

import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.HeldWorker
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the local safe does with its entries and the files kept with them. */
class ItemsModelTest {

    private val worker = HeldWorker()
    private val store = Fixtures.MemoryVaultStore()
    private val blobs = Fixtures.MemoryBlobStore()
    private val safe: SafeModel = Fixtures.holder(store, blobs, worker = worker).also {
        it.unlocking.create(Fixtures.Passphrase)
        worker.work()
    }
    private val entries = safe.entries
    private val login = Fixtures.sampleItems().first()

    @AfterTest
    fun tearDown() = safe.close()

    private fun saved() {
        entries.save(login)
        worker.work()
        assertEquals(1, entries.items.size)
    }

    @Test
    fun `R-FLOW-15 the desktop safe lists its entries by title, and counts the numbers in them`() {
        val listed = listOf("amazon", "GitHub", "Scan 9", "Scan 12", "Zoom")
        for (title in listed.reversed()) {
            entries.save(login.copy(id = ItemId.random(), payload = ItemPayload.Login(title, password = SecretText.of("hunter2"))))
            worker.work()
        }
        assertEquals(listed, entries.items.map { it.payload.title })

        entries.reload()
        assertEquals(listed, entries.items.map { it.payload.title }, "after the safe is opened again")
    }

    @Test
    fun `R-FLOW-06 saving an entry of the desktop safe is not done on the thread that draws`() {
        val before = store.writes
        entries.save(login)
        assertEquals(before, store.writes)
        worker.work()
        assertEquals(before + 1, store.writes)
    }

    @Test
    fun `R-FLOW-06 deleting an entry of the desktop safe is not done on the thread that draws`() {
        saved()
        val before = store.writes
        entries.delete(login.id)
        assertEquals(before, store.writes)
        worker.work()
        assertTrue(entries.items.isEmpty())
    }

    @Test
    fun `R-FLOW-06 the desktop safe's attachments are listed off the thread that draws`() {
        saved()
        var listed = false
        entries.attachments.list(login) { listed = true }
        assertFalse(listed)
        worker.work()
        assertTrue(listed)
    }

    @Test
    fun `R-FLOW-06 the desktop safe is searched off the thread that draws`() {
        saved()
        entries.query = "nothing like it"
        assertEquals(1, entries.visibleItems.size)
        worker.work()
        assertTrue(entries.visibleItems.isEmpty())
        entries.query = login.payload.title
        worker.work()
        assertEquals(1, entries.visibleItems.size)
    }

    @Test
    fun `R-FLOW-06 the last search of the desktop safe wins when an older one ends after it`() {
        saved()
        entries.query = "nothing like it"
        entries.query = login.payload.title
        worker.work(newestFirst = true)
        assertEquals(1, entries.visibleItems.size)
    }

    @Test
    fun `R-FLOW-07 the desktop editor is not told an entry was saved when the disk is full`() {
        store.failure = NoSpace
        var told = false
        entries.save(login) { told = true }
        worker.work()
        assertFalse(told)
    }

    @Test
    fun `R-FLOW-11 a desktop save that fails is said without the path in the exception`() {
        store.failure = NoSpace
        entries.save(login)
        worker.work()
        assertEquals("This entry couldn't be saved. Check that the disk has free space, then try again.", safe.outcome.failure)
    }

    @Test
    fun `R-FLOW-07 an entry of the desktop safe can be saved again when the first save failed`() {
        store.failure = NoSpace
        entries.save(login)
        worker.work()
        store.failure = null
        saved()
    }

    @Test
    fun `R-ATTACH-01 a file over the limit is refused by the desktop safe before it is opened`() {
        saved()
        // It is not there, so anything that opened it would say it can't be read.
        val large = object : File("/nowhere/film.mp4") {
            override fun length() = 6L * 1024 * 1024
        }
        entries.attachments.attach(login, large)
        worker.work()
        assertEquals("This file is larger than the 5\u00A0MB an attachment may be.", safe.outcome.failure)
    }

    @Test
    fun `R-ATTACH-01 a file at the limit is attached by the desktop safe`() {
        saved()
        val file = Files.createTempFile("scan", ".bin").toFile()
        try {
            file.writeBytes(ByteArray(5 * 1024 * 1024))
            entries.attachments.attach(login, file)
            worker.work()
            assertNull(safe.outcome.failure)
            assertEquals(1, blobs.files.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `R-DESKTOP-31 the desktop safe's list is the last one when two changes overlap`() {
        val main = HeldWorker()
        val safe = Fixtures.holder(worker = worker, main = main)
        fun finish() = repeat(3) {
            main.work(newestFirst = true)
            worker.work()
            main.work(newestFirst = true)
        }
        val (kept, deleted) = Fixtures.sampleItems()
        safe.unlocking.create(Fixtures.Passphrase)
        finish()
        safe.entries.save(deleted)
        finish()
        safe.entries.save(kept)
        main.work()
        safe.entries.delete(deleted.id)
        finish()
        assertEquals(listOf(kept.id), safe.entries.items.map { it.id })
        safe.close()
    }

    @Test
    fun `R-ATTACH-08 a picture too large to draw is attached to an entry of the desktop safe`() {
        saved()
        val file = Files.createTempFile("poster", ".jpg").toFile()
        try {
            file.writeBytes(Fixtures.hugePicture())
            entries.attachments.attach(login, file)
            worker.work()
            assertNull(safe.outcome.failure)
            assertEquals(1, blobs.files.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `R-ATTACH-08 a preview too large to draw is left out by the desktop safe`() =
        assertNull(imageBitmap(Fixtures.hugePicture()))

    @Test
    fun `R-DESKTOP-29 the desktop safe's list is whole again when it was narrowed before a lock`() {
        saved()
        entries.kind = ItemCategory.NOTE
        entries.query = "bank"
        safe.lock()
        safe.unlocking.unlock(Fixtures.Passphrase)
        worker.work()
        assertEquals(listOf(login.id), entries.visibleItems.map { it.id })
    }

    private companion object {
        const val NoSpace = "/home/example/.local/share/passmanager/vault.pmvault: No space left on device"
    }
}
