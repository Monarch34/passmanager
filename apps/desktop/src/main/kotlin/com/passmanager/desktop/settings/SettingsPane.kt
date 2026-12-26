package com.passmanager.desktop.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.AppShieldLogo
import com.passmanager.desktop.ui.components.PaneHeader
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PanelRowDivider
import com.passmanager.desktop.ui.components.ScrollPane
import com.passmanager.desktop.ui.components.SectionFootnote
import com.passmanager.desktop.ui.components.SectionHeader
import com.passmanager.desktop.ui.components.SegmentedControl
import com.passmanager.desktop.ui.components.SwitchRow
import com.passmanager.desktop.ui.theme.CodeStyle
import com.passmanager.desktop.ui.theme.ThemeChoice
import java.io.File

/** What the settings say about the application itself. */
class AboutApp(val version: String, val dataDirectory: File)

/**
 * Every setting on one page, in the order they are looked for: how the window looks, when it
 * locks, what the clipboard keeps, and then the optional safe and what is done with it.
 *
 * A page rather than a pane beside the list, so it is centred on a reading column whatever the
 * window's width. [safeSettings] draws what can be done with the safe while one is kept: that is
 * the safe's own, and the shell hands it in.
 */
@Composable
fun SettingsPane(
    settings: AppSettings,
    about: AboutApp,
    onBack: () -> Unit,
    safeSettings: @Composable () -> Unit,
) {
    ScrollPane(spacing = Metrics.Space.XS) {
        PaneHeader(title = "Settings", onBack = onBack)
        Appearance(settings)
        Locking(settings)
        Clipboard(settings)
        LocalSafe(settings)
        if (settings.localSafeEnabled) safeSettings()
        About(settings, about)
    }
}

/**
 * A setting's name on the left and its control on the right, the way a desk's own settings set
 * them; below a reading width the control moves under the name rather than squeeze it.
 */
@Composable
private fun SettingRow(title: String, control: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= SettingRowMinWidth) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = SettingRowHeight.dp)
                    .padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                control()
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.S.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.S.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                control()
            }
        }
    }
}

private val SettingRowMinWidth = 560.dp
private const val SettingRowHeight = 56

@Composable
private fun Appearance(settings: AppSettings) {
    SectionHeader("Appearance")
    PanelCard {
        SettingRow("Theme") {
            SegmentedControl(
                options = listOf(
                    ThemeChoice.System to "System",
                    ThemeChoice.Light to "Light",
                    ThemeChoice.Dark to "Dark",
                ),
                selected = settings.theme,
                onSelect = { settings.theme = it },
            )
        }
    }
}

@Composable
private fun Locking(settings: AppSettings) {
    SectionHeader("Locking")
    PanelCard {
        SettingRow("Lock after being idle for") {
            SegmentedControl(
                options = listOf(1 to "1 min", 5 to "5 min", 15 to "15 min", 30 to "30 min", 0 to "Never"),
                selected = settings.autoLockMinutes,
                onSelect = { settings.autoLockMinutes = it },
            )
        }
        PanelRowDivider()
        SwitchRow(
            "Lock when the window is minimised",
            "A password you copied stays until its time is up.",
            settings.lockOnMinimize,
        ) { settings.lockOnMinimize = it }
    }
    SectionFootnote(
        "Locking ${if (settings.localSafeEnabled) "closes your local safe and " else ""}ends the session with your phone. " +
            "Pair again to continue.",
    )
}

@Composable
private fun Clipboard(settings: AppSettings) {
    SectionHeader("Clipboard")
    PanelCard {
        SettingRow("Clear a copied secret after") {
            SegmentedControl(
                options = listOf(10 to "10 s", 30 to "30 s", 60 to "60 s", 0 to "Never"),
                selected = settings.clipboardClearSeconds,
                onSelect = { settings.clipboardClearSeconds = it },
            )
        }
    }
    SectionFootnote(
        "Only if the clipboard still holds it. A clipboard-history tool that has already saved it " +
            "is out of this app's reach."
    )
}

/**
 * The switch for the optional second vault on this computer. Off by default, and said in
 * words that make the choice clear: this is a separate vault under its own passphrase,
 * never the phone's data.
 */
@Composable
private fun LocalSafe(settings: AppSettings) {
    SectionHeader("Local safe")
    PanelCard {
        SwitchRow(
            "Keep a separate safe on this computer",
            "Its own passphrase, not synced with your phone.",
            settings.localSafeEnabled,
        ) { settings.localSafeEnabled = it }
    }
}

@Composable
private fun About(settings: AppSettings, about: AboutApp) {
    SectionHeader("About")
    PanelCard {
        Row(
            Modifier.padding(Metrics.Space.M.dp),
            horizontalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppShieldLogo(AboutLogo.dp)
            Column(Modifier.weight(1f)) {
                Text("PassManager", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Version ${about.version}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PanelRowDivider()
        Text(
            "Your phone is the vault. This computer reaches it over your local network only, one " +
                "entry at a time, and keeps nothing from it on disk.",
            Modifier.padding(Metrics.Space.M.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.localSafeEnabled) {
            PanelRowDivider()
            Column(Modifier.padding(Metrics.Space.M.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Local safe folder",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(about.dataDirectory.path, style = CodeStyle)
            }
        }
    }
}

private const val AboutLogo = 40
