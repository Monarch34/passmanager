package com.passmanager.desktop.ui.components

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.theme.PillShape

/**
 * The widest a pane's content grows. A row is read as one line, from its name on the left to its
 * button on the right, and past this the eye loses it on the way. Half of a 2560 screen still fills:
 * a margin of a few dozen pixels there looks like a mistake and not like a margin.
 */
private val ContentMaxWidth = 1280.dp

/** From a pane's edge to what is read in it, the same in every pane. */
val PaneMargin = Metrics.Space.XL.dp

/** From a pane's edge to a row's highlight: the scroll bar stands in it, clear of the row and of the edge. */
internal val RowMargin = Metrics.Space.M.dp

/**
 * As wide as the pane, and centred in it from [ContentMaxWidth] on. For what is read. What belongs
 * to the window goes without it, from edge to edge: a line, a bar, the area that scrolls.
 */
fun Modifier.paneContent(): Modifier = fillMaxWidth().wrapContentWidth().widthIn(max = ContentMaxWidth).fillMaxWidth()

/** A page of cards or fields that may be taller than the window. */
@Composable
fun ScrollPane(spacing: Int = 0, content: @Composable ColumnScope.() -> Unit) = Scrolling(Alignment.TopCenter) {
    Column(
        Modifier.paneContent().padding(start = PaneMargin, end = PaneMargin, bottom = Metrics.Space.XXL.dp),
        verticalArrangement = Arrangement.spacedBy(spacing.dp),
        content = content,
    )
}

/** What stands in front of the entries: one card, no wider than [width], in the middle of the window. */
@Composable
fun GatePane(width: Int = Metrics.Layout.FORM, content: @Composable ColumnScope.() -> Unit) = Scrolling(Alignment.Center) {
    Column(
        Modifier.padding(horizontal = PaneMargin, vertical = Metrics.Space.M.dp).widthIn(max = width.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun Scrolling(alignment: Alignment, content: @Composable BoxScope.() -> Unit) {
    val state = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().verticalScroll(state), alignment, content = content)
        PaneScrollbar(rememberScrollbarAdapter(state))
    }
}

/** A list of rows that may be longer than the window. Each row takes [paneContent] itself. */
@Composable
fun ScrollList(state: LazyListState, modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().scrollEdge(state),
            state,
            contentPadding = PaddingValues(bottom = Metrics.Space.S.dp),
            content = content,
        )
        PaneScrollbar(rememberScrollbarAdapter(state))
    }
}

/**
 * A hairline along the top edge while something is scrolled out past it: a row cut in half there
 * reads as going under. [state] is read in the drawing, so scrolling composes nothing.
 */
@Composable
private fun Modifier.scrollEdge(state: ScrollableState): Modifier {
    val colour = MaterialTheme.colorScheme.outlineVariant
    return drawWithContent {
        drawContent()
        if (state.canScrollBackward) drawRect(colour, size = Size(size.width, Metrics.Stroke.HAIRLINE.dp.toPx()))
    }
}

/** Says how much there is and takes a drag. Nothing is drawn when everything fits. */
@Composable
private fun BoxScope.PaneScrollbar(adapter: ScrollbarAdapter) {
    VerticalScrollbar(
        adapter,
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(Metrics.Space.XXS.dp),
        style = ScrollbarStyle(
            minimalHeight = 32.dp,
            thickness = 6.dp,
            shape = PillShape,
            hoverDurationMillis = 150,
            unhoverColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            hoverColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        ),
    )
}
