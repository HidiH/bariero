package de.hidi.bariero.vpn

import de.hidi.bariero.core.Dns
import java.io.IOException
import java.net.InetAddress
import org.junit.Assert.assertThrows
import org.junit.Test

class PlainUpstreamTest {

    /** Eine Adresse nur fuer die eigene Leitung, ohne Angabe welcher: dorthin geht nie etwas. */
    @Test fun anUnreachableServerIsAnOrdinaryFailure() {
        val query = byteArrayOf(0, 7, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 'a'.code.toByte(), 2, 'd'.code.toByte(), 'e'.code.toByte(), 0, 0, 1, 0, 1)
        val upstream = PlainUpstream { listOf(InetAddress.getByName("fe80::1")) }
        assertThrows(IOException::class.java) { upstream.resolve(query, Dns.question(query)!!) }
    }
}
