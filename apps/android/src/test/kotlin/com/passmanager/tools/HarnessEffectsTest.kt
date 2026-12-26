package com.passmanager.tools

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The harness's own proof, and the only test here whose subject is the harness.
 *
 * Every picture of a screen that loads something depends on two things the renderer cannot
 * assert about itself: that effects start, and that the state they write is drawn. Both were
 * silently false — the first for every test method after the first in a class, the second
 * always — and the pictures still looked plausible. Two methods, because one passing method
 * proves nothing: the failure begins at the second.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class HarnessEffectsTest {

    private fun renderAndCollect(): List<String> {
        val seen = mutableListOf<String>()
        ScreenRenderer.render(Phones.first(), dark = false, hasCamera = true, fontScale = 1f) {
            var loaded by remember { mutableStateOf("before") }
            LaunchedEffect(Unit) {
                // Simulated time, for as long as `rememberArmed` holds back a yes.
                delay(700)
                loaded = "after"
            }
            if (seen.lastOrNull() != loaded) seen += loaded
            Text(loaded)
        }
        return seen
    }

    @Test
    fun `an effect runs and its state is drawn`() {
        assertEquals(listOf("before", "after"), renderAndCollect())
    }

    @Test
    fun `and again in the second method of the class`() {
        assertEquals(listOf("before", "after"), renderAndCollect())
    }
}
