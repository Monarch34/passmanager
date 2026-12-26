package com.passmanager.desktop.app

import androidx.compose.ui.input.key.Key
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.link.LinkSessionModel
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.safe.SafeRoute
import com.passmanager.desktop.settings.AppSettings
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.desktop.tools.idOf
import com.passmanager.link.LinkSettings
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers

class AppShellTest {

    private var locked = 0

    private fun bar(width: Int, safeAvailable: Boolean = true, phone: String = "Pixel 9") = PressedScreen(width, 100) {
        TopBar(ShellState(), safeAvailable, Standing(phone, Check), onLock = {})
    }

    private val state = ShellState(AppMode.Safe)

    private val store = Fixtures.MemoryVaultStore()
    private val safe = Fixtures.openVault(vault = Fixtures.holder(store))
    private val settings = AppSettings(DesktopPreferences.inMemory()).also { it.localSafeEnabled = true }

    private fun window(height: Int = 640): PressedScreen {
        val link = link()
        return PressedScreen(720, height) { AppShell(link, safe, settings, Fixtures.About, onLock = { locked++ }, state) }
    }

    private fun link() =
        LinkSessionModel(Fixtures.clipboard(), { LinkSettings() }, addresses = { emptyList() }, main = Dispatchers.Unconfined)

    private fun asking(): PressedScreen {
        safe.navigation.open(safe.idOf("GitHub"))
        val screen = window()
        screen.click("Delete entry")
        assertTrue(screen.shows("Delete “GitHub”?"))
        return screen
    }

    @Test
    fun `R-DESKTOP-18 the top row does not answer a click when a question is open`() = asking().use { screen ->
        listOf("Settings", "Lock", "Phone").forEach(screen::click)
        assertEquals(listOf(0, false, AppMode.Safe), listOf(locked, state.settingsOpen, state.mode))
    }

    @Test
    fun `R-DESKTOP-18 the keyboard stays on the answers when a question is open`() = asking().use { screen ->
        screen.focus("Cancel")
        val visited = List(4) { screen.key(Key.Tab); screen.focused() }
        assertEquals(setOf<String?>("Delete"), visited.toSet())
    }

    @Test
    fun `R-DESKTOP-43 the caret is back in the field that was typed in when a question closes`() {
        safe.navigation.open(safe.idOf("GitHub"))
        window().use { screen ->
            screen.click("Edit")
            screen.focus("Password")
            screen.click("Generate a password")
            screen.click("Use password")
            assertEquals("Password", screen.focused(), "a password was generated")

            screen.focus("Username")
            screen.click("Close")
            assertTrue(screen.shows("Discard changes?"))
            screen.key(Key.Escape)
            assertEquals("Username", screen.focused(), "the changes were kept")

            safe.lock()
            screen.draw()
            screen.click("Forgot your passphrase?")
            screen.key(Key.Escape)
            assertEquals("Passphrase", screen.focused(), "the safe was not deleted")
        }
    }

    /** Marks all of [field] and copies it with the keyboard; what was copied, if it was as a secret. */
    private fun copiedFrom(field: String, open: PressedScreen.() -> Unit): String {
        val board = Clipboard("test")
        val vault = Fixtures.openVault(vault = Fixtures.holder(clipboard = Fixtures.clipboard(board)))
        vault.navigation.open(vault.idOf("GitHub"))
        PressedScreen(720, 1400) { AppShell(link(), vault, settings, Fixtures.About, onLock = {}, state) }.use {
            it.open()
            it.focus(field)
            it.paste("plum-orbit")
            it.key(Key.A, ctrl = true)
            it.key(Key.C, ctrl = true)
        }
        assertTrue(board.availableDataFlavors.any { it.subType == "x-passmanager-secret" }, "$field was not copied as a secret")
        return board.getData(DataFlavor.stringFlavor) as String
    }

    @Test
    fun `R-CLIPBOARD-06 a password copied with the keyboard while it is edited is copied as a secret`() {
        val copied = copiedFrom("Password") {
            click("Edit")
            click("Show the password")
        }
        assertTrue("plum-orbit" in copied)
    }

