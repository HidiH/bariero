package de.hidi.bariero.vpn

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CustomServerTest {

    @Test fun acceptsAddresses() {
        listOf("1.1.1.1", "1.1.1.1, 9.9.9.9", "2606:4700:4700::1111", "::1", "::ffff:1.2.3.4", "https://dns.example/dns-query")
            .forEach { assertNotNull(it, DnsEngine.custom(it)) }
    }

    /** Das Eingabefeld prueft nach jedem Zeichen, also muss jeder Anfang ohne Fehler durchgehen. */
    @Test fun survivesTyping() {
        listOf("2606:4700:4700::1111", "192.168.178.1, fe80::1", "https://[2606:4700::1]/dns-query").forEach { text ->
            for (length in 0..text.length) DnsEngine.custom(text.take(length))
        }
        listOf("", "2606:4700:", "a::b::c", ":::", "1.2.3", "1.2.3.256", "08.8.8.8", "1.2.3.4:53:", "\u0661.1.1.1", "https://")
            .forEach { assertNull(it, DnsEngine.custom(it)) }
    }
}
