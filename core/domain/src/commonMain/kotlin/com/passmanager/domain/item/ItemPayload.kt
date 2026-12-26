package com.passmanager.domain.item

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Notes count as secret: people keep recovery codes and PINs there. */
@Serializable
public sealed interface ItemPayload {

    /** Never secret: shown in lists and searched. */
    public val title: String

    public val notes: SecretText

    public val category: ItemCategory

    @Serializable
    @SerialName("login")
    public data class Login(
        public override val title: String,
        public override val notes: SecretText = SecretText.Empty,
        public val username: String = "",
        public val address: String = "",
        public val password: SecretText = SecretText.Empty,
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.LOGIN
    }

    @Serializable
    @SerialName("card")
    public data class Card(
        public override val title: String,
        public override val notes: SecretText = SecretText.Empty,
        public val cardholderName: String = "",
        public val cardNumber: SecretText = SecretText.Empty,
        public val cardCvc: SecretText = SecretText.Empty,
        public val cardExpiry: String = "",
        /** An index into the shared palette. Out of range means the first. */
        public val colour: Int = 0,
        /** The shops and services this card is saved with. */
        public val linkedApps: List<String> = emptyList(),
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.CARD

        /**
         * Must be called by an editor that does not show these two fields, or saving would clear them. One
         * that does show them must not call it.
         */
        public fun withColourAndAppsFrom(earlier: Card?): Card =
            if (earlier == null) this else copy(colour = earlier.colour, linkedApps = earlier.linkedApps)
    }

    @Serializable
    @SerialName("bank")
    public data class Bank(
        public override val title: String,
        public override val notes: SecretText = SecretText.Empty,
        public val bankName: String = "",
        public val accountNumber: SecretText = SecretText.Empty,
        public val password: SecretText = SecretText.Empty,
        /** Kept because some banks refuse a recently used password. */
        public val previousPasswords: List<SecretText> = emptyList(),
        /**
         * The cards this account issues; the card does not name its bank. An id may name an item that no
         * longer exists: readers skip it, and writers must write the list back unchanged.
         */
        public val cardIds: List<ItemId> = emptyList(),
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.BANK

        /**
         * Must be called by every editor: the history is never shown, so saving without this would lose it.
         * Adds the password being replaced.
         */
        public fun withHistoryFrom(earlier: Bank?): Bank {
            val replaced = earlier?.password ?: return this
            if (replaced.isEmpty || replaced == password) {
                return copy(previousPasswords = earlier.previousPasswords)
            }
            return copy(
                previousPasswords =
                    (listOf(replaced) + earlier.previousPasswords).take(MaxRememberedPasswords),
            )
        }

        public companion object {
            /** More than any bank checks. */
            public const val MaxRememberedPasswords: Int = 8
        }
    }

    @Serializable
    @SerialName("note")
    public data class Note(
        public override val title: String,
        public override val notes: SecretText = SecretText.Empty,
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.NOTE
    }

    @Serializable
    @SerialName("identity")
    public data class Identity(
        public override val title: String,
        public override val notes: SecretText = SecretText.Empty,
        public val firstName: String = "",
        public val lastName: String = "",
        public val email: String = "",
        public val phone: String = "",
        public val address: String = "",
        public val company: String = "",
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.IDENTITY

        public companion object {
            /** A blank title becomes the person's name (R-FLOW-08). */
            public fun titleOr(title: String, firstName: String, lastName: String): String =
                title.ifBlank { listOf(firstName, lastName).map(String::trim).filter(String::isNotEmpty).joinToString(" ") }
        }
    }
}
