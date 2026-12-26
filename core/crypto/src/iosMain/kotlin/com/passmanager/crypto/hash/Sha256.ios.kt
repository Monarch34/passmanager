package com.passmanager.crypto.hash

import com.passmanager.crypto.usePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformSha256(data: ByteArray): ByteArray {
    val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
    data.usePointer { bytes ->
        digest.usePointer { out ->
            // The parameter is `unsigned char *`; the buffer is a `Byte` pointer.
            CC_SHA256(bytes, data.size.convert(), out.reinterpret<UByteVar>())
        }
    }
    return digest
}
