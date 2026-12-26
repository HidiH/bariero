/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

/** Das Noetigste aus RFC 1035, direkt auf den Bytes der Anfrage. */
object Dns {

    const val TYPE_A = 1
    const val TYPE_PTR = 12
    const val TYPE_AAAA = 28

    const val OK = 0
    const val UNKNOWN_NAME = 3

    private const val HEADER = 12
    private const val RCODE_SERVFAIL = 2
    private const val TYPE_SOA = 6
    private const val TYPE_OPT = 41
    private const val SOA = 22

    class Question(val host: String, val type: Int, val end: Int)

    /** Liest die Frage, oder null, wenn es keine gewoehnliche DNS-Anfrage ist. */
    fun question(message: ByteArray): Question? {
        if (message.size < HEADER + 5) return null
        val isResponse = message[2].toInt() and 0x80 != 0
        val opcode = message[2].toInt() shr 3 and 0x0F
        if (isResponse || opcode != 0 || u16(message, 4) != 1) return null

        val name = StringBuilder()
        var at = HEADER
        while (true) {
            if (at >= message.size) return null
            val length = message[at].toInt() and 0xFF
            at++
            if (length == 0) break
            // In einer Frage gibt es keine Verweise (beide oberen Bits)
            if (length > 63 || at + length > message.size || name.length > 253) return null
            if (name.isNotEmpty()) name.append('.')
            for (i in at until at + length) {
                val c = (message[i].toInt() and 0xFF).toChar()
                name.append(if (c in 'A'..'Z') c + 32 else c)
            }
            at += length
        }
        if (at + 4 > message.size) return null
        return Question(name.toString(), u16(message, at), at + 4)
    }

    /**
     * "Gibt es, zeigt aber ins Leere": 0.0.0.0 beziehungsweise ::, sonst eine leere Antwort.
     *
     * @param ttl so viele Sekunden darf sich Android die Antwort merken und fragt nicht wieder
     */
    fun blocked(query: ByteArray, question: Question, ttl: Int): ByteArray {
        val address = when (question.type) {
            TYPE_A -> 4
            TYPE_AAAA -> 16
            else -> return nothing(query, question, ttl)
        }
        val response = reply(query, question, rcode = 0, answers = 1, extra = 12 + address)
        var at = question.end
        at = put16(response, at, 0xC000 or HEADER) // Name: siehe Frage
        at = put16(response, at, question.type)
        at = put16(response, at, 1) // Klasse IN
        at = put32(response, at, ttl)
        put16(response, at, address)
        return response
    }

    /** Leere Antwort. Erst der SOA-Eintrag erlaubt es Android, sich auch die zu merken. */
    private fun nothing(query: ByteArray, question: Question, ttl: Int): ByteArray {
        val response = reply(query, question, rcode = 0, answers = 0, extra = 12 + SOA)
        put16(response, 8, 1)
        var at = question.end
        at = put16(response, at, 0xC000 or HEADER)
        at = put16(response, at, TYPE_SOA)
        at = put16(response, at, 1)
        at = put32(response, at, ttl)
        at = put16(response, at, SOA)
        at += 2 // zwei leere Namen: Server und Verwalter
        for (value in intArrayOf(1, 3600, 600, 86400, ttl)) at = put32(response, at, value)
        return response
    }

    fun failure(query: ByteArray, question: Question): ByteArray =
        reply(query, question, RCODE_SERVFAIL, answers = 0, extra = 0)

    private fun reply(query: ByteArray, question: Question, rcode: Int, answers: Int, extra: Int): ByteArray {
        val response = query.copyOf(question.end + extra)
        response.fill(0, question.end, response.size)
        val recursionDesired = query[2].toInt() and 0x01
        response[2] = (0x80 or recursionDesired).toByte()
        response[3] = (0x80 or rcode).toByte() // Rekursion verfuegbar
        put16(response, 6, answers)
        put16(response, 8, 0)
        put16(response, 10, 0) // EDNS aus der Anfrage faellt weg
        return response
    }

