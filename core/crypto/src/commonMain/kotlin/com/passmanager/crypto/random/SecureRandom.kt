package com.passmanager.crypto.random

/** From the platform's own generator. The caller erases the result. */
public fun secureRandomBytes(size: Int): ByteArray {
    require(size > 0) { "requested $size random bytes; size must be positive" }
    require(size <= MAX_REQUEST) {
        "requested $size random bytes; the largest single request is $MAX_REQUEST"
    }
    return platformSecureRandomBytes(size)
}

/** Stops an unchecked length from becoming a huge allocation. */
private const val MAX_REQUEST = 1 shl 20

/** Only [secureRandomBytes] calls it, after checking the size. */
internal expect fun platformSecureRandomBytes(size: Int): ByteArray
