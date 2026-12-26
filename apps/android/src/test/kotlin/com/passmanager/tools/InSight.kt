package com.passmanager.tools

import androidx.compose.ui.test.SemanticsNodeInteraction
import kotlin.test.assertEquals

/** That all of it is on the screen. For `assertIsDisplayed` the last line of a sentence is enough. */
fun SemanticsNodeInteraction.assertWhollyDisplayed() {
    val node = fetchSemanticsNode()
    assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, "how much of its height is in sight")
}
