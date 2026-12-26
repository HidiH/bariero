package de.hidi.bariero.vpn

import de.hidi.bariero.core.Settings
import de.hidi.bariero.data.DnsServers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    /** An den Server des Netzes geht nur, wer ihn gewaehlt hat. */
    @Test fun fallsBackToTheDefaultServer() {
        val router = PlainUpstream { emptyList() }
        fun upstream(dns: String, custom: String = "") = DnsEngine.createUpstream(Settings(dns = dns, customDns = custom, encryptDns = false), router)
        assertSame(router, upstream(Settings.NETWORK_DNS))
        val default = upstream(Settings.DEFAULT_DNS).addresses
        assertEquals(DnsServers.default.addresses, default.map { it.hostAddress })
        assertEquals(default, upstream("gibt-es-nicht").addresses)
        assertEquals(default, upstream(Settings.CUSTOM_DNS, "unfug").addresses)
        assertEquals(Settings.DEFAULT_DNS, DnsEngine.usable(Settings(dns = "gibt-es-nicht")).dns)
        assertEquals(Settings.DEFAULT_DNS, DnsEngine.usable(Settings(dns = Settings.CUSTOM_DNS, customDns = "unfug")).dns)
        for (known in listOf(Settings(dns = Settings.NETWORK_DNS), Settings(dns = "quad9"), Settings(dns = Settings.CUSTOM_DNS, customDns = "9.9.9.9"))) {
            assertSame(known, DnsEngine.usable(known))
        }
        assertEquals(listOf("9.9.9.9"), upstream(Settings.CUSTOM_DNS, "9.9.9.9").addresses.map { it.hostAddress })
    }
}
