package com.passmanager.desktop.link.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.link.Asked
import com.passmanager.desktop.link.Fetched
import com.passmanager.desktop.ui.components.BrandMark
import com.passmanager.desktop.ui.components.CategoryTile
import com.passmanager.desktop.ui.components.Glyph
import com.passmanager.desktop.ui.components.IconAction
import com.passmanager.desktop.ui.components.ListRow
import com.passmanager.desktop.ui.components.PaneMargin
import com.passmanager.desktop.ui.components.PanelEmptyState
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.RowMargin
import com.passmanager.desktop.ui.components.RowText
import com.passmanager.desktop.ui.components.ScrollList
import com.passmanager.desktop.ui.components.SearchField
import com.passmanager.desktop.ui.components.label
import com.passmanager.desktop.ui.components.listRowText
import com.passmanager.desktop.ui.theme.FieldShape
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.text.foldForSearch
import com.passmanager.link.wire.Item
import kotlinx.coroutines.delay

/**
 * The phone's entries, and a page for the chosen one. The keyboard alone is enough: type, arrow to the entry, Enter. It
 * acts only on an entry the owner chose, and lets go of it when another window takes over.
 */
@Composable
fun AgentBrowser(
    session: AgentSession,
    actions: AgentActions,
    /** Null until the list has been matched. */
    brands: (String) -> BrandMark? = { null },
) {
    val items = session.items
    when {
        items == null -> Listing(Modifier.fillMaxSize())
        items.isEmpty() -> NothingListed(actions.refresh)
        else -> Browser(session, items, actions, brands)
    }
}

private class Place {
    var query by mutableStateOf("")

    /** By id, so that a list sent again leaves it chosen. */
    var chosen by mutableStateOf<String?>(null)

    /** Whether the keyboard acts on [chosen]. */
    var held by mutableStateOf(false)

    /** Whether the pointer was used last: a row that scrolls under a still pointer is not pointed at. */
    var pointing by mutableStateOf(true)

    /** In a narrow window: whether the page takes the list's place. */
    var paged by mutableStateOf(false)

    fun hold(id: String?) {
        chosen = id
        held = id != null
    }
}

