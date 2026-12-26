package com.passmanager.app

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone and a vault file replaced by an older copy of itself (ADR-0014). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class OlderCopyTest {

    private val passphrase = "correct horse battery staple"
    private val application = RuntimeEnvironment.getApplication()
    private val vaultFile get() = File(application.filesDir, "vault.pmvault")

    private fun model() = AppModel(application, Dispatchers.Unconfined)

    private fun login(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        payload = ItemPayload.Login(title, username = "ayse", password = SecretText.of("hunter2")),
    )

    /**
     * A vault saved to twice, locked, and its file put back to the copy from before both saves.
     * [leave] is what the owner does last before the lock.
     */
    private fun rolledBack(leave: AppModel.() -> Unit = {}): Pair<AppModel, ByteArray> {
        val model = model()
        model.create(passphrase)
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        val oldCopy = vaultFile.readBytes()
        model.save(login("GitHub"))
        model.save(login("Bank"))
        model.leave()
        model.lock()
        vaultFile.writeBytes(oldCopy)
        return model to oldCopy
    }

    @Test
    fun `R-VAULT-14 an older copy is asked about on the lock screen and nothing is written`() {
        val (model, oldCopy) = rolledBack()

        model.unlock(passphrase)

        val older = assertNotNull(model.unlockModel.olderCopy)
        assertEquals(1, older.generation)
        assertEquals(3, older.remembered)
        assertEquals(AppModel.Phase.Locked, model.phase)
        assertContentEquals(oldCopy, vaultFile.readBytes())

        model.unlockModel.keepOlderCopyLocked()
        assertNull(model.unlockModel.olderCopy)
        assertEquals(AppModel.Phase.Locked, model.phase)
        assertContentEquals(oldCopy, vaultFile.readBytes())
    }

    @Test
    fun `R-VAULT-14 the owner can open the older copy, and it is the newest after`() {
        val (model, _) = rolledBack()
        model.unlock(passphrase)
        assertNotNull(model.unlockModel.olderCopy)

        model.unlockModel.openOlderCopy()

        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        assertEquals(emptyList(), model.items)
        model.lock()
        model.unlock(passphrase)
        assertNull(model.unlockModel.olderCopy)
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
    }

    @Test
    fun `R-AUTOFILL-13 an older copy opens on its list whatever was open before`() {
        val (model, _) = rolledBack {
            open(Route.Settings)
            settingsModel.openChromePage {}
        }
        model.unlock(passphrase)

        model.unlockModel.openOlderCopy()

        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        assertEquals(Route.Vault, model.route)
    }

    @Test
    fun `R-FLOW-06 the older copy is opened off the drawing thread`() {
        rolledBack()
        val worker = HeldWorker()
        val model = AppModel(application, worker)
        model.unlock(passphrase)
        worker.runAll()
        assertNotNull(model.unlockModel.olderCopy)

        model.unlockModel.openOlderCopy()

        assertTrue(model.unlockModel.busy)
        assertEquals(AppModel.Phase.Locked, model.phase)
        worker.runAll()
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
    }

    @Test
    fun `R-VAULT-14 leaving the app while asked leaves the older copy locked`() {
        val (model, oldCopy) = rolledBack()
        model.unlock(passphrase)
        assertNotNull(model.unlockModel.olderCopy)

        model.lock()

        assertNull(model.unlockModel.olderCopy)
        assertContentEquals(oldCopy, vaultFile.readBytes())
    }

    @Test
    fun `R-VAULT-15 a save onto an older copy locks the phone and writes nothing`() {
        val model = model()
        model.create(passphrase)
        val oldCopy = vaultFile.readBytes()
        model.save(login("GitHub"))
        vaultFile.writeBytes(oldCopy)

        model.save(login("Bank"))

        assertEquals(AppModel.Phase.Locked, model.phase)
        assertEquals(
            "The vault on this phone was replaced by an older copy of itself. Nothing was written. Unlock it again.",
            model.failure,
        )
        assertContentEquals(oldCopy, vaultFile.readBytes())
    }

    @Test
    fun `R-VAULT-14 the phone's record lives where no backup reaches`() {
        model().create(passphrase)
        val records = File(application.noBackupFilesDir, "freshness").listFiles().orEmpty()
        assertEquals(1, records.size)
        assertEquals("1", records.single().readText())
    }
}
