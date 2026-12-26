package com.passmanager.format

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.kdf.hkdfSha256
import com.passmanager.crypto.key.VaultKeys
import com.passmanager.crypto.random.secureRandomBytes
import com.passmanager.crypto.wipe
import com.passmanager.domain.item.VaultItem
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject

/**
 * The `.pmvault` container, for the vault on the device and for an export.
 *
 * ```
 * descriptor   31 bytes, plaintext, and verbatim the body's associated data
 * wrap block   slot count, then one length-prefixed slot per way in — not in any tag
 * records      to end of file: type u8 || length u32be || payload
 * ```
 *
 * A type 1 payload, the item body, is `nonce[12] || sealed`. Type 2 is a whole `.pmb` file.
 *
 * Never split a record into chunks: without an index and an end marker in each tag, chunks can be
 * reordered or dropped unnoticed. The record lengths show a cut file without a key, so it is not
 * taken for a wrong passphrase.
 */
public object PmVault {

    /** Exactly one appears in a file. */
    internal const val RecordItemBody = 1

    /** Only in an export: on a device the attachments are separate files. */
    internal const val RecordAttachment = 2

    /** Type and length. */
    private const val RecordHeaderSize = 1 + 4

    /** The vault key is never an AES key itself: each purpose derives its own. */
    private val BodyKeyContext = "passmanager.vault-body.v2".encodeToByteArray()

    /** Stops a corrupt length from becoming a huge allocation. */
    private const val MaxRecordSize = 64 * 1024 * 1024

    /** Stops a small crafted file from filling memory with entries. */
    public const val MaxAttachmentRecords: Int = 4096

    /** Of every type, unknown ones too: each costs a read, and an empty one is only five bytes. */
    private const val MaxRecords = 2 * MaxAttachmentRecords

    /** Needs no key: everything but a wrong one is told apart before a passphrase is asked for. */
    public fun parse(bytes: ByteArray): VaultParse = parse(BytesSource(bytes))

    /** For a file on disk: of its records only the body is read into memory. */
    public fun parse(source: VaultSource): VaultParse {
        val head = source.read(0, minOf(source.size, VaultDescriptor.Size))
        val descriptor = when (val result = VaultDescriptor.parse(head)) {
            is DescriptorParse.Parsed -> result.descriptor
            is DescriptorParse.Unsupported ->
                return VaultParse.Unsupported(result.container, result.schema, result.minSchema)
            is DescriptorParse.Damaged -> return VaultParse.Damaged(result.what, result.offset)
            DescriptorParse.NotAVault -> return VaultParse.NotAVault
        }

        var offset = VaultDescriptor.Size
        if (!source.has(offset, 1)) return VaultParse.Damaged("no wrap block", offset)
        val slotCount = source.read(offset, 1).u8(0)
        offset += 1
        if (slotCount !in 1..WrapSlot.MaxSlots) {
            return VaultParse.Damaged("slot count $slotCount is outside 1..${WrapSlot.MaxSlots}", offset - 1)
        }

        val slots = ArrayList<WrapSlot>(slotCount)
        repeat(slotCount) {
            if (!source.has(offset, 3)) return VaultParse.Damaged("truncated slot header", offset)
            val header = source.read(offset, 3)
            val bodyLength = header.u16(1)
            if (bodyLength > WrapSlot.MaxBodySize) {
                return VaultParse.Damaged("slot declares $bodyLength bytes", offset + 1)
            }
            offset += 3
            if (!source.has(offset, bodyLength)) {
                return VaultParse.Damaged("slot declares $bodyLength bytes past the end", offset)
            }
            slots += WrapSlot(header.u8(0), source.read(offset, bodyLength))
            offset += bodyLength
        }

        var body: ByteArray? = null
        val attachments = ArrayList<CarriedAttachment>()
        var records = 0
        while (offset < source.size) {
            if (++records > MaxRecords) return VaultParse.Damaged("more than $MaxRecords records", offset)
            if (!source.has(offset, RecordHeaderSize)) {
                return VaultParse.Damaged("truncated record header", offset)
            }
            val header = source.read(offset, RecordHeaderSize)
            val type = header.u8(0)
            val length = header.u32(1)
            val payloadStart = offset + RecordHeaderSize
            if (length > MaxRecordSize) {
                return VaultParse.Damaged("record declares $length bytes", offset + 1)
            }
            if (!source.has(payloadStart, length.toInt())) {
                return VaultParse.Damaged(
                    "record declares $length bytes but ${source.size - payloadStart} remain",
                    offset + 1,
                )
            }
            if (type == RecordItemBody) {
                if (body != null) return VaultParse.Damaged("more than one item body", offset)
                if (length < AesGcm.NonceSize + AesGcm.TagSize) {
                    return VaultParse.Damaged("item body is too short to be sealed", offset + 1)
                }
                body = source.read(payloadStart, length.toInt())
            } else if (type == RecordAttachment) {
                if (attachments.size == MaxAttachmentRecords) {
                    return VaultParse.Damaged("more than $MaxAttachmentRecords attachments", offset)
                }
                attachments += CarriedAttachment(source, payloadStart, length.toInt())
            }
            // An unknown type is stepped over: a later version may add one.
            offset = payloadStart + length.toInt()
        }

        if (body == null) return VaultParse.Damaged("no item body", source.size)
        return VaultParse.Sealed(descriptor, slots, body, head, attachments)
    }

