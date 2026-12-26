package com.passmanager.design

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The bundle both applications ship, read as they read it. On the JVM only because it is a
 * file in this repository; what it proves holds on every platform that ships the same file.
 */
class BrandBundleTest {

    private val text = File("brands/brands.tsv").readText()
    private val rows = text.lines().filter { it.isNotEmpty() && !it.startsWith('#') }.map { it.split('\t') }

    @Test
    fun `R-ICON-07 every logo in the shipped bundle is CC0 or in the public domain or the company's own or carries no licence`() {
        assertEquals(emptyList(), rows.filter { it[3] !in setOf("CC0-1.0", "public-domain", "company", "none") }.map { it[0] })
    }

    @Test
    fun `R-ICON-03 every domain in the shipped bundle belongs to one brand`() {
        val domains = rows.flatMap { row -> row[4].split(',').filter(String::isNotEmpty) }
        assertEquals(emptyList(), domains.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
    }

    @Test
    fun `R-ICON-03 every brand in the shipped bundle is found by each of its own domains`() {
        val asked = rows.flatMap { row -> row[4].split(',').filter(String::isNotEmpty).map { row[0] to it } }
        val found = brandsFor(text, asked.map { (_, domain) -> BrandQuery("https://${domain.removePrefix("=")}/", "") })
        assertEquals(emptyList(), asked.zip(found).filter { (pair, brand) -> brand?.slug != pair.first }.map { it.first })
    }

    @Test
    fun `R-ICON-05 every brand in the shipped bundle is found by each of its names when there is no address`() {
        val asked = rows.flatMap { row -> row[1].split(',').map { row[0] to it } }
        val found = brandsFor(text, asked.map { (_, name) -> BrandQuery("", name) })
        assertEquals(emptyList(), asked.zip(found).filter { (pair, brand) -> brand?.slug != pair.first }.map { it.first })
    }

    @Test
    fun `R-ICON-03 a bank and a shop and the state's portal wear the emblem drawn for them`() {
        val drawn = mapOf(
            "ziraatbank.com.tr" to "ziraatbankasi", "giris.turkiye.gov.tr" to "edevlet",
            "yapikredi.com.tr" to "yapikredi", "papara.com" to "papara", "hepsiburada.com" to "hepsiburada", "getir.com" to "getir",
        )
        val found = brandsFor(text, drawn.keys.map { BrandQuery(it, "") })
        assertEquals(drawn.values.toList(), found.map { brand -> brand?.takeIf { it.path != null }?.slug })
    }

    /** Anyone can put a page there, so the provider's logo on it would vouch for a stranger. */
    @Test
    fun `R-ICON-04 a page a provider's customer hosts does not wear the provider's logo`() {
        val hosted = listOf(
            "https://giris.s3.amazonaws.com/", "https://banka.blogspot.com/", "https://giris.up.railway.app/",
            "https://giris.westeurope.cloudapp.azure.com/", "https://banka.typeform.com/to/x",
            "https://banka.wordpress.com/", "https://banka.squarespace.com/", "https://banka.substack.com/", "https://banka.medium.com/", "https://banka.tumblr.com/",
            "https://banka.itch.io/", "https://banka.bandcamp.com/", "https://banka.fandom.com/", "https://banka.deviantart.com/", "https://banka.sourceforge.net/",
            "https://banka.surveymonkey.com/r/x", "https://banka.eventbrite.com/",
        )
        assertEquals(hosted.map { null }, brandsFor(text, hosted.map { BrandQuery(it, "") }).map { it?.slug })
    }

    @Test
    fun `R-ICON-03 a provider whose customers have pages under its domain is found by the domain itself`() {
        val own = mapOf("https://wordpress.com/log-in" to "wordpress", "www.tumblr.com" to "tumblr", "auth.fandom.com" to "fandom", "https://itch.io/login" to "itchdotio")
        assertEquals(own.values.toList(), brandsFor(text, own.keys.map { BrandQuery(it, "") }).map { it?.slug })
    }

    @Test
    fun `R-ICON-04 a page somebody made on Google Sites does not wear Google's logo`() {
        val (site, account) = brandsFor(text, listOf("https://sites.google.com/view/banka", "https://accounts.google.com").map { BrandQuery(it, "") })
        assertEquals(listOf("Google Sites", null, "google"), listOf(site?.title, site?.path, account?.slug))
    }

    @Test
    fun `R-ICON-04 an ordering site several restaurants share is none of them`() {
        assertEquals(listOf(null), brandsFor(text, listOf(BrandQuery("https://www.tiklagelsin.com", ""))))
    }

    @Test
    fun `R-FLOW-24 a site is called what people call it when its logo is titled otherwise`() {
        val called = mapOf("chatgpt.com" to "ChatGPT", "accounts.nintendo.com" to "Nintendo", "outlook.live.com" to "Outlook", "bim.com.tr" to "BİM")
        assertEquals(called, called.mapValues { (host, _) -> siteName(text, host) })
    }

    /** Everything printed on a card is in the one ink, and the shading over the face only darkens it. */
    @Test
    fun `R-CARD-07 a card's ink is readable on the face of every brand in the shipped bundle`() {
        val faces = rows.associate { it[0] to CardFaces.ofBank(0xFF000000 or it[2].toLong(16)) }
        assertEquals(emptyMap(), faces.filterValues { contrast(CardFaces.ON_FACE, it) < 4.5 })
    }

    /** Whole numbers on a fine canvas take a third less of the APK than fractions on a coarse one. */
    @Test
    fun `R-SIZE-01 every logo in the shipped bundle is written in whole numbers`() {
        assertEquals(emptyList(), rows.filter { it[5] != "-" && !it[5].matches(Regex("[a-z0-9 -]+")) }.map { it[0] })
    }

    /**
     * An arc is given by its radii, and near a half circle rounding a radius by half a unit moves the
     * whole circle by nine. Compose also misreads one whose flags run together. A curve does neither.
     */
    @Test
    fun `R-ICON-09 no logo in the shipped bundle is drawn with an arc`() {
        assertEquals(emptyList(), rows.filter { 'a' in it[5].lowercase() }.map { it[0] })
    }
}
