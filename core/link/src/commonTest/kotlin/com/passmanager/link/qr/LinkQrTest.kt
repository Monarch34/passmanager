package com.passmanager.link.qr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkQrTest {

    private val now = 1_800_000_000L
    private val key = Base64Url.encode(ByteArray(32) { 7 })

    private fun qr(
        ips: List<String> = listOf("192.168.1.20"),
        port: Int = 48792,
        spk: String = key,
        name: String = "home-pc",
        exp: Long = now + 240,
        v: Int = LinkQr.Version,
    ) = LinkQr(v = v, ips = ips, port = port, spk = spk, name = name, exp = exp)

    @Test
    fun `a valid QR encodes parses and keeps its text`() {
        val original = qr()
        val text = original.encode()
        val parsed = assertIs<LinkQr.Parsed.Valid>(LinkQr.parse(text, now))
        assertEquals(original, parsed.qr)
        assertEquals(text, parsed.text)
        assertTrue(text.length < 300, "a QR of ${text.length} chars is too dense")
        assertEquals(32, parsed.qr.staticKey().size)
    }

    @Test
    fun `every fault is named`() {
        assertEquals(LinkQr.Fault.WrongVersion, qr(v = 1).validate(now))
        assertEquals(LinkQr.Fault.NoAddress, qr(ips = emptyList()).validate(now))
        assertEquals(LinkQr.Fault.NoAddress, qr(ips = List(4) { "10.0.0.$it" }).validate(now))
        assertEquals(LinkQr.Fault.NotPrivateAddress, qr(ips = listOf("8.8.8.8")).validate(now))
        assertEquals(LinkQr.Fault.NotPrivateAddress, qr(ips = listOf("desktop.local")).validate(now))
        assertEquals(LinkQr.Fault.BadPort, qr(port = 80).validate(now))
        assertEquals(LinkQr.Fault.BadKey, qr(spk = "AAAA").validate(now))
        assertEquals(LinkQr.Fault.BadKey, qr(spk = "not base64!").validate(now))
        assertEquals(LinkQr.Fault.BadName, qr(name = "").validate(now))
        assertEquals(LinkQr.Fault.BadName, qr(name = "a\u0000b").validate(now))
        assertEquals(LinkQr.Fault.BadName, qr(name = "x".repeat(33)).validate(now))
        assertEquals(LinkQr.Fault.Expired, qr(exp = now - LinkQr.ClockSkewSeconds - 1).validate(now))
        assertEquals(
            LinkQr.Fault.TooFarAhead,
            qr(exp = now + LinkQr.MaxLifetimeSeconds + LinkQr.ClockSkewSeconds + 1).validate(now),
        )
        assertNull(qr().validate(now))
    }

    @Test
    fun `R-LINK-10 the phone refuses a computer's name when a character in it hides or reorders text`() {
        val disguised = mapOf(
            "right-to-left override" to "home\u202Epc",
            "right-to-left isolate" to "home\u2067pc",
            "right-to-left mark" to "home\u200Fpc",
            "zero-width space" to "home\u200Bpc",
            "zero-width joiner" to "home\u200Dpc",
            "byte order mark" to "\uFEFFhome-pc",
            "soft hyphen" to "home\u00ADpc",
            "line separator" to "home\u2028pc",
            "paragraph separator" to "home\u2029pc",
            "tag characters" to "home-pc\uDB40\uDC41\uDB40\uDC42",
            "nothing but a no-break space" to "\u00A0",
        )
        assertEquals(emptyMap(), disguised.filterValues { qr(name = it).validate(now) != LinkQr.Fault.BadName })
    }

    @Test
    fun `R-LINK-10 the phone refuses a computer's name when a character in it is drawn as nothing`() {
        val blank = mapOf(
            "combining grapheme joiner" to "\u034F",
            "Hangul leading filler" to "\u115F",
            "Hangul vowel filler" to "\u1160",
            "Khmer inherent vowels" to "\u17B4\u17B5",
            "Mongolian variation selectors" to "\u180B\u180C\u180D\u180F",
            "unassigned, reserved as invisible" to "\u2065",
            "braille blank" to "\u2800",
            "Hangul filler" to "\u3164",
            "first variation selector" to "\uFE00",
            "last variation selector before the emoji ones" to "\uFE0D",
            "half-width Hangul filler" to "\uFFA0",
            "unassigned specials" to "\uFFF0\uFFF8",
            "shorthand overlap" to "\uD82F\uDCA0",
            "musical beam" to "\uD834\uDD73",
            "variation selector past the tags" to "\uDB40\uDD00",
            "last of the invisible plane" to "\uDB43\uDFFF",
        )
        val shown = blank.filterValues { hidden ->
            hidden.any { !it.isSurrogate() && qr(name = "home$it-pc").validate(now) != LinkQr.Fault.BadName } ||
                qr(name = "home$hidden-pc").validate(now) != LinkQr.Fault.BadName
        }
        assertEquals(emptyMap(), shown)
    }

    @Test
    fun `R-LINK-10 the phone refuses a computer's name when it is an emoji's look without the emoji`() {
        assertEquals(LinkQr.Fault.BadName, qr(name = "\uFE0F").validate(now))
        assertEquals(LinkQr.Fault.BadName, qr(name = " \uFE0E").validate(now))
    }

    @Test
    fun `R-LINK-10 a cleaned name is empty when the host name is one emoji`() {
        assertEquals("", LinkQr.cleanName("\uD83D\uDDA5\uFE0F"))
    }

    @Test
    fun `R-LINK-10 the phone accepts a computer's name when it is ordinary Korean`() {
        val korean = listOf(
            "서재컴퓨터",
            // The same first syllables taken apart into letters, as macOS stores a name.
            "\u1109\u1165\u110C\u1162",
            // Single letters, the neighbours of U+3164 and of U+FFA0.
            "\u314B\u314B\u3163",
            "\uFFA1\uFFC2",
        )
        assertEquals(emptyList(), korean.filter { qr(name = it).validate(now) != null })
    }

    @Test
    fun `R-LINK-10 a cleaned name keeps its Korean when a filler stands in it`() {
        assertEquals("서재-pc", LinkQr.cleanName("서\u3164재\u115F\u1160-\u2800p\u034Fc\uFFA0"))
    }

    @Test
    fun `R-LINK-10 the phone accepts a computer's name when every character in it can be seen`() {
        // What a released desktop, which strips only control characters, may already be sending.
        val honest = listOf("HOME-PC", "Ev-dizüstü", "書斎のPC", "مكتب", "pc-\uD83D\uDE80", "pc\u2764\uFE0F", "pc\u260E\uFE0E", "home\u00A0pc")
        assertEquals(emptyList(), honest.filter { qr(name = it).validate(now) != null })
    }

    @Test
    fun `R-LINK-10 a cleaned name is one the phone accepts when the host name is not`() {
        val raw = listOf(
            "home\u202E\u2067-pc",
            "home\u200B\u00AD-\u2028pc",
            "home\u0000-pc",
            "home-pc\uDB40\uDC41",
            "x".repeat(LinkQr.MaxNameLength - 1) + "\uD83D\uDE80",
            "x".repeat(LinkQr.MaxNameLength + 1),
        )
        assertEquals(emptyList(), raw.map(LinkQr::cleanName).filter { qr(name = it).validate(now) != null })
    }

    @Test
    fun `R-LINK-10 a cleaned name keeps its letters when only some characters are unfit`() {
        assertEquals("Büro-pc", LinkQr.cleanName("Büro\u202E-\u200B pc\u00A0"))
    }

    @Test
    fun `two clocks that disagree a little do not refuse a fresh QR`() {
        // The desktop stamps now + 300 by its own clock; a phone running behind sees more than 300.
        assertNull(qr(exp = now + LinkQr.MaxLifetimeSeconds + LinkQr.ClockSkewSeconds).validate(now))
        // And a phone running ahead sees a QR that is still on the desktop's screen as just expired.
        assertNull(qr(exp = now - LinkQr.ClockSkewSeconds).validate(now))
    }

    @Test
    fun `garbage and oversize text are refused`() {
        assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse("", now))
        assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse("{}", now))
        assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse("not json", now))
        assertIs<LinkQr.Parsed.Invalid>(LinkQr.parse(qr().encode() + " ".repeat(600), now))
    }

    @Test
    fun `base64url is unpadded and rejects garbage`() {
        assertEquals("AQID", Base64Url.encode(byteArrayOf(1, 2, 3)))
        assertEquals("AQ", Base64Url.encode(byteArrayOf(1)))
        assertNull(Base64Url.decode("A?"))
        assertEquals(1, Base64Url.decode("AQ")!!.size)
    }
}
