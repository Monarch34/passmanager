package com.passmanager.crypto.mac

/** [key] must not be empty: the JCA refuses that and CommonCrypto does not. */
internal expect fun platformHmacSha256(key: ByteArray, message: ByteArray): ByteArray
