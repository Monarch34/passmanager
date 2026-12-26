package com.passmanager.design

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * What an entry offers to be recognised by: the web address it is for, and the name its owner
 * gave it (a bank entry's bank, anything else's title).
 *
 * Kept to two plain strings so the phone, the desktop's own vault, the list the phone sends the
 * desktop and iOS can each say what their entry is without this module knowing any of them.
 */
public class BrandQuery(public val address: String, public val name: String)

/**
 * The side of the square a logo's path is drawn on. The glyphs' 24 units, each cut in 50 so that a
 * path is whole numbers: a third smaller in the bundle, and off by less than a twentieth of a pixel.
 */
public const val BrandCanvas: Int = 1200

/** One brand as the bundle holds it. */
public class Brand internal constructor(
    public val slug: String,
    public val title: String,
    /** The brand's own colour, ARGB. A tile draws [brandMark] of it, not this. */
    public val colour: Long,
    /** Its logo: one SVG path on a square of [BrandCanvas] units; null when the bundle has only its colour. */
    public val path: String?,
)

/**
 * The brand each of [queries] would show, in their order, from [bundle]: the text file the
 * applications ship, one brand a line (slug, comma-separated names, `RRGGBB`, licence,
 * comma-separated domains, path or `-`; tab-separated; `#` starts a comment). A brand is called
 * by the first of its names and found by any. `tools/brands` writes it.
 *
 * Only the brands asked for are kept. The rest of the file is read past, not held: the owner's
 * vault matches a few dozen of six hundred, and a logo nobody sees is memory for nothing.
 *
 * An address is matched by its host and then by each parent of it, label by label from the
 * left, so `mail.google.com` is Gmail before it is Google. Only whole labels from the right
 * ever match: `paypal.com.evil.tr` and `evilpaypal.com` are not PayPal, and neither is the
 * user part of `paypal.com@evil.tr`. A domain the bundle writes with a `=` before it has its
 * customers' pages under it (`somebody.wordpress.com`), and matches only itself and its
 * `www.`. A host in anything but ASCII letters, digits, dots and hyphens matches nothing,
 * which is where a look-alike letter ends up. The name is consulted only when there is no
 * address at all: an address that names no brand is a stronger statement than a title that
 * does, and a title alone must never dress up an address.
 */
public fun brandsFor(bundle: String, queries: List<BrandQuery>): List<Brand?> {
    val keys = queries.map(::keysOf)
    val wanted = keys.flatten().toSet()
    val found = HashMap<String, Brand>()
    for (line in bundle.lineSequence()) {
        if (line.isEmpty() || line.startsWith('#')) continue
        val fields = line.split('\t')
        require(fields.size == BundleFields) { "a brand bundle line has ${fields.size} fields, not $BundleFields: $line" }
        val names = fields[1].split(',')
        val lineKeys = fields[4].split(',').map(::hostKey) + names.map(::nameKey)
        if (lineKeys.none { it in wanted }) continue
        val path = fields[5].takeIf { it != NoPath }
        val brand = Brand(slug = fields[0], title = names.first(), colour = OPAQUE or fields[2].toLong(16), path = path)
        for (key in lineKeys) if (key in wanted) found[key] = brand
    }
    return keys.map { candidates -> candidates.firstNotNullOfOrNull { found[it] } }
}

/** What the site at [address] is called: its brand in [bundle], or its own host; null when it names no site. */
public fun siteName(bundle: String, address: String): String? = hostOf(address)?.let { host ->
    brandsFor(bundle, listOf(BrandQuery(address, name = ""))).single()?.title ?: host.removePrefix("www.")
}

/** The keys a query could be found under, most specific first. */
private fun keysOf(query: BrandQuery): List<String> {
    if (query.address.isBlank()) {
        return if (query.name.isBlank()) emptyList() else listOf(nameKey(query.name))
    }
    val host = hostOf(query.address) ?: return emptyList()
    val labels = host.split('.')
    // Down to two labels and never one: a bare top-level domain is shared by everybody.
    return listOf(hostKey("=" + host.removePrefix("www."))) + (0..labels.size - 2).map { hostKey(labels.subList(it, labels.size).joinToString(".")) }
}

/**
 * The host of an address, lower-cased, or null when the address has none this matcher trusts.
 * Common Kotlin has no URL parser, and this needs only the authority: scheme, path, query,
 * fragment, user part and port are cut off around it.
 */
private fun hostOf(address: String): String? {
    var rest = address.trim().lowercase()
    val scheme = rest.indexOf("://")
    if (scheme >= 0) rest = rest.substring(scheme + 3)
    val host = rest
        .substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfterLast('@')
        .substringBefore(':')
        .removeSuffix(".")
    if (host.isEmpty() || host.any { it !in 'a'..'z' && it !in '0'..'9' && it != '.' && it != '-' }) return null
    val labels = host.split('.')
    return host.takeIf { labels.size >= 2 && labels.none(String::isEmpty) }
}

