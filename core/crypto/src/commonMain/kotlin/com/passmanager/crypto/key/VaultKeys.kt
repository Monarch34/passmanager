package com.passmanager.crypto.key

import com.passmanager.crypto.Secret
import com.passmanager.crypto.aead.AesGcm
import com.passmanager.crypto.kdf.Argon2Parameters
import com.passmanager.crypto.kdf.argon2id
import com.passmanager.crypto.random.secureRandomBytes

/**
 * A random vault key encrypts the contents; a key derived from the passphrase encrypts only the
 * vault key. Another way in, such as biometrics, is another wrapped copy of the same vault key.
 */
public object VaultKeys {

    public const val VaultKeySize: Int = AesGcm.KeySize

    public const val SaltSize: Int = 16

    /** Nonce, sealed key, tag. */
    public const val WrappedSize: Int = AesGcm.NonceSize + VaultKeySize + AesGcm.TagSize

    public fun generateVaultKey(): Secret = Secret.random(VaultKeySize)

    public fun generateSalt(): ByteArray = secureRandomBytes(SaltSize)

    /**
     * @param pepper a value held outside the vault file, so that a stolen file alone cannot be guessed
     *   at. The vault then opens on no other device: whoever sets one must offer a way back in.
     */
    public fun deriveKeyEncryptionKey(
        passphrase: Secret,
        salt: ByteArray,
        parameters: Argon2Parameters,
        pepper: Secret? = null,
    ): Secret = argon2id(
        password = passphrase,
        salt = salt,
        parameters = parameters,
        tagLength = AesGcm.KeySize,
        pepper = pepper,
    )

    /** Draws a fresh nonce on every call and stores it in front. */
    public fun wrap(keyEncryptionKey: Secret, vaultKey: Secret): ByteArray {
        require(vaultKey.size == VaultKeySize) {
            "vault key is ${vaultKey.size} bytes; expected $VaultKeySize"
        }
        val nonce = secureRandomBytes(AesGcm.NonceSize)
        return nonce + AesGcm.seal(keyEncryptionKey, nonce, vaultKey, WrapContext)
    }

    /** Null for a wrong key, damage or tampering: they cannot be told apart. */
    public fun unwrap(keyEncryptionKey: Secret, wrapped: ByteArray): Secret? {
        if (wrapped.size != WrappedSize) return null
        val nonce = wrapped.copyOfRange(0, AesGcm.NonceSize)
        val sealed = wrapped.copyOfRange(AesGcm.NonceSize, wrapped.size)
        return AesGcm.open(keyEncryptionKey, nonce, sealed, WrapContext)
    }

    /** Stops a blob sealed for another purpose from being unwrapped as a vault key. */
    private val WrapContext = "passmanager.vault-key.v2".encodeToByteArray()
}
