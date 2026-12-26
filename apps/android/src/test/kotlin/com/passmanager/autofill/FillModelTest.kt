package com.passmanager.autofill

import android.view.View
import androidx.compose.ui.graphics.Color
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
import com.passmanager.session.LastFailure
import com.passmanager.session.VaultAccess
import com.passmanager.tools.HeldWorker
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.components.BrandMark
import com.passmanager.vault.UnlockResult
import com.passmanager.vault.VaultSession
import com.passmanager.vault.VaultSessionHolder
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which login a page is given, and what has to happen first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class FillModelTest {

    private val application = RuntimeEnvironment.getApplication()
    private val vaultFile get() = File(application.filesDir, "vault.pmvault")
    private val worker = HeldWorker()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val sessions = holder()
    private val failure = LastFailure()
    private val access = VaultAccess(sessions, failure, scope, worker, onReplaced = {})

    private val signIn = form(LoginForm.Kind.SignIn)
    private val signUp = form(LoginForm.Kind.SignUp, boxes = 2)

    /** Every username and password the form was given. */
    private val filled = mutableListOf<Pair<String, String>>()

    /** Runs as the form is filled. */
    private var whenFilled = {}

    @AfterTest
    fun end() {
        sessions.lock()
        scope.cancel()
    }

    private fun holder() = VaultSessionHolder(
        vaultFiles(application),
        AndroidBlobFileStore(application),
        AndroidFreshnessRecord(application),
    )

    /** A form of example.com that asks for a password [boxes] times. */
    private fun form(kind: LoginForm.Kind, boxes: Int = 1, limit: Int? = null) = LoginForm(
        "example.com",
        username = View(application).autofillId,
        passwords = List(boxes) { View(application).autofillId },
        kind = kind,
        limit = limit,
    )

    private fun item(payload: ItemPayload) = VaultItem(ItemId.random(), createdAt = 1, updatedAt = 1, payload)

    private fun login(title: String, address: String, username: String = "ayse") =
        item(ItemPayload.Login(title, username = username, address = address, password = SecretText.of("hunter2")))

    /** The model of a page with [form], over an open vault that holds [saved]. */
    private fun page(vararg saved: VaultItem, form: LoginForm = signIn): FillModel {
        resetAppStorage(application)
        sessions.open(Secret.ofUtf8(Passphrase).use { sessions.create(it, FloorCost) }, sessions.ticket())
        assertNotNull(sessions.session).save { saved.toList() }
        val logo = BrandMark(vector = null, light = Color.Red, dark = Color.Red, own = 0)
        val model = FillModel(
            access,
            form,
            siteName = { null },
            marksOf = { logins -> logins.associate { it.id to logo } },
        ) { filling ->
            filled += filling.username to filling.password.reveal { it }
            whenFilled()
        }
        model.load()
        worker.work()
        return model
    }

    /** The application, open beside the browser on the same vault. */
    private fun inTheApplication(change: VaultSession.() -> Unit) {
        val opened = Secret.ofUtf8(Passphrase).use { holder().unlock(it) }
        val session = assertIs<UnlockResult.Unlocked>(opened).session
        session.change()
        session.lock()
    }

    /** What the list's button leads to, whatever the page was shown first. */
    private fun FillModel.newAccount(): NewAccount {
        startNew()
        worker.work()
        return assertNotNull(account.draft)
    }

    private fun FillModel.save() {
        account.save()
        worker.work()
    }

    /** Makes a new account with [username], which a saved login has, up to the question that raises. */
    private fun FillModel.saveAgain(username: String = "ayse") {
        val draft = newAccount()
        draft.username = username
        draft.password = NewPassword
        save()
        assertNotNull(account.same, "nothing was asked")
    }

    /** Saves the new account while nothing can be created in the vault's directory, as on a full disk. */
    private fun FillModel.saveWithoutRoom() {
        application.filesDir.setWritable(false)
        try {
            account.save()
            worker.work()
        } finally {
            application.filesDir.setWritable(true)
        }
    }

    private fun titles(items: List<VaultItem>) = items.map { it.payload.title }

    private fun VaultItem.credentials() = (payload as ItemPayload.Login).run { username to password.reveal { it } }

    @Test
    fun `R-AUTOFILL-03 only logins of the page's own site are offered`() {
        val model = page(
            login("With www", "https://www.example.com/login"),
            login("Exact", "example.com"),
            login("Below", "https://login.example.com"),
            login("Above", "https://com"),
            login("Longer", "https://example.com.evil.net"),
            login("Lookalike", "https://examp1e.com"),
            login("No address", ""),
            item(ItemPayload.Note("example.com", notes = SecretText.of("example.com"))),
        )

        assertEquals(listOf("Exact", "With www"), titles(model.matches))
    }

    @Test
    fun `R-FLOW-15 the logins of a page are listed in the order of the vault's own list`() {
        val model = page(*listOf("Mail 12", "Mail 9", "mail 2").map { login(it, "https://example.com") }.toTypedArray())

        assertEquals(listOf("mail 2", "Mail 9", "Mail 12"), titles(model.matches))
    }

    @Test
    fun `R-AUTOFILL-03 a space around a saved address does not hide the login`() {
        assertEquals(listOf("Pasted"), titles(page(login("Pasted", " https://example.com\n")).matches))
    }

    @Test
    fun `R-AUTOFILL-03 capitals in a saved address do not hide the login`() {
        assertEquals(listOf("Shouted"), titles(page(login("Shouted", "HTTPS://WWW.Example.COM/Login")).matches))
    }

    @Test
    fun `R-AUTOFILL-03 a login of the page's site is filled without a question`() {
        val model = page(login("Own", " Example.com "))

        model.choose(model.matches.single())
        worker.work()

        assertEquals(listOf("ayse" to "hunter2"), filled)
    }

    @Test
    fun `R-AUTOFILL-04 another site's login waits for a yes`() {
        val other = login("Bank", "https://bank.example")
        val model = page(other)

        model.choose(other)
        worker.work()

        assertEquals(other, model.asking)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-04 a login without an address waits for a yes`() {
        val other = login("Nowhere", " ")
        val model = page(other)

        model.choose(other)
        worker.work()

        assertEquals(other, model.asking)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-04 a login tapped just before is not filled while another site's waits for a yes`() {
        val own = login("Own", "https://example.com")
        val other = login("Bank", "https://bank.example")
        val model = page(own, other)

        model.choose(own)
        model.choose(other)
        worker.work()

        assertEquals(other, model.asking)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-04 another site's login is filled after a yes`() {
        val other = login("Bank", "https://bank.example")
        val model = page(other)
        model.choose(other)

        model.confirm()
        worker.work()

        assertEquals(listOf("ayse" to "hunter2"), filled)
    }

    @Test
    fun `R-AUTOFILL-04 a refused login fills nothing`() {
        val other = login("Bank", "https://bank.example")
        val model = page(other)
        model.choose(other)

        model.refuse()
        // A late second tap, on the sheet that is closing.
        model.confirm()
        worker.work()

        assertEquals(emptyList(), filled)
        assertNull(model.asking)
    }

    @Test
    fun `R-AUTOFILL-04 a login moved to another site meanwhile waits for a yes`() {
        val own = login("Own", "https://example.com")
        val model = page(own)
        inTheApplication { save(own.copy(payload = (own.payload as ItemPayload.Login).copy(address = "https://bank.example"))) }

        model.choose(own)
        worker.work()

        assertEquals("https://bank.example", model.asking?.address)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-04 a search finds another site's login and nothing but logins`() {
        val model = page(login("Bank of tests", "https://bank.example"), item(ItemPayload.Bank("Bank account")))

        model.query = "bank"
        worker.work()

        assertEquals(listOf("Bank of tests"), titles(model.found))
    }

    @Test
    fun `R-AUTOFILL-07 a form that asks for the new password twice is offered its own login first`() {
        val model = page(login("Own", "https://example.com"), form = signUp)

        assertEquals(listOf("Own"), titles(model.matches))
        assertNull(model.account.draft)
    }

    @Test
    fun `R-AUTOFILL-03 a page with one new-password box is offered its own login first`() {
        val model = page(login("Own", "https://example.com"), form = form(LoginForm.Kind.SignUp))

        assertEquals(listOf("Own"), titles(model.matches))
        assertNull(model.account.draft)
    }

    @Test
    fun `R-AUTOFILL-07 a sign-up form without a saved login starts with a new account`() {
        for (boxes in 1..2) {
            val model = page(login("Bank", "https://bank.example"), form = form(LoginForm.Kind.SignUp, boxes))

            assertNotNull(model.account.draft, "password boxes: $boxes")
        }
    }

    @Test
    fun `R-AUTOFILL-07 the entry is in the vault before the form is filled`() {
        val onDisk = mutableListOf<Pair<String, String>>()
        whenFilled = { inTheApplication { items.mapTo(onDisk) { it.credentials() } } }
        val model = page(form = signUp)
        assertNotNull(model.account.draft).username = "ayse"

        model.account.save()
        worker.work()

        assertEquals("ayse", filled.single().first)
        assertEquals(filled, onDisk)
    }

    @Test
    fun `R-AUTOFILL-07 a save that failed fills nothing and keeps what was typed`() {
        val model = page(form = signUp)
        assertNotNull(model.account.draft).run {
            username = "ayse"
            password = "plum-orbit-candle"
        }

        model.saveWithoutRoom()

        assertEquals(emptyList(), filled)
        assertNotNull(model.failureMessage, "the refused save reported nothing")
        val draft = assertNotNull(model.account.draft)
        assertEquals("ayse" to "plum-orbit-candle", draft.username to draft.password)
    }

    @Test
    fun `R-AUTOFILL-07 a new account is saved when it is tried again after a failure`() {
        val model = page(form = signUp)
        model.saveWithoutRoom()

        model.account.save()
        worker.work()

        assertEquals(1, filled.size)
        assertEquals(1, assertNotNull(sessions.session).items.size)
    }

    @Test
    fun `R-AUTOFILL-07 saving twice makes one entry`() {
        val model = page(form = signUp)

        repeat(2) { model.account.save() }
        worker.work()
        assertEquals(1, filled.size, "a second tap saved again while the first was under way")

        assertNotNull(model.account.draft).password = NewPassword
        model.save()
        // The entry it made is not in its own way: that one is changed, to what is typed by now.
        assertEquals("" to NewPassword, filled.last())
        inTheApplication { assertEquals(listOf("" to NewPassword), items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-07 the new entry matches the page it was made on`() {
        val model = page(form = signUp)
        model.save()

        model.load()
        worker.work()

        assertEquals(listOf("example.com"), titles(model.matches))
    }

    @Test
    fun `R-AUTOFILL-07 the form is given what was saved when something else is typed meanwhile`() {
        val model = page(form = signUp)
        val draft = assertNotNull(model.account.draft)
        draft.password = "plum-orbit-candle"

        model.account.save()
        draft.password = "typed too late"
        worker.work()

        assertEquals(listOf("" to "plum-orbit-candle"), filled)
        inTheApplication { assertEquals(filled, items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-07 a new account is kept on screen while it is being saved`() {
        val model = page(form = signUp)

        model.account.save()
        model.account.cancel()

        assertNotNull(model.account.draft)
    }

    @Test
    fun `R-AUTOFILL-07 what was typed stays when an earlier tap on New login is answered after it`() {
        val model = page()
        repeat(2) { model.startNew() }
        worker.runNewest()
        assertNotNull(model.account.draft).username = "ayse"

        worker.work()

        assertEquals("ayse", model.account.draft?.username)
    }

    @Test
    fun `R-FLOW-10 a failure on the list does not follow the owner to a new account`() {
        val model = page()
        failure.say("That login is no longer in the vault.")

        model.newAccount()

        assertNull(model.failureMessage)
    }

    @Test
    fun `R-FLOW-10 the failure of a new account does not follow the owner to the list`() {
        val model = page(form = signUp)
        model.saveWithoutRoom()
        assertNotNull(model.failureMessage, "nothing failed")

        model.account.cancel()

        assertNull(model.failureMessage)
    }

    @Test
    fun `R-FLOW-08 an account without a password is not saved`() {
        val model = page(form = signUp)
        assertNotNull(model.account.draft).password = " "

        model.account.save()
        worker.work()

        assertEquals(emptyList(), assertNotNull(sessions.session).items)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-FLOW-08 a page that asks for a username is not given an account without one`() {
        val model = page(form = form(LoginForm.Kind.SignIn, boxes = 0))
        model.newAccount().run {
            username = " "
            password = NewPassword
        }

        model.save()

        assertEquals(emptyList(), assertNotNull(sessions.session).items)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-15 a password is drawn no longer than the page takes`() {
        val drawn = listOf(8, 12, 200).associateWith { limit ->
            page(form = form(LoginForm.Kind.SignUp, boxes = 2, limit)).account.draft?.password?.length
        }

        assertEquals(mapOf(8 to 8, 12 to 12, 200 to PasswordRecipe.DefaultLength), drawn)
    }

    @Test
    fun `R-AUTOFILL-15 a password is left empty where the page takes fewer than eight`() {
        val model = page(form = form(LoginForm.Kind.SignUp, boxes = 2, limit = 7))

        assertEquals("", assertNotNull(model.account.draft).password)
    }

    @Test
    fun `R-AUTOFILL-15 a password longer than the page takes is not saved`() {
        for (kind in LoginForm.Kind.entries) {
            val model = page(form = form(kind, limit = NewPassword.length - 1))
            model.newAccount().password = NewPassword

            model.save()

            assertEquals(emptyList(), assertNotNull(sessions.session).items, "$kind")
            assertEquals(emptyList(), filled, "$kind")
        }
    }

    @Test
    fun `R-AUTOFILL-15 a password just as long as the page takes is saved and filled whole`() {
        val model = page(form = form(LoginForm.Kind.SignUp, limit = NewPassword.length))
        assertNotNull(model.account.draft).password = NewPassword

        model.save()

        assertEquals(listOf("" to NewPassword), filled)
        inTheApplication { assertEquals(filled, items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-15 a saved password longer than the page takes is not filled into a sign-up form`() {
        val own = login("Own", "https://example.com")
        val model = page(own, form = form(LoginForm.Kind.SignUp, limit = 6))

        model.choose(own)
        worker.work()

        assertEquals(emptyList(), filled)
        assertEquals("This page takes at most 6 characters, and the saved password is longer.", model.failureMessage)
        assertEquals(listOf("Own"), titles(model.matches))
    }

    @Test
    fun `R-AUTOFILL-15 a saved password just as long as the page takes is filled into a sign-up form`() {
        val own = login("Own", "https://example.com")
        val model = page(own, form = form(LoginForm.Kind.SignUp, limit = 7))

        model.choose(own)
        worker.work()

        assertEquals(listOf("ayse" to "hunter2"), filled)
    }

    @Test
    fun `R-AUTOFILL-15 a saved password longer than the page takes is filled into a sign-in form`() {
        val own = login("Own", "https://example.com")
        val model = page(own, form = form(LoginForm.Kind.SignIn, limit = 6))

        model.choose(own)
        worker.work()

        assertEquals(listOf("ayse" to "hunter2"), filled)
    }

    @Test
    fun `R-AUTOFILL-14 a second account with a saved username asks before it writes`() {
        val saved = login("GitHub", "https://www.example.com/login")
        val model = page(saved, form = signUp)
        // Sites take a username for the same one in capitals, and drop a space around it.
        model.newAccount().username = " AYSE "
        val before = vaultFile.readBytes()

        model.save()

        assertEquals(saved, model.account.same)
        assertEquals(emptyList(), filled)
        assertContentEquals(before, vaultFile.readBytes())
    }

    @Test
    fun `R-AUTOFILL-14 a login the application added meanwhile is asked about`() {
        val model = page(form = signUp)
        assertNotNull(model.account.draft).username = "ayse"
        val added = login("GitHub", "https://example.com")
        inTheApplication { save(added) }

        model.save()

        assertEquals(added.id, model.account.same?.id)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-14 a yes changes the saved password and nothing else`() {
        val login = ItemPayload.Login(
            "GitHub",
            notes = SecretText.of("two keys"),
            username = "Ayse",
            address = "https://www.example.com/login",
            password = SecretText.of("hunter2"),
        )
        val saved = item(login)
        val model = page(saved, form = signUp)
        model.saveAgain(username = "ayse ")

        model.account.replace()
        worker.work()

        assertEquals(listOf("Ayse" to NewPassword), filled)
        inTheApplication {
            val now = items.single()
            assertTrue(now.updatedAt > saved.updatedAt, "it does not count as changed")
            val expected = login.copy(password = SecretText.of(NewPassword))
            assertEquals(saved.copy(updatedAt = now.updatedAt, payload = expected), now)
        }
    }

    @Test
    fun `R-AUTOFILL-14 a refused question leads back to the form as it was`() {
        val model = page(login("GitHub", "https://example.com"), form = signUp)
        model.saveAgain()

        model.account.keep()
        // A late second tap, on the sheet that is closing.
        model.account.replace()
        worker.work()

        assertNull(model.account.same)
        assertEquals("ayse" to NewPassword, model.account.draft?.run { username to password })
        assertEquals(emptyList(), filled)
        inTheApplication { assertEquals(listOf("ayse" to "hunter2"), items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-14 another username makes another entry`() {
        // The other site's login has it, and that is another account.
        val own = login("GitHub", "https://example.com")
        val model = page(own, login("Bank", "https://bank.example", username = "mehmet"), form = signUp)
        model.newAccount().username = "mehmet"

        model.save()

        assertNull(model.account.same)
        assertEquals(1, filled.size)
        assertEquals(3, assertNotNull(sessions.session).items.size)
    }

    @Test
    fun `R-AUTOFILL-14 a login without a username is not added beside one that has one`() {
        // A reset page: it has no username box that would remind of the name.
        val reset = LoginForm("example.com", username = null, signUp.passwords, LoginForm.Kind.SignUp)
        val saved = login("GitHub", "https://www.example.com/login")
        val model = page(saved, form = reset)
        val draft = model.newAccount()
        draft.username = " "
        val before = vaultFile.readBytes()

        model.save()

        assertContentEquals(before, vaultFile.readBytes())
        assertEquals(emptyList(), filled)
        assertNull(model.account.same)

        draft.username = "ayse"
        model.save()

        assertEquals(saved, model.account.same)
    }

    @Test
    fun `R-AUTOFILL-14 a login without a username is not asked about where another one has a username`() {
        // The question would be about the nameless one, and a hasty yes would cost its password.
        val nameless = login("GitHub (old)", "https://example.com", username = "")
        val model = page(login("GitHub", "https://example.com"), nameless, form = signUp)
        val draft = model.newAccount()
        val before = vaultFile.readBytes()

        model.save()

        assertNull(model.account.same)
        assertTrue(model.account.lacksUsername(draft), "the username is not named as missing")
        assertEquals(emptyList(), filled)
        assertContentEquals(before, vaultFile.readBytes())
    }

    @Test
    fun `R-AUTOFILL-14 a login without a username is added where the site has no login`() {
        val model = page(login("Bank", "https://bank.example"), form = signUp)
        model.newAccount()

        model.save()

        assertEquals(1, filled.size)
        inTheApplication { assertEquals(listOf("ayse", ""), items.map { it.credentials().first }) }
    }

    @Test
    fun `R-AUTOFILL-14 the usernames saved for the site are offered first`() {
        val elsewhere = listOf("ayse", "ayse", "zeynep", "zeynep", "can", "can")
            .map { login("Bank", "https://bank.example", username = it) }
        val own = listOf("mehmet", "ayse").map { login("GitHub", "https://example.com", username = it) }
        val model = page(*(elsewhere + own).toTypedArray(), form = signUp)

        assertEquals(listOf("mehmet", "ayse", "zeynep"), model.newAccount().usernames)
    }

    @Test
    fun `R-AUTOFILL-14 a login that changed while the question was up gets the password and keeps its other changes`() {
        val saved = login("GitHub", "https://example.com")
        val model = page(saved, form = signUp)
        model.saveAgain()
        val changed = (saved.payload as ItemPayload.Login).copy(title = "GitHub (work)", notes = SecretText.of("two keys"))
        inTheApplication { save(saved.copy(payload = changed)) }

        model.account.replace()
        worker.work()

        inTheApplication {
            val now = items.single().payload as ItemPayload.Login
            val texts = listOf(now.title, now.notes.reveal { it }, now.password.reveal { it })
            assertEquals(listOf("GitHub (work)", "two keys", NewPassword), texts)
        }
    }

    @Test
    fun `R-AUTOFILL-14 a login given another username while the question was up keeps its password`() {
        val saved = login("GitHub", "https://example.com")
        val model = page(saved, form = signUp)
        model.saveAgain()
        val renamed = (saved.payload as ItemPayload.Login).copy(username = "mehmet")
        inTheApplication { save(saved.copy(payload = renamed)) }

        model.account.replace()
        worker.work()

        val kept = listOf("mehmet" to "hunter2", "ayse" to NewPassword)
        inTheApplication { assertEquals(kept, items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-14 a yes is not taken for another login when the one it was about is gone`() {
        val saved = login("GitHub", "https://example.com")
        val model = page(saved, form = signUp)
        model.saveAgain()
        val other = login("GitHub (work)", "https://example.com")
        inTheApplication {
            delete(saved.id, now = 2)
            save(other)
        }

        model.account.replace()
        worker.work()

        assertEquals(other.id, model.account.same?.id)
        assertEquals(emptyList(), filled)
        inTheApplication { assertEquals(listOf("ayse" to "hunter2"), items.map { it.credentials() }) }
    }

    @Test
    fun `R-AUTOFILL-14 the question goes with the account when that is left`() {
        val model = page(login("GitHub", "https://example.com"), form = signUp)
        model.saveAgain()

        model.account.cancel()

        assertNull(model.account.same)
    }

    @Test
    fun `R-AUTOFILL-08 an account left half way is not saved`() {
        val model = page(form = signUp)
        assertNotNull(model.account.draft).username = "ayse"

        model.account.cancel()
        // A late tap, on the form that is going away.
        model.account.save()
        worker.work()

        assertEquals(emptyList(), assertNotNull(sessions.session).items)
        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-08 a new account fills nothing when the vault is locked before it is written`() {
        val model = page(form = signUp)

        model.account.save()
        sessions.lock()
        worker.work()

        assertEquals(emptyList(), filled)
        inTheApplication { assertEquals(emptyList(), items) }
    }

    @Test
    fun `R-AUTOFILL-08 two taps on a login fill once`() {
        val model = page(login("Own", "https://example.com"))

        repeat(2) { model.choose(model.matches.single()) }
        worker.work()

        assertEquals(1, filled.size)
    }

    @Test
    fun `R-AUTOFILL-08 a login tapped just before New login is not filled`() {
        val model = page(login("Own", "https://example.com"))

        model.choose(model.matches.single())
        model.newAccount()

        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-08 a new account does not come up when a login was tapped after it`() {
        val model = page(login("Own", "https://example.com"))

        model.startNew()
        model.choose(model.matches.single())
        worker.work()

        assertNull(model.account.draft)
        assertEquals(1, filled.size)
    }

    @Test
    fun `R-AUTOFILL-08 a login read after the vault was locked fills nothing`() {
        val model = page(login("Own", "https://example.com"))

        model.choose(model.matches.single())
        sessions.lock()
        worker.work()

        assertEquals(emptyList(), filled)
    }

    @Test
    fun `R-AUTOFILL-08 a login deleted meanwhile fills nothing`() {
        val own = login("Own", "https://example.com")
        val model = page(own)
        inTheApplication { delete(own.id, now = 2) }

        model.choose(own)
        worker.work()

        assertEquals(emptyList(), filled)
        assertEquals("That login is no longer in the vault.", model.failureMessage)
        assertEquals(emptyList(), model.matches)
    }

    @Test
    fun `R-AUTOFILL-08 nothing of the vault is held after a lock`() {
        val other = login("Bank", "https://bank.example")
        val model = page(login("Own", "https://example.com"), other)
        model.query = "bank"
        worker.work()
        model.choose(other)

        sessions.lock()

        assertEquals(emptyList(), model.matches + model.found + listOfNotNull(model.asking))
        assertEquals("", model.query + model.answered)
    }

    @Test
    fun `R-AUTOFILL-08 a new account is dropped at a lock`() {
        val model = page(login("GitHub", "https://example.com"), form = signUp)
        model.saveAgain()

        sessions.lock()

        assertNull(model.account.draft)
        assertNull(model.account.same)
    }

    @Test
    fun `R-ICON-08 the logos of the logins offered to a page are dropped at a lock`() {
        // Another site's: a search can offer any of them.
        val other = login("Bank", "https://bank.example")
        val model = page(other)
        assertNotNull(model.markOf(other), "it had no logo while the vault was open")

        sessions.lock()

        assertNull(model.markOf(other))
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        const val NewPassword = "plum-orbit-candle"
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
