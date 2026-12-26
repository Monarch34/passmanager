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
    // A redrawn password is not the one that was copied.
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
            "Nothing here is saved. A copied password is cleared from the clipboard after $clearAfterSeconds seconds.",
        )
    }
}

private const val CopiedShownMs = 1_500L
