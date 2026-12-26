package com.passmanager.crypto.hash

import java.security.MessageDigest

/**
 * SHA-256 from the platform provider. The same code as the desktop actual and, as with the
 * other primitives, deliberately its own file: Conscrypt is a different implementation from
 * any desktop JRE's and is updated through Play system updates.
 */
internal actual fun platformSha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)
