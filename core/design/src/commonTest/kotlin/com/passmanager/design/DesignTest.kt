package com.passmanager.design

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the design tokens promise, as failing tests rather than as prose.
 *
 * Contrast is the part worth the arithmetic. A colour pair that looks fine on the screen this
 * was drawn on can be unreadable on a phone held at arm's length in daylight, and the only way
 * to keep that from happening once per release is to make the ratio a number the build checks.
 * The thresholds are WCAG 2.1: 4.5 for text, 3.0 for a glyph or a boundary that carries meaning.
 */
class DesignTest {

    // ── Contrast ────────────────────────────────────────────────────────────

    @Test
    fun `text pairs are readable in both themes`() {
        val pairs = listOf(
            Triple("dark body on background", Palette.DARK_ON_BACKGROUND, Palette.DARK_BACKGROUND),
            Triple("dark body on surface", Palette.DARK_ON_SURFACE, Palette.DARK_SURFACE),
            Triple("dark muted on surface", Palette.DARK_ON_SURFACE_VARIANT, Palette.DARK_SURFACE),
            Triple("dark muted on background", Palette.DARK_ON_SURFACE_VARIANT, Palette.DARK_BACKGROUND),
            Triple("dark label on primary", Palette.DARK_ON_PRIMARY, Palette.DARK_PRIMARY),
            Triple("dark error on background", Palette.DARK_ERROR, Palette.DARK_BACKGROUND),
            Triple("light body on background", Palette.LIGHT_ON_BACKGROUND, Palette.LIGHT_BACKGROUND),
            Triple("light body on surface", Palette.LIGHT_ON_SURFACE, Palette.LIGHT_SURFACE),
            Triple("light muted on surface", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_SURFACE),
            Triple("light muted on background", Palette.LIGHT_ON_SURFACE_VARIANT, Palette.LIGHT_BACKGROUND),
            Triple("light label on primary", Palette.LIGHT_ON_PRIMARY, Palette.LIGHT_PRIMARY),
            Triple("light error on background", Palette.LIGHT_ERROR, Palette.LIGHT_BACKGROUND),
            // A field's label turns the accent's colour when it has focus and the error's when
            // what was typed is wrong, and both are drawn on the field's own fill.
            Triple("dark focused label on a field", Palette.DARK_PRIMARY, Palette.DARK_SURFACE_CONTAINER_HIGH),
            Triple("dark error label on a field", Palette.DARK_ERROR, Palette.DARK_SURFACE_CONTAINER_HIGH),
            Triple("light focused label on a field", Palette.LIGHT_PRIMARY, Palette.LIGHT_SURFACE_CONTAINER_HIGH),
            Triple("light error label on a field", Palette.LIGHT_ERROR, Palette.LIGHT_SURFACE_CONTAINER_HIGH),
            Triple("dark label on a destructive button", Palette.DARK_ON_ERROR, Palette.DARK_ERROR),
            Triple("light label on a destructive button", Palette.LIGHT_ON_ERROR, Palette.LIGHT_ERROR),
            Triple("dark failure on its container", Palette.DARK_ON_ERROR_CONTAINER, Palette.DARK_ERROR_CONTAINER),
            Triple("light failure on its container", Palette.LIGHT_ON_ERROR_CONTAINER, Palette.LIGHT_ERROR_CONTAINER),
        )
        for ((what, foreground, background) in pairs) {
            val ratio = contrast(foreground, background)
            assertTrue(ratio >= 4.5, "$what is ${ratio.round()}:1, below the 4.5 text needs")
        }
    }

    @Test
    fun `R-ACCESS-02 the edge of a control stands out from the surface it sits on`() {
        // The outline is what draws a secondary button and an unchecked switch; a control whose
        // only edge is below 3:1 is a control that is only found by touching it (WCAG 1.4.11).
        val pairs = listOf(
            Triple("dark outline on surface", Palette.DARK_OUTLINE, Palette.DARK_SURFACE),
            Triple("dark outline on background", Palette.DARK_OUTLINE, Palette.DARK_BACKGROUND),
            Triple("lifted dark outline on lifted surface", Palette.DARK_OUTLINE_LIFTED, Palette.DARK_SURFACE_LIFTED),
            Triple("light outline on surface", Palette.LIGHT_OUTLINE, Palette.LIGHT_SURFACE),
            Triple("light outline on background", Palette.LIGHT_OUTLINE, Palette.LIGHT_BACKGROUND),
        )
        for ((what, edge, background) in pairs) {
            val ratio = contrast(edge, background)
            assertTrue(ratio >= 3.0, "$what is ${ratio.round()}:1, below the 3 a control's edge needs")
        }
    }

