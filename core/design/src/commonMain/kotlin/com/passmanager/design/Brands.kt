package com.passmanager.design

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** What an entry is recognised by: its web address, and its name (a bank entry's bank, anything else's title). */
public class BrandQuery(public val address: String, public val name: String)

/** The side of the square logo paths are drawn on. Large, so that paths can be whole numbers. */
public const val BrandCanvas: Int = 1200

public class Brand internal constructor(
    public val slug: String,
    public val title: String,
    /** ARGB. A tile draws [brandMark] of it, not this. */
    public val colour: Long,
    /** One SVG path on a [BrandCanvas] square; null when the bundle has no logo for it. */
    public val path: String?,
)

/**
 * The brand each of [queries] shows, in their order. [bundle] is written by `tools/brands`, one tab-separated brand a
 * line: slug, names, `RRGGBB`, licence, domains, path or `-`. The first name is the title.
 *
 * A host matches itself, then each parent, by whole labels only, so `paypal.com.evil.tr` is not PayPal. A domain written
 * `=x.com` has customers' pages under it and matches only itself and its `www.`. The name counts only when there is no
 * address: a title must never dress up an address that matches nothing.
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

/** The brand's title or else the host; null when [address] names no site. */
public fun siteName(bundle: String, address: String): String? = hostOf(address)?.let { host ->
    brandsFor(bundle, listOf(BrandQuery(address, name = ""))).single()?.title ?: host.removePrefix("www.")
}

/** Most specific first. */
private fun keysOf(query: BrandQuery): List<String> {
    if (query.address.isBlank()) {
        return if (query.name.isBlank()) emptyList() else listOf(nameKey(query.name))
    }
    val host = hostOf(query.address) ?: return emptyList()
    val labels = host.split('.')
    // Never down to one label: a bare top-level domain is everybody's.
    return listOf(hostKey("=" + host.removePrefix("www."))) + (0..labels.size - 2).map { hostKey(labels.subList(it, labels.size).joinToString(".")) }
}

/** Null for a host with anything but ASCII letters, digits, dots and hyphens, which also refuses look-alike letters. */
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

/** Prefixed, because domains and names share one map. */
private fun hostKey(host: String) = "h:$host"

/** Folds both Turkish i's onto i: `"İ".lowercase()` is i and a combining dot. */
private fun nameKey(name: String) = "n:" + name.trim().lowercase().replace("̇", "").replace('ı', 'i')

/**
 * The colour a logo is drawn in on its tile: the brand's own if it clears 3:1 there. Otherwise a colour with a hue is
 * lightened or darkened until it does, and one without takes the theme's ink.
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
    // The bounds keep a palette on which even black or white fails from looping forever.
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

private const val MinMarkContrast = 3.0

/** Outside these a colour counts as having no hue. */
private const val MinSaturation = 0.2
private const val MinLightness = 0.12
private const val MaxLightness = 0.92

private const val LightnessStep = 0.01
