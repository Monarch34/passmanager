package com.passmanager.domain.site

/**
 * The host of a web address, lower-cased, or null when it has none that can be compared.
 *
 * What it gives decides where a password is offered, so it refuses whatever it would have to
 * interpret: a user part, a backslash, a letter outside ASCII, a scheme other than the web's two
 * (an application's `com.example.app` would read as a host under `.app`). Common Kotlin has no
 * URL parser, and only the authority is read here.
 */
public fun hostOf(address: String): String? {
    if (address.any(Char::isWhitespace)) return null
    val scheme = WebSchemes.firstOrNull { address.startsWith(it, ignoreCase = true) }
    val authority = address.drop(scheme?.length ?: 0).takeWhile { it !in "/?#" }
    val host = authority.substringBefore(':')
    val port = authority.substringAfter(':', missingDelimiterValue = "0")
    if (port.isEmpty() || port.any { it !in '0'..'9' }) return null
    // Checked before lower-casing, which turns some letters outside ASCII (the Kelvin sign) into ASCII ones.
    if (host.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '.' && it != '-' }) return null
    val labels = host.split('.')
    return host.lowercase().takeIf { labels.size >= 2 && labels.none(String::isEmpty) }
}

/**
 * Exactly the same host, a leading `www.` aside. A parent domain does not count: a logo may be
 * borrowed from one, a password may not.
 */
public fun isSameSite(address: String, pageHost: String): Boolean {
    val host = hostOf(address) ?: return false
    return host.removePrefix("www.") == hostOf(pageHost)?.removePrefix("www.")
}

private val WebSchemes = listOf("https://", "http://")
