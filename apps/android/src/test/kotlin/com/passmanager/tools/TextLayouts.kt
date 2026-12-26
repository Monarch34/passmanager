package com.passmanager.tools

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult

/** The laid-out text of every node that shows exactly [text], however its parent merges it. */
fun SemanticsNodeInteractionsProvider.layoutsOf(text: String): List<TextLayoutResult> = layoutsOf(hasText(text))

/** The laid-out text of every node [which] finds. */
fun SemanticsNodeInteractionsProvider.layoutsOf(which: SemanticsMatcher): List<TextLayoutResult> =
    onAllNodes(which, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        layouts.single()
    }
