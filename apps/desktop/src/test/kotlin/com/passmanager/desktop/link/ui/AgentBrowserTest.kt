package com.passmanager.desktop.link.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import com.passmanager.design.Metrics
import com.passmanager.desktop.link.Asked
import com.passmanager.desktop.link.Fetched
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.domain.item.SecretText
import com.passmanager.link.wire.EntryField
import com.passmanager.link.wire.EntryFields
import com.passmanager.link.wire.Item
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The phone's entries in a window of any width: where the parts stand, and what the pointer and the keyboard do. */
class AgentBrowserTest {

    /** What the window was asked to do, in order; opening a page is no request, so it is kept apart. */
    private val asked = mutableListOf<String>()
    private var opened: String? = null
    private var windowFocused by mutableStateOf(true)

    /** Whether the settings are shown in its place. */
    private var covered by mutableStateOf(false)
    private var session by mutableStateOf(AgentSession(List(24) { Item("id-$it", "Entry $it") }))

    private fun browser(width: Int = Wide) = PressedScreen(width, 640) {
        val info = object : WindowInfo { override val isWindowFocused get() = windowFocused }
        CompositionLocalProvider(LocalWindowInfo provides info) {
            if (!covered) AgentBrowser(
                session,
                AgentActions(
                    copyPassword = { asked += "password $it" },
                    showAll = { asked += "all $it" },
                    open = { opened = it },
                    copy = { what, value, secret -> asked += "copied $what $value${if (secret) " as a secret" else ""}" },
                    refresh = {},
                    dismiss = {},
                ),
            )
        }
    }

    private val list: Rect get() = narrow.listBounds()
    private val narrow by lazy { browser(720) }
    private fun PressedScreen.listBounds() = boundsOf(SemanticsProperties.VerticalScrollAxisRange)

    // ── Where the parts stand ──

    /** The colour of the list's top edge, left of anything a row draws. */
    private fun edge() =
        narrow.draw().toComposeImageBitmap().toPixelMap()[list.left.toInt() + 2, list.top.toInt()]

    @Test
    fun `R-DESKTOP-19 nothing is drawn between the search field and the list when it is scrolled`() = narrow.use { screen ->
        val x = list.center.x.toInt()
        screen.scroll(list.center, by = 1f)
        val drawn = screen.draw().toComposeImageBitmap().toPixelMap()
        assertEquals(setOf(Color.Transparent), (1..Metrics.Space.S).map { drawn[x, list.top.toInt() - it] }.toSet())
    }

    @Test
    fun `R-DESKTOP-19 a line marks the list's edge when rows are scrolled past it`() = narrow.use { screen ->
        val atTheTop = edge()
        screen.scroll(list.center, by = 1f)
        assertNotEquals(atTheTop, edge())
    }

    @Test
    fun `R-DESKTOP-19 the line is gone when the list is back at its top`() = narrow.use { screen ->
        val atTheTop = edge()
        screen.scroll(list.center, by = 1f)
        screen.scroll(list.center, by = -5f)
        assertEquals(atTheTop, edge())
    }

    @Test
    fun `R-DESKTOP-20 the line over the foot reaches the window's edges when it is wide`() = browser().use { wide ->
        val drawn = wide.draw().toComposeImageBitmap().toPixelMap()
        val line = wide.listBounds().bottom.toInt()
        assertEquals(drawn[0, line], drawn[Wide - 1, line])
        assertNotEquals(Color.Transparent, drawn[Wide - 1, line])
    }

    @Test
    fun `R-DESKTOP-20 the bar stands clear of the rows and of the window's edge when the rows fill the window`() = narrow.use { screen ->
        val drawn = screen.draw().toComposeImageBitmap().toPixelMap()
        val clear = (1..Metrics.Space.XL).map { drawn[drawn.width - it, list.top.toInt() + Metrics.Space.L] == Color.Transparent }
        val toTheBar = clear.takeWhile { it }.size
        assertTrue(toTheBar in Metrics.Space.XXS until clear.size, "$toTheBar beside the edge")
    }

    @Test
    fun `R-DESKTOP-20 the search field, the rows and the foot keep their edges at any width`() {
        /** How far their left edges are from the window's. */
        fun left(width: Int) = browser(width).use { screen -> listOf("Search 24 entries", "Entry 0", "↑ ↓").map { screen.boundsOf(it).left } }
        /** How far their right edges are from it, in a window that is all list. */
        fun right(width: Int) = browser(width).use { screen -> listOf("Refresh from your phone", "Copy password").map { width - screen.boundsOf(it).right } }
        assertEquals(1, listOf(480, 720, 919, 920, Wide).map(::left).toSet().size)
        assertEquals(right(720), right(919))
    }

