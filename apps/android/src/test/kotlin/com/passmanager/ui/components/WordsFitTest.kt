package com.passmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.password.PasswordRecipe
import com.passmanager.items.attachments.AttachmentViewerScreen
import com.passmanager.items.attachments.Preview
import com.passmanager.pairing.ui.ActivePane
import com.passmanager.robots.buttonNamed
import com.passmanager.settings.AutofillSection
import com.passmanager.settings.AutofillState
import com.passmanager.tools.ScreenRenderer
import com.passmanager.tools.layoutsOf
import com.passmanager.ui.theme.PassManagerTheme
import com.passmanager.vault.Attachment
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Words on the narrowest phone: a button's are all there, and a sentence leaves none of its own alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WordsFitTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `R-ACCESS-07 no button's words are cut or split at the largest text size`() {
        val alone = listOf("Unlock with biometrics", "Open this older copy", "Forgot your passphrase?")
        // Side by side, as a question has them; the longest words the questions use.
        val pairs = listOf("Keep editing" to "Discard", "Cancel" to "Use password", "Deny" to "Restore", "Close" to "Working…")
        show(textSize = 2f) {
            Column(Modifier.padding(horizontal = Metrics.Space.XL.dp).verticalScroll(rememberScrollState())) {
                SecondaryButton(alone[0], {}, glyph = Glyphs.FINGERPRINT)
                PrimaryButton(alone[1], {})
                QuietButton(alone[2], {})
                for ((no, yes) in pairs) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SheetCancel({}, no)
                        SheetConfirm(yes, {})
                    }
                }
            }
        }

        for (words in alone + pairs.flatMap { it.toList() }) {
            val drawn = rule.layoutsOf(words).single()
            assertTrue((0 until drawn.lineCount).none(drawn::isLineEllipsized), "“$words” is cut short")
            assertTrue(drawn.lines().dropLast(1).all { it.endsWith(" ") }, "“$words” is split: ${drawn.lines()}")
        }
    }

    @Test
    fun `R-ACCESS-07 two answers are of one height when one of them needs a second line`() {
        show(textSize = 2f) { ConfirmSheet("Open this file?", "It is slow.", "Open anyway", onConfirm = {}, onCancel = {}) }

        assertEquals(2, rule.layoutsOf("Open anyway").single().lineCount)
        val (no, yes) = listOf("Cancel", "Open anyway").map { rule.onNode(buttonNamed(it)).fetchSemanticsNode().size.height }
        assertEquals(yes, no)
    }

    @Test
    fun `R-ACCESS-07 the words of the autofill rows are whole at the largest text size`() {
        show(textSize = 2f) {
            Column(Modifier.padding(horizontal = Metrics.Space.GUTTER.dp).verticalScroll(rememberScrollState())) {
                AutofillSection(AutofillState(on = true, hasChrome = true, inChrome = true), {}, {})
                AutofillSection(AutofillState(on = false, hasChrome = true, inChrome = false), {}, {})
                AutofillSection(AutofillState(on = true, hasChrome = false, inChrome = null), {}, {})
            }
        }

        for (words in listOf(
            "Autofill with PassManager", "Use it in Chrome", "On", "Off", "Opens Android's settings.",
            "Opens Chrome's settings.", "Turn on the row above first.", "Chrome isn't installed.",
        )) {
            val drawn = rule.layoutsOf(words)
            assertTrue(drawn.isNotEmpty(), "“$words” is not there")
            for (each in drawn) {
                // Not hasVisualOverflow: it is true of every text narrower than the room it was given.
                assertFalse(each.didOverflowHeight, "“$words” is cut short")
                assertTrue(each.lines().dropLast(1).all { it.endsWith(" ") }, "“$words” is split: ${each.lines()}")
            }
        }
    }

    @Test
    fun `R-ACCESS-08 the number two devices are compared by is whole at the largest text size`() {
        val number = "27 49 13"
        show(textSize = 2f) {
            ActivePane("home-pc", number, reconnecting = false, sent = 0, lastSent = null, sendsWithoutAsking = false, {}, {}, {})
        }

        assertFalse(rule.layoutsOf(number).single().isLineEllipsized(0))
    }

    @Test
    fun `R-FLOW-35 a password of the length the generator opens with is on one line`() {
        show { GeneratorSheet(onUse = {}, onCancel = {}) }

        val password = SemanticsMatcher("a password of the default length") { node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text.orEmpty()
            text.count { it != '\n' } == PasswordRecipe.DefaultLength && ' ' !in text
        }
        assertEquals(1, rule.layoutsOf(password).single().lineCount)
    }

    @Test
    fun `R-FLOW-36 a sentence leaves no word alone on its last line`() {
        val said = "If you forget it, the vault can't be opened. There is no reset."
        val widths = 200..400 step 8
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (width in widths) Box(Modifier.width(width.dp)) { SectionFootnote(said) }
            }
        }

        rule.layoutsOf(hasText(said)).forEach { drawn ->
            val lines = drawn.lines()
            assertTrue(lines.size == 1 || ' ' in lines.last(), "$lines")
        }
    }

    @Test
    fun `R-FLOW-36 a line of a text file ends where the screen does`() {
        val line = "one two six ten one two six ten one two six ten one two"
        show {
            AttachmentViewerScreen(
                Attachment("log", "log.txt", "text/plain", line.length.toLong(), createdAt = 0, thumbnail = null),
                preview = { Preview.Words(line, truncated = false) },
                onBack = {},
                decoding = Dispatchers.Unconfined,
            )
        }

        val drawn = rule.layoutsOf(line).single()
        val nextWord = 4 * drawn.getBoundingBox(0).width
        assertTrue(drawn.getLineRight(0) + nextWord > drawn.size.width, "the first line is ${drawn.lines().first()}")
    }

    private fun show(textSize: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            PassManagerTheme(false) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalDensity provides Density(LocalDensity.current.density, textSize),
                    content = content,
                )
            }
        }
        rule.waitForIdle()
    }

    private fun TextLayoutResult.lines(): List<String> =
        (0 until lineCount).map { layoutInput.text.substring(getLineStart(it), getLineEnd(it)) }
}
