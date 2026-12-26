package com.passmanager.link.wire

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class FramingTest {

    @Test
    fun `frames survive being split and merged on the wire`() {
        val a = ByteArray(16) { 1 }
        val b = ByteArray(300) { 2 }
        val wire = Framing.encode(a) + Framing.encode(b)

        val reader = FrameReader()
        val first = assertIs<FrameReader.Outcome.Frames>(reader.feed(wire.copyOfRange(0, 10)))
        assertEquals(0, first.frames.size)
        val second = assertIs<FrameReader.Outcome.Frames>(reader.feed(wire.copyOfRange(10, 200)))
        assertEquals(1, second.frames.size)
        assertContentEquals(a, second.frames[0])
        val third = assertIs<FrameReader.Outcome.Frames>(reader.feed(wire.copyOfRange(200, wire.size)))
        assertEquals(1, third.frames.size)
        assertContentEquals(b, third.frames[0])
        assertEquals(0, reader.buffered)
    }

    @Test
    fun `the largest frame round-trips`() {
        val big = ByteArray(Framing.MaxFrame) { it.toByte() }
        val out = assertIs<FrameReader.Outcome.Frames>(FrameReader().feed(Framing.encode(big)))
        assertContentEquals(big, out.frames.single())
    }

    @Test
    fun `a length below the minimum poisons the reader`() {
        val reader = FrameReader()
        assertIs<FrameReader.Outcome.Malformed>(reader.feed(byteArrayOf(0, 5, 1, 2, 3, 4, 5)))
        assertIs<FrameReader.Outcome.Malformed>(reader.feed(Framing.encode(ByteArray(16))))
        reader.reset()
        assertIs<FrameReader.Outcome.Frames>(reader.feed(Framing.encode(ByteArray(16))))
    }

    @Test
    fun `encoding refuses frames outside the bounds`() {
        assertFailsWith<IllegalArgumentException> { Framing.encode(ByteArray(15)) }
        assertFailsWith<IllegalArgumentException> { Framing.encode(ByteArray(Framing.MaxFrame + 1)) }
    }
}
