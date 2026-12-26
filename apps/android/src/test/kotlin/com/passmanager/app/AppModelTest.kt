package com.passmanager.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.settings.SettingsModel
import com.passmanager.tools.AutofillChoice
import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.CoroutineContext
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What the vault does when it is asked to go somewhere, and what it does when it is locked
 * while somebody is somewhere.
 *
 * The rules being proven are the ones that would otherwise be discovered by an owner: Back
 * leaving the application instead of the entry, an entry still on screen after the vault
 * locked, and a derivation that finishes after a lock and quietly opens the vault again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class AppModelTest {

    /** An immediate dispatcher: the derivation is done before the next line of the test. */
    private fun model() = AppModel(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined)

    private fun open(): AppModel {
        val model = model()
        model.create("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        model.save(
            VaultItem(
                id = ItemId.random(),
                createdAt = 1,
                updatedAt = 1,
                payload = ItemPayload.Login("GitHub", username = "ayse", password = SecretText.of("hunter2")),
            )
        )
        return model
    }

    @Test
    fun `a vault opens on the list and back means nothing there`() {
        val model = open()
        assertEquals(Route.Vault, model.route)
        assertFalse(model.canGoBack)
        assertFalse(model.back(), "back on the list must let the system leave the application")
    }

    @Test
    fun `an entry is somewhere to go back from`() {
        val model = open()
        val id = model.items.first().id.value

        model.open(Route.Entry(id))
        assertEquals(Route.Entry(id), model.route)
        assertTrue(model.canGoBack)

        model.open(Route.Editor(id))
        assertIs<Route.Editor>(model.route)

        assertTrue(model.back())
        assertEquals(Route.Entry(id), model.route, "back from the editor lands on the entry it edited")
        assertTrue(model.back())
        assertEquals(Route.Vault, model.route)
        assertFalse(model.canGoBack)
    }

    @Test
    fun `R-FLOW-12 an editor opened again is the one already open`() {
        val model = open()
        model.open(Route.Editor(null))
        model.open(Route.Entry(model.items.first().id.value))
        model.open(Route.Editor(null))

        assertTrue(model.back())
        assertIs<Route.Entry>(model.route)
        assertTrue(model.back())
        assertEquals(Route.Vault, model.route, "the same form was open twice")
    }

    private fun clipboard(): ClipboardManager =
        RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)

    private fun clipboardText(): String? = clipboard().primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun `R-CLIPBOARD-02 the Lock button takes a copied secret back off the clipboard`() {
        val model = open()
        model.clipboard.copy("hunter2", sensitive = true)
        assertEquals("hunter2", clipboardText())

        model.lockByOwner()

        assertEquals(AppModel.Phase.Locked, model.phase)
        assertEquals(null, clipboardText(), "the secret must not outlive the Lock button")
    }

    @Test
    fun `R-CLIPBOARD-02 the Lock button leaves what the owner copied since`() {
        val model = open()
        model.clipboard.copy("hunter2", sensitive = true)
        clipboard().setPrimaryClip(ClipData.newPlainText("another app", "a shopping list"))

        model.lockByOwner()

        assertEquals("a shopping list", clipboardText())
    }

    @Test
    fun `locking forgets where the owner was`() {
        val model = open()
        model.open(Route.Entry(model.items.first().id.value))
        model.open(Route.Editor(null))

        model.lock()
        assertEquals(AppModel.Phase.Locked, model.phase)
        assertEquals(Route.Vault, model.route, "a locked vault must not reopen on an entry")
        assertFalse(model.canGoBack)

        model.unlock("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        assertEquals(Route.Vault, model.route)
    }

    private fun AppModel.lockAndUnlock() {
        lock()
        assertEquals(Route.Vault, route, "nothing is open while it is locked")
        unlock("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, phase, failure)
    }

    @Test
    @Config(shadows = [AutofillChoice::class])
    fun `R-AUTOFILL-13 the unlock after one of the two pages leads back to the settings, once`() {
        val model = open()
        val pages = listOf<(SettingsModel) -> Unit>({ it.openAutofillPage {} }, { it.openChromePage {} })
        for (leaveForPage in pages) {
            model.open(Route.Settings)
            leaveForPage(model.settingsModel)

            model.lockAndUnlock()
            assertEquals(Route.Settings, model.route)
            model.lockAndUnlock()
            assertEquals(Route.Vault, model.route)
        }
    }

    @Test
    fun `R-AUTOFILL-13 back from the settings the unlock led to goes to the list`() {
        val model = open()
        model.open(Route.Settings)
        model.settingsModel.openChromePage {}
        model.lockAndUnlock()

        assertTrue(model.back())

        assertEquals(Route.Vault, model.route)
        assertFalse(model.canGoBack)
    }

    @Test
    fun `R-AUTOFILL-13 a page that did not open leads nowhere after the unlock`() {
        val model = open()
        model.open(Route.Settings)
        model.settingsModel.openChromePage { throw ActivityNotFoundException() }

        model.lockAndUnlock()

        assertEquals(Route.Vault, model.route)
    }

    @Test
    fun `R-AUTOFILL-13 who went on from the settings is not led back to them`() {
        val model = open()
        model.open(Route.Settings)
        model.settingsModel.openChromePage {}
        model.back()

        model.lockAndUnlock()

        assertEquals(Route.Vault, model.route)
    }

    @Test
    fun `R-AUTOFILL-13 a new vault opens on its list whatever was open in the one before`() {
        val model = open()
        model.open(Route.Settings)
        model.settingsModel.openChromePage {}
        model.lock()

        model.unlockModel.startOver()
        model.create("correct horse battery staple")

        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        assertEquals(Route.Vault, model.route)
    }

    @Test
    fun `a wrong passphrase says so once and leaves the vault shut`() {
        val model = open()
        model.lock()

        model.unlock("not the passphrase")
        assertEquals(AppModel.Phase.Locked, model.phase)
        assertEquals("That passphrase doesn't open this vault.", model.failure)
        assertTrue(model.items.isEmpty())
    }

    @Test
    fun `a vault locked while it was being opened stays shut`() {
        // The owner types the passphrase and immediately leaves the application, or taps Lock.
        // Argon2id is seconds long, so the work is still running when that happens; what comes
        // out of it must not become an open vault behind the lock screen.
        val model = model()
        model.create("correct horse battery staple")
        model.lock()

        val gate = CountDownLatch(1)
        // A dispatcher that holds the work until the test says so, which is what a second of
        // Argon2id looks like from here.
        val held = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                Thread {
                    gate.await()
                    block.run()
                }.start()
            }
        }
        val slow = AppModel(RuntimeEnvironment.getApplication(), held)
        slow.unlock("correct horse battery staple")
        slow.lock()
        gate.countDown()

        // Let the derivation finish and its result be applied.
        val deadline = System.nanoTime() + 20_000_000_000L
        while (slow.busy && System.nanoTime() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(AppModel.Phase.Locked, slow.phase, "the vault opened itself after being locked")
        assertTrue(slow.items.isEmpty())
    }

    @Test
    fun `one derivation at a time`() {
        val model = open()
        model.lock()
        // The second call is what a second tap, or the fingerprint arriving a moment after the
        // passphrase, would be. It must be ignored rather than start a second 64 MiB Argon2id.
        model.unlock("correct horse battery staple")
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        assertFalse(model.busy)
    }
}
