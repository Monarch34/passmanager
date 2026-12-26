package com.passmanager.ui.components

import androidx.compose.runtime.Composable

/** Never a dialog: its window would not have FLAG_SECURE. [longest] is the most characters the field takes. */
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
