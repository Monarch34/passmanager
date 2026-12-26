package com.passmanager.desktop.data

import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DesktopPreferencesTest {

    private val node = Preferences.userRoot().node("com.passmanager.desktop.test-" + System.nanoTime())

    @AfterTest
    fun tearDown() = node.removeNode()

    @Test
    fun `R-DESKTOP-10 the window has the size it was left at when the application starts again`() {
        DesktopPreferences(node).apply {
            windowWidth = 903
            windowHeight = 711
        }
        val next = DesktopPreferences(node)
        assertEquals(903 to 711, next.windowWidth to next.windowHeight)
    }

    @Test
    fun `R-DESKTOP-25 minimising the window does not lock when the owner has not asked for it`() {
        assertFalse(DesktopPreferences(node).lockOnMinimize)
    }
}
