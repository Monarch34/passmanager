package com.passmanager.tools

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Has the phone take [sides] of the screen for itself, each by its [WindowInsetsCompat.Type]; the other kinds take nothing. */
fun AndroidComposeTestRule<*, ComponentActivity>.takeInsets(sides: WindowInsetsCompat.Builder.(px: (Dp) -> Int) -> Unit) {
    runOnUiThread {
        val insets = WindowInsetsCompat.Builder().apply { sides { size -> with(density) { size.roundToPx() } } }
        ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets.build())
    }
    waitForIdle()
}

/** The keyboard, [height] tall at the bottom of the screen. */
fun AndroidComposeTestRule<*, ComponentActivity>.raiseKeyboard(height: Dp) = takeInsets { px ->
    setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(height)))
    setVisible(WindowInsetsCompat.Type.ime(), true)
}
