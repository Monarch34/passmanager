package com.passmanager.desktop.safe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.HeldWorker
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.desktop.tools.idOf
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.ItemPayload
import com.passmanager.domain.item.SecretText
import com.passmanager.domain.item.VaultItem
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FilePassphrase = "staple battery horse correct"

/** The local safe with its list and an entry side by side. */
class SafeShellTest {

    private fun login(title: String, password: String) =
        VaultItem(ItemId.random(), createdAt = 0, updatedAt = 0, ItemPayload.Login(title, password = SecretText.of(password)))

    @Test
    fun `R-DESKTOP-24 a password shown in one entry leaves the next entry's hidden`() {
        val vault = Fixtures.openVault(listOf(login("GitHub", "plum-orbit"), login("Netflix", "candle-river")))
        PressedScreen(1200, 800) { SafeShell(vault) }.use {
            it.click("GitHub")
            it.click("Show the password")
            assertTrue(it.shows("plum-orbit"))

            it.click("Netflix")
            assertFalse(it.shows("candle-river"), "the second password was drawn without being asked for")
        }
    }

    /** The safe with two entries, its vault at work only when the test says so. */
    private fun atWork(use: (SafeModel, HeldWorker, PressedScreen) -> Unit) {
        val worker = HeldWorker()
        val vault = Fixtures.holder(worker = worker)
        vault.unlocking.create(Fixtures.Passphrase)
        worker.work()
        listOf("GitHub", "Netflix").forEach { vault.entries.save(login(it, "plum-orbit")); worker.work() }
        PressedScreen(1200, 800) { SafeShell(vault) }.use { use(vault, worker, it) }
    }

    @Test
    fun `R-DESKTOP-31 a new entry being typed stays when the one before it is saved`() = atWork { vault, worker, screen ->
        screen.click("New entry")
        screen.focus("Title")
        screen.type("Bakery")
        screen.click("Save")
        screen.click("Netflix")
        screen.click("New entry")
        screen.focus("Title")
        screen.type("Butcher")
        worker.work()
        screen.draw()
        assertEquals("Butcher", screen.textIn("Title"))
        assertEquals(3, vault.entries.items.size)
    }

    @Test
    fun `R-DESKTOP-31 what is typed into an entry stays when an earlier save of it ends`() = atWork { vault, worker, screen ->
        screen.click("GitHub")
        screen.click("Edit")
        screen.focus("Address")
        screen.type("github.com")
        screen.click("Save")
        screen.click("Netflix")
        screen.click("GitHub")
        screen.click("Edit")
        screen.focus("Username")
        screen.type("ayse")
        worker.work()
        screen.draw()
        assertEquals("github.com", (vault.entries.items.first { it.payload.title == "GitHub" }.payload as ItemPayload.Login).address)
        assertEquals("ayse", screen.textIn("Username"))
    }

    @Test
    fun `R-DESKTOP-31 an earlier save of an entry is kept when it was opened again before that save ended`() =
        atWork { vault, worker, screen ->
            screen.click("GitHub")
            screen.click("Edit")
            screen.focus("Address")
            screen.type("github.com")
            screen.click("Save")
            screen.click("Netflix")
            screen.click("GitHub")
            screen.click("Edit")
            worker.work()
            screen.draw()
            screen.click("Save")
            worker.work()
            assertEquals("github.com", (vault.entries.items.first { it.payload.title == "GitHub" }.payload as ItemPayload.Login).address)
        }

    @Test
    fun `R-DESKTOP-41 the desktop asks before it lets go of what was typed`() {
        val ways = mapOf<String, SafeModel.() -> Boolean>(
            "Netflix" to { navigation.route == SafeRoute.Detail(idOf("Netflix")) },
            "New entry" to { (navigation.route as SafeRoute.Edit).fields.existing == null },
            "Close" to { navigation.route == SafeRoute.Detail(idOf("GitHub")) },
        )
        for ((way, arrived) in ways) atWork { vault, _, screen ->
            screen.click("GitHub")
            screen.click("Edit")
            screen.focus("Username")
            screen.type("ayse")
            screen.click(way)
            assertTrue(screen.shows("Discard changes?"), way)
            screen.click("Keep editing")
            assertEquals("ayse", screen.textIn("Username"), way)

            screen.click(way)
            screen.click("Discard")
            assertTrue(vault.arrived(), way)
            assertFalse(screen.shows("Discard changes?"), way)
        }
    }

    @Test
    fun `R-DESKTOP-41 the desktop asks nothing when nothing was typed`() = atWork { vault, _, screen ->
        screen.click("GitHub")
        screen.click("Edit")
        screen.click("Netflix")
        assertEquals(SafeRoute.Detail(vault.idOf("Netflix")), vault.navigation.route)
        assertFalse(screen.shows("Discard changes?"))
    }

    @Test
    fun `R-DESKTOP-41 what is typed and the caret stay when the window grows a second pane and loses it`() {
        val vault = Fixtures.openVault(listOf(login("GitHub", "plum-orbit")))
        var width by mutableStateOf(700.dp)
        PressedScreen(1200, 800) { Box(Modifier.width(width)) { SafeShell(vault) } }.use {
            it.click("New entry")
            it.focus("Username")
            it.type("ayse")
            for ((wide, listed) in listOf(1200.dp to true, 700.dp to false)) {
                width = wide
                it.draw()
                assertEquals(listed, it.shows("GitHub"), "the list at $wide")
                assertEquals("ayse", it.textIn("Username"), "at $wide")
                assertEquals("Username", it.focused(), "at $wide")
            }
        }
    }

