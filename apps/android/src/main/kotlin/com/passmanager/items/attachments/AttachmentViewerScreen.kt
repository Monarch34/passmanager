package com.passmanager.items.attachments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.design.readableSize
import com.passmanager.ui.components.PanelEmptyState
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.TopBar
import com.passmanager.ui.components.dimUnderButtons
import com.passmanager.ui.components.sidesPadding
import com.passmanager.vault.Attachment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/**
 * The decrypted bytes are never written out and never reach this screen (AttachmentPreview.kt). Not a dialog,
 * whose window would lack `FLAG_SECURE`.
 */
@Composable
internal fun AttachmentViewerScreen(
    attachment: Attachment,
    // Called off the main thread. From the vault for a saved file, from the editor for one that is not (R-ATTACH-06).
    preview: () -> Preview,
    onBack: () -> Unit,
    // The render harness needs the decode finished before it draws.
    decoding: CoroutineDispatcher = Dispatchers.Default,
) {
    val decoded by produceState<Preview>(Preview.Loading, attachment.id) {
        value = withContext(decoding) { preview() }
    }

    // Without this Back would close the entry or the editor behind this too (R-ATTACH-03).
    BackHandler(onBack = onBack)

    // A local, because `onDispose` runs after `decoded` has moved on: read there, it closed the next document.
    val shown = decoded
    DisposableEffect(shown) {
        // Frees the plaintext.
        onDispose { (shown as? Preview.Document)?.close() }
    }

    Column(Modifier.fillMaxSize().dimUnderButtons()) {
        TopBar(
            attachment.filename.ifEmpty { "Attachment" },
            onBack,
            backLabel = "Back to the entry",
            overflow = TextOverflow.MiddleEllipsis,
        ) {
            Text(
                readableSize(attachment.size),
                Modifier.padding(end = Metrics.Space.M.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Clipped, or what is zoomed in would cover the bar and its way back.
        Box(Modifier.fillMaxSize().clipToBounds().sidesPadding(), contentAlignment = Alignment.Center) {
            when (shown) {
                Preview.Loading -> CircularProgressIndicator()
                is Preview.Picture -> ZoomableImage(shown.image, attachment.filename)
                is Preview.Document -> PdfPages(shown, decoding)
                is Preview.Words -> Words(shown)
                is Preview.Unavailable -> Unavailable(shown, kindOf(attachment))
            }
        }
    }
}

private fun kindOf(attachment: Attachment): String {
    val extension = attachment.filename.substringAfterLast('.', "")
    return if (extension.isNotEmpty() && extension.length <= 5 && extension.all { it.isLetterOrDigit() }) {
        extension.uppercase(java.util.Locale.ROOT) + " file"
    } else {
        "Unknown type"
    }
}

@Composable
private fun ZoomableImage(image: ImageBitmap, filename: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    /** Keeps what was under [at] there, then moves it by [pan]. */
    fun PointerInputScope.zoomTo(next: Float, at: Offset, pan: Offset = Offset.Zero) {
        val change = next / scale
        val moved = (at - size.toSize().center) * (1 - change) + offset * change + pan
        val fit = next * minOf(size.width / image.width.toFloat(), size.height / image.height.toFloat())
        // None while it fits: it belongs in the middle.
        val roomX = ((image.width * fit - size.width) / 2).coerceAtLeast(0f)
        val roomY = ((image.height * fit - size.height) / 2).coerceAtLeast(0f)
        offset = Offset(moved.x.coerceIn(-roomX, roomX), moved.y.coerceIn(-roomY, roomY))
        scale = next
    }

    Image(
        bitmap = image,
        contentDescription = filename.ifEmpty { "Attachment" },
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .pointerInput(image) {
                detectTransformGestures { at, pan, zoom, _ -> zoomTo((scale * zoom).coerceIn(1f, MaxPictureZoom), at, pan) }
            }
            .pointerInput(image) {
                detectTapGestures(onDoubleTap = { at -> zoomTo(if (scale > 1f) 1f else DoubleTapZoom, at) })
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

/**
 * A page is drawn once it is scrolled to, at the screen's width. Zoomed in and at rest, only the part on the
 * screen is drawn again, sharp ([PageSource.renderPart]): never more than a screenful on top of that.
 *
 * A pinch only scales the layer, which keeps it smooth; it is laid out when the fingers lift.
 */
@Composable
internal fun PdfPages(pdf: PageSource, decoding: CoroutineDispatcher) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewWidth = constraints.maxWidth.toFloat()
        val baseWidth = constraints.maxWidth.coerceIn(1, MaxPageWidth)
        val list = rememberLazyListState()
        val zoom = remember { PageZoom() }
        val density = LocalDensity.current
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(viewWidth) { pinchAndSlide(zoom, list, viewWidth) }
                .pointerInput(viewWidth) {
                    detectTapGestures(onDoubleTap = { at -> zoom.toggle(at, list, viewWidth) })
                }
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = zoom.gesture
                    scaleY = zoom.gesture
                    translationX = zoom.shiftX
                    translationY = zoom.shiftY
                },
        ) {
            LazyColumn(
                Modifier
                    .fillMaxHeight()
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .offset { IntOffset(zoom.offsetX.roundToInt(), 0) }
                    .width(with(density) { (viewWidth * zoom.scale).toDp() }),
                state = list,
                contentPadding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pdf.pageCount) { index -> PdfPage(pdf, index, baseWidth, zoom, decoding) }
            }
        }
    }
}

@Composable
private fun PdfPage(pdf: PageSource, index: Int, baseWidth: Int, zoom: PageZoom, decoding: CoroutineDispatcher) {
    val page by produceState<ImageBitmap?>(null, index, baseWidth) {
        value = withContext(decoding) { pdf.render(index, baseWidth) }?.asImageBitmap()
    }
    val rendered = page
    if (rendered == null) {
        // About a page of height, so that the list does not jump as each one finishes drawing.
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        return
    }

    // Read only by the effect below, so a page scrolling past does not recompose every frame.
    var onScreen by remember { mutableStateOf<Visible?>(null) }
    var laidOutWidth by remember { mutableIntStateOf(0) }
    var sharp by remember { mutableStateOf<SharpPart?>(null) }
    LaunchedEffect(index) {
        snapshotFlow { (zoom.scale > 1f && zoom.gesture == 1f) to onScreen }.collectLatest { (still, visible) ->
            if (zoom.scale <= 1f) sharp = null
            if (!still || visible == null || visible.part.isEmpty) return@collectLatest
            if (sharp?.let { it.pageWidth == visible.pageWidth && it.at == visible.part } == true) return@collectLatest
            // Waits for the page to stop: a part drawn for every frame of a fling is work thrown away.
            delay(SharpAfterMs)
            val drawn = withContext(decoding) { pdf.renderPart(index, visible.pageWidth, visible.part) }
            if (drawn != null) sharp = SharpPart(drawn.asImageBitmap(), visible.part, visible.pageWidth)
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(rendered.width.toFloat() / rendered.height)
            .onGloballyPositioned { coordinates ->
                onScreen = visiblePart(coordinates)
                laidOutWidth = coordinates.size.width
            }
            .semantics { contentDescription = "Page ${index + 1} of ${pdf.pageCount}" },
    ) {
        Image(
            bitmap = rendered,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
        sharp?.takeIf { it.pageWidth == laidOutWidth }?.let { part ->
            val density = LocalDensity.current
            Image(
                bitmap = part.image,
                contentDescription = null,
                modifier = Modifier
                    .offset { part.at.topLeft }
                    .size(with(density) { part.at.width.toDp() }, with(density) { part.at.height.toDp() }),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

/** [part] is in the page's own pixels. */
private data class Visible(val part: IntRect, val pageWidth: Int)

private class SharpPart(val image: ImageBitmap, val at: IntRect, val pageWidth: Int)

private fun visiblePart(page: LayoutCoordinates): Visible {
    val root = page.findRootCoordinates()
    val shown = page.boundsInRoot()
    val from = page.localPositionOf(root, shown.topLeft).round()
    val to = page.localPositionOf(root, shown.bottomRight).round()
    return Visible(IntRect(from, to).intersect(IntRect(IntOffset.Zero, page.size)), page.size.width)
}

/** [scale] and [offsetX] are laid out; [gesture] and the shifts are only drawn, until [settle] lays them out. */
private class PageZoom {
    /** In screen widths: 1 fits a page to the screen. */
    var scale by mutableFloatStateOf(1f)

    /** 0 or less, never past either edge. */
    var offsetX by mutableFloatStateOf(0f)

    var gesture by mutableFloatStateOf(1f)
    var shiftX by mutableFloatStateOf(0f)
    var shiftY by mutableFloatStateOf(0f)

    fun pinch(by: Float, pan: Offset, centroid: Offset) {
        val next = (gesture * by).coerceIn(1f / scale, MaxZoom / scale)
        val change = next / gesture
        shiftX = centroid.x - (centroid.x - shiftX) * change + pan.x
        shiftY = centroid.y - (centroid.y - shiftY) * change + pan.y
        gesture = next
    }

    /** Lays out what a pinch drew, keeping what was under the fingers there. */
    fun settle(list: LazyListState, viewWidth: Float) {
        val target = (scale * gesture).let { if (it < SnapToFit) 1f else it.coerceAtMost(MaxZoom) }
        val change = target / scale
        offsetX = (offsetX * change + shiftX).coerceIn(-(viewWidth * target - viewWidth), 0f)
        list.requestScrollToItem(
            list.firstVisibleItemIndex,
            (list.firstVisibleItemScrollOffset * change - shiftY).roundToInt(),
        )
        scale = target
        gesture = 1f
        shiftX = 0f
        shiftY = 0f
    }

    fun toggle(at: Offset, list: LazyListState, viewWidth: Float) {
        val change = (if (scale > 1f) 1f else DoubleTapZoom) / scale
        gesture = change
        shiftX = at.x * (1 - change)
        shiftY = at.y * (1 - change)
        settle(list, viewWidth)
    }

    fun slide(dx: Float, viewWidth: Float) {
        offsetX = (offsetX + dx).coerceIn(-(viewWidth * scale - viewWidth), 0f)
    }
}

/**
 * One finger is read only for how far it moves sideways: up and down is the list's. In the initial pass, before
 * the list sees the touch, so that a pinch is not also taken for a scroll.
 */
private suspend fun PointerInputScope.pinchAndSlide(zoom: PageZoom, list: LazyListState, viewWidth: Float) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinched = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2) {
                pinched = true
                zoom.pinch(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(useCurrent = true))
                event.changes.forEach { it.consume() }
            } else if (fingers == 1 && !pinched) {
                zoom.slide(event.changes.first { it.pressed }.positionChange().x, viewWidth)
            }
        } while (event.changes.any { it.pressed })
        if (pinched) zoom.settle(list, viewWidth)
    }
}

@Composable
private fun Words(words: Preview.Words) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
    ) {
        Text(
            words.text,
            // Filled, as whoever wrote the file expects: balanced lines are for our own sentences.
            style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Simple),
            fontFamily = FontFamily.Monospace,
        )
        if (words.truncated) {
            SectionFootnote(
                "Only the first part is shown. The whole file is still stored.",
                Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun Unavailable(shown: Preview.Unavailable, kind: String) {
    PanelEmptyState(glyph = Glyphs.HIDE, title = shown.reason, body = listOfNotNull(kind, shown.why).joinToString(". "))
}

/** In pixels. Wider costs memory in proportion and shows no more. */
private const val MaxPageWidth = 2048

private const val MaxZoom = 5f

private const val MaxPictureZoom = 8f

private const val DoubleTapZoom = 2.5f

/** A pinch that ends this close to fitting the screen fits it, rather than a hair wider. */
private const val SnapToFit = 1.05f

private const val SharpAfterMs = 150L
