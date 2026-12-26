package com.passmanager.link.noise

import com.passmanager.crypto.Secret
import com.passmanager.crypto.ecdh.X25519
import com.passmanager.crypto.wipe

/**
 * The `Noise_NK_25519_AESGCM_SHA256` handshake (§7.5):
 *
 * ```
 *   <- s          the desktop's session key, known to the phone from the QR
 *   ...
 *   -> e, es
 *   <- e, ee
 * ```
 *
 * It authenticates the desktop to the phone, but of the phone it proves only that it saw the QR; the six-digit code
 * does the rest. Any failure destroys the state and returns null, and the peer must be told nothing about it.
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

    /** Null until the peer's message has been read. */
    public var remoteEphemeral: ByteArray? = null
        private set

    /** The transcript so far. Once complete, the SAS is derived from it. */
    public val handshakeHash: ByteArray get() = symmetric.handshakeHash

    public val isComplete: Boolean get() = step == 2 && !failed

    /** Null if the peer's public key is not usable. */
    public fun writeMessage(payload: ByteArray): ByteArray? {
        check(!failed) { "this handshake has failed" }
        check(if (role == Role.Initiator) step == 0 else step == 1) { "not this side's turn to write" }

        val ephemeralPublic = X25519.publicKey(ephemeral)
        symmetric.mixHash(ephemeralPublic)

        val dh = when (role) {
            // es
            Role.Initiator -> X25519.sharedSecret(ephemeral, remoteStatic!!)
            // ee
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

    /** Null if the message is malformed or does not authenticate. The caller owns the result. */
    public fun readMessage(message: ByteArray): Secret? {
        check(!failed) { "this handshake has failed" }
        check(if (role == Role.Responder) step == 0 else step == 1) { "not this side's turn to read" }
        if (message.size < X25519.KeySize + TagSize) return fail()

        val peerEphemeral = message.copyOfRange(0, X25519.KeySize)
        symmetric.mixHash(peerEphemeral)

        val dh = when (role) {
            // es
            Role.Responder -> X25519.sharedSecret(static!!, peerEphemeral)
            // ee
            Role.Initiator -> X25519.sharedSecret(ephemeral, peerEphemeral)
        } ?: return fail()
        dh.use { symmetric.mixKey(it) }

        val payload = symmetric.decryptAndHash(message.copyOfRange(X25519.KeySize, message.size)) ?: return fail()
        remoteEphemeral = peerEphemeral
        step++
        return payload
    }

    /** The initiator sends with the first key and the responder with the second (§5.2). Once: this state is then spent. */
    public fun split(): TransportKeys {
        check(isComplete) { "the handshake is not complete" }
        val (first, second) = symmetric.split()
        destroy()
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

        /** The phone's side. [prologue] holds the exact text of the QR, so one changed byte fails the first message. */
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

        /** The desktop's side. [static] is borrowed, not destroyed here: a resumed session handshakes with it again. */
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

public class TransportKeys internal constructor(public val send: CipherState, public val receive: CipherState) {

    public fun encrypt(plaintext: ByteArray): ByteArray = send.encryptWithAd(Empty, plaintext)

    /** The caller owns the result. Null on failure, with the counter unchanged. */
    public fun decrypt(ciphertext: ByteArray): Secret? = receive.decryptWithAd(Empty, ciphertext)

    public fun destroy() {
        send.destroy()
        receive.destroy()
    }

    private companion object {
        val Empty = ByteArray(0)
    }
}
