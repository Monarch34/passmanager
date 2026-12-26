package com.passmanager.autofill

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.passmanager.design.Glyphs
import com.passmanager.design.Metrics
import com.passmanager.domain.item.VaultItem
import com.passmanager.ui.components.ConfirmSheet
import com.passmanager.ui.components.FailureLine
import com.passmanager.ui.components.TopBar
import com.passmanager.ui.components.dimUnderButtons
import com.passmanager.ui.components.inertWhileAndJustAfter
import com.passmanager.ui.components.rememberArmed
import com.passmanager.ui.components.sidesPadding

/** The open vault as a typed password sees it: which login of its site gets it, or a new one. */
@Composable
fun SaveScreen(model: SaveModel, onClose: () -> Unit) {
    val draft = model.account.draft
    if (draft != null) {
        NewAccountScreen(
            model.account,
            draft,
            onBack = {
                model.account.cancel()
                // Without a login of this site there is no list behind it. One being saved stays.
                if (model.matches.isEmpty() && model.account.draft == null) onClose()
            },
        )
        return
    }
    val asking = model.asking
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().dimUnderButtons().sidesPadding().inertWhileAndJustAfter(asking != null)) {
            TopBar("Save password", onClose, backGlyph = Glyphs.CLOSE, backLabel = "Close")
            FailureLine(
                model.failureMessage,
                onDismiss = model::dismissFailure,
                modifier = Modifier
                    .padding(horizontal = Metrics.Space.GUTTER.dp)
                    .padding(bottom = Metrics.Space.S.dp),
            )
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            ) {
                item(key = "what") {
                    Text(
                        "Choose the login that gets the password you just typed.",
                        Modifier.padding(horizontal = Metrics.Space.M.dp, vertical = Metrics.Space.XS.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                loginRows(model.matches, model::markOf, model::choose)
                newLogin(model::startNew)
            }
        }
        if (asking != null) ChangeQuestion(model, asking)
    }
}

@Composable
private fun ChangeQuestion(model: SaveModel, login: VaultItem) {
    val renames = model.renames(login)
    val change = if (renames) newUsername(login, model.username) else newPassword(login)
    ConfirmSheet(
        title = if (renames) "Change the username?" else "Replace the password?",
        body = if (model.askedAgain) "$ChangedMeanwhile $change" else change,
        confirm = if (renames) "Change" else "Replace",
        onConfirm = model::confirm,
        onCancel = model::refuse,
        enabled = rememberArmed(login),
        destructive = !renames,
        busy = SavingNow.takeIf { model.saving },
    )
}

private const val ChangedMeanwhile = "This login was changed meanwhile, so nothing has been saved yet."

private fun newPassword(login: VaultItem): String {
    val name = if (login.username.isEmpty()) "" else " (${login.username})"
    return "${login.payload.title}$name gets the password you just typed. The one saved now can't be brought back. " +
        MayBeRefused
}

/** Said before a typed password takes the place of a saved one. */
internal const val MayBeRefused = "Android also asks when a site refuses a password, so make sure this one works."

private fun newUsername(login: VaultItem, typed: String): String {
    val saved = if (login.username.isEmpty()) "" else " in place of “${login.username}”"
    return "${login.payload.title} gets the username “$typed”$saved."
}
