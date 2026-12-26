package de.hidi.bariero.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketTest {

    private val device = byteArrayOf(10, 0, 0, 2)
    private val server = byteArrayOf(203.toByte(), 0, 113, 1)

    private fun query(host: String, type: Int, edns: Boolean = false): ByteArray {
        val name = host.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() } + 0
        val head = listOf<Byte>(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, if (edns) 1 else 0)
        val opt = if (edns) listOf<Byte>(0, 0, 41, 16, 0, 0, 0, 0, 0, 0, 0) else emptyList()
        return (head + name + listOf<Byte>(0, type.toByte(), 0, 1) + opt).toByteArray()
    }

    private fun ip(protocol: Int, transport: ByteArray): ByteArray {
        val size = 20 + transport.size
        val head = byteArrayOf(0x45, 0, (size shr 8).toByte(), size.toByte(), 0, 7, 0x40, 0, 64, protocol.toByte(), 0, 0)
        return head + device + server + transport
    }

    private fun udp(payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return ip(17, byteArrayOf(0xC0.toByte(), 1, 0, 53, (size shr 8).toByte(), size.toByte(), 0, 0) + payload)
    }

    /** Einerkomplement-Summe ueber ein Paket samt Pruefsumme muss 0 ergeben. */
    private fun assertChecksums(packet: ByteArray, protocol: Int) {
        assertEquals("IP", 0, Packet.checksum(packet, 0, 20, 0))
        val length = packet.size - 20
        val pseudo = packet.copyOfRange(12, 20) + byteArrayOf(0, protocol.toByte(), (length shr 8).toByte(), length.toByte())
        val whole = pseudo + packet.copyOfRange(20, packet.size)
        assertEquals("Transport", 0, Packet.checksum(whole, 0, whole.size, 0))
    }

    /** Bekanntes Beispiel, damit sich Erzeugen und Pruefen nicht gemeinsam irren koennen */
    @Test fun checksumOfAKnownHeader() {
        val header = "45000073000040004011" + "0000" + "c0a80001c0a800c7"
        val bytes = header.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(0xB861, Packet.checksum(bytes, 0, 20, 0))
    }

    @Test fun readsTheQuestion() {
        val question = Dns.question(query("WwW.Example.COM", Dns.TYPE_AAAA))!!
        assertEquals("www.example.com", question.host)
        assertEquals(Dns.TYPE_AAAA, question.type)
    }

    @Test fun repliesSwapAddressesAndPorts() {
        for (payload in listOf(ByteArray(0), ByteArray(1) { 9 }, ByteArray(1400) { it.toByte() })) {
            val buffer = udp(query("a.de", 1)).copyOf(32767)
            val packet = Packet.parse(buffer, udp(query("a.de", 1)).size)!!
            assertArrayEquals(query("a.de", 1), packet.udpPayload())
            val reply = packet.udpReply(payload)
            assertChecksums(reply, 17)
            val parsed = Packet.parse(reply, reply.size)!!
            assertArrayEquals(server, parsed.source)
            assertArrayEquals(device, parsed.destination)
            assertEquals(53, parsed.sourcePort)
            assertEquals(0xC001, parsed.destinationPort)
            assertArrayEquals(payload, parsed.udpPayload())
        }
    }

    @Test fun refusesTcp() {
        val syn = byteArrayOf(0xC0.toByte(), 1, 3, 0x55, 0, 0, 0, 5, 0, 0, 0, 0, 0x50, 2, 1, 0, 0, 0, 0, 0)
        val packet = Packet.parse(ip(6, syn), 40)!!
        assertEquals(853, packet.destinationPort)
        val reset = packet.tcpReset()!!
        assertChecksums(reset, 6)
        assertEquals("bestaetigt Folgenummer + 1", 6, reset[20 + 11].toInt())
        assertEquals("RST und ACK", 0x14, reset[20 + 13].toInt())
        assertNull("nie auf ein RST antworten", Packet.parse(reset, reset.size)!!.tcpReset())
    }

    @Test fun blockedAnswers() {
        val a = query("ads.com", Dns.TYPE_A, edns = true)
        val question = Dns.question(a)!!
        val reply = Dns.blocked(a, question, 5)
        assertEquals(Dns.id(a), Dns.id(reply))
        assertTrue(Dns.answers(reply, a, question))
        assertEquals("eine Antwort, keine Zusaetze", listOf<Byte>(0, 1, 0, 1, 0, 0, 0, 0), reply.slice(4..11))
        assertEquals("NOERROR", 0x80.toByte(), reply[3])
        assertEquals("Dauer, Laenge, 0.0.0.0", listOf<Byte>(0, 0, 0, 5, 0, 4, 0, 0, 0, 0), reply.takeLast(10))

        val aaaa = query("ads.com", Dns.TYPE_AAAA)
        assertEquals(28 + (aaaa.size), Dns.blocked(aaaa, Dns.question(aaaa)!!, 5).size)

        val https = query("ads.com", 65)
        val empty = Dns.blocked(https, Dns.question(https)!!, 5)
        assertEquals("keine Antwort, aber ein SOA", listOf<Byte>(0, 1, 0, 0, 0, 1, 0, 0), empty.slice(4..11))
        assertEquals(https.size + 12 + 22, empty.size)
        assertEquals("so lange merken", listOf<Byte>(0, 0, 0, 5), empty.takeLast(4))
    }

    @Test fun limitsHowLongAnswersAreRemembered() {
        fun hex(text: String) = text.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        fun answer(cname: String, address: String, soa: String) = hex(
            "0007 8180 0001 0002 0001 0001" + "0161 0264 65 00 0001 0001" +
                "C00C 0005 0001 $cname 0004 0162 C00E" + // Verweis mitten im Namen
                "0162 C00E 0001 0001 $address 0004 0A000001" +
                "00 0006 0001 $soa 0002 0000" +
                "00 0029 04D0 FFFF8000 0000", // EDNS: hier stehen Schalter, keine Dauer
        )
        val long = answer("00015180", "FFFFFFFF", "0000003D")
        assertArrayEquals(answer("0000003C", "0000003C", "0000003C"), Dns.limitTtl(long, 60))
        val short = answer("0000003C", "00000000", "00000001")
        assertArrayEquals(short, Dns.limitTtl(short, 60))
        assertEquals("unveraendert", 1, long[34].toInt())
        // Abgeschnittenes kommt vor und darf nie werfen
        for (length in 0..long.size) assertEquals(length, Dns.limitTtl(long.copyOf(length), 60).size)
    }

    @Test fun readsHowItEnded() {
        val q = query("a.de", 1)
        assertEquals(2, Dns.rcode(Dns.failure(q, Dns.question(q)!!)))
        assertEquals(Dns.OK, Dns.rcode(Dns.blocked(q, Dns.question(q)!!, 5)))
    }

    @Test fun failureAnswer() {
        val q = query("a.de", 1)
        assertEquals(0x82.toByte(), Dns.failure(q, Dns.question(q)!!)[3])
    }

    @Test fun onlyMatchingAnswersAreAccepted() {
        val q = query("a.de", 1)
        val question = Dns.question(q)!!
        val good = Dns.blocked(q, question, 5)
        assertTrue(Dns.answers(good, q, question))
        assertFalse("andere Nummer", Dns.answers(Dns.withId(good, 7), q, question))
        assertFalse("andere Frage", Dns.answers(Dns.blocked(query("b.de", 1), Dns.question(query("b.de", 1))!!, 5), q, question))
        assertFalse("eine Frage ist keine Antwort", Dns.answers(q, q, question))
        assertFalse(Dns.answers(ByteArray(3), q, question))
    }

    @Test fun nonsenseNeverCrashes() {
        assertNull(Dns.question(ByteArray(0)))
        assertNull(Packet.parse(ByteArray(0), 0))
        assertNull("IPv6", Packet.parse(ByteArray(60) { 0x60 }, 60))
        val valid = udp(query("www.example.com", 1, edns = true))
        val random = java.util.Random(1)
        repeat(200_000) {
            val broken = valid.copyOf(random.nextInt(valid.size + 1))
            repeat(random.nextInt(6)) { if (broken.isNotEmpty()) broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
            val packet = Packet.parse(broken, broken.size) ?: return@repeat
            packet.tcpReset()
            val payload = packet.udpPayload() ?: return@repeat
            val question = Dns.question(payload) ?: return@repeat
            assertNotNull(packet.udpReply(Dns.blocked(payload, question, 5)))
        }
    }

    @Test fun localNames() {
        listOf("fritz.box", "drucker.fritz.box", "nas", "nas.lan", "x.local", "5.178.168.192.in-addr.arpa", "1.0.20.172.in-addr.arpa")
            .forEach { assertTrue(it, Dns.isLocal(it)) }
        listOf("heise.de", "notfritz.box", "local.de", "8.8.8.8.in-addr.arpa", "1.0.32.172.in-addr.arpa", "")
            .forEach { assertFalse(it, Dns.isLocal(it)) }
    }
}
