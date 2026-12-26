package com.passmanager.desktop.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SteadyClockTest {

    @Test
    fun `R-DESKTOP-48 the clock goes on as fast as time does`() {
        val from = steadyMillis()
        Thread.sleep(300)
        assertTrue(steadyMillis() - from in 250..5_000)
    }

    @Test
    fun `R-DESKTOP-48 the time asleep is still counted when the uptime cannot be read`() {
        var uptime: String? = "9000000.00 1.00"
        val clock = SteadyClock { uptime }
        val from = clock.millis()
        uptime = null
        assertTrue(clock.millis() - from in 0..5_000)
    }

    @Test
    fun `R-CLIPBOARD-01 a password copied before a sleep is cleared on waking`() {
        var clock = 0L
        val scope = CoroutineScope(Dispatchers.Default)
        val system = Clipboard("test")
        fun held() = system.getData(DataFlavor.stringFlavor)

        SecureClipboard(scope, { system }, { clock }) { 60 }.copy("hunter2", sensitive = true)
        Thread.sleep(1_200)
        assertEquals("hunter2", held())

        clock = 8 * 60 * 60_000L
        Thread.sleep(1_500)
        assertEquals("", held())
        scope.cancel()
    }
}
