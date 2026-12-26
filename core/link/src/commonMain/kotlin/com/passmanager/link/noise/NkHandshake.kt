package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.crypto.wipe

/**
 * The `Noise_NK_25519_AESGCM_SHA256` handshake (§7.5):
 *
 * ```
 *   <- s
 *   ...
 *   -> e, es
 *   <- e, ee
 * ```
 *
 * The responder's static key `s` is known to the initiator before the first message — on
 * this link it is the desktop's per-session key, carried by the QR and by nothing else. That
 * single fact is what the pattern buys:
 *
 * - **Message 1 is encrypted to the desktop.** The phone's ephemeral is sent in clear (it
 *   has to be), but the payload is sealed under `es`, so only the holder of `s` can read or
 *   answer it. There is no bearer token to sniff; possession of the QR is proven by being
 *   able to speak at all.
 * - **Message 2 authenticates the desktop.** Its payload is sealed under `es` and `ee`, and
 *   a party without `s` cannot produce it.
 * - **Transport messages are forward secret** (payload security property 5 for the
 *   initiator's data after message 2): both ephemerals die with the session.
 *
 * What the pattern does not do is authenticate the phone to the desktop beyond "it saw the
 * QR". That is the six-digit code's job, one layer up.
 *
 * ### Shape of the API
 *
 * One object per handshake, one method per direction, and the state machine is the step
 * counter: an initiator writes then reads, a responder reads then writes, and calling the
 * wrong one is a programming error, not a protocol event. Any failure — a malformed message,
 * an authentication failure, a small-order key — destroys the state and returns `null`; the
 * caller closes the connection and learns nothing more, because there is nothing more that
 * is safe to tell it.
 */
public class NkHandshake private constructor(
    private val role: Role,
    private val symmetric: SymmetricState,
    private val ephemeral: Secret,
    private val static: Secret?,
    private val remoteStatic: ByteArray?,
) {

    public enum class Role { Initiator, Responder }

    private var step = 0
    private var failed = false

    /** The peer's ephemeral public key once its message has been read; null before. */
    public var remoteEphemeral: ByteArray? = null
        private set

    /** The transcript hash so far. After completion, the value the SAS is derived from. */
    public val handshakeHash: ByteArray get() = symmetric.handshakeHash

    public val isComplete: Boolean get() = step == 2 && !failed

    /**
     * Writes the next handshake message carrying [payload]. Null if the DH with a peer key
     * fails, which can only happen when the key from the QR is not a valid point.
     */
    public fun writeMessage(payload: ByteArray): ByteArray? {
        check(!failed) { "this handshake has failed" }
        check(if (role == Role.Initiator) step == 0 else step == 1) { "not this side's turn to write" }

        val ephemeralPublic = X25519.publicKey(ephemeral)
        symmetric.mixHash(ephemeralPublic)

        val dh = when (role) {
            // es, from the initiator: DH(e, rs).
            Role.Initiator -> X25519.sharedSecret(ephemeral, remoteStatic!!)
            // ee, from the responder: DH(e, re).
            Role.Responder -> X25519.sharedSecret(ephemeral, remoteEphemeral!!)
        } ?: return fail()
        dh.use { symmetric.mixKey(it) }

        val ciphertext = symmetric.encryptAndHash(payload)
        val message = ByteArray(ephemeralPublic.size + ciphertext.size)
        ephemeralPublic.copyInto(message)
        ciphertext.copyInto(message, ephemeralPublic.size)
        step++
        return message
    }

    /**
     * Reads the peer's handshake message and returns its payload, or null if the message is
     * malformed or fails to authenticate. The caller owns the returned secret.
     */
    public fun readMessage(message: ByteArray): Secret? {
        check(!failed) { "this handshake has failed" }
        check(if (role == Role.Responder) step == 0 else step == 1) { "not this side's turn to read" }
        if (message.size < X25519.KeySize + TagSize) return fail()

        val peerEphemeral = message.copyOfRange(0, X25519.KeySize)
        symmetric.mixHash(peerEphemeral)

        val dh = when (role) {
            // es, at the responder: DH(s, re).
            Role.Responder -> X25519.sharedSecret(static!!, peerEphemeral)
            // ee, at the initiator: DH(e, re).
            Role.Initiator -> X25519.sharedSecret(ephemeral, peerEphemeral)
        } ?: return fail()
        dh.use { symmetric.mixKey(it) }

        val payload = symmetric.decryptAndHash(message.copyOfRange(X25519.KeySize, message.size)) ?: return fail()
        remoteEphemeral = peerEphemeral
        step++
        return payload
    }

    /**
     * The transport keys, once both messages have been exchanged. The initiator sends on the
     * first key and the responder on the second, as §5.2's `Split` defines; the ephemeral
     * dies here.
     */
    public fun split(): TransportKeys {
        check(isComplete) { "the handshake is not complete" }
        val (first, second) = symmetric.split()
        ephemeral.destroy()
        return when (role) {
            Role.Initiator -> TransportKeys(send = first, receive = second)
            Role.Responder -> TransportKeys(send = second, receive = first)
        }
    }

    public fun destroy() {
        failed = true
        symmetric.destroy()
        ephemeral.destroy()
    }

    private fun <T> fail(): T? {
        destroy()
        return null
    }

    public companion object {
        public const val ProtocolName: String = "Noise_NK_25519_AESGCM_SHA256"
        private const val TagSize = 16

        /**
         * The phone's side: it knows the desktop's static key from the QR and the prologue is
         * the QR's own text, so a scanned QR that differs by one byte from what the desktop
         * showed fails at the first message.
         */
        public fun initiator(
            remoteStatic: ByteArray,
            prologue: ByteArray,
            ephemeral: Secret = X25519.generatePrivateKey(),
        ): NkHandshake {
            require(remoteStatic.size == X25519.KeySize) { "the remote static key is ${remoteStatic.size} bytes" }
            val symmetric = SymmetricState(ProtocolName)
            symmetric.mixHash(prologue)
            symmetric.mixHash(remoteStatic)
            return NkHandshake(Role.Initiator, symmetric, ephemeral, static = null, remoteStatic = remoteStatic.copyOf())
        }

        /**
         * The desktop's side. [static] is borrowed — it outlives this handshake because a
         * reconnection within the session handshakes to the same key — and [ephemeral] may be
         * pre-drawn so its hash can be committed in the QR.
         */
        public fun responder(
            static: Secret,
            prologue: ByteArray,
            ephemeral: Secret = X25519.generatePrivateKey(),
        ): NkHandshake {
            val symmetric = SymmetricState(ProtocolName)
            symmetric.mixHash(prologue)
            val staticPublic = X25519.publicKey(static)
            symmetric.mixHash(staticPublic)
            staticPublic.wipe()
            return NkHandshake(Role.Responder, symmetric, ephemeral, static = static, remoteStatic = null)
        }
    }
}

/**
 * The two directions of an established link.
 *
 * Transport messages carry no associated data (§5.2, `zerolen`), so a caller has two
 * methods and no parameters to get wrong.
 */
public class TransportKeys internal constructor(public val send: CipherState, public val receive: CipherState) {

    public fun encrypt(plaintext: ByteArray): ByteArray = send.encryptWithAd(Empty, plaintext)

    /** The caller owns the result. Null on any failure, with the counter untouched. */
    public fun decrypt(ciphertext: ByteArray): Secret? = receive.decryptWithAd(Empty, ciphertext)

    public fun destroy() {
        send.destroy()
        receive.destroy()
    }

    private companion object {
        val Empty = ByteArray(0)
    }
}
