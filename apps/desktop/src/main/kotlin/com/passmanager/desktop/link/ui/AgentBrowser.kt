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
 * The phone's entries, searched and copied from in one place, and a page for the one chosen.
 *
 * The window is open for one reason: to get something from the phone into a field on this
 * computer, and most often a password. So the search box has the caret as soon as the list
 * arrives, every row that has a password carries its own "Copy password", and the keyboard alone
 * is enough: type, arrow to the entry, Enter. The page is for the rest of an entry, asked for
 * whole and with one yes; it stands beside the list where there is room, else in its place.
 *
 * What the keyboard acts on is always in sight and always chosen by the owner: nothing is until
 * a click, an arrow or a search chooses it, and it is let go of when another window takes over.
 *
 * A password asked for from the list never appears here: it goes to the clipboard and the foot
 * of the window says so, in a place that is always there, so the list never moves under the
 * pointer.
 */
@Composable
fun AgentBrowser(
    session: AgentSession,
    actions: AgentActions,
    /** The logo an entry wears, by id, once the list has been matched. */
    brands: (String) -> BrandMark? = { null },
) {
    val items = session.items
    when {
        items == null -> Listing(Modifier.fillMaxSize())
        items.isEmpty() -> NothingListed(actions.refresh)
        else -> Browser(session, items, actions, brands)
    }
}

/** Where the owner is in the list. */
private class Place {
    var query by mutableStateOf("")

    /** The entry whose page is up, by id, so a list the phone sends again leaves it chosen. */
    var chosen by mutableStateOf<String?>(null)

    /** Whether the keyboard acts on it. */
    var held by mutableStateOf(false)

    /** Whether the pointer was used last: rows that move under a still pointer are not pointed at. */
    var pointing by mutableStateOf(true)

    /** Whether its page takes the list's place, where they don't fit side by side. */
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
        // What the phone sent of an entry lasts as long as its page is on show.
        DisposableEffect(open?.id) {
            actions.open(open?.id)
            onDispose { actions.open(null) }
        }
        // Whatever had the keyboard may be gone with the page before, or with the button that asked.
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
            // The button that cleared it is gone.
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
                // Its own page for each entry: what was shown in one is not carried to the next.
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

/** Hears a press anywhere in it, a button's too, and leaves it to the button. [what] is all that [heard] depends on. */
private fun Modifier.onPress(what: Any?, heard: () -> Unit): Modifier =
    pointerInput(what) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); heard() } }

/** Hears the pointer move over it; not what is under a still one moving. */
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

/** From here on a page fits beside the list without cutting either. */
private val TwoPanesFrom = 920.dp

/** Wide enough for a row to say "Copy password" and still tell one entry from the next. */
private val ListPaneWidth = 452.dp

/**
 * The foot of the window: the [keys] that do something right now, or for a moment what just
 * happened. One height for both, so an answer from the phone moves nothing.
 */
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

/** A key and what it does here. */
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

/** Between the session and its first list: a second or two in which "nothing" would be a guess. */
@Composable
private fun Listing(modifier: Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp)) {
            CircularProgressIndicator(Modifier.size(Metrics.Size.GLYPH_INLINE.dp), strokeWidth = Metrics.Stroke.FOCUS.dp)
            Text("Getting the list from your phone…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the phone has shared with this window, and where the last request stands. */
class AgentSession(
    /** Null until the phone's list has arrived. */
    val items: List<Item>?,
    val notice: AgentNotice? = null,
    /** What the phone is being asked for, while it is. */
    val awaiting: Asked? = null,
    /** Whether this phone can send every field of an entry. */
    val wholeEntries: Boolean = true,
    /** The fields of the entry whose page is open, once they came. */
    val fetched: Fetched? = null,
)

/** The last thing that happened, and whether it is a no. */
data class AgentNotice(val text: String, val refused: Boolean)

/** What the owner can ask of this window; an entry is named by its id. */
class AgentActions(
    val copyPassword: (String) -> Unit,
    val showAll: (String) -> Unit,
    /** The page on show is this entry's; null for none. */
    val open: (String?) -> Unit,
    /** Copies a field the page shows: what it is called, its value, and whether that is a secret. */
    val copy: (what: String, value: String, sensitive: Boolean) -> Unit,
    val refresh: () -> Unit,
    val dismiss: () -> Unit,
)

/** How one row is drawn. */
private class RowLook(
    val brand: BrandMark?,
    val selected: Boolean,
    /** Selected, but the keyboard does not act on it. */
    val quiet: Boolean,
    val hover: Boolean,
    /** The phone is being asked for this entry. */
    val asking: Boolean,
    /** The phone is being asked for something: one request at a time. */
    val busy: Boolean,
)

/** One entry: what it is, whose it is, where it is used, and its password to copy if it has one. */
@Composable
private fun AgentRow(entry: Item, look: RowLook, onOpen: () -> Unit, onCopy: () -> Unit) {
    // One height for all, with a button or without.
    ListRow(selected = look.selected, onClick = onOpen, Modifier.heightIn(min = RowMinHeight), quiet = look.quiet, hover = look.hover) {
        CategoryTile(entry.kind(), entry.title, look.brand)
        RowText(entry.title, subtitleOf(entry), listRowText())
        if (look.asking) Asking(Modifier.padding(horizontal = Metrics.Space.S.dp)) else if (entry.hasPassword) IconAction(
            Glyphs.COPY, "Copy password", onCopy,
            enabled = !look.busy,
            // A column of them is not to be louder than the names.
            tint = if (look.selected) Color.Unspecified else MaterialTheme.colorScheme.outline,
        )
    }
}

private val RowMinHeight = 58.dp

/** Not a greyed-out button: this is the one thing happening. */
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

/**
 * Scrolls by the least that shows row [index] whole: one row at a time under the arrows, not
 * a jump that puts the row at the top.
 */
private suspend fun LazyListState.reveal(index: Int) {
    val info = layoutInfo
    // Nothing laid out yet: the first frame puts the first row at the top on its own.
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

/** The one thing that tells it from its neighbours: its username, or its host, or else its kind. */
private fun subtitleOf(entry: Item): String = entry.username.ifEmpty { hostOf(entry.url) }.ifEmpty { entry.kind().label }

/** `https://mail.example.com/inbox?x=1` is `mail.example.com`: the part a person recognises. */
internal fun hostOf(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')

/** The kind the phone named, or a login when it named one this build does not know. */
internal fun Item.kind(): ItemCategory = ItemCategory.ofKey(category) ?: ItemCategory.LOGIN
