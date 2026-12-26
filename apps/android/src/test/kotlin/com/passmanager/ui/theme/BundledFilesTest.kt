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
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The files this application carries, and proof that Android can actually use them.
 *
 * Written before anything is set in Inter, and deliberately so. A font that fails to load is
 * not an error anyone sees: Compose's loader answers with the platform default, the screen
 * still draws, and the only symptom is that the application looks like every other application.
 * The pictures the render tests save would be equally quiet about it — they are drawn by this
 * same machine, so a face missing here would be missing there too and the two would agree with
 * each other while disagreeing with the phone. So the first thing the type phase does is ask
 * the resolver for each of the four files by itself and measure what comes back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class BundledFilesTest {

    private val context = RuntimeEnvironment.getApplication()
    private val resources = context.resources

    /** Compile-checked: a face renamed in `res/font` and not here stops this file compiling. */
    private val fontIds = mapOf(
        Bundled.REGULAR to R.font.inter_regular,
        Bundled.MEDIUM to R.font.inter_medium,
        Bundled.SEMI_BOLD to R.font.inter_semibold,
        Bundled.BOLD to R.font.inter_bold,
    )

    private val licenceIds = mapOf(
        Bundled.INTER_LICENCE to R.raw.ofl_1_1,
        Bundled.MATERIAL_ICONS_LICENCE to R.raw.apache_2_0,
    )

    @Test
    fun `each face is the file core design pinned`() {
        for (face in Bundled.faces) {
            val id = fontIds.getValue(face)
            assertEquals(face.android, resources.getResourceEntryName(id), "resource name")
            assertEquals(face.sha256, sha256(id), "${face.android} is not the pinned file")
        }
    }

    @Test
    fun `each licence text is the file core design pinned`() {
        for (licence in Bundled.licences) {
            val id = licenceIds.getValue(licence)
            assertEquals(licence.android, resources.getResourceEntryName(id), "resource name")
            assertEquals(licence.sha256, sha256(id), "${licence.work}'s licence is not the pinned text")
        }
    }

    @Test
    fun `every face loads as a typeface of its own, not as the platform default`() {
        val defaultWidth = width(Typeface.DEFAULT)
        val widths = mutableMapOf<Int, Float>()
        for (face in Bundled.faces) {
            val typeface = resolve(face)
            assertNotEquals(Typeface.DEFAULT, typeface, "weight ${face.weight} fell back to the default")
            val width = width(typeface)
            assertNotEquals(defaultWidth, width, "weight ${face.weight} measures exactly like the default")
            widths[face.weight] = width
        }
        // Four files, four sets of outlines. If two weights measure the same the resolver
        // answered one request with another's file, which is the failure this phase exists
        // to catch: nothing on screen would look wrong, only flat.
        assertEquals(4, widths.values.toSet().size, "the four weights are not four faces: $widths")
        assertTrue(
            widths.getValue(700) > widths.getValue(400),
            "Bold is not wider than Regular: $widths",
        )
    }

    /**
     * The text that must survive Android 12's 'Bold text' setting, which adds 300 to every
     * requested weight: a screen asking for Regular asks for Bold, and this is the file that
     * answers. Without it the resolver would hand back the heaviest face present for both.
     */
    @Test
    fun `the weight a phone in Bold text mode asks for is a file of its own`() {
        assertNotEquals(
            width(resolve(Bundled.REGULAR)),
            width(resolve(Bundled.BOLD)),
            "Regular and Regular+300 would draw identically",
        )
    }

    private fun resolve(face: Bundled.Face): Typeface {
        val weight = FontWeight(face.weight)
        // One file per family, so what comes back can only have come from this file, and no
        // synthesis, so a missing file cannot be papered over with a faked slant or weight.
        val family = FontFamily(Font(fontIds.getValue(face), weight))
        val resolver = createFontFamilyResolver(context)
        return resolver.resolve(family, weight, FontStyle.Normal, FontSynthesis.None).value as Typeface
    }

    private fun width(typeface: Typeface): Float =
        Paint().apply { this.typeface = typeface; textSize = 48f }.measureText("Vault")

    private fun sha256(id: Int): String {
        val bytes = resources.openRawResource(id).use { it.readBytes() }
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