/** Domains and names share one map, and a name could otherwise be spelled like a domain. */
private fun hostKey(host: String) = "h:$host"

/**
 * A name as it is compared: trimmed, and in lower case with the dotted and dotless i folded
 * onto i, because `"İ".lowercase()` is i and a combining dot.
 */
private fun nameKey(name: String) = "n:" + name.trim().lowercase().replace("̇", "").replace('ı', 'i')

/**
 * The colour a logo is drawn in on its tile: the brand's own when it clears 3:1 on the tile's
 * blend of itself, like a category's glyph does (`DesignTest`).
 *
 * When it does not, the answer depends on whether the brand has a hue at all. Black, white and
 * grey are not a colour a brand is recognised by — X, Apple and GitHub publish their marks in
 * either — so those take the theme's ink. A coloured brand keeps its hue and saturation and
 * only moves its lightness away from the surface until it clears 3:1, the way the category
 * tints are lifted for the dark theme: Spotify's green stays green on a white list.
 */
public fun brandMark(colour: Long, dark: Boolean): Long {
    val surface = if (dark) Palette.DARK_SURFACE else Palette.LIGHT_SURFACE
    if (legible(colour, surface)) return colour or OPAQUE
    val ink = if (dark) Palette.DARK_ON_SURFACE else Palette.LIGHT_ON_SURFACE
    val (hue, lightness, saturation) = hls(colour)
    if (saturation < MinSaturation || lightness < MinLightness || lightness > MaxLightness) return ink
    val step = if (dark) LightnessStep else -LightnessStep
    var l = lightness
    var mark = colour
    // Bounded by black and white, which clear 3:1 on today's surfaces; a palette that made
    // them fail would get the ink rather than a loop that never ends.
    while (!legible(mark, surface) && l > 0.0 && l < 1.0) {
        l = (l + step).coerceIn(0.0, 1.0)
        mark = fromHls(hue, l, saturation)
    }
    return if (legible(mark, surface)) mark else ink
}

private fun legible(mark: Long, surface: Long): Boolean =
    contrast(mark, blend(mark, surface, Metrics.Alpha.TILE / 100.0)) >= MinMarkContrast

internal fun channel(c: Long, shift: Int): Double = ((c shr shift) and 0xFF) / 255.0

internal fun argb(r: Double, g: Double, b: Double): Long {
    fun byte(v: Double) = kotlin.math.round(v.coerceIn(0.0, 1.0) * 255).toLong()
    return OPAQUE or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
}

private fun blend(fg: Long, bg: Long, alpha: Double): Long {
    fun mix(shift: Int) = channel(fg, shift) * alpha + channel(bg, shift) * (1 - alpha)
    return argb(mix(16), mix(8), mix(0))
}

internal fun contrast(a: Long, b: Long): Double {
    fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    fun luminance(c: Long) = 0.2126 * lin(channel(c, 16)) + 0.7152 * lin(channel(c, 8)) + 0.0722 * lin(channel(c, 0))
    val la = luminance(a)
    val lb = luminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

private fun hls(c: Long): Triple<Double, Double, Double> {
    val r = channel(c, 16)
    val g = channel(c, 8)
    val b = channel(c, 0)
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val l = (hi + lo) / 2
    val d = hi - lo
    if (d == 0.0) return Triple(0.0, l, 0.0)
    val s = if (l <= 0.5) d / (hi + lo) else d / (2 - hi - lo)
    val h = when (hi) {
        r -> ((g - b) / d).mod(6.0)
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    } / 6
    return Triple(h, l, s)
}

private fun fromHls(h: Double, l: Double, s: Double): Long {
    val q = if (l < 0.5) l * (1 + s) else l + s - l * s
    val p = 2 * l - q
    fun part(t0: Double): Double {
        val t = t0.mod(1.0)
        return when {
            t < 1.0 / 6 -> p + (q - p) * 6 * t
            t < 1.0 / 2 -> q
            t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
            else -> p
        }
    }
    return argb(part(h + 1.0 / 3), part(h), part(h - 1.0 / 3))
}

private const val BundleFields = 6
private const val NoPath = "-"
private const val OPAQUE = 0xFF000000

/** The bar a category's glyph is held to on its tile, and so a logo's. */
private const val MinMarkContrast = 3.0

/** Below this saturation, or this near black or white, a brand colour is taken to have no hue. */
private const val MinSaturation = 0.2
private const val MinLightness = 0.12
private const val MaxLightness = 0.92

/** One percent of lightness a step: fine enough that the result is the nearest legible shade. */
private const val LightnessStep = 0.01
