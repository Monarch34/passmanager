package com.passmanager.desktop.safe.unlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.desktop.ui.components.AppShieldLogo
import com.passmanager.desktop.ui.components.GatePane
import com.passmanager.desktop.ui.components.PanelCard
import com.passmanager.desktop.ui.components.PanelField
import com.passmanager.desktop.ui.components.PrimaryButton
import com.passmanager.desktop.ui.components.QuietButton
import com.passmanager.desktop.ui.components.RevealToggle
import com.passmanager.desktop.ui.components.SecondaryButton
import com.passmanager.desktop.ui.components.Sheet
import com.passmanager.desktop.ui.components.SheetCancel
import com.passmanager.desktop.ui.components.SheetConfirm
import com.passmanager.desktop.ui.components.StatusBanner
import com.passmanager.desktop.ui.components.rememberChosenPassphrase
import com.passmanager.desktop.ui.components.rememberFirstField
import com.passmanager.domain.password.PassphrasePolicy

/**
 * The frame every screen in front of the safe shares: the mark, a heading, a sentence, and a
 * card no wider than a form should be, centred in whatever the window is. A gate is the same
 * size on a laptop and on a 4K monitor; only the canvas around it grows.
 */
@Composable
private fun Gate(
    heading: String,
    subheading: String,
    below: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    GatePane {
        AppShieldLogo(LogoSize.dp)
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Metrics.Space.XL.dp))
        PanelCard {
            Column(
                Modifier.padding(Metrics.Space.XL.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.Space.M.dp),
                content = content,
            )
        }
        if (below != null) {
            Spacer(Modifier.height(Metrics.Space.S.dp))
            below()
        }
    }
}

private const val LogoSize = 64

@Composable
fun CreateVaultScreen(model: UnlockModel) {
    val chosen = rememberChosenPassphrase()
    var revealed by remember { mutableStateOf(false) }

    fun submit() {
        if (!model.busy && chosen.check()) model.create(chosen.typed)
    }

    Gate(
        "Create your local safe",
        "A vault of its own, encrypted and kept only on this computer, apart from your phone's. No account, no cloud.",
    ) {
        PanelField(
            "Passphrase",
            chosen.typed,
            { chosen.typed = it },
            secret = true,
            revealed = revealed,
            supporting = PassphrasePolicy.rule(chosen.typed),
            error = chosen.tooShort,
            focusRequester = rememberFirstField(chosen.typedFocus),
            onSubmit = ::submit,
            trailing = { RevealToggle(revealed, "passphrase") { revealed = !revealed } },
        )
        PanelField(
            "Confirm passphrase",
            chosen.again,
            { chosen.again = it },
            secret = true,
            revealed = revealed,
            supporting = chosen.againProblem,
            error = chosen.againProblem != null,
            focusRequester = chosen.againFocus,
            onSubmit = ::submit,
        )
        // Said once, plainly, before there is anything to lose. It is not a warning about a
        // risky option; it is how the design works.
        Text(
            "If you forget it, the safe can't be opened. There is no reset.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton("Create safe", ::submit, Modifier.fillMaxWidth(), busy = "Creating…".takeIf { model.busy })
        StatusBanner(model.failure, isError = true, Modifier.fillMaxWidth())
    }
}

/**
 * The vault the passphrase opened is an older copy than this computer last opened (ADR-0014
 * §3, R-VAULT-14). Asked here, in the window, before anything is written: keeping it locked is
 * the first answer because an older copy nobody expected is a copy somebody put back.
 */
@Composable
fun OlderCopyScreen(generation: Long, remembered: Long, onKeepLocked: () -> Unit, onOpen: () -> Unit) {
    Gate(
        "This is an older copy",
        "It's older than the copy this computer opened last.",
    ) {
        Text(
            "Entries saved since then aren't in it. If you didn't restore an older copy yourself, " +
                "keep it locked: someone may have put it back. Nothing is written until you choose.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "This copy has been saved ${times(generation)}, the newer one ${times(remembered)}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton("Keep it locked", onKeepLocked, Modifier.fillMaxWidth())
        SecondaryButton("Open this older copy", onOpen, Modifier.fillMaxWidth())
    }
}

private fun times(n: Long): String = if (n == 1L) "once" else "$n times"

@Composable
fun LockScreen(model: UnlockModel) {
    model.olderCopy?.let { older ->
        OlderCopyScreen(older.generation, older.remembered, model::keepOlderCopyLocked, model::openOlderCopy)
        return
    }
    var passphrase by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    var confirmingReset by remember { mutableStateOf(false) }
    val field = rememberFirstField()

    fun submit() {
        if (passphrase.isNotEmpty() && !model.busy) {
            model.unlock(passphrase)
            passphrase = ""
            field.requestFocus()
        }
    }

    Gate(
        "Local safe locked",
        "Enter your passphrase to open it.",
        below = { QuietButton("Forgot your passphrase?", { confirmingReset = true }) },
    ) {
        PanelField(
            "Passphrase",
            passphrase,
            { passphrase = it },
            secret = true,
            revealed = revealed,
            supporting = model.failure,
            error = model.failure != null,
            focusRequester = field,
            onSubmit = ::submit,
            trailing = { RevealToggle(revealed, "passphrase") { revealed = !revealed } },
        )
        PrimaryButton(
            "Unlock", ::submit, Modifier.fillMaxWidth(),
            enabled = passphrase.isNotEmpty(),
            busy = "Unlocking…".takeIf { model.busy },
        )
    }

    if (confirmingReset) {
        ForgottenSheet(
            onDelete = {
                confirmingReset = false
                model.startOver()
            },
            onCancel = { confirmingReset = false },
        )
    }
}

/**
 * What is left to somebody who cannot type the passphrase, as on the phone. Deleting asks for a word
 * to be typed, unlike any other question here: it takes everything at once, it cannot be undone, and
 * it stands on the one screen anybody at the computer can reach.
 */
@Composable
private fun ForgottenSheet(onDelete: () -> Unit, onCancel: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val sure = typed.trim().equals(DeleteWord, ignoreCase = true)
    Sheet(
        title = "Forgot your passphrase?",
        onCancel = onCancel,
        content = {
            Text(
                "Nobody can reset it. If you have exported a backup, its own passphrase still opens it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Deleting this safe removes every entry and file in it from this computer, for good.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Enter does nothing here: deleting is the button's alone.
            PanelField("Type “$DeleteWord” to delete it", typed, { typed = it })
        },
        actions = {
            SheetCancel(onCancel)
            SheetConfirm("Delete safe", onDelete, destructive = true, enabled = sure)
        },
    )
}

private const val DeleteWord = "delete"
