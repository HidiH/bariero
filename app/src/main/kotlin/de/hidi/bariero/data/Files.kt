/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader

/** Schreibt erst daneben und benennt dann um: bricht es mittendrin ab, bleibt die alte Fassung heil. */
fun File.replaceAtomically(write: (OutputStream) -> Unit) {
    parentFile?.mkdirs()
    val temporary = File("$path.tmp")
    try {
        FileOutputStream(temporary).use { file ->
            val out = file.buffered()
            write(out)
            out.flush()
            // Sonst kann die umbenannte Datei leer sein, wenn das Geraet gleich darauf ausgeht
            file.fd.sync()
        }
        if (!temporary.renameTo(this)) throw IOException("Konnte $name nicht ersetzen")
    } finally {
        temporary.delete()
    }
}

fun File.replaceText(text: String) = replaceAtomically { it.write(text.toByteArray()) }

fun File.readTextOrNull(): String? = try { if (exists()) readText() else null } catch (_: IOException) { null }

/** @throws IOException wenn mehr als [limit] Bytes kommen */
fun InputStream.readTextUpTo(limit: Int): String {
    val collected = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) return collected.toString(Charsets.UTF_8.name())
        if (collected.size() + count > limit) throw IOException("Zu gross")
        collected.write(buffer, 0, count)
    }
}

/**
 * Wie forEachLine, haelt aber nie mehr als [longest] Zeichen fest. Laengere Zeilen fallen weg, eine
 * Adresse steht darin ohnehin nicht.
 *
 * @throws IOException wenn insgesamt mehr als [limit] Zeichen kommen
 */
fun Reader.forEachShortLine(longest: Int, limit: Long, action: (String) -> Unit) {
    val line = StringBuilder()
    val buffer = CharArray(16 * 1024)
    var tooLong = false
    var total = 0L
    fun finish() {
        if (!tooLong && line.isNotEmpty()) action(line.toString())
        line.setLength(0)
        tooLong = false
    }
    while (true) {
        val count = read(buffer)
        if (count < 0) return finish()
        total += count
        if (total > limit) throw IOException("Zu gross")
        var from = 0
        for (i in 0 until count) {
            if (buffer[i] != '\n' && buffer[i] != '\r') continue
            if (line.length + i - from > longest) tooLong = true else line.append(buffer, from, i - from)
            finish()
            from = i + 1
        }
        if (tooLong || line.length + count - from > longest) tooLong = true else line.append(buffer, from, count - from)
    }
}
