package com.passmanager.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.passmanager.design.CardFaces
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.Motion
import kotlin.math.roundToInt

/** [emblem] is null when the bank is not known, [networkMark] when the bundle has no mark for [network]. */
@Immutable
class CardLook(val face: Color, val emblem: ImageVector?, val network: String?, val networkMark: ImageVector?) {
    /** Unspecified leaves a mark its own colours. */
    internal val networkInk: Color get() = if (networkMark === MastercardMark) Color.Unspecified else Ink
}

/** What is hidden is dots already, so nothing here holds more of a card than the screen shows (ADR-0013). */
@Immutable
class CardPrint(
    val title: String,
    /** In its printed groups; empty when the card has no number yet. */
    val number: List<String>,
    val expiry: String,
    val holder: String,
    val code: String,
    /** An Amex has its code beside the number. */
    val codeOnFront: Boolean,
) {
    val hasBack: Boolean get() = code.isNotEmpty() && !codeOnFront
}

/**
 * A touch turns it and does nothing else: one that also copied would put a number on the clipboard by
 * accident. [onTurn] is null for a card that is only looked at. The front is always laid out, so that both
 * sides are one size.
 */
@Composable
fun VirtualCard(look: CardLook, print: CardPrint, back: Boolean, onTurn: (() -> Unit)?, modifier: Modifier = Modifier) {
    val goal = if (back && print.hasBack) HalfTurn else 0f
    val turning by animateFloatAsState(goal, tween(Motion.MAX_MS), label = "turn")
    val turn = if (LocalReducedMotion.current) goal else turning
    val turned = turn > HalfTurn / 2
    val pressed = onTurn?.takeIf { print.hasBack }
    Box(
        modifier
            .widthIn(max = Metrics.Size.CARD_FACE_MAX.dp)
            .graphicsLayer {
                rotationY = turn
                // Far enough that the near edge, which grows halfway round, stays under the page's top.
                cameraDistance = CameraDistance * density
            }
            .clip(CardCorners)
            .drawBehind { shadedFace(look.face) }
            .border(Metrics.Stroke.HAIRLINE.dp, CardEdge, CardCorners)
            .then(
                if (pressed == null) Modifier else Modifier.clickable(
                    onClickLabel = if (back) "turn to the front" else "turn over to the security code",
                    role = Role.Button,
                    onClick = pressed,
                ),
            ),
    ) {
        Front(look, print, pressed != null, if (turned) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)
        if (turned) Back(look, print, pressed != null, Modifier.matchParentSize().graphicsLayer { rotationY = HalfTurn })
    }
}

/** Every dp and sp is made smaller, so the letters follow [width] and not the text size (R-ACCESS-04). */
@Composable
fun SmallVirtualCard(look: CardLook, print: CardPrint, back: Boolean, width: Dp) {
    val scale = width / SmallCardDrawnAt
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * scale, fontScale = 1f)) {
        VirtualCard(look, print, back, onTurn = null, Modifier.width(SmallCardDrawnAt).clearAndSetSemantics {})
    }
}

@Composable
fun CardTile(look: CardLook, modifier: Modifier = Modifier) {
    Box(modifier.size(Metrics.Size.TILE.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = Metrics.Size.TILE.dp, height = (Metrics.Size.TILE / CardRatio).dp)
                .background(look.face, TileCorners)
                .border(Metrics.Stroke.HAIRLINE.dp, CardEdge, TileCorners),
            contentAlignment = Alignment.Center,
        ) {
            when {
                look.emblem != null -> Icon(look.emblem, contentDescription = null, Modifier.size(17.dp), tint = Ink)
                // The Amex mark is a square of small letters: at this size, a blot.
                look.networkMark != null && look.network != "AMEX" ->
                    Icon(look.networkMark, contentDescription = null, Modifier.size(24.dp), tint = look.networkInk)
                else -> Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 7.dp)
                        .size(width = 10.dp, height = 8.dp)
                        .background(Color(CardFaces.METAL_SHADE), RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/** Only ever darker, so the ink reads as well as on the plain face. */
private fun DrawScope.shadedFace(face: Color) {
    drawRect(face)
    val corner = Offset(size.width, size.height)
    drawCircle(Color.Black.copy(alpha = 0.07f), size.width * 0.62f, corner)
    drawCircle(Color.Black.copy(alpha = 0.07f), size.width * 0.38f, corner)
    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.26f)), Offset.Zero, corner))
}

