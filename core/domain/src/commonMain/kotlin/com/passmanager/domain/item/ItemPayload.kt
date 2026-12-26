package com.passmanager.domain.item

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What an item actually holds, with only the fields its kind has.
 *
 * A sealed hierarchy rather than one wide type with everything nullable: a card has no
 * username and a note has no expiry date, and a shape that admits both invites code that
 * reads a field which is never set. The category is derived from the subtype rather than
 * stored beside it, so the two can never disagree.
 *
 * ### Which fields are secret
 *
 * Only the ones an attacker came for. A title, a website and a bank's name are shown in
 * lists and searched; a password, a card number and a security code are not, and the type
 * says so. That line is drawn deliberately rather than by making everything secret, because
 * a `SecretText` that has to be revealed to render a list is a `SecretText` that will be
 * revealed constantly and stop meaning anything.
 *
 * `notes` is on the secret side of that line, which may look surprising. It is where people
 * keep recovery codes, PINs and answers to security questions — for a secure note it is the
 * entire content — so treating it as ordinary text would exempt the field most likely to
 * hold the thing that matters.
 */
@Serializable
public sealed interface ItemPayload {

    /** Shown in lists and searched. Never secret; an item nobody can identify is useless. */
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
        /** Displayed masked; the last four digits are not enough to charge anything. */
        public val cardNumber: SecretText = SecretText.Empty,
        public val cardCvc: SecretText = SecretText.Empty,
        /** Printed on the front of the card and useless on its own. */
        public val cardExpiry: String = "",
        /**
         * Which of the card faces this one wears, as an index into the shared palette.
         *
         * An index rather than a colour: a vault is a record of what the owner keeps, not of
         * how one version of one application drew it, and a hex value written into the file
         * would outlive every palette this product ever has. Out of range means the first one,
         * so a vault from a build with more colours than this one still opens.
         */
        public val colour: Int = 0,
        /**
         * Where this card is on file — the shops and services it has been saved with.
         *
         * Plain text beside the title rather than a secret, for the same reason a login's
         * address is: it is what the owner reads to recognise the card, and a list that has to
         * be decrypted to be drawn gets decrypted constantly. It is worth saying that this is a
         * list of places one card is stored, which is a fact about spending, and it lives
         * inside the vault's encryption like everything else — just not behind a second reveal.
         */
        public val linkedApps: List<String> = emptyList(),
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.CARD

        /**
         * This payload, wearing the [colour] and keeping the [linkedApps] of the version it
         * replaces. For an editor that does not render those two fields; one that does — the
         * phone's — passes its own values and must not call this, or the owner's change is
         * undone on save.
         *
         * The same reason [Bank.withHistoryFrom] exists. An editor builds a payload out of the
         * fields it rendered, so a field it does not render is absent: both fields were added
         * with defaults, the desktop safe compiled against those defaults, and every card it
         * saved came back plain and with its list of shops emptied. Swift cannot see a Kotlin
         * default at all, which is how the iOS build found it. One rule here, rather than a
         * copy in each editor that can be forgotten.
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
        /**
         * Some banks refuse a password used in the last N changes, so the old ones have to
         * be kept to pick a new one — which makes them exactly as sensitive as the current
         * one, not less.
         */
        public val previousPasswords: List<SecretText> = emptyList(),
        /**
         * The cards this account issues.
         *
         * The link is one-sided and the bank owns it. A card does not name its bank, which
         * means adding or removing a link touches one item rather than two and cannot leave
         * the two halves disagreeing.
         *
         * An identifier here may name an item that no longer exists. That is not an error
         * and must not be repaired: a card deleted on a device makes every bank that named
         * it dangle immediately, with no merge and no second device involved. Readers skip
         * what they cannot resolve, and **writers write the list back unchanged** — an
         * editor that saves only the links it could resolve deletes the rest silently.
         */
        public val cardIds: List<ItemId> = emptyList(),
    ) : ItemPayload {
        public override val category: ItemCategory get() = ItemCategory.BANK

        /**
         * This payload, carrying the password history of the version it replaces.
         *
         * Here rather than in each editor, and that is the whole reason it exists. An editor
         * builds a payload out of the fields it rendered, so a field it does not render is
         * absent — and [previousPasswords] is never rendered. Android carried it forward by
         * hand and iOS did not, which meant saving a bank on the phone silently destroyed
         * every old password it had kept. One rule in one place cannot disagree with itself.
         *
         * The capture is the other half. The field is only useful because banks refuse a
         * password used in the last few changes, which requires the old one to be recorded
         * at the moment it stops being current — this moment, and no later one.
         */
        public fun withHistoryFrom(earlier: Bank?): Bank {
            val replaced = earlier?.password ?: return this
            // An empty password was never in use, and re-saving without touching the field
            // is not a change. Neither is worth a slot.
            if (replaced.isEmpty || replaced == password) {
                return copy(previousPasswords = earlier.previousPasswords)
            }
            return copy(
                previousPasswords =
                    (listOf(replaced) + earlier.previousPasswords).take(MaxRememberedPasswords),
            )
        }

        public companion object {
            /**
             * More than any bank checks against, and a hard stop. Every entry here is a
             * password that once protected this account and very likely still protects
             * something else, so the list has to end somewhere.
             */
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
            /**
             * The title an identity is saved with (R-FLOW-08): [title] as typed, or, when it was
             * left blank, the person's name. An identity is somebody, and their name is what
             * the list should call them; asking for it twice would be asking for nothing new.
             */
            public fun titleOr(title: String, firstName: String, lastName: String): String =
                title.ifBlank { listOf(firstName, lastName).map(String::trim).filter(String::isNotEmpty).joinToString(" ") }
        }
    }
}