    @Test
    fun `R-ACCESS-03 the shield stays legible on the plate a release ships`() {
        // The launcher icon, the splash and both in-app marks put the fixed shield art on
        // LIGHT_PRIMARY_CONTAINER. Android's own check reads the plate of the variant under test,
        // and the debug build repaints it, so the release plate is pinned here, at the token.
        for (teal in listOf(LogoPalette.TEAL_DARK, LogoPalette.TEAL_LIGHT)) {
            val ratio = contrast(Palette.LIGHT_PRIMARY_CONTAINER, teal)
            assertTrue(ratio >= 4.0, "the shield measures ${ratio.round()}:1 on the release plate")
        }
    }

    @Test
    fun `a category glyph is legible on its own tile in both themes`() {
        // The tile is the tint at its low alpha over the surface underneath, so the glyph is
        // read against that blend and not against the bare canvas.
        for (category in CategoryStyle.all) {
            for (dark in listOf(true, false)) {
                val surface = if (dark) Palette.DARK_SURFACE else Palette.LIGHT_SURFACE
                val tint = category.tint(dark)
                val tile = blend(tint, surface, Metrics.Alpha.TILE / 100.0)
                val ratio = contrast(tint, tile)
                assertTrue(ratio >= 3.0, "${category.key} on ${if (dark) "dark" else "light"} is ${ratio.round()}:1, below 3")
            }
        }
    }

    /**
     * The word beside the tile — the badge at the top of an entry — is read on the same tinted
     * blend, and a word is held to 4.5 where a glyph is held to 3. That is why the badge says
     * its word in the surface's own ink rather than in the kind's colour: on the light theme the
     * tint on its own tile measures 3.0, which is fine for a shape and not for text.
     */
    @Test
    fun `a category badge's word is readable on its own tile in both themes`() {
        for (category in CategoryStyle.all) {
            for (dark in listOf(true, false)) {
                val surface = if (dark) Palette.DARK_SURFACE else Palette.LIGHT_SURFACE
                val ink = if (dark) Palette.DARK_ON_SURFACE else Palette.LIGHT_ON_SURFACE
                val tile = blend(category.tint(dark), surface, Metrics.Alpha.TILE / 100.0)
                val ratio = contrast(ink, tile)
                assertTrue(ratio >= 4.5, "${category.key} on ${if (dark) "dark" else "light"} is ${ratio.round()}:1, below 4.5")
            }
        }
    }

    /**
     * Every card face carries the same white ink, so every face has to hold it. The number, the
     * holder and the expiry are all drawn on the colour the owner picked, and a face that fails
     * this is a card whose digits cannot be read in daylight.
     */
    @Test
    fun `white reads on every card face`() {
        for (face in CardFaces.all) {
            val ratio = contrast(CardFaces.ON_FACE, face)
            assertTrue(ratio >= 4.5, "white on ${face.toString(16)} is ${ratio.round()}:1, below 4.5")
        }
    }

    @Test
    fun `R-CARD-06 a card wears its bank's colour when none was chosen`() {
        val garanti = 0xFF009142
        assertEquals(CardFaces.ofBank(garanti), CardFaces.of(0, garanti))
    }

    @Test
    fun `R-CARD-06 a card keeps the colour that was chosen when its bank is known`() {
        assertEquals(CardFaces.all.drop(1), (1..CardFaces.all.lastIndex).map { CardFaces.of(it, bank = 0xFF009142) })
    }

    @Test
    fun `R-CARD-06 a card is teal when no colour was chosen and its bank is unknown`() {
        assertEquals(CardFaces.TEAL, CardFaces.of(0, bank = null))
    }

    @Test
    fun `R-CARD-07 a security code is readable on its strip`() {
        assertTrue(contrast(CardFaces.ON_SIGNATURE, CardFaces.SIGNATURE) >= 4.5)
    }

    @Test
    fun `two kinds of entry never look like each other`() {
        // Colour is the first thing read on a row. Two tints close enough to be confused would
        // make the tile decoration rather than information.
        for (dark in listOf(true, false)) {
            val tints = CategoryStyle.all.map { it.key to it.tint(dark) }
            for (i in tints.indices) {
                for (j in i + 1 until tints.size) {
                    val (a, first) = tints[i]
                    val (b, second) = tints[j]
                    val apart = distance(first, second)
                    assertTrue(apart >= 60, "$a and $b are $apart apart in ${if (dark) "dark" else "light"}; that reads as one colour")
                }
            }
        }
    }

    // ── The vocabulary ──────────────────────────────────────────────────────

