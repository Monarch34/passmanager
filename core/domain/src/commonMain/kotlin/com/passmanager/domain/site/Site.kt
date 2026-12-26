package com.passmanager.domain.site

/**
 * The host of a web address in lower case, or null when it has none that can be compared.
 *
 * It decides where a password is offered, so it refuses what it would have to interpret: a user
 * part, a backslash, a letter outside ASCII, or a scheme other than http and https
 * (`com.example.app` would read as a host under `.app`).
 */
public fun hostOf(address: String): String? {
    if (address.any(Char::isWhitespace)) return null
    val scheme = WebSchemes.firstOrNull { address.startsWith(it, ignoreCase = true) }
    val authority = address.drop(scheme?.length ?: 0).takeWhile { it !in "/?#" }
    val host = authority.substringBefore(':')
    val port = authority.substringAfter(':', missingDelimiterValue = "0")
    if (port.isEmpty() || port.any { it !in '0'..'9' }) return null
    // Before lower-casing, which turns some letters outside ASCII (the Kelvin sign) into ASCII ones.
    if (host.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '.' && it != '-' }) return null
    val labels = host.split('.')
    return host.lowercase().takeIf { labels.size >= 2 && labels.none(String::isEmpty) }
}

/** The same host but for a leading `www.`. A parent domain or a subdomain does not count. */
public fun isSameSite(address: String, pageHost: String): Boolean {
    val host = hostOf(address) ?: return false
    return host.removePrefix("www.") == hostOf(pageHost)?.removePrefix("www.")
}

private val WebSchemes = listOf("https://", "http://")