    @Test
    fun `R-CLIPBOARD-06 notes copied with the keyboard while they are edited are copied as a secret`() {
        assertTrue("plum-orbit" in copiedFrom("Notes") { click("Edit") })
    }

    @Test
    fun `R-CLIPBOARD-06 a passphrase copied with the keyboard while it is typed is copied as a secret`() {
        state.settingsOpen = true
        val copied = copiedFrom("New passphrase") {
            click("Change passphrase")
            click("Show the passphrases")
        }
        assertEquals("plum-orbit", copied)
    }

    @Test
    fun `R-DESKTOP-07 the phone's name and the check number are whole when the window is narrow`() {
        val cut = listOf(440, 500, 560, 640, 680, 720)
            .flatMap { width -> listOf(true, false).map { width to it } }
            .filterNot { (width, safe) -> bar(width, safe).use { it.showsWhole("Pixel 9") && it.showsWhole(Check) } }
        assertEquals(emptyList(), cut)
    }

    @Test
    fun `R-DESKTOP-07 the check number is whole when the phone's name is too long for the window`() =
        bar(440, phone = "W".repeat(64)).use { assertTrue(it.showsWhole(Check)) }

    @Test
    fun `R-FLOW-07 the desktop editor stays open with what was typed when the entry can't be saved`() {
        safe.navigation.route = SafeRoute.Edit(null)
        window().use { screen ->
            screen.focus("Title")
            screen.type("Bakery")
            store.failure = "disk full"
            screen.click("Save")
            assertEquals("Bakery", screen.textIn("Title"))
            assertTrue(screen.shows("This entry couldn't be saved. Check that the disk has free space, then try again."))
        }
    }

    @Test
    fun `R-DESKTOP-41 what is typed into an entry stays when the settings and the phone are looked at`() {
        safe.navigation.route = SafeRoute.Edit(null)
        window().use { screen ->
            screen.focus("Title")
            screen.type("Bakery")
            screen.click("Settings")
            screen.click("Close settings")
            assertEquals("Bakery", screen.textIn("Title"))
            screen.click("Phone")
            screen.click("Local safe")
            assertEquals("Bakery", screen.textIn("Title"))
        }
    }

