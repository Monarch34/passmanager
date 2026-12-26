package com.passmanager.autofill

import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.view.View
import android.view.autofill.AutofillId

/**
 * A view of the screen being filled, as plain data. What was typed into it is not here: nothing
 * that decides which fields a login goes into has a reason to read it.
 */
class FormNode(
    val id: AutofillId?,
    val hints: List<String>,
    val htmlType: String?,
    /** The most characters the page lets it hold; null without a limit. */
    val maxLength: Int?,
    val domain: String?,
    val scheme: String?,
    val visible: Boolean,
    val focused: Boolean,
    val children: List<FormNode>,
)

/** One tree for each window. */
fun AssistStructure.toFormNodes(): List<FormNode> {
    // A queue and no recursion: a page may nest thousands of levels deep.
    val pending = ArrayDeque<Pair<ViewNode, MutableList<FormNode>>>()

    fun convert(view: ViewNode): FormNode {
        val children = ArrayList<FormNode>(view.childCount)
        pending.add(view to children)
        return view.toFormNode(children)
    }

    val roots = List(windowNodeCount) { convert(getWindowNodeAt(it).rootViewNode) }
    while (pending.isNotEmpty()) {
        val (view, children) = pending.removeFirst()
        for (index in 0 until view.childCount) children.add(convert(view.getChildAt(index)))
    }
    return roots
}

/** What was typed into these fields. Read only while saving. */
fun AssistStructure.textOf(fields: Set<AutofillId>): Map<AutofillId, String> {
    val texts = mutableMapOf<AutofillId, String>()
    // No recursion here either.
    val pending = ArrayDeque(List(windowNodeCount) { getWindowNodeAt(it).rootViewNode })
    while (pending.isNotEmpty()) {
        val view = pending.removeLast()
        val id = view.autofillId
        val value = view.autofillValue
        if (id != null && id in fields && value != null && value.isText) texts[id] = value.textValue.toString()
        for (index in 0 until view.childCount) pending.add(view.getChildAt(index))
    }
    return texts
}

private fun ViewNode.toFormNode(children: List<FormNode>): FormNode {
    val attributes = htmlInfo?.attributes.orEmpty()
    fun attribute(name: String): String? =
        attributes.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second?.lowercase()

    return FormNode(
        id = autofillId,
        hints = autofillHints?.toList().orEmpty(),
        htmlType = attribute("type"),
        // Chrome says -1 where the page sets none.
        maxLength = attribute("maxlength")?.toIntOrNull()?.takeIf { it > 0 },
        domain = webDomain,
        scheme = webScheme,
        // The size says nothing: a field under the edge of the screen has none, and one drawn 1px wide has one.
        // Chrome marks what the page hides or draws too small with this attribute.
        visible = visibility == View.VISIBLE && attribute("visibility") != "invisible",
        focused = isFocused,
        children = children,
    )
}
