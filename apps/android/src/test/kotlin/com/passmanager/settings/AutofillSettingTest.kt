package com.passmanager.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.DeadObjectException
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import com.passmanager.app.AppModel
import com.passmanager.app.Root
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.data.AutofillSetting
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.hasRole
import com.passmanager.tools.AutofillChoice
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.SignedPackages
import com.passmanager.tools.assertWhollyDisplayed
import com.passmanager.ui.theme.PassManagerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val Android = "Autofill with PassManager"
private const val InChrome = "Use it in Chrome"

/** What Settings says of the two switches that decide about autofill, and where its rows lead. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [ScreenRenderer.RenderSdk],
    qualifiers = "w411dp-h891dp",
    shadows = [AutofillChoice::class, SignedPackages::class],
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutofillSettingTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val application = RuntimeEnvironment.getApplication()

    /** What Chrome's provider answers. */
    private var chrome: () -> Cursor? = { null }

    init {
        AutofillChoice.isSupported = true
        AutofillChoice.isOurs = true
        SignedPackages.signers.clear()
        SignedPackages.signers["com.android.chrome"] = SignedPackages.ChromeRelease
        ShadowContentResolver.registerProviderInternal(
            "com.android.chrome.AutofillThirdPartyModeContentProvider",
            object : ContentProvider() {
                override fun onCreate() = true
                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor? = chrome().takeIf { uri.path == "/autofill_third_party_mode" }
                override fun getType(uri: Uri): String? = null
                override fun insert(uri: Uri, values: ContentValues?): Uri? = null
                override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
                override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            },
        )
    }

    private fun answer(value: Any?, column: String = "autofill_third_party_state"): () -> Cursor? =
        { MatrixCursor(arrayOf(column)).apply { addRow(arrayOf(value)) } }

    /** Every way for Chrome not to say which service it uses. */
    private val silences: Map<String, () -> Cursor?> = mapOf(
        "no cursor" to { null },
        "no row" to { MatrixCursor(arrayOf("autofill_third_party_state")) },
        "another column" to answer(1, column = "state"),
        "another number" to answer(2),
        "a word" to answer("yes"),
        "nothing in the column" to answer(null),
        "a refusal" to { throw SecurityException("not for you") },
        "a dead process" to { throw DeadObjectException() },
    )

    private fun openSettings(worker: CoroutineDispatcher = Dispatchers.Unconfined, textSize: Float = 1f): AppModel {
        resetAppStorage(application)
        val model = AppModel(application, worker, createCost = Argon2Parameters(VaultDescriptor.MinMemoryKib, 1, 1))
        model.create("correct horse battery staple")
        (worker as? HeldWorker)?.runAll()
        model.open(Route.Settings)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, textSize)) {
                PassManagerTheme { Root(model) }
            }
        }
        rule.waitForIdle()
        return model
    }

    /** Something else in front, and then the application again, which was not left for good. */
    private fun comeBack() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun row(title: String): SemanticsNodeInteraction = rule.onNode(hasText(title))

    private fun assertSays(title: String, state: String?, why: String = title) {
        for (word in listOf("On", "Off")) {
            row(title).assert(if (word == state) hasText(word) else !hasText(word)) { "$why: “$word”" }
        }
    }

    private fun assertCanNotBeTapped(title: String) {
        row(title).assert(!hasClickAction() and !hasRole(Role.Button))
    }

    /** The page a tap on the row leads to. */
    private fun pageBehind(title: String): Intent {
        val activity = shadowOf(rule.activity)
        activity.clearNextStartedActivities()
        rule.onNode(buttonNamed(title)).performClick()
        val page = assertNotNull(activity.nextStartedActivity, "nothing opened for “$title”")
        // In a task of its own, Android brings that task forward with the page it was left on.
        assertEquals(0, page.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        return page
    }

    @Test
    fun `R-AUTOFILL-13 the first row says whether PassManager is the service`() {
        AutofillChoice.isOurs = false
        openSettings()
        assertSays(Android, "Off")

        AutofillChoice.isOurs = true
        comeBack()

        assertSays(Android, "On")
    }

    @Test
    fun `R-AUTOFILL-13 the second row says what Chrome answered, and nothing when it did not`() {
        chrome = answer(1)
        openSettings()
        assertSays(InChrome, "On")

        chrome = answer(0)
        comeBack()
        assertSays(InChrome, "Off")

        for ((how, silence) in silences) {
            chrome = silence
            comeBack()
            assertSays(InChrome, null, how)
        }
        rule.onNode(buttonNamed(InChrome)).assertExists()
    }

    @Test
    fun `R-AUTOFILL-13 no answer of Chrome's is taken for another`() {
        for ((how, silence) in silences) {
            chrome = silence
            assertNull(AutofillSetting(application).chromeUsesIt(), how)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp") // So narrow that the word has a line of its own.
    fun `R-AUTOFILL-13 the second row says nothing and keeps its height until Chrome answers`() {
        chrome = answer(1)
        val worker = HeldWorker()
        openSettings(worker, textSize = 2f)
        assertSays(InChrome, null)
        val height = row(InChrome).fetchSemanticsNode().size.height

        worker.runAll()
        rule.waitForIdle()

        assertSays(InChrome, "On")
        assertEquals(height, row(InChrome).fetchSemanticsNode().size.height)
    }

    @Test
    fun `R-AUTOFILL-13 Chrome is not said to use it while Android does not`() {
        AutofillChoice.isOurs = false
        chrome = answer(1)
        openSettings()

        assertSays(InChrome, "Off")
        row(InChrome).assert(hasText("Turn on the row above first."))
        assertCanNotBeTapped(InChrome)
    }

    @Test
    fun `R-AUTOFILL-13 an answer that comes after PassManager was turned off changes nothing`() {
        chrome = answer(1)
        val worker = HeldWorker()
        openSettings(worker)
        AutofillChoice.isOurs = false
        comeBack()

        worker.runAll()
        rule.waitForIdle()

        assertSays(Android, "Off")
        assertSays(InChrome, "Off")
    }

    @Test
    fun `R-AUTOFILL-13 the first row opens Android's list while it is off, and the page to change it while it is on`() {
        AutofillChoice.isOurs = false
        openSettings()
        val list = pageBehind(Android)
        AutofillChoice.isOurs = true
        comeBack()
        val page = pageBehind(Android)

        assertEquals("android.settings.REQUEST_SET_AUTOFILL_SERVICE", list.action)
        assertEquals("android.settings.CREDENTIAL_PROVIDER", page.action)
        for (each in listOf(list, page)) assertEquals("package:${application.packageName}", each.dataString)
    }

    @Test
    fun `R-AUTOFILL-13 the second row opens Chrome's page about autofill services`() {
        openSettings()

        val page = pageBehind(InChrome)

        assertEquals("android.intent.action.APPLICATION_PREFERENCES", page.action)
        assertEquals("com.android.chrome", page.`package`)
        val categories = listOf("DEFAULT", "APP_BROWSER", "PREFERENCE").map { "android.intent.category.$it" }
        assertEquals(categories.toSet(), page.categories)
    }

    @Test
    fun `R-AUTOFILL-13 the vault is not kept open behind the pages the rows open`() {
        val model = openSettings()
        pageBehind(Android)
        pageBehind(InChrome)
        assertFalse(model.awaitingPicker)
    }

    @Test
    fun `R-AUTOFILL-13 no page is opened while a backup is being made`() {
        val worker = HeldWorker()
        val model = openSettings(worker)
        worker.runAll()
        model.settingsModel.export("a passphrase for the file")
        rule.waitForIdle()
        val activity = shadowOf(rule.activity)
        activity.clearNextStartedActivities()

        for (title in listOf(Android, InChrome)) rule.onNode(buttonNamed(title)).performClick()

        assertNull(activity.nextStartedActivity)
    }

    @Test
    fun `R-AUTOFILL-13 a phone without Chrome says so`() {
        SignedPackages.signers.clear()
        openSettings()

        row(InChrome).assert(hasText("Chrome isn't installed."))
        assertSays(InChrome, null)
        assertCanNotBeTapped(InChrome)
        val both = rule.onNode(hasText("Both have to be on.", substring = true))
        val only = rule.onNode(hasText("PassManager fills in Chrome only."))
        both.assertDoesNotExist()
        only.assertExists()

        SignedPackages.signers["com.android.chrome"] = SignedPackages.ChromeRelease
        comeBack()

        both.assertExists()
        only.assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-13 a phone without autofill says so and has no rows`() {
        AutofillChoice.isSupported = false
        openSettings()

        rule.onNode(hasText("This phone doesn't support autofill.")).assertIsDisplayed()
        row(Android).assertDoesNotExist()
        row(InChrome).assertDoesNotExist()
    }

    @Test
    fun `R-AUTOFILL-13 a phone without Android's autofill manager has no autofill`() {
        shadowOf(application).removeSystemService("autofill")

        assertFalse(AutofillSetting(application).isSupported)
        assertFalse(AutofillSetting(application).isOn)
    }

    @Test
    fun `R-AUTOFILL-13 a page that does not open is said`() {
        openSettings()
        // From here on no page is there.
        shadowOf(application).checkActivities(true)

        rule.onNode(buttonNamed(Android)).performClick()
        rule.onNode(hasText("Android's page didn't open. Look for the autofill service in your phone's settings."))
            .assertIsDisplayed()

        rule.onNode(buttonNamed(InChrome)).performClick()
        rule.onNode(hasText("Chrome's page didn't open. In Chrome, open Settings, then Autofill services."))
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h480dp")
    fun `R-AUTOFILL-13 a page that does not open is said in sight of the owner, each time`() {
        openSettings(textSize = 2f)
        shadowOf(application).checkActivities(true)

        repeat(2) {
            rule.onNode(buttonNamed(InChrome)).performScrollTo().performClick()
            rule.onNode(hasText("Chrome's page didn't open. In Chrome, open Settings, then Autofill services."))
                .assertWhollyDisplayed()
        }
    }

    @Test
    fun `R-AUTOFILL-13 a page that another application may not open is said`() {
        val model = openSettings()

        model.settingsModel.openChromePage { throw SecurityException("not exported") }

        assertEquals("Chrome's page didn't open. In Chrome, open Settings, then Autofill services.", model.failure)
    }
}
