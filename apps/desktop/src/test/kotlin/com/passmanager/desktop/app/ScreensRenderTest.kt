package com.passmanager.desktop.app

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.passmanager.desktop.tools.Viewports
import com.passmanager.desktop.tools.renderScenario
import com.passmanager.desktop.tools.scenarios
import kotlin.test.Test
import kotlin.test.assertTrue

/** No pixel test: every screen, theme and size must compose without an exception and paint something. */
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

    /** On a coarse grid; a blank frame has one colour. */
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
