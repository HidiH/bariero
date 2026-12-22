/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

/** Ein IPv4-Paket aus dem Tunnel und die passende Antwort darauf. */
class Packet private constructor(
    private val bytes: ByteArray,
    private val headerLength: Int,
    private val length: Int,
) {

    val protocol get() = bytes[9].toInt() and 0xFF
    val source get() = bytes.copyOfRange(12, 16)
    val destination get() = bytes.copyOfRange(16, 20)
    val sourcePort get() = u16(headerLength)
    val destinationPort get() = u16(headerLength + 2)

    fun udpPayload(): ByteArray? {
        val end = headerLength + u16(headerLength + 4)
        if (end > length || end < headerLength + UDP_HEADER) return null
        return bytes.copyOfRange(headerLength + UDP_HEADER, end)
    }

    /** UDP-Paket in Gegenrichtung. */
    fun udpReply(payload: ByteArray): ByteArray {
        val reply = reverseHeader(UDP, UDP_HEADER + payload.size)
        val at = IP_HEADER
        put16(reply, at, destinationPort)
        put16(reply, at + 2, sourcePort)
        put16(reply, at + 4, UDP_HEADER + payload.size)
        payload.copyInto(reply, at + UDP_HEADER)
        // Null hiesse "ohne Pruefsumme", dafuer steht die gleichwertige 0xFFFF
        put16(reply, at + 6, transportChecksum(reply, UDP).let { if (it == 0) 0xFFFF else it })
        return reply
    }

    /**
     * Lehnt eine TCP-Verbindung ab. Android probiert bei "Privates DNS: automatisch" erst eine
     * verschluesselte Verbindung; ohne Absage wartet es auf die Zeitueberschreitung.
     */
    fun tcpReset(): ByteArray? {
        if (length < headerLength + TCP_HEADER) return null
        val flags = bytes[headerLength + 13].toInt()
        if (flags and TCP_RST != 0) return null
        val dataOffset = (bytes[headerLength + 12].toInt() and 0xF0) shr 2
        var consumed = length - headerLength - dataOffset
        if (flags and TCP_SYN != 0) consumed++
        if (flags and TCP_FIN != 0) consumed++

        val reply = reverseHeader(TCP, TCP_HEADER)
        val at = IP_HEADER
        put16(reply, at, destinationPort)
        put16(reply, at + 2, sourcePort)
        if (flags and TCP_ACK != 0) bytes.copyInto(reply, at + 4, headerLength + 8, headerLength + 12)
        put32(reply, at + 8, u32(headerLength + 4) + consumed)
        reply[at + 12] = (TCP_HEADER shl 2).toByte()
        reply[at + 13] = (TCP_RST or TCP_ACK).toByte()
        put16(reply, at + 16, transportChecksum(reply, TCP))
        return reply
    }

    private fun reverseHeader(protocol: Int, payloadLength: Int): ByteArray {
        val packet = ByteArray(IP_HEADER + payloadLength)
        packet[0] = 0x45 // Version 4, 20 Byte Kopf
        put16(packet, 2, packet.size)
        put16(packet, 6, 0x4000) // nicht zerlegen
        packet[8] = 64
        packet[9] = protocol.toByte()
        bytes.copyInto(packet, 12, 16, 20)
        bytes.copyInto(packet, 16, 12, 16)
        put16(packet, 10, checksum(packet, 0, IP_HEADER, 0))
        return packet
    }

    private fun transportChecksum(packet: ByteArray, protocol: Int): Int {
        val transportLength = packet.size - IP_HEADER
        var pseudo = protocol + transportLength
        for (i in 12 until 20 step 2) pseudo += (packet[i].toInt() and 0xFF shl 8) or (packet[i + 1].toInt() and 0xFF)
        return checksum(packet, IP_HEADER, transportLength, pseudo)
    }

    private fun u16(at: Int) = (bytes[at].toInt() and 0xFF shl 8) or (bytes[at + 1].toInt() and 0xFF)
    private fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)

    companion object {
        const val TCP = 6
        const val UDP = 17

        private const val IP_HEADER = 20
        private const val UDP_HEADER = 8
        private const val TCP_HEADER = 20
        private const val TCP_FIN = 0x01
        private const val TCP_SYN = 0x02
        private const val TCP_RST = 0x04
        private const val TCP_ACK = 0x10

        /** Null bei allem, was kein vollstaendiges IPv4-Paket mit TCP oder UDP ist. */
        fun parse(buffer: ByteArray, size: Int): Packet? {
            if (size < IP_HEADER || buffer[0].toInt() and 0xF0 != 0x40) return null
            val headerLength = (buffer[0].toInt() and 0x0F) * 4
            val length = (buffer[2].toInt() and 0xFF shl 8) or (buffer[3].toInt() and 0xFF)
            if (headerLength < IP_HEADER || length > size || length < headerLength + UDP_HEADER) return null
            // Zerlegte Pakete: DNS-Anfragen passen immer in eines
            if (((buffer[6].toInt() and 0x3F shl 8) or (buffer[7].toInt() and 0xFF)) != 0) return null
            val protocol = buffer[9].toInt() and 0xFF
            if (protocol != UDP && protocol != TCP) return null
            return Packet(buffer.copyOf(length), headerLength, length)
        }

        internal fun checksum(b: ByteArray, from: Int, length: Int, start: Int): Int {
            var sum = start.toLong()
            var i = from
            val end = from + length
            while (i + 1 < end) {
                sum += (b[i].toInt() and 0xFF shl 8) or (b[i + 1].toInt() and 0xFF)
                i += 2
            }
            if (i < end) sum += b[i].toInt() and 0xFF shl 8
            while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
            return sum.inv().toInt() and 0xFFFF
        }

        private fun put16(b: ByteArray, at: Int, value: Int) {
            b[at] = (value shr 8).toByte()
            b[at + 1] = value.toByte()
        }

        private fun put32(b: ByteArray, at: Int, value: Int) {
            put16(b, at, value ushr 16)
            put16(b, at + 2, value)
        }
    }
}
