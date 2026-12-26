package com.passmanager.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.passmanager.design.Glyphs
import com.passmanager.ui.components.GeneratorControls
import com.passmanager.ui.components.PrimaryButton
import com.passmanager.ui.components.ScreenScaffold
import com.passmanager.ui.components.SectionFootnote
import com.passmanager.ui.components.rememberGeneratorState
import kotlinx.coroutines.delay

/**
 * The generator on its own, for a password that is not being typed into this vault — a Wi-Fi
 * key, a passphrase for somebody else's form, a PIN.
 *
 * It copies rather than saves, and the copy goes through the same clipboard as every other
 * secret: marked, and taken back on a timer. The button says so for a moment after it is
 * pressed, because a copy has no other visible result.
 */
@Composable
fun GeneratorScreen(onBack: () -> Unit, clearAfterSeconds: Int, onCopy: (String) -> Unit = {}) {
    val state = rememberGeneratorState()
    var copied by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) {
        if (copied != null) {
            delay(CopiedShownMs)
            copied = null
        }
    }
    // A new password is not the one that was copied, whatever the button said a moment ago.
    val showCopied = copied != null && copied == state.drawn

    ScreenScaffold(
        title = "Password generator",
        onBack = onBack,
        bottom = {
            PrimaryButton(
                text = if (showCopied) "Copied" else "Copy password",
                onClick = {
                    onCopy(state.drawn)
                    copied = state.drawn
                },
                glyph = if (showCopied) Glyphs.DONE else Glyphs.COPY,
            )
        },
    ) {
        GeneratorControls(state)
        SectionFootnote(
            // The number the clipboard's timer was set with, as every screen that copies says it.
            "Nothing here is saved. A copied password is cleared from the clipboard after $clearAfterSeconds seconds.",
        )
    }
}

/** Long enough to be seen after lifting the finger; short enough not to outlive the next tap. */
private const val CopiedShownMs = 1_500L
