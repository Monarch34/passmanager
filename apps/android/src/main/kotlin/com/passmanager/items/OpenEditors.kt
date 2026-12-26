package com.passmanager.items

import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem

/**
 * The open editors' drafts (R-FLOW-12). Not in the composition, which is built again on a turn or a new
 * theme, and never in the instance state: Android keeps that outside this process, and a half-typed password
 * would go with it. Let go of when the editor closes ([keep]) and when the vault locks.
 */
internal class OpenEditors {
    private val drafts = mutableMapOf<EditorKey, EditorDraft>()

    fun draft(key: EditorKey, start: () -> EditorDraft): EditorDraft = drafts.getOrPut(key, start)

    /** The entry [id] as its open editor knows it. */
    fun edited(id: String): VaultItem? = drafts.entries.firstOrNull { it.key.id == id }?.value?.from

    /** Closes every draft whose editor is not in [open], with the files picked for it. */
    fun keep(open: Set<EditorKey>) {
        (drafts.keys - open).forEach { drafts.remove(it)?.close() }
    }

    /** [card] was linked to [bank]: an open draft takes that as what it had loaded, not as a change of its own. */
    fun linkedMeanwhile(bank: String, card: ItemId) {
        drafts.forEach { (key, draft) -> draft.linkedMeanwhile(card, here = draft.idUnder(key) == bank) }
    }

    /** A save tried again after a file failed finds what the first one wrote, and that is no one else's change. */
    fun saved(item: VaultItem) {
        drafts.forEach { (key, draft) -> if (draft.idUnder(key) == item.id.value) draft.from = item }
    }

    private fun EditorDraft.idUnder(key: EditorKey) = key.id ?: newId.value
}
