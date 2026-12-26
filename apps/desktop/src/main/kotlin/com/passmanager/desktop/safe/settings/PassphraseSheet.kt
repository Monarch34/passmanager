package com.passmanager.desktop.safe.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import com.passmanager.desktop.ui.components.PanelField
import com.passmanager.desktop.ui.components.RevealToggle
import com.passmanager.desktop.ui.components.Sheet
import com.passmanager.desktop.ui.components.SheetCancel
import com.passmanager.desktop.ui.components.SheetConfirm
import com.passmanager.desktop.ui.components.rememberChosenPassphrase
import com.passmanager.domain.password.PassphrasePolicy

/**
 * A passphrase asked for in a sheet. [repeated] asks for it twice and holds it to the length
 * rule — a rule for a passphrase being *chosen*, never for one being *entered*.
 */
@Composable
internal fun PassphraseSheet(
    title: String,
    body: String,
    confirm: String,
    onCancel: () -> Unit,
    onSubmit: (String, String) -> Unit,
    repeated: Boolean = true,
    askCurrent: Boolean = false,
    /** Set while the passphrase is being tried. The sheet stays, for one that was mistyped. */
    busy: Boolean = false,
    /** What went wrong with the passphrase that opens something, said under that passphrase. */
    problem: String? = null,
) {
    var current by remember { mutableStateOf("") }
    val chosen = rememberChosenPassphrase()
    var asked by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val currentFocus = remember { FocusRequester() }
    val first = if (askCurrent) currentFocus else chosen.typedFocus

    fun submit() {
        if (busy) return
        asked = true
        // Asked of both before either is acted on, so that one press names every gap; the caret
        // ends on the first.
        val chosenWell = !repeated || chosen.check()
        val entered = if (askCurrent) current else chosen.typed
        if (entered.isEmpty()) first.requestFocus() else if (chosenWell) onSubmit(current, chosen.typed)
    }
    fun cancel() {
        if (!busy) onCancel()
    }
    // A click on the answer took the keyboard from the field that is now to be put right.
    LaunchedEffect(problem) { if (problem != null) first.requestFocus() }

    Sheet(
        title = title,
        onCancel = ::cancel,
        content = {
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (askCurrent) {
                val currentProblem = problem ?: "Enter your current passphrase.".takeIf { asked && current.isEmpty() }
                PanelField(
                    "Current passphrase",
                    current,
                    { current = it },
                    secret = true,
                    revealed = revealed,
                    supporting = currentProblem,
                    error = currentProblem != null,
                    focusRequester = currentFocus,
                    onSubmit = ::submit,
                )
            }
            val openProblem = problem ?: "Enter the file's passphrase.".takeIf { asked && chosen.typed.isEmpty() }
            PanelField(
                if (askCurrent) "New passphrase" else "Passphrase",
                chosen.typed,
                { chosen.typed = it },
                secret = true,
                revealed = revealed,
                supporting = if (repeated) PassphrasePolicy.rule(chosen.typed) else openProblem,
                error = if (repeated) chosen.tooShort else openProblem != null,
                focusRequester = chosen.typedFocus,
                onSubmit = ::submit,
                trailing = { RevealToggle(revealed, "passphrases") { revealed = !revealed } },
            )
            if (repeated) {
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
            }
        },
        actions = {
            SheetCancel(::cancel, enabled = !busy)
            SheetConfirm(confirm, ::submit, busy = "Working\u2026".takeIf { busy })
        },
    )
}
