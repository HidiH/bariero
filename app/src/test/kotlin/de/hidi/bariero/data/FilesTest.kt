/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `ersetzt ganz oder gar nicht`() {
        val file = folder.root.resolve("neu/regeln.txt")
        file.replaceText("alt")
        assertEquals("alt", file.readText())
        assertThrows(IOException::class.java) {
            file.replaceAtomically {
                it.write("halb".toByteArray())
                throw IOException("Speicher voll")
            }
        }
        assertEquals("alt", file.readText())
        file.replaceText("neu")
        assertEquals("neu", file.readText())
        assertEquals(listOf("regeln.txt"), file.parentFile!!.list()!!.toList())
    }

    @Test
    fun `teilt in Zeilen und laesst ueberlange weg`() {
        val long = "x".repeat(50_000)
        val lines = ArrayList<String>()
        "a.de\r\nb.de\n\n$long\n${"y".repeat(100)}\nc.de".reader().forEachShortLine(100, 1_000_000) { lines += it }
        assertEquals(listOf("a.de", "b.de", "y".repeat(100), "c.de"), lines)
    }

    @Test
    fun `findet jede Zeile auch ueber Puffergrenzen hinweg`() {
        val expected = List(20_000) { "host$it.beispiel.de" }
        val lines = ArrayList<String>()
        expected.joinToString("\n").reader().forEachShortLine(4096, 1_000_000) { lines += it }
        assertEquals(expected, lines)
    }

    @Test
    fun `eine endlose Zeile endet mit einem Fehler statt mit vollem Speicher`() {
        val endless = object : java.io.Reader() {
            override fun read(target: CharArray, offset: Int, length: Int): Int = length.also { target.fill('x', offset, offset + length) }
            override fun close() = Unit
        }
        assertThrows(IOException::class.java) { endless.forEachShortLine(4096, 10_000_000) { } }
    }

    @Test
    fun `liest Umlaute auch ueber die Puffergrenze`() {
        val text = "x" + "ä€".repeat(20_000)
        assertEquals(text, text.byteInputStream().readTextUpTo(200_000))
    }

    @Test
    fun `genau an der Grenze geht es noch`() {
        val text = "a".repeat(40_000)
        assertEquals(text, text.byteInputStream().readTextUpTo(40_000))
        assertThrows(IOException::class.java) { text.byteInputStream().readTextUpTo(39_999) }
    }

    @Test
    fun `hoert bei einem endlosen Strom rechtzeitig auf`() {
        var read = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 0
            override fun read(target: ByteArray, offset: Int, length: Int): Int = length.also { read += it }
        }
        assertThrows(IOException::class.java) { endless.readTextUpTo(100_000) }
        assertTrue("$read gelesen", read < 200_000)
    }
}
