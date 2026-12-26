package com.passmanager.crypto.mac

import com.passmanager.crypto.usePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCHmacAlgSHA256

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformHmacSha256(key: ByteArray, message: ByteArray): ByteArray {
    val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
    key.usePointer { keyBytes ->
        message.usePointer { messageBytes ->
            digest.usePointer { out ->
                CCHmac(
                    kCCHmacAlgSHA256,
                    keyBytes, key.size.convert(),
                    messageBytes, message.size.convert(),
                    out,
                )
            }
        }
    }
    return digest
}
