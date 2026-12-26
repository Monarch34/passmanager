package com.passmanager.crypto

import com.passmanager.crypto.random.secureRandomBytes

/**
 * Key or password bytes: never printed, compared in constant time, erased by [destroy].
 *
 * A function given a `Secret` borrows it; whoever created it erases it.
 */
public class Secret private constructor(private val bytes: ByteArray) : AutoCloseable {

    private var destroyed = false

    public val size: Int get() = bytes.size

    public val isDestroyed: Boolean get() = destroyed

    /** [block] gets the live array, not a copy: it must not keep or modify it. */
    public fun <R> reveal(block: (ByteArray) -> R): R {
        check(!destroyed) { "this secret was destroyed" }
        return block(bytes)
    }

    /**
     * A copy the caller must erase. Not named `copy…`: Objective-C reads that prefix as a
     * memory-management family, and Kotlin/Native renames the method.
     */
    public fun toByteArray(): ByteArray = reveal { it.copyOf() }

    /** Overwrites the bytes. Safe to call twice. */
    public fun destroy() {
        if (!destroyed) {
            bytes.wipe()
            destroyed = true
        }
    }

    override fun close(): Unit = destroy()

    override fun toString(): String =
        if (destroyed) "Secret(destroyed)" else "Secret(${bytes.size} bytes)"

    /** False once either side is destroyed: two wiped secrets are both all zero. */
    override fun equals(other: Any?): Boolean {
        if (this === other) return !destroyed
        if (other !is Secret) return false
        if (destroyed || other.destroyed) return false
        return constantTimeEquals(bytes, other.bytes)
    }

    /** Only the length: a hash of the contents would outlive [destroy]. */
    override fun hashCode(): Int = bytes.size

    public companion object {
        public fun random(size: Int): Secret = Secret(secureRandomBytes(size))

        /** Takes ownership of [bytes]: the caller must not touch the array afterwards. */
        public fun adopt(bytes: ByteArray): Secret = Secret(bytes)

        /** Copies [bytes]; the original stays the caller's to erase. */
        public fun of(bytes: ByteArray): Secret = Secret(bytes.copyOf())

        /** [text] itself cannot be erased, so keep it short-lived. */
        public fun ofUtf8(text: String): Secret = Secret(text.encodeToByteArray())
    }
}

/** Takes equally long wherever the arrays differ. The lengths are not secret. */
public fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var difference = 0
    for (i in a.indices) {
        difference = difference or (a[i].toInt() xor b[i].toInt())
    }
    return difference == 0
}

/** Erases key material. Copies made by a moving garbage collector are out of reach. */
public fun ByteArray.wipe() {
    fill(0)
}
