package com.passmanager.link.wire

/** A frame is a big-endian 16-bit length followed by that many bytes, which are one Noise message. */
public object Framing {

    public const val MaxFrame: Int = 65_535

    /** An AEAD tag: no Noise message on this link is shorter. */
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

/** Reassembles frames from a stream. After one malformed length every later [feed] is malformed too. */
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

    public val buffered: Int get() = pending.size

    public fun reset() {
        pending = ByteArray(0)
        poisoned = false
    }
}
