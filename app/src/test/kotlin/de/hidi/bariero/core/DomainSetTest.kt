package de.hidi.bariero.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class DomainSetTest {

    @Test fun hostsListBlocksOnlyExactNames() {
        val set = DomainSet.of(listOf("ads.example.com", "tracker.net"))
        assertFalse(set.wildcard)
        assertTrue("tracker.net" in set)
        assertFalse("sub.tracker.net" in set)
        assertFalse("example.com" in set)
    }

    @Test fun wildcardListBlocksSubdomains() {
        val set = DomainSet.of(listOf("*.tracker.net"))
        assertTrue(set.wildcard)
        assertTrue("tracker.net" in set)
        assertTrue("a.b.tracker.net" in set)
        assertFalse("nottracker.net" in set)
        assertFalse("net" in set)
    }

    @Test fun emptyAndDuplicates() {
        assertFalse("a.com" in DomainSet.EMPTY)
        assertEquals(0, DomainSet.of(emptyList()).size)
        assertEquals(1, DomainSet.of(listOf("a.com", "a.com", "*.a.com")).size)
    }

    @Test fun survivesSavingAndLoading() {
        for (count in listOf(0, 1, 8192, 20_000)) {
            val names = (1..count).map { "h$it.example.com" }
            val set = DomainSet.of(names)
            val bytes = ByteArrayOutputStream().also { set.writeTo(DataOutputStream(it)) }.toByteArray()
            val loaded = DomainSet.readFrom(DataInputStream(ByteArrayInputStream(bytes)))
            assertEquals(count, loaded.size)
            assertEquals(set.wildcard, loaded.wildcard)
            assertTrue(names.all { it in loaded })
            assertFalse("other.com" in loaded)
        }
    }

    /** Echte Listen, einfach und langsam nachgerechnet: LISTEN=/pfad/a,/pfad/b ./gradlew test */
    @Test fun agreesWithPlainSearchOnRealLists() {
        val files = System.getenv("LISTEN")?.split(",")?.map(::File)
        assumeTrue(files != null)
        for (file in files!!) {
            val entries = HashSet<String>()
            file.forEachLine { line ->
                ListParser.parse(line) { if (!it.startsWith(ListParser.EXCEPTION)) entries += it }
            }
            assertTrue("${file.name} ist leer", entries.isNotEmpty())
            val set = DomainSet.of(entries)
            val plain = entries.mapTo(HashSet()) { it.removePrefix("*.") }
            fun slow(host: String): Boolean {
                if (host in plain) return true
                if (!set.wildcard) return false
                return host.indices.filter { host[it] == '.' }.map { host.substring(it + 1) }
                    .any { '.' in it && it in plain }
            }
            val names = plain.filterIndexed { i, _ -> i % maxOf(1, plain.size / 500) == 0 }
            val probes = names + names.map { "x.$it" } + names.map { "a.b.$it" } + names.map { "x$it" } +
                names.map { it.substringAfter('.') } + listOf("www.google.com", "heise.de", "localhost")
            val start = System.nanoTime()
            val actual = probes.map { it in set }
            val time = (System.nanoTime() - start) / probes.size
            probes.forEachIndexed { i, it -> assertEquals("${file.name}: $it", slow(it), actual[i]) }
            println("LISTE ${file.name}: ${entries.size} Eintraege, ${set.size} im Set, ${actual.count { it }}/${probes.size} gesperrt, $time ns")
        }
    }
}