@Composable
private fun Browser(session: AgentSession, items: List<Item>, actions: AgentActions, brands: (String) -> BrandMark?) {
    val place = remember { Place() }
    val visible = remember(items, place.query) { items.matching(place.query) }
    val at = visible.indexOfFirst { it.id == place.chosen }
    val entry = visible.getOrNull(at)
    val listState = rememberLazyListState()
    val search = remember { FocusRequester() }
    val page = remember { FocusRequester() }

    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { if (!windowFocused) place.held = false }
    LaunchedEffect(at, visible) { if (at >= 0) listState.reveal(at) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPanes = maxWidth >= TwoPanesFrom
        val open = entry?.takeIf { twoPanes || place.paged }
        val onlyPage = open != null && !twoPanes
        val fetched = session.fetched?.takeIf { it.itemId == entry?.id }?.entry
        val canShowAll = session.wholeEntries && fetched == null
        // The fields are forgotten as soon as the page is gone.
        DisposableEffect(open?.id) {
            actions.open(open?.id)
            onDispose { actions.open(null) }
        }
        // What had the focus may be gone.
        val keysHome = if (onlyPage) page else search
        LaunchedEffect(keysHome, open?.id, session.awaiting) { keysHome.requestFocus() }

        fun step(by: Int) {
            place.pointing = false
            if (!twoPanes) place.paged = false
            // The first arrow takes hold of what is chosen; only the next one leaves it.
            place.hold(visible[if (at < 0) 0 else if (!place.held) at else (at + by).coerceIn(visible.indices)].id)
        }

        fun find(query: String) {
            if (query == place.query) return
            place.query = query
            place.pointing = false
            if (!twoPanes) place.paged = false
            if (query.isNotBlank()) place.hold(items.matching(query).firstOrNull()?.id)
            // The button that cleared it is gone, and the focus with it.
            if (query.isEmpty()) search.requestFocus()
        }

        fun showAll(id: String) {
            place.paged = true
            actions.showAll(id)
        }

        fun onKey(event: KeyEvent): Boolean {
            if (event.type != KeyEventType.KeyDown) return false
            when (event.key) {
                Key.Escape -> if (onlyPage) place.paged = false else return false
                Key.DirectionDown -> if (onlyPage || visible.isEmpty()) return false else step(1)
                Key.DirectionUp -> if (onlyPage || visible.isEmpty()) return false else step(-1)
                Key.Enter, Key.NumPadEnter -> if (entry != null && place.held && session.awaiting == null) {
                    if (entry.hasPassword && !event.isCtrlPressed) actions.copyPassword(entry.id)
                    else if (canShowAll) showAll(entry.id)
                }
                else -> return false
            }
            return true
        }

        // The keyboard stays with the search field, so the arrows and Enter go on from a click.
        val listPane = @Composable { modifier: Modifier ->
            Column(modifier.onMove { place.pointing = true }) {
                SearchRow(place.query, ::find, items.size, search, ::onKey, actions.refresh)
                if (visible.isEmpty()) PanelEmptyState(
                    Glyphs.SEARCH_OFF,
                    "Nothing matches",
                    "Try a different search.",
                    Modifier.weight(1f),
                    action = { QuietButton("Clear the search", { find("") }) },
                ) else ScrollList(listState, Modifier.weight(1f)) {
                    items(visible, key = { it.id }) { item ->
                        AgentRow(
                            item,
                            RowLook(
                                brands(item.id),
                                selected = item.id == entry?.id,
                                quiet = !place.held,
                                hover = place.pointing,
                                // A page that is on show says it itself.
                                asking = session.awaiting?.run { itemId == item.id && !(whole && open?.id == item.id) } == true,
                                busy = session.awaiting != null,
                            ),
                            onOpen = {
                                place.hold(item.id)
                                place.paged = true
                                if (twoPanes) search.requestFocus()
                            },
                            onCopy = {
                                actions.copyPassword(item.id)
                                search.requestFocus()
                            },
                        )
                    }
                }
            }
        }
        val entryPane = @Composable { modifier: Modifier ->
            Box(modifier) {
                if (open == null) PanelEmptyState(Glyphs.KEY, "Choose an entry", "Click one, or start typing to search.")
                // Its own page state for each entry.
                else key(open.id) {
                    EntryPage(
                        open,
                        brands(open.id),
                        PageLook(
                            fetched, session.wholeEntries,
                            waiting = session.awaiting == Asked(open.id, whole = true),
                            asking = session.awaiting == Asked(open.id, whole = false),
                            busy = session.awaiting != null,
                        ),
                        onBack = { place.paged = false }.takeIf { onlyPage },
                        onShowAll = { showAll(open.id) },
                        afterClick = keysHome::requestFocus,
                        actions,
                    )
                }
            }
        }

        Column(Modifier.fillMaxSize().onKeyEvent(::onKey)) {
            Row(Modifier.weight(1f)) {
                if (!onlyPage) listPane(
                    if (twoPanes) Modifier.width(ListPaneWidth).background(MaterialTheme.colorScheme.surfaceContainerLow)
                    else Modifier.weight(1f),
                )
                if (twoPanes) VerticalDivider(thickness = Metrics.Stroke.HAIRLINE.dp, color = MaterialTheme.colorScheme.outlineVariant)
                if (twoPanes || onlyPage) entryPane(
                    Modifier.weight(1f).focusRequester(page).focusable().onPress(open?.id) { if (open != null) place.held = true },
                )
            }
            val keys = buildList {
                if (onlyPage) add("Esc" to "back") else if (visible.isNotEmpty()) add("↑ ↓" to "choose")
                if (entry != null && place.held && session.awaiting == null) {
                    if (entry.hasPassword) add("Enter" to "copy password")
                    if (canShowAll) add((if (entry.hasPassword) "Ctrl Enter" else "Enter") to "show all fields")
                }
            }
            Foot(session.notice.takeIf { session.awaiting == null }, keys, actions.dismiss)
        }
    }
}

