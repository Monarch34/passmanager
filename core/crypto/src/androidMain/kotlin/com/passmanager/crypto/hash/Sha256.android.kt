package com.passmanager.crypto.hash

import java.security.MessageDigest

internal actual fun platformSha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)
