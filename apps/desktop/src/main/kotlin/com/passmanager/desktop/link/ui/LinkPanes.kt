package com.passmanager.desktop.link.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.link.LinkSessionModel
import com.passmanager.desktop.link.QrCode
import com.passmanager.desktop.ui.components.GatePane
import com.passmanager.desktop.ui.components.Glyph
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PrimaryButton
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.SecondaryButton
import com.passmanager.desktop.ui.components.StatusBanner
import com.passmanager.desktop.ui.components.rememberFirstField
import com.passmanager.desktop.ui.theme.CodeLargeStyle
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.link.DesktopLink
import com.passmanager.link.LinkSettings
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlinx.coroutines.delay

/**
 * The screens in front of a paired session: a glyph on a plate, a heading, a sentence, and a
 * card no wider than the thing in it, centred in the window.
 *
 * Every pane takes plain values and callbacks, so the preview renderer can draw each state
 * without a socket, a phone or a clock.
 */
@Composable
private fun Gate(
    glyph: String,
    heading: String,
    subheading: String,
    tone: Tone = Tone.Calm,
    width: Int = Metrics.Layout.FORM,
    /** False when all there is under the words is a button, which needs no frame of its own. */
    card: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    GatePane(width) {
        TonePlate(glyph, tone)
        Spacer(Modifier.height(Metrics.Space.L.dp))
        Text(
            heading,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Metrics.Space.XS.dp))
        Text(
            subheading,
            Modifier.widthIn(max = Metrics.Layout.FORM.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Metrics.Space.XL.dp))
        val under = @Composable {
            Column(
                Modifier.padding(if (card) Metrics.Space.XL.dp else 0.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
                content = content,
            )
        }
        if (card) PanelCard { under() } else under()
    }
}

/** What a pane's glyph says before its words do: waiting, working, or something went wrong. */
private enum class Tone { Calm, Warning, Ended }