@Composable
private fun Front(look: CardLook, print: CardPrint, turns: Boolean, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().atLeastCardTall().padding(horizontal = SideMargin, vertical = Metrics.Space.M.dp),
        verticalArrangement = CardRows,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (look.emblem != null) Icon(look.emblem, contentDescription = null, Modifier.size(26.dp), tint = Ink)
            Text(
                print.title,
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                color = Ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (turns) TurnMark("CVC")
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Chip()
            if (print.codeOnFront && print.code.isNotEmpty()) Printed("Code", print.code)
        }
        PrintedNumber(print.number)
        Row(verticalAlignment = Alignment.Bottom) {
            FlowRow(
                Modifier.weight(1f).padding(end = Metrics.Space.S.dp),
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XL.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
            ) {
                if (print.expiry.isNotEmpty()) Printed("Valid thru", print.expiry)
                if (print.holder.isNotEmpty()) Printed("Cardholder", print.holder)
            }
            NetworkMark(look)
        }
    }
}

@Composable
private fun Back(look: CardLook, print: CardPrint, turns: Boolean, modifier: Modifier) {
    Column(modifier) {
        Box(Modifier.padding(top = Metrics.Space.L.dp).fillMaxWidth().height(40.dp).background(Color(CardFaces.STRIPE)))
        Column(
            Modifier.weight(1f).padding(horizontal = SideMargin).padding(top = Metrics.Space.S.dp, bottom = Metrics.Space.M.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp)) {
                Text("Security code (CVC)", style = MaterialTheme.typography.labelSmall, color = Ink)
                Text(
                    print.code,
                    Modifier
                        .fillMaxWidth()
                        .background(Color(CardFaces.SIGNATURE), RoundedCornerShape(6.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .saidAs("hidden", print.code.isHidden()),
                    style = NumberStyle.copy(textAlign = TextAlign.End),
                    color = Color(CardFaces.ON_SIGNATURE),
                )
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box { if (turns) TurnMark("Front") }
                NetworkMark(look)
            }
        }
    }
}

@Composable
private fun TurnMark(text: String) {
    Row(
        Modifier
            .background(Color.Black.copy(alpha = 0.24f), CircleShape)
            .padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = Ink)
        Glyph(Glyphs.TURN, label = null, size = 14, tint = Ink)
    }
}

@Composable
private fun Chip() {
    Box(
        Modifier.size(width = 38.dp, height = 28.dp).drawBehind {
            val (w, h) = size
            val line = 1.dp.toPx()
            val ink = Color(CardFaces.METAL_LINE)
            fun contact(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(ink, Offset(w * x1, h * y1), Offset(w * x2, h * y2), line)
            drawRoundRect(
                Brush.linearGradient(listOf(Color(CardFaces.METAL_LIGHT), Color(CardFaces.METAL_SHADE))),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
            drawRoundRect(ink, Offset(w * .34f, h * .24f), Size(w * .32f, h * .52f), CornerRadius(3.dp.toPx()), Stroke(line))
            for (y in listOf(.36f, .64f)) {
                contact(0f, y, .34f, y)
                contact(.66f, y, 1f, y)
            }
            contact(.5f, 0f, .5f, .24f)
            contact(.5f, .76f, .5f, 1f)
        },
    )
}

/**
 * Never cut, and never broken inside a group: smaller figures first, then two lines. A group keeps its width
 * whether it is shown or not, so showing the number moves nothing. What has words in it wraps as text.
 */
@Composable
private fun PrintedNumber(number: List<String>) {
    val groups = number.ifEmpty { EmptyNumber }
    val style = NumberStyle
    if (groups.any { group -> group.any { !it.isDigit() && it != Dot } }) {
        Text(groups.joinToString(" "), style = style, color = Ink)
        return
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(
        Modifier.saidAs(if (number.isEmpty()) "No card number" else "Card number ending in ${number.joinToString("").takeLast(4)}", groups.any { it.isHidden() }),
    ) {
        val gap = with(LocalDensity.current) { GroupGap.roundToPx() } * (groups.size - 1)
        fun width(style: TextStyle) = gap + groups.sumOf { measurer.measure(it.asFigures(), style, softWrap = false).size.width }
        // Measured at each size: neither larger text nor the rounding of small figures is in proportion.
        val fitting = NumberSizes.map { style.copy(fontSize = style.fontSize * it, letterSpacing = style.letterSpacing * it) }
            .firstOrNull { width(it) <= constraints.maxWidth }
        val drawn = fitting ?: style
        val printed = @Composable { groups.forEach { PrintedGroup(it, drawn) } }
        val gaps = Arrangement.spacedBy(GroupGap)
        // Left to right in every language, the groups as well as the figures in them.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            // A Row where it fits: FlowRow rounds its gaps up, and would wrap the last group for a pixel.
            if (fitting != null) Row(horizontalArrangement = gaps) { printed() }
            else FlowRow(horizontalArrangement = gaps, maxItemsInEachRow = 2) { printed() }
        }
    }
}

@Composable
private fun PrintedGroup(group: String, style: TextStyle) {
    Box {
        Text(group.asFigures(), Modifier.alpha(0f).clearAndSetSemantics {}, style = style, softWrap = false)
        val dots = group.takeWhile { it == Dot }.length
        if (dots > 0) Dots(dots, group.length, Modifier.matchParentSize())
        if (dots < group.length) {
            Text(group.drop(dots), Modifier.align(Alignment.CenterEnd), style = style, color = Ink, softWrap = false)
        }
    }
}

/** [count] dots, in the first of the [places] of a group. */
@Composable
private fun Dots(count: Int, places: Int, modifier: Modifier) {
    Box(
        modifier.drawBehind {
            val place = size.width / places
            repeat(count) { drawCircle(Ink, minOf(place * 0.24f, 4.dp.toPx()), Offset(place * (it + 0.45f), size.height / 2)) }
        },
    )
}

@Composable
private fun Printed(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Ink)
        Text(
            value,
            Modifier.saidAs("hidden", value.isHidden()),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = EvenFigures),
            color = Ink,
        )
    }
}

