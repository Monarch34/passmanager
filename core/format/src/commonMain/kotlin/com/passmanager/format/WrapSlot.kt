package com.passmanager.format

import com.passmanager.crypto.key.VaultKeys

/**
 * One way into the vault: a copy of the vault key wrapped under another key.
 *
 * The slots are not in the body's associated data, so one can change without sealing the body again.
 * Each authenticates itself: editing one only stops it opening. A reader skips a kind it does not
 * know.
 */
public class WrapSlot(public val kind: Int, public val body: ByteArray) {

    init {
        require(kind in 0..255) { "slot kind $kind does not fit in a byte" }
        require(body.size <= MaxBodySize) { "slot body is ${body.size} bytes; the limit is $MaxBodySize" }
    }

    /** Kind, length, body. */
    internal val encodedSize: Int get() = 3 + body.size

    public companion object {
        /** The body is `VaultKeys.wrap`'s; the salt and the costs are the descriptor's. */
        public const val KindPassphrase: Int = 1

        public const val MaxSlots: Int = 4

        internal const val MaxBodySize = 4096

        public fun passphrase(wrappedVaultKey: ByteArray): WrapSlot {
            require(wrappedVaultKey.size == VaultKeys.WrappedSize) {
                "a wrapped vault key is ${VaultKeys.WrappedSize} bytes, not ${wrappedVaultKey.size}"
            }
            return WrapSlot(KindPassphrase, wrappedVaultKey)
        }
    }
}
