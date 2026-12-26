package com.passmanager.settings

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.core.app.ActivityOptionsCompat
import com.passmanager.app.AppModel
import com.passmanager.app.Root
import com.passmanager.app.Route
import com.passmanager.app.create
import com.passmanager.app.save
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.AppHost
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.draws
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.assertWhollyDisplayed
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test

private const val TestPassphrase = "correct horse battery staple"
private const val FilePassphrase = "staple battery horse correct"
private const val EarlierFailure = "Too many attempts. Try again later."

/** A passphrase typed in the settings: put right where it was mistyped, and the work's end said. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PassphraseSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private val file = Uri.parse("content://test/backup")

    /** The system's file picker, answering with [file] at once. */
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, file)
            }
        }
    }

    /** The application that is on the screen. */
    private var root by mutableStateOf<AppModel?>(null)

    private fun openSettings(textSize: Float = 1f): AppHost {
        val app = AppHost(rule)
        app.model.create(TestPassphrase)
        app.model.open(Route.Settings)
        root = app.model
        rule.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides picker,
                LocalDensity provides Density(LocalDensity.current.density, textSize),
            ) {
                PassManagerTheme { root?.let { key(it) { Root(it) } } }
            }
        }
        return app
    }

    private fun type(field: String, text: String) {
        rule.onNode(textFieldNamed(field)).performScrollTo().performTextReplacement(text)
    }

    private fun press(button: String) {
        rule.onNode(buttonNamed(button)).performClick()
        rule.waitForIdle()
    }

    private fun says(sentence: String) = rule.onNode(hasText(sentence)).assertIsDisplayed()

    private fun changeFrom(current: String) {
        press("Change passphrase")
        type("Current passphrase", current)
        type("New passphrase", FilePassphrase)
        type("Confirm passphrase", FilePassphrase)
        press("Change")
    }

    private fun exportTo(written: OutputStream) {
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerOutputStream(file, written)
        press("Export a backup")
        type("Passphrase", FilePassphrase)
        type("Confirm passphrase", FilePassphrase)
        press("Export")
    }

    @Test
    fun `R-FLOW-20 the question stays open when the current passphrase is wrong`() {
        openSettings()
        changeFrom("not the passphrase")
        says("That isn't your current passphrase.")
        rule.onNode(textFieldNamed("Current passphrase")).assertExists()
    }

    @Test
    fun `R-FLOW-21 the current passphrase is shown by an eye of its own`() {
        openSettings()
        press("Change passphrase")
        type("Current passphrase", TestPassphrase)
        type("New passphrase", FilePassphrase)

        press("Show the current passphrase")

        rule.onNode(textFieldNamed("Current passphrase")).assert(draws(TestPassphrase))
        rule.onNode(textFieldNamed("New passphrase")).assert(!draws(FilePassphrase))
    }

    @Test
    fun `R-FLOW-20 the owner is told when the passphrase has changed`() {
        openSettings()
        changeFrom(TestPassphrase)
        says("Passphrase changed.")
        rule.onNode(textFieldNamed("Current passphrase")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-20 the owner is told when the backup is saved`() {
        openSettings()
        exportTo(ByteArrayOutputStream())
        says("Backup saved.")
    }

    @Test
    fun `R-FLOW-20 no backup is said to be saved when the file could not be written`() {
        openSettings()
        exportTo(object : OutputStream() {
            override fun write(b: Int) = throw java.io.IOException("no space")
        })
        rule.onNode(hasText("Backup saved.")).assertDoesNotExist()
        says("The backup couldn't be saved there. Choose another place.")
    }

    @Test
    fun `R-FLOW-20 the question stays open when a backup's passphrase is wrong`() {
        openSettings()
        val written = ByteArrayOutputStream()
        exportTo(written)
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(file, written.toByteArray().inputStream())

        press("Restore from a backup")
        type("Passphrase", "not the passphrase")
        press("Open")

        says("That passphrase doesn't open this file.")
        rule.onNode(textFieldNamed("Passphrase")).assertExists()
    }

    @Test
    fun `R-FLOW-20 a wrong passphrase for a costlier backup is said in the question that comes back`() {
        openSettings()
        shadowOf(RuntimeEnvironment.getApplication().contentResolver)
            .registerInputStream(file, costlyExport(FilePassphrase).inputStream())

        press("Restore from a backup")
        type("Passphrase", "not the passphrase")
        press("Open")
        press("Open anyway")

        says("That passphrase doesn't open this file.")
        rule.onNode(textFieldNamed("Passphrase")).assertExists()
    }

    @Test
    fun `R-IMPORT-12 a file that is no backup is said on the page and its passphrase is not asked for`() {
        openSettings()
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(file, "a picture".byteInputStream())

        press("Restore from a backup")

        says("That file isn't a PassManager backup.")
        rule.onNode(textFieldNamed("Passphrase")).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-33 a restore is said when Settings was left before it was over`() {
        val written = ByteArrayOutputStream()
        openSettings().model.save(VaultItem(ItemId.random(), 1, 1, ItemPayload.Note("Router", notes = SecretText.of(""))))
        exportTo(written)
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.contentResolver).registerInputStream(file, written.toByteArray().inputStream())
        resetAppStorage(application)
        val worker = HeldWorker()
        val model = AppModel(application, worker, createCost = Argon2Parameters(VaultDescriptor.MinMemoryKib, 1, 1))
        model.create(TestPassphrase)
        worker.runAll()
        model.open(Route.Settings)
        root = model
        press("Restore from a backup")
        worker.runAll()
        type("Passphrase", FilePassphrase)
        press("Open")
        worker.runAll()
        press("Restore")

        model.back()
        rule.waitForIdle()
        rule.onNode(hasText("Backup restored.")).assertDoesNotExist()
        worker.runAll()

        says("Backup restored.")
    }

    private fun openSettingsAfterAFailure() {
        openSettings().model.settingsModel.biometricFailed(EarlierFailure)
        says(EarlierFailure)
    }

    @Test
    fun `R-FLOW-20 a backup can be exported when something failed before it`() {
        openSettingsAfterAFailure()
        press("Export a backup")
        rule.onNode(textFieldNamed("Confirm passphrase")).assertExists()
    }

    @Test
    fun `R-FLOW-20 what fails elsewhere while a question is open neither shows in it nor closes it, and is said after it`() {
        val settings = openSettings().model.settingsModel
        for ((question, field) in mapOf("Change passphrase" to "Current passphrase", "Export a backup" to "Confirm passphrase")) {
            press(question)
            settings.biometricFailed(EarlierFailure)
            rule.waitForIdle()

            rule.onNode(textFieldNamed(field)).assertExists(question)
            rule.onNode(hasText(EarlierFailure, substring = true)).assertDoesNotExist()
            press("Cancel")
            says(EarlierFailure)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h480dp")
    fun `R-FLOW-20 what fails about a backup is said in sight of the owner at the largest text size`() {
        val settings = openSettings(textSize = 2f).model.settingsModel
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(file, "a picture".byteInputStream())

        rule.onNode(buttonNamed("Restore from a backup")).performScrollTo()
        press("Restore from a backup")
        rule.onNode(hasText("That file isn't a PassManager backup.")).assertWhollyDisplayed()

        rule.onNode(buttonNamed("Export a backup")).performScrollTo()
        press("Export a backup")
        settings.biometricFailed(EarlierFailure)
        rule.waitForIdle()
        press("Cancel")
        rule.onNode(hasText(EarlierFailure)).assertWhollyDisplayed()
    }

    @Test
    fun `R-FLOW-20 a new question says nothing of what failed before it`() {
        openSettingsAfterAFailure()
        press("Change passphrase")
        rule.onNode(textFieldNamed("Current passphrase")).assertExists()
        rule.onNode(hasText(EarlierFailure, substring = true)).assertDoesNotExist()
    }
}
