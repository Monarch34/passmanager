package com.passmanager.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.theme.CardShape

/**
 * Where a sheet is drawn: over the whole window, above whichever pane asked for it.
 *
 * A pane only owns its own part of the window — the list on the left, the entry on the right —
 * so a question it asks in place would cover half the window and leave the other half live. The
 * host sits at the window's root and draws the one open sheet over everything.
 */
@Stable
class SheetHostState {
    internal var open by mutableStateOf<OpenSheet?>(null)

    /** The field under the sheets that was typed in last. */
    internal var typedIn: FocusRequester? = null
}

internal class OpenSheet(val owner: Any, val frame: @Composable () -> Unit)

private val LocalSheetHost = staticCompositionLocalOf<SheetHostState?> { null }

/** The window's [content], which is told whether a sheet is open over it, and that sheet. */
@Composable
fun SheetHost(content: @Composable (asking: Boolean) -> Unit) {
    val host = remember { SheetHostState() }
    val asking by remember { derivedStateOf { host.open != null } }
    LaunchedEffect(asking) { if (!asking) host.typedIn?.requestFocus() }
    CompositionLocalProvider(LocalSheetHost provides host) {
        Box(Modifier.fillMaxSize()) {
            content(asking)
            OpenSheetLayer(host)
        }
    }
}

/** Typing goes back to this field when a sheet that was opened over it closes. */
@Composable
internal fun Modifier.typingReturns(): Modifier {
    val host = LocalSheetHost.current ?: return this
    val field = remember { FocusRequester() }
    DisposableEffect(host) {
        onDispose { if (host.typedIn === field) host.typedIn = null }
    }
    return focusRequester(field).onFocusChanged { if (it.isFocused && host.open == null) host.typedIn = field }
}

/**
 * The open sheet, read in a scope of its own: a caller hands its sheet over on every composition,
 * and that has to redraw the sheet, never the window under it, or the two would recompose each
 * other for ever.
 */
@Composable
private fun OpenSheetLayer(host: SheetHostState) {
    host.open?.let { sheet -> key(sheet.owner) { sheet.frame() } }
}

/**
 * A question asked over the window, inside it.
 *
 * Never `AlertDialog` or `Dialog`: both are windows of their own (R-WINDOW-01), and a question
 * that shows a secret or destroys one is asked inside the window it is about. What the sheet
 * guarantees:
 *
 * - **The pointer does not fall through.** The scrim takes every click, and a click on it is not
 *   an answer: a question that can be dismissed by a stray click gets dismissed by one.
 * - **The keyboard arrives here.** Focus moves into the sheet when it opens, so typing goes to
 *   the sheet and not to the field behind it, and Escape does what Cancel does — never what the
 *   confirming button does.
 * - **A screen reader arrives here first**, through the pane title and the traversal group.
 */
@Composable
fun Sheet(
    title: String,
    onCancel: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val frame: @Composable () -> Unit = { SheetFrame(title, onCancel, content, actions) }
    val host = LocalSheetHost.current
    if (host == null) {
        frame()
        return
    }
    val owner = remember { Any() }
    // Handed over on every composition, so the host always draws the caller's latest values;
    // taken back when the caller stops asking.
    SideEffect { host.open = OpenSheet(owner, frame) }
    DisposableEffect(host, owner) {
        onDispose { if (host.open?.owner === owner) host.open = null }
    }
}

@Composable
private fun SheetFrame(
    title: String,
    onCancel: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val entry = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) {
        // Off whatever had the keyboard behind the scrim, then onto the sheet's first control.
        entry.requestFocus()
        focus.moveFocus(FocusDirection.Next)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = Metrics.Alpha.SCRIM / 100f))
            .pointerInput(Unit) { detectTapGestures { } }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onCancel()
                    true
                } else {
                    false
                }
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusRequester(entry)
            .focusable()
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
                paneTitle = title
            }
            .padding(Metrics.Space.XL.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = SheetWidth.dp)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, CardShape)
                .border(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outlineVariant, CardShape)
                .padding(Metrics.Space.XL.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Metrics.Space.S.dp))
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
                content = content,
            )
            Spacer(Modifier.height(Metrics.Space.XL.dp))
            // At the end, as a desk's own dialogs put them: Cancel first, the answer last, where
            // the reading eye finishes.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/** The answer that changes nothing. */
@Composable
fun SheetCancel(onCancel: () -> Unit, label: String = "Cancel", enabled: Boolean = true) {
    SecondaryButton(label, onCancel, Modifier.widthIn(min = AnswerWidth.dp), enabled = enabled)
}

/** The answer that does the thing; in the error colour when the thing cannot be undone. */
@Composable
fun SheetConfirm(label: String, onConfirm: () -> Unit, destructive: Boolean = false, enabled: Boolean = true, busy: String? = null) {
    PrimaryButton(label, onConfirm, Modifier.widthIn(min = AnswerWidth.dp), enabled = enabled, destructive = destructive, busy = busy)
}

/** The commonest sheet: a question, a sentence, and two answers. */
@Composable
fun ConfirmSheet(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    destructive: Boolean = false,
    cancel: String = "Cancel",
) {
    Sheet(
        title = title,
        onCancel = onCancel,
        content = {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        actions = {
            SheetCancel(onCancel, cancel)
            SheetConfirm(confirm, onConfirm, destructive)
        },
    )
}

/** At least this wide, "Working…" fits: neither answer moves when it takes a shorter word's place. */
private const val AnswerWidth = 112

/** As wide as a sheet grows on a desk; a question wider than this is read as a page. */
private const val SheetWidth = 480
