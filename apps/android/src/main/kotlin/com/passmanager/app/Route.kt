package com.passmanager.app

import com.passmanager.domain.item.ItemCategory

/**
 * A screen above the vault list. An entry is named by identifier, so a route is never a stale copy of it.
 * No navigation library: its saved back stack would outlive the key.
 */
sealed interface Route {

    /** The list itself; never pushed onto the stack. */
    data object Vault : Route

    data class Entry(val id: String) : Route

    /**
     * [id] is null for a new entry, and only then do the others apply. [forBank] is the identifier of the
     * bank a new card belongs to.
     */
    data class Editor(
        val id: String?,
        val startAs: ItemCategory? = null,
        val forBank: String? = null,
        val title: String = "",
    ) : Route

    data object Settings : Route

    data object Generator : Route

    data object Desktop : Route

    data object About : Route
}
