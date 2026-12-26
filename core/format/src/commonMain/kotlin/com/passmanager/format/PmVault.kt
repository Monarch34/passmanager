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
 * The `.pmvault` container: one grammar, used both for the vault on the device and for a
 * file handed to another device.
 *
 * ```
 * descriptor   31 bytes, plaintext, and verbatim the body's associated data
 * wrap block   slot count, then one length-prefixed slot per way in — not in any tag
 * records      to end of file: type u8 || length u32be || payload
 * ```
 *
 * The payload's shape belongs to the record type. Type 1, the item body, is
 * `nonce[12] || sealed`. Type 2 is a whole attachment — a `.pmb` file, framed and sealed by
 * [PmBlob] — carried verbatim, because an export that leaves the attachments behind is not a
 * copy of the vault.
 *
 * ### Why records rather than one seal over the whole file
 *
 * `AesGcm` takes and returns whole arrays on every target, and no streaming authenticated
 * cipher is reachable from Kotlin on Apple. Sealing an entire export in one call would mean
 * holding it and its ciphertext in memory at once, which fails on a phone as soon as
 * attachments are involved — and an export carries every attachment in the vault, so that is
 * not a hypothetical.
 *
 * Chunking *inside* a record is deliberately refused: it needs an index and an
 * end-of-stream marker inside every chunk's associated data, or an attacker can splice and
 * truncate without failing a tag. Framing at the record level and capping each record
 * achieves the same thing with nothing to get wrong.
 *
 * ### A short file is not a wrong passphrase
 *
 * GCM detects truncation and is structurally incapable of explaining it, which is why
 * version 1 had to tell users "the passphrase is wrong or the file is corrupted" and leave
 * them to guess. Record lengths fix that without a header field and without a key: a record
 * declaring more bytes than remain proves the file is short. So [parse] can return
 * [VaultParse.Damaged] with an offset, and only a genuine authentication failure reaches the
 * deliberately ambiguous [VaultOpen.Unopenable].
 */
public object PmVault {

    /** The one record holding the item body. Exactly one appears in a vault. */
    internal const val RecordItemBody = 1

    /**
     * An attachment, whole, exactly as [PmBlob] wrote it.
     *
     * A vault on a device has none of these — its attachments are separate files, so that
     * attaching a scan does not rewrite every password. An export has one per attachment,
     * because a file that has to be carried somewhere cannot be a directory.
     *
     * The content is not re-encrypted on the way in. [PmBlob.rewrap] changes only the sixty
     * bytes that wrap the attachment's own key, which is what wrapping rather than deriving
     * that key bought.
     */
    internal const val RecordAttachment = 2

    /** Each record carries its own nonce, so no two are ever sealed under the same one. */
    private const val RecordHeaderSize = 1 + 4

    /**
     * Domain separation for the body key. The vault key itself is never used as an AES key;
     * every purpose derives its own, so a weakness in one cannot be carried to another.
     */
    private val BodyKeyContext = "passmanager.vault-body.v2".encodeToByteArray()

    /** A single record is capped so a corrupt length cannot become a vast allocation. */
    private const val MaxRecordSize = 64 * 1024 * 1024

    /**
     * And the count is capped for the same reason at one level up: a record header is five
     * bytes, so without this a crafted file of a few megabytes could ask a reader to hold
     * millions of entries before any of them is examined.
     */
    public const val MaxAttachmentRecords: Int = 4096

    /**
     * Of every type together, the ones this version steps over included: they cost a read each,
     * and a file on disk has room for hundreds of millions of empty ones.
     */
    private const val MaxRecords = 2 * MaxAttachmentRecords

    // ── Reading ─────────────────────────────────────────────────────────────

    /**
     * Reads the structure of a file without any key. Every outcome except
     * [VaultParse.Sealed] is knowable before a passphrase is asked for, which is what lets
     * the application say something true instead of blaming the passphrase.
     */
    public fun parse(bytes: ByteArray): VaultParse = parse(BytesSource(bytes))

