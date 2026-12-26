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

/** Apple gives Kotlin AES but no AES-GCM, so CommonCrypto's AES runs inside [GcmConstruction]. */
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

/** AES of each block. ECB leaks nothing here: GCM only passes counter blocks and the zero block. */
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
        // Unchecked, a failure would hand back zeros that look like ciphertext.
        check(status == kCCSuccess) { "CCCrypt(AES-ECB) failed with status $status" }
        check(produced.value.toInt() == output.size) {
            "CCCrypt(AES-ECB) wrote ${produced.value} bytes, expected ${output.size}"
        }
    }
    return output
}
