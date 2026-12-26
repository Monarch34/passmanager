package com.passmanager.desktop.link.ui

import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark

class SuspendedPaneTest {

    /** An end that stays [seconds] away, however long the test takes. */
    private fun endingIn(seconds: Int) = object : TimeMark {
        override fun elapsedNow() = -seconds.seconds
    }

    @Test
    fun `R-DESKTOP-15 the last second is one second`() {
        for ((left, said) in mapOf(47 to "This session ends in 47 seconds.", 1 to "This session ends in 1 second.", 0 to "Ending the session…")) {
            PressedScreen(720, 640) { SuspendedPane(endingIn(left)) }.use { assertTrue(it.shows(said), said) }
        }
    }
}
