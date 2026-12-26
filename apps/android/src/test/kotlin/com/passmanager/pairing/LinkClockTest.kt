package com.passmanager.pairing

import com.passmanager.tools.ScreenRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** On the application's own clocks. Robolectric's `elapsedRealtime` stands still until a test moves it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenRenderer.RenderSdk])
class LinkClockTest {

    private var timeOfDay = System.currentTimeMillis()
    private val desktop = SocketDesktop()
    private val model = PairingModel(
        vault = { emptyList() },
        dialer = { desktop.dialler() },
        scope = CoroutineScope(Dispatchers.Unconfined),
        timeOfDay = { timeOfDay },
    )

    @AfterTest
    fun releaseEverything() {
        model.disconnect()
        desktop.close()
    }

    private fun waitFor(shown: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!shown() && System.nanoTime() < deadline) Thread.sleep(20)
    }

    @Test
    fun `R-LINK-23 setting the phone's clock does not end the wait for the code, and time passing does`() {
        model.open()
        assertTrue(model.scanned(desktop.qrText))
        waitFor { model.screen is PairingModel.Screen.ShowCode }

        timeOfDay += Duration.ofDays(1).toMillis()
        // Two of the client's ticks.
        Thread.sleep(2_200)
        assertIs<PairingModel.Screen.ShowCode>(model.screen)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        waitFor { model.screen is PairingModel.Screen.Ended }
        assertIs<PairingModel.Screen.Ended>(model.screen)
    }
}
