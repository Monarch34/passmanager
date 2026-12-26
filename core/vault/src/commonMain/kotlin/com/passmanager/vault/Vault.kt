package com.passmanager.vault

import com.passmanager.crypto.Secret
import com.passmanager.crypto.hash.sha256
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.kdf.hkdfSha256
import com.passmanager.domain.password.PassphrasePolicy
import com.passmanager.domain.password.PassphraseTooShort
import com.passmanager.format.PmVault
import com.passmanager.format.VaultContents
import com.passmanager.format.VaultOpen
import com.passmanager.format.VaultParse

/** How opening a vault turned out. Mirrors the container's own outcomes rather than flattening them. */
public sealed interface UnlockResult {
    public class Unlocked(public val session: VaultSession) : UnlockResult

    /**
     * The key opened the vault, but it is an older copy than this device last opened
     * ([generation] below [remembered], ADR-0014 §3). Nothing has been written or swept, and
     * nothing will be until the owner answers: [open] to use this copy, or [keepLocked].
     * Reported only to a caller that passed a [FreshnessRecord].
     */
    public class Older internal constructor(
        private val session: VaultSession,
        public val generation: Long,
        public val remembered: Long,
    ) : UnlockResult {
        /**
         * Opens this copy: the device remembers it as the newest from now on, and this session
         * sweeps no attachments, so those of the items this copy lacks stay on disk.
         */
        public fun open(): VaultSession {
            session.openAsOlderCopy()
            return session
        }

        /** Leaves the vault locked: the key is destroyed and nothing was written. */
        public fun keepLocked() {
            session.lock()
        }
    }

    /**
     * The passphrase was wrong, or the file was edited. Indistinguishable by design, and
     * reporting them as one is the point.
     */
    public data object WrongPassphrase : UnlockResult

    /** Provably broken, proved without a key. */
    public data class Damaged(public val what: String, public val offset: Int) : UnlockResult

    /** Written by a version this build cannot read. */
    public data class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : UnlockResult

    public data object NotAVault : UnlockResult

    public data object NoVault : UnlockResult
}

public object Vault {

    /**
     * Deletes a vault and everything that belongs to it.
     *
     * The only honest answer to a forgotten passphrase, and shared because the two
     * applications had drifted: iOS erased the attachments and Android did not, so "delete
     * this vault" left every scan the owner had ever attached sitting on the device — sealed,
     * unopenable, and permanent, since nothing would ever point at them again to sweep them
     * up. A deletion that leaves the data behind is not a deletion.
     *
     * A file that will not go leaves the vault as it was, attachments and all: the caller asks
     * whether there still is one.
     *
     * What each platform still owns is its own second way in: a key in the Android Keystore
     * or the iOS Keychain is not this module's to reach, and must be removed by the caller,
     * or it outlives the vault it opens.
     */
    public fun destroy(store: VaultFileStore, blobs: BlobFileStore): Unit = store.inTurn {
        store.delete()
        if (!store.exists()) {
            for (id in blobs.list()) blobs.delete(id)
            blobs.sweepUnfinished()
        }
    }

    /**
     * Creates a vault and leaves it open. [passphrase] is held to [PassphrasePolicy.MinLength]
     * before anything is written (ADR-0012).
     */
    @Throws(PassphraseTooShort::class)
    public fun create(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
    ): VaultSession = create(store, blobs, passphrase, parameters, freshness = null)

    /** [create], remembering the new vault's generation in [freshness] (ADR-0014). */
    @Throws(PassphraseTooShort::class)
    public fun create(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        parameters: Argon2Parameters,
        freshness: FreshnessRecord?,
    ): VaultSession {
        PassphrasePolicy.require(passphrase)
        // The first write is generation 1, like every write after it: one past what was there.
        val file = PmVault.create(VaultContents().withGeneration(1), passphrase, parameters)
        store.inTurn { store.write(file) }
        // Opened by reading back what was just written rather than by assuming. This is the
        // only place the writer and the reader are checked against each other on a real
        // device, and a vault that cannot be reopened is worth finding out about now.
        return when (val result = open(store, blobs, passphrase, freshness)) {
            is UnlockResult.Unlocked -> result.session
            else -> error("a vault written here could not be reopened: $result")
        }
    }

    /**
     * Opens a vault with the key itself, for the unlock paths where no passphrase was ever
     * typed — a keystore or a biometric gate holding a copy of it.
     *
     * The file is still parsed and its body still authenticated. This replaces the
     * derivation, not the verification, so a damaged or edited vault fails here exactly as
     * it does on the passphrase path. On success the session takes ownership of [vaultKey].
     */
    public fun unlockWithVaultKey(
        store: VaultFileStore,
        blobs: BlobFileStore,
        vaultKey: Secret,
    ): UnlockResult = openWithKey(store, blobs, vaultKey, freshness = null)

