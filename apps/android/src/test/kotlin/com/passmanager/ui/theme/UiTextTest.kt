package com.passmanager.ui.theme

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import com.passmanager.R
import com.passmanager.design.Bundled
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every character this application can put on screen exists in the face that will draw it.
 *
 * Bundling a font means giving up the platform's fallback chain for the characters it covers:
 * ask Inter for a character it does not have and Android draws a notdef box, or silently
 * swaps in another family for that one run — either way the screen is not the screen anybody
 * reviewed. The pictures cannot catch this, because the strings that break it are usually the
 * ones a picture never reaches: an error message, a unit, a name in another language.
 *
 * So the text is read out of the source instead. Every string literal under `src/main/kotlin` is
 * collected and every printable character in it is put to the four faces. A literal that is not
 * user-visible costs nothing here; a user-visible one that was forgotten is exactly what this
 * catches.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class UiTextTest {

    private val context = RuntimeEnvironment.getApplication()

    private val fontIds = mapOf(
        Bundled.REGULAR to R.font.inter_regular,
        Bundled.MEDIUM to R.font.inter_medium,
        Bundled.SEMI_BOLD to R.font.inter_semibold,
        Bundled.BOLD to R.font.inter_bold,
    )

    @Test
    fun `every character in the application's own text exists in all four faces`() {
        val characters = charactersInSource()
        assertTrue(characters.size > 40, "only ${characters.size} characters found — the source was not read")
        val missing = mutableMapOf<String, MutableList<String>>()
        for ((face, id) in fontIds) {
            val paint = Paint().apply { typeface = typeface(id, face.weight) }
            for (character in characters) {
                if (!paint.hasGlyph(character)) {
                    missing.getOrPut(character) { mutableListOf() } += face.android
                }
            }
        }
        assertTrue(
            missing.isEmpty(),
            "Inter cannot draw " + missing.entries.joinToString(", ") { (character, faces) ->
                "'$character' (U+%04X) in %s".format(character.codePointAt(0), faces.joinToString("+"))
            },
        )
    }

    private fun typeface(id: Int, weight: Int): Typeface {
        val fontWeight = FontWeight(weight)
        val family = FontFamily(Font(id, fontWeight))
        return createFontFamilyResolver(context)
            .resolve(family, fontWeight, FontStyle.Normal, FontSynthesis.None).value as Typeface
    }

    /**
     * The distinct printable characters of every string literal in this application's sources.
     *
     * Comments are stripped first — they are full of dashes and arrows that never reach a
     * screen. Control characters are dropped, since a font is not asked to draw a newline.
     */
    private fun charactersInSource(): Set<String> {
        val characters = sortedSetOf<String>()
        File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            for (literal in literals(file.readText())) {
                var i = 0
                while (i < literal.length) {
                    val point = literal.codePointAt(i)
                    i += Character.charCount(point)
                    if (point >= 0x20 && point != 0x7F) characters += String(Character.toChars(point))
                }
            }
        }
        return characters
    }

    private fun literals(source: String): List<String> {
        val withoutComments = source
            .replace(Regex("""/\*[\s\S]*?\*/"""), " ")
            .replace(Regex("""//[^\n]*"""), " ")
        val raw = Regex("\"\"\"[\\s\\S]*?\"\"\"").findAll(withoutComments).map { it.value.drop(3).dropLast(3) }
        val plain = Regex(""""(\\.|[^"\\\n])*"""").findAll(withoutComments)
            .map { it.value.drop(1).dropLast(1) }
            .map { unescape(it) }
        return (raw + plain).toList()
    }

    private fun unescape(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i == text.lastIndex) { out.append(c); i++; continue }
            when (val escape = text[i + 1]) {
                'u' -> {
                    out.append(text.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 6
                }
                'n', 'r', 't', 'b' -> i += 2
                else -> { out.append(escape); i += 2 }
            }
        }
        return out.toString()
    }
}
