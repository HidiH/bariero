/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Hunderttausende Domains als sortierte Streuwerte: 8 Byte je Eintrag, Nachschlagen unter einer
 * Mikrosekunde. Eine Verwechslung ist bei 64 Bit praktisch ausgeschlossen.
 */
class DomainSet private constructor(
    private val hashes: LongArray,
    /** Enthaelt die Liste Platzhalter ("*.x"), gilt jeder Eintrag auch fuer Subdomains. */
    val wildcard: Boolean,
) {

    val size get() = hashes.size

    operator fun contains(host: String): Boolean =
        if (wildcard) containsOrParent(host) else contains(host, 0)

    private fun containsOrParent(host: String): Boolean {
        if (contains(host, 0)) return true
        var dot = host.indexOf('.')
        while (dot >= 0) {
            val next = host.indexOf('.', dot + 1)
            // Eine blosse Endung wie "com" wird nie geprueft
            if (next < 0) return false
            if (contains(host, dot + 1)) return true
            dot = next
        }
        return false
    }

    private fun contains(host: String, from: Int) =
        hashes.binarySearch(hash(host, from, host.length)) >= 0

    fun writeTo(out: DataOutputStream) {
        out.writeBoolean(wildcard)
        out.writeInt(hashes.size)
        val buffer = ByteBuffer.allocate(CHUNK * Long.SIZE_BYTES)
        var from = 0
        while (from < hashes.size) {
            val count = minOf(CHUNK, hashes.size - from)
            buffer.clear()
            buffer.asLongBuffer().put(hashes, from, count)
            out.write(buffer.array(), 0, count * Long.SIZE_BYTES)
            from += count
        }
    }

    /** Sammelt Eintraege aus beliebig vielen Listen. */
    class Builder(private var wildcard: Boolean = false) {
        private var items = LongArray(1 shl 12)
        private var count = 0

        fun add(domain: String) {
            val from = if (domain.startsWith("*.")) 2 else 0
            if (from > 0) wildcard = true
            if (domain.length == from) return
            if (count == items.size) items = items.copyOf(count * 2)
            items[count++] = hash(domain, from, domain.length)
        }

        fun build(): DomainSet {
            items.sort(0, count)
            var kept = 0
            for (i in 0 until count) {
                if (i == 0 || items[i] != items[i - 1]) items[kept++] = items[i]
            }
            return DomainSet(items.copyOf(kept), wildcard)
        }
    }

    companion object {

        private const val CHUNK = 8192

        val EMPTY = DomainSet(LongArray(0), wildcard = false)

        fun of(domains: Iterable<String>, wildcard: Boolean = false): DomainSet =
            Builder(wildcard).apply { domains.forEach(::add) }.build()

        fun readFrom(input: DataInputStream): DomainSet {
            val wildcard = input.readBoolean()
            val size = input.readInt()
            if (size !in 0..MAX_SIZE) throw IOException("Unglaubwuerdige Groesse: $size")
            val hashes = LongArray(size)
            val buffer = ByteBuffer.allocate(CHUNK * Long.SIZE_BYTES)
            var from = 0
            while (from < size) {
                val count = minOf(CHUNK, size - from)
                input.readFully(buffer.array(), 0, count * Long.SIZE_BYTES)
                buffer.clear()
                buffer.asLongBuffer().get(hashes, from, count)
                from += count
            }
            return DomainSet(hashes, wildcard)
        }

        private const val MAX_SIZE = 10_000_000

        // FNV-1a, 64 Bit
        private fun hash(text: String, from: Int, to: Int): Long {
            var hash = -0x340d631b7bdddcdbL
            for (i in from until to) {
                hash = hash xor text[i].code.toLong()
                hash *= 0x100000001b3L
            }
            return hash
        }
    }
}
