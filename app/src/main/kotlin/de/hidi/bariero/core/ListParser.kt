/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

import java.net.IDN

/**
 * Liest die gaengigen Formate fuer Sperrlisten: hosts-Dateien, reine Domainlisten, Adblock-Regeln
 * ("||x^") und dnsmasq. Alles wird auf drei Schreibweisen gebracht:
 *
 *     x.de      nur diese Adresse
 *     *.x.de    auch alle Unteradressen
 *     @@x.de    Ausnahme, gilt auch fuer Unteradressen
 *
 * Regeln, die auf DNS-Ebene nicht gehen (Pfade, Elemente, regulaere Ausdruecke), fallen weg.
 */
object ListParser {

    const val EXCEPTION = "@@"

    fun parse(raw: String, emit: (String) -> Unit) {
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.isEmpty()) return
        when (line[0]) {
            '#', '!', '[', '/' -> return
            '@' -> if (line.startsWith("@@||")) adblock(line.substring(4))?.let { emit(EXCEPTION + it) }
            '|' -> if (line.startsWith("||")) adblock(line.substring(2))?.let { emit("*.$it") }
            else -> when {
                line.startsWith("address=/") || line.startsWith("local=/") || line.startsWith("server=/") ->
                    domain(line.substringAfter('/').substringBefore('/'))?.let { emit("*.$it") }
                else -> hosts(line, emit)
            }
        }
    }

    private fun adblock(rule: String): String? {
        val end = rule.indexOfAny(charArrayOf('^', '$', '|', '/'))
        val rest = if (end < 0) "" else rule.substring(end)
        // "^" und "^|" meinen den ganzen Host. $important aendert daran nichts, andere
        // Optionen schraenken die Regel auf etwas ein, das im DNS nicht zu sehen ist.
        if (rest !in HOST_ENDS) return null
        return domain((if (end < 0) rule else rule.substring(0, end)).removePrefix("*."))
    }

    private fun hosts(line: String, emit: (String) -> Unit) {
        // "x.de##.werbung" blendet im Browser ein Element aus und sperrt nicht die ganze Seite
        if (COSMETIC.any { it in line }) return
        val tokens = line.substringBefore('#').trim().split(WHITESPACE)
        val names = if (tokens.size > 1 && isAddress(tokens[0])) tokens.drop(1) else tokens.take(1)
        for (name in names) {
            if (name.startsWith("*.")) domain(name.substring(2))?.let { emit("*.$it") }
            else domain(name)?.let(emit)
        }
    }

    private fun isAddress(token: String) = ':' in token || token.all { it.isDigit() || it == '.' }

    /** Bringt einen Namen in die Form, in der er auch in einer DNS-Anfrage steht, sonst null. */
    fun domain(text: String): String? {
        var name = text.trim().trimEnd('.').lowercase()
        if (name.any { it.code > 127 }) {
            name = try { IDN.toASCII(name).lowercase() } catch (_: IllegalArgumentException) { return null }
        }
        if (name.length !in 3..253 || name in LOCAL_NAMES) return null
        var label = 0
        var dots = 0
        for (c in name) {
            when (c) {
                '.' -> {
                    if (label == 0) return null
                    label = 0
                    dots++
                }
                in 'a'..'z', in '0'..'9', '-', '_' -> if (++label > 63) return null
                else -> return null
            }
        }
        if (dots == 0) return null
        // Eine Endung nur aus Ziffern ist eine IP-Adresse
        return name.takeIf { name.substringAfterLast('.').any { it !in '0'..'9' } }
    }

    private val WHITESPACE = Regex("\\s+")
    private val COSMETIC = listOf("##", "#@", "#?", "#$")
    private val HOST_ENDS = setOf("", "^", "^|", "|", "^\$important", "^|\$important", "\$important", "^\$all", "^\$document")
    private val LOCAL_NAMES = setOf("localhost.localdomain", "ip6-localhost", "ip6-loopback")
}
