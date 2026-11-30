package com.andy.jellywave

/**
 * Turns the server address the user typed into a base URL.
 *
 * With no scheme, domain names get https:// so the password is never sent in the clear,
 * and home addresses (IPs, localhost, bare names, .local, an explicit port) keep http://,
 * since a server on the home network usually has no certificate.
 */
object ServerAddress {
    private val localSuffixes = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".localdomain")
    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Jellyfin's default HTTPS port, the only non-443 port that means HTTPS. */
    private const val JELLYFIN_HTTPS_PORT = "8920"

    fun normalize(input: String): String {
        val s = input.trim().trimEnd('/')
        if (s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)) return s
        return (if (isLocal(s)) "http://" else "https://") + s
    }

    /** True for an address with no scheme that should use plain http://. */
    fun isLocal(address: String): Boolean {
        val hostPort = address.substringBefore('/')
        // IPv6 literal, with or without brackets.
        if (hostPort.startsWith("[") || hostPort.count { it == ':' } > 1) return true
        val host = hostPort.substringBefore(':').lowercase()
        val port = hostPort.substringAfter(':', "")
        if (port.isNotEmpty()) return port != "443" && port != JELLYFIN_HTTPS_PORT
        return host == "localhost" ||
            !host.contains('.') ||
            ipv4.matches(host) ||
            localSuffixes.any { host.endsWith(it) }
    }
}
