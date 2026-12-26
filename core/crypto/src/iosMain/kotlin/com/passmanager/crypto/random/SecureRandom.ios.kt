package com.passmanager.crypto.random

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

/** The status is checked: a failure does not throw and would leave a key of all zeros. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformSecureRandomBytes(size: Int): ByteArray {
    val out = ByteArray(size)
    val status = out.usePinned { pinned ->
        SecRandomCopyBytes(kSecRandomDefault, size.convert(), pinned.addressOf(0))
    }
    check(status == errSecSuccess) {
        "SecRandomCopyBytes could not produce $size bytes (OSStatus $status)"
    }
    return out
}