private fun List<Item>.matching(query: String): List<Item> {
    val needle = query.trim().foldForSearch()
    return if (needle.isEmpty()) this else filter {
        it.title.foldForSearch().contains(needle) ||
            it.username.foldForSearch().contains(needle) ||
            it.url.foldForSearch().contains(needle)
    }
}

/** Sees a press before its children and does not consume it. [what] is all that [heard] depends on. */
private fun Modifier.onPress(what: Any?, heard: () -> Unit): Modifier =
    pointerInput(what) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); heard() } }

/** Not when what is under a still pointer moves. */
private fun Modifier.onMove(heard: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        var last: Offset? = null
        while (true) {
            // Compose keeps no earlier place for a pointer that is not pressed.
            val at = awaitPointerEvent(PointerEventPass.Initial).changes.first().position
            if (at != last) heard()
            last = at
        }
    }
}

@Composable
private fun SearchRow(
    query: String,
    onQuery: (String) -> Unit,
    count: Int,
    focus: FocusRequester,
    onKey: (KeyEvent) -> Boolean,
    onRefresh: () -> Unit,
) {
    Row(
        Modifier.padding(start = PaneMargin, end = RowMargin, top = Metrics.Space.M.dp, bottom = Metrics.Space.S.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XXS.dp),
    ) {
        SearchField(
            query,
            onQuery,
            Modifier.weight(1f).onPreviewKeyEvent(onKey),
            placeholder = if (count == 1) "Search 1 entry" else "Search $count entries",
            focusRequester = focus,
        )
        IconAction(Glyphs.REFRESH, "Refresh from your phone", onClick = onRefresh)
    }
}

private val TwoPanesFrom = 920.dp

/** Wide enough for a row to say "Copy password" and still tell one entry from the next. */
private val ListPaneWidth = 452.dp

/** Shows [keys], or the last [notice] for a while. One height for both, so nothing moves. */
@Composable
private fun Foot(notice: AgentNotice?, keys: List<Pair<String, String>>, onDismiss: () -> Unit) {
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(if (notice.refused) RefusedMs else DoneMs)
            onDismiss()
        }
    }
    HorizontalDivider(thickness = Metrics.Stroke.HAIRLINE.dp, color = MaterialTheme.colorScheme.outlineVariant)
    val colours = MaterialTheme.colorScheme
    val (fill, ink) = when {
        notice == null -> Color.Transparent to colours.onSurfaceVariant
        notice.refused -> colours.errorContainer to colours.onErrorContainer
        else -> colours.secondaryContainer to colours.onSecondaryContainer
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(FootHeight.dp)
            .padding(horizontal = RowMargin, vertical = Metrics.Space.XS.dp)
            .background(fill, FieldShape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = PaneMargin - RowMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
    ) {
        if (notice != null) {
            Glyph(if (notice.refused) Glyphs.WARNING else Glyphs.DONE, label = null, size = Metrics.Size.GLYPH_INLINE, tint = ink)
            Text(notice.text, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            for ((key, does) in keys) KeyHint(key, does)
        }
    }
}

@Composable
private fun KeyHint(key: String, does: String) {
    val colours = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            key,
            Modifier
                .border(Metrics.Stroke.HAIRLINE.dp, colours.outline, KeyShape)
                .padding(horizontal = 6.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = colours.onSurface,
            maxLines = 1,
        )
        Text(does, Modifier.padding(end = Metrics.Space.XS.dp), style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant, maxLines = 1)
    }
}

private val KeyShape = RoundedCornerShape(5.dp)
private const val FootHeight = 48
private const val DoneMs = 8_000L
private const val RefusedMs = 12_000L

