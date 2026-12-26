package com.passmanager.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.service.autofill.Dataset
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.passmanager.autofill.Filling
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.Typed
import com.passmanager.autofill.withPassword
import com.passmanager.crypto.Secret
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AndroidBlobFileStore
import com.passmanager.data.AndroidFreshnessRecord
import com.passmanager.data.vaultFiles
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.vault.UnlockResult
import com.passmanager.vault.VaultSession
import com.passmanager.vault.VaultSessionHolder
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboIntentSender
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** From a tap on the row to a filled form, or to nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutofillActivityTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication()
    private val vaultFile get() = File(application.filesDir, "vault.pmvault")
    private val worker = HeldWorker()

    private val username = View(application).autofillId
    private val password = View(application).autofillId
    private val again = View(application).autofillId
    private val signIn = LoginForm("example.com", username, listOf(password), LoginForm.Kind.SignIn)
    private val signUp = signUpTaking(null)

    init {
        // Granted at install on a phone; Robolectric grants nothing by itself.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    /** A form that asks for a new password twice, in boxes that take [limit] characters. */
    private fun signUpTaking(limit: Int?): LoginForm =
        LoginForm("example.com", username, listOf(password, again), LoginForm.Kind.SignUp, limit)

    private fun login(
        title: String,
        address: String = "https://example.com",
        username: String = "ayse",
        password: String = "hunter2",
    ) = VaultItem(
        ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        ItemPayload.Login(title, username = username, address = address, password = SecretText.of(password)),
    )

    /** Sessions on the phone's vault beside the activity's own, as the application has them. */
    private fun holder() = VaultSessionHolder(
        vaultFiles(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )

    /** A new vault on the phone, locked again once [fill] is done with it. */
    private fun vault(fill: VaultSession.() -> Unit) {
        resetAppStorage(application)
        val holder = holder()
        holder.open(Secret.ofUtf8(Passphrase).use { holder.create(it, FloorCost) }, holder.ticket())
        assertNotNull(holder.session).fill()
        holder.lock()
    }

    private fun vault(vararg saved: VaultItem) = vault { save { saved.toList() } }

    /** The logins in the vault's file, read by a session of the test's own. */
    private fun loginsOnDisk(): List<ItemPayload.Login> {
        val opened = Secret.ofUtf8(Passphrase).use { holder().unlock(it) }
        return assertIs<UnlockResult.Unlocked>(opened).session.items.map { it.payload as ItemPayload.Login }
    }

    private fun credentialsOnDisk(): List<Pair<String, String>> =
        loginsOnDisk().map { it.username to it.password.reveal { text -> text } }

    /** The application, open beside the browser on the same vault. */
    private fun inTheApplication(change: VaultSession.() -> Unit) {
        val opened = Secret.ofUtf8(Passphrase).use { holder().unlock(it) }
        assertIs<UnlockResult.Unlocked>(opened).session.run {
            change()
            lock()
        }
    }

    /** The intent the row of [form] carries. */
    private fun rowIntent(form: LoginForm): Intent {
        val row = ReflectionHelpers.callInstanceMethod<List<Dataset>>(lockedRow(application, form), "getDatasets").single()
        val sender = ReflectionHelpers.callInstanceMethod<Any>(row, "getAuthentication") as RoboIntentSender
        return Intent(shadowOf(sender.pendingIntent).savedIntent)
    }

    /** The row was tapped. */
    private fun tapped(form: LoginForm = signIn): ActivityController<AutofillActivity> {
        val controller = Robolectric.buildActivity(AutofillActivity::class.java, rowIntent(form))
        // Already in the activity's store, so it finds this one: the test says when the work is done.
        val factory = viewModelFactory { initializer { AutofillViewModel(application, form, worker) } }
        ViewModelProvider(controller.get(), factory)[AutofillViewModel::class.java]
        return controller.setup()
    }

    /** The intent Android opens once the owner has agreed to save [typed]. */
    private fun saveIntent(typed: Typed): Intent =
        Intent(application, AutofillActivity::class.java).putExtra(AutofillActivity.ExtraToken, PendingSave.hold(typed))

    /** The owner has agreed to save [typed]. */
    private fun agreed(typed: Typed): ActivityController<AutofillActivity> {
        val intent = saveIntent(typed)
        val token = intent.getStringExtra(AutofillActivity.ExtraToken)
        val controller = Robolectric.buildActivity(AutofillActivity::class.java, intent)
        // As in [tapped].
        val factory = viewModelFactory { initializer { AutofillViewModel(application, null, worker, token) } }
        ViewModelProvider(controller.get(), factory)[AutofillViewModel::class.java]
        return controller.setup()
    }

    private fun typed(username: String = "ayse", password: String = "plum-orbit-candle", old: String = "") =
        Typed("example.com", username, SecretText.of(password), SecretText.of(old))

    /** Up to the first screen after the unlock, if there is one. */
    private fun saving(what: Typed = typed()): ActivityController<AutofillActivity> = agreed(what).also { unlock() }

    /** Presses [button] of a question or a form that has just come up, once it answers. */
    private fun answer(button: String) {
        rule.mainClock.advanceTimeBy(800)
        tap(button)
        settle()
    }

    private fun assertSaved(screen: ActivityController<AutofillActivity>, said: String = "Saved in PassManager.") {
        assertTrue(screen.get().isFinishing, "still there")
        assertNull(screen.sessions().session)
        assertEquals(said, ShadowToast.getTextOfLatestToast())
    }

    private fun ActivityController<AutofillActivity>.model(): AutofillViewModel =
        ViewModelProvider(get())[AutofillViewModel::class.java]

    private fun ActivityController<AutofillActivity>.sessions(): VaultSessionHolder = model().sessions

    private fun settle() {
        worker.runAll()
        rule.waitForIdle()
    }

    private fun unlock() {
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().performTextReplacement(Passphrase)
        rule.onNode(buttonNamed("Unlock")).performScrollTo().performClick()
        settle()
    }

    private fun tap(button: String) {
        rule.onNode(buttonNamed(button)).performClick()
        rule.waitForIdle()
    }

    private fun unlocked(form: LoginForm = signIn): ActivityController<AutofillActivity> = tapped(form).also { unlock() }

    private fun type(field: String, text: String) {
        rule.onNode(textFieldNamed(field)).performScrollTo().performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun shown(field: String): String =
        rule.onNode(textFieldNamed(field)).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    /** Until a screen takes taps again after a question over it. */
    private fun rest() = rule.mainClock.advanceTimeBy(800)

    /** From the list, which has the button under everything else. */
    private fun newAccount() {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(buttonNamed("New login"))
        tap("New login")
        settle()
    }

    /** Presses the button of a new account, once it answers. */
    private fun saveAndFill() {
        rule.mainClock.advanceTimeBy(800)
        tap("Save and fill")
    }

    /** A new account with the username of a saved login, GitHub, up to the question that raises. */
    private fun sameAccount(saved: String = "ayse", typed: String = saved): ActivityController<AutofillActivity> {
        vault(login("GitHub", username = saved))
        val screen = unlocked(signUp)
        newAccount()
        type("Username", typed)
        type("Password", "plum-orbit-candle")
        saveAndFill()
        settle()
        return screen
    }

    /** Runs [block] as on a full disk: nothing can be created in the vault's directory. */
    private fun withoutRoom(block: () -> Unit) {
        application.filesDir.setWritable(false)
        try {
            block()
        } finally {
            application.filesDir.setWritable(true)
        }
    }

    /** The question [title] has had its yes, and nothing on it can look as if that was taken back. */
    private fun assertAtWork(screen: ActivityController<AutofillActivity>, title: String) {
        screen.get().onBackPressedDispatcher.onBackPressed()
        rule.waitForIdle()

        rule.onNode(hasText(title)).assertIsDisplayed()
        rule.onNode(buttonNamed("Saving…")).assertIsNotEnabled()
        rule.onNode(buttonNamed("Cancel")).assertIsNotEnabled()
        assertFalse(screen.get().isFinishing)
    }

    /** A new account that the filesystem has just refused to save. */
    private fun refusedAccount(): ActivityController<AutofillActivity> {
        vault()
        val screen = unlocked(signUp)
        type("Username", "ayse")
        withoutRoom {
            saveAndFill()
            settle()
        }
        return screen
    }

    /** What Android is handed for each field. */
    private fun Dataset.values(): Map<AutofillId, String> {
        val ids = ReflectionHelpers.callInstanceMethod<List<AutofillId>>(this, "getFieldIds")
        val values = ReflectionHelpers.callInstanceMethod<List<AutofillValue>>(this, "getFieldValues")
        return ids.zip(values.map { it.textValue.toString() }).toMap()
    }

    private fun ActivityController<AutofillActivity>.result(): Intent? = shadowOf(get()).resultIntent

    private fun ActivityController<AutofillActivity>.filled(): Map<AutofillId, String>? =
        result()?.getParcelableExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, Dataset::class.java)?.values()

    private fun assertLeft(screen: ActivityController<AutofillActivity>) {
        assertTrue(screen.get().isFinishing, "still there")
        assertEquals(Activity.RESULT_CANCELED, shadowOf(screen.get()).resultCode)
        assertNull(screen.result())
    }

    @Test
    fun `R-AUTOFILL-02 the vault is locked when the row is tapped`() {
        vault(login("GitHub"))

        val screen = tapped()

        assertNull(screen.sessions().session)
        rule.onNode(buttonNamed("Unlock")).assertExists()
        rule.onNode(hasText("GitHub")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-08 the lock screen offers no way to delete the vault`() {
        vault(login("GitHub"))

        tapped()

        rule.onNode(buttonNamed("Unlock")).assertExists()
        rule.onNode(buttonNamed("Forgot your passphrase?")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-08 the lock screen offers no way to delete the vault when a password is to be saved`() {
        vault(login("GitHub"))

        agreed(typed())

        rule.onNode(buttonNamed("Unlock")).assertExists()
        rule.onNode(buttonNamed("Forgot your passphrase?")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-03 a tapped login of the page's site fills the form's own fields`() {
        vault(login("GitHub"))
        val screen = unlocked()

        tap("GitHub")
        settle()
        // What Android does next must not take the result back.
        screen.pause().stop()

        assertEquals(Activity.RESULT_OK, shadowOf(screen.get()).resultCode)
        assertEquals(mapOf(username to "ayse", password to "hunter2"), screen.filled())
    }

    @Test
    fun `R-AUTOFILL-02 the result is marked for one use`() {
        vault(login("GitHub"))
        val screen = unlocked()

        tap("GitHub")
        settle()

        val ephemeral = AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET
        assertEquals(true, screen.result()?.getBooleanExtra(ephemeral, false))
    }

    @Test
    fun `R-AUTOFILL-08 the vault is locked after a fill`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        tap("GitHub")
        settle()

        assertTrue(session.isLocked)
        assertNull(screen.sessions().session)
        assertTrue(screen.get().isFinishing)
    }

    @Test
    fun `R-AUTOFILL-08 leaving the screen fills nothing`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        screen.pause().stop()

        assertTrue(session.isLocked)
        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-08 a login read after the screen was left fills nothing`() {
        vault(login("GitHub"))
        val screen = unlocked()

        tap("GitHub")
        screen.pause().stop()
        settle()

        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-08 the screen going off locks the vault before the activity stops`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        shadowOf(application.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        screen.pause()

        assertTrue(session.isLocked)
        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-08 a pause with the screen on leaves the vault open`() {
        vault(login("GitHub"))
        val screen = unlocked()

        screen.pause()

        assertNotNull(screen.sessions().session)
        assertFalse(screen.get().isFinishing)
    }

    @Test
    fun `R-AUTOFILL-08 Back locks the vault before the activity stops`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        // Where the platform's own Back ends, once Android has agreed to it.
        screen.get().finishAfterTransition()
        rule.waitForIdle()

        assertTrue(session.isLocked)
        assertLeft(screen)
        // The lock screen would ask for a finger once more on its way out.
        rule.onNode(buttonNamed("Unlock")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-08 Close locks the vault before the activity stops`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        tap("Close")

        assertTrue(session.isLocked)
        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-08 Close leaves the lock screen with nothing filled`() {
        vault(login("GitHub"))
        val screen = tapped()

        tap("Close")

        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-08 Close leaves while the vault is being opened, which stays locked`() {
        vault(login("GitHub"))
        val screen = tapped()
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().performTextReplacement(Passphrase)
        rule.onNode(buttonNamed("Unlock")).performScrollTo().performClick()
        rule.onNode(buttonNamed("Unlocking…")).assertExists()

        tap("Close")
        settle()

        assertLeft(screen)
        assertNull(screen.sessions().session)
    }

    @Test
    fun `R-AUTOFILL-08 the window keeps its last picture when the screen closes`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val observer = screen.get().window.decorView.viewTreeObserver
        assertFalse(observer.dispatchOnPreDraw(), "the open screen is not drawn either")

        screen.get().finish()

        // True refuses the draw, and what was drawn last goes on being shown.
        assertTrue(observer.dispatchOnPreDraw(), "the locked screen, which is empty, is drawn")
    }

    @Test
    fun `R-AUTOFILL-08 a theme change leaves the vault open and the form can still be filled`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)

        screen.recreate()

        assertFalse(session.isLocked)
        tap("GitHub")
        settle()
        assertEquals(mapOf(username to "ayse", password to "hunter2"), screen.filled())
    }

    @Test
    fun `R-AUTOFILL-08 a vault replaced meanwhile fills nothing`() {
        vault(login("GitHub"))
        val screen = unlocked()
        val session = assertNotNull(screen.sessions().session)
        vault(login("Somebody else's"))

        tap("GitHub")
        settle()

        assertTrue(session.isLocked)
        assertLeft(screen)
        assertEquals(VaultReplacedSaid, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `R-AUTOFILL-08 the screen closes when the vault is gone`() {
        vault(login("GitHub"))
        val screen = tapped()
        resetAppStorage(application)

        unlock()

        assertLeft(screen)
    }

    /** Opened by [intent] alone, up to the point where a usable one would draw. */
    private fun openedBy(intent: Intent) = Robolectric.buildActivity(AutofillActivity::class.java, intent).create()

    @Test
    fun `R-AUTOFILL-08 an intent without a host opens nothing`() {
        vault(login("GitHub"))
        assertLeft(openedBy(rowIntent(signIn).apply { removeExtra(AutofillActivity.ExtraHost) }))
    }

    @Test
    fun `R-AUTOFILL-08 an intent of an unknown kind opens nothing`() {
        vault(login("GitHub"))
        assertLeft(openedBy(rowIntent(signIn).putExtra(AutofillActivity.ExtraKind, "Other")))
    }

    @Test
    fun `R-AUTOFILL-08 an intent without a field opens nothing`() {
        vault(login("GitHub"))
        val intent = rowIntent(signIn)
        intent.removeExtra(AutofillActivity.ExtraUsername)
        intent.removeExtra(AutofillActivity.ExtraPasswords)
        assertLeft(openedBy(intent))
    }

    @Test
    fun `R-AUTOFILL-15 the screen is told how much the page's boxes take`() {
        vault()
        val told = listOf(12, null).map { openedBy(rowIntent(signUpTaking(it))).model().fillModel?.form?.limit }
        assertEquals(listOf(12, null), told)
    }

    /** Looks for [title] among all logins and taps it. */
    private fun chooseBySearch(title: String) {
        rule.onNode(textFieldNamed("Search all logins")).performTextReplacement(title)
        settle()
        tap(title)
    }

    @Test
    fun `R-AUTOFILL-04 both addresses are shown before another site's login is filled`() {
        vault(login("Bank", "https://www.bank.example/login"))
        val screen = unlocked()

        chooseBySearch("Bank")
        settle()

        rule.onNode(hasText("Fill on a different site?")).assertIsDisplayed()
        rule.onNode(
            hasText("This entry is for www.bank.example. The page is example.com. Only continue if you trust the page."),
        ).assertIsDisplayed()
        assertNull(screen.result())
        rule.mainClock.advanceTimeBy(800)
        tap("Fill anyway")
        settle()
        assertEquals(mapOf(username to "ayse", password to "hunter2"), screen.filled())
    }

    @Test
    fun `R-AUTOFILL-04 the second tap of a double tap does not answer the question it raised`() {
        vault(login("Bank", "https://bank.example"))
        val screen = unlocked()
        chooseBySearch("Bank")

        tap("Fill anyway")
        settle()

        assertNull(screen.result())
        rule.onNode(hasText("Fill on a different site?")).assertIsDisplayed()
    }

    /** The question about "Bank", another site's login, over a list that holds "Bank card", the page's own. */
    private fun askedAboveOwnLogin(): ActivityController<AutofillActivity> {
        vault(login("Bank", "https://bank.example", username = "mehmet"), login("Bank card"))
        return unlocked().also { chooseBySearch("Bank") }
    }

    @Test
    fun `R-AUTOFILL-04 the second tap of a double tap on Cancel fills nothing and a later one fills`() {
        val screen = askedAboveOwnLogin()

        tap("Cancel")
        tap("Bank card")
        settle()

        assertNull(screen.result())
        // It does not look dead meanwhile.
        rule.onNode(buttonNamed("Bank card")).assertIsEnabled()

        rest()
        tap("Bank card")
        settle()
        assertEquals("ayse", screen.filled()?.get(username))
    }

    @Test
    fun `R-AUTOFILL-04 the second tap of a double tap on the yes does not fill another login`() {
        val screen = askedAboveOwnLogin()
        rest()

        tap("Fill anyway")
        tap("Bank card")
        settle()

        assertEquals("mehmet", screen.filled()?.get(username))
    }

    @Test
    fun `R-AUTOFILL-04 a login without an address is said to have none`() {
        vault(login("Bank", address = ""))
        unlocked()

        chooseBySearch("Bank")

        rule.onNode(
            hasText("This entry has no address. The page is example.com. Only continue if you trust the page."),
        ).assertIsDisplayed()
    }

    private fun back(screen: ActivityController<AutofillActivity>) {
        screen.get().onBackPressedDispatcher.onBackPressed()
        settle()
    }

    @Test
    fun `R-FLOW-16 Back empties the search before it leaves the fill screen`() {
        vault(login("GitHub"), login("Bank", "https://bank.example"))
        val screen = unlocked()
        rule.onNode(textFieldNamed("Search all logins")).performTextReplacement("Bank")
        settle()
        rule.onNode(buttonNamed("GitHub")).assertDoesNotExist()

        back(screen)

        rule.onNode(buttonNamed("GitHub")).assertIsDisplayed()
        // The next one is the platform's own, which leaves.
        assertFalse(screen.get().onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun `R-SEARCH-03 what a search over a page has found stays until the next one has ended`() {
        vault(login("GitHub"), login("Bank", "https://bank.example"))
        unlocked()
        val search = rule.onNode(textFieldNamed("Search all logins"))

        search.performTextReplacement("zz")
        rule.waitForIdle()
        rule.onNode(buttonNamed("GitHub")).assertIsDisplayed()
        settle()
        rule.onNode(hasText("No login matches “zz”.")).assertIsDisplayed()

        search.performTextReplacement("zzz")
        rule.waitForIdle()
        rule.onNode(hasText("No login matches “zz”.")).assertIsDisplayed()
        settle()
        rule.onNode(hasText("No login matches “zzz”.")).assertIsDisplayed()
    }

    @Test
    fun `R-SEARCH-02 the first login found is in sight when a letter is deleted from the search`() {
        vault(*Array(30) { login("Mail $it") })
        unlocked()
        val search = rule.onNode(textFieldNamed("Search all logins"))
        search.performTextReplacement("mail 1")
        settle()
        rule.onNode(buttonNamed("Mail 1")).assertIsDisplayed()

        search.performTextReplacement("mail")
        // The list is drawn once more before the answer is there.
        rule.waitForIdle()
        settle()

        rule.onNode(buttonNamed("Mail 0")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-16 Back answers the question about another site before it empties the search`() {
        vault(login("GitHub"), login("Bank", "https://bank.example"))
        val screen = unlocked()
        chooseBySearch("Bank")

        back(screen)

        rule.onNode(hasText("Fill on a different site?")).assertDoesNotExist()
        rule.onNode(buttonNamed("GitHub")).assertDoesNotExist()
        rule.onNode(buttonNamed("Bank")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-16 Back leads from a new account to the list`() {
        vault(login("Bank", "https://bank.example"))
        val screen = unlocked(signUp)
        rule.onNode(buttonNamed("Save and fill")).assertIsDisplayed()

        back(screen)
        rule.onNode(textFieldNamed("Search all logins")).assertIsDisplayed()
        // The next one is the platform's own, which leaves.
        assertFalse(screen.get().onBackPressedDispatcher.hasEnabledCallbacks())

        // The arrow does the same.
        newAccount()
        tap("Back")
        rule.onNode(textFieldNamed("Search all logins")).assertIsDisplayed()
    }

    @Test
    fun `R-AUTOFILL-07 a new account fills both password boxes`() {
        vault()
        val screen = unlocked(signUp)
        type("Username", "ayse")

        saveAndFill()
        settle()

        val saved = loginsOnDisk().single().password.reveal { it }
        assertEquals(mapOf(username to "ayse", password to saved, again to saved), screen.filled())
    }

    @Test
    fun `R-AUTOFILL-07 a sign-up form sent back by its site is filled again with the login just made`() {
        vault()
        val first = unlocked(signUp)
        type("Username", "ayse")
        saveAndFill()
        settle()
        first.pause().stop()

        // The same form again, with its password boxes emptied.
        val second = unlocked(signUp)
        tap("example.com")
        settle()

        val saved = loginsOnDisk().single().password.reveal { it }
        val filled = mapOf(username to "ayse", password to saved, again to saved)
        assertEquals(listOf(filled, filled), listOf(first.filled(), second.filled()))
    }

    @Test
    fun `R-AUTOFILL-07 the second tap of a double tap does not save the account it opened`() {
        vault()
        val screen = unlocked(signUp)
        back(screen)
        // Nothing is missing here, so only the button can stop it: the password is drawn already,
        // and the site has no login that would make a username needed.
        newAccount()
        // It does not look dead at each opening: the tap is only ignored.
        rule.onNode(buttonNamed("Save and fill")).assertIsEnabled()

        tap("Save and fill")
        settle()

        assertNull(screen.result())
        assertEquals(emptyList(), loginsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-07 the second tap of a double tap does not save the password it chose`() {
        vault()
        val screen = unlocked(signUp)
        val drawn = shown("Password")
        // The button answers by now.
        rule.mainClock.advanceTimeBy(800)
        rule.onNode(buttonNamed("Generate a password")).performScrollTo().performClick()
        tap("Use password")
        assertNotEquals(drawn, shown("Password"), "the first tap chose nothing")

        tap("Save and fill")
        settle()

        assertNull(screen.result())
        assertEquals(emptyList(), loginsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-14 the saved login gets the new password after a yes and the form is filled with both`() {
        val screen = sameAccount(saved = "Ayse", typed = " ayse")
        rule.onNode(hasText("Replace the password?")).assertIsDisplayed()
        rule.onNode(hasText("“GitHub” is already saved for example.com with this username. $NewPasswordComes"))
            .assertIsDisplayed()
        assertNull(screen.result())

        rule.mainClock.advanceTimeBy(800)
        tap("Replace")
        settle()

        val new = "plum-orbit-candle"
        assertEquals(mapOf(username to "Ayse", password to new, again to new), screen.filled())
        assertEquals(listOf("Ayse" to new), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-14 the question stays until the new password is written`() {
        val screen = sameAccount()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        assertAtWork(screen, "Replace the password?")

        settle()
        assertEquals("plum-orbit-candle", screen.filled()?.get(password))
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-FLOW-07 a new password the vault refuses is said on the form it was typed into`() {
        val screen = sameAccount()

        withoutRoom { answer("Replace") }

        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
        rule.onNode(hasText("This login couldn't be saved", substring = true)).assertIsDisplayed()
        rule.onNode(buttonNamed("Save and fill")).assertIsEnabled()
        assertNull(screen.result())
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-14 a password made after a refused sign-up goes to the login that sign-up saved`() {
        vault(login("GitHub"))
        val screen = unlocked(signUp)
        newAccount()
        val new = shown("Password")

        saveAndFill()
        settle()

        rule.onNode(hasText("This site already has a saved login. Enter the username this password is for."))
            .assertExists()
        rule.onNode(textFieldNamed("Username")).assertIsFocused()
        assertNull(screen.result())
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())

        rule.onNode(buttonNamed("ayse")).performScrollTo().performClick()
        saveAndFill()
        settle()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")
        settle()

        assertEquals(mapOf(username to "ayse", password to new, again to new), screen.filled())
        assertEquals(listOf("ayse" to new), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-14 the question says so when the saved login has no username`() {
        sameAccount(saved = "")

        rule.onNode(hasText("“GitHub” is already saved for example.com without a username. $NewPasswordComes"))
            .assertIsDisplayed()
    }

    @Test
    fun `R-AUTOFILL-14 the second tap of a double tap does not answer the question it raised`() {
        val screen = sameAccount()

        tap("Replace")
        settle()

        assertNull(screen.result())
        rule.onNode(hasText("Replace the password?")).assertIsDisplayed()
        assertEquals("hunter2", loginsOnDisk().single().password.reveal { it })
    }

    @Test
    fun `R-AUTOFILL-14 the second tap of a double tap on Cancel does not ask again`() {
        sameAccount()

        tap("Cancel")
        tap("Save and fill")
        settle()

        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-16 Back answers the question about a saved login before it leaves the new one`() {
        val screen = sameAccount()

        back(screen)

        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
        assertEquals("plum-orbit-candle", shown("Password"))
    }

    @Test
    fun `R-AUTOFILL-15 a strong password is no longer than the page takes`() {
        vault()
        unlocked(signUpTaking(12))
        type("Password", "")

        rule.onNode(buttonNamed("Use a strong password")).performScrollTo().performClick()

        assertEquals(12, shown("Password").length)
    }

    /** The longest password the generator gives for a page that takes [limit] characters. */
    private fun longestGenerated(limit: Int): String {
        vault()
        unlocked(signUpTaking(limit))
        rule.onNode(buttonNamed("Generate a password")).performScrollTo().performClick()
        rule.onNode(hasContentDescription("Length, ", substring = true))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(Float.MAX_VALUE) }
        tap("Use password")
        return shown("Password")
    }

    @Test
    fun `R-AUTOFILL-15 the generator ends at what the page takes`() {
        assertEquals(12, longestGenerated(limit = 12).length)
    }

    @Test
    fun `R-AUTOFILL-15 the generator keeps its own end where the page takes more`() {
        assertEquals(64, longestGenerated(limit = 200).length)
    }

    @Test
    fun `R-AUTOFILL-15 the generator still draws where the page takes no more than its shortest`() {
        assertEquals(8, longestGenerated(limit = 8).length)
    }

    @Test
    fun `R-AUTOFILL-15 no password is offered where the page takes fewer than eight characters`() {
        vault()
        unlocked(signUpTaking(7))

        assertEquals("", shown("Password"))
        rule.onNode(buttonNamed("Use a strong password")).assertDoesNotExist()
        rule.onNode(buttonNamed("Generate a password")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-08 a new account fills nothing when the screen is left just as it was written`() {
        vault()
        val screen = unlocked(signUp)
        saveAndFill()

        // It is on the disk, and nobody on the screen has heard of it yet.
        worker.runWithoutDrawing()
        screen.pause().stop()
        settle()

        assertLeft(screen)
        assertEquals(1, loginsOnDisk().size)
    }

    @Test
    fun `R-AUTOFILL-08 a new account is not written into a vault that replaced the open one`() {
        vault()
        val screen = unlocked(signUp)
        vault(login("Somebody else's"))

        saveAndFill()
        settle()

        assertLeft(screen)
        assertEquals(listOf("Somebody else's"), loginsOnDisk().map { it.title })
    }

    @Test
    fun `R-FLOW-07 a new account the vault refuses is said on screen and stays there`() {
        val screen = refusedAccount()

        rule.onNode(hasText("This login couldn't be saved", substring = true)).assertIsDisplayed()
        assertEquals("ayse", shown("Username"))
        assertNull(screen.result())
    }

    @Test
    fun `R-FLOW-10 the failure of a new account goes when it is dismissed`() {
        refusedAccount()

        tap("Dismiss")

        rule.onNode(hasText("This login couldn't be saved", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-09 each gap of a new account is named and the cursor goes to the first`() {
        // The username is missing for the page and for the site's other login: the page's reason is said.
        vault(login("GitHub"))
        unlocked(LoginForm("example.com", username, emptyList(), LoginForm.Kind.SignIn))
        newAccount()
        type("Title", "")
        rule.onNode(hasText("Give this entry a title.")).assertDoesNotExist()

        saveAndFill()

        rule.onNode(hasText("Give this entry a title.")).assertExists()
        rule.onNode(hasText("This page asks for a username.")).assertExists()
        rule.onNode(hasText("Enter the password.")).assertExists()
        rule.onNode(textFieldNamed("Title")).assertIsFocused()

        type("Title", "GitHub")
        saveAndFill()

        rule.onNode(textFieldNamed("Username")).assertIsFocused()
    }

    @Test
    fun `R-FLOW-09 a password missing on a sign-in page is named and the cursor goes to it`() {
        vault()
        val screen = unlocked()
        newAccount()

        saveAndFill()
        settle()

        rule.onNode(hasText("Enter the password.")).assertExists()
        rule.onNode(textFieldNamed("Password")).assertIsFocused()
        assertNull(screen.result())
    }

    @Test
    fun `R-FLOW-09 a password longer than the page takes is named and the cursor goes to it`() {
        vault()
        val screen = unlocked(signUpTaking(12))
        type("Password", "plum-orbit-candle")
        type("Username", "ayse")

        saveAndFill()
        settle()

        rule.onNode(hasText("This page takes at most 12 characters.")).assertExists()
        rule.onNode(textFieldNamed("Password")).assertIsFocused()
        assertNull(screen.result())
    }

    @Test
    fun `R-FLOW-12 what was typed into a new account is there after a theme change`() {
        vault()
        val screen = unlocked(signUp)
        type("Username", "ayse")

        screen.recreate()

        assertEquals("ayse", shown("Username"))
    }

    @Test
    fun `R-FLOW-22 the usernames used most are offered`() {
        val used = listOf("b@x.tr", "a@x.tr", "a@x.tr", "c@x.tr", "c@x.tr", "b@x.tr", "a@x.tr", "seldom")
        vault(*Array(used.size) { login("Site $it", "https://bank.example", username = used[it]) })
        unlocked(signUp)
        rule.onNode(buttonNamed("b@x.tr")).assertExists()
        rule.onNode(buttonNamed("c@x.tr")).assertExists()
        rule.onNode(buttonNamed("seldom")).assertDoesNotExist()

        rule.onNode(buttonNamed("a@x.tr")).performScrollTo().performClick()

        assertEquals("a@x.tr", shown("Username"))
        rule.onNode(buttonNamed("b@x.tr")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-23 the password drawn for a new account can be read`() {
        vault()
        unlocked(signUp)
        val shown = shown("Password")

        saveAndFill()
        settle()

        assertEquals(PasswordRecipe().length, shown.length)
        assertEquals(loginsOnDisk().single().password.reveal { it }, shown)
    }

    @Test
    fun `R-FLOW-23 a new login on a sign-in page starts without a password`() {
        vault()
        unlocked()
        newAccount()

        assertEquals("", shown("Password"))
        rule.onNode(buttonNamed("Use a strong password")).assertExists()
        // The eye would show it: what the owner types is hidden, as in the editor.
        rule.onNode(buttonNamed("Show the password")).assertExists()
    }

    @Test
    fun `R-FLOW-23 an emptied password is filled with a strong one again`() {
        vault()
        unlocked(signUp)
        type("Password", "")

        rule.onNode(buttonNamed("Use a strong password")).performScrollTo().performClick()

        assertEquals(PasswordRecipe().length, shown("Password").length)
    }

    @Test
    fun `R-FLOW-24 the new account is called what the site is called`() {
        vault()
        unlocked(LoginForm("github.com", username, listOf(password, again), LoginForm.Kind.SignUp))

        assertEquals("GitHub", shown("Title"))
    }

    @Test
    fun `R-AUTOFILL-03 the last login of a very long list can be filled`() {
        vault(*Array(300) { login("Login %03d".format(it), username = "user$it") })
        val screen = unlocked()

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Login 299"))
        tap("Login 299")
        settle()

        assertEquals("user299", screen.filled()?.get(username))
    }

    @Test
    fun `R-AUTOFILL-12 a page that asks only for the username does not have the password revealed`() {
        val form = LoginForm("example.com", username, emptyList(), LoginForm.Kind.SignIn)
        // Revealing an erased secret throws.
        val erased = SecretText.of("hunter2").apply { destroy() }

        assertEquals(mapOf(username to "ayse"), filledForm(application, form, Filling("ayse", erased))?.values())
    }

    @Test
    fun `R-AUTOFILL-12 a page that asks only for the password is given only that`() {
        val form = LoginForm("example.com", null, listOf(password), LoginForm.Kind.SignIn)

        val filled = filledForm(application, form, Filling("ayse", SecretText.of("hunter2")))

        assertEquals(mapOf(password to "hunter2"), filled?.values())
    }

    @Test
    fun `R-AUTOFILL-12 a login without a password leaves the password field alone`() {
        val filled = filledForm(application, signIn, Filling("ayse", SecretText.Empty))
        assertEquals(mapOf(username to "ayse"), filled?.values())
    }

    @Test
    fun `R-AUTOFILL-12 a login without a username leaves the username field alone`() {
        val filled = filledForm(application, signIn, Filling("", SecretText.of("hunter2")))
        assertEquals(mapOf(password to "hunter2"), filled?.values())
    }

    @Test
    fun `R-AUTOFILL-12 a login with nothing the form asks for is said to have nothing`() {
        vault(login("GitHub", username = "", password = ""))
        val screen = unlocked()

        tap("GitHub")
        settle()

        rule.onNode(hasText("This login has nothing this form asks for.")).assertIsDisplayed()
        assertFalse(screen.get().isFinishing)
    }

    /** The row was tapped and the passphrase typed, over the vault as it was before its last save. */
    private fun olderCopy(): ActivityController<AutofillActivity> {
        var older = ByteArray(0)
        vault {
            save(login("GitHub"))
            older = vaultFile.readBytes()
            save(login("Newer"))
        }
        vaultFile.writeBytes(older)
        return unlocked()
    }

    @Test
    fun `R-VAULT-14 Close leaves the question about an older copy, which stays locked`() {
        val screen = olderCopy()
        rule.onNode(hasText("This is an older copy")).assertExists()

        tap("Close")

        assertLeft(screen)
        assertNull(screen.sessions().session)
    }

    @Test
    fun `R-VAULT-14 an older copy of the vault is asked about before a form is filled from it`() {
        val screen = olderCopy()

        rule.onNode(hasText("This is an older copy")).assertExists()
        assertNull(screen.sessions().session)
        rule.onNode(buttonNamed("Open this older copy")).performScrollTo().performClick()
        settle()
        rule.onNode(buttonNamed("GitHub")).assertIsDisplayed()
    }

    @Test
    fun `R-VAULT-19 the owner is told when the vault was opened from its copy to fill a form`() {
        vault(login("GitHub"))
        vaultFile.writeBytes(vaultFile.readBytes().let { it.copyOf(it.size / 2) })

        unlocked()

        rule.onNode(
            hasText("The vault's file was damaged, so its second copy was opened. Make a new backup to be safe."),
        ).assertIsDisplayed()
    }

    @Test
    fun `R-WINDOW-02 the fill screen's window is marked secure`() {
        vault(login("GitHub"))
        assertTrue(tapped().get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun `R-AUTOFILL-10 a typed login is in the vault once it is saved`() {
        vault()
        val screen = saving(typed("ayşe", "şifre 🔑"))
        assertEquals("example.com" to "ayşe", shown("Title") to shown("Username"))
        rule.onNode(hasText("Saved in the vault for example.com.")).assertExists()

        answer("Save")

        assertSaved(screen)
        assertEquals(listOf("ayşe" to "şifre 🔑"), credentialsOnDisk())
        assertEquals("https://example.com", loginsOnDisk().single().address)
        assertNull(screen.result())
    }

    /** Every file of the application, with what is in it. */
    private fun files(): Map<String, List<Byte>> =
        application.dataDir.walk().filter { it.isFile }.associate { it.path to it.readBytes().toList() }

    /** Which of [texts] Android would keep of [screen] while it is away. */
    private fun keptOf(screen: ActivityController<AutofillActivity>, vararg texts: String): List<String> {
        val state = Bundle()
        screen.saveInstanceState(state)
        assertFalse(state.isEmpty, "nothing was looked into")
        val kept = state.spelledOut()
        return texts.filter { it in kept }
    }

    /** A bundle's own text leaves out what is in an array. */
    private fun Any?.spelledOut(): String = when (this) {
        is Bundle -> keySet().joinToString {
            @Suppress("DEPRECATION")
            "$it=${get(it).spelledOut()}"
        }
        is Array<*> -> joinToString { it.spelledOut() }
        is Iterable<*> -> joinToString { it.spelledOut() }
        else -> toString()
    }

    @Test
    fun `R-AUTOFILL-10 nothing is written while the vault is locked`() {
        vault(login("GitHub"))
        val before = files()
        val screen = agreed(typed(old = "hunter2"))

        assertNull(screen.sessions().session)
        rule.onNode(buttonNamed("Unlock")).assertExists()
        rule.onNode(hasText("GitHub", substring = true)).assertDoesNotExist()
        assertEquals(emptyList(), keptOf(screen, "ayse", "plum-orbit-candle", "hunter2"))
        assertEquals(before, files())
    }

    @Test
    fun `R-AUTOFILL-10 Android keeps nothing of a typed login while the screen is away`() {
        vault()
        val screen = saving()
        assertEquals("ayse", shown("Username"))

        assertEquals(emptyList(), keptOf(screen, "ayse", "plum-orbit-candle"))
    }

    @Test
    fun `R-AUTOFILL-10 the owner is told when the vault was replaced before a typed password was saved`() {
        vault(login("GitHub"))
        val screen = saving()
        vault(login("Somebody else's"))
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        // On a thread of its own, as on a phone: from this one, the leaving would wait for the sentence by itself.
        worker.runWithoutDrawing()
        settle()

        assertSaved(screen, said = VaultReplacedSaid)
        assertEquals(listOf("Somebody else's"), loginsOnDisk().map { it.title })
    }

    @Test
    fun `R-AUTOFILL-10 the screen leaves a replaced vault although the sentence about it was dismissed`() {
        vault(login("GitHub"))
        val screen = saving()
        vault(login("Somebody else's"))
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        // The sentence is there, and the turn that leaves with it has not come yet.
        worker.work()
        val model = assertNotNull(screen.model().saveModel)
        assertEquals(VaultReplacedSaid, model.failureMessage)
        assertFalse(screen.get().isFinishing)
        model.dismissFailure()
        settle()

        assertLeft(screen)
    }

    @Test
    fun `R-VAULT-15 the owner is told when an older copy came in place of the vault before a typed password was saved`() {
        var older = ByteArray(0)
        vault {
            save(login("GitHub"))
            older = vaultFile.readBytes()
            save(login("Newer", username = "mehmet"))
        }
        val screen = saving()
        vaultFile.writeBytes(older)

        answer("Replace")

        val sentence = "The vault on this phone was replaced by an older copy of itself. " +
            "Nothing was written. Unlock it again."
        assertSaved(screen, said = sentence)
        assertContentEquals(older, vaultFile.readBytes())
    }

    @Test
    fun `R-AUTOFILL-10 a new login that replaces a saved password is asked about with the same warning`() {
        vault(login("GitHub"))
        saving()
        answer("Cancel")
        rest()
        newAccount()

        answer("Save")

        val question = "“GitHub” is already saved for example.com with this username. $NewPasswordComes " +
            "Android also asks when a site refuses a password, so make sure this one works."
        rule.onNode(hasText(question)).assertExists()
    }

    @Test
    fun `R-AUTOFILL-10 a typed password starts hidden and no other is offered`() {
        vault()
        saving()

        rule.onNode(buttonNamed("Show the password")).assertExists()
        rule.onNode(buttonNamed("Generate a password")).assertDoesNotExist()
        type("Password", "")
        rule.onNode(buttonNamed("Use a strong password")).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-10 the saved login gets the typed password after a yes`() {
        vault(login("GitHub"))
        val screen = saving()
        val question = "GitHub (ayse) gets the password you just typed. The one saved now can't be brought back. " +
            "Android also asks when a site refuses a password, so make sure this one works."
        rule.onNode(hasText("Replace the password?")).assertIsDisplayed()
        rule.onNode(hasText(question)).assertExists()
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())

        answer("Replace")

        assertSaved(screen)
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 the question stays until the typed password is written`() {
        vault(login("GitHub"))
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        assertAtWork(screen, "Replace the password?")

        settle()
        assertSaved(screen)
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-FLOW-07 a typed password the vault refuses is said on the list and can be tried again`() {
        vault(login("GitHub"))
        val screen = saving()

        withoutRoom { answer("Replace") }

        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
        rule.onNode(hasText("This login couldn't be saved", substring = true)).assertIsDisplayed()
        assertFalse(screen.get().isFinishing)
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())

        rest()
        tap("GitHub")
        answer("Replace")
        assertSaved(screen)
    }

    @Test
    fun `R-AUTOFILL-10 the owner is told why a login that changed meanwhile is asked about again`() {
        vault(login("GitHub"))
        val screen = saving()
        val reason = hasText("This login was changed meanwhile, so nothing has been saved yet.", substring = true)
        inTheApplication {
            val saved = items.single()
            val changed = (saved.payload as ItemPayload.Login).copy(password = SecretText.of("newer still"))
            save(saved.copy(payload = changed))
        }
        rule.onNode(reason).assertDoesNotExist()

        answer("Replace")

        rule.onNode(hasText("Replace the password?")).assertIsDisplayed()
        rule.onNode(reason).assertExists()
        assertEquals(listOf("ayse" to "newer still"), credentialsOnDisk())

        // Tapped on the list it is asked about for the first time.
        answer("Cancel")
        rest()
        tap("GitHub")
        rule.onNode(reason).assertDoesNotExist()
        answer("Replace")
        assertSaved(screen)
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 the question about a login that is gone stays until the new login takes its place`() {
        vault(login("GitHub"))
        val screen = saving()
        inTheApplication { delete(items.single().id, now = 2) }
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        // The change, which finds nothing to change, and the site's logins read again.
        repeat(2) { worker.runNewest() }
        rule.waitForIdle()
        assertAtWork(screen, "Replace the password?")

        settle()
        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
        rule.onNode(textFieldNamed("Username")).assertExists()
        rule.onNode(hasText("That login is no longer in the vault.")).assertIsDisplayed()
    }

    @Test
    fun `R-AUTOFILL-10 a login without a username is asked about by its title alone`() {
        vault(login("GitHub", username = ""))
        saving(typed(username = "", old = "hunter2"))

        rule.onNode(hasText("GitHub gets the password you just typed.", substring = true)).assertExists()
    }

    @Test
    fun `R-AUTOFILL-10 the second tap of a double tap does not replace the password`() {
        vault(login("GitHub", username = "mehmet"))
        val screen = saving()

        tap("GitHub")
        tap("Replace")
        settle()

        rule.onNode(hasText("Replace the password?")).assertIsDisplayed()
        assertFalse(screen.get().isFinishing)
        assertEquals(listOf("mehmet" to "hunter2"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 a login with the typed password is asked about its username`() {
        vault(login("GitHub", username = "taken", password = "plum-orbit-candle"))
        val screen = saving()
        tap("GitHub")
        rule.onNode(hasText("Change the username?")).assertIsDisplayed()
        rule.onNode(hasText("GitHub gets the username “ayse” in place of “taken”.")).assertExists()

        answer("Change")

        assertSaved(screen)
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 a login without a username is said to get one and to lose none`() {
        vault(login("GitHub", username = "", password = "plum-orbit-candle"))
        saving()
        tap("GitHub")

        rule.onNode(hasText("GitHub gets the username “ayse”.")).assertExists()
    }

    @Test
    fun `R-AUTOFILL-10 the screen closes and says so when the login is saved already`() {
        vault(login("GitHub", password = "plum-orbit-candle"))

        assertSaved(saving(), said = "Already saved in PassManager.")
    }

    @Test
    fun `R-VAULT-19 the owner is told when the vault was opened from its copy and there was nothing to save`() {
        vault(login("GitHub", password = "plum-orbit-candle"))
        vaultFile.writeBytes(vaultFile.readBytes().let { it.copyOf(it.size / 2) })

        assertSaved(saving(), said = OpenedFromCopy)
    }

    @Test
    fun `R-VAULT-19 the owner is told when the vault was opened from its copy to save a password`() {
        vault(login("GitHub", username = "mehmet"))
        vaultFile.writeBytes(vaultFile.readBytes().let { it.copyOf(it.size / 2) })

        saving()

        rule.onNode(hasText(OpenedFromCopy)).assertIsDisplayed()
    }

    @Test
    fun `R-AUTOFILL-10 Cancel leads from the question to the list and changes nothing`() {
        vault(login("GitHub"))
        val screen = saving()

        answer("Cancel")

        rule.onNode(hasText("Choose the login that gets the password you just typed.")).assertIsDisplayed()
        rule.onNode(buttonNamed("GitHub")).assertIsDisplayed()
        assertFalse(screen.get().isFinishing)
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 the second tap of a double tap on Cancel asks nothing and begins nothing`() {
        vault(login("GitHub"), login("Another", username = "mehmet"))
        saving()

        tap("Cancel")
        tap("Another")
        tap("New login")
        settle()

        rule.onNode(hasText("Replace the password?")).assertDoesNotExist()
        rule.onNode(textFieldNamed("Username")).assertDoesNotExist()
        rule.onNode(buttonNamed("Another")).assertIsDisplayed()
    }

    @Test
    fun `R-FLOW-16 Back leads from a typed new login to the list where the site has one`() {
        vault(login("GitHub", username = "mehmet"))
        val screen = saving()
        newAccount()

        back(screen)

        rule.onNode(buttonNamed("GitHub")).assertIsDisplayed()
        assertFalse(screen.get().isFinishing)
    }

    @Test
    fun `R-FLOW-16 Back leaves from a typed new login where the site has none`() {
        vault()
        val typed = typed()
        val screen = saving(typed)

        back(screen)

        assertLeft(screen)
        assertTrue(typed.password.isDestroyed)
        assertEquals(emptyList(), loginsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-10 Back does not leave while a new login is being saved`() {
        vault()
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Save")
        rule.onNode(buttonNamed("Saving…")).assertIsNotEnabled()

        screen.get().onBackPressedDispatcher.onBackPressed()
        assertFalse(screen.get().isFinishing)
        settle()

        assertSaved(screen)
    }

    @Test
    fun `R-AUTOFILL-10 a theme change keeps what was typed`() {
        vault(login("GitHub"))
        val screen = agreed(typed())
        screen.recreate()
        unlock()

        screen.recreate()
        answer("Replace")

        assertSaved(screen)
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    /** Leaves [screen], which holds [typed]. */
    private fun assertErasedOnLeaving(screen: ActivityController<AutofillActivity>, typed: Typed) {
        assertFalse(typed.password.isDestroyed)

        screen.pause().stop()

        assertEquals(listOf(true, true), listOf(typed.password.isDestroyed, typed.old.isDestroyed))
        assertLeft(screen)
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is erased when the screen is left`() {
        vault(login("GitHub"))
        val typed = typed(old = "hunter2")
        assertErasedOnLeaving(saving(typed), typed)
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is erased when the screen is left without an unlock`() {
        vault(login("GitHub"))
        val typed = typed(old = "hunter2")
        assertErasedOnLeaving(agreed(typed), typed)
    }

    @Test
    fun `R-AUTOFILL-10 what was typed is erased once it is saved`() {
        vault()
        val typed = typed()
        saving(typed)

        answer("Save")

        assertTrue(typed.password.isDestroyed)
    }

    @Test
    fun `R-AUTOFILL-10 a login keeps its password when the screen is left before the change is written`() {
        vault(login("GitHub"))
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        screen.pause().stop()
        settle()

        assertLeft(screen)
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())
    }

    /** Leaves [screen] for good, with a change under way that ends only after that. */
    private fun leaveUnderWay(screen: ActivityController<AutofillActivity>) {
        screen.pause().stop().destroy()
        settle()
    }

    @Test
    fun `R-FLOW-26 a typed password that could not be saved after the screen was left is said`() {
        vault(login("GitHub"))
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        leaveUnderWay(screen)

        assertEquals(NotSavedSaid, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `R-FLOW-26 a new login that could not be saved after the screen was left is said`() {
        vault()
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Save")

        leaveUnderWay(screen)

        assertEquals(NotSavedSaid, ShadowToast.getTextOfLatestToast())
        assertEquals(emptyList(), credentialsOnDisk())
    }

    /** The work of [button] is done, nobody on the screen has heard of it yet, and the owner leaves. */
    private fun leaveJustAfter(button: String, screen: ActivityController<AutofillActivity>) {
        rule.mainClock.advanceTimeBy(800)
        tap(button)
        worker.runWithoutDrawing()
        screen.pause().stop()
        settle()
    }

    @Test
    fun `R-FLOW-26 a yes that came too late is said when the screen was left meanwhile`() {
        vault(login("GitHub"))
        val screen = saving()
        inTheApplication { save(items.single().withPassword(SecretText.of("newer still"), now = 2)) }

        leaveJustAfter("Replace", screen)

        assertEquals(NotSavedSaid, ShadowToast.getTextOfLatestToast())
        assertEquals(listOf("ayse" to "newer still"), credentialsOnDisk())
    }

    @Test
    fun `R-FLOW-26 a new login whose username was taken is said when the screen was left meanwhile`() {
        vault()
        val screen = saving()
        inTheApplication { save(login("GitHub")) }

        leaveJustAfter("Save", screen)

        assertEquals(NotSavedSaid, ShadowToast.getTextOfLatestToast())
        assertEquals(listOf("ayse" to "hunter2"), credentialsOnDisk())
    }

    @Test
    fun `R-FLOW-26 nothing is said of a new login that was saved just as the screen was left`() {
        vault()
        val screen = saving()

        leaveJustAfter("Save", screen)

        assertNull(ShadowToast.getTextOfLatestToast())
        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
    }

    @Test
    fun `R-AUTOFILL-08 the vault is locked again when what was typed can't be shown after the unlock`() {
        vault()
        val typed = typed()
        val screen = agreed(typed)
        // Gone before the form could be made of it: revealing it throws.
        typed.password.destroy()

        unlock()

        assertNull(screen.sessions().session)
        rule.onNode(buttonNamed("Unlock")).assertExists()
        rule.onNode(hasText("The new login couldn't be started. Try again.")).assertExists()
        assertFalse(screen.get().isFinishing)
    }

    @Test
    fun `R-AUTOFILL-10 a login has the whole typed password when the screen is left just as it was written`() {
        vault(login("GitHub"))
        val screen = saving()
        rule.mainClock.advanceTimeBy(800)
        tap("Replace")

        // It is on the disk, and nobody on the screen has heard of it yet.
        worker.runWithoutDrawing()
        screen.pause().stop()
        settle()

        assertEquals(listOf("ayse" to "plum-orbit-candle"), credentialsOnDisk())
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `R-AUTOFILL-10 the intent alone opens the screen that saves`() {
        vault()
        val model = openedBy(saveIntent(typed())).model()

        assertNotNull(model.saveModel)
        assertNull(model.fillModel)
    }

    @Test
    fun `R-AUTOFILL-10 an intent whose token was used opens nothing`() {
        vault(login("GitHub"))
        val intent = saveIntent(typed())
        openedBy(intent)

        assertLeft(openedBy(intent))
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        const val NotSavedSaid = "This login couldn't be saved. Check that the phone has free storage, then try again."
        const val VaultReplacedSaid = "The vault on this phone was replaced. Nothing was written. Unlock it again."
        const val NewPasswordComes = "It gets the new password, and the one saved now can't be brought back."
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
