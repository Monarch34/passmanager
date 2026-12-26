package com.passmanager.crypto.hash

import com.passmanager.crypto.usePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

/**
 * SHA-256 from CommonCrypto, for the reason the HMAC actual gives: CryptoKit is Swift-only
 * and unreachable from Kotlin/Native. `CC_SHA256` writes a fixed-size digest and cannot fail.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformSha256(data: ByteArray): ByteArray {
    val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
    data.usePointer { bytes ->
        digest.usePointer { out ->
            // The digest parameter is `unsigned char *`; the buffer is a `Byte` pointer.
            CC_SHA256(bytes, data.size.convert(), out.reinterpret<UByteVar>())
        }
    }
    return digest
}
