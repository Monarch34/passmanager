package com.passmanager.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.passmanager.desktop.tools.PressedScreen
import kotlin.test.Test
import kotlin.test.assertEquals

class IdleLockTest {

    /** Goes on while the computer sleeps. */
    private var clock = 0L
    private val monitor = ActivityMonitor { clock }

    private var holding by mutableStateOf(true)
    private var locks = 0

    private fun asleep(minutes: Int) {
        clock += minutes * 60_000L
    }

    private fun locking(act: PressedScreen.() -> Unit) =
        PressedScreen(10, 10) { IdleLock(monitor, minutes = 5, enabled = holding, onIdle = { locks++ }) }.use {
            it.draw()
            it.act()
        }

    /** Longer than the lock's own second between two looks. */
    private fun PressedScreen.wait() = repeat(75) { draw(); Thread.sleep(20) }

    @Test
    fun `R-DESKTOP-48 the desktop locks when it wakes from a sleep longer than the idle time`() = locking {
        asleep(minutes = 6)
        wait()
        assertEquals(1, locks)
    }

    @Test
    fun `R-DESKTOP-48 the key that wakes the computer does not keep it open`() = locking {
        asleep(minutes = 6)
        monitor.touch()
        wait()
        assertEquals(1, locks)
    }

    @Test
    fun `R-DESKTOP-48 a sleep shorter than the idle time does not lock`() = locking {
        asleep(minutes = 4)
        monitor.touch()
        wait()
        asleep(minutes = 4)
        monitor.touch()
        wait()
        assertEquals(0, locks)
    }

    @Test
    fun `R-DESKTOP-48 a sleep before anything was open does not lock what is opened later`() {
        holding = false
        locking {
            asleep(minutes = 60)
            monitor.touch()
            Snapshot.withMutableSnapshot { holding = true }
            wait()
            assertEquals(0, locks)
        }
    }
}
