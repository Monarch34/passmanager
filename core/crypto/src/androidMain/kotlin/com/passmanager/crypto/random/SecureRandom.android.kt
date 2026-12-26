package com.passmanager.crypto.random

import java.security.SecureRandom

/** Not `getInstanceStrong()`, which can block while the user waits. */
internal actual fun platformSecureRandomBytes(size: Int): ByteArray =
    ByteArray(size).also(SecureRandom()::nextBytes)
