package com.passmanager.desktop.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.desktop.link.LinkSessionModel
import com.passmanager.desktop.link.ui.LinkShell
import com.passmanager.desktop.safe.SafeModel
import com.passmanager.desktop.safe.SafeSettingsSection
import com.passmanager.desktop.safe.SafeShell
import com.passmanager.desktop.settings.AboutApp
import com.passmanager.desktop.settings.AppSettings
import com.passmanager.desktop.settings.SettingsPane
import com.passmanager.desktop.ui.components.IconAction
import com.passmanager.desktop.ui.components.PaneMargin
import com.passmanager.desktop.ui.components.RowMargin
import com.passmanager.desktop.ui.components.SegmentedControl
import com.passmanager.desktop.ui.components.SheetHost
import com.passmanager.desktop.ui.components.StatusBanner
import kotlinx.coroutines.delay

/** The two things the window can be. The agent is the product; the safe is a switch. */
enum class AppMode { Agent, Safe }

/** Window-level navigation: which mode, and whether settings are open. */
class ShellState(mode: AppMode = AppMode.Agent) {
    var mode by mutableStateOf(mode)
    var settingsOpen by mutableStateOf(false)
}

/**
 * The window: a top bar, then the agent or the local safe, or the settings over either.
 *
 * The agent is the default and the only mode until the local safe is switched on in
 * settings; the switch is the one place the two meet. Neither mode's code imports the
 * other's — `link/` and `safe/` are kept apart by the build — and this file is the seam.
 */
@Composable
fun AppShell(
    link: LinkSessionModel,
    safe: SafeModel,
    settings: AppSettings,
    about: AboutApp,
    onLock: () -> Unit,
    state: ShellState = remember { ShellState() },
) {
    val safeAvailable = settings.localSafeEnabled
    if (!safeAvailable && state.mode == AppMode.Safe) state.mode = AppMode.Agent
    LaunchedEffect(safeAvailable) { if (!safeAvailable) safe.lock() }

    // A notice from the safe is worth a few seconds and no more.
    val said = safe.outcome
    LaunchedEffect(said.notice) {
        if (said.notice != null) {
            delay(NoticeMs)
            said.clear()
        }
    }

    SheetHost { asking ->
        Column(Modifier.fillMaxSize()) {
            TopBar(state, safeAvailable, link.standing(), onLock = onLock.takeIf { link.holding || safe.holding })
            // Over the safe while it is open, and over the settings that act on it. A locked safe
            // says it on its own screen, and a question that is open says it itself.
            val heard = !asking && (state.settingsOpen || (state.mode == AppMode.Safe && safe.isOpen))
            StatusBanner(
                said.failure.takeIf { heard },
                isError = true,
                Modifier.padding(horizontal = PaneMargin, vertical = Metrics.Space.S.dp).fillMaxWidth(),
                onDismiss = said::clear,
            )
            Box(Modifier.fillMaxSize()) {
                when {
                    state.settingsOpen ->
                        SettingsPane(settings, about, onBack = { state.settingsOpen = false }) { SafeSettingsSection(safe) }
                    state.mode == AppMode.Safe -> SafeShell(safe)
                    else -> LinkShell(link)
                }
                // Over the page: it goes by itself, and the page would move twice for it.
                StatusBanner(
                    said.notice.takeIf { heard },
                    isError = false,
                    Modifier.align(Alignment.BottomCenter).padding(PaneMargin).widthIn(max = Metrics.Layout.FORM.dp),
                )
            }
        }
    }
}

/** What the window is connected to: the [phone], and the [check] number that goes with it. */
internal class Standing(val phone: String, val check: String? = null)

private fun LinkSessionModel.standing(): Standing? = when (screen) {
    LinkSessionModel.Screen.Browsing ->
        Standing(phoneName ?: "Your phone", sas?.let { "Check number $it" })
    is LinkSessionModel.Screen.Suspended -> Standing("Waiting for ${phoneName ?: "your phone"}")
    else -> null
}

/**
 * The row under the system's title bar: what the window is connected to, and what acts on all of it.
 * It is as low as its controls let it be, for it is the second row, and the first has said the name.
 *
 * [onLock] is null while nothing is held. A lock with nothing behind it only stopped the pairing.
 */
@Composable
internal fun TopBar(state: ShellState, safeAvailable: Boolean, standing: Standing?, onLock: (() -> Unit)?) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(TopBarHeight.dp)
                .padding(start = PaneMargin, end = RowMargin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp),
        ) {
            // One over the other at every width: side by side they fit no narrow window.
            Column(Modifier.weight(1f)) {
                if (standing != null && state.mode == AppMode.Agent) {
                    val style = MaterialTheme.typography.labelMedium
                    Text(standing.phone, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (standing.check != null) {
                        Text(standing.check, color = MaterialTheme.colorScheme.onSurfaceVariant, style = style, maxLines = 1)
                    }
                }
            }
            if (safeAvailable) {
                SegmentedControl(
                    options = listOf(AppMode.Agent to "Phone", AppMode.Safe to "Local safe"),
                    selected = state.mode,
                    onSelect = {
                        state.mode = it
                        state.settingsOpen = false
                    },
                )
            }
            if (onLock != null) {
                IconAction(Glyphs.LOCK, if (standing == null) "Lock" else "Lock and disconnect", onClick = onLock)
            }
            IconAction(
                Glyphs.SETTINGS,
                if (state.settingsOpen) "Close settings" else "Settings",
                onClick = { state.settingsOpen = !state.settingsOpen },
                selected = state.settingsOpen,
            )
        }
        HorizontalDivider(thickness = Metrics.Stroke.HAIRLINE.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private const val NoticeMs = 4_000L

private const val TopBarHeight = 52