    /** [slots] must already hold [vaultKey], wrapped. */
    public fun write(
        descriptor: VaultDescriptor,
        slots: List<WrapSlot>,
        contents: VaultContents,
        vaultKey: Secret,
    ): ByteArray {
        require(slots.isNotEmpty() && slots.size <= WrapSlot.MaxSlots) {
            "a vault carries 1..${WrapSlot.MaxSlots} slots, not ${slots.size}"
        }

        // The body written here is this code's, so an older descriptor is raised to say so. A newer
        // writer's higher number stays: its members are preserved.
        val descriptorBytes = descriptor.writtenAtLeastAs(VaultDescriptor.Schema).encode()
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        val sealed = bodyKey(vaultKey).use { key ->
            plaintext(contents).use { body ->
                // [parse] refuses a longer record, so writing one would lose the vault it replaces.
                check(AesGcm.NonceSize + body.size + AesGcm.TagSize <= MaxRecordSize) { "the vault is too large to write" }
                AesGcm.seal(key, nonce, body, descriptorBytes)
            }
        }

        val recordLength = AesGcm.NonceSize + sealed.size
        val total = descriptorBytes.size + 1 + slots.sumOf { it.encodedSize } +
            RecordHeaderSize + recordLength
        val out = ByteArray(total)

        var offset = 0
        descriptorBytes.copyInto(out, offset); offset += descriptorBytes.size
        out.putU8(offset, slots.size); offset += 1
        for (slot in slots) {
            out.putU8(offset, slot.kind)
            out.putU16(offset + 1, slot.body.size)
            slot.body.copyInto(out, offset + 3)
            offset += slot.encodedSize
        }
        out.putU8(offset, RecordItemBody)
        out.putU32(offset + 1, recordLength.toLong())
        offset += RecordHeaderSize
        nonce.copyInto(out, offset); offset += AesGcm.NonceSize
        sealed.copyInto(out, offset)
        return out
    }

    /** For [pepper] see [VaultKeys.deriveKeyEncryptionKey]. */
    public fun create(
        contents: VaultContents,
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
        pepper: Secret? = null,
    ): ByteArray = create(passphrase, parameters, pepper) { seal, _ -> seal(contents) }

    /**
     * A backup, given to [out] a piece at a time: with its attachments it can be larger than memory.
     * It is sealed under a fresh key, never the device's, which every old backup would then open.
     *
     * [carried] names the attachments. The names go into the body, and only that puts the set of
     * attachment records under a tag. It is asked after the key is derived, because the derivation needs
     * one large piece of unbroken memory. [attachment] returns each as a whole `.pmb` file wrapped under
     * the key it is given; it must not keep that key.
     *
     * The body comes first, so that a cut file still says what the vault held.
     */
    public fun export(
        contents: VaultContents,
        passphrase: Secret,
        parameters: Argon2Parameters,
        carried: () -> List<String>,
        attachment: (id: String, key: Secret) -> ByteArray,
        out: (ByteArray) -> Unit,
    ): Unit = create(passphrase, parameters, pepper = null) { seal, key ->
        val ids = carried()
        out(seal(contents.withAttachments(ids)))
        for (id in ids) {
            val record = attachment(id, key)
            // A record the manifest does not name would make the whole file unreadable as a backup.
            check(PmBlob.identify(record)?.hex == id) { "not the attachment the backup names" }
            val header = ByteArray(RecordHeaderSize)
            header.putU8(0, RecordAttachment)
            header.putU32(1, record.size.toLong())
            out(header)
            out(record)
        }
    }

