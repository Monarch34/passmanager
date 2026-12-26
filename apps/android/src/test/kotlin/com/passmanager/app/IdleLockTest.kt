package com.passmanager.app

import android.Manifest
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.autofill.AutofillId
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.passmanager.autofill.LoginForm
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.LockSetting
import com.passmanager.data.vaultFiles
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.items.attachments.AttachmentDraft
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** R-FLOW-44: an open vault that nobody uses locks by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdleLockTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication()

    init {
        // Granted at install on a phone; Robolectric grants nothing by itself.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        resetAppStorage(application)
    }

    private var slept = 0L

    private lateinit var controller: ActivityController<MainActivity>
    private val activity: MainActivity get() = controller.get()

    private inline fun <reified M : ViewModel> put(into: FragmentActivity, crossinline make: () -> M): M =
        ViewModelProvider(into, viewModelFactory { initializer { make() } })[M::class.java]

    /** The application with a new vault open. */
    private fun open(worker: CoroutineDispatcher = Dispatchers.Unconfined): AppModel {
        controller = Robolectric.buildActivity(MainActivity::class.java)
        val model = put(activity) { AppModel(application, worker, createCost = FloorCost, clockMillis = { SystemClock.elapsedRealtime() + slept }) }
        controller.setup()
        model.create(Passphrase)
        (worker as? HeldWorker)?.runAll()
        rule.waitForIdle()
        assertEquals(AppModel.Phase.Unlocked, model.phase, model.failure)
        return model
    }

    private fun note() =
        VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, ItemPayload.Note("Wi-Fi", notes = SecretText.of("on the fridge")))

    private fun wait(time: Duration) = shadowOf(Looper.getMainLooper()).idleFor(time)

    private fun assertOpen(model: AppModel, why: String? = null) = assertEquals(AppModel.Phase.Unlocked, model.phase, why)

    private fun assertLocked(model: AppModel, why: String? = null) = assertEquals(AppModel.Phase.Locked, model.phase, why)

    /** Four minutes went by without use, and four more do after [use]. */
    private fun assertUse(model: AppModel, name: String, use: () -> Unit) {
        use()
        wait(Duration.ofMinutes(4))
        assertOpen(model, name)
    }

    @Test
    fun `R-FLOW-44 the vault locks after five minutes without use`() {
        val model = open()
        wait(Duration.ofMinutes(5).minusSeconds(2))
        assertOpen(model)
        wait(Duration.ofSeconds(3))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 a touch and a key are use`() {
        val model = open()
        wait(Duration.ofMinutes(4))
        assertUse(model, "a touch") {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
                MotionEvent.obtain(now, now, action, 1f, 1f, 0).also(activity::dispatchTouchEvent).recycle()
            }
        }
        assertUse(model, "a key") { activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)) }
        wait(Duration.ofMinutes(2))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 a touch is told to the pairing too`() {
        val model = open()
        val unanswered = model.pairing.javaClass.getDeclaredField("unanswered").apply { isAccessible = true }
        unanswered.setBoolean(model.pairing, true)
        activity.onUserInteraction()
        assertFalse(unanswered.getBoolean(model.pairing))
    }

    /** What an on-screen keyboard writes comes without a touch or a key. */
    private fun assertTypingIsUse(model: AppModel, field: String) {
        rule.waitForIdle()
        wait(Duration.ofMinutes(4))
        assertUse(model, field) {
            rule.onNode(textFieldNamed(field)).performTextInput("a")
            rule.waitForIdle()
        }
    }

    @Test
    fun `R-FLOW-44 typing a search is use`() {
        val model = open()
        model.save(note())
        assertTypingIsUse(model, "Search the vault")
    }

    @Test
    fun `R-FLOW-44 typing into a form is use`() {
        val model = open()
        model.open(Route.Editor(null))
        assertTypingIsUse(model, "Username")
    }

    @Test
    fun `R-FLOW-44 writing a note is use`() {
        val model = open()
        model.open(Route.Editor(null, ItemCategory.NOTE))
        assertTypingIsUse(model, "Note")
    }

    private fun composed(view: View): View? = when {
        view is ComposeView -> view.getChildAt(0)
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composed(view.getChildAt(it)) }
        else -> null
    }

    private fun announce(type: Int) {
        val content = assertNotNull(composed(activity.window.decorView))
        // Deprecated for `AccessibilityEvent(type)`, which Android 11 brought.
        @Suppress("DEPRECATION")
        content.parent.requestSendAccessibilityEvent(content, AccessibilityEvent.obtain(type))
    }

    @Test
    fun `R-FLOW-44 a screen reader's step is use, and a screen that changes by itself is not`() {
        shadowOf(application.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        val model = open()
        wait(Duration.ofMinutes(4))
        assertUse(model, "focus") { announce(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) }
        assertUse(model, "a line") { announce(AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY) }
        assertUse(model, "tap") { announce(AccessibilityEvent.TYPE_VIEW_CLICKED) }
        announce(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        wait(Duration.ofMinutes(2))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 the time is chosen in Settings and kept, and never means never`() {
        val model = open()
        model.open(Route.Settings)
        rule.waitForIdle()
        fun choose(from: String, to: String) {
            rule.onNode(buttonNamed("Lock when not in use")).performScrollTo().performClick()
            rule.mainClock.advanceTimeBy(800)
            rule.onNode(hasText(from) and isSelectable()).assertIsSelected()
            rule.onNode(hasText(to) and isSelectable()).performClick()
            rule.waitForIdle()
        }
        choose("After 5 minutes", "Never")
        assertEquals(LockSetting.Never, LockSetting(application).minutes)
        wait(Duration.ofHours(3))
        assertOpen(model)

        model.idle.used()
        choose("Never", "After 1 minute")
        wait(Duration.ofSeconds(55))
        assertOpen(model)
        wait(Duration.ofSeconds(6))
        assertLocked(model)
        assertEquals(1, LockSetting(application).minutes)
    }

    /** [begin] makes the owner wait and [end] is what they waited for. */
    private fun assertHeldOff(model: AppModel, begin: () -> Unit, end: () -> Unit) {
        begin()
        wait(Duration.ofMinutes(20))
        assertOpen(model)
        end()
        wait(Duration.ofMinutes(4))
        assertOpen(model)
        wait(Duration.ofMinutes(2))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 it waits for the file picker, and then for the whole time again`() {
        val model = open()
        assertHeldOff(model, model.itemsModel::pickerOpened, model.itemsModel::pickerClosed)
    }

    @Test
    fun `R-FLOW-44 it waits for a backup`() {
        val worker = HeldWorker()
        val model = open(worker)
        assertHeldOff(model, { model.settingsModel.export(Passphrase) }, worker::runAll)
    }

    @Test
    fun `R-FLOW-44 it waits for a file that a cloud is slow to give`() {
        val worker = HeldWorker()
        val model = open(worker)
        assertHeldOff(model, { model.itemsModel.readPicked(Uri.parse("content://slow/file"), AttachmentDraft()) }, worker::runAll)
    }

    @Test
    fun `R-FLOW-44 it does not wait for ever`() {
        val model = open(HeldWorker())
        model.itemsModel.readPicked(Uri.parse("content://never/file"), AttachmentDraft())
        wait(Duration.ofMinutes(31))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 a file given up on is not waited for`() {
        val worker = HeldWorker()
        val model = open(worker)
        val draft = AttachmentDraft()
        model.itemsModel.readPicked(Uri.parse("content://never/file"), draft)
        draft.close()
        wait(Duration.ofMinutes(6))
        assertLocked(model, "an attachment")

        model.unlock(Passphrase)
        worker.runNewest()
        worker.runNewest()
        assertOpen(model)
        model.settingsModel.pickImport(Uri.parse("content://never/backup"))
        model.settingsModel.discardImport()
        wait(Duration.ofMinutes(6))
        assertLocked(model, "a backup")
    }

    /** The time a phone sleeps through: its clock goes on, and nothing that waits runs. */
    private fun sleep(time: Duration) {
        slept += time.toMillis()
    }

    @Test
    fun `R-FLOW-44 a phone that slept past the time is not in use again at the first touch`() {
        val model = open()
        sleep(Duration.ofMinutes(6))
        activity.onUserInteraction()
        wait(Duration.ofSeconds(1))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 whoever comes back from the picker too late finds the lock screen, which asks for the fingerprint`() {
        val model = open()
        File(application.filesDir, "biometric.bin").writeBytes(ByteArray(60))
        model.itemsModel.pickerOpened()
        controller.pause().stop()
        sleep(Duration.ofHours(5))
        controller.start()
        assertLocked(model)
        model.itemsModel.pickerClosed()
        controller.resume()
        rule.waitForIdle()
        assertNotNull(model.failure)
    }

    @Test
    fun `R-FLOW-17 the fingerprint is not asked for over a sentence that has to be read`() {
        val model = open()
        File(application.filesDir, "biometric.bin").writeBytes(ByteArray(60))
        model.itemsModel.pickerOpened()
        controller.pause().stop()
        sleep(Duration.ofHours(5))
        controller.start()
        model.itemsModel.pickerClosed()
        model.settingsModel.writeExport(Uri.parse("content://picked/backup")) {}
        controller.resume()
        rule.waitForIdle()
        assertEquals("The vault locked before the backup was saved. Make the backup again.", model.failure)
    }

    /** What the last session waited for is still out, and does not hold off the lock of the next. */
    private fun assertFreshAfterLock(model: AppModel, worker: HeldWorker) {
        model.lock()
        model.unlock(Passphrase)
        worker.runNewest()
        worker.runNewest()
        assertOpen(model)
        assertFalse(model.awaitingPicker)
        wait(Duration.ofMinutes(6))
        assertLocked(model)
    }

    @Test
    fun `R-FLOW-44 a file that never came holds off only the session it was asked in`() {
        val worker = HeldWorker()
        val model = open(worker)
        model.itemsModel.readPicked(Uri.parse("content://never/file"), AttachmentDraft())
        assertFreshAfterLock(model, worker)
    }

    @Test
    fun `R-FLOW-44 a picker that never answered holds off only the session it was opened in`() {
        val worker = HeldWorker()
        val model = open(worker)
        model.itemsModel.pickerOpened()
        assertFreshAfterLock(model, worker)
    }

    @Test
    fun `R-FLOW-44 the fingerprint is asked for only once somebody is there`() {
        val model = open()
        // Robolectric has no Keystore, so asking is seen by its failure.
        File(application.filesDir, "biometric.bin").writeBytes(ByteArray(60))
        wait(Duration.ofMinutes(6))
        rule.waitForIdle()
        assertLocked(model)
        rule.onNode(buttonNamed("Unlock with biometrics")).assertExists()
        assertNull(model.failure)

        controller.pause().stop().start().resume()
        rule.waitForIdle()
        assertNotNull(model.failure)
    }

    /** The vault file is the one from before the last change, and the owner is asked about it. */
    private fun openOlder(): AppModel {
        val model = open()
        val file = File(application.filesDir, "vault.pmvault")
        val old = file.readBytes()
        model.save(note())
        model.lock()
        file.writeBytes(old)
        model.unlock(Passphrase)
        assertNotNull(model.unlockModel.olderCopy)
        return model
    }

    @Test
    fun `R-FLOW-44 an older copy that nobody answers for is let go of`() {
        val model = openOlder()
        wait(Duration.ofMinutes(6))
        assertNull(model.unlockModel.olderCopy)
    }

    @Test
    fun `R-FLOW-44 once an older copy is refused there is nothing left to lock`() {
        val model = openOlder()
        model.unlockModel.keepOlderCopyLocked()
        model.unlockModel.biometricFailed("said on the lock screen")
        wait(Duration.ofMinutes(6))
        assertEquals("said on the lock screen", model.failure)
    }

    @Test
    fun `R-FLOW-44 the autofill screen goes away`() {
        open().lock()
        assertTrue(vaultFiles(application).exists())
        val form = LoginForm("example.com", View(application).autofillId, emptyList<AutofillId>(), LoginForm.Kind.SignIn)
        val controller = Robolectric.buildActivity(AutofillActivity::class.java)
        val model = put(controller.get()) { AutofillViewModel(application, form, Dispatchers.Unconfined) }
        controller.setup()
        model.unlockModel.unlock(Passphrase)
        rule.waitForIdle()
        assertEquals(AutofillViewModel.Phase.Open, model.phase)

        wait(Duration.ofMinutes(4))
        controller.get().onUserInteraction()
        wait(Duration.ofMinutes(4))
        assertFalse(controller.get().isFinishing)
        wait(Duration.ofMinutes(2))

        assertTrue(controller.get().isFinishing)
        assertNull(model.sessions.session)
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        val FloorCost = Argon2Parameters(VaultDescriptor.MinMemoryKib, 1, 1)
    }
}
