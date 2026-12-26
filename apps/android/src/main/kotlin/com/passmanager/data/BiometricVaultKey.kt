package com.passmanager.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The vault key, encrypted by a Keystore key that works only through a `CryptoObject` authenticated by a
 * strong biometric. Adding a fingerprint or a face destroys that key: somebody who knows the phone's PIN
 * could otherwise enrol their own finger. Without it the stored blob is inert.
 */
class BiometricVaultKey(private val context: Context) {

    private val blob = File(context.filesDir, "biometric.bin")

    enum class Availability { Ready, NotEnrolled, NoHardware, Unavailable }

    fun availability(): Availability =
        when (BiometricManager.from(context).canAuthenticate(Strong)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Availability.Ready
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Availability.NotEnrolled
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> Availability.NoHardware
            else -> Availability.Unavailable
        }

    fun isEnabled(): Boolean = blob.exists()

    /** With a new key, so that turning this off and on binds it to the biometrics enrolled now. */
    fun cipherForStoring(): Cipher {
        deleteKey()
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, createKey())
        return cipher
    }

    /**
     * Fails with [KeyPermanentlyInvalidatedException] when the key is gone for good (enrolment changed, or
     * the screen lock was removed), and then removes the blob. After any other failure the Keystore may
     * answer the next time, so nothing is removed.
     */
    fun cipherForLoading(): Result<Cipher> = runCatching {
        val stored = blob.readBytes()
        val key = loadKey()
        if (key == null || stored.size <= IvSize) throw KeyPermanentlyInvalidatedException()
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TagBits, stored, 0, IvSize))
        cipher
    }.onFailure { if (it is KeyPermanentlyInvalidatedException) remove() }

    /** The cipher must be one the system has authenticated. */
    fun store(cipher: Cipher, vaultKey: ByteArray) {
        val sealed = cipher.doFinal(vaultKey)
        // The Keystore generates the nonce and refuses a caller's.
        blob.writeBytes(cipher.iv + sealed)
    }

    fun load(cipher: Cipher): ByteArray {
        val stored = blob.readBytes()
        return cipher.doFinal(stored, IvSize, stored.size - IvSize)
    }

    fun remove() {
        blob.delete()
        deleteKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(Provider).apply { load(null) }

    private fun loadKey(): SecretKey? = keyStore().getKey(Alias, null) as? SecretKey

    private fun deleteKey() {
        runCatching { keyStore().deleteEntry(Alias) }
    }

    private fun createKey(): SecretKey {
        val builder = KeyGenParameterSpec.Builder(
            Alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            // Zero seconds: every use needs an authentication of its own.
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setUnlockedDeviceRequired(true)

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Provider)
        generator.init(builder.build())
        return generator.generateKey()
    }

    private companion object {
        const val Provider = "AndroidKeyStore"
        const val Alias = "passmanager.biometric.v2"
        const val Transformation = "AES/GCM/NoPadding"
        const val IvSize = 12
        const val TagBits = 128

        /** Not `DEVICE_CREDENTIAL`: whoever knows the phone's PIN must not get into the vault with it. */
        const val Strong = BiometricManager.Authenticators.BIOMETRIC_STRONG
    }
}
