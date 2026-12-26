package com.passmanager.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.passmanager.design.Glyphs
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where the cursor goes when a filled field is touched beside its text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FieldTouchTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var title by mutableStateOf("Netflix")

    private fun show(field: @Composable () -> Unit) {
        rule.setContent { PassManagerTheme { Column { field() } } }
        rule.waitForIdle()
    }

    private fun showCardField() = show { CardField(Glyphs.LABEL, "Title", title, { title = it }) }

    private fun touchField(at: (Offset) -> Offset) {
        rule.onNode(textFieldNamed("Title")).performTouchInput { click(at(center)) }
        rule.waitForIdle()
    }

    private fun type(text: String) {
        rule.onNode(textFieldNamed("Title")).performTextInput(text)
        rule.waitForIdle()
    }

    @Test
    fun `R-FLOW-29 a form's field takes the cursor when its glyph is touched`() {
        showCardField()
        touchField { Offset(-30f, it.y) }

        rule.onNode(textFieldNamed("Title")).assertIsFocused()
    }

    @Test
    fun `R-FLOW-29 a field in a box takes the cursor when its edge is touched`() {
        show { PanelField("Title", title, { title = it }) }
        touchField { Offset(-10f, it.y) }

        rule.onNode(textFieldNamed("Title")).assertIsFocused()
    }

    @Test
    fun `R-FLOW-29 typing goes on after the text when the glyph is touched`() {
        showCardField()
        touchField { Offset(-30f, it.y) }
        type("!")

        assertEquals("Netflix!", title)
    }

    @Test
    fun `R-FLOW-29 a search goes on after its text when its glyph is touched`() {
        show { SearchPill(title, { title = it }, placeholder = "Title") }
        touchField { Offset(1f, it.y) }
        touchField { Offset(-20f, it.y) }
        type("!")

        assertEquals("Netflix!", title)
    }

    @Test
    fun `R-FLOW-29 typing goes where the text is touched`() {
        showCardField()
        touchField { Offset(1f, it.y) }
        type("!")

        assertEquals("!Netflix", title)
    }

    @Test
    fun `R-FLOW-31 a field that is left shows the start of its text`() {
        show {
            CardField(Glyphs.LABEL, "Title", title, { title = it })
            CardField(Glyphs.WEB, "Address", "", {})
        }
        touchField { Offset(it.x, 1f) }
        type(" and everything that comes after it on a line far too long for the field to show")
        assertEquals(title.length, cursor())

        rule.onNode(textFieldNamed("Address")).performTouchInput { click() }
        rule.waitForIdle()

        assertEquals(0, cursor())
    }

    private fun cursor() =
        rule.onNode(textFieldNamed("Title")).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end
}
