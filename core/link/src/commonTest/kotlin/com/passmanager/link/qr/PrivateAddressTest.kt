package com.passmanager.link.qr

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrivateAddressTest {

    @Test
    fun `private ranges are accepted`() {
        for (address in listOf("10.0.0.1", "10.255.255.254", "172.16.0.1", "172.31.255.1", "192.168.0.1", "169.254.1.1",
            "fc00::1", "fd12:3456::1", "fe80::1", "FE80::abcd")) {
            assertTrue(PrivateAddress.isPrivate(address), address)
        }
    }

    @Test
    fun `everything else is refused`() {
        for (address in listOf("8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "192.169.0.1", "127.0.0.1", "0.0.0.0",
            "224.0.0.1", "255.255.255.255", "::1", "::", "2001:db8::1", "ff02::1", "fec0::1",
            "desktop.local", "192.168.1", "192.168.001.1", "192.168.1.256", "10.0.0.1.2", "", " 10.0.0.1",
            "fe80::1%wlan0", "[fe80::1]", "::ffff:192.168.1.1", "fe80:::1", "10.0.0.1:8080")) {
            assertFalse(PrivateAddress.isPrivate(address), address)
        }
    }

    @Test
    fun `parsers are strict`() {
        assertNull(PrivateAddress.parseV4("01.2.3.4"))
        assertNull(PrivateAddress.parseV6("1:2:3:4:5:6:7:8:9"))
        assertNull(PrivateAddress.parseV6("12345::"))
        assertTrue(PrivateAddress.parseV6("1:2:3:4:5:6:7:8") != null)
        assertTrue(PrivateAddress.parseV6("::") != null)
    }
}
