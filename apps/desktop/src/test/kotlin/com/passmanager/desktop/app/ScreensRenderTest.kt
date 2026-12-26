package com.passmanager.desktop.app

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.passmanager.desktop.tools.Viewports
import com.passmanager.desktop.tools.renderScenario
import com.passmanager.desktop.tools.scenarios
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every screen, both themes, both widths, composed and drawn once.
 *
 * This is not a pixel test. It asserts two things a renderer can: that composing each state
 * of the application throws nothing — a missing `remember` key, a `weight` outside a Row, an
 * exhaustive `when` that is not — and that something was actually painted, so a screen that
 * silently composed to nothing fails rather than passes.
 */
class ScreensRenderTest {

    @Test
    fun everyScreenComposesAndPaints() {
        val problems = mutableListOf<String>()
        for (dark in listOf(true, false)) {
            for (viewport in Viewports) {
                for (scenario in scenarios()) {
                    val name = "${scenario.name}/${viewport.name}/${if (dark) "dark" else "light"}"
                    val image = try {
                        renderScenario(scenario, viewport, dark)
                    } catch (error: Throwable) {
                        problems += "$name threw ${error::class.simpleName}: ${error.message}"
                        continue
                    }
                    val colours = distinctColours(image)
                    if (colours < 3) problems += "$name painted only $colours colour(s)"
                }
            }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    /** Counts distinct colours on a coarse grid; a blank or single-colour frame has one. */
    private fun distinctColours(image: org.jetbrains.skia.Image): Int {
        val pixels = image.toComposeImageBitmap().toPixelMap()
        val seen = HashSet<Int>()
        var y = 0
        while (y < pixels.height) {
            var x = 0
            while (x < pixels.width) {
                seen += pixels[x, y].hashCode()
                x += 16
            }
            y += 16
        }
        return seen.size
    }
}
