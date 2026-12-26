package com.passmanager.crypto.hash

/**
 * SHA-256 from the platform.
 *
 * Needed by the link handshake, whose transcript hash and key schedule are defined in terms
 * of the hash the protocol name declares. The composition — what gets hashed, in what order
 * — is shared; the compression function is the platform's, as for HMAC and AES: `MessageDigest`
 * on the JVM and Android, `CC_SHA256` on Apple.
 *
 * Not part of this module's public surface beyond this function, and not a general-purpose
 * hashing facility: a caller reaching for a bare hash is usually about to build a MAC or a
 * KDF, and both exist here already with their domain separation decided.
 */
public fun sha256(data: ByteArray): ByteArray = platformSha256(data)

/** The platform's SHA-256. Only [sha256] calls it. */
internal expect fun platformSha256(data: ByteArray): ByteArray

public const val Sha256Length: Int = 32
