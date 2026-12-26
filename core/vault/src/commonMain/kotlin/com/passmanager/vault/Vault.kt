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

public sealed interface UnlockResult {
    public class Unlocked(public val session: VaultSession) : UnlockResult

    /**
     * An older copy than this device last opened (ADR-0014 §3). Nothing is written or swept until the
     * owner answers with [open] or [keepLocked]. Only with a [FreshnessRecord].
     */
    public class Older internal constructor(
        private val session: VaultSession,
        public val generation: Long,
        public val remembered: Long,
    ) : UnlockResult {
        /** Remembers this copy as the newest. Never sweeps attachments: it may lack their items. */
        public fun open(): VaultSession {
            session.openAsOlderCopy()
            return session
        }

        /** Destroys the key; nothing was written. */
        public fun keepLocked() {
            session.lock()
        }
    }

    /** A wrong passphrase or an edited file: they cannot be told apart. */
    public data object WrongPassphrase : UnlockResult

    /** Provably broken, without a key. */
    public data class Damaged(public val what: String, public val offset: Int) : UnlockResult

    /** Written by a version this build cannot read. */
    public data class Unsupported(public val container: Int, public val schema: Int, public val minSchema: Int) : UnlockResult

    public data object NotAVault : UnlockResult

    public data object NoVault : UnlockResult
}

public object Vault {

    /**
     * Deletes a vault and its attachments. If the vault file will not go, the attachments stay too:
     * check whether it still exists.
     *
     * The caller must also remove any copy of the key in a platform keystore.
     */
    public fun destroy(store: VaultFileStore, blobs: BlobFileStore): Unit = store.inTurn {
        store.delete()
        if (!store.exists()) {
            for (id in blobs.list()) blobs.delete(id)
            blobs.sweepUnfinished()
        }
    }

    /** Leaves the vault open. [passphrase] is held to [PassphrasePolicy.MinLength] (ADR-0012). */
    @Throws(PassphraseTooShort::class)
    public fun create(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        parameters: Argon2Parameters = Argon2Parameters.Default,
    ): VaultSession = create(store, blobs, passphrase, parameters, freshness = null)

    /** Also remembers the new vault's generation in [freshness] (ADR-0014). */
    @Throws(PassphraseTooShort::class)
    public fun create(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        parameters: Argon2Parameters,
        freshness: FreshnessRecord?,
    ): VaultSession {
        PassphrasePolicy.require(passphrase)
        val file = PmVault.create(VaultContents().withGeneration(1), passphrase, parameters)
        store.inTurn { store.write(file) }
        // Read back rather than assumed: a vault that does not reopen has to be found out now.
        return when (val result = open(store, blobs, passphrase, freshness)) {
            is UnlockResult.Unlocked -> result.session
            else -> error("a vault written here could not be reopened: $result")
        }
    }

    /**
     * For a key held by a keystore or a biometric gate. The body is still authenticated.
     * On success the session owns [vaultKey].
     */
    public fun unlockWithVaultKey(
        store: VaultFileStore,
        blobs: BlobFileStore,
        vaultKey: Secret,
    ): UnlockResult = openWithKey(store, blobs, vaultKey, freshness = null)

    /** May also answer [UnlockResult.Older] (ADR-0014 §3), which then owns [vaultKey]. */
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

    /** May also answer [UnlockResult.Older] (ADR-0014 §3). */
    public fun unlock(
        store: VaultFileStore,
        blobs: BlobFileStore,
        passphrase: Secret,
        freshness: FreshnessRecord,
    ): UnlockResult = open(store, blobs, passphrase, freshness)

    /** For a [FreshnessRecord]: derived from the key, which it does not reveal and which never changes. */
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
         * The main file, or its copy when that one does not open (R-VAULT-19). A wrong passphrase looks
         * like a damaged file, but then the copy is the same and is not tried.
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
            // Prefer what a whole copy answers: "damaged" would make an owner who mistyped delete it.
            val whole = second !is UnlockResult.Damaged && second !is UnlockResult.NotAVault
            return if (result == null || whole) second else result
        }

        /** [fromCopy] puts [bytes] in the main file's place once they are what is used. */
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

    /** An older copy records nothing until the owner answers. */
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

