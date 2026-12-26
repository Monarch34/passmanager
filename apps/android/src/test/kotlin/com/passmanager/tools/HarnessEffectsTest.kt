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

/** [ScreenRenderer]'s own proof. Two methods, because an effect that never starts shows only from the second on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ScreenRenderer.RenderSdk])
class HarnessEffectsTest {

    private fun renderAndCollect(): List<String> {
        val seen = mutableListOf<String>()
        ScreenRenderer.render(Phones.first(), dark = false, hasCamera = true, fontScale = 1f) {
            var loaded by remember { mutableStateOf("before") }
            LaunchedEffect(Unit) {
                // Simulated time, close to what `rememberArmed` waits.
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