    @Test
    fun `R-DESKTOP-41 an entry on its way to disk takes no more keys or clicks`() = atWork { vault, worker, screen ->
        screen.click("New entry")
        screen.type("Bakery")
        screen.key(Key.Enter)
        assertTrue(vault.entries.saving)

        screen.key(Key.Backspace)
        screen.click("Card")
        assertEquals("Bakery", screen.textIn("Title"))
        assertTrue(screen.shows("Username"), "it became a card on its way")

        worker.work()
        screen.draw()
        assertEquals("Bakery", vault.entries.items.first { it.id.value == vault.navigation.selectedId }.payload.title)
    }

    @Test
    fun `R-DESKTOP-41 an editor opened while another entry is on its way to disk can be used`() = atWork { vault, _, screen ->
        screen.click("New entry")
        screen.type("Bakery")
        screen.key(Key.Enter)
        screen.click("New entry")
        assertTrue(vault.entries.saving)

        screen.click("Show the password")
        assertTrue(screen.shows("Hide the password"), "the click was lost")
    }

    /** What a backup made elsewhere brings: [entry], changed there after it was changed here. */
    private fun SafeModel.restoreNewer(entry: VaultItem) {
        val file = Files.createTempFile("export", ".pmvault").toFile()
        val newer = VaultItem(entry.id, entry.createdAt, entry.updatedAt + 1, ItemPayload.Login("GitHub", address = "github.com"))
        Fixtures.openVault(listOf(newer)).settings.transfer.run {
            export(FilePassphrase)
            writeExport(file)
        }
        settings.transfer.run {
            pickImport(file)
            readImport(FilePassphrase)
            applyImport()
        }
        file.delete()
    }

    @Test
    fun `R-DESKTOP-46 an entry a backup changed is not saved over by an editor opened before that`() {
        val github = login("GitHub", "plum-orbit")
        val vault = Fixtures.openVault(listOf(github))
        PressedScreen(1200, 800) { SafeShell(vault) }.use {
            it.click("GitHub")
            it.click("Edit")
            it.focus("Username")
            it.type("ayse")
            vault.restoreNewer(github)
            it.draw()

            it.click("Save")

            assertEquals("github.com", (vault.entries.items.single().payload as ItemPayload.Login).address)
            assertEquals("ayse", it.textIn("Username"), "what was typed is still there to copy")
            assertTrue(vault.outcome.failure.orEmpty().startsWith("This entry was changed by a backup"))
        }
    }

    @Test
    fun `R-DESKTOP-46 an editor nothing was typed into gives way to the entry a backup brought`() {
        val github = login("GitHub", "plum-orbit")
        val vault = Fixtures.openVault(listOf(github))
        PressedScreen(1200, 800) { SafeShell(vault) }.use {
            it.click("GitHub")
            it.click("Edit")
            vault.restoreNewer(github)
            it.draw()
            assertTrue(it.shows("github.com"))
            assertEquals(SafeRoute.Detail(github.id.value), vault.navigation.route)
        }
    }

    @Test
    fun `R-DESKTOP-43 the caret is in the title when the editor opens`() = atWork { _, _, screen ->
        screen.click("New entry")
        assertEquals("Title", screen.focused())
        screen.click("GitHub")
        screen.click("Edit")
        assertEquals("Title", screen.focused())
    }

    @Test
    fun `R-DESKTOP-44 an entry without a title is not saved, and the button says so`() = atWork { vault, worker, screen ->
        screen.click("New entry")
        screen.focus("Username")
        screen.type("ayse")
        assertNull(screen.wrongWith("Title"))
        screen.click("Save")
        worker.work()
        screen.draw()
        assertEquals("Give this entry a title.", screen.wrongWith("Title"))
        assertEquals("Title", screen.focused())
        assertEquals(2, vault.entries.items.size)
    }

    @Test
    fun `R-FLOW-06 the desktop list shows what the last search came to until the next one has ended`() = atWork { vault, worker, screen ->
        vault.entries.query = "nothing like it"
        screen.draw()
        assertFalse(screen.shows("Nothing matches"))
        worker.work()
        screen.draw()
        assertTrue(screen.shows("Nothing matches"))

        // Emptied meanwhile, the list would flicker at every key.
        vault.entries.query = "Netflix"
        screen.draw()
        assertTrue(screen.shows("Nothing matches"))
        worker.work()
        screen.draw()
        assertFalse(screen.shows("Nothing matches"))
    }

    @Test
    fun `R-DESKTOP-31 a file added to an entry is listed when the entry was left and opened again meanwhile`() =
        atWork { vault, worker, screen ->
            val file = Files.createTempFile("scan", ".bin").toFile()
            file.writeBytes(ByteArray(9))
            screen.click("GitHub")
            worker.work()
            vault.entries.attachments.attach(vault.entries.items.first { it.payload.title == "GitHub" }, file)
            screen.click("Netflix")
            screen.click("GitHub")
            // The list is read before the file is sealed, as another thread may.
            worker.work(newestFirst = true)
            screen.draw()
            worker.work()
            screen.draw()
            assertTrue(screen.shows(file.name))
            file.delete()
        }

    @Test
    fun `R-DESKTOP-31 an entry opened while another is deleted stays open`() = atWork { vault, worker, screen ->
        screen.click("GitHub")
        screen.click("Delete entry")
        screen.click("Delete")
        screen.click("Netflix")
        val opened = vault.navigation.route
        worker.work()
        screen.draw()
        assertEquals(opened, vault.navigation.route)
        assertEquals(1, vault.entries.items.size)
    }
}
