package com.passmanager.desktop.link.ui

import androidx.compose.ui.geometry.Offset
import com.passmanager.desktop.data.DesktopPreferences
import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.Test
import kotlin.test.assertEquals

class PairPaneTest {

    /** GNOME's title bar, which is part of the window's height, and the application's own top row. */
    private val bars = 37 + 53

    @Test
    fun `R-DESKTOP-27 the pairing card has nothing to scroll when the window opens at its first size`() {
        val size = DesktopPreferences.inMemory().let { it.windowWidth to it.windowHeight - bars }
        val notice = "Your phone stopped pairing. Scan this new code to start again."
        PressedScreen(size.first, size.second) { PairPane("qr", "home-pc", "192.168.1.20", 48792, notice) }.use { screen ->
            val heading = screen.boundsOf("Pair with your phone")
            screen.scroll(Offset(size.first / 2f, size.second / 2f), by = 5f)
            assertEquals(heading, screen.boundsOf("Pair with your phone"))
        }
    }
}
