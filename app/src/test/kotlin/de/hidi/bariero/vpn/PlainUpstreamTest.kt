package de.hidi.bariero.vpn

import de.hidi.bariero.core.Dns
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlainUpstreamTest {

    private val query = byteArrayOf(0, 7, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 'a'.code.toByte(), 2, 'd'.code.toByte(), 'e'.code.toByte(), 0, 0, 1, 0, 1)

    /** Merkt sich, wie oft gesendet werden sollte, und laesst es nie dazu kommen. */
    private class NoWay : Binding {
        var tries = 0
        override fun bind(socket: DatagramSocket) = refuse()
        override fun bind(socket: Socket) = refuse()
        private fun refuse() {
            tries++
            throw IOException("Netz gewechselt")
        }
    }

    @Test fun sendsNothingWithoutItsNetwork() {
        val binding = NoWay()
        val upstream = PlainUpstream(binding) { listOf(InetAddress.getByName("127.0.0.1")) }
        assertThrows(IOException::class.java) { upstream.resolve(query, Dns.question(query)!!) }
        assertEquals(2, binding.tries)
    }

    @Test fun stopsWhenTheServersAreGone() {
        val binding = NoWay()
        val upstream = PlainUpstream(binding) { if (binding.tries == 0) listOf(InetAddress.getByName("127.0.0.1")) else emptyList() }
        assertThrows(IOException::class.java) { upstream.resolve(query, Dns.question(query)!!) }
        assertEquals(1, binding.tries)
    }

    @Test fun triesBothKindsOfAddresses() {
        val servers = listOf("::1", "::2", "127.0.0.1").map(InetAddress::getByName)
        assertEquals(listOf(servers[0], servers[2]), PlainUpstream.select(servers))
        assertEquals(servers.take(2), PlainUpstream.select(servers.take(2)))
        assertEquals(servers.take(1), PlainUpstream.select(servers.take(1)))
        assertEquals(servers.take(0), PlainUpstream.select(servers.take(0)))
    }

    /** Eine Adresse nur fuer die eigene Leitung, ohne Angabe welcher: dorthin geht nie etwas. */
    @Test fun anUnreachableServerIsAnOrdinaryFailure() {
        val upstream = PlainUpstream { listOf(InetAddress.getByName("fe80::1")) }
        assertThrows(IOException::class.java) { upstream.resolve(query, Dns.question(query)!!) }
    }
}
