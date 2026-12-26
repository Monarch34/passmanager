package com.passmanager.pairing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.pairing.PairingModel
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.Glyph
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.ScreenScaffold
import com.passmanager.ui.components.SecondaryButton
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.inertWhile
import com.passmanager.ui.components.rememberArmed
import com.passmanager.ui.theme.CardShape
import com.passmanager.ui.theme.CodeLargeStyle
import com.passmanager.ui.theme.CodeStyle

/**
 * The desktop link, from the scan to the end of the session.
 *
 * One screen per state of [PairingModel], and nothing here decides anything: each pane is
 * drawn from plain values — which is also what lets a test draw every one of them without a
 * session — and hands the owner's answer back to the model. [onClose] returns to the vault
 * — which does not end a live session; the session screen says how to do that.
 */
@Composable
fun PairingScreen(model: PairingModel, onClose: () -> Unit) {
    when (val screen = model.screen) {
        PairingModel.Screen.Off -> LaunchedEffect(Unit) { onClose() }
        is PairingModel.Screen.Scanning -> ScanPane(
            hint = screen.hint,
            onText = model::scanned,
            onCancel = {
                model.dismiss()
                onClose()
            },
        )
        is PairingModel.Screen.Connecting -> ConnectingPane(screen.desktop, onCancel = model::disconnect)
        is PairingModel.Screen.ShowCode -> CodePane(screen.code, screen.desktop, onCancel = model::disconnect)
        is PairingModel.Screen.ConfirmSas -> ConfirmSasPane(
            sas = screen.sas,
            desktop = screen.desktop,
            armed = rememberArmed(screen.sas),
            onMatch = model::confirmSas,
            onMismatch = model::rejectSas,
            onCancel = model::disconnect,
        )
        is PairingModel.Screen.Active -> ActivePane(
            desktop = screen.desktop,
            sas = screen.sas,
            reconnecting = screen.reconnecting,
            sent = model.sent,
            lastSent = model.lastSent,
            sendsWithoutAsking = model.sendsWithoutAsking,
            onSendWithoutAsking = model::sendWithoutAsking,
            onBack = onClose,
            onDisconnect = model::disconnect,
        )
        is PairingModel.Screen.Ended -> EndedPane(
            message = screen.message,
            connected = screen.connected,
            onScanAgain = model::open,
            onDone = {
                model.dismiss()
                onClose()
            },
        )
    }
}

/** How a pane's heading is coloured: the state of the link, said before any word is read. */
internal enum class Tone { Calm, Live, Warning, Ended }

/**
 * The frame every pane shares: a bar with the way back, a heading with the state of the link,
 * and the rest, in a column no wider than a form.
 *
 * The system's Back does what the bar's button does. Without that it would close the
 * activity, which locks the vault and ends the session — a heavy answer to "go back".
 *
 * [back] is the button's name, and it is not the same word on every pane — leaving the
 * connecting pane cancels a connection, leaving the scan pane does not. Where it cancels, the
 * button is a cross rather than an arrow.
 */
@Composable
internal fun PairingFrame(
    title: String,
    back: String,
    onBack: () -> Unit,
    covered: Boolean = false,
    subtitle: String? = null,
    glyph: String = Glyphs.DESKTOP,
    tone: Tone = Tone.Calm,
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = !covered, onBack = onBack)
    ScreenScaffold(
        title = title,
        onBack = onBack,
        modifier = Modifier.inertWhile(covered),
        backGlyph = if (back == "Cancel") Glyphs.CLOSE else Glyphs.BACK,
        backLabel = back,
        heroTitle = true,
        maxWidth = Metrics.Layout.FORM,
        bottom = bottom,
    ) {
        PaneHeading(glyph, title, subtitle, tone)
        content()
    }
}

