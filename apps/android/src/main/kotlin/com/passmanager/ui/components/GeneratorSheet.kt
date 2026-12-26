package com.passmanager.ui.components

import androidx.compose.runtime.Composable

/**
 * The generator, over the field it fills.
 *
 * In this window, never a dialog: it shows a password, and a password shown outside the
 * activity's own window is shown outside every defence set on that window.
 *
 * [longest] is the most characters that field takes.
 */
@Composable
fun GeneratorSheet(onUse: (String) -> Unit, onCancel: () -> Unit, longest: Int = LongestPassword) {
    val state = rememberGeneratorState(longest)
    Sheet(
        title = "Generate a password",
        onCancel = onCancel,
        content = { GeneratorControls(state) },
        actions = {
            SheetCancel(onCancel)
            SheetConfirm("Use password", { onUse(state.drawn) })
        },
    )
}
