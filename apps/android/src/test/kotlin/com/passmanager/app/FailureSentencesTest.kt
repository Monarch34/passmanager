package com.passmanager.app

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.settings.SettingsScreen
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.components.LocalNotices
import com.passmanager.ui.components.rememberNotices
import com.passmanager.ui.theme.PassManagerTheme
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the owner reads when something fails, and where it stays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class FailureSentencesTest {

    @get:Rule
    val rule = createComposeRule()

    private val passphrase = "correct horse battery staple"
    private val application = RuntimeEnvironment.getApplication()
    private val vaultFile get() = File(application.filesDir, "vault.pmvault")
    private val copyFile get() = File(application.filesDir, "vault.pmvault.copy")

    private fun openVault(): AppModel {
        resetAppStorage(application)
        val model = AppModel(application, Dispatchers.Unconfined, createCost = Cheap)
        model.create(passphrase)
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        return model
    }

    private fun login(title: String) = VaultItem(
        id = ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        payload = ItemPayload.Login(title, username = "ayse", password = SecretText.of("hunter2")),
    )

    /** An entry, open on its page, that the filesystem has just refused to delete. */
    private fun refusedDelete(): AppModel {
        val model = openVault()
        model.save(login("GitHub"))
        val id = model.items.single().id
        model.open(Route.Entry(id.value))
        val files = application.filesDir
        files.setWritable(false)
        try {
            model.delete(id)
        } finally {
            files.setWritable(true)
        }
        assertNotNull(model.failure, "the refused delete said nothing")
        return model
    }

    @Test
    fun `R-FLOW-10 a failure goes when the owner goes back from the screen it was said on`() {
        val model = refusedDelete()

        assertTrue(model.back())

        assertEquals(Route.Vault, model.route)
        assertNull(model.failure, "the entry's failure followed the owner to the list")
    }

    @Test
    fun `R-FLOW-10 a failure goes when the owner opens another screen`() {
        val model = refusedDelete()

        model.open(Route.Settings)

        assertNull(model.failure, "the entry's failure followed the owner into Settings")
    }

    @Test
    fun `R-FLOW-10 the failure in Settings closes with its own button`() {
        val model = openVault()
        model.open(Route.Settings)
        model.settingsModel.changePassphrase("not the passphrase at all", "another passphrase, long enough") {}
        val said = assertNotNull(model.failure, "a wrong current passphrase said nothing")
        rule.setContent {
            CompositionLocalProvider(LocalNotices provides rememberNotices()) {
                PassManagerTheme { SettingsScreen(model.settingsModel, onBack = {}) }
            }
        }
        rule.onNodeWithText(said).assertExists()

        rule.onNodeWithContentDescription("Dismiss").performClick()
        rule.waitForIdle()

        assertNull(model.failure)
        rule.onNodeWithText(said).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-11 a backup that cannot be written there is said without the place's path`() {
        val model = openVault()
        model.settingsModel.export("the passphrase set on this export")
        assertNotNull(model.settingsModel.pendingExport, "the export was not made: ${model.failure}")
        val uri = Uri.parse("content://backups.example/passmanager.pmvault")
        shadowOf(application.contentResolver).registerOutputStream(uri, FullDisk)

        model.settingsModel.writeExport(uri) {}

        assertEquals("The backup couldn't be saved there. Choose another place.", model.failure)
        assertNull(model.settingsModel.pendingExport)
    }

    @Test
    fun `R-FLOW-11 a backup file that cannot be read is said in the app's words, not the provider's`() {
        val model = openVault()
        val uri = Uri.parse("content://backups.example/passmanager.pmvault")
        shadowOf(application.contentResolver).registerInputStream(uri, UnreadableFile)

        model.settingsModel.pickImport(uri)

        assertEquals("That file couldn't be read.", model.failure)
    }

    @Test
    fun `R-FLOW-11 a damaged vault is said without the parser's details`() {
        val model = openVault()
        model.lock()
        val whole = vaultFile.readBytes()
        vaultFile.writeBytes(whole.copyOf(whole.size / 2))
        copyFile.writeBytes(whole.copyOf(whole.size / 2))

        model.unlock(passphrase)

        assertEquals(AppModel.Phase.Locked, model.phase)
        assertEquals("This vault file is damaged, so it can't be opened.", model.failure)
    }

    @Test
    fun `R-VAULT-19 a damaged vault opens from its copy, is repaired, and the owner is told`() {
        val model = openVault()
        model.save(login("GitHub"))
        model.lock()
        val whole = vaultFile.readBytes()
        vaultFile.writeBytes(whole.copyOf(whole.size / 2))

        model.unlock(passphrase)

        assertEquals(AppModel.Phase.Unlocked, model.phase)
        assertEquals(listOf("GitHub"), model.items.map { it.payload.title })
        assertContentEquals(whole, vaultFile.readBytes())
        assertEquals("The vault's file was damaged, so its second copy was opened. Make a new backup to be safe.", model.failure)
    }

    @Test
    fun `R-AUTOFILL-13 a vault opened from its copy opens on its list whatever was open before`() {
        val model = openVault()
        model.save(login("GitHub"))
        model.open(Route.Settings)
        model.settingsModel.openChromePage {}
        model.lock()
        val whole = vaultFile.readBytes()
        vaultFile.writeBytes(whole.copyOf(whole.size / 2))

        model.unlock(passphrase)

        assertEquals(AppModel.Phase.Unlocked, model.phase)
        assertEquals(Route.Vault, model.route)
    }

    @Test
    fun `R-VAULT-20 starting over leaves neither file of the vault`() {
        val model = openVault()
        model.lock()

        model.unlockModel.startOver()

        assertFalse(vaultFile.exists() || copyFile.exists())
        assertEquals(AppModel.Phase.Empty, model.phase)
    }

    @Test
    fun `R-VAULT-15 a passphrase change onto an older copy locks the phone and says why`() {
        val model = openVault()
        val oldCopy = vaultFile.readBytes()
        model.save(login("GitHub"))
        vaultFile.writeBytes(oldCopy)
        model.open(Route.Settings)

        var changed = false
        model.settingsModel.changePassphrase(passphrase, "another passphrase, long enough") { changed = true }

        assertEquals(AppModel.Phase.Locked, model.phase, "the app stayed open on a session that had locked itself")
        assertEquals(
            "The vault on this phone was replaced by an older copy of itself. Nothing was written. Unlock it again.",
            model.failure,
        )
        assertFalse(changed)
        assertContentEquals(oldCopy, vaultFile.readBytes())
        assertFalse(model.canGoBack)
    }

    private companion object {
        val Cheap = Argon2Parameters(memoryKib = 8192, iterations = 1, parallelism = 1)

        /** A place that takes nothing, and says where it is in the saying. */
        val FullDisk = object : OutputStream() {
            override fun write(b: Int): Unit =
                throw IOException("/storage/emulated/0/Download/passmanager.pmvault: write failed: ENOSPC")
        }

        /** A file whose provider fails part of the way, and says where it is in the failing. */
        val UnreadableFile = object : InputStream() {
            override fun read(): Int =
                throw IOException("/storage/emulated/0/Download/passmanager.pmvault: read failed: EIO")
        }
    }
}
