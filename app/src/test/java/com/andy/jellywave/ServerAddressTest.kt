package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAddressTest {
    private fun n(s: String) = ServerAddress.normalize(s)

    @Test fun domainsGetHttps() {
        assertEquals("https://andyfin.vandeberg.co", n("andyfin.vandeberg.co"))
        assertEquals("https://jelly.example.com", n("  jelly.example.com/ "))
        assertEquals("https://jelly.example.com/jellyfin", n("jelly.example.com/jellyfin/"))
        assertEquals("https://jelly.example.com:443", n("jelly.example.com:443"))
        assertEquals("https://jelly.example.com:8920", n("jelly.example.com:8920"))
    }

    @Test fun homeAddressesKeepHttp() {
        assertEquals("http://192.168.1.20:8096", n("192.168.1.20:8096"))
        assertEquals("http://192.168.1.20", n("192.168.1.20"))
        assertEquals("http://localhost:8096", n("localhost:8096"))
        assertEquals("http://nas:8096", n("nas:8096"))
        assertEquals("http://nas", n("nas"))
        assertEquals("http://jellyfin.local", n("jellyfin.local"))
        assertEquals("http://media.home.arpa", n("media.home.arpa"))
        assertEquals("http://jelly.example.com:8096", n("jelly.example.com:8096"))
        assertEquals("http://[fe80::1]:8096", n("[fe80::1]:8096"))
    }

    @Test fun typedSchemeIsKept() {
        assertEquals("http://andyfin.vandeberg.co", n("http://andyfin.vandeberg.co"))
        assertEquals("https://192.168.1.20:8920", n("https://192.168.1.20:8920/"))
        assertEquals("HTTPS://Jelly.Example.com", n("HTTPS://Jelly.Example.com"))
    }
}
