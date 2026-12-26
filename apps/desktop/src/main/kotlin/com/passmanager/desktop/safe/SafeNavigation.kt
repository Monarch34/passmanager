package com.passmanager.desktop.safe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.desktop.safe.items.EditableFields
import com.passmanager.domain.item.VaultItem

/** Where the local safe's window is, beside its list. */
sealed interface SafeRoute {
    data object Nothing : SafeRoute
    data class Detail(val id: String) : SafeRoute

    /**
     * The editor and what is typed into it. Held here and not by the pane, which is gone while the
     * window shows the settings or the phone, and is another one when the window is made wider.
     */
    class Edit(existing: VaultItem?) : SafeRoute {
        val fields = EditableFields(existing)

        /** Where the owner was going, while they are asked whether to let go of what they typed. */
        var leaving by mutableStateOf<(() -> Unit)?>(null)
    }
}

/**
 * Where the owner is in the open safe. Locking it forgets that, and with it what was being typed.
 *
 * [history] is a stack of entries opened *from* another entry — a bank opens its cards — so
 * that going back from a card reached that way returns to the bank rather than to nothing.
 */
class SafeNavigation {
    var route by mutableStateOf<SafeRoute>(SafeRoute.Nothing)

    private var history by mutableStateOf(listOf<String>())

    val cameFromAnotherEntry: Boolean get() = history.isNotEmpty()

    val selectedId: String?
        get() = when (val r = route) {
            is SafeRoute.Detail -> r.id
            is SafeRoute.Edit -> r.fields.id.value
            SafeRoute.Nothing -> null
        }

    /** Whether the window is still at [place], for work that ends after the owner may have gone elsewhere. */
    fun isAt(place: SafeRoute): Boolean = route == place

    fun open(id: String) {
        history = emptyList()
        route = SafeRoute.Detail(id)
    }

    fun openRelated(id: String) {
        (route as? SafeRoute.Detail)?.let { history = history + it.id }
        route = SafeRoute.Detail(id)
    }

    fun back() {
        val previous = history.lastOrNull()
        if (previous != null) {
            history = history.dropLast(1)
            route = SafeRoute.Detail(previous)
        } else {
            route = SafeRoute.Nothing
        }
    }

    /**
     * A backup was restored: an editor nothing was typed into may show what is no longer so, and
     * gives way to the entry's page.
     */
    fun restored() {
        val fields = (route as? SafeRoute.Edit)?.fields ?: return
        if (fields.existing != null && !fields.changed) route = SafeRoute.Detail(fields.id.value)
    }

    fun clear() {
        history = emptyList()
        route = SafeRoute.Nothing
    }
}