    /**
     * [unlockWithVaultKey], checked against what this device remembers: an older copy is
     * [UnlockResult.Older], not [UnlockResult.Unlocked] (ADR-0014 §3). On [UnlockResult.Older]
     * the result owns [vaultKey] as a session would.
     */
    public fun unlockWithVaultKey(
        store: VaultFileStore,
        blobs: BlobFileStore,
        vaultKey: Secret,
        freshness: FreshnessRecord,
    ): UnlockResult = openWithKey(store, blobs, vaultKey, freshness)

    public fun unlock(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
    ): UnlockResult = open(store, blobs, passphrase, freshness = null)

    /** [unlock], checked against what this device remembers (ADR-0014 §3). */
    public fun unlock(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        freshness: FreshnessRecord,
    ): UnlockResult = open(store, blobs, passphrase, freshness)

    /**
     * A vault's identity for a [FreshnessRecord]: 16 bytes derived from its key, hex. The key
     * never changes, so neither does this, across passphrase changes; and it says nothing
     * about the key.
     */
    internal fun idOf(vaultKey: Secret): String =
        hkdfSha256(vaultKey, ByteArray(0), VaultIdContext, 16).use { id ->
            id.reveal { bytes -> bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') } }
        }

    private val VaultIdContext = "pmv2 vault id".encodeToByteArray()

    private fun openWithKey(
        store: VaultFileStore,
        blobs: BlobFileStore,
        vaultKey: Secret,
        freshness: FreshnessRecord?,
    ): UnlockResult = open(store, blobs, freshness) { sealed ->
        sealed.openWithVaultKey(vaultKey)?.let { VaultOpen.Opened(vaultKey, it) } ?: VaultOpen.Unopenable
    }

    private fun open(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        freshness: FreshnessRecord?,
    ): UnlockResult = open(store, blobs, freshness) { it.openWithPassphrase(passphrase) }

    private fun open(
        store: VaultFileStore,
        blobs: BlobFileStore,
        freshness: FreshnessRecord?,
        unseal: (VaultParse.Sealed) -> VaultOpen,
    ): UnlockResult {
        if (!store.exists()) return UnlockResult.NoVault
        val here = Opening(store, blobs, freshness, unseal)
        return if (store is VaultKeptTwice) here.eitherOf(store) else here.open(store.read())
    }

    private class Opening(
        private val store: VaultFileStore,
        private val blobs: BlobFileStore,
        private val freshness: FreshnessRecord?,
        private val unseal: (VaultParse.Sealed) -> VaultOpen,
    ) {
        /**
         * The main file, or its copy when that one does not open (R-VAULT-19). A wrong passphrase
         * looks like a damaged file, but then the copy is the same and is not tried.
         */
        fun eitherOf(store: VaultKeptTwice): UnlockResult {
            val main = store.readOrNull()
            val result = try {
                main?.let { open(it) }
            } catch (e: Throwable) {
                // A damaged cost can ask for more memory than there is.
                if (store.inPlaceOf(main) == null) throw e
                null
            }
            if (main != null) {
                if (result is UnlockResult.Unlocked) store.renewCopy(main)
                if (result is UnlockResult.Unlocked || result is UnlockResult.Older) return result
                if (result is UnlockResult.Unsupported && !store.onlyCalledNewer(main)) return result
            }
            val copy = store.inPlaceOf(main) ?: return result ?: open(store.read())
            val second = open(copy, fromCopy = { store.repair(main, copy) })
            // What a whole copy answers is what there is to say: "damaged" would send an owner who
            // mistyped off to delete it.
            val whole = second !is UnlockResult.Damaged && second !is UnlockResult.NotAVault
            return if (result == null || whole) second else result
        }

        /** [bytes] as an unlock result. [fromCopy] puts them in the main file's place once they are what is used. */
        fun open(bytes: ByteArray, fromCopy: (() -> Unit)? = null): UnlockResult =
            when (val parsed = PmVault.parse(bytes)) {
                is VaultParse.Sealed -> when (val opened = unseal(parsed)) {
                    is VaultOpen.Opened -> opened(
                        VaultSession(store, blobs, opened.vaultKey, opened.contents, sha256(bytes), freshness, fromCopy),
                        freshness,
                    )
                    VaultOpen.Unopenable -> UnlockResult.WrongPassphrase
                }
                is VaultParse.Damaged -> UnlockResult.Damaged(parsed.what, parsed.offset)
                is VaultParse.Unsupported ->
                    UnlockResult.Unsupported(parsed.container, parsed.schema, parsed.minSchema)
                VaultParse.NotAVault -> UnlockResult.NotAVault
            }
    }

    /**
     * [session] as an unlock result: [UnlockResult.Older] when its generation is below what
     * [freshness] remembers, and nothing is recorded until the owner answers; otherwise
     * [UnlockResult.Unlocked], and the device remembers what it opened.
     */
    private fun opened(session: VaultSession, freshness: FreshnessRecord?): UnlockResult {
        val generation = session.generationOnOpen
        val remembered = freshness?.highest(session.vaultId)
        if (remembered != null && generation < remembered) {
            return UnlockResult.Older(session, generation, remembered)
        }
        session.adopt()
        return UnlockResult.Unlocked(session)
    }
}

