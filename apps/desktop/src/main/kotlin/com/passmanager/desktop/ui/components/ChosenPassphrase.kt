package com.passmanager.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import com.passmanager.domain.password.PassphrasePolicy

/**
 * A passphrase being chosen, as on the phone: typed twice, and held to [PassphrasePolicy].
 *
 * The button under it is never dimmed for what is still missing: a grey button says no without
 * saying why. Pressing it is what names the gap.
 */
@Stable
class ChosenPassphrase {
    var typed by mutableStateOf("")
    var again by mutableStateOf("")
    private var asked by mutableStateOf(false)

    val typedFocus = FocusRequester()
    val againFocus = FocusRequester()

    private val longEnough: Boolean get() = PassphrasePolicy.accepts(typed)

    /** The rule is always said under the field; red once the button was pressed without it kept. */
    val tooShort: Boolean get() = asked && !longEnough

    val againProblem: String?
        get() = when {
            !typed.startsWith(again) -> "The passphrases don't match."
            asked && again != typed -> "Enter the same passphrase again."
            else -> null
        }

    /** Whether it can be used. When it cannot, what is missing is named and the caret goes there. */
    fun check(): Boolean {
        asked = true
        when {
            !longEnough -> typedFocus.requestFocus()
            again != typed -> againFocus.requestFocus()
            else -> return true
        }
        return false
    }
}

@Composable
fun rememberChosenPassphrase(): ChosenPassphrase = remember { ChosenPassphrase() }