    /** The same, for a file that is not in memory: only its body is read into it. */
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
                // The truncation check, and the reason no header field is needed for it.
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
            // Records of unknown type are stepped over, not rejected: that is what the
            // length prefix is for, and it is how a later version adds one.
            offset = payloadStart + length.toInt()
        }

        if (body == null) return VaultParse.Damaged("no item body", source.size)
        return VaultParse.Sealed(descriptor, slots, body, head, attachments)
    }

    // ── Writing ─────────────────────────────────────────────────────────────

    /**
     * Frames an already-sealed set of keys and an item body into a file.
     *
     * Deriving keys and wrapping them is `VaultKeys`' job and stays there; this only decides
     * layout. The separation is what lets an export and an on-device vault share one writer
     * while differing in the only way that matters — which key their body is sealed under.
     */
    public fun write(
        descriptor: VaultDescriptor,
        slots: List<WrapSlot>,
        contents: VaultContents,
        vaultKey: Secret,
    ): ByteArray {
        require(slots.isNotEmpty() && slots.size <= WrapSlot.MaxSlots) {
            "a vault carries 1..${WrapSlot.MaxSlots} slots, not ${slots.size}"
        }

        // A file this code writes holds this code's body, so it says so, even when the
        // descriptor came from a file an older writer made. A newer writer's higher number is
        // kept: its members are preserved, so the body is still what it described.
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

    /**
     * The whole of creating a vault from a passphrase: draw a key, derive a wrapping key,
     * wrap, frame.
     *
     * @param pepper an optional value held outside the file — a keystore-backed secret — so
     *   that a stolen copy cannot be attacked offline at all. A file written with one can
     *   only be opened on the device that holds it, which is why anything enabling it must
     *   also offer a way back in.
     */
    public fun create(
        contents: VaultContents,
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
        pepper: Secret? = null,
    ): ByteArray = create(passphrase, parameters, pepper) { seal, _ -> seal(contents) }

    /**
     * [create] for a backup, which carries the vault's attachments: handed to [out] a piece at a
     * time, because together they can be larger than the memory there is.
     *
     * [carried] names them, and goes into the body as the manifest: it is the only thing binding
     * the set of attachment records to the body's tag. It is asked once the key is derived, so
     * that opening attachments to answer it does not break up the memory the derivation needs in
     * one piece, which on a phone is most of what there is. [attachment] then gives each, a whole
     * `.pmb` file wrapped under the key it is handed. That key is borrowed for the call; it must
     * not be retained.
     *
     * The body first, always. A reader that runs out of file still knows what the vault held.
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

    // ── Internals shared by both directions ─────────────────────────────────

    /**
     * The same vault, opened by a different passphrase.
     *
     * The vault key is untouched, which is the two-key model doing the job it exists for:
     * every other way in holds a copy of that key, so a biometric slot and a keystore-held
     * copy keep working across a passphrase change without being re-registered.
     *
     * What is *not* free is the body. A fresh salt is drawn — reusing the old one would let
     * work done against the previous passphrase carry over to the new one — and the salt
     * lives in the descriptor, which is verbatim the body's associated data. So the body is
     * re-sealed too: sixty bytes of wrapped key plus tens of kilobytes of items, rather than
     * the sixty bytes alone that [VaultKeys]' summary implies. Still not the megabytes a
     * single-key design would re-encrypt, and attachments are not touched at all.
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
     * The slow half of [rekey]: a fresh salt and the key derived from [passphrase] with it.
     *
     * Split off so that a caller can derive without holding the vault's lock, then read what
     * is on disk and [PreparedRekey.seal] it while holding the lock (ADR-0006 §2). The caller
     * must [PreparedRekey.destroy] the result.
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

    /**
     * The body's plaintext: a length, then the JSON, then padding ([SecretBody.encode]).
     *
     * The reader takes exactly as many bytes as the length names and ignores anything after
     * it, so files from before the padding open here and padded ones open in older versions.
     */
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

/**
 * A new passphrase's key, derived and waiting to seal a vault: [PmVault.deriveRekey]'s result.
 *
 * Holds the key-encryption key until [destroy]. [seal] is cheap — one key wrap and one body
 * seal — so it can run under a lock that the derivation must not hold.
 */
public class PreparedRekey internal constructor(
    private val descriptor: VaultDescriptor,
    private val keyEncryptionKey: Secret,
) {
    /** [contents] sealed under [vaultKey], with the vault key wrapped for the new passphrase. */
    public fun seal(contents: VaultContents, vaultKey: Secret): ByteArray {
        val wrapped = VaultKeys.wrap(keyEncryptionKey, vaultKey)
        return PmVault.write(descriptor, listOf(WrapSlot.passphrase(wrapped)), contents, vaultKey)
    }

    public fun destroy() {
        keyEncryptionKey.destroy()
    }
}

/**
 * What a vault holds once it is open.
 *
 * The preserved members are not a constructor parameter. They are a `JsonObject`, which
 * belongs to the serialisation library rather than to this module's surface, and a public
 * constructor mentioning it would drag that library into the Swift framework's public API —
 * where it would appear as a type Swift can neither build nor read. A caller constructs
 * contents from items; carrying unknown members forward is this module's business.
 */
public class VaultContents private constructor(
    public val items: List<VaultItem>,
    public val deletions: List<VaultBody.Deletion>,
    /** Only ever non-empty in an export. See [VaultBody.attachments]. */
    public val attachments: List<String>,
    internal val preserved: JsonObject,
    /** How many times the vault has been written. See [VaultBody.generation]. */
    public val generation: Long,
) {
    public constructor(
        items: List<VaultItem> = emptyList(),
        deletions: List<VaultBody.Deletion> = emptyList(),
        attachments: List<String> = emptyList(),
    ) : this(items, deletions, attachments, JsonObject(emptyMap()), 0)

    /** Keeps [preserved] across an edit, so re-saving does not drop a newer writer's fields. */
    public fun withItems(items: List<VaultItem>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /** The same contents, numbered [generation]. Only a write sets it (ADR-0014). */
    public fun withGeneration(generation: Long): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /**
     * The same, for an edit that also changes what has been deleted.
     *
     * Separate from [withItems] rather than folded into it, because every caller that moves
     * items around must not have to think about tombstones, and the one caller that does
     * must say so.
     */
    public fun with(items: List<VaultItem>, deletions: List<VaultBody.Deletion>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /**
     * The same contents, naming the attachments a file carries.
     *
     * Used when writing an export and nowhere else: a vault on a device keeps its
     * attachments as separate files, and a manifest there would be a second copy of a
     * directory listing that is guaranteed to drift out of step with it.
     */
    public fun withAttachments(attachments: List<String>): VaultContents =
        VaultContents(items, deletions, attachments, preserved, generation)

    /**
     * Takes on the members [other] carries that nothing here understands — but only if there
     * are none here already.
     *
     * All or nothing, deliberately. Merging the two sets key by key would assemble a body
     * that neither writer produced: the members a future version adds will mean something
     * together, and half of one writer's set beside half of another's is a combination no
     * version has ever seen or tested. Keeping one side whole means the body is always
     * something some writer actually wrote.
     *
     * The local set wins when there is one, because this device is the copy that stays.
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

/** The outcome of reading a file's structure, before any key is involved. */
public sealed interface VaultParse {

    /** Structurally sound. Opening it is a separate step that needs a key. */
    public class Sealed internal constructor(
        public val descriptor: VaultDescriptor,
        public val slots: List<WrapSlot>,
        private val bodyRecord: ByteArray,
        private val associatedData: ByteArray,
        /**
         * The attachments this file carries, still sealed and still in it. Empty for a vault on a
         * device, where they are separate files.
         *
         * Their identifiers are readable without a key: a `.pmb` file's is in its first twenty-one
         * bytes, and nothing else about it is. The manifest inside the body is what says
         * whether this is the set the writer put here.
         */
        public val attachments: List<CarriedAttachment>,
    ) : VaultParse {

        /**
         * Derives a key from the passphrase, tries the slots that could accept it, and opens
         * the body.
         *
         * Slots are filtered by kind *before* being tried. Trying every slot blindly would
         * mean one full Argon2 derivation per slot on every wrong passphrase, which turns a
         * typo into several seconds and hands an attacker a way to make the device do more
         * work than they do.
         */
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

        /**
         * Opens the body with the vault key directly — the path a biometric or keystore
         * unlock takes, where no passphrase was ever entered.
         */
        public fun openWithVaultKey(vaultKey: Secret): VaultContents? {
            val nonce = bodyRecord.copyOfRange(0, AesGcm.NonceSize)
            val sealed = bodyRecord.copyOfRange(AesGcm.NonceSize, bodyRecord.size)
            return PmVault.bodyKey(vaultKey).use { key ->
                // The decrypted body is erased on the way out of this scope, including when
                // parsing throws. It holds every password in the vault in the clear.
                AesGcm.open(key, nonce, sealed, associatedData)
                    ?.use { plain -> plain.reveal(PmVault::parsePlaintext) }
            }
        }
    }

    /**
     * Written by a version this one cannot read. Reported with the numbers so the
     * application can say which, rather than calling a newer file corrupt.
     */
    public data class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : VaultParse

    /** Provably broken, with no key required to prove it. */
    public data class Damaged(public val what: String, public val offset: Int) : VaultParse

    /** Not a vault at all — the magic does not match. */
    public data object NotAVault : VaultParse
}

public sealed interface VaultOpen {
    /** The caller now owns [vaultKey] and must destroy it. */
    public class Opened(public val vaultKey: Secret, public val contents: VaultContents) : VaultOpen

    /**
     * The passphrase was wrong, or the file was edited. These are indistinguishable, and
     * treating them as one outcome is the point: an application that claimed to know which
     * would be telling an attacker whether their forgery was structurally correct.
     */
    public data object Unopenable : VaultOpen
}
