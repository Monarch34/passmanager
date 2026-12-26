package com.passmanager.crypto.aead

import com.passmanager.crypto.usePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCOptionECBMode
import platform.CoreCrypto.kCCSuccess
import platform.posix.size_tVar

/**
 * AES-256-GCM on Apple: CommonCrypto's AES block inside the common [GcmConstruction].
 *
 * Apple exposes no complete AES-GCM that Kotlin can call. Every AES block here is Apple's;
 * the counter arithmetic, the authenticator and the framing are [GcmConstruction]'s, which
 * the JVM tests against NIST's vectors and its own GCM (ADR-0015). What only a Mac can test
 * is this file: the call into CommonCrypto.
 */
@OptIn(ExperimentalForeignApi::class)
private val AppleGcm = GcmConstruction(::encryptBlocks)

internal actual fun platformAesGcmSeal(
    key: ByteArray,
    nonce: ByteArray,
    plaintext: ByteArray,
    associatedData: ByteArray,
): ByteArray = AppleGcm.seal(key, nonce, plaintext, associatedData)

internal actual fun platformAesGcmOpen(
    key: ByteArray,
    nonce: ByteArray,
    sealed: ByteArray,
    associatedData: ByteArray,
): ByteArray? = AppleGcm.open(key, nonce, sealed, associatedData)

/**
 * AES over whole blocks with no chaining and no padding — the raw block cipher, which is
 * all GCM needs from it. ECB is unsafe as a mode and is not being used as one here: every
 * block encrypted through this function is a distinct counter value, the zero block for the
 * hash subkey, or the initial counter for the tag's mask.
 */
@OptIn(ExperimentalForeignApi::class)
private fun encryptBlocks(key: ByteArray, input: ByteArray): ByteArray {
    val output = ByteArray(input.size)
    memScoped {
        val produced = alloc<size_tVar>()
        val status = key.usePointer { keyBytes ->
            input.usePointer { inputBytes ->
                output.usePointer { outputBytes ->
                    CCCrypt(
                        kCCEncrypt,
                        kCCAlgorithmAES,
                        kCCOptionECBMode,
                        keyBytes, key.size.convert(),
                        null,
                        inputBytes, input.size.convert(),
                        outputBytes, output.size.convert(),
                        produced.ptr,
                    )
                }
            }
        }
        // Checked rather than assumed, for the same reason the random generator checks its
        // status: the failure mode is a buffer of zeros that every caller would treat as
        // ciphertext.
        check(status == kCCSuccess) { "CCCrypt(AES-ECB) failed with status $status" }
        check(produced.value.toInt() == output.size) {
            "CCCrypt(AES-ECB) wrote ${produced.value} bytes, expected ${output.size}"
        }
    }
    return output
}
