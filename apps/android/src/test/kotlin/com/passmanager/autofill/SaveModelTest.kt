package com.passmanager.autofill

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
import org.robolectric.util.ReflectionHelpers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where a password typed into a page of example.com goes, and what has to happen first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class SaveModelTest {

    private val application = RuntimeEnvironment.getApplication()
    private val vaultFile get() = File(application.filesDir, "vault.pmvault")
    private val worker = HeldWorker()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val sessions = holder()
    private val access = VaultAccess(sessions, LastFailure(), scope, worker, onReplaced = {})

    /** The sentences it left with. */
    private val said = mutableListOf<String>()

    /** How many times it had something to show. */
    private var shown = 0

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

    private fun login(
        title: String,
        username: String = "ayse",
        password: String = "hunter2",
        address: String = "https://example.com",
    ) = VaultItem(
        ItemId.random(),
        createdAt = 1,
        updatedAt = 1,
        ItemPayload.Login(title, username = username, address = address, password = SecretText.of(password)),
    )

    /** What becomes of [username] and [password] typed into a page, over an open vault that holds [saved]. */
    private fun typed(
        vararg saved: VaultItem,
        username: String = "ayse",
        password: String = New,
        old: String = "",
    ): SaveModel {
        resetAppStorage(application)
        sessions.open(Secret.ofUtf8(Passphrase).use { sessions.create(it, FloorCost) }, sessions.ticket())
        assertNotNull(sessions.session).save { saved.toList() }
        val logo = BrandMark(vector = null, light = Color.Red, dark = Color.Red, own = 0)
        val model = SaveModel(
            access,
            Typed("example.com", username, SecretText.of(password), SecretText.of(old)),
            siteName = { null },
            marksOf = { logins -> logins.associate { it.id to logo } },
            onDone = { said += it },
        )
        model.load { shown++ }
        worker.work()
        return model
    }

    /** The application, open beside the browser on the same vault. It changes entries it read itself: its lock erases them. */
    private fun inTheApplication(change: VaultSession.() -> Unit) {
        val opened = Secret.ofUtf8(Passphrase).use { holder().unlock(it) }
        val session = assertIs<UnlockResult.Unlocked>(opened).session
        session.change()
        session.lock()
    }

    private fun VaultItem.with(change: ItemPayload.Login.() -> ItemPayload.Login) =
        copy(payload = (payload as ItemPayload.Login).change())

    private fun VaultItem.credentials() = (payload as ItemPayload.Login).run { username to password.reveal { it } }

    private fun assertOnDisk(vararg credentials: Pair<String, String>) =
        inTheApplication { assertEquals(credentials.toList(), items.map { it.credentials() }) }

    private fun SaveModel.titles() = matches.map { it.payload.title }

    private fun SaveModel.agree() {
        confirm()
        worker.work()
    }

    @Test
    fun `R-AUTOFILL-10 a login already in the vault is not added again`() {
        val own = login("GitHub", username = " Ayse", password = New)
        typed(login("Another", username = "mehmet"), own)

        assertEquals(listOf("Already saved in PassManager."), said)
        assertEquals(0, shown)
        assertOnDisk("mehmet" to "hunter2", " Ayse" to New)
    }

    @Test
    fun `R-AUTOFILL-10 a login already in the vault is not added again from a page without a username`() {
        typed(login("GitHub", password = New), username = "")

        assertEquals(listOf("Already saved in PassManager."), said)
        assertEquals(0, shown)
        assertOnDisk("ayse" to New)
    }

    @Test
    fun `R-AUTOFILL-10 a login of another site with what was typed does not count as saved`() {
        val model = typed(login("Bank", password = New, address = "https://bank.example"))

        assertEquals(emptyList(), said)
        assertNotNull(model.account.draft)
    }

    @Test
    fun `R-AUTOFILL-10 another login with the new password does not count as saved while one has the old`() {
        // Two accounts, one password: this page changed the second to what the first has.
        val changed = login("Second", username = "mehmet")
        val model = typed(login("First", password = New), changed, username = "", old = "hunter2")

        assertEquals(emptyList(), said)
        assertEquals(changed, model.asking)
    }

    @Test
    fun `R-AUTOFILL-10 the login with the typed username is asked about at once`() {
        val own = login("GitHub", username = "Ayse ")
        val model = typed(login("Another", username = "mehmet"), own)

        assertEquals(own, model.asking)
        assertEquals(1, shown)
        assertEquals(emptyList(), said)
    }

    @Test
    fun `R-AUTOFILL-10 the login whose password was typed as the old one is asked about at once`() {
        val own = login("GitHub")
        val model = typed(login("Another", username = "mehmet", password = "else"), own, username = "", old = "hunter2")

        assertEquals(own, model.asking)
    }

    @Test
    fun `R-AUTOFILL-10 two logins with the typed old password are listed and neither is asked about`() {
        val model = typed(login("First"), login("Second", username = "mehmet"), username = "", old = "hunter2")

        assertNull(model.asking)
        assertEquals(listOf("First", "Second"), model.titles())
        assertEquals(1, shown)
    }

    @Test
    fun `R-AUTOFILL-10 no login is asked about at once where the username and the old password disagree`() {
        val model = typed(
            login("Third", username = "zeynep", password = "else"),
            login("Changed"),
            login("Named", username = "mehmet", password = "else"),
            username = "mehmet",
            old = "hunter2",
        )

        assertNull(model.asking)
        assertEquals(listOf("Named", "Changed", "Third"), model.titles())
    }

    @Test
    fun `R-AUTOFILL-10 the login with the username and the old password is asked about although another has that password`() {
        val own = login("Own")
        val model = typed(login("Another", username = "mehmet"), own, old = "hunter2")

        assertEquals(own, model.asking)
    }

    @Test
    fun `R-AUTOFILL-10 the login with the typed username is asked about where none has the old password`() {
        val own = login("GitHub", password = "else")
        val model = typed(login("Another", username = "mehmet", password = "other"), own, old = "hunter2")

        assertEquals(own, model.asking)
    }

    @Test
    fun `R-AUTOFILL-10 a login that has the typed password is not listed when no username was typed`() {
        val model = typed(
            login("First", password = New),
            login("Second", username = "mehmet"),
            username = "",
            old = "hunter2",
        )

        assertEquals(listOf("Second"), model.titles())
    }

    @Test
    fun `R-AUTOFILL-10 a page without a username never empties a saved one`() {
        val own = login("First", password = New)
        val model = typed(own, login("Second", username = "mehmet"), username = "", old = "hunter2")

        // Not from the list, which leaves it out.
        model.choose(own)
        model.agree()

        assertOnDisk("ayse" to New, "mehmet" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a login that got the password while its question was up is said to be saved although another has the old`() {
        val own = login("First")
        val model = typed(own, login("Second", username = "mehmet"), username = "", old = "hunter2")
        model.choose(own)
        inTheApplication { save(items.first().with { copy(password = SecretText.of(New)) }) }

        model.agree()

        assertEquals(listOf("Already saved in PassManager."), said)
        assertNull(model.failureMessage)
        assertOnDisk("ayse" to New, "mehmet" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a login without a username is not asked about at once when none was typed`() {
        val model = typed(login("Nameless", username = ""), username = "")

        assertNull(model.asking)
        assertEquals(listOf("Nameless"), model.titles())
    }

    @Test
    fun `R-AUTOFILL-10 a login without a password is not asked about at once when no old one was typed`() {
        assertNull(typed(login("Empty", username = "mehmet", password = "")).asking)
    }

    @Test
    fun `R-AUTOFILL-10 the likely logins come first`() {
        val model = typed(
            login("A", username = "a", password = "else"),
            login("B", username = "b", password = New),
            login("C", username = "c"),
            login("D", password = "else"),
            old = "hunter2",
        )

        assertEquals(listOf("D", "C", "B", "A"), model.titles())
    }

    @Test
    fun `R-AUTOFILL-10 only logins of the page's own site are offered a typed password`() {
        val model = typed(
            login("Own", address = " https://www.example.com/login"),
            login("Below", address = "https://login.example.com"),
        )

        assertEquals(listOf("Own"), model.titles())
    }

    @Test
    fun `R-AUTOFILL-10 a saved password is replaced only after a yes`() {
        val own = login("GitHub", username = "mehmet")
        val model = typed(own)
        val before = vaultFile.readBytes()

        model.choose(own)
        worker.work()
        assertEquals(own, model.asking)
        model.refuse()
        // A late second tap, on the sheet that is closing.
        model.agree()
        assertContentEquals(before, vaultFile.readBytes())
        assertEquals(emptyList(), said)

        model.choose(own)
        model.agree()

        assertEquals(listOf("Saved in PassManager."), said)
        assertOnDisk("mehmet" to New)
    }

    @Test
    fun `R-AUTOFILL-10 replacing changes the password and nothing else`() {
        val own = login("GitHub", username = "Ayse", address = "https://www.example.com/login")
            .with { copy(notes = SecretText.of("two keys")) }
        val another = login("Another", username = "mehmet")

        typed(own, another, password = "şifre 🔑").agree()

        inTheApplication {
            val now = items.first()
            assertTrue(now.updatedAt > own.updatedAt, "it does not count as changed")
            val expected = own.with { copy(password = SecretText.of("şifre 🔑")) }
            assertEquals(listOf(expected.copy(updatedAt = now.updatedAt), another), items)
        }
    }

    @Test
    fun `R-AUTOFILL-10 a login with the typed password gets the typed username after a yes`() {
        val own = login("GitHub", username = "taken", password = New).with { copy(notes = SecretText.of("two keys")) }
        val model = typed(own)
        assertNull(model.asking)
        model.choose(own)
        assertTrue(model.renames(own))
        assertOnDisk("taken" to New)

        model.agree()

        assertEquals(listOf("Saved in PassManager."), said)
        inTheApplication {
            val now = items.single()
            assertEquals(own.with { copy(username = "ayse") }.copy(updatedAt = now.updatedAt), now)
            assertTrue(now.updatedAt > own.updatedAt, "it does not count as changed")
        }
    }

    @Test
    fun `R-AUTOFILL-10 a login given another title while the question was up keeps it`() {
        val own = login("GitHub")
        val model = typed(own)
        inTheApplication { save(items.single().with { copy(title = "GitHub (work)") }) }

        model.agree()

        val expected = own.with { copy(title = "GitHub (work)", password = SecretText.of(New)) }
        inTheApplication { assertEquals(expected.payload, items.single().payload) }
    }

    @Test
    fun `R-AUTOFILL-10 a login given another password while the question was up is asked about again`() {
        val model = typed(login("GitHub"))
        inTheApplication { save(items.single().with { copy(password = SecretText.of("newer still")) }) }

        model.agree()

        assertEquals("ayse" to "newer still", model.asking?.credentials())
        assertEquals(emptyList(), said)
        assertOnDisk("ayse" to "newer still")
        model.agree()
        assertOnDisk("ayse" to New)
    }

    @Test
    fun `R-AUTOFILL-10 a login given another username while the question was up is asked about again`() {
        val model = typed(login("GitHub"))
        inTheApplication { save(items.single().with { copy(username = "mehmet") }) }

        model.agree()

        assertEquals("mehmet" to "hunter2", model.asking?.credentials())
        assertOnDisk("mehmet" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a login that got what was typed while the question was up is said to be saved already`() {
        val model = typed(login("GitHub"))
        inTheApplication { save(items.single().with { copy(password = SecretText.of(New)) }) }

        model.agree()

        assertEquals(listOf("Already saved in PassManager."), said)
    }

    @Test
    fun `R-AUTOFILL-10 a login deleted while the question was up is not written again`() {
        val own = login("GitHub")
        val model = typed(own, login("Another", username = "mehmet"))
        inTheApplication { delete(own.id, now = 2) }

        model.agree()

        assertEquals("That login is no longer in the vault.", model.failureMessage)
        assertEquals(listOf("Another"), model.titles())
        assertNull(model.asking)
        assertEquals(emptyList(), said)
        assertOnDisk("mehmet" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a login moved to another site while the question was up keeps its password`() {
        val model = typed(login("GitHub"))
        inTheApplication { save(items.single().with { copy(address = "https://bank.example") }) }

        model.agree()

        // It was the only one, so the new login is what is left.
        assertNotNull(model.account.draft)
        assertEquals("That login is no longer in the vault.", model.failureMessage)
        assertOnDisk("ayse" to "hunter2")
    }

    @Test
    fun `R-FLOW-07 a yes is said to have saved nothing when its login can not be read again`() {
        val own = login("GitHub", username = "mehmet")
        val model = typed(own)
        inTheApplication { save(items.single().with { copy(password = SecretText.of("newer still")) }) }
        model.choose(own)
        model.confirm()
        worker.runNewest()

        // An open vault is read from memory, which fails by nothing a test could do to the vault.
        ReflectionHelpers.setField(ReflectionHelpers.getField<Typed>(model, "typed"), "host", null)
        worker.work()

        assertEquals(NotSaved, model.failureMessage)
        assertNull(model.asking)
        assertEquals(emptyList(), said)
    }

    @Test
    fun `R-AUTOFILL-10 two quick yeses write once`() {
        val model = typed(login("GitHub"))

        repeat(2) { model.confirm() }
        worker.work()

        assertEquals(listOf("Saved in PassManager."), said)
    }

    @Test
    fun `R-AUTOFILL-10 a tap on the list does nothing while a change is being written`() {
        val another = login("Another", username = "mehmet")
        val model = typed(login("GitHub"), another)

        model.confirm()
        model.choose(another)
        model.startNew()
        assertEquals("ayse", model.asking?.username)
        worker.work()

        assertNull(model.account.draft)
        assertOnDisk("ayse" to New, "mehmet" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a tap on the list does nothing while it is read again`() {
        val another = login("Another", username = "mehmet")
        val model = typed(login("GitHub"), another)
        inTheApplication { save(items.first().with { copy(password = SecretText.of("newer still")) }) }

        model.confirm()
        worker.runNewest()
        model.choose(another)
        // Still the question that was answered, and at work.
        assertEquals("ayse" to "hunter2", model.asking?.credentials())
        assertTrue(model.saving)
        worker.work()

        assertEquals("ayse" to "newer still", model.asking?.credentials())
        // And from then on it is tapped as before.
        model.refuse()
        model.choose(another)
        assertEquals(another.id, model.asking?.id)
    }

    @Test
    fun `R-AUTOFILL-10 a new login does not come up when a saved one was tapped after it`() {
        val own = login("GitHub", username = "mehmet")
        val model = typed(own)

        model.startNew()
        model.choose(own)
        worker.work()

        assertNull(model.account.draft)
        assertEquals(own, model.asking)
    }

    /** Runs [block] while nothing can be created in the vault's directory, as on a full disk. */
    private fun withoutRoom(block: () -> Unit) {
        application.filesDir.setWritable(false)
        try {
            block()
        } finally {
            application.filesDir.setWritable(true)
        }
    }

    @Test
    fun `R-AUTOFILL-10 a change that failed can be tried again`() {
        val own = login("GitHub")
        val model = typed(own)

        withoutRoom { model.agree() }

        val sentence = "This login couldn't be saved. Check that the phone has free storage, then try again."
        assertEquals(sentence, model.failureMessage)
        assertEquals(emptyList(), said)
        assertOnDisk("ayse" to "hunter2")
        model.choose(own)
        model.agree()
        assertOnDisk("ayse" to New)
    }

    @Test
    fun `R-AUTOFILL-10 a new login that was not saved is said without a word about a page`() {
        val model = typed()

        withoutRoom {
            model.account.save()
            worker.work()
        }

        val sentence = "This login couldn't be saved. Check that the phone has free storage, then try again."
        assertEquals(sentence, model.failureMessage)
        assertEquals(emptyList(), said)
    }

    /** The password of a login with the username of a saved one, after [attempt] to save it. */
    private fun madePassword(attempt: VaultSession.(VaultItem) -> Unit): SecretText {
        typed(login("GitHub"))
        val made = login("Made", password = New)
        assertNotNull(sessions.session).attempt(made)
        return (made.payload as ItemPayload.Login).password
    }

    @Test
    fun `R-AUTOFILL-10 the password made for a login whose username is taken is erased`() {
        assertTrue(madePassword { assertEquals("GitHub", saveUnlessTaken(it, agreed = null).payload.title) }.isDestroyed)
    }

    @Test
    fun `R-AUTOFILL-10 the password made for a login that could not be written is erased`() {
        val password = madePassword { made ->
            withoutRoom { assertFails { saveUnlessTaken(made, agreed = items.single().id) } }
        }

        assertTrue(password.isDestroyed)
    }

    @Test
    fun `R-AUTOFILL-10 the password made for a login that was written can still be filled`() {
        val password = madePassword { saveUnlessTaken(it, agreed = items.single().id) }

        assertEquals(New, password.reveal { it })
    }

    @Test
    fun `R-AUTOFILL-10 a login keeps its password when the vault is locked before the change is written`() {
        val model = typed(login("GitHub"))

        model.confirm()
        sessions.lock()
        worker.work()

        assertEquals(emptyList(), said)
        assertOnDisk("ayse" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a site without a login begins with a new one made of what was typed`() {
        val model = typed(login("Bank", address = "https://bank.example"), username = "ayşe", password = "şifre 🔑")

        val draft = assertNotNull(model.account.draft)
        assertEquals("ayşe" to "şifre 🔑", draft.username to draft.password)
        assertEquals(1, shown)
        model.account.save()
        worker.work()

        assertEquals(listOf("Saved in PassManager."), said)
        assertOnDisk("ayse" to "hunter2", "ayşe" to "şifre 🔑")
    }

    @Test
    fun `R-AUTOFILL-10 a new login with a saved username asks before it writes`() {
        val own = login("GitHub")
        val model = typed(own)
        model.refuse()
        model.startNew()
        worker.work()

        model.account.save()
        worker.work()

        assertEquals(own, model.account.same)
        assertEquals(emptyList(), said)
        assertOnDisk("ayse" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 a new login without a username is not saved beside one that has one`() {
        val model = typed(login("GitHub"), username = "")
        model.startNew()
        worker.work()

        model.account.save()
        worker.work()

        assertTrue(model.account.lacksUsername(assertNotNull(model.account.draft)))
        assertEquals(emptyList(), said)
        assertOnDisk("ayse" to "hunter2")
    }

    @Test
    fun `R-AUTOFILL-10 nothing of the vault is held after a lock`() {
        val own = login("GitHub")
        val model = typed(own)
        assertNotNull(model.markOf(own), "it had no logo while the vault was open")

        sessions.lock()

        assertEquals(emptyList(), model.matches + listOfNotNull(model.asking))
        assertNull(model.markOf(own))
    }

    @Test
    fun `R-AUTOFILL-10 what was typed into a new login is dropped at a lock`() {
        val model = typed()
        assertNotNull(model.account.draft)

        sessions.lock()

        assertNull(model.account.draft)
    }

    private companion object {
        const val Passphrase = "correct horse battery staple"
        const val New = "plum-orbit-candle"
        val FloorCost = Argon2Parameters(memoryKib = VaultDescriptor.MinMemoryKib, iterations = 1, parallelism = 1)
    }
}
