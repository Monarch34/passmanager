package com.passmanager.ui.screens

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.passmanager.app.AppModel
import com.passmanager.app.AutofillViewModel
import com.passmanager.app.create
import com.passmanager.app.save
import com.passmanager.autofill.FillScreen
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.SaveScreen
import com.passmanager.autofill.Typed
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.robots.buttonNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.takeInsets
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.unlock.LockScreen
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The lists over a browser, longer than the screen, beside what the phone takes of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutofillEdgesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val application = RuntimeEnvironment.getApplication()

    /** Shows [screen] over an open vault with more logins of example.com than fit. */
    private fun show(open: () -> AutofillViewModel, screen: @Composable (AutofillViewModel) -> Unit) {
        resetAppStorage(application)
        val cost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
        val app = AppModel(application, Dispatchers.Unconfined, createCost = cost)
        app.create(Passphrase)
        repeat(15) { app.save(login(number = it + 1)) }
        app.lock()
        val model = open()
        model.unlockModel.unlock(Passphrase)
        rule.setContent {
            PassManagerTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { screen(model) }
            }
        }
    }

    private fun login(number: Int) = VaultItem(
        ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        ItemPayload.Login(
            "Login $number",
            username = "user$number",
            address = "example.com",
            password = SecretText.of("hunter2"),
        ),
    )

    private fun showLoginsToFill() {
        val username = View(application).autofillId
        val form = LoginForm("example.com", username, passwords = emptyList(), LoginForm.Kind.SignIn)
        show({ AutofillViewModel(application, form, Dispatchers.Unconfined) }) {
            FillScreen(assertNotNull(it.fillModel), onClose = {})
        }
    }

    private fun showLoginsToChange() {
        val typed = Typed("example.com", "ayse", SecretText.of("plum-orbit-candle"), old = SecretText.Empty)
        show({ AutofillViewModel(application, null, Dispatchers.Unconfined, PendingSave.hold(typed)) }) {
            SaveScreen(assertNotNull(it.saveModel), onClose = {})
        }
    }

    /** The lightest there is from [from] to [to] above the bottom of the screen: words, in the dark theme. */
    private fun PixelMap.lightest(from: Dp, to: Dp): Float {
        val rows = with(rule.density) { height - to.roundToPx() until height - from.roundToPx() }
        return rows.maxOf { y -> (0 until width).maxOf { x -> this[x, y].luminance() } }
    }

    private fun assertDimmedUnderButtons() {
        rule.takeInsets { px ->
            setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(Buttons)))
            setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, px(Buttons)))
        }
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val under = pixels.lightest(from = 0.dp, to = Buttons)
        val above = pixels.lightest(from = Buttons, to = Buttons * 2)
        assertTrue(above > 0.3f, "nothing is written above the buttons: $above")
        assertTrue(under < 0.1f, "what is written under the buttons is $under light")
    }

    private fun assertClearOfTheSides() {
        rule.takeInsets { px ->
            setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, px(Buttons), 0))
            setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(px(Camera), 0, 0, 0))
        }
        val row = rule.onNode(buttonNamed("Login 1")).getUnclippedBoundsInRoot()
        assertTrue(row.left >= Camera, "the login is under the camera")
        assertTrue(row.right <= Width - Buttons, "the login is under the buttons")
    }

    @Test
    fun `R-ACCESS-09 the logins to fill are dimmed under the navigation buttons`() {
        showLoginsToFill()
        assertDimmedUnderButtons()
    }

    @Test
    fun `R-ACCESS-09 the logins to change are dimmed under the navigation buttons`() {
        showLoginsToChange()
        assertDimmedUnderButtons()
    }

    @Test
    fun `R-FLOW-30 no login to fill lies under the navigation buttons or the camera`() {
        showLoginsToFill()
        assertClearOfTheSides()
    }

    @Test
    fun `R-FLOW-30 no login to change lies under the navigation buttons or the camera`() {
        showLoginsToChange()
        assertClearOfTheSides()
    }

    @Test
    fun `R-AUTOFILL-08 the lock screen scrolls between Close and the keyboard in the largest text`() {
        resetAppStorage(application)
        val form = LoginForm("example.com", View(application).autofillId, passwords = emptyList(), LoginForm.Kind.SignIn)
        val model = AutofillViewModel(application, form, Dispatchers.Unconfined)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                PassManagerTheme(dark = true) { LockScreen(model.unlockModel, onClose = {}) }
            }
        }
        rule.takeInsets { px ->
            setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(Status), 0, 0))
            setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(Keyboard)))
            setVisible(WindowInsetsCompat.Type.ime(), true)
        }

        val unlock = rule.onNode(buttonNamed("Unlock")).performScrollTo().getUnclippedBoundsInRoot()
        assertTrue(unlock.bottom <= Height - Keyboard, "the button is behind the keyboard")
        val title = rule.onNode(hasText("Vault locked")).performScrollTo().getUnclippedBoundsInRoot()
        val close = rule.onNode(buttonNamed("Close")).getUnclippedBoundsInRoot()
        assertTrue(close.top >= Status, "Close is under the clock")
        assertTrue(title.top >= close.bottom, "the title is under Close")
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        val Width = 360.dp
        val Height = 640.dp
        val Status = 24.dp
        val Keyboard = 300.dp
        val Camera = 40.dp
        val Buttons = 48.dp
    }
}