    // ── One pane or two ──

    @Test
    fun `R-DESKTOP-36 an entry's page stands beside the list when the window is wide and in its place when it is not`() {
        browser(920).use { wide ->
            wide.click("Entry 3")
            assertTrue(wide.shows("Entry 4") && wide.shows("Show all fields") && !wide.shows("Back"))
        }
        browser(919).use { narrow ->
            narrow.click("Entry 3")
            assertTrue(!narrow.shows("Entry 4") && narrow.shows("Show all fields"))
            narrow.click("Back")
            assertTrue(narrow.shows("Entry 4") && !narrow.shows("Show all fields"))
        }
    }

    @Test
    fun `R-DESKTOP-36 Esc goes back to the list and the page is left when the window is narrow`() = narrow.use { screen ->
        screen.click("Entry 3")
        assertEquals("id-3", opened)
        screen.key(Key.Escape)
        assertTrue(screen.shows("Entry 4"))
        assertEquals(null, opened)
        // The keyboard is where it was.
        screen.key(Key.DirectionDown)
        screen.key(Key.Enter)
        assertEquals(listOf("password id-4"), asked)
    }

    @Test
    fun `R-DESKTOP-36 the page is left when the settings take its place`() = browser().use { screen ->
        screen.click("Entry 3")
        covered = true
        screen.draw()
        assertEquals(null, opened)
    }

    @Test
    fun `R-DESKTOP-36 a narrow window stays on its list when the open entry is gone from the phone`() = narrow.use { screen ->
        screen.click("Entry 3")
        session = AgentSession(session.items!!.filter { it.id != "id-3" })
        screen.draw()
        screen.key(Key.DirectionDown)
        assertTrue(screen.shows("Entry 4"))
        assertEquals(null, opened)
    }

    @Test
    fun `R-DESKTOP-36 the password has one button for the entry that is open`() {
        session = AgentSession(listOf(github))
        browser().use { wide ->
            wide.click("GitHub")
            wide.click("Copy password")
            assertEquals(listOf("password git"), asked)
            // The row's, in the list; the page beside it has none.
            assertTrue(wide.boundsOf("Copy password").right < wide.boundsOf("Show all fields").left)
            assertEquals(1, wide.count("Copy password"))
        }
        browser(480).use { narrow ->
            narrow.click("GitHub")
            assertEquals(1, narrow.count("Copy password"))
        }
    }

    // ── What the page shows ──

    private val github = Item("git", "GitHub", "ayse", "https://github.com")
    private val visa = Item("visa", "Personal Visa", category = "card", hasPassword = false)

    private fun arrived(item: Item, vararg values: Pair<EntryField, String>, previousPasswords: Int = 0, attachments: Int = 0) {
        val fields = values.map { (field, text) -> EntryFields.Value(field, SecretText.of(text)) }
        session = AgentSession(listOf(github, visa), fetched = Fetched(item.id, EntryFields(fields, previousPasswords, attachments)))
    }

    @Test
    fun `R-DESKTOP-34 a page shows what the list already told and asks for the rest with one button`() {
        session = AgentSession(listOf(github, visa))
        browser().use { screen ->
            screen.click("GitHub")
            assertTrue(screen.shows("https://github.com") && screen.shows("The rest is on your phone"))
            assertEquals(emptyList(), asked)
            screen.click("Personal Visa")
            assertTrue(screen.shows("The fields are on your phone"))
            screen.click("Show all fields")
            assertEquals(listOf("all visa"), asked)
        }
    }

    @Test
    fun `R-DESKTOP-34 a row says one thing under the name - the username or else the host`() {
        session = AgentSession(listOf(Item("1", "Shop", "ayse", "https://shop.example.com/x", "login"), Item("2", "Bank", "", "https://bank.example.com/x", "login")))
        browser().use { assertTrue(it.shows("ayse") && it.shows("bank.example.com") && !it.shows("ayse · shop.example.com")) }
    }

    @Test
    fun `R-DESKTOP-34 a list row offers a password only for an entry that has one and names the kind of one that says nothing`() {
        session = AgentSession(listOf(visa))
        browser().use { assertTrue(it.shows("Card") && !it.shows("Copy password")) }
    }