@Composable
private fun PaneHeading(glyph: String, title: String, subtitle: String?, tone: Tone) {
    val colours = MaterialTheme.colorScheme
    val (plate, ink) = when (tone) {
        Tone.Calm -> colours.surfaceContainerHigh to colours.onSurfaceVariant
        Tone.Live -> colours.secondaryContainer to colours.onSecondaryContainer
        Tone.Warning -> colours.tertiaryContainer to colours.onTertiaryContainer
        Tone.Ended -> colours.surfaceContainerHigh to colours.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth().padding(top = Metrics.Space.XS.dp, bottom = Metrics.Space.XS.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(plate, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(glyph, label = null, size = 28, tint = ink)
        }
        Spacer(Modifier.height(Metrics.Space.M.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Spacer(Modifier.height(Metrics.Space.XS.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colours.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ConnectingPane(desktop: String, onCancel: () -> Unit) {
    PairingFrame(
        "Connecting…",
        back = "Cancel",
        onBack = onCancel,
        subtitle = "Reaching $desktop on this Wi-Fi network.",
    ) {
        Box(Modifier.fillMaxWidth().padding(top = Metrics.Space.XL.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
        }
    }
}

/**
 * The code, large enough to read from where the keyboard is.
 *
 * It is the phone that draws the code and the desktop that has to be told it, and that
 * direction is the point: typing it proves that whoever is at the desktop can see this
 * screen. A code shown on the desktop would prove nothing about who is holding the phone.
 */
@Composable
internal fun CodePane(code: String, desktop: String, onCancel: () -> Unit) {
    PairingFrame(
        "Enter this code on $desktop",
        back = "Cancel",
        onBack = onCancel,
        subtitle = "It works for one minute and three tries.\nDon't share it with anyone.",
    ) {
        BigDigits(code.chunked(3).joinToString(" "))
    }
}

/**
 * The check numbers. The desktop decides when they come up, by when the code is typed there, so
 * "They match" is dead until [armed]; the two ways of not agreeing work at once.
 */
@Composable
internal fun ConfirmSasPane(
    sas: String,
    desktop: String,
    armed: Boolean,
    onMatch: () -> Unit,
    onMismatch: () -> Unit,
    onCancel: () -> Unit,
) {
    PairingFrame(
        "Does $desktop show this number?",
        back = "Cancel",
        onBack = onCancel,
        subtitle = "Both devices work it out from the connection. If they differ, someone may be in between.",
        bottom = {
            Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp)) {
                PrimaryButton("They match", onMatch, enabled = armed)
                SecondaryButton("They don't match", onMismatch, Modifier.fillMaxWidth())
            }
        },
    ) {
        BigDigits(sas)
    }
}

@Composable
internal fun ActivePane(
    desktop: String,
    sas: String,
    reconnecting: Boolean,
    sent: Int,
    lastSent: String?,
    sendsWithoutAsking: Boolean,
    onSendWithoutAsking: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
) {
    // Turning it ON is the one tap on this screen that makes the phone less careful, so it is
    // the one tap that is asked about. Turning it off is immediate: nobody should have to
    // confirm becoming more careful.
    var confirming by remember { mutableStateOf(false) }

    PairingFrame(
        if (reconnecting) "Reconnecting to $desktop…" else "Connected to $desktop",
        back = "Back to the vault",
        onBack = onBack,
        covered = confirming,
        subtitle = if (reconnecting) {
            "The connection was lost. Nothing is sent until it is back."
        } else {
            "It sees your entries' names. It gets a password or an entry only when you send it."
        },
        tone = if (reconnecting) Tone.Warning else Tone.Live,
        bottom = {
            SecondaryButton(
                "Disconnect",
                onDisconnect,
                Modifier.fillMaxWidth(),
                glyph = Glyphs.DISCONNECT,
                destructive = true,
            )
        },
    ) {
        PanelCard {
            if (sas.isNotEmpty()) {
                Fact("Check number", sas, code = true)
                PanelRowDivider()
            }
            Fact("Sent", sent.toString())
            if (lastSent != null) {
                PanelRowDivider()
                Fact("Last sent", lastSent)
            }
        }

        // Off for every new session and gone with it. The words say what is being given up,
        // because the switch is the one place on this screen where a tap makes the phone
        // less careful rather than more.
        PanelCard {
            PanelRow(
                modifier = Modifier.toggleable(
                    value = sendsWithoutAsking,
                    role = Role.Switch,
                    onValueChange = { wanted ->
                        if (wanted) confirming = true else onSendWithoutAsking(false)
                    },
                ),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Send without asking", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "This session only. Up to 20 passwords, one every 10 seconds. You're still asked before a whole entry is sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = sendsWithoutAsking, onCheckedChange = null)
            }
        }

        SectionFootnote(
            "The screen stays on while the computer is connected. The session ends when this phone " +
                "locks or you leave PassManager. Nothing from your vault is stored on the computer."
        )
    }

    if (confirming) {
        ConfirmSheet(
            title = "Let $desktop take passwords?",
            body = "Until this session ends, it can take up to 20 passwords, one every 10 seconds. You're " +
                "still asked before a whole entry is sent, and you can turn this off at any time.",
            confirm = "Allow",
            onConfirm = {
                confirming = false
                onSendWithoutAsking(true)
            },
            onCancel = { confirming = false },
        )
    }
}

@Composable
internal fun EndedPane(message: String, onScanAgain: () -> Unit, onDone: () -> Unit, connected: Boolean = true) {
    PairingFrame(
        if (connected) "Session ended" else "Couldn't connect",
        back = "Back to the vault",
        onBack = onDone,
        subtitle = message,
        glyph = Glyphs.DISCONNECT,
        tone = Tone.Ended,
    ) {
        PrimaryButton("Scan again", onScanAgain, glyph = Glyphs.SCAN)
    }
}

@Composable
private fun Fact(label: String, value: String, code: Boolean = false) {
    PanelRow {
        // A number to compare is never cut: at a large text size its name takes the second line.
        val rest = Modifier.weight(1f)
        Text(label, if (code) rest else Modifier, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            if (code) Modifier else rest,
            style = if (code) CodeStyle else MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Six digits, grouped, in the one size on these screens that is meant to be read from a distance. */
@Composable
internal fun BigDigits(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CardShape)
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        // The shared Code style, which is monospace and left-to-right whatever the phone's
        // language is: this number is read out loud against another screen, digit by digit.
        Text(
            text,
            style = CodeLargeStyle,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