    fun id(message: ByteArray) = u16(message, 0)

    fun withId(message: ByteArray, id: Int) = message.copyOf().also { put16(it, 0, id) }

    /** Wie die Anfrage ausging: [OK], [UNKNOWN_NAME] ... */
    fun rcode(message: ByteArray) = message[3].toInt() and 0x0F

    /** Dieselbe Antwort, aber niemand darf sie sich laenger als [max] Sekunden merken. */
    fun limitTtl(message: ByteArray, max: Int): ByteArray {
        if (message.size < HEADER) return message
        val result = message.copyOf()
        var at = HEADER
        repeat(u16(message, 4)) { at = skipName(message, at) + 4 }
        repeat(u16(message, 6) + u16(message, 8) + u16(message, 10)) {
            at = skipName(message, at)
            // Unvollstaendig oder unlesbar: was bis hier geaendert wurde, stimmt trotzdem
            if (at + 10 > message.size) return result
            // EDNS legt in dieses Feld etwas anderes. Groesse oben: vorzeichenlos vergleichen.
            val ttl = u16(message, at + 4) shl 16 or u16(message, at + 6)
            if (u16(message, at) != TYPE_OPT && (ttl < 0 || ttl > max)) put32(result, at + 4, max)
            at += 10 + u16(message, at + 8)
        }
        return result
    }

    /** @return die Stelle hinter dem Namen, bei kaputten Nachrichten irgendwo hinter dem Ende */
    private fun skipName(message: ByteArray, start: Int): Int {
        var at = start
        while (at < message.size) {
            val length = message[at].toInt() and 0xFF
            if (length == 0) return at + 1
            if (length and 0xC0 == 0xC0) return at + 2
            at += 1 + length
        }
        return message.size
    }

    fun isTruncated(message: ByteArray) = message.size > 2 && message[2].toInt() and 0x02 != 0

    /** Passt [response] zur Anfrage? Schuetzt vor verspaeteten und untergeschobenen Antworten. */
    fun answers(response: ByteArray, query: ByteArray, question: Question): Boolean {
        if (response.size < HEADER || response[2].toInt() and 0x80 == 0 || id(response) != id(query)) return false
        // Manche Server lassen die Frage bei Fehlern weg
        if (u16(response, 4) == 0) return true
        if (response.size < question.end) return false
        for (i in HEADER until question.end) {
            if (lower(response[i]) != lower(query[i])) return false
        }
        return true
    }

    private fun lower(b: Byte): Int = if (b in 65..90) b + 32 else b.toInt()

    /**
     * Namen, die nur der eigene Router kennt ("fritz.box", "drucker.lan", Rueckwaertssuche im
     * Heimnetz). Im Internet gaebe es darauf nur ein "gibt es nicht".
     */
    fun isLocal(host: String): Boolean {
        if (host.isEmpty()) return false
        if ('.' !in host) return true
        if (LOCAL_SUFFIXES.any { host == it || host.endsWith(".$it") }) return true
        return host.endsWith(".in-addr.arpa") && PRIVATE_REVERSE.any { host.endsWith(it) }
    }

    private val LOCAL_SUFFIXES = listOf(
        "fritz.box", "speedport.ip", "local", "lan", "home", "internal", "intranet", "localdomain", "home.arpa",
    )
    private val PRIVATE_REVERSE = listOf(".10.in-addr.arpa", ".168.192.in-addr.arpa", ".254.169.in-addr.arpa") +
        (16..31).map { ".$it.172.in-addr.arpa" }

    private fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun put32(b: ByteArray, at: Int, value: Int) = put16(b, put16(b, at, value ushr 16), value)

    private fun put16(b: ByteArray, at: Int, value: Int): Int {
        b[at] = (value shr 8).toByte()
        b[at + 1] = value.toByte()
        return at + 2
    }
}
