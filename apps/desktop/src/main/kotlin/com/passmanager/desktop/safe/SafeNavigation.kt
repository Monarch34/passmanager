package com.passmanager.desktop.safe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.passmanager.desktop.safe.items.EditableFields
import com.passmanager.domain.item.VaultItem

sealed interface SafeRoute {
    data object Nothing : SafeRoute
    data class Detail(val id: String) : SafeRoute

    /** Held here, not by the pane, which is rebuilt when the window is resized or shows the settings or the phone. */
    class Edit(existing: VaultItem?) : SafeRoute {
        val fields = EditableFields(existing)

        /** Where the owner was going, while they are asked whether to discard what they typed. */
        var leaving by mutableStateOf<(() -> Unit)?>(null)
    }
}

/** [history] holds entries opened from another entry, so that going back from a bank's card returns to the bank. */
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

    /** For work that ends after the owner may have gone elsewhere. */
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

    /** After a restore an untouched editor may show old values, so it gives way to the entry's page. */
    fun restored() {
        val fields = (route as? SafeRoute.Edit)?.fields ?: return
        if (fields.existing != null && !fields.changed) route = SafeRoute.Detail(fields.id.value)
    }

    fun clear() {
        history = emptyList()
        route = SafeRoute.Nothing
    }
}
