package com.passmanager.desktop.safe.unlock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.safe.SafeShell
import com.passmanager.desktop.tools.Fixtures
import com.passmanager.desktop.tools.PressedScreen
import com.passmanager.desktop.ui.components.PrimaryButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pages in front of the local safe, filled in as a person fills them in. */
class GateScreensTest {

    private val safe = Fixtures.holder()

    private fun page() = PressedScreen(720, 640) { SafeShell(safe) }

    @Test
    fun `R-DESKTOP-43 the caret is in the passphrase when the page that asks for it opens`() {
        page().use { assertEquals("Passphrase", it.focused(), "a safe is made") }
        safe.unlocking.create(Fixtures.Passphrase)
        safe.lock()
        page().use {
            assertEquals("Passphrase", it.focused(), "a safe is opened")
            it.type("not the passphrase")
            it.click("Unlock")
            assertEquals("That passphrase doesn't open this safe.", it.wrongWith("Passphrase"))
            assertEquals("Passphrase", it.focused(), "a wrong passphrase was tried with the button")
        }
    }

    @Test
    fun `R-ACCESS-11 a desktop button that says what is under way can be read`() {
        PressedScreen(200, 40) { PrimaryButton("Unlock", {}, Modifier.fillMaxWidth(), busy = "Unlocking…") }.use {
            assertTrue(it.showsWhole("Unlocking…"))
            val button = it.draw().toComposeImageBitmap().toPixelMap()
            // Away from the corners, where the page shows.
            val light = (20 until 180).map { x -> button[x, 20].luminance() }
            val contrast = (light.max() + 0.05f) / (light.min() + 0.05f)
            assertTrue(contrast >= 4.5f, "it is read at $contrast:1")
        }
    }

    @Test
    fun `R-FLOW-19 the desktop safe is deleted from its lock screen only when the word is typed`() {
        safe.unlocking.create(Fixtures.Passphrase)
        safe.lock()
        page().use {
            it.click("Forgot your passphrase?")
            it.click("Delete safe")
            assertEquals(SafeModel.Phase.Locked, safe.phase)
            it.type("delete")
            it.click("Delete safe")
            assertEquals(SafeModel.Phase.Empty, safe.phase)
        }
    }

    @Test
    fun `R-DESKTOP-44 a passphrase half typed is not called wrong, and the button says what is missing`() = page().use {
        it.type("correct")
        assertTrue(it.shows("At least 15 characters, 8 to go."))
        assertNull(it.wrongWith("Passphrase"))

        it.click("Create safe")
        assertEquals("At least 15 characters, 8 to go.", it.wrongWith("Passphrase"))
        assertEquals("Passphrase", it.focused())
        it.type(" horse battery staple")
        assertNull(it.wrongWith("Passphrase"))

        it.click("Create safe")
        assertEquals("Enter the same passphrase again.", it.wrongWith("Confirm passphrase"))
        assertEquals("Confirm passphrase", it.focused())
        assertFalse(safe.isOpen)
    }

    @Test
    fun `R-DESKTOP-44 the second passphrase is called wrong at the letter that differs`() = page().use {
        it.type(Fixtures.Passphrase)
        it.focus("Confirm passphrase")
        it.type("corr")
        assertNull(it.wrongWith("Confirm passphrase"))
        it.type("x")
        assertEquals("The passphrases don't match.", it.wrongWith("Confirm passphrase"))
        it.key(Key.Backspace)
        it.type(Fixtures.Passphrase.drop(4))
        it.key(Key.Enter)
        assertTrue(safe.isOpen)
    }
}
