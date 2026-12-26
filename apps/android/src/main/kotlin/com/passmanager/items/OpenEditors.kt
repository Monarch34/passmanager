package com.passmanager.items

import com.passmanager.domain.item.ItemId

/**
 * The open editors' drafts: what is typed into each and the files picked for it (R-FLOW-12).
 * More than one, since a second entry can be started from the list beside the first.
 *
 * Here rather than in the composition, because Android builds the screen again when the phone
 * is turned or the font size or theme changes, and a window that grows wide enough for two
 * panes draws the editor in a pane of its own; a draft the screen held went each time. Not in
 * the instance state either: Android keeps that outside this process, and a half-typed
 * password would go with it. Let go of when their editor leaves the route stack ([keep])
 * and when the vault locks, so none outlives the key.
 */
internal class OpenEditors {
    private val drafts = mutableMapOf<EditorKey, EditorDraft>()

    /** The draft of the editor [key] names: the one already open, or a new one from [start]. */
    fun draft(key: EditorKey, start: () -> EditorDraft): EditorDraft = drafts.getOrPut(key, start)

    /** Only [open] are open still: every other draft, and any file picked for it, goes now. */
    fun keep(open: Set<EditorKey>) {
        (drafts.keys - open).forEach { drafts.remove(it)?.close() }
    }

    /** [bank], or the one [card] was with, may be open in an editor under this screen, with the links it had before. */
    fun linkedMeanwhile(bank: String, card: ItemId) {
        drafts.forEach { (key, draft) -> draft.fields.linkedMeanwhile(card, here = (key.id ?: draft.newId.value) == bank) }
    }
}