    private inline fun <R> create(
        passphrase: Secret,
        parameters: Argon2Parameters,
        pepper: Secret?,
        block: (seal: (VaultContents) -> ByteArray, vaultKey: Secret) -> R,
    ): R {
        val salt = VaultKeys.generateSalt()
        val descriptor = VaultDescriptor(
            container = VaultDescriptor.Container,
            schema = VaultDescriptor.Schema,
            minSchema = VaultDescriptor.MinSchema,
            kdf = parameters,
            salt = salt,
        )
        return VaultKeys.generateVaultKey().use { vaultKey ->
            val wrapped = VaultKeys.deriveKeyEncryptionKey(passphrase, salt, parameters, pepper)
                .use { kek -> VaultKeys.wrap(kek, vaultKey) }
            block({ write(descriptor, listOf(WrapSlot.passphrase(wrapped)), it, vaultKey) }, vaultKey)
        }
    }

    /**
     * The same vault under a new passphrase. The vault key stays, so every other way in keeps working.
     *
     * The salt is fresh, and the descriptor holding it is the body's associated data, so the body is
     * sealed again too.
     */
    public fun rekey(
        contents: VaultContents,
        vaultKey: Secret,
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
        pepper: Secret? = null,
    ): ByteArray {
        val prepared = deriveRekey(passphrase, parameters, pepper)
        try {
            return prepared.seal(contents, vaultKey)
        } finally {
            prepared.destroy()
        }
    }

    /**
     * The slow half of [rekey], apart so that it can run without the vault's lock (ADR-0006 §2).
     * The caller must [PreparedRekey.destroy] the result.
     */
    public fun deriveRekey(
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
        pepper: Secret? = null,
    ): PreparedRekey {
        val salt = VaultKeys.generateSalt()
        val descriptor = VaultDescriptor(
            container = VaultDescriptor.Container,
            schema = VaultDescriptor.Schema,
            minSchema = VaultDescriptor.MinSchema,
            kdf = parameters,
            salt = salt,
        )
        return PreparedRekey(descriptor, VaultKeys.deriveKeyEncryptionKey(passphrase, salt, parameters, pepper))
    }

    internal fun bodyKey(vaultKey: Secret): Secret =
        hkdfSha256(vaultKey, ByteArray(0), BodyKeyContext, AesGcm.KeySize)

    /** A length, the JSON, then padding ([SecretBody.encode]). Readers ignore what follows the JSON. */
    private fun plaintext(contents: VaultContents): Secret = SecretBody.encode(
        VaultBody(
            items = contents.items,
            deletions = contents.deletions,
            attachments = contents.attachments,
            generation = contents.generation,
        ),
        contents.preserved,
    )

    internal fun parsePlaintext(plain: ByteArray): VaultContents? {
        if (!plain.has(0, 4)) return null
        val length = plain.u32(0)
        if (length > (plain.size - 4).toLong()) return null
        val decoded = try {
            // From the bytes: no secret becomes a `String` on the way (ADR-0013 §1).
            SecretBody.decode(plain, 4, 4 + length.toInt())
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: IndexOutOfBoundsException) {
            return null
        }
        return VaultContents.of(
            decoded.body.items,
            decoded.body.deletions,
            decoded.body.attachments,
            decoded.preserved,
            decoded.body.generation,
        )
    }
}

/** Holds the key-encryption key until [destroy]. [seal] is quick enough to run under a lock. */
public class PreparedRekey internal constructor(
    private val descriptor: VaultDescriptor,
    private val keyEncryptionKey: Secret,
) {
    public fun seal(contents: VaultContents, vaultKey: Secret): ByteArray {
        val wrapped = VaultKeys.wrap(keyEncryptionKey, vaultKey)
        return PmVault.write(descriptor, listOf(WrapSlot.passphrase(wrapped)), contents, vaultKey)
    }

    public fun destroy() {
        keyEncryptionKey.destroy()
    }
}

