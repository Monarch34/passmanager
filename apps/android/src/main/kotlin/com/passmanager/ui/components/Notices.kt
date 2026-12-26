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
 * Says something short to the owner, in [shown]. In the [scope] of whoever draws that and not of the
 * screen that asked: a restore that ends after Settings was left is said all the same (R-FLOW-33).
 */
class Notices(val shown: SnackbarHostState, private val scope: CoroutineScope) {

    /** Puts [text] in the place of the notice there is, or only takes that one away. */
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
 * Where a screen says something short to the owner.
 *
 * Provided once, inside the unlocked phase, and deliberately not above it: a message about a
 * password that has just been copied must not survive the vault being locked, and the surest way
 * to arrange that is for the thing that shows it to leave the composition at the same moment the
 * vault does.
 *
 * Null outside that phase, for what is drawn in both: a [Sheet]. A screen with something to say
 * asks for [notices], which fails there: in a test that is better than a password's name on a
 * lock screen.
 */
val LocalNotices = compositionLocalOf<Notices?> { null }

@Composable
fun notices(): Notices = checkNotNull(LocalNotices.current) { "no notice host: this is drawn outside the unlocked phase" }

/** The three inks of a notice: its ground, its words and its button. */
class NoticeColours(val container: Color, val content: Color, val action: Color)

/**
 * Material draws a notice in the inverse of the screen. On a light screen that is a dark strip,
 * which reads as a notice. On a dark screen it is a white box that flashes up over everything,
 * at night, every time a password is copied (R-ACCESS-05). In the dark theme a notice is the
 * highest step of the screen's own surface instead: lifted off the screen, not lit up over it.
 */
@Composable
fun noticeColours(): NoticeColours {
    val c = MaterialTheme.colorScheme
    return if (c.background.luminance() < 0.5f) {
        NoticeColours(c.surfaceContainerHighest, c.onSurface, c.primary)
    } else {
        NoticeColours(c.inverseSurface, c.inverseOnSurface, c.inversePrimary)
    }
}

/**
 * Where [LocalNotices] is drawn: once, at the bottom of the unlocked phase, above the
 * navigation bar.
 *
 * Most of what is said here is about a copy, and from Android 13 the system answers every copy
 * with a box of its own at the bottom left, drawn over the application. A notice in
 * the usual place sat under that box with its first words hidden (R-CLIPBOARD-03), so there it
 * stands above it instead.
 */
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

/** Whether the platform shows every copy itself, in a box of its own: Android 13 and later. */
internal val SystemShowsCopies: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * How far a notice stands off the navigation bar while the system's copy box is there. The box
 * reaches 102.5 dp up (measured on Android 17's own); a notice keeps a margin of its own on top
 * of this, which leaves the two about 10 dp apart.
 */
private const val SystemCopyBoxClearance = 100
