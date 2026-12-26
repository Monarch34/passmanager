package com.passmanager.app

import com.passmanager.domain.item.ItemCategory

/**
 * A screen above the vault list.
 *
 * Deliberately not a navigation library: there are six destinations, no deep links, no
 * arguments beyond an identifier and no process death to survive — a vault that has to be
 * unlocked again cannot restore where it was anyway. What a library would add here is a
 * dependency, a back stack saved into the instance state (where an entry's identifier would
 * outlive the key), and an indirection between a tap and the screen it opens.
 *
 * An entry is named by identifier rather than held as an object, so a route can never be a
 * stale copy of something the vault has since changed or deleted.
 */
sealed interface Route {

    /** The list itself: the bottom of the stack, never pushed onto it. */
    data object Vault : Route

    /** One entry, read. */
    data class Entry(val id: String) : Route

    /** One entry, edited — or a new one, when [id] is null. */
    /**
     * [id] names an entry to edit, or is null for a new one.
     *
     * [startAs] and [forBank] only ever apply to a new one: they are how "add a card to this
     * bank" arrives at a blank editor already knowing what it is and what it belongs to, rather
     * than asking somebody who just said both to say them again. So is [title], which is what a
     * search that found nothing was looking for.
     */
    data class Editor(
        val id: String?,
        val startAs: ItemCategory? = null,
        val forBank: String? = null,
        val title: String = "",
    ) : Route

    data object Settings : Route

    /** The password generator, opened on its own rather than from inside an editor. */
    data object Generator : Route

    /** The desktop link: scanning, the code, the check number, and a live session. */
    data object Desktop : Route

    /** What this is, which version, and the licences of what it bundles. */
    data object About : Route
}
