package com.passmanager.pairing

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkRouteTest {

    private fun v4(text: String) = LinkRoute.bytesOf(text)!!
    private fun local(text: String, prefix: Int) = LinkRoute.Local(v4(text), prefix)

    @Test
    fun `an address inside the subnet is on-link and one outside is not`() {
        val wifi = local("192.168.1.57", 24)
        assertTrue(LinkRoute.onLink(wifi, v4("192.168.1.20")))
        assertTrue(LinkRoute.onLink(wifi, v4("192.168.1.255")))
        assertFalse(LinkRoute.onLink(wifi, v4("192.168.2.20")))
        assertFalse(LinkRoute.onLink(wifi, v4("10.0.0.20")))
    }

    @Test
    fun `a prefix that is not a whole number of bytes is honoured bit for bit`() {
        val wide = local("10.1.130.5", 17)      // 10.1.128.0 – 10.1.255.255
        assertTrue(LinkRoute.onLink(wide, v4("10.1.128.1")))
        assertTrue(LinkRoute.onLink(wide, v4("10.1.255.254")))
        assertFalse(LinkRoute.onLink(wide, v4("10.1.127.255")))

        val narrow = local("172.16.4.9", 30)    // 172.16.4.8 – 172.16.4.11
        assertTrue(LinkRoute.onLink(narrow, v4("172.16.4.10")))
        assertFalse(LinkRoute.onLink(narrow, v4("172.16.4.12")))
    }

    @Test
    fun `a host route matches only itself`() {
        val host = local("192.168.1.57", 32)
        assertTrue(LinkRoute.onLink(host, v4("192.168.1.57")))
        assertFalse(LinkRoute.onLink(host, v4("192.168.1.20")))
    }

    @Test
    fun `a prefix of zero or beyond the address is refused rather than read as everything`() {
        assertFalse(LinkRoute.onLink(local("192.168.1.57", 0), v4("192.168.1.20")))
        assertFalse(LinkRoute.onLink(local("192.168.1.57", 33), v4("192.168.1.20")))
        assertFalse(LinkRoute.onLink(local("192.168.1.57", -1), v4("192.168.1.20")))
    }

    @Test
    fun `the two families never match each other`() {
        val v6 = LinkRoute.Local(LinkRoute.bytesOf("fd00::1")!!, 64)
        assertFalse(LinkRoute.onLink(v6, v4("192.168.1.20")))
        assertFalse(LinkRoute.onLink(local("192.168.1.57", 24), LinkRoute.bytesOf("fd00::2")!!))
        assertTrue(LinkRoute.onLink(v6, LinkRoute.bytesOf("fd00::abcd")!!))
        assertFalse(LinkRoute.onLink(v6, LinkRoute.bytesOf("fd00:0:0:1::2")!!))
    }

    @Test
    fun `the first on-link candidate wins in the order the QR gave`() {
        val locals = listOf(local("10.0.0.5", 8), local("192.168.1.57", 24))
        val candidates = listOf(v4("172.16.0.9"), v4("192.168.1.20"), v4("10.9.9.9"))
        assertContentEquals(v4("192.168.1.20"), LinkRoute.firstOnLink(candidates, locals))
        assertNull(LinkRoute.firstOnLink(listOf(v4("172.16.0.9")), locals))
        assertNull(LinkRoute.firstOnLink(candidates, emptyList()))
    }

    @Test
    fun `literals become bytes without a resolver and names become nothing`() {
        assertContentEquals(byteArrayOf(192.toByte(), 168.toByte(), 1, 20), LinkRoute.bytesOf("192.168.1.20"))
        assertEquals(16, LinkRoute.bytesOf("fd12:3456::1")!!.size)
        assertEquals(0xfd.toByte(), LinkRoute.bytesOf("fd12:3456::1")!![0])
        assertEquals(0x12.toByte(), LinkRoute.bytesOf("fd12:3456::1")!![1])
        assertEquals(1.toByte(), LinkRoute.bytesOf("fd12:3456::1")!![15])
        assertNull(LinkRoute.bytesOf("desktop.local"))
        assertNull(LinkRoute.bytesOf("192.168.1"))
        assertNull(LinkRoute.bytesOf(""))
    }

    @Test
    fun `link-local IPv6 is left out because it has no meaning without a scope`() {
        assertNull(LinkRoute.bytesOf("fe80::1"))
        assertNull(LinkRoute.bytesOf("febf::1"))
    }
}
