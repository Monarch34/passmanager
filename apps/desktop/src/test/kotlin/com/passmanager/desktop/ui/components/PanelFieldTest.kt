package com.passmanager.desktop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsProperties
import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PanelFieldTest {

    @Test
    fun `R-DESKTOP-23 the same text is taken again when it is pasted into a field that was emptied`() {
        var held by mutableStateOf("")
        PressedScreen(400, 200) { PanelField("Passphrase", held, { held = it }) }.use {
            it.focus("Passphrase")
            it.paste("correct horse")
            assertEquals("correct horse", held)
            held = ""
            it.draw()
            it.paste("correct horse")
            assertEquals("correct horse", held)
        }
    }

    @Test
    fun `R-DESKTOP-42 a click anywhere in a field's box puts the caret in it`() {
        val fields = mapOf<String, @Composable () -> Unit>(
            "Name" to { PanelField("Name", "", {}) },
            "Notes" to { PanelField("Notes", "", {}, singleLine = false) },
            "Search" to { SearchField("", {}) },
        )
        for ((name, field) in fields) for (x in listOf(3f, 397f)) for (fromFoot in listOf(3f, 37f)) {
            var foot = 0
            PressedScreen(400, 200) { Box(Modifier.onSizeChanged { foot = it.height }) { field() } }.use {
                it.press(Offset(x, foot - fromFoot))
                it.release()
                assertEquals(name, it.focused(), "clicked at $x, $fromFoot above the foot of $name")
            }
        }
    }

    @Test
    fun `R-DESKTOP-43 the caret comes into a field after its text, unless the text is clicked`() {
        var held by mutableStateOf("")
        val fields = mapOf<String, @Composable () -> Unit>(
            "Name" to { PanelField("Name", held, { held = it }) },
            "Search" to { SearchField(held, { held = it }) },
        )
        fun typedInto(field: @Composable () -> Unit, enter: PressedScreen.() -> Unit): String {
            held = "Netflix"
            PressedScreen(400, 200, field).use {
                it.enter()
                it.type("!")
            }
            return held
        }
        for ((name, field) in fields) {
            assertEquals("Netflix!", typedInto(field) { focus(name) }, name)
            assertEquals("!Netflix", typedInto(field) { press(boundsOf(SemanticsProperties.EditableText).centerLeft); release() }, name)
        }
    }

    @Test
    fun `R-DESKTOP-47 the menu a right click opens in a field is dark in the dark theme and used with the arrows`() {
        PressedScreen(400, 300) { PanelField("Name", "ayse", {}) }.use {
            val at = it.boundsOf(SemanticsProperties.EditableText).centerLeft
            it.press(at)
            it.release()
            assertEquals(0, it.caretIn("Name"))
            it.press(at, PointerButton.Secondary)
            it.release()

            val menu = it.draw().toComposeImageBitmap().toPixelMap()[at.x.toInt() + 6, at.y.toInt() + 6]
            assertTrue(menu.luminance() < 0.1f, "the menu is drawn in $menu")
            it.key(Key.DirectionUp)
            it.key(Key.Enter)
            assertEquals(4, it.caretIn("Name"))
            assertFalse(it.shows("Paste"))
        }
    }

    @Test
    fun `R-FLOW-31 a desktop field that is left shows the start of its text`() {
        PressedScreen(400, 200) {
            Column {
                PanelField("Address", "https://example.com/" + "a".repeat(100), {})
                PanelField("Name", "", {})
            }
        }.use {
            it.focus("Address")
            assertEquals(120, it.caretIn("Address"))
            it.focus("Name")
            assertEquals(0, it.caretIn("Address"))
        }
    }

    @Test
    fun `R-FLOW-34 showing the secret typed into a field moves nothing under it`() {
        var revealed by mutableStateOf(false)
        PressedScreen(400, 200) {
            PanelField("Passphrase", "correct horse", {}, secret = true, revealed = revealed, supporting = "Twelve letters")
        }.use {
            val below = it.boundsOf("Twelve letters")
            revealed = true
            it.draw()
            assertEquals(below, it.boundsOf("Twelve letters"))
        }
    }
}