    @Test
    fun `R-DESKTOP-35 secrets arrive hidden and are shown and copied one at a time`() {
        arrived(visa, EntryField.CardNumber to "4111 1111-11111111", EntryField.CardExpiry to "1229", EntryField.CardCode to "123")
        browser().use { screen ->
            screen.click("Personal Visa")
            assertTrue(screen.shows("12/29") && !screen.shows("4111 1111 1111 1111") && !screen.shows("123"))
            screen.click("Show the number")
            assertTrue(screen.shows("4111 1111 1111 1111") && !screen.shows("123"))
            screen.click("Copy number")
            assertEquals(listOf("copied Number 4111111111111111 as a secret"), asked)
            assertTrue(!screen.shows("Show all fields"))
        }
    }

    @Test
    fun `R-DESKTOP-40 a page of hidden values looks the same however long they are`() {
        fun page(password: String): ByteArray {
            arrived(github, EntryField.Password to password)
            return browser().use { screen ->
                screen.click("GitHub")
                checkNotNull(screen.draw().encodeToData()).bytes
            }
        }
        assertContentEquals(page("x"), page("a much longer secret than that"))
    }

    @Test
    fun `R-FLOW-34 showing a secret moves nothing on the desktop's page either`() {
        arrived(github, EntryField.Password to "hunter2", EntryField.Notes to "blue door")
        browser().use { screen ->
            screen.click("GitHub")
            val below = screen.boundsOf("Notes")
            screen.click("Show the password")
            assertTrue(screen.shows("hunter2"))
            assertEquals(below, screen.boundsOf("Notes"))
        }
    }

    @Test
    fun `R-CLIPBOARD-04 a secret marked on the page and copied with the keyboard is copied as a secret`() {
        arrived(github, EntryField.Password to "hunter2")
        browser().use { screen ->
            screen.click("GitHub")
            screen.click("Show the password")
            val text = screen.boundsOf("hunter2")
            screen.press(text.centerLeft)
            screen.move(text.centerRight)
            screen.release()
            screen.key(Key.C, ctrl = true)
            // The toolkit hands it over twice for one press; it is the same copy.
            assertEquals(setOf("copied Password hunter2 as a secret"), asked.toSet())
        }
    }

    @Test
    fun `R-DESKTOP-35 a press on a field that was just erased does nothing`() {
        arrived(github, EntryField.Password to "hunter2")
        browser().use { screen ->
            screen.click("GitHub")
            session.fetched!!.entry.destroy()
            screen.click("Show the password")
            screen.click("Copy password")
            assertTrue(!screen.shows("hunter2"))
        }
    }

    @Test
    fun `R-DESKTOP-35 the page says what stays on the phone`() {
        arrived(github, EntryField.Password to "x", previousPasswords = 3, attachments = 2)
        browser().use { screen ->
            screen.click("GitHub")
            assertTrue(screen.shows("Previous passwords and 2 attachments stay on your phone. These fields are forgotten when you leave this page."))
        }
    }

    @Test
    fun `R-LINK-19 the page says to update the phone when it can't send a whole entry`() {
        session = AgentSession(listOf(github), wholeEntries = false)
        browser().use { screen ->
            screen.click("GitHub")
            assertTrue(screen.shows("Update PassManager on your phone to see every field here."))
            assertTrue(!screen.shows("Show all fields") && !screen.shows("Ctrl Enter"))
            screen.key(Key.Enter, ctrl = true)
            screen.key(Key.Enter)
            assertEquals(listOf("password git"), asked)
        }
    }

    // ── The keyboard ──

    /** The foot's keys that are on show. */
    private fun PressedScreen.keys() = listOf("↑ ↓", "Esc", "Enter", "Ctrl Enter").filter(::shows)

