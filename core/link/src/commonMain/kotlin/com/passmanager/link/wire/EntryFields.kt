package com.passmanager.link.wire

import com.passmanager.domain.item.SecretText

/**
 * One field of a whole entry, by the number it has on the wire. A number is never given a new
 * meaning; a field a receiver has no number for is skipped, so a newer phone can add one.
 *
 * [secret] is the domain's own line (`ItemPayload`): what the desktop draws closed until its
 * owner opens it.
 */
public enum class EntryField(internal val code: Byte, public val secret: Boolean = false) {
    Username(1),
    Password(2, secret = true),
    Address(3),
    Notes(4, secret = true),
    CardNumber(5, secret = true),
    CardExpiry(6),
    CardCode(7, secret = true),
    Cardholder(8),
    UsedWith(9),
    BankName(10),
    AccountNumber(11, secret = true),
    PersonName(12),
    Email(13),
    Phone(14),
    Company(15),
    ;

    internal companion object {
        fun of(code: Byte): EntryField? = entries.firstOrNull { it.code == code }
    }
}

/**
 * What a whole entry sends: its filled fields, in the order they are read, and how much of it
 * stays on the phone.
 *
 * Every value is a [SecretText], a username too: they travel together as bytes, and whoever
 * holds them erases all of them with one [destroy]. The holder is the owner, on both ends.
 */
public class EntryFields(
    public val values: List<Value>,
    /** A bank's earlier passwords, which are not sent. */
    public val previousPasswords: Int,
    /** The entry's attachments, which are not sent. */
    public val attachments: Int,
) {
    public class Value(public val field: EntryField, public val text: SecretText)

    /** Whether it can be sent: `PhoneLink.approveEntry` refuses one that is too large. */
    public fun fits(): Boolean {
        val body = PayloadCodec.encodeEntry(this)
        body.fill(0)
        return body.size <= PayloadCodec.MaxEntryBytes
    }

    public fun destroy(): Unit = values.forEach { it.text.destroy() }
}