/** Until the first list arrives, "nothing" would be a guess. */
@Composable
private fun Listing(modifier: Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp)) {
            CircularProgressIndicator(Modifier.size(Metrics.Size.GLYPH_INLINE.dp), strokeWidth = Metrics.Stroke.FOCUS.dp)
            Text("Getting the list from your phone…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

class AgentSession(
    /** Null until the phone's list has arrived. */
    val items: List<Item>?,
    val notice: AgentNotice? = null,
    val awaiting: Asked? = null,
    val wholeEntries: Boolean = true,
    val fetched: Fetched? = null,
)

data class AgentNotice(val text: String, val refused: Boolean)

/** Entries are named by id. */
class AgentActions(
    val copyPassword: (String) -> Unit,
    val showAll: (String) -> Unit,
    /** The entry whose page is shown; null for none. */
    val open: (String?) -> Unit,
    val copy: (what: String, value: String, sensitive: Boolean) -> Unit,
    val refresh: () -> Unit,
    val dismiss: () -> Unit,
)

private class RowLook(
    val brand: BrandMark?,
    val selected: Boolean,
    /** Selected, but the keyboard does not act on it. */
    val quiet: Boolean,
    val hover: Boolean,
    val asking: Boolean,
    /** The phone is asked one thing at a time. */
    val busy: Boolean,
)

@Composable
private fun AgentRow(entry: Item, look: RowLook, onOpen: () -> Unit, onCopy: () -> Unit) {
    // The same height with or without a button.
    ListRow(selected = look.selected, onClick = onOpen, Modifier.heightIn(min = RowMinHeight), quiet = look.quiet, hover = look.hover) {
        CategoryTile(entry.kind(), entry.title, look.brand)
        RowText(entry.title, subtitleOf(entry), listRowText())
        if (look.asking) Asking(Modifier.padding(horizontal = Metrics.Space.S.dp)) else if (entry.hasPassword) IconAction(
            Glyphs.COPY, "Copy password", onCopy,
            enabled = !look.busy,
            // Quiet, so that a column of them is not louder than the names.
            tint = if (look.selected) Color.Unspecified else MaterialTheme.colorScheme.outline,
        )
    }
}

private val RowMinHeight = 58.dp

@Composable
internal fun Asking(modifier: Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) {
        CircularProgressIndicator(Modifier.size(Metrics.Size.GLYPH_INLINE.dp), strokeWidth = Metrics.Stroke.FOCUS.dp)
        Text("Approve on your phone…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** Scrolls only as far as needed to show row [index] whole. */
private suspend fun LazyListState.reveal(index: Int) {
    val info = layoutInfo
    // Nothing is laid out yet.
    if (info.visibleItemsInfo.isEmpty()) return
    val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return scrollToItem(index)
    val below = row.offset + row.size - info.viewportEndOffset + info.afterContentPadding
    val above = row.offset - info.viewportStartOffset - info.beforeContentPadding
    when {
        above < 0 -> scrollBy(above.toFloat())
        below > 0 -> scrollBy(below.toFloat())
    }
}

@Composable
private fun NothingListed(onRefresh: () -> Unit) {
    PanelEmptyState(
        Glyphs.KEY,
        "Nothing on your phone yet",
        "Add an entry on your phone, then refresh.",
        action = { QuietButton("Refresh", onRefresh, glyph = Glyphs.REFRESH) },
    )
}

private fun subtitleOf(entry: Item): String = entry.username.ifEmpty { hostOf(entry.url) }.ifEmpty { entry.kind().label }

/** `https://mail.example.com/inbox?x=1` is `mail.example.com`: the part a person recognises. */
internal fun hostOf(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')

/** A login when the phone names a kind this build does not know. */
internal fun Item.kind(): ItemCategory = ItemCategory.ofKey(category) ?: ItemCategory.LOGIN
