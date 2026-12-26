package com.passmanager.items

/**
 * [address] as a page the browser may be asked to open, or null. An address can come from an imported file,
 * so only http and https pass: `intent:` or `file:` would let the file choose what is started. One typed
 * without a scheme is taken to be https.
 */
internal fun webPage(address: String): String? {
    val typed = address.trim()
    val scheme = WebSchemes.firstOrNull { typed.startsWith(it, ignoreCase = true) }
    val rest = typed.drop(scheme?.length ?: 0)
    val host = rest.takeWhile { it !in "/?#" }
    return when {
        typed.any { it.isWhitespace() || it.isISOControl() || it == '\\' } -> null
        // "bank.com@elsewhere.com" reads as one site and opens the other.
        host.isEmpty() || '@' in host -> null
        // Without a scheme, "example.com" is a site; "tel:112" and "home modem" are not.
        scheme == null && (':' in host || '.' !in host) -> null
        // The scheme as Android matches it, whatever case it was typed in.
        else -> (scheme ?: "https://") + rest
    }
}

private val WebSchemes = listOf("https://", "http://")
