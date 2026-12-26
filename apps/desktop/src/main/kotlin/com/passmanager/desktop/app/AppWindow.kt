package com.passmanager.desktop.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import com.passmanager.desktop.ui.components.LocalWindowFrame
import com.passmanager.desktop.ui.theme.PassManagerDesktopTheme
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

/** The application's window: its size, its scale and its theme, with [content] inside them. */
@Composable
fun AppWindow(
    /** The size the owner left the last window at. */
    size: DpSize,
    /** The owner's choice of theme; null follows the desktop. */
    dark: Boolean?,
    onResize: (DpSize) -> Unit,
    onCloseRequest: () -> Unit,
    onKey: () -> Unit,
    content: @Composable FrameWindowScope.(WindowState) -> Unit,
) {
    val zoom = remember { zoomFor(desktopScale(), javaScale()) }
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = (size * zoom).withinScreen())
    Window(
        onCloseRequest,
        state,
        title = "PassManager",
        onPreviewKeyEvent = {
            onKey()
            false
        },
    ) {
        LaunchedEffect(Unit) {
            val least = (Minimum * zoom).withinScreen()
            window.minimumSize = Dimension(least.width.value.roundToInt(), least.height.value.roundToInt())
        }
        KeepSize(state) { onResize(it / zoom) }
        val desktop = followedTheme(wanted = dark == null)
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalWindowFrame provides window,
            LocalDensity provides Density(density.density * zoom, density.fontScale),
        ) {
            PassManagerDesktopTheme(dark ?: desktop ?: isSystemInDarkTheme()) {
                // Compose Desktop does not paint the Material background on the window by default.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content(state) }
            }
        }
    }
}

/** How much larger than [java] thinks everything has to be, where the [desktop] knows better. */
internal fun zoomFor(desktop: Int?, java: Float): Float = ((desktop ?: 1) / java).coerceAtLeast(1f)

private fun javaScale(): Float =
    GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX.toFloat()

/** A size kept from a larger screen, or from a smaller scale, would put the window's foot out of reach. */
private fun DpSize.withinScreen(): DpSize {
    val room = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    return DpSize(width.coerceAtMost(room.width.dp), height.coerceAtMost(room.height.dp))
}

/**
 * Hands [keep] the size to open the next window with when the owner gives this one another: once it
 * has been still for a moment, and at once when it closes. Never the size of a maximised window or
 * of one snapped to a half: the screen chose those.
 *
 * AWT asks for a window with a guess of the system's borders in its size, and where they turn out to
 * be others the window opens a few pixels off. That is taken off again here, or the window would
 * lose those pixels at every start.
 */
@Composable
internal fun KeepSize(state: WindowState, stillMs: Long = StillMs, keep: (DpSize) -> Unit) {
    val focused = LocalWindowInfo.current.isWindowFocused
    var kept by remember { mutableStateOf(state.size) }
    var off by remember { mutableStateOf<DpSize?>(null) }

    fun keepNow() {
        val size = state.size + (off ?: return)
        if (state.placement != WindowPlacement.Floating || size == kept) return
        kept = size
        keep(size)
    }
    LaunchedEffect(state.size, focused) {
        delay(stillMs)
        // Focus is what tells that the window has opened; AWT has put its size right by then.
        if (off == null && focused && state.placement == WindowPlacement.Floating) off = kept - state.size
        keepNow()
    }
    DisposableEffect(Unit) { onDispose { keepNow() } }
}

/**
 * The desktop's own theme while it is [wanted], and null while nobody knows it. It is changed in
 * another window, so coming back to this one is when to [ask] again.
 */
@Composable
internal fun followedTheme(wanted: Boolean, ask: () -> Boolean? = ::desktopPrefersDark): Boolean? {
    // Asked here the first time, and waited for: a window that opened light and then went dark would flash.
    var dark by remember { mutableStateOf(if (wanted) ask() else null) }
    var known by remember { mutableStateOf(wanted) }
    val window = LocalWindowInfo.current
    LaunchedEffect(wanted) {
        if (wanted) snapshotFlow { window.isWindowFocused }.filter { it }.collect {
            if (!known) dark = withContext(Dispatchers.IO) { ask() } ?: dark
            known = false
        }
    }
    return dark
}

/** Content below this has nowhere to go. */
private val Minimum = DpSize(440.dp, 560.dp)
private const val StillMs = 500L
