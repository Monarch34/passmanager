package com.passmanager.ui.components

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every control that is only a glyph goes through [IconAction].
 *
 * Two rules ride on that one fact and neither can be checked once the screen is drawn: a glyph
 * without a word is a button that only sighted people have, and a glyph is about 24dp, which is
 * half the smallest thing a thumb can be asked to hit. [IconAction] settles both — its label is
 * required, and its minimum size is [com.passmanager.design.Metrics.Size.TOUCH_TARGET] whatever
 * the glyph inside it measures — so the check that matters is that nobody goes around it.
 */
class IconActionTest {

    @Test
    fun `no screen reaches for a bare IconButton`() {
        val offenders = File("src/main/kotlin").walkTopDown()
            .filter { it.extension == "kt" && it.name != "IconAction.kt" }
            .filter { file ->
                file.readText()
                    .replace(Regex("""/\*[\s\S]*?\*/"""), " ")
                    .replace(Regex("""//[^\n]*"""), " ")
                    .contains("IconButton(")
            }
            .map { it.name }
            .toList()
        assertTrue(
            offenders.isEmpty(),
            "these draw an icon control themselves instead of using IconAction: $offenders",
        )
    }
}
