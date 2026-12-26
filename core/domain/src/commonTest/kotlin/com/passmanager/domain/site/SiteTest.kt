package com.passmanager.domain.site

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiteTest {

    @Test
    fun `R-AUTOFILL-03 isSameSite returns true when the address is a whole URL with www`() {
        assertTrue(isSameSite("https://www.amazon.com.tr/ap/signin?x=1", "amazon.com.tr"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns true when only the letter case and www differ`() {
        assertTrue(isSameSite("amazon.com.tr", "WWW.Amazon.com.tr"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns true when the address has a port`() {
        assertTrue(isSameSite("http://amazon.com.tr:8080/", "amazon.com.tr"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the page only looks like the address`() {
        assertFalse(isSameSite("amazon.com.tr", "amazon-giris.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the page only begins with the address`() {
        assertFalse(isSameSite("amazon.com.tr", "amazon.com.tr.evil.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the page is a subdomain of the address`() {
        assertFalse(isSameSite("wordpress.com", "evil.wordpress.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the page is a parent of the address`() {
        assertFalse(isSameSite("accounts.google.com", "google.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the address has a user part`() {
        assertFalse(isSameSite("amazon.com.tr@evil.com", "amazon.com.tr"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when www is not at the start of the host`() {
        assertFalse(isSameSite("mail.www.example.com", "mail.example.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when a letter of the address is Cyrillic`() {
        assertFalse(isSameSite("am\u0430zon.com", "amazon.com"))
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the address has no host to compare`() {
        for (address in listOf("", "localhost", "a..b")) {
            assertFalse(isSameSite(address, address), address)
            assertFalse(isSameSite(address, "amazon.com"), address)
        }
    }

    @Test
    fun `R-AUTOFILL-03 isSameSite returns false when the page has no host to compare`() {
        for (page in listOf("", "localhost", "amazon..com", "amazon.com@evil.com", "amazon.com evil.com")) {
            assertFalse(isSameSite("amazon.com", page), page)
        }
    }

    /** `"\u212A".lowercase()` is a plain k, so lower-casing first would let the Kelvin sign through. */
    @Test
    fun `R-AUTOFILL-03 hostOf returns null when a character only lower-cases into ASCII`() {
        assertNull(hostOf("faceboo\u212A.com"))
    }

    @Test
    fun `R-AUTOFILL-03 hostOf reads the real host when another address follows it`() {
        assertEquals("evil.com", hostOf("evil.com/?next=https://amazon.com"))
        assertEquals("evil.com", hostOf("https://evil.com#@amazon.com"))
    }

    @Test
    fun `R-AUTOFILL-03 hostOf returns null when a backslash is in the host`() {
        assertNull(hostOf("https://evil.com\\@amazon.com"))
        assertNull(hostOf("https://amazon.com\\.evil.com"))
    }

    @Test
    fun `R-AUTOFILL-03 hostOf returns null when the port is not a number`() {
        assertNull(hostOf("amazon.com:evil.com"))
        assertNull(hostOf("amazon.com:443@evil.com"))
    }

    /** An application's package name reads as a host under a real top-level domain such as `.app`. */
    @Test
    fun `R-AUTOFILL-03 hostOf returns null when the scheme is not a web one`() {
        for (address in listOf("androidapp://com.example.app", "com.example.app://login", "ftp://amazon.com")) {
            assertNull(hostOf(address), address)
        }
    }

    @Test
    fun `R-AUTOFILL-03 hostOf returns null when the address has whitespace`() {
        for (address in listOf(" amazon.com", "amazon.com ", "amazon .com", "https://amazon.com/a b")) {
            assertNull(hostOf(address), address)
        }
    }

    @Test
    fun `R-AUTOFILL-03 hostOf returns the host in lower case when the scheme is in capitals`() {
        assertEquals("www.amazon.com", hostOf("HTTPS://WWW.Amazon.COM/x"))
    }
}
