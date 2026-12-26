package com.passmanager.ui.theme

import com.passmanager.R
import com.passmanager.design.LogoPalette
import com.passmanager.design.Palette
import com.passmanager.tools.ScreenRenderer
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The colours Android needs before Compose exists, kept equal to the tokens.
 *
 * Three things are drawn by the platform and not by this application: the window at cold start,
 * the launcher icon, and the splash Android 12 puts between them. All three are resources, and a
 * resource file cannot read a Kotlin constant — so `res/values/colors.xml` is a hand-kept copy of
 * [Palette] and [LogoPalette], and this test is what keeps the hand honest. A drift here does not
 * crash anything; it shows up as a seam, a flash of the wrong canvas when the application opens,
 * or an icon whose plate no longer matches the shield inside the application.
 *
 * The release values are read out of `src/main/res`, not out of the running resources, because a
 * unit test runs the debug variant and the debug variant deliberately overrides the plate.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class ColourTokenTest {

    private val main = colours(File("src/main/res/values/colors.xml"))

    @Test
    fun `the window before Compose is the canvas Compose paints`() {
        assertEquals(Palette.LIGHT_BACKGROUND, main.getValue("window_background_light"))
        assertEquals(Palette.DARK_BACKGROUND, main.getValue("window_background_dark"))
    }

    @Test
    fun `R-AUTOFILL-16 autofill's row is a surface of either scheme`() {
        val night = colours(File("src/main/res/values-night/colors.xml"))
        assertEquals(
            listOf(Palette.LIGHT_SURFACE, Palette.LIGHT_ON_SURFACE, Palette.DARK_SURFACE_CONTAINER_HIGH, Palette.DARK_ON_SURFACE),
            listOf(main, night).flatMap { listOf(it.getValue("autofill_row_surface"), it.getValue("autofill_row_text")) },
        )
    }

    @Test
    fun `the plate under the mark is the light scheme's primary container`() {
        assertEquals(Palette.LIGHT_PRIMARY_CONTAINER, main.getValue("ic_launcher_primary_container"))
        assertEquals(Palette.LIGHT_PRIMARY_CONTAINER, main.getValue("logo_plate"))
    }

    /**
     * The debug build repaints its launcher icon so that two shields on one home screen can be
     * told apart. The mark inside the application is not part of that: the screens this
     * repository reviews are drawn by a debug build, and they have to be the screens a release
     * shows.
     */
    @Test
    fun `no variant repaints the mark inside the application`() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals(
            Palette.LIGHT_PRIMARY_CONTAINER,
            resources.getColor(R.color.logo_plate, null).toLong() and 0xFFFFFFFFL,
        )
    }

    @Test
    fun `the shield's colours are the shared logo palette`() {
        assertEquals(LogoPalette.TEAL_DARK, main.getValue("logo_teal_dark"))
        assertEquals(LogoPalette.TEAL_LIGHT, main.getValue("logo_teal_light"))
        assertEquals(LogoPalette.INNER_LEFT, main.getValue("logo_inner_left"))
        assertEquals(LogoPalette.INNER_RIGHT, main.getValue("logo_inner_right"))
        assertEquals(LogoPalette.CIRCUIT_LEFT, main.getValue("logo_circuit_left"))
        assertEquals(LogoPalette.CIRCUIT_RIGHT, main.getValue("logo_circuit_right"))
    }

    /**
     * Whatever plate a variant ships — the mint, or the debug build's amber — the shield has to
     * stay readable on it. The art is fixed light-scheme colour and does not adapt, so this is a
     * property of the plate alone, and it is the reason the plate is not simply the running
     * scheme's `primaryContainer`: on the dark scheme's, the outer shield measures 1.22:1.
     */
    @Test
    fun `this variant's plate keeps the shield legible`() {
        val plate = RuntimeEnvironment.getApplication().resources
            .getColor(R.color.ic_launcher_primary_container, null).toLong() and 0xFFFFFFFFL
        for (teal in listOf(LogoPalette.TEAL_DARK, LogoPalette.TEAL_LIGHT)) {
            val ratio = contrast(plate, teal)
            assertTrue(ratio >= 4.0, "the shield measures %.2f:1 on this variant's plate".format(ratio))
        }
    }

    private fun colours(file: File): Map<String, Long> =
        Regex("""<color name="([^"]+)">#([0-9A-Fa-f]{8})</color>""")
            .findAll(file.readText())
            .associate { it.groupValues[1] to it.groupValues[2].toLong(16) }

    private fun contrast(a: Long, b: Long): Double {
        val (x, y) = luminance(a) to luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
