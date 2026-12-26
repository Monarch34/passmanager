package com.passmanager.crypto.random

import java.security.SecureRandom

/** Not `getInstanceStrong()`: on Linux it can block on `/dev/random` while the user waits. */
internal actual fun platformSecureRandomBytes(size: Int): ByteArray =
    ByteArray(size).also(SecureRandom()::nextBytes)