    @Test
    fun `R-DESKTOP-45 a notice moves nothing on the page, and a failure stays until it is closed`() {
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            val before = screen.boundsOf("Export a backup")
            safe.settings.changePassphrase(Fixtures.Passphrase, NewPassphrase) {}
            screen.draw()
            assertTrue(screen.shows("Passphrase changed."))
            assertEquals(before, screen.boundsOf("Export a backup"))

            safe.settings.changePassphrase("not the passphrase", Fixtures.Passphrase) {}
            screen.draw()
            assertTrue(screen.shows("That isn't your current passphrase."))
            screen.click("Dismiss")
            assertFalse(screen.shows("That isn't your current passphrase."))
        }
    }

    @Test
    fun `R-FLOW-20 what fails elsewhere while a desktop question is open is not said in it but after it`() {
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            screen.click("Change passphrase")
            safe.outcome.refuse("The backup couldn't be restored in full.")
            screen.draw()
            assertFalse(screen.shows("The backup couldn't be restored in full."))
            screen.click("Cancel")
            assertTrue(screen.shows("The backup couldn't be restored in full."))
        }
    }

    @Test
    fun `R-DESKTOP-28 the settings say a backup failed when the window was showing the phone`() {
        state.mode = AppMode.Agent
        state.settingsOpen = true
        window().use { screen ->
            safe.settings.changePassphrase("not the passphrase", Fixtures.Passphrase) {}
            screen.draw()
            assertTrue(screen.shows("That isn't your current passphrase."))
        }
    }

    /** Puts [text] in place of whatever [field] has. */
    private fun PressedScreen.fill(field: String, text: String) {
        focus(field)
        key(Key.A, ctrl = true)
        paste(text)
    }

    @Test
    fun `R-FLOW-20 the desktop's question stays open when the current passphrase is wrong`() {
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            screen.click("Change passphrase")
            screen.fill("Current passphrase", "not the passphrase")
            screen.fill("New passphrase", NewPassphrase)
            screen.fill("Confirm passphrase", NewPassphrase)
            screen.click("Change")
            assertEquals(1, screen.count("That isn't your current passphrase."), "said in the question and nowhere else")
            assertEquals("Current passphrase", screen.focused())

            screen.fill("Current passphrase", Fixtures.Passphrase)
            screen.click("Change")
            assertFalse(screen.shows("Current passphrase"))
            assertTrue(screen.shows("Passphrase changed."))
        }
    }

    @Test
    fun `R-DESKTOP-44 the desktop's question names every passphrase that is missing`() {
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            screen.click("Change passphrase")
            screen.click("Change")
            assertEquals("Enter your current passphrase.", screen.wrongWith("Current passphrase"))
            assertEquals("At least 15 characters.", screen.wrongWith("New passphrase"))
            assertEquals("Current passphrase", screen.focused())
        }
    }

    @Test
    fun `R-FLOW-20 the desktop's question stays open when a backup's passphrase is wrong`() {
        val backup = File.createTempFile("export", ".pmvault")
        safe.settings.transfer.export(NewPassphrase)
        safe.settings.transfer.writeExport(backup)
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            safe.settings.transfer.pickImport(backup)
            screen.draw()
            screen.click("Open")
            assertEquals("Enter the file's passphrase.", screen.wrongWith("Passphrase"))
            assertEquals("Passphrase", screen.focused())
            screen.fill("Passphrase", "not the passphrase")
            screen.click("Open")
            assertEquals(1, screen.count("That passphrase doesn't open this file."), "said in the question and nowhere else")
            assertEquals("Passphrase", screen.focused())

            screen.fill("Passphrase", NewPassphrase)
            screen.click("Open")
            assertTrue(screen.shows("Nothing to restore"))
        }
        backup.delete()
    }

    @Test
    fun `R-FLOW-20 a wrong passphrase for a costlier backup is said in the desktop's question that comes back`() {
        val backup = Fixtures.costlyBackup(NewPassphrase)
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            safe.settings.transfer.pickImport(backup)
            screen.draw()
            screen.fill("Passphrase", "not the passphrase")
            screen.click("Open")
            screen.click("Open anyway")
            assertEquals(1, screen.count("That passphrase doesn't open this file."))
            assertEquals("Passphrase", screen.focused())
        }
        backup.delete()
    }

    @Test
    fun `R-DESKTOP-28 the settings offer no backup when the local safe is locked`() {
        safe.lock()
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            assertFalse(screen.shows("Export a backup"))
            assertTrue(screen.shows("Open the safe to change its passphrase, or to export or restore a backup."))
        }
    }

    @Test
    fun `R-DESKTOP-33 the window can be locked when the local safe asks about an older copy`() {
        val asking = Fixtures.olderCopy()
        PressedScreen(720, 640) { AppShell(link(), asking, settings, Fixtures.About, onLock = asking::lock, state) }.use { screen ->
            screen.click("Lock")
            assertNull(asking.unlocking.olderCopy)
        }
    }

    @Test
    fun `R-DESKTOP-29 the local safe locks when it is switched off in the settings`() {
        state.settingsOpen = true
        window(height = 1400).use { screen ->
            screen.click("Keep a separate safe on this computer")
            assertEquals(SafeModel.Phase.Locked, safe.phase)
        }
    }

    @Test
    fun `R-DESKTOP-41 what was typed is gone when the local safe locks`() {
        safe.navigation.route = SafeRoute.Edit(null).also { it.fields.title = "Bakery" }
        safe.lock()
        assertEquals(SafeRoute.Nothing, safe.navigation.route)
    }

    @Test
    fun `R-DESKTOP-29 the local safe opens on its list when it was locked with an entry open`() {
        safe.navigation.open(safe.entries.items.first().id.value)
        safe.lock()
        assertEquals(SafeRoute.Nothing, safe.navigation.route)
    }

    private companion object {
        const val Check = "Check number 54 41 61"
        const val NewPassphrase = "another long passphrase"
    }
}