/**
 * What a vault holds once it is open. The public constructor leaves out the preserved members:
 * their type would put the JSON library into the Swift framework's API.
 */
public class VaultContents private constructor(
    public val items: List<VaultItem>,
    public val deletions: List<VaultBody.Deletion>,
    /** Only in an export. See [VaultBody.attachments]. */
    public val attachments: List<String>,
    internal val preserved: JsonObject,
    /** See [VaultBody.generation]. */
    public val generation: Long,
) {
    public constructor(
        items: List<VaultItem> = emptyList(),
        deletions: List<VaultBody.Deletion> = emptyList(),
        attachments: List<String> = emptyList(),
    ) : this(items, deletions, attachments, JsonObject(emptyMap()), 0)

    /** Keeps [preserved], so that re-saving does not drop a newer writer's fields. */
    public fun withItems(items: List<VaultItem>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /** Only a write sets it (ADR-0014). */
    public fun withGeneration(generation: Long): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    public fun with(items: List<VaultItem>, deletions: List<VaultBody.Deletion>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /** For an export only. */
    public fun withAttachments(attachments: List<String>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /**
     * Takes [other]'s unknown members only if there are none here. All or nothing: a mix of two
     * writers' members is a body no version ever wrote.
     */
    public fun adoptingUnknownMembersOf(other: VaultContents): VaultContents =
        if (preserved.isNotEmpty()) this
        else VaultContents(items, deletions, attachments, other.preserved, generation)

    internal companion object {
        fun of(
            items: List<VaultItem>,
            deletions: List<VaultBody.Deletion>,
            attachments: List<String>,
            preserved: JsonObject,
            generation: Long,
        ) = VaultContents(items, deletions, attachments, preserved, generation)
    }
}

public sealed interface VaultParse {

    /** Structurally sound; opening it still needs a key. */
    public class Sealed internal constructor(
        public val descriptor: VaultDescriptor,
        public val slots: List<WrapSlot>,
        private val bodyRecord: ByteArray,
        private val associatedData: ByteArray,
        /**
         * Still sealed, and read only when asked for. Whether this is the set the writer put here, only
         * the manifest inside the body can say.
         */
        public val attachments: List<CarriedAttachment>,
    ) : VaultParse {

        /** Runs one key derivation however many slots there are. The caller owns the opened key. */
        public fun openWithPassphrase(
            passphrase: Secret,
            pepper: Secret? = null,
        ): VaultOpen {
            val candidates = slots.filter { it.kind == WrapSlot.KindPassphrase }
            if (candidates.isEmpty()) return VaultOpen.Unopenable
            VaultKeys.deriveKeyEncryptionKey(passphrase, descriptor.salt, descriptor.kdf, pepper)
                .use { kek ->
                    for (slot in candidates) {
                        val vaultKey = VaultKeys.unwrap(kek, slot.body) ?: continue
                        val contents = openWithVaultKey(vaultKey)
                        if (contents == null) {
                            vaultKey.destroy()
                            return VaultOpen.Unopenable
                        }
                        return VaultOpen.Opened(vaultKey, contents)
                    }
                }
            return VaultOpen.Unopenable
        }

        public fun openWithVaultKey(vaultKey: Secret): VaultContents? {
            val nonce = bodyRecord.copyOfRange(0, AesGcm.NonceSize)
            val sealed = bodyRecord.copyOfRange(AesGcm.NonceSize, bodyRecord.size)
            return PmVault.bodyKey(vaultKey).use { key ->
                // `use` erases the decrypted body, every password in it, even when parsing throws.
                AesGcm.open(key, nonce, sealed, associatedData)
                    ?.use { plain -> plain.reveal(PmVault::parsePlaintext) }
            }
        }
    }

    /** Written by a newer version, not corrupt. */
    public data class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : VaultParse

    /** Provably broken, without a key. */
    public data class Damaged(public val what: String, public val offset: Int) : VaultParse

    public data object NotAVault : VaultParse
}

public sealed interface VaultOpen {
    /** The caller now owns [vaultKey] and must destroy it. */
    public class Opened(public val vaultKey: Secret, public val contents: VaultContents) : VaultOpen

    /** A wrong passphrase or an edited file: they cannot be told apart. */
    public data object Unopenable : VaultOpen
}
