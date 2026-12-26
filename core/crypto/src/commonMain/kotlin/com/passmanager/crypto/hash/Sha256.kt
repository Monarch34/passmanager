package com.passmanager.crypto.hash

/** The platform's SHA-256. For a MAC or a key derivation use the functions made for them. */
public fun sha256(data: ByteArray): ByteArray = platformSha256(data)

internal expect fun platformSha256(data: ByteArray): ByteArray

public const val Sha256Length: Int = 32
