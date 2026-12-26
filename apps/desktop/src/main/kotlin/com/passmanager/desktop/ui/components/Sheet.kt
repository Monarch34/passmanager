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

/** Drawn at the window's root: a pane covers only its part of the window, and a question must cover all of it. */
@Stable
class SheetHostState {
    internal var open by mutableStateOf<OpenSheet?>(null)

    /** The field under the sheets that had the focus last. */
    internal var typedIn: FocusRequester? = null
}

internal class OpenSheet(val owner: Any, val frame: @Composable () -> Unit)

private val LocalSheetHost = staticCompositionLocalOf<SheetHostState?> { null }

/** [content] is told whether a sheet is open over it. */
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

/** The focus comes back to this field when a sheet opened over it closes. */
@Composable
internal fun Modifier.typingReturns(): Modifier {
    val host = LocalSheetHost.current ?: return this
    val field = remember { FocusRequester() }
    DisposableEffect(host) {
        onDispose { if (host.typedIn === field) host.typedIn = null }
    }
    return focusRequester(field).onFocusChanged { if (it.isFocused && host.open == null) host.typedIn = field }
}

/** A scope of its own: read in [SheetHost], every new sheet would recompose the window, which hands over a new sheet, for ever. */
@Composable
private fun OpenSheetLayer(host: SheetHostState) {
    host.open?.let { sheet -> key(sheet.owner) { sheet.frame() } }
}

/**
 * Never `Dialog` or `AlertDialog`, which are windows of their own (R-WINDOW-01). The scrim takes every click, and none of
 * them is an answer. The focus moves into the sheet, and Escape cancels.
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
    // On every composition, so that the host draws the caller's latest values.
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
        // Away from what had the focus behind the scrim, then to the sheet's first control.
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

@Composable
fun SheetCancel(onCancel: () -> Unit, label: String = "Cancel", enabled: Boolean = true) {
    SecondaryButton(label, onCancel, Modifier.widthIn(min = AnswerWidth.dp), enabled = enabled)
}

@Composable
fun SheetConfirm(label: String, onConfirm: () -> Unit, destructive: Boolean = false, enabled: Boolean = true, busy: String? = null) {
    PrimaryButton(label, onConfirm, Modifier.widthIn(min = AnswerWidth.dp), enabled = enabled, destructive = destructive, busy = busy)
}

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

/** Wide enough for "Working…", so that neither button moves when that replaces a shorter word. */
private const val AnswerWidth = 112

private const val SheetWidth = 480
