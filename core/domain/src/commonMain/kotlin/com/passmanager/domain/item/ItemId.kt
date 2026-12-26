package com.passmanager.domain.item

import com.passmanager.crypto.random.secureRandomBytes
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Always lower case, or one id written in two cases would become two items. */
@Serializable(with = ItemIdSerializer::class)
public class ItemId internal constructor(public val value: String) {

    // Not a `value class`: Kotlin/Native cannot export one, and Swift would get `Any`.

    public override fun toString(): String = value

    public override fun equals(other: Any?): Boolean = other is ItemId && other.value == value

    public override fun hashCode(): Int = value.hashCode()

    public companion object {
        /** A random version-4 UUID. */
        public fun random(): ItemId {
            val bytes = secureRandomBytes(16)
            // Version 4, variant 1.
            bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
            val hex = StringBuilder(36)
            for (i in bytes.indices) {
                if (i == 4 || i == 6 || i == 8 || i == 10) hex.append('-')
                val value = bytes[i].toInt() and 0xff
                hex.append(HexDigits[value shr 4])
                hex.append(HexDigits[value and 0xf])
            }
            return ItemId(hex.toString())
        }

        /** Null when blank or too long. Not only UUIDs: ids from version 1 are kept as they are. */
        public fun parse(raw: String): ItemId? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MaxLength) return null
            return ItemId(trimmed.lowercase())
        }

        public const val MaxLength: Int = 128

        private const val HexDigits = "0123456789abcdef"
    }
}

internal object ItemIdSerializer : KSerializer<ItemId> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.passmanager.domain.item.ItemId", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ItemId) = encoder.encodeString(value.value)

    override fun deserialize(decoder: Decoder): ItemId {
        val raw = decoder.decodeString()
        return ItemId.parse(raw)
            ?: throw IllegalArgumentException("item identifier is empty or too long")
    }
}
