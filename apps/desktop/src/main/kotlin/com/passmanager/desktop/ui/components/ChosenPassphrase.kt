package com.passmanager.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import com.passmanager.domain.password.PassphrasePolicy

/** Typed twice and held to [PassphrasePolicy]. The button is never disabled; pressing it names what is missing. */
@Stable
class ChosenPassphrase {
    var typed by mutableStateOf("")
    var again by mutableStateOf("")
    private var asked by mutableStateOf(false)

    val typedFocus = FocusRequester()
    val againFocus = FocusRequester()

    private val longEnough: Boolean get() = PassphrasePolicy.accepts(typed)

    /** The rule is always shown under the field; this turns it red. */
    val tooShort: Boolean get() = asked && !longEnough

    val againProblem: String?
        get() = when {
            !typed.startsWith(again) -> "The passphrases don't match."
            asked && again != typed -> "Enter the same passphrase again."
            else -> null
        }

    /** When false, what is missing is named and the caret goes there. */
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
