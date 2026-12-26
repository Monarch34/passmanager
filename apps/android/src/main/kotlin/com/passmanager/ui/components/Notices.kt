package com.passmanager.ui.components

import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.passmanager.design.Metrics
import com.passmanager.ui.theme.ButtonShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Speaks in the [scope] of whoever draws [shown], not of the screen that asked: a restore that ends after
 * Settings was left is still said (R-FLOW-33).
 */
class Notices(val shown: SnackbarHostState, private val scope: CoroutineScope) {

    /** Replaces the notice there is; null only takes it away. */
    fun say(text: String?) {
        scope.launch {
            shown.currentSnackbarData?.dismiss()
            if (text != null) shown.showSnackbar(text)
        }
    }
}

@Composable
fun rememberNotices(): Notices {
    val scope = rememberCoroutineScope()
    return remember { Notices(SnackbarHostState(), scope) }
}

/**
 * Provided inside the unlocked phase only, so that a notice about a copied password goes when the vault
 * locks. Null outside it, for a [Sheet], which is drawn in both.
 */
val LocalNotices = compositionLocalOf<Notices?> { null }

@Composable
fun notices(): Notices = checkNotNull(LocalNotices.current) { "no notice host: this is drawn outside the unlocked phase" }

class NoticeColours(val container: Color, val content: Color, val action: Color)

/** Material's inverse of the screen would be a white box at night, so the dark theme has its own (R-ACCESS-05). */
@Composable
fun noticeColours(): NoticeColours {
    val c = MaterialTheme.colorScheme
    return if (c.background.luminance() < 0.5f) {
        NoticeColours(c.surfaceContainerHighest, c.onSurface, c.primary)
    } else {
        NoticeColours(c.inverseSurface, c.inverseOnSurface, c.inversePrimary)
    }
}

/** From Android 13 the system shows every copy at the bottom left; a notice stands above that box (R-CLIPBOARD-03). */
@Composable
fun NoticeHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val colours = noticeColours()
    val lift = if (SystemShowsCopies) SystemCopyBoxClearance else Metrics.Space.M
    SnackbarHost(state, modifier.padding(bottom = lift.dp)) { data ->
        Snackbar(
            data,
            shape = ButtonShape,
            containerColor = colours.container,
            contentColor = colours.content,
            actionColor = colours.action,
            actionContentColor = colours.action,
            dismissActionContentColor = colours.content,
        )
    }
}

/** From Android 13 the platform shows every copy itself. */
internal val SystemShowsCopies: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** In dp above the navigation bar: the system's box reaches 102.5, and a notice adds a margin of its own. */
private const val SystemCopyBoxClearance = 100
