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
 * A question asked over the screen that raised it, inside this activity's own window.
 *
 * Never `AlertDialog`, and never `ModalBottomSheet`. Both of those are separate windows, and
 * every defence this application sets — `FLAG_SECURE`, hidden overlays, touches dropped while
 * something is drawn over the screen — is set per window. Anything that shows a secret, or that
 * destroys one, has to be inside the window that carries them. That the two look alike on screen
 * is exactly the problem: the difference is invisible until it matters.
 *
 * What the primitive guarantees:
 *
 * - **Touches do not fall through.** The scrim swallows every tap, so nothing behind the sheet
 *   can be pressed by a finger aiming at the sheet — or by one aimed at what used to be there.
 * - **Back answers, and answers safely.** It does what Cancel does, never what the confirming
 *   button does.
 * - **A screen reader arrives here first.** The sheet is a traversal group with a pane title and
 *   a negative traversal index; the screen behind is silenced by the caller with [inertWhile], so
 *   a question cannot be answered by someone who was never read it.
 * - **The keyboard never covers the answer.** The body scrolls and the buttons sit above the IME.
 * - **The two answers are the same size**, side by side, at [Metrics.Size.TOUCH_TARGET] and more.
 *   Neither is bigger, because a bigger button is a nudge, and this is not the place for one.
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

    // Raised, rather than simply present. A panel that appears between two frames is read as a
    // change of screen; one that rises from the edge it is attached to is read as something
    // arriving over the screen that is still there. Skipped entirely when the phone has been
    // asked to move less.
    val still = LocalReducedMotion.current
    var raised by remember { mutableStateOf(still) }
    val focus = LocalFocusManager.current
    val notices = LocalNotices.current
    LaunchedEffect(Unit) {
        // The keyboard belongs to a field behind the question and would cover half of it.
        focus.clearFocus()
        // So does what was said there, and it stood over the question's own words (R-FLOW-39).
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
            // Swallowed, not routed to `onCancel`: a question that can be dismissed by a tap
            // anywhere is a question that gets dismissed by accident.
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
        // On a tablet or a phone turned sideways a sheet as wide as the screen puts its two
        // answers a hand's width apart; it stops at a reading width and sits in the middle.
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
                // As tall as the taller answer, for both: one whose words need two lines stood lower.
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                content = actions,
            )
        }
        }
    }
}

/**
 * The commonest sheet: a question, a sentence, and two answers.
 *
 * [destructive] colours the confirming button as an error rather than as the primary action.
 * Nothing about it is harder to press — a confirmation that is deliberately awkward teaches
 * people to press harder, not to read — but it stops looking like the thing you came to do.
 *
 * [enabled] is the confirming button's alone. Cancel always answers, until the yes is being
 * carried out and [busy] says what is under way: a sheet that closed then would look like an undo.
 */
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

/** The answer that changes nothing. Always first, so it is where a thumb lands from Back. */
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

/** The answer that does the thing. */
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

// Material's 24 at each side leaves half a sheet too narrow for "password" at the largest text
// size, and the word was split (R-ACCESS-07). The label is centred, so the margin is not seen.
private val AnswerPadding = PaddingValues(Metrics.Space.XS.dp)

/**
 * Silences a screen while a sheet is open over it.
 *
 * A scrim stops a finger; it does nothing to a screen reader, which would happily read out the
 * entry behind a "Delete this entry?" and let it be tapped. The screen that raises a sheet says
 * so here, on its own root, because it is the one that knows.
 */
fun Modifier.inertWhile(covered: Boolean): Modifier =
    if (covered) this.then(Modifier.clearAndSetSemantics { }) else this
