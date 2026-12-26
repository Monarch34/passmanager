package com.passmanager.ui.components

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** [IconAction] gives every glyph a label and a minimum touch size, so nobody may go around it. */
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
