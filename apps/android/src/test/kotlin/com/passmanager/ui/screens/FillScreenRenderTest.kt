package com.passmanager.ui.screens

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import com.passmanager.app.AppModel
import com.passmanager.app.AutofillViewModel
import com.passmanager.app.create
import com.passmanager.app.failure
import com.passmanager.app.save
import com.passmanager.autofill.FillModel
import com.passmanager.autofill.FillScreen
import com.passmanager.autofill.LoginForm
import com.passmanager.autofill.PendingSave
import com.passmanager.autofill.SaveModel
import com.passmanager.autofill.SaveScreen
import com.passmanager.autofill.Typed
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.design.Palette
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import com.passmanager.flows.resetAppStorage
import com.passmanager.format.VaultDescriptor
import com.passmanager.tools.Phones
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.SemanticsAudit
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The screen a browser's row leads to, once the vault is open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class FillScreenRenderTest {

    private val application = RuntimeEnvironment.getApplication()

    private fun login(title: String, username: String, address: String) = VaultItem(
        ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        ItemPayload.Login(title, username = username, address = address, password = SecretText.of("hunter2")),
    )

    /** A page of [host] that asks for a username, and on the next one for the password. */
    private fun signIn(host: String) =
        LoginForm(host, View(application).autofillId, passwords = emptyList(), kind = LoginForm.Kind.SignIn)

    /** A page of [host] that asks for a new password of at most [limit] characters. */
    private fun signUp(host: String, limit: Int? = null) =
        LoginForm(host, username = null, listOf(View(application).autofillId), LoginForm.Kind.SignUp, limit)

    /** The open fill screen of the page with [form]. */
    private fun page(form: LoginForm): FillModel =
        assertNotNull(opened { AutofillViewModel(application, form, Dispatchers.Unconfined) }.fillModel)

    /** The open screen that saves [username] and [password], typed into a page of [host]. */
    private fun typed(username: String, password: String = "plum-orbit-candle", host: String = "github.com"): SaveModel {
        val typed = Typed(host, username, SecretText.of(password), old = SecretText.Empty)
        val long = login(LongTitle, "a.rather.long.name.for.a.person@a-rather-long-company.example", "https://long.example")
        val screen = opened(long) { AutofillViewModel(application, null, Dispatchers.Unconfined, PendingSave.hold(typed)) }
        return assertNotNull(screen.saveModel)
    }

    /** The screen [make] gives, over an open vault with three logins and [more]. */
    private fun opened(vararg more: VaultItem, make: () -> AutofillViewModel): AutofillViewModel {
        resetAppStorage(application)
        val cost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
        val app = AppModel(application, Dispatchers.Unconfined, createCost = cost)
        app.create(Passphrase)
        assertEquals(AppModel.Phase.Unlocked, app.phase, app.failure)
        app.save(login("GitHub", "ayse", "https://github.com"))
        app.save(login("GitHub (work)", "ayse@example.com", "https://github.com"))
        app.save(login("Demo Bank", "ayse", "https://bank.example"))
        more.forEach { app.save(it) }
        app.lock()
        val screen = make()
        screen.unlockModel.unlock(Passphrase)
        assertEquals(AutofillViewModel.Phase.Open, screen.phase)
        return screen
    }

    /** Every pixel of [content] on the small phone, in the light theme. */
    private fun pixels(content: @Composable () -> Unit): IntArray {
        val picture = ScreenRenderer.render(Phones.first(), dark = false, hasCamera = true, fontScale = 1f, content)
        return IntArray(picture.width * picture.height).also {
            picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height)
        }
    }

    private fun drawAndAudit(name: String, model: FillModel) {
        ScreenRenderer.drawEverywhere(name) { FillScreen(model, onClose = {}) }
        SemanticsAudit.assertAccessible(name) { FillScreen(model, onClose = {}) }
    }

    private fun drawAndAudit(name: String, model: SaveModel) {
        ScreenRenderer.drawEverywhere(name) { SaveScreen(model, onClose = {}) }
        SemanticsAudit.assertAccessible(name) { SaveScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the save screen has a name and a role on every control`() {
        val model = typed("mehmet")
        drawAndAudit("save-list", model)
        ScreenRenderer.drawEverywhere("save-list-huge", fontScale = 2f) { SaveScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the save screen has a name and a role on every control when a change failed`() {
        val model = typed("ayse")
        // As on a full disk: nothing can be created in the vault's directory.
        application.filesDir.setWritable(false)
        try {
            model.confirm()
        } finally {
            application.filesDir.setWritable(true)
        }
        assertNotNull(model.failureMessage)
        drawAndAudit("save-failed", model)
    }

    @Test
    fun `R-ACCESS-01 the question about a saved password has a name and a role on every control`() {
        val model = typed("ayse")
        assertNotNull(model.asking)
        drawAndAudit("save-question", model)
    }

    @Test
    fun `R-ACCESS-01 the question about a saved password has a name and a role on every control when all is long`() {
        val model = typed("mehmet", host = "long.example")
        model.choose(model.matches.single())
        drawAndAudit("save-question-long", model)
        ScreenRenderer.drawEverywhere("save-question-long-huge", fontScale = 2f) { SaveScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the question about a saved username has a name and a role on every control`() {
        val model = typed("zeynep", password = "hunter2")
        model.choose(model.matches.first())
        drawAndAudit("save-question-username", model)
    }

    @Test
    fun `R-ACCESS-01 the new login of a typed password has a name and a role on every control`() {
        val model = typed("ayse", host = "nobody-has-a-login-for.example")
        assertNotNull(model.account.draft)
        drawAndAudit("save-new-login", model)
    }

    @Test
    fun `R-ACCESS-01 the question a typed new login raises has a name and a role on every control`() {
        val model = typed("ayse")
        model.refuse()
        model.startNew()
        model.account.save()
        assertNotNull(model.account.same)
        drawAndAudit("save-new-login-question", model)
        ScreenRenderer.drawEverywhere("save-new-login-question-huge", fontScale = 2f) { SaveScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the fill screen has a name and a role on every control when the site has logins`() =
        drawAndAudit("fill-matches", page(signIn("github.com")))

    @Test
    fun `R-ACCESS-01 the fill screen has a name and a role on every control when the site has none`() =
        drawAndAudit("fill-none", page(signIn("a-rather-long-subdomain.of-a-site.nobody-has-a-login-for.example")))

    @Test
    fun `R-ACCESS-01 the fill screen has a name and a role on every control while a search is shown`() =
        drawAndAudit("fill-search", page(signIn("github.com")).apply { query = "bank" })

    @Test
    fun `R-ACCESS-01 the question about another site has a name and a role on every control`() {
        val model = page(signIn("github.com")).apply { query = "bank" }
        model.choose(model.found.single())
        drawAndAudit("fill-question", model)
    }

    @Test
    fun `R-AUTOFILL-04 the yes to another site has the colour of an answer that can't be taken back`() {
        val model = page(signIn("github.com")).apply { query = "bank" }
        model.choose(model.found.single())
        assertContains(pixels { FillScreen(model, onClose = {}) }, Palette.LIGHT_ERROR.toInt())
    }

    @Test
    fun `R-ACCESS-01 the new account screen has a name and a role on every control`() {
        val model = page(signUp("github.com")).apply { startNew() }
        drawAndAudit("fill-new-account", model)
        ScreenRenderer.drawEverywhere("fill-new-account-huge", fontScale = 2f) { FillScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the new account screen has a name and a role on every control when something is missing`() {
        val model = page(signIn("github.com")).apply { startNew() }
        assertNotNull(model.account.draft).title = ""
        model.account.save()
        drawAndAudit("fill-new-account-gaps", model)
    }

    @Test
    fun `R-ACCESS-01 the new account screen has a name and a role on every control when the username is missing`() {
        val model = page(signUp("github.com")).apply { startNew() }
        model.account.save()
        drawAndAudit("fill-new-account-nameless", model)
    }

    @Test
    fun `R-ACCESS-01 the new account screen has a name and a role on every control when the password is too long`() {
        val model = page(signUp("github.com", limit = 12)).apply { startNew() }
        assertNotNull(model.account.draft).apply {
            username = "mehmet"
            password = Passphrase
        }
        model.account.save()
        drawAndAudit("fill-new-account-too-long", model)
    }

    @Test
    fun `R-ACCESS-01 the question about a saved login has a name and a role on every control`() {
        val model = page(signUp("github.com")).apply { startNew() }
        assertNotNull(model.account.draft).username = "ayse@example.com"
        model.account.save()
        assertNotNull(model.account.same)
        drawAndAudit("fill-new-account-question", model)
        ScreenRenderer.drawEverywhere("fill-new-account-question-huge", fontScale = 2f) { FillScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ACCESS-01 the new account screen has a name and a role on every control when it was not saved`() {
        val model = page(signUp("a-rather-long-subdomain.of-a-site.nobody-has-a-login-for.example"))
        // As on a full disk: nothing can be created in the vault's directory.
        application.filesDir.setWritable(false)
        try {
            model.account.save()
        } finally {
            application.filesDir.setWritable(true)
        }
        assertNotNull(model.failureMessage)
        drawAndAudit("fill-new-account-failed", model)
        ScreenRenderer.drawEverywhere("fill-new-account-failed-huge", fontScale = 2f) { FillScreen(model, onClose = {}) }
    }

    @Test
    fun `R-ICON-03 a login offered to a page wears its site's logo`() {
        val model = page(signIn("github.com"))
        val logo = assertNotNull(model.markOf(model.matches.first()))

        // The logo's own colour, which nothing else on the screen has.
        assertContains(pixels { FillScreen(model, onClose = {}) }, logo.light.toArgb())
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        const val LongTitle = "The savings and loan association of a town with a rather long name, joint account"
    }
}