    @Test
    fun `every glyph the product names has geometry`() {
        for (name in Glyphs.all) {
            val path = assertNotNull(GlyphPaths.of(name), "no geometry for \"$name\"")
            assertTrue(path.isNotEmpty(), "\"$name\" draws nothing")
            assertTrue(path.first() == 'M', "\"$name\" does not begin by moving somewhere")
            assertTrue(path.last() == 'Z', "\"$name\" is not closed, so a fill would be undefined")
            for (character in path) {
                assertTrue(
                    character.isDigit() || character in " .-" || character in "MmLlHhVvCcSsQqTtAaZ",
                    "\"$name\" holds $character, which is not path data",
                )
            }
        }
    }

    @Test
    fun `the glyph list has no duplicates and nothing spare`() {
        assertEquals(Glyphs.all.size, Glyphs.all.toSet().size, "a name is listed twice")
        for (mirrored in GlyphPaths.autoMirrored) {
            assertTrue(mirrored in Glyphs.all, "\"$mirrored\" is mirrored but is not a name")
        }
    }

    @Test
    fun `every kind of entry has a look and an unknown kind has none`() {
        assertEquals(5, CategoryStyle.all.size)
        for (category in CategoryStyle.all) {
            assertEquals(category, CategoryStyle.of(category.key))
            assertNotNull(GlyphPaths.of(category.glyph), "${category.key} points at a glyph that does not exist")
        }
        assertNull(CategoryStyle.of("passport"))
    }

    // ── The numbers ─────────────────────────────────────────────────────────

    @Test
    fun `anything a finger has to hit is large enough`() {
        assertTrue(Metrics.Size.TOUCH_TARGET >= 48)
        assertTrue(Metrics.Size.FAB >= Metrics.Size.TOUCH_TARGET)
        assertTrue(Metrics.Size.FIELD >= Metrics.Size.TOUCH_TARGET)
        // A glyph is drawn smaller than the target it sits in; the gap is the point.
        assertTrue(Metrics.Size.GLYPH < Metrics.Size.TOUCH_TARGET)
    }

    @Test
    fun `nothing moves for longer than the budget`() {
        for (duration in listOf(Motion.QUICK_MS, Motion.STANDARD_MS, Motion.EXIT_MS, Motion.SHAKE_MS)) {
            assertTrue(duration in 1..Motion.MAX_MS, "$duration ms is outside the budget")
        }
        assertTrue(Motion.EXIT_MS < Motion.STANDARD_MS, "leaving should be quicker than arriving")
    }

    @Test
    fun `the type scale only ever goes up`() {
        val ladder = listOf(
            TypeScale.labelSmall, TypeScale.bodySmall, TypeScale.bodyMedium, TypeScale.bodyLarge,
            TypeScale.titleMedium, TypeScale.titleLarge, TypeScale.headlineSmall,
            TypeScale.headlineMedium, TypeScale.headlineLarge,
        )
        val desk = TypeScale.Desktop
        val deskLadder = listOf(
            desk.labelSmall, desk.bodySmall, desk.bodyMedium, desk.bodyLarge, desk.titleMedium,
            desk.titleLarge, desk.headlineSmall, desk.headlineMedium, TypeScale.headlineLarge,
        )
        for (scale in listOf(ladder, deskLadder)) {
            for (i in 1 until scale.size) {
                assertTrue(scale[i].sizeSp >= scale[i - 1].sizeSp, "step $i of the scale goes backwards")
            }
            for (style in scale) {
                assertTrue(style.lineHeightSp > style.sizeSp, "a line is shorter than the letters on it")
            }
        }
    }

    // ── Colour arithmetic ───────────────────────────────────────────────────

    private fun channel(argb: Long, shift: Int): Double = ((argb shr shift) and 0xFF).toDouble() / 255.0

    /** WCAG relative luminance. */
    private fun luminance(argb: Long): Double {
        fun linear(component: Double) = if (component <= 0.03928) component / 12.92 else ((component + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(channel(argb, 16)) + 0.7152 * linear(channel(argb, 8)) + 0.0722 * linear(channel(argb, 0))
    }

    private fun contrast(a: Long, b: Long): Double {
        val first = luminance(a)
        val second = luminance(b)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    /** [over] laid on [under] at [alpha], the way a tinted tile is actually drawn. */
    private fun blend(over: Long, under: Long, alpha: Double): Long {
        fun mix(shift: Int): Long {
            val value = ((over shr shift) and 0xFF).toDouble() * alpha + ((under shr shift) and 0xFF).toDouble() * (1 - alpha)
            return value.toLong().coerceIn(0, 255)
        }
        return (0xFFL shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** How far apart two colours are, as a plain sum over the channels. */
    private fun distance(a: Long, b: Long): Int {
        var total = 0
        for (shift in listOf(16, 8, 0)) {
            val difference = ((a shr shift) and 0xFF) - ((b shr shift) and 0xFF)
            total += if (difference < 0) (-difference).toInt() else difference.toInt()
        }
        return total
    }

    private fun Double.round(): String {
        val scaled = (this * 100).toLong()
        return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
    }
}
