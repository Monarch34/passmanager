package com.passmanager.items

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WebPageTest {

    @Test
    fun `R-FLOW-14 an http or https address is opened as it was typed`() {
        assertEquals("https://github.com/login", webPage("https://github.com/login"))
        assertEquals("http://192.168.1.1:8080/", webPage(" http://192.168.1.1:8080/ "))
        assertEquals("https://Example.com/A?b=http://c", webPage("HTTPS://Example.com/A?b=http://c"))
    }

    @Test
    fun `R-FLOW-14 an address typed without a scheme is opened over https`() {
        assertEquals("https://example.com", webPage("example.com"))
        assertEquals("https://example.com/?next=http://c", webPage("example.com/?next=http://c"))
    }

    @Test
    fun `R-FLOW-14 an address with any other scheme is not opened`() {
        listOf(
            "intent://scan/#Intent;scheme=zxing;end", "intent:#Intent;action=x;end", "file:///sdcard/a.html",
            "content://com.example/a", "javascript:alert(1)", "tel:112", "mailto:a@example.com", "ftp://example.com",
            "market://details?id=a", "data:text/html,a", "android-app://com.example",
        ).forEach { assertNull(webPage(it), it) }
    }

    @Test
    fun `R-FLOW-14 what is not one site's address is not opened`() {
        listOf(
            "", "   ", "home modem", "modem", "https://", "http:///a", "//example.com",
            "https://bank.com@example.com", "bank.com@example.com", "https://bank.com\\@example.com",
            "https://example.com/a b", "https://example.com\nintent:x",
        ).forEach { assertNull(webPage(it), it) }
    }
}
