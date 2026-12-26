package com.passmanager.unlock

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.passmanager.app.AppModel
import com.passmanager.app.create
import com.passmanager.flows.AppHost
import com.passmanager.robots.buttonNamed
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.SheetConfirm
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.security.Provider
import java.security.Security
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TestPassphrase = "correct horse battery staple"

/** What the lock screen does by itself, and what it asks before it deletes everything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LockScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private var asked = 0

    private val screen = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private fun screenGoesTo(state: Lifecycle.State) {
        rule.runOnUiThread { screen.lifecycle.currentState = state }
        rule.waitForIdle()
    }

    /** The lock screen's prompt, on a screen that stands at [state]. */
    private fun promptOn(state: Lifecycle.State) {
        screenGoesTo(state)
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides screen) { OnEachArrival { asked++ } }
        }
        rule.waitForIdle()
    }

    @Test
    fun `R-FLOW-17 the fingerprint is not asked for while the application is out of sight`() {
        promptOn(Lifecycle.State.CREATED)
        assertEquals(0, asked)
    }

    @Test
    fun `R-FLOW-17 the fingerprint is asked for each time the application comes back`() {
        promptOn(Lifecycle.State.CREATED)
        repeat(2) {
            screenGoesTo(Lifecycle.State.RESUMED)
            screenGoesTo(Lifecycle.State.CREATED)
        }
        assertEquals(2, asked)
    }

    @Test
    fun `R-FLOW-17 the fingerprint is not asked for again when something only covered the application`() {
        promptOn(Lifecycle.State.RESUMED)
        screenGoesTo(Lifecycle.State.STARTED)
        screenGoesTo(Lifecycle.State.RESUMED)
        assertEquals(1, asked)
    }

    private fun locked(before: () -> Unit = {}): AppHost = AppHost(rule).apply {
        model.create(TestPassphrase)
        model.lock()
        before()
        launch()
    }

    @Test
    fun `R-FLOW-18 the keyboard's own key unlocks when the passphrase is typed`() {
        val app = locked()
        rule.onNode(textFieldNamed("Passphrase")).performTextReplacement(TestPassphrase)

        rule.onNode(textFieldNamed("Passphrase")).performImeAction()
        rule.waitForIdle()

        assertEquals(AppModel.Phase.Unlocked, app.model.phase)
    }

    @Test
    fun `R-FLOW-18 the keyboard's own key creates the vault when both passphrases are typed`() {
        val app = AppHost(rule).apply { launch() }
        rule.onNode(textFieldNamed("Passphrase")).performScrollTo().performTextReplacement(TestPassphrase)
        rule.onNode(textFieldNamed("Confirm passphrase")).performScrollTo().performTextReplacement(TestPassphrase)

        rule.onNode(textFieldNamed("Confirm passphrase")).performImeAction()
        rule.waitForIdle()

        assertEquals(AppModel.Phase.Unlocked, app.model.phase)
    }

    @Test
    fun `R-FLOW-41 a wrong passphrase is said at the field it was typed into`() {
        locked()
        rule.onNode(textFieldNamed("Passphrase")).performTextReplacement("not this one at all")
        rule.onNode(textFieldNamed("Passphrase")).performImeAction()

        val refused = SemanticsMatcher.expectValue(SemanticsProperties.Error, "That passphrase doesn't open this vault.")
        rule.onNode(textFieldNamed("Passphrase") and refused).assertExists()
        rule.onAllNodes(hasText("That passphrase doesn't open this vault.")).assertCountEquals(1)
    }

    @Test
    fun `R-ACCESS-11 a button that says what is under way can be read in both themes`() {
        rule.setContent {
            Column {
                for (dark in listOf(false, true)) PassManagerTheme(dark) {
                    PrimaryButton("Unlock", {}, busy = "Unlocking…")
                    Row(Modifier.height(56.dp)) { SheetConfirm("Export", {}, busy = "Working…") }
                    Row(Modifier.height(56.dp)) { SheetConfirm("Replace", {}, destructive = true, busy = "Saving…") }
                }
            }
        }
        for (words in listOf("Unlocking…", "Working…", "Saving…")) for (theme in 0..1) {
            val button = rule.onAllNodes(buttonNamed(words))[theme].assertIsNotEnabled().captureToImage().toPixelMap()
            // Away from the corners, where the page shows.
            val light = (button.width / 8 until button.width * 7 / 8).map { button[it, button.height / 2].luminance() }
            val contrast = (light.max() + 0.05f) / (light.min() + 0.05f)
            assertTrue(contrast >= 4.5f, "$words is read at $contrast:1")
        }
    }

    private fun forgotten(typed: String, biometrics: Boolean = false) {
        rule.setContent { ForgottenSheet(biometrics, onDelete = {}, onCancel = {}) }
        rule.onNode(textFieldNamed("Type “delete” to delete it")).performScrollTo().performTextReplacement(typed)
    }

    @Test
    fun `R-FLOW-19 the vault can not be deleted before the word is typed`() {
        forgotten("delet")
        rule.onNode(buttonNamed("Delete vault")).assertIsNotEnabled()
    }

    @Test
    fun `R-FLOW-19 the vault can be deleted once the word is typed`() {
        forgotten("Delete ")
        rule.onNode(buttonNamed("Delete vault")).assertIsEnabled()
    }

    @Test
    fun `R-FLOW-19 the owner is told that the fingerprint still opens the vault when it does`() {
        forgotten("", biometrics = true)
        rule.onNode(hasText("Your fingerprint or face still opens this vault.", substring = true)).assertExists()
    }

    @Test
    fun `R-FLOW-19 the owner is not told of a fingerprint when none opens the vault`() {
        forgotten("")
        rule.onNode(hasText("fingerprint", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-19 the application's own lock screen leads to the deletion and has nothing to close`() {
        locked()
        rule.onNode(buttonNamed("Forgot your passphrase?")).assertExists()
        rule.onNode(buttonNamed("Close")).assertDoesNotExist()
    }

    /** The lock screen with a key saved for biometrics that can't be used: Robolectric has no Keystore to ask. */
    private fun lockedWithSavedKey(): AppHost {
        val saved = ApplicationProvider.getApplicationContext<Context>().filesDir.resolve("biometric.bin")
        return locked { saved.writeBytes(ByteArray(60)) }.also { rule.waitForIdle() }
    }

    /** Runs [test] with a Keystore that holds nothing, like that of a phone whose screen lock was taken off. */
    private fun withEmptyKeystore(test: () -> Unit) {
        val empty = object : Provider("AndroidKeyStore", 1.0, "") {
            init { put("KeyStore.AndroidKeyStore", "sun.security.provider.JavaKeyStore\$JKS") }
        }
        Security.addProvider(empty)
        try {
            test()
        } finally {
            Security.removeProvider(empty.name)
        }
    }

    @Test
    fun `R-FLOW-19 a fingerprint whose key the phone no longer has is not offered`() = withEmptyKeystore {
        lockedWithSavedKey()
        rule.onNode(buttonNamed("Forgot your passphrase?")).performScrollTo().performClick()

        rule.onNode(buttonNamed("Unlock with biometrics")).assertDoesNotExist()
        rule.onNode(hasText("fingerprint or face still", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `R-FLOW-19 the settings say the fingerprint is off when the phone no longer has its key`() = withEmptyKeystore {
        assertFalse(lockedWithSavedKey().model.settingsModel.biometricsEnabled)
    }

    @Test
    fun `R-FLOW-19 the fingerprint is still offered when the phone only failed to answer once`() {
        lockedWithSavedKey()

        rule.onNode(hasText("discarded", substring = true)).assertDoesNotExist()
        rule.onNode(buttonNamed("Unlock with biometrics")).assertExists()
    }
}
