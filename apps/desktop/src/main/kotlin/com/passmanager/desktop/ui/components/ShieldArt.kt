package com.passmanager.desktop.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import com.passmanager.design.Logo
import com.passmanager.design.LogoPalette
import com.passmanager.design.Palette
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * The brand mark: the vault shield on a rounded mint plate.
 *
 * The drawing is the phone's own file, `ic_vault_shield.xml`, which the build packs as a
 * resource, and [drawMark] is the only thing that draws it here. So the window, the dock,
 * the menu entry, the installer and the phone show one shield, and an edit to it reaches all.
 *
 * The plate is the fixed [Palette.LIGHT_PRIMARY_CONTAINER] in *both* themes: the shield is fixed
 * light-scheme colour, and on the dark scheme's container it measured 1.22:1.
 */
@Composable
fun AppShieldLogo(size: Dp, modifier: Modifier = Modifier) {
    // Keyed on the pixel size, so a 150% display, or a drag to one, draws it again rather than
    // stretching a stale raster.
    val px = with(LocalDensity.current) { size.roundToPx() }
    Image(mark(px), contentDescription = "PassManager", modifier = modifier.size(size))
}

/** The mark at each size a taskbar, a dock or an installer asks for. */
fun appIcons(): List<BufferedImage> = listOf(16, 24, 32, 48, 64, 128, 256).map { px ->
    if (px <= KeptPx) mark(px).toAwtImage() else drawMark(px).run { toAwtImage().also { asSkiaBitmap().close() } }
}

/**
 * The mark at [px] pixels a side. Each size is drawn once and kept: the first drawing takes 70 ms,
 * and [appIcons], called before there is a window, leaves the small ones done.
 * Nothing over [KeptPx] is kept: only a dock asks for it, and it is nine tenths of the memory.
 */
private fun mark(px: Int): ImageBitmap = marks.computeIfAbsent(px, ::drawMark)

private val marks = ConcurrentHashMap<Int, ImageBitmap>()

/**
 * Draws the mark for exactly [px] pixels a side: large first, then halved until it fits, so every
 * pixel is the average of what lies under it. The circuit lines are a seventh of a pixel wide at
 * 16 px, and drawn directly they come and go with where they happen to fall.
 */
private fun drawMark(px: Int): ImageBitmap {
    val times = (LargePx / px).takeHighestOneBit().coerceAtLeast(1)
    val side = px * times
    val large = ImageBitmap(side, side)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(large), Size(side.toFloat(), side.toFloat())) {
        drawPlate(edge = (px * EdgeShare).coerceAtLeast(1f).roundToInt() * times.toFloat())
        drawShield(margin = shieldMargin(px) * times.toFloat())
    }
    return generateSequence(large, ::halved).first { it.width == px }
}

/** Half the size, and [image] is let go: linear filtering at exactly a half is the average of four pixels. */
private fun halved(image: ImageBitmap): ImageBitmap {
    val half = ImageBitmap(image.width / 2, image.height / 2)
    val linear = Paint().apply { filterQuality = FilterQuality.Low }
    Canvas(half).drawImageRect(image, dstSize = IntSize(half.width, half.height), paint = linear)
    image.asSkiaBitmap().close()
    return half
}

/**
 * Whole pixels between the shield and the plate's top and bottom, so its tip and its cap are
 * sharp. From [FullPx] up the shield has the share of the plate it has on the phone; below, it
 * takes more of it, because there the plate is the part that can be spared: all but the hairline
 * and one clear pixel inside it.
 */
private fun shieldMargin(px: Int): Int {
    val smallness = ((FullPx - px) / (FullPx - SmallestPx).toFloat()).coerceIn(0f, 1f)
    val share = lerp(Logo.FILL_FRACTION, SmallestShare, smallness)
    return (px * (1 - share) / 2).roundToInt().coerceAtLeast(2)
}

/** The hairline is what shows the plate on a light window, where the mint alone measures 1.1:1. */
private fun DrawScope.drawPlate(edge: Float) {
    val radius = size.width * Logo.PLATE_RADIUS_PERCENT / 100
    drawRoundRect(Color(Palette.LIGHT_PRIMARY_CONTAINER), cornerRadius = CornerRadius(radius))
    drawRoundRect(
        Color(LogoPalette.TEAL_LIGHT).copy(alpha = EdgeAlpha),
        topLeft = Offset(edge / 2, edge / 2),
        size = Size(size.width - edge, size.height - edge),
        cornerRadius = CornerRadius(radius - edge / 2),
        style = Stroke(edge),
    )
}

private fun DrawScope.drawShield(margin: Float) {
    val scale = (size.height - 2 * margin) / ArtHeight
    withTransform({
        translate((size.width - ArtWidth * scale) / 2, margin)
        scale(scale, scale, pivot = Offset.Zero)
        translate(-ArtLeft, -ArtTop)
    }) {
        for (part in shield) drawPath(part.path, part.colour, style = part.style)
    }
}

/** One `<path>` of the phone's drawing. */
private class Part(val path: Path, val colour: Color, val style: DrawStyle)

private val shield: List<Part> by lazy {
    val xml = requireNotNull(Part::class.java.getResource("/ic_vault_shield.xml")) { "the shield is not packed" }.readText()
    Regex("<path [^>]+>").findAll(xml).map { element ->
        val attributes = Regex("""android:(\w+)="([^"]+)"""").findAll(element.value)
            .associate { it.groupValues[1] to it.groupValues[2] }
        val line = attributes["strokeWidth"]?.toFloat()
        Part(
            PathParser().parsePathString(attributes.getValue("pathData")).toPath(),
            Colours.getValue(attributes.getValue(if (line == null) "fillColor" else "strokeColor")),
            if (line == null) Fill else Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }.toList()
}

private val Colours = mapOf(
    "@color/logo_teal_dark" to Color(LogoPalette.TEAL_DARK),
    "@color/logo_teal_light" to Color(LogoPalette.TEAL_LIGHT),
    "@color/logo_inner_left" to Color(LogoPalette.INNER_LEFT),
    "@color/logo_inner_right" to Color(LogoPalette.INNER_RIGHT),
    "@color/logo_circuit_left" to Color(LogoPalette.CIRCUIT_LEFT),
    "@color/logo_circuit_right" to Color(LogoPalette.CIRCUIT_RIGHT),
)

/** The box the drawing fills, in its own units. */
private const val ArtLeft = 60f
private const val ArtTop = 135f
private const val ArtWidth = 280f
private const val ArtHeight = 335f

/** The lock screen's mark on a 100% display is the largest kept. */
private const val KeptPx = 64

private const val LargePx = 256
private const val FullPx = 64
private const val SmallestPx = 16
private const val SmallestShare = 7 / 8f
private const val EdgeShare = 1 / 60f
private const val EdgeAlpha = 0.20f
