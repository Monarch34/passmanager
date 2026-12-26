package com.passmanager.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the window learns from the desktop, and what it remembers of itself. */
class AppWindowTest {

    private var focused by mutableStateOf(true)

    private fun window(content: @Composable () -> Unit) = PressedScreen(10, 10) {
        val info = object : WindowInfo { override val isWindowFocused get() = focused }
        CompositionLocalProvider(LocalWindowInfo provides info, content = content)
    }

    /** Makes a [change] in the window and gives what waits for it time to be done. */
    private fun PressedScreen.after(change: () -> Unit = {}) {
        Snapshot.withMutableSnapshot(change)
        repeat(10) { draw(); Thread.sleep(20) }
    }

    // ── The size ──

    private val asked = DpSize(720.dp, 640.dp)
    private val state = WindowState(size = asked)
    private var kept = asked

    private fun sized(stillMs: Long = 0) = window { KeepSize(state, stillMs) { kept = it } }

    @Test
    fun `R-DESKTOP-10 the size is kept when the owner gives the window another`() = sized().use { screen ->
        screen.after()
        screen.after { state.size = DpSize(903.dp, 711.dp) }
        assertEquals(DpSize(903.dp, 711.dp), kept)
    }

    @Test
    fun `R-DESKTOP-10 the size is kept when the window closes right after it was resized`() {
        sized(stillMs = 100).use { screen ->
            screen.after()
            Snapshot.withMutableSnapshot { state.size = DpSize(903.dp, 711.dp) }
            screen.draw()
            assertEquals(asked, kept)
        }
        assertEquals(DpSize(903.dp, 711.dp), kept)
    }

    @Test
    fun `R-DESKTOP-10 the size stays what it was when AWT guessed the system's borders wrongly`() {
        focused = false
        sized().use { screen ->
            screen.after()
            screen.after { state.size = DpSize(710.dp, 640.dp) }
            screen.after { focused = true }
            assertEquals(asked, kept)
            screen.after { state.size = DpSize(710.dp, 700.dp) }
        }
        assertEquals(DpSize(720.dp, 700.dp), kept)
    }

    @Test
    fun `R-DESKTOP-10 the size is not kept when the screen chose it`() {
        sized().use { screen ->
            screen.after()
            screen.after { state.placement = WindowPlacement.Maximized; state.size = DpSize(1920.dp, 1080.dp) }
        }
        assertEquals(asked, kept)
    }

    // ── The scale ──

    @Test
    fun `R-DESKTOP-12 the window is as much larger as the desktop's scale is than Java's`() {
        assertEquals(listOf(2f, 1f, 1f), listOf(zoomFor(2, 1f), zoomFor(2, 2f), zoomFor(1, 1f)))
    }

    @Test
    fun `R-DESKTOP-12 the window keeps its size when the desktop names no scale`() {
        assertEquals(1f, zoomFor(null, 1f))
    }

    // ── The theme ──

    private var followed by mutableStateOf(true)
    private var desktop: Boolean? = false
    private var questions = 0
    private var dark: Boolean? = null

    private fun themed() = window { dark = followedTheme(followed) { questions++; desktop } }

    @Test
    fun `R-DESKTOP-11 the theme is the desktop's of now when the owner goes back to following it`() {
        followed = false
        themed().use { screen ->
            desktop = true
            screen.after { followed = true }
            assertEquals(true, dark)
        }
    }

    @Test
    fun `R-DESKTOP-11 the theme is the desktop's of now when the window gets the focus back`() = themed().use { screen ->
        desktop = true
        screen.after { focused = false }
        screen.after { focused = true }
        assertEquals(true, dark)
    }

    @Test
    fun `R-DESKTOP-11 the theme stays when the desktop stops answering`() {
        desktop = true
        themed().use { screen ->
            desktop = null
            screen.after { focused = false }
            screen.after { focused = true }
            assertEquals(true, dark)
        }
    }

    @Test
    fun `R-DESKTOP-11 the desktop is asked once when the window opens`() = themed().use { screen ->
        screen.after()
        assertEquals(1, questions)
    }
}
