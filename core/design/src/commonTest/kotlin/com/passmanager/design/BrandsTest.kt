package com.passmanager.design

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrandsTest {

    private val bundle = """
        # slug, names, colour, licence, domains, path
        github	GitHub	181717	none	github.com	M0 0h24v24H0z
        google	Google	4285F4	none	google.com	M0 0h24v24H0z
        gmail	Gmail	EA4335	none	gmail.com,mail.google.com	M0 0h24v24H0z
        paypal	PayPal	002991	CC0-1.0	paypal.com	M0 0h24v24H0z
        isbankasi	İş Bankası,İşbank	1A3050	none	isbank.com.tr	-
    """.trimIndent()

    private fun brandOf(address: String, name: String = ""): String? =
        brandsFor(bundle, listOf(BrandQuery(address, name))).single()?.slug

    // ── R-ICON-03: the address names the brand ──────────────────────────────

    @Test
    fun `R-ICON-03 brand is the one whose domain the address is`() {
        assertEquals("github", brandOf("github.com"))
    }

    @Test
    fun `R-ICON-03 brand is found when address is a full URL with path and query`() {
        assertEquals("github", brandOf("https://github.com/login?return_to=%2F#top"))
    }

    @Test
    fun `R-ICON-03 brand is found when address is a subdomain of the brand's domain`() {
        assertEquals("github", brandOf("https://gist.github.com/"))
    }

    @Test
    fun `R-ICON-03 brand is the most specific when address is a subdomain another brand lists`() {
        assertEquals("gmail", brandOf("https://mail.google.com/mail/u/0"))
    }

    @Test
    fun `R-ICON-03 brand is found when address has capitals a port and a trailing dot`() {
        assertEquals("github", brandOf("HTTPS://GitHub.com.:443/"))
    }

    @Test
    fun `R-ICON-03 each query gets its own brand when several are asked at once`() {
        val found = brandsFor(bundle, listOf(BrandQuery("gmail.com", ""), BrandQuery("", ""), BrandQuery("paypal.com", "")))
        assertEquals(listOf("gmail", null, "paypal"), found.map { it?.slug })
    }

    // ── R-ICON-04: the brand's name elsewhere in the address ────────────────

    @Test
    fun `R-ICON-04 brand is absent when the brand's domain is followed by another`() {
        assertNull(brandOf("https://paypal.com.evil.tr/login"))
    }

    @Test
    fun `R-ICON-04 brand is absent when the brand's name is part of a longer label`() {
        assertNull(brandOf("https://evilpaypal.com/"))
    }

    @Test
    fun `R-ICON-04 brand is absent when the brand's domain is the user part of the address`() {
        assertNull(brandOf("https://paypal.com@evil.tr/"))
    }

    @Test
    fun `R-ICON-04 brand is absent when the address spells the domain in look-alike letters`() {
        // The first a is Cyrillic U+0430.
        assertNull(brandOf("https://pаypal.com/"))
    }

    // ── R-ICON-05: no address, so the name decides ──────────────────────────

    @Test
    fun `R-ICON-05 brand is found when address is blank and name is the brand's title in any case`() {
        assertEquals("github", brandOf("", name = " github "))
    }

    @Test
    fun `R-ICON-05 brand is absent when address is blank and name only contains the title`() {
        assertNull(brandOf("", name = "GitHub work"))
    }

    @Test
    fun `R-ICON-05 brand is absent when address matches nothing and name is a title`() {
        assertNull(brandOf("https://paypal.com.evil.tr/", name = "PayPal"))
    }

    @Test
    fun `R-ICON-05 brand is found by any of its names when address is blank`() {
        assertEquals("isbankasi", brandOf("", name = "iş bankası"))
        assertEquals("isbankasi", brandOf("", name = "İŞBANK"))
    }

    // ── R-ICON-10: a brand whose logo the bundle does not carry ─────────────

    @Test
    fun `R-ICON-10 brand has its colour and no path when the bundle carries no logo for it`() {
        val brand = brandsFor(bundle, listOf(BrandQuery("https://www.isbank.com.tr/", ""))).single()
        assertEquals(0xFF1A3050, brand?.colour)
        assertNull(brand?.path)
    }

    // ── R-ICON-06: a logo is legible on its own tile ────────────────────────

    @Test
    fun `R-ICON-06 brand mark clears 3 to 1 on its tile for every colour on the light theme`() {
        assertTrue(everyColour().all { legible(brandMark(it, dark = false), dark = false) })
    }

    @Test
    fun `R-ICON-06 brand mark clears 3 to 1 on its tile for every colour on the dark theme`() {
        assertTrue(everyColour().all { legible(brandMark(it, dark = true), dark = true) })
    }

    @Test
    fun `R-ICON-06 brand mark is the brand's colour when that colour already clears 3 to 1`() {
        assertEquals(0xFF1877F2, brandMark(0xFF1877F2, dark = false))
    }

    @Test
    fun `R-ICON-06 brand mark is the theme's ink when the brand has no hue`() {
        assertEquals(Palette.DARK_ON_SURFACE, brandMark(0xFF000000, dark = true))
    }

    @Test
    fun `R-ICON-06 brand mark keeps the brand's hue when it has to change the colour`() {
        val spotify = 0xFF1DB954
        assertTrue(abs(hue(brandMark(spotify, dark = false)) - hue(spotify)) < 2.0)
    }

    // ── helpers: the same arithmetic DesignTest uses, kept apart on purpose ──

    /** 4,096 colours: every channel in steps of 17, which includes black, white and the greys. */
    private fun everyColour(): Sequence<Long> = sequence {
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            yield(0xFF000000 or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
        }
    }

    private fun legible(mark: Long, dark: Boolean): Boolean {
        val surface = if (dark) Palette.DARK_SURFACE else Palette.LIGHT_SURFACE
        val tile = blend(mark, surface, Metrics.Alpha.TILE / 100.0)
        return contrast(mark, tile) >= 3.0
    }

    private fun channels(c: Long) = Triple(((c shr 16) and 0xFF) / 255.0, ((c shr 8) and 0xFF) / 255.0, (c and 0xFF) / 255.0)

    private fun blend(fg: Long, bg: Long, alpha: Double): Long {
        val (fr, fgc, fb) = channels(fg)
        val (br, bgc, bb) = channels(bg)
        fun mix(f: Double, b: Double) = (((f * alpha) + (b * (1 - alpha))) * 255).let { kotlin.math.round(it).toLong() }
        return 0xFF000000 or (mix(fr, br) shl 16) or (mix(fgc, bgc) shl 8) or mix(fb, bb)
    }

    private fun luminance(c: Long): Double {
        fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        val (r, g, b) = channels(c)
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Hue in degrees. */
    private fun hue(c: Long): Double {
        val (r, g, b) = channels(c)
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val d = hi - lo
        val h = when (hi) {
            r -> ((g - b) / d).mod(6.0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return h * 60
    }

    @Test
    fun `R-FLOW-24 a site is called by its host when no brand is known and by its brand otherwise`() {
        assertEquals("GitHub", siteName(bundle, "https://github.com/login"))
        assertEquals("İş Bankası", siteName(bundle, "https://www.isbank.com.tr/"))
        assertEquals("ornek.com.tr", siteName(bundle, "www.ornek.com.tr/giris"))
        assertNull(siteName(bundle, "github"))
    }
}
