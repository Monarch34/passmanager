package com.passmanager.domain.item

/** [key] is stored in every vault: it must not change when an entry is renamed or moved. */
public enum class ItemCategory(public val key: String) {
    LOGIN("login"),
    CARD("card"),
    NOTE("note"),
    IDENTITY("identity"),
    BANK("bank");

    public companion object {

        private val byKey: Map<String, ItemCategory> = entries.associateBy { it.key }

        /** Null when unknown, never a default: a damaged entry would be saved back as another kind. */
        public fun ofKey(key: String): ItemCategory? = byKey[key]
    }
}
