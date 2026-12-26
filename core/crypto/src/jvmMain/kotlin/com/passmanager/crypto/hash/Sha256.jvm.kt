package com.passmanager.crypto.hash

import java.security.MessageDigest

/** SHA-256 from the JCA provider this JRE ships. */
internal actual fun platformSha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)
