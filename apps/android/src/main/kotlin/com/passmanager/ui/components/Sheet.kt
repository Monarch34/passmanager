package com.passmanager.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import com.passmanager.design.Motion
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape
import com.passmanager.ui.theme.SheetShape

/**
 * A question over the screen, inside this activity's window. Never `AlertDialog` or `ModalBottomSheet`: each
 * is a window of its own, without `FLAG_SECURE` and the other defences set on this one.
 *
 * Back does what Cancel does. The caller silences the screen behind with [inertWhile].
 */
@Composable
fun Sheet(
    title: String,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    BackHandler(onBack = onCancel)

    val still = LocalReducedMotion.current
    var raised by remember { mutableStateOf(still) }
    val focus = LocalFocusManager.current
    val notices = LocalNotices.current
    LaunchedEffect(Unit) {
        // The keyboard of a field behind the question would cover half of it.
        focus.clearFocus()
        // So would a notice (R-FLOW-39).
        notices?.say(null)
        raised = true
    }
    val veil by animateFloatAsState(
        targetValue = if (raised) Metrics.Alpha.SCRIM / 100f else 0f,
        animationSpec = tween(if (still) 0 else Motion.STANDARD_MS),
        label = "scrim",
    )

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = veil))
            // Swallowed, not routed to `onCancel`: a stray tap must not answer the question.
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
                paneTitle = title
            }
            .statusBarsPadding()
            .sidesPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = raised,
            enter = slideInVertically(tween(if (still) 0 else Motion.STANDARD_MS)) { it },
            exit = slideOutVertically(tween(if (still) 0 else Motion.EXIT_MS)) { it },
        ) {
        Column(
            Modifier
                .widthIn(max = Metrics.Layout.SHEET.dp)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, SheetShape)
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Metrics.Space.M.dp))
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            Spacer(Modifier.height(Metrics.Space.XL.dp))
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                content = actions,
            )
        }
        }
    }
}

/** While [busy] says what is under way neither answer works: a sheet that closed then would look like an undo. */
@Composable
fun ConfirmSheet(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    /** Names the answer that changes nothing, where "Cancel" could be read as either. */
    cancel: String = "Cancel",
    busy: String? = null,
) {
    Sheet(
        title = title,
        onCancel = { if (busy == null) onCancel() },
        content = {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        actions = {
            SheetCancel(onCancel, cancel, enabled = busy == null)
            SheetConfirm(confirm, onConfirm, destructive, enabled = enabled, busy = busy)
        },
    )
}

@Composable
fun RowScope.SheetCancel(onCancel: () -> Unit, label: String = "Cancel", enabled: Boolean = true) {
    OutlinedButton(
        onClick = onCancel,
        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = Metrics.Size.FIELD.dp),
        enabled = enabled,
        shape = ButtonShape,
        border = BorderStroke(Metrics.Stroke.HAIRLINE.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = AnswerPadding,
    ) { ButtonLabel(label) }
}

@Composable
fun RowScope.SheetConfirm(
    label: String,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
    enabled: Boolean = true,
    busy: String? = null,
) {
    val colours = MaterialTheme.colorScheme
    Button(
        onClick = onConfirm,
        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = Metrics.Size.FIELD.dp),
        enabled = enabled && busy == null,
        shape = ButtonShape,
        colors = when {
            destructive && busy != null -> busyColours(colours.error, colours.onError)
            destructive -> ButtonDefaults.buttonColors(containerColor = colours.error, contentColor = colours.onError)
            busy != null -> busyColours()
            else -> ButtonDefaults.buttonColors()
        },
        contentPadding = AnswerPadding,
    ) { ButtonLabel(busy ?: label) }
}

// Material's 24 at each side leaves too little room for "password" at the largest text size (R-ACCESS-07).
private val AnswerPadding = PaddingValues(Metrics.Space.XS.dp)

/** Silences a covered screen for a screen reader, which a scrim does not stop. */
fun Modifier.inertWhile(covered: Boolean): Modifier =
    if (covered) this.then(Modifier.clearAndSetSemantics { }) else this
