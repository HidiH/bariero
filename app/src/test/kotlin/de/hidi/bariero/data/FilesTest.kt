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
import org.junit.Test

class FilesTest {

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