/** Its name where the bundle has no mark (Troy). */
@Composable
private fun NetworkMark(look: CardLook) {
    val name = look.network ?: return
    if (look.networkMark == null) {
        Text(name.lowercase(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Ink)
        return
    }
    // The bundle draws every mark on a square; Visa's and Mastercard's are bands across it.
    val (side, tall) = when (name) {
        "VISA" -> 58.dp to 20.dp
        "MASTERCARD" -> 46.dp to 30.dp
        else -> 38.dp to 38.dp
    }
    Box(Modifier.size(width = side, height = tall), contentAlignment = Alignment.Center) {
        Icon(look.networkMark, contentDescription = name.lowercase(), Modifier.requiredSize(side), tint = look.networkInk)
    }
}

/** Figures of one width, left to right in every language. */
private val NumberStyle: TextStyle
    @Composable get() = MaterialTheme.typography.titleLarge.copy(
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.2.sp,
        fontFeatureSettings = EvenFigures,
        textDirection = TextDirection.Ltr,
    )

/** Dots are drawn for the eye; a screen reader is told [words] in their place. */
private fun Modifier.saidAs(words: String, hidden: Boolean): Modifier =
    if (hidden) clearAndSetSemantics { contentDescription = words } else this

private fun String.isHidden(): Boolean = startsWith(Dot)

private fun String.asFigures(): String = "0".repeat(length)

private fun Modifier.atLeastCardTall(): Modifier = layout { measurable, constraints ->
    val tall = (constraints.maxWidth / CardRatio).roundToInt()
    val placeable = measurable.measure(constraints.copy(minHeight = tall.coerceIn(constraints.minHeight, constraints.maxHeight)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Spreads the rows over the card's height, never closer than [spacing]. */
private object CardRows : Arrangement.Vertical {
    override val spacing = 10.dp

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val gap = maxOf(spacing.roundToPx(), (totalSize - sizes.sum()) / (sizes.size - 1).coerceAtLeast(1))
        var y = 0
        sizes.forEachIndexed { i, size ->
            outPositions[i] = y
            y += size + gap
        }
    }
}

// ISO/IEC 7810 ID-1, the size of every bank card: 85.60 by 53.98 mm.
private const val CardRatio = 85.60f / 53.98f

private val Ink = Color(CardFaces.ON_FACE)

/** What tells a near-black card from the dark theme's canvas. */
private val CardEdge = Ink.copy(alpha = 0.14f)
private val CardCorners = RoundedCornerShape(Metrics.Radius.CARD.dp)
private val TileCorners = RoundedCornerShape(5.dp)
private val SideMargin = Metrics.Space.L.dp
private val GroupGap = 12.dp
private val SmallCardDrawnAt = 300.dp
private val EmptyNumber = List(4) { "••••" }
private const val Dot = '•'
private const val EvenFigures = "tnum"
private const val HalfTurn = 180f
private const val CameraDistance = 36f

/** The shares of its size a number may take before it takes a second line. */
private val NumberSizes = sequenceOf(1f, 0.93f, 0.86f, 0.79f, 0.72f)