@Composable
private fun TonePlate(glyph: String, tone: Tone) {
    val colours = MaterialTheme.colorScheme
    val (fill, ink) = when (tone) {
        Tone.Calm -> colours.secondaryContainer to colours.onSecondaryContainer
        Tone.Warning -> colours.tertiaryContainer to colours.onTertiaryContainer
        Tone.Ended -> colours.surfaceContainerHigh to colours.onSurfaceVariant
    }
    Box(Modifier.size(PlateSize.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        Glyph(glyph, label = null, size = PlateGlyph, tint = ink)
    }
}

private const val PlateSize = 64
private const val PlateGlyph = 28

@Composable
fun NoNetworkPane(onRetry: () -> Unit) {
    Gate(
        Glyphs.WARNING,
        "No network to pair on",
        "Your phone reaches this computer over Wi-Fi or Ethernet, and neither is on a private network right now.",
        tone = Tone.Warning,
        card = false,
    ) {
        PrimaryButton("Try again", onRetry, Modifier.fillMaxWidth(), glyph = Glyphs.REFRESH)
    }
}

/**
 * The QR, and what to do with it. On a wide window the code and the steps sit side by side, the
 * way they are used — eyes on the steps, phone pointed at the code; on a narrow one they stack.
 * The address is shown so that a failed scan can be told apart from a wrong network.
 */
@Composable
fun PairPane(qrText: String, name: String, address: String, port: Int, notice: String? = null) {
    Gate(
        Glyphs.DESKTOP,
        "Pair with your phone",
        "Your phone and this computer need to be on the same network.",
        width = PairWidth,
    ) {
        // Why this QR replaced the last one, when pairing stopped half-way.
        StatusBanner(notice, isError = false, Modifier.fillMaxWidth())
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= SideBySideMinWidth) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XL.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (qrText.isNotEmpty()) QrCode(qrText, QrSize.dp)
                    Steps(Modifier.weight(1f))
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Metrics.Space.L.dp),
                ) {
                    if (qrText.isNotEmpty()) QrCode(qrText, QrSize.dp)
                    Steps(Modifier.fillMaxWidth())
                }
            }
        }
        HorizontalDivider(thickness = Metrics.Stroke.HAIRLINE.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "This computer",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(name, style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                "$address:$port",
                style = CodeStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "The code changes every five minutes. Nothing from your phone is stored on this computer.",
            Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The three things the owner does, numbered, with the phone's own glyph where they tap it. */
@Composable
private fun Steps(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp)) {
        Step(1) { Text("Open PassManager on your phone.", style = MaterialTheme.typography.bodyLarge) }
        Step(2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tap ", style = MaterialTheme.typography.bodyLarge)
                Glyph(
                    Glyphs.DESKTOP,
                    label = "the computer icon",
                    size = Metrics.Size.GLYPH_INLINE,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(" at the top of your vault.", style = MaterialTheme.typography.bodyLarge)
            }
        }
        Step(3) { Text("Point the camera at this code.", style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun Step(number: Int, content: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) {
        Box(
            Modifier.size(StepSize.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        content()
    }
}

private const val PairWidth = 640
private const val QrSize = 220
private const val StepSize = 26
private val SideBySideMinWidth = 520.dp

/** The six digits the phone shows, typed here. */
@Composable
fun EnterCodePane(status: String?, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    val ready = code.length == CodeLength
    val field = rememberFirstField()

    fun submit() {
        if (ready) {
            onSubmit(code)
            code = ""
            field.requestFocus()
        }
    }

    Gate(
        Glyphs.KEY,
        "Enter the code from your phone",
        "Your phone is showing six digits. Typing them here proves this is the screen you're looking at.",
    ) {
        CodeField(code, { code = it }, ::submit, field, status)
        PrimaryButton("Continue", ::submit, Modifier.fillMaxWidth(), enabled = ready)
        QuietButton("Cancel", onCancel)
    }
}

/** The check number, to be compared here, confirmed on the phone, and refused on either. */
@Composable
fun ConfirmSasPane(sas: String, onMismatch: () -> Unit) {
    Gate(
        Glyphs.NUMBER,
        "Check the numbers",
        "Your phone shows the same six digits if it's talking to this computer and nothing in between.",
    ) {
        Text(
            sas,
            Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(Metrics.Radius.TILE_HERO.dp),
                )
                .padding(vertical = Metrics.Space.L.dp),
            style = CodeLargeStyle,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Waiting("Confirm on your phone…")
        SecondaryButton("They don't match", onMismatch, Modifier.fillMaxWidth())
        Text(
            "If your phone shows different digits, say so here or on the phone. Someone may be in between.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The session is on hold: what happened, what to do, and how long is left. */
@Composable
fun SuspendedPane(endsAt: TimeMark) {
    fun secondsLeft() = -endsAt.elapsedNow().inWholeSeconds
    var left by remember { mutableStateOf(secondsLeft()) }
    LaunchedEffect(endsAt) {
        while (left > 0) {
            delay(1.seconds)
            left = secondsLeft()
        }
    }
    Gate(
        Glyphs.DISCONNECT,
        "Your phone went off the network",
        "Unlock it on the same Wi-Fi and your list comes back.",
        tone = Tone.Warning,
    ) {
        LinearProgressIndicator(
            progress = { left * 1_000f / LinkSettings().resumeWindowMs },
            modifier = Modifier.fillMaxWidth().padding(top = Metrics.Space.XS.dp),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            when {
                left > 1 -> "This session ends in $left seconds."
                left == 1L -> "This session ends in 1 second."
                else -> "Ending the session…"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Waiting(text: String) {
    Row(
        Modifier.heightIn(min = Metrics.Size.FIELD_DESKTOP.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
    ) {
        CircularProgressIndicator(Modifier.size(Metrics.Size.GLYPH_INLINE.dp), strokeWidth = Metrics.Stroke.FOCUS.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EndedPane(reason: DesktopLink.EndReason, lockedBy: LinkSessionModel.LockCause?, onPairAgain: () -> Unit) {
    // The session's clock and this computer's own run out together, and either may be the first.
    val locked = lockedBy ?: LinkSessionModel.LockCause.Idle.takeIf { reason == DesktopLink.EndReason.Idle }
    val (heading, body) = locked?.let(::lockedText) ?: endedText(reason)
    Gate(if (locked == null) Glyphs.DISCONNECT else Glyphs.LOCK, heading, body, tone = Tone.Ended, card = false) {
        PrimaryButton("Pair again", onPairAgain, Modifier.fillMaxWidth(), glyph = Glyphs.SCAN)
        if (lockedBy == LinkSessionModel.LockCause.Minimised) {
            Text(
                "You can switch this off in Settings, under Locking.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Why this computer locked: the owner did it, or a setting did it for them. */
private fun lockedText(cause: LinkSessionModel.LockCause): Pair<String, String> = when (cause) {
    LinkSessionModel.LockCause.Minimised ->
        "Locked when you minimised" to "The session with your phone ended. A password you copied stays until its time is up."
    LinkSessionModel.LockCause.Idle ->
        "Locked after inactivity" to "The session with your phone ended."
    LinkSessionModel.LockCause.ByHand ->
        "Locked" to "The session with your phone ended. This computer holds nothing from it now."
}

private fun endedText(reason: DesktopLink.EndReason): Pair<String, String> = when (reason) {
    DesktopLink.EndReason.Closed -> "Disconnected" to "This computer holds nothing from your phone now."
    DesktopLink.EndReason.Idle -> lockedText(LinkSessionModel.LockCause.Idle)
    DesktopLink.EndReason.Absolute -> "Session expired" to "A session lasts at most eight hours."
    DesktopLink.EndReason.CodeTimeout -> "The code wasn't entered in time" to "Pair again to get a fresh one."
    DesktopLink.EndReason.VerifyFailed ->
        "The code didn't match" to "All three tries were used. Pair again to start over."
    DesktopLink.EndReason.Disconnected, DesktopLink.EndReason.Lost ->
        "Your phone went away" to "The connection was lost and didn't come back."
    DesktopLink.EndReason.Locked ->
        "Your phone locked" to "The vault on your phone locked, so this list was cleared."
    DesktopLink.EndReason.PhoneEnded -> "Ended on your phone" to "This computer holds nothing from it now."
    DesktopLink.EndReason.Protocol ->
        "Something didn't add up" to "The phone sent something unexpected, so the session was ended."
}
