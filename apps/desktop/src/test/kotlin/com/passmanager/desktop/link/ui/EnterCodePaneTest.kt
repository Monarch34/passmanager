package com.passmanager.desktop.link.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EnterCodePaneTest {

    private val sent = mutableListOf<String>()
    private var status by mutableStateOf<String?>(null)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private val screen = PressedScreen(720, 640) {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            EnterCodePane(status, onSubmit = { sent += it }, onCancel = {})
        }
    }

    @AfterTest
    fun close() = screen.close()

    @Test
    fun `R-DESKTOP-39 each digit has a box of its own, three and three`() {
        screen.type("482913")
        val gaps = "482913".map { screen.boundsOf("$it").center.x }.zipWithNext { a, b -> b - a }
        val (within, between) = gaps.withIndex().partition { it.index != 2 }
        assertTrue(within.all { it.value > 40f && it.value < between.single().value - 4f }, "$gaps")
    }

    @Test
    fun `R-DESKTOP-39 the digits run left to right in a right-to-left language too`() {
        direction = LayoutDirection.Rtl
        screen.type("482913")
        val across = "482913".map { screen.boundsOf("$it").center.x }
        assertEquals(across.sorted(), across)
    }

    @Test
    fun `R-DESKTOP-39 a code selected whole is typed over, and Backspace clears it`() {
        screen.type("482931")
        screen.key(Key.A, ctrl = true)
        screen.type("48")
        assertEquals("48", screen.textIn("Code"))
        screen.key(Key.A, ctrl = true)
        screen.key(Key.Backspace)
        assertEquals("", screen.textIn("Code"))
    }

    @Test
    fun `R-DESKTOP-39 a full code still shows that it has the keyboard`() {
        screen.type("482913")
        val last = screen.boundsOf("3").center
        fun edge() = screen.draw().toComposeImageBitmap().toPixelMap().let { pixels ->
            (20..32).map { pixels[last.x.toInt(), last.y.toInt() - it] }
        }
        val withKeyboard = edge()
        screen.focus("Cancel")
        assertNotEquals(withKeyboard, edge())
    }

    @Test
    fun `R-DESKTOP-39 the code can be pasted as the phone writes it`() {
        screen.paste("482 913")
        assertEquals("482913", screen.textIn("Code"))
    }

    @Test
    fun `R-DESKTOP-39 a code pasted over another takes its place`() {
        screen.type("111111")
        screen.paste("482 913")
        assertEquals("482913", screen.textIn("Code"))
    }

    @Test
    fun `R-DESKTOP-39 what is typed goes to the next box wherever the pointer or the keys went`() {
        screen.type("48x2")
        screen.press(screen.boundsOf("4").center)
        screen.release()
        screen.key(Key.MoveHome)
        screen.type("9")
        assertEquals("4829", screen.textIn("Code"))
        screen.key(Key.MoveHome)
        screen.key(Key.Backspace)
        assertEquals("482", screen.textIn("Code"))
    }

    @Test
    fun `R-DESKTOP-39 nothing is sent before the sixth digit, and then by Enter`() {
        screen.type("48291")
        screen.key(Key.Enter)
        screen.click("Continue")
        assertEquals(emptyList(), sent)
        screen.type("3")
        assertEquals(emptyList(), sent)
        screen.key(Key.Enter)
        assertEquals(listOf("482913"), sent)
    }

    @Test
    fun `R-DESKTOP-39 a wrong code empties the boxes and leaves the keyboard in them`() {
        screen.type("482913")
        screen.click("Continue")
        status = "That wasn't the code. 2 tries left."
        screen.draw()
        assertTrue(screen.shows("That wasn't the code. 2 tries left."))
        assertEquals("", screen.textIn("Code"))
        assertEquals("Code", screen.focused())
    }
}
