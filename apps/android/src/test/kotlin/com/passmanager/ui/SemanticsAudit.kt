package com.passmanager.ui

import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.passmanager.tools.Phone
import com.passmanager.tools.Phones
import com.passmanager.tools.ScreenRenderer
import kotlin.test.assertTrue

/**
 * R-ACCESS-01's check, for every test that proves it: every tappable control, toggle and text
 * field in the merged semantics tree has a name a screen reader can say, and a role.
 */
internal object SemanticsAudit {

    fun assertAccessible(screen: String, phone: Phone = Phones.last(), content: @Composable () -> Unit) {
        val offenders = renderAndInspect(screen, phone, content)
        assertTrue(
            offenders.isEmpty(),
            "Accessibility violations in $screen:\n${offenders.joinToString("\n") { "  - $it" }}",
        )
    }

    private fun renderAndInspect(screen: String, phone: Phone, content: @Composable () -> Unit): List<String> =
        ScreenRenderer.onScreen(
            phone = phone,
            dark = false,
            hasCamera = true,
            fontScale = 1f,
            content = content,
        ) { activity ->
            val roots = collectComposeRoots(activity.window.decorView)
            assertTrue(roots.isNotEmpty(), "$screen produced no ViewRootForTest")
            val nodes = roots.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            assertTrue(nodes.isNotEmpty(), "$screen produced no merged semantics nodes")
            findOffenders(screen, nodes)
        }

    private fun collectComposeRoots(view: View): List<ViewRootForTest> {
        val result = mutableListOf<ViewRootForTest>()
        if (view is ViewRootForTest) result += view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                result += collectComposeRoots(view.getChildAt(i))
            }
        }
        return result
    }

    private fun findOffenders(screen: String, nodes: List<SemanticsNode>): List<String> {
        val offenders = mutableListOf<String>()
        for (node in nodes) {
            val config = node.config
            val descriptions = config.getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty()
                .filter { it.isNotBlank() }
            val texts = config.getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text }
                .filter { it.isNotBlank() }
            val editableText = config.getOrNull(SemanticsProperties.EditableText)?.text
            val role = config.getOrNull(SemanticsProperties.Role)
            val toggleable = config.getOrNull(SemanticsProperties.ToggleableState)
            val hasOnClick = SemanticsActions.OnClick in config
            val isTextField = SemanticsProperties.EditableText in config || SemanticsActions.SetText in config
            val hasName = descriptions.isNotEmpty() || texts.isNotEmpty()
            val label = (descriptions + texts).joinToString(" | ").ifEmpty { "<unnamed>" }
            val bounds = node.boundsInRoot

            when {
                isTextField -> {
                    val nonValueTexts = texts.filter { it != editableText }
                    if (descriptions.isEmpty() && nonValueTexts.isEmpty()) {
                        offenders += "$screen: text field missing name " +
                            "(value='${editableText.orEmpty().take(24)}', bounds=$bounds)"
                    }
                }

                toggleable != null -> {
                    if (!hasName) {
                        offenders += "$screen: toggleable ($toggleable) missing name (role=$role, bounds=$bounds)"
                    }
                    if (role != Role.Switch && role != Role.Checkbox) {
                        offenders += "$screen: toggleable ($toggleable) has role=$role instead of " +
                            "Switch/Checkbox (name='$label', bounds=$bounds)"
                    }
                }

                hasOnClick -> {
                    if (!hasName) {
                        offenders += "$screen: clickable missing name (role=$role, bounds=$bounds)"
                    }
                    if (role == null) {
                        offenders += "$screen: clickable missing role (name='$label', bounds=$bounds)"
                    }
                }
            }
        }
        return offenders
    }
}
