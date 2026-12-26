package com.passmanager.crypto.aead

import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** No provider is named: the default, Conscrypt, is updated through Play and must stay in use. */
internal actual fun platformAesGcmSeal(
    key: ByteArray,
    nonce: ByteArray,
    plaintext: ByteArray,
    associatedData: ByteArray,
): ByteArray = cipher(Cipher.ENCRYPT_MODE, key, nonce, associatedData).doFinal(plaintext)

internal actual fun platformAesGcmOpen(
    key: ByteArray,
    nonce: ByteArray,
    sealed: ByteArray,
    associatedData: ByteArray,
): ByteArray? = try {
    cipher(Cipher.DECRYPT_MODE, key, nonce, associatedData).doFinal(sealed)
} catch (_: BadPaddingException) {
    // Nothing broader: a broken build must not look like a wrong passphrase.
    null
}

private fun cipher(
    mode: Int,
    key: ByteArray,
    nonce: ByteArray,
    associatedData: ByteArray,
): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(AesGcm.TagSize * 8, nonce))
    updateAAD(associatedData)
}
