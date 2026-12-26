package com.passmanager.items

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.domain.item.ItemCategory
import com.passmanager.domain.item.ItemId
import com.passmanager.domain.item.VaultItem
import com.passmanager.domain.text.foldForSearch
import com.passmanager.session.VaultAccess
import kotlinx.coroutines.Job

class ItemsSearch(private val access: VaultAccess, private val items: () -> List<VaultItem>) {

    private var typed by mutableStateOf("")
    private var searching: Job? = null

    /** The best first; null while nothing is looked for. */
    private var found by mutableStateOf<List<ItemId>?>(null)

    /** The search the list shows the result of: behind [query] until the search for that has ended. */
    var answered by mutableStateOf("")
        private set

    var query: String
        get() = typed
        set(value) {
            typed = value
            again()
        }

    /** Null for all kinds. Held here so that it outlives a visit to an entry. */
    var kind by mutableStateOf<ItemCategory?>(null)

    val isNarrowed: Boolean by derivedStateOf { kind != null || query.isNotBlank() }

    val visible: List<VaultItem> by derivedStateOf {
        val named = found
        val matching = if (named == null) items() else items().associateBy { it.id }.let { named.mapNotNull(it::get) }
        matching.filter { kind == null || it.category == kind }
    }

    val offersToAdd: Boolean by derivedStateOf { answered.isNotBlank() && visible.isEmpty() }

    fun showAll() {
        query = ""
        kind = null
    }

    /**
     * Called also when the entries change. On the worker: the vault answers nothing while a save has it, and the
     * screen must not wait for that (R-FLOW-06).
     */
    internal fun again() {
        searching?.cancel()
        val sought = query
        val entries = items()
        val open = access.sessions.session
        if (sought.isBlank() || open == null) {
            found = null
            answered = ""
            return
        }
        searching = access.read(
            "The vault couldn't be searched.",
            work = {
                val matches = open.search(sought).mapTo(HashSet()) { it.id }
                entries.filter { it.id in matches }.bestFirst(sought).map { it.id }
            },
        ) {
            found = it
            answered = sought
        }
    }
}

/** Titles that start with [query], then titles that contain it, then the rest (R-SEARCH-02). */
private fun List<VaultItem>.bestFirst(query: String): List<VaultItem> {
    val sought = query.trim().foldForSearch()
    val ranked = groupBy {
        val title = it.payload.title.foldForSearch()
        when {
            title.startsWith(sought) -> 0
            sought in title -> 1
            else -> 2
        }
    }
    return (0..2).flatMap { ranked[it].orEmpty() }
}
