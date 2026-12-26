package com.passmanager.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.passmanager.robots.textFieldNamed
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.layoutsOf
import com.passmanager.tools.raiseKeyboard
import com.passmanager.ui.theme.PassManagerTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertTrue

private const val Rule = "At least 15 characters."

/** What is being written, on a phone whose keyboard takes the lower half of the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InSightTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(form: @Composable () -> Unit) = rule.setContent {
        PassManagerTheme { ScreenScaffold("Form", onBack = null) { form() } }
    }

    private fun raiseKeyboard() = rule.raiseKeyboard(Keyboard)

    /** The last field of a form, near the bottom of the screen, with what is said under it. */
    @Composable
    private fun LastField(said: String?) {
        Spacer(Modifier.height(400.dp))
        PanelField("Passphrase", "", {}, supporting = said)
    }

    private fun assertInSight(sentence: String) {
        val bottom = rule.onNodeWithText(sentence).getUnclippedBoundsInRoot().bottom
        assertTrue(bottom <= Screen - Keyboard, "“$sentence” ends at $bottom, behind the keyboard")
    }

    @Test
    fun `R-FLOW-40 the sentence under a field is above the keyboard`() {
        show { LastField(Rule) }
        rule.onNode(textFieldNamed("Passphrase")).performTouchInput { click() }

        raiseKeyboard()

        assertInSight(Rule)
    }

    @Test
    fun `R-FLOW-40 a sentence that comes while the field is typed into is above the keyboard`() {
        var said by mutableStateOf<String?>(null)
        show { LastField(said) }
        rule.onNode(textFieldNamed("Passphrase")).performTouchInput { click() }
        raiseKeyboard()

        said = Rule
        rule.waitForIdle()

        assertInSight(Rule)
    }

    /** Touches a line at the bottom of the screen in [field], which holds far more than fits there. */
    private fun assertTouchedLineInSight(field: String) {
        rule.onNode(textFieldNamed(field)).performTouchInput { click(Offset(20f, 500.dp.toPx())) }

        raiseKeyboard()

        val node = rule.onNode(textFieldNamed(field)).fetchSemanticsNode()
        val cursor = node.config[SemanticsProperties.TextSelectionRange].end
        val line = rule.layoutsOf(textFieldNamed(field)).single().getCursorRect(cursor)
        val bottom = with(rule.density) { (node.positionInRoot.y + line.bottom).toDp() }
        assertTrue(bottom <= Screen - Keyboard, "the line touched ends at $bottom, behind the keyboard")
    }

    private val long = (1..60).joinToString("\n") { "Line $it" }

    @Test
    fun `R-FLOW-40 the line touched in a long note is above the keyboard`() {
        show { BareField("Note", "Write", long, {}, MaterialTheme.typography.bodyLarge, singleLine = false) }
        assertTouchedLineInSight("Note")
    }

    @Test
    fun `R-FLOW-40 the line touched in the long notes of a form is above the keyboard`() {
        show { CardField(null, "Notes", long, {}, singleLine = false) }
        assertTouchedLineInSight("Notes")
    }

    private companion object {
        val Screen = 640.dp
        val Keyboard = 300.dp
    }
}
