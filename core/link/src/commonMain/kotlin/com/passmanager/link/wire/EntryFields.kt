package com.passmanager.link.wire

import com.passmanager.domain.item.SecretText

/**
 * [code] is the field's number on the wire: never reuse one. A receiver skips numbers it does not know. [secret] fields
 * are drawn hidden on the desktop until opened.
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

/** The filled fields of an entry, in reading order. Whoever holds this owns it and must [destroy] it. */
public class EntryFields(
    public val values: List<Value>,
    /** How many earlier bank passwords stayed on the phone. */
    public val previousPasswords: Int,
    /** How many attachments stayed on the phone. */
    public val attachments: Int,
) {
    public class Value(public val field: EntryField, public val text: SecretText)

    /** Whether it is small enough for `PhoneLink.approveEntry`. */
    public fun fits(): Boolean {
        val body = PayloadCodec.encodeEntry(this)
        body.fill(0)
        return body.size <= PayloadCodec.MaxEntryBytes
    }

    public fun destroy(): Unit = values.forEach { it.text.destroy() }
}
