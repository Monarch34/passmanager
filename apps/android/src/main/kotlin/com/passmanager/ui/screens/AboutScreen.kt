package com.passmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.passmanager.BuildConfig
import com.passmanager.design.Bundled
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.ui.components.AppShieldLogo
import com.passmanager.ui.components.PanelCard
import com.passmanager.ui.components.PanelRow
import com.passmanager.ui.components.PanelRowDivider
import com.passmanager.ui.components.ScreenScaffold
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.SectionHeader

/**
 * What this application is, and what it is made of.
 *
 * The licences are not a formality: the glyphs are Material Icons under Apache 2.0 and the
 * bundled typeface is under the Open Font License, and both require the notice to travel with
 * the thing that uses them.
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold("About", onBack, heroTitle = true) {
        Column(
            Modifier.fillMaxWidth().padding(top = Metrics.Space.XS.dp, bottom = Metrics.Space.S.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppShieldLogo(72.dp)
            Spacer(Modifier.height(Metrics.Space.M.dp))
            Text("PassManager", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Metrics.Space.S.dp))
            Text(
                "Your vault stays on this phone. No account, no server, no cloud.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        Group("Security") {
            Fact("Vault format", "pmvault 2")
            PanelRowDivider()
            Fact("Key derivation", "Argon2id, 64 MiB, 3 passes")
            PanelRowDivider()
            Fact("Encryption", "AES-256-GCM")
            PanelRowDivider()
            Fact("Computer link", "Noise NK, X25519, AES-256-GCM")
        }

        Group("Permissions") {
            Fact("Camera", "Reads the pairing code on your computer's screen.")
            PanelRowDivider()
            Fact("Nearby devices", "Reaches your paired computer. No other connection is made.")
        }

        Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
            SectionHeader("Open-source licences")
            PanelCard {
                Fact("Inter typeface", "${Bundled.faces.size} weights · SIL Open Font License 1.1")
                PanelRowDivider()
                Fact("Material Icons", "${Glyphs.all.size} glyphs · Apache License 2.0")
                PanelRowDivider()
                Fact("ZXing", "QR reading · Apache License 2.0")
                PanelRowDivider()
                Fact("AndroidX CameraX", "Camera · Apache License 2.0")
            }
            SectionFootnote("The licence texts ship inside the app.")
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Metrics.Space.XS.dp)) {
        SectionHeader(title)
        PanelCard { content() }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    PanelRow {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
