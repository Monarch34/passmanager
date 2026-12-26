package com.passmanager.link.wire

/**
 * The wire framing: a big-endian 16-bit length followed by that many bytes, which is the
 * Noise specification's own recommendation (§3) and the smallest thing that turns a byte
 * stream into messages.
 *
 * Every frame on the wire is a Noise message: a handshake message or a transport message
 * that is at least a 16-byte tag long. Anything shorter is not a frame that this protocol
 * can produce, and a reader that accepts it is a reader with a code path nobody tested.
 */
public object Framing {

    /** The 16-bit length's ceiling, and therefore the largest Noise message. */
    public const val MaxFrame: Int = 65_535

    /** A transport frame is at least a tag; a handshake frame is at least a key and a tag. */
    public const val MinFrame: Int = 16

    public const val HeaderSize: Int = 2

    public fun encode(payload: ByteArray): ByteArray {
        require(payload.size in MinFrame..MaxFrame) { "a frame is $MinFrame..$MaxFrame bytes; got ${payload.size}" }
        val frame = ByteArray(HeaderSize + payload.size)
        frame[0] = (payload.size ushr 8).toByte()
        frame[1] = payload.size.toByte()
        payload.copyInto(frame, HeaderSize)
        return frame
    }
}

/**
 * Reassembles frames from whatever a socket hands over: a frame may arrive in pieces, or
 * several may arrive at once.
 *
 * Bounded: the buffer never holds more than one incomplete frame, so a peer that announces
 * a length and stops cannot make the reader grow, and a malformed length poisons the reader
 * — every later call reports the same fault — because a stream that has desynchronised
 * once cannot be trusted to resynchronise.
 */
public class FrameReader {

    public sealed interface Outcome {
        public class Frames(public val frames: List<ByteArray>) : Outcome
        public data object Malformed : Outcome
    }

    private var pending = ByteArray(0)
    private var poisoned = false

    public fun feed(bytes: ByteArray): Outcome {
        if (poisoned) return Outcome.Malformed
        pending = if (pending.isEmpty()) bytes.copyOf() else pending + bytes

        val frames = ArrayList<ByteArray>()
        var offset = 0
        while (pending.size - offset >= Framing.HeaderSize) {
            val length = ((pending[offset].toInt() and 0xff) shl 8) or (pending[offset + 1].toInt() and 0xff)
            if (length < Framing.MinFrame) {
                poisoned = true
                pending = ByteArray(0)
                return Outcome.Malformed
            }
            if (pending.size - offset - Framing.HeaderSize < length) break
            frames += pending.copyOfRange(offset + Framing.HeaderSize, offset + Framing.HeaderSize + length)
            offset += Framing.HeaderSize + length
        }
        pending = pending.copyOfRange(offset, pending.size)
        return Outcome.Frames(frames)
    }

    /** Bytes waiting for the rest of their frame. */
    public val buffered: Int get() = pending.size

    public fun reset() {
        pending = ByteArray(0)
        poisoned = false
    }
}