    @Test
    fun `R-DESKTOP-37 Enter does nothing until an entry has been chosen`() = browser().use { screen ->
        assertTrue(screen.shows("Choose an entry"))
        assertEquals(listOf("↑ ↓"), screen.keys())
        screen.key(Key.Enter)
        screen.key(Key.Enter, ctrl = true)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun `R-DESKTOP-37 the arrows go on from the entry that was clicked and the page follows`() = browser().use { screen ->
        screen.click("Entry 3")
        assertEquals("id-3", opened)
        screen.key(Key.DirectionDown)
        assertEquals("id-4", opened)
        assertEquals(listOf("↑ ↓", "Enter", "Ctrl Enter"), screen.keys())
        screen.key(Key.Enter)
        screen.key(Key.Enter, ctrl = true)
        assertEquals(listOf("password id-4", "all id-4"), asked)
    }

    @Test
    fun `R-DESKTOP-37 Enter copies from the entry the arrows are on after a button was clicked on another`() = browser().use { screen ->
        screen.click("Entry 1")
        screen.click("Copy password")
        screen.key(Key.DirectionDown)
        screen.key(Key.Enter)
        assertEquals(listOf("password id-0", "password id-2"), asked)
    }

    @Test
    fun `R-DESKTOP-37 the keys still work after the button that was clicked is gone`() {
        session = AgentSession(listOf(github, visa))
        for (width in listOf(480, Wide)) browser(width).use { screen ->
            screen.click("GitHub")
            screen.click("Show all fields")
            session = AgentSession(listOf(github, visa), awaiting = Asked("git", whole = true))
            screen.draw()
            if (width == Wide) {
                screen.key(Key.DirectionDown)
                assertEquals("visa", opened)
            } else {
                screen.key(Key.Escape)
                assertEquals(null, opened)
            }
            session = AgentSession(listOf(github, visa))
        }
    }

    @Test
    fun `R-DESKTOP-37 Enter copies the password after the eye or a copy button on the page was clicked`() {
        arrived(github, EntryField.Username to "ayse", EntryField.Password to "hunter2")
        for (width in listOf(480, Wide)) browser(width).use { screen ->
            asked.clear()
            screen.click("GitHub")
            screen.click("Show the password")
            screen.key(Key.Enter)
            screen.click("Copy username")
            screen.key(Key.Enter)
            assertEquals(listOf("password git", "copied Username ayse", "password git"), asked)
        }
    }

    @Test
    fun `R-DESKTOP-37 typing goes on in the search field after the search was cleared`() = browser().use { screen ->
        screen.type("zzz")
        screen.click("Clear the search")
        screen.type("Entry 7")
        assertEquals("id-7", opened)
    }

    @Test
    fun `R-DESKTOP-43 a search is typed on after its text when a narrow window comes back from a page`() = narrow.use { screen ->
        screen.type("Entry")
        screen.click("Entry 7")
        screen.key(Key.Escape)
        screen.type(" 7")
        assertTrue(screen.shows("Entry 7"))
        assertFalse(screen.shows("Entry 8"))
    }

    @Test
    fun `R-DESKTOP-37 typing chooses the first match`() {
        session = AgentSession(listOf(github, visa))
        browser().use { screen ->
            screen.type("visa")
            assertEquals("visa", opened)
            // It has no password, so Enter is for the rest of it.
            assertEquals(listOf("↑ ↓", "Enter"), screen.keys())
            screen.key(Key.Enter)
            assertEquals(listOf("all visa"), asked)
        }
    }

    @Test
    fun `R-DESKTOP-37 the arrows and typing leave a narrow window on its list`() = narrow.use { screen ->
        screen.key(Key.DirectionDown)
        screen.type("Entry 2")
        assertEquals(null, opened)
        assertTrue(screen.shows("Entry 20"))
    }

    @Test
    fun `R-DESKTOP-37 the keys let go of the entry when another window takes over and its page stays`() = browser().use { screen ->
        screen.click("Entry 3")
        windowFocused = false
        screen.draw()
        windowFocused = true
        screen.draw()
        assertEquals(listOf("↑ ↓"), screen.keys())
        screen.key(Key.Enter)
        assertEquals(emptyList(), asked)
        assertEquals("id-3", opened)
        // The first arrow takes hold of it again; it is not a step away from its page.
        screen.key(Key.DirectionDown)
        assertEquals("id-3", opened)
        screen.key(Key.Enter)
        assertEquals(listOf("password id-3"), asked)
    }

    @Test
    fun `R-DESKTOP-37 a click on the page takes hold of its entry again`() = narrow.use { screen ->
        screen.click("Entry 3")
        windowFocused = false
        screen.draw()
        windowFocused = true
        screen.click("Login")
        assertEquals(listOf("Esc", "Enter", "Ctrl Enter"), screen.keys())
    }

    @Test
    fun `R-DESKTOP-37 nothing else can be asked while the phone is being asked`() {
        session = AgentSession(listOf(github, visa), awaiting = Asked("git", whole = true))
        browser().use { screen ->
            screen.click("GitHub")
            assertTrue(screen.shows("Approve on your phone…") && !screen.shows("Show all fields"))
            assertEquals(listOf("↑ ↓"), screen.keys())
            screen.click("Copy password")
            screen.key(Key.Enter)
            screen.click("Personal Visa")
            screen.click("Show all fields")
            assertEquals(emptyList(), asked)
            // Its page is no longer there to say it.
            assertTrue(screen.shows("Approve on your phone…"))
        }
    }

    @Test
    fun `R-DESKTOP-37 the foot offers no fields that are already on the page`() {
        arrived(github, EntryField.Password to "x")
        browser().use { screen ->
            screen.click("GitHub")
            assertEquals(listOf("↑ ↓", "Enter"), screen.keys())
        }
    }

    // ── What is too long ──

    private val longName = "A name that goes on ".repeat(8)
    private val longAddress = "https://example.com/" + "p".repeat(700)

    @Test
    fun `R-DESKTOP-38 a long name ends well before the button and an ordinary one is whole`() {
        session = AgentSession(listOf(Item("1", longName, "firstname.lastname@mail.example.com", "https://accounts.example.com", "login")))
        browser(720).use { screen ->
            assertTrue(screen.boundsOf("Copy password").left - screen.boundsOf(longName).right > 100)
            assertTrue(screen.showsWhole("firstname.lastname@mail.example.com"))
        }
    }

    @Test
    fun `R-DESKTOP-38 a field that goes on fades out until it is opened`() {
        session = AgentSession(listOf(Item("1", "Shop", "", longAddress, "login")))
        /** How far the strongest ink in the last of the field is from what it is written on. */
        fun PressedScreen.ink(): Float {
            val drawn = draw().toComposeImageBitmap().toPixelMap()
            val field = boundsOf(longAddress)
            val behind = drawn[field.right.toInt(), field.top.toInt()]
            return (field.left.toInt()..field.left.toInt() + 100).maxOf { x -> (1..6).maxOf { abs(drawn[x, field.bottom.toInt() - it].red - behind.red) } }
        }
        browser(720).use { screen ->
            screen.click("Shop")
            val shut = screen.ink()
            screen.click("Show more")
            assertTrue(shut < screen.ink() / 2)
        }
    }

    @Test
    fun `R-DESKTOP-38 the pointer resting on a name that was cut shows all of it`() {
        session = AgentSession(listOf(Item("1", longName, "ayse", "", "login")))
        /** Whether a second one comes up beside the row's own. */
        fun PressedScreen.told(name: String): Boolean {
            move(boundsOf(name).center)
            return (1..20).any { Thread.sleep(50); draw(); count(name) == 2 }
        }
        browser(720).use { screen ->
            assertTrue(screen.told(longName))
            assertTrue(!screen.told("ayse"))
        }
    }

    @Test
    fun `R-DESKTOP-38 a long field leaves the button in sight and opens and closes`() {
        session = AgentSession(listOf(Item("1", "Shop", "ayse", longAddress, "login")))
        browser(720).use { screen ->
            screen.click("Shop")
            val shut = screen.boundsOf(longAddress).height
            assertTrue(screen.boundsOf("Show all fields").bottom < 640 - 48)
            assertEquals(1, screen.count("Show more"))
            screen.click("Copy address")
            assertEquals(listOf("copied Address $longAddress"), asked)
            screen.click("Show more")
            assertTrue(screen.boundsOf(longAddress).height > shut * 3)
            screen.click("Show less")
            assertEquals(shut, screen.boundsOf(longAddress).height)
        }
    }

    @Test
    fun `R-DESKTOP-34 the rows stay where they are while the phone is asked`() = narrow.use { screen ->
        val before = screen.boundsOf("Entry 6")
        session = AgentSession(session.items, awaiting = Asked("id-3", whole = false))
        screen.draw()
        assertTrue(screen.shows("Approve on your phone…"))
        assertEquals(before, screen.boundsOf("Entry 6"))
    }

    @Test
    fun `R-DESKTOP-37 a press on the page takes hold again though the pointer was there before the page`() = browser().use { screen ->
        screen.move(screen.boundsOf("Choose an entry").center)
        screen.click("Entry 3")
        windowFocused = false
        screen.draw()
        windowFocused = true
        screen.draw()
        assertEquals(listOf("↑ ↓"), screen.keys())
        screen.click("The fields are on your phone")
        assertEquals(listOf("↑ ↓", "Enter", "Ctrl Enter"), screen.keys())
    }

    @Test
    fun `R-DESKTOP-37 the arrows take the pointer's mark off the list until it moves`() = narrow.use { screen ->
        val under = screen.boundsOf("Entry 6").center
        fun marked() = screen.draw().toComposeImageBitmap().toPixelMap()[under.x.toInt() + 200, under.y.toInt()] != Color.Transparent
        screen.move(under)
        assertTrue(marked())
        screen.key(Key.DirectionDown)
        assertTrue(!marked())
        screen.move(under + Offset(3f, 0f))
        assertTrue(marked())
    }

    @Test
    fun `R-DESKTOP-37 the foot offers no arrows when nothing matches`() = browser().use { screen ->
        screen.type("zzz")
        assertTrue(screen.shows("Nothing matches"))
        assertEquals(emptyList(), screen.keys())
    }

    private companion object {
        const val Wide = 2560
    }
}
