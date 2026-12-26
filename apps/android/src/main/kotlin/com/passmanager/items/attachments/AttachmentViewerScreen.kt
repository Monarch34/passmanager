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
 * An attachment, on screen, decrypted for exactly as long as it is being looked at.
 *
 * ### Nothing is written out to show it
 *
 * The decrypted bytes exist in one place, for as long as one attachment takes to decode, and
 * never on this screen (AttachmentPreview.kt). No temporary file, no cache copy, no handing the document to another application —
 * an image is decoded from the array, and a PDF is rendered through a descriptor backed by
 * anonymous memory. The cost of that choice is the honest message at the bottom of this file:
 * what cannot be drawn here is not shown at all.
 *
 * ### Why this is not a dialog
 *
 * `FLAG_SECURE` is a property of a window, and a Compose `Dialog` is its own window. Shown
 * that way, the one screen in the application displaying a scan of someone's passport would
 * be the one screen a screenshot could capture. It is ordinary content in the activity's own
 * window instead.
 *
 * A bitmap on the screen is still plaintext in memory that nothing can wipe — that is what
 * drawing something means. What is avoided is a second copy that outlives the looking.
 */
@Composable
internal fun AttachmentViewerScreen(
    attachment: Attachment,
    // What to draw, decoded: from the vault for a saved file, from the editor's hands for one
    // picked and not yet saved (R-ATTACH-06). Called off the thread that draws.
    preview: () -> Preview,
    onBack: () -> Unit,
    // Injectable for the same reason as the view model's: the render harness needs the
    // decode finished before it draws, not on a thread it would have to wait for.
    decoding: CoroutineDispatcher = Dispatchers.Default,
) {
    val decoded by produceState<Preview>(Preview.Loading, attachment.id) {
        // Decrypting five megabytes is not main-thread work (R-FLOW-06), and neither is
        // decoding a photograph or parsing a PDF. The decrypted bytes stay with the state
        // holder, which destroys them once decoded (AttachmentPreview.kt).
        value = withContext(decoding) { preview() }
    }

    // Read into a local before the effect, and this is not a style preference.
    //
    // `decoded` is a delegated read of the state, so a lambda mentioning it evaluates it when
    // the lambda runs — and `onDispose` runs *after* the state has already moved on. Written
    // as `DisposableEffect(decoded) { onDispose { decoded... } }`, the disposal of the
    // Loading effect closed the document that had just replaced it, and the list crashed on
    // the next line with "Document already closed". Capturing the value fixes the effect to
    // the object it is actually responsible for.
    // Back closes the attachment and nothing else (R-ATTACH-03). The viewer is drawn in place of
    // the entry or the editor rather than as a screen of its own, so without this the phone's
    // back went to whatever answered next: the route stack, which closed the entry too, or
    // the editor, which left itself.
    BackHandler(onBack = onBack)

    val shown = decoded
    DisposableEffect(shown) {
        // The descriptor it holds is the last reference to the anonymous memory the document
        // lives in, so closing it is what frees the plaintext.
        onDispose { (shown as? Preview.Document)?.close() }
    }

    Column(Modifier.fillMaxSize().dimUnderButtons()) {
        // Of two scans with long names, the end is what tells them apart, as in the entry's list.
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

/**
 * What the file is, in words a person reads: "DOCX file" rather than
 * `application/vnd.openxmlformats-officedocument.wordprocessingml.document`.
 */
private fun kindOf(attachment: Attachment): String {
    val extension = attachment.filename.substringAfterLast('.', "")
    return if (extension.isNotEmpty() && extension.length <= 5 && extension.all { it.isLetterOrDigit() }) {
        extension.uppercase(java.util.Locale.ROOT) + " file"
    } else {
        "Unknown type"
    }
}

/**
 * The image, fitted to the screen and then movable.
 *
 * Pinch and drag rather than a fixed fit, because the reason to attach a photograph of a
 * document to a password entry is usually a number printed small on it. It grows about the
 * fingers or the double tap, and stops at its own edges, as a document does.
 */
@Composable
private fun ZoomableImage(image: ImageBitmap, filename: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    /** Draws the picture at [next] with what was under [at] kept there, then moved by [pan]. */
    fun PointerInputScope.zoomTo(next: Float, at: Offset, pan: Offset = Offset.Zero) {
        val change = next / scale
        val moved = (at - size.toSize().center) * (1 - change) + offset * change + pan
        val fit = next * minOf(size.width / image.width.toFloat(), size.height / image.height.toFloat())
        // Nothing while it fits: it belongs in the middle.
        val roomX = ((image.width * fit - size.width) / 2).coerceAtLeast(0f)
        val roomY = ((image.height * fit - size.height) / 2).coerceAtLeast(0f)
        offset = Offset(moved.x.coerceIn(-roomX, roomX), moved.y.coerceIn(-roomY, roomY))
        scale = next
    }

    Image(
        bitmap = image,
        // A screen reader has nothing else to go on here: the picture is the whole screen,
        // and its name is the only thing about it this application knows.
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
 * The document, one page per row, each drawn only once it is scrolled to, and zoomable: two
 * fingers pinch it larger or smaller, and a double tap zooms in on the place tapped, or back out.
 *
 * A rendered page is a full-size bitmap; rendering all of a fifty-page statement at once would
 * cost hundreds of megabytes for the sake of pages nobody is looking at.
 *
 * ### Sharp when zoomed, without the memory of a huge page
 *
 * Each page is drawn once, at the screen's width. Zoomed in, that drawing would only be
 * stretched; drawing whole pages at the zoomed size instead would cost memory in proportion to
 * the square of the zoom. So once the page stops moving, the part of it that is on the screen,
 * and only that part, is drawn again at the zoomed size over the stretched one
 * ([PageSource.renderPart]). However far in, that is never more than a screenful.
 *
 * ### How a zoom is held
 *
 * While fingers are on the glass the change is only drawn, as a layer scaled about the point
 * between them, which keeps it smooth. When they lift it is laid out: the pages take their new
 * width, the list keeps the same place under the fingers, and what is on screen is drawn sharp.
 * Zoomed in, one finger moves the pages sideways as well as up and down.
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

/**
 * One page: drawn whole at the screen's width, and, zoomed in, the part of it on the screen drawn
 * again at the page's laid-out size on top. That part is placed in the page's own pixels, so it
 * moves with the page; what scrolls into view is the stretched drawing until the page stops and
 * that part is drawn sharp too.
 */
@Composable
private fun PdfPage(pdf: PageSource, index: Int, baseWidth: Int, zoom: PageZoom, decoding: CoroutineDispatcher) {
    val page by produceState<ImageBitmap?>(null, index, baseWidth) {
        value = withContext(decoding) { pdf.render(index, baseWidth) }?.asImageBitmap()
    }
    val rendered = page
    if (rendered == null) {
        // Reserves roughly a page of height so the list does not jump as each one finishes drawing.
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

/** The part of a page that is on the screen, and how wide the whole page was laid out. */
private data class Visible(val part: IntRect, val pageWidth: Int)

/** A part of a page drawn at the size it is laid out at. */
private class SharpPart(val image: ImageBitmap, val at: IntRect, val pageWidth: Int)

/** Where [page] is cut by the edges of what shows it, in its own pixels. */
private fun visiblePart(page: LayoutCoordinates): Visible {
    val root = page.findRootCoordinates()
    val shown = page.boundsInRoot()
    val from = page.localPositionOf(root, shown.topLeft).round()
    val to = page.localPositionOf(root, shown.bottomRight).round()
    return Visible(IntRect(from, to).intersect(IntRect(IntOffset.Zero, page.size)), page.size.width)
}

/**
 * How far a document is zoomed: as laid out ([scale], [offsetX]), and as drawn while a pinch is
 * still under way ([gesture], [shiftX], [shiftY]), which [settle] turns into a layout.
 */
private class PageZoom {
    /** The width pages are laid out at, in screen widths: 1 fits a page to the screen. */
    var scale by mutableFloatStateOf(1f)

    /** How far zoomed pages are moved sideways: 0 or less, never past either edge. */
    var offsetX by mutableFloatStateOf(0f)

    var gesture by mutableFloatStateOf(1f)
    var shiftX by mutableFloatStateOf(0f)
    var shiftY by mutableFloatStateOf(0f)

    /** Scales what is drawn by [by] about [centroid], and moves it by [pan]. */
    fun pinch(by: Float, pan: Offset, centroid: Offset) {
        val next = (gesture * by).coerceIn(1f / scale, MaxZoom / scale)
        val change = next / gesture
        shiftX = centroid.x - (centroid.x - shiftX) * change + pan.x
        shiftY = centroid.y - (centroid.y - shiftY) * change + pan.y
        gesture = next
    }

    /**
     * Lays out what a pinch drew: pages at the new width, the list scrolled and the pages moved
     * sideways so that what was under the fingers stays there.
     */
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

    /** A double tap: in to [DoubleTapZoom] on the place tapped, or back out to fit. */
    fun toggle(at: Offset, list: LazyListState, viewWidth: Float) {
        val change = (if (scale > 1f) 1f else DoubleTapZoom) / scale
        gesture = change
        shiftX = at.x * (1 - change)
        shiftY = at.y * (1 - change)
        settle(list, viewWidth)
    }

    /** One finger, zoomed in: the pages follow it sideways; the list follows it up and down. */
    fun slide(dx: Float, viewWidth: Float) {
        offsetX = (offsetX + dx).coerceIn(-(viewWidth * scale - viewWidth), 0f)
    }
}

/**
 * Two fingers zoom and move the document. One finger is the list's to scroll up and down, and is
 * only read here for how far it moves sideways, so a zoomed page can be moved in any direction.
 *
 * Read before the list sees the touch, so that a pinch is not also taken for a scroll.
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
            // Filled, as whoever wrote the file expects: evening the lines out is for our own sentences.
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

/** Rendering wider than this serves nothing and costs memory in proportion. */
private const val MaxPageWidth = 2048

/** As far in as a page zooms: small print on a scanned statement, at a phone's width. */
private const val MaxZoom = 5f

/** A photograph has no second drawing to sharpen it, and may hold a number printed small. */
private const val MaxPictureZoom = 8f

/** Where a double tap zooms to: a column of an A4 page across the screen. */
private const val DoubleTapZoom = 2.5f

/** A pinch that ends this close to fitting the screen fits it, rather than a hair wider. */
private const val SnapToFit = 1.05f

/** How long a zoomed page has to be still before what is on screen is drawn sharp. */
private const val SharpAfterMs = 150L
