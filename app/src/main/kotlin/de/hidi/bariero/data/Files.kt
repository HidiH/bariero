/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Schreibt erst daneben und benennt dann um: bricht es mittendrin ab, bleibt die alte Fassung heil. */
fun File.replaceAtomically(write: (OutputStream) -> Unit) {
    parentFile?.mkdirs()
    val temporary = File("$path.tmp")
    try {
        temporary.outputStream().buffered().use(write)
        if (!temporary.renameTo(this)) throw IOException("Konnte $name nicht ersetzen")
    } finally {
        temporary.delete()
    }
}

fun File.replaceText(text: String) = replaceAtomically { it.write(text.toByteArray()) }

fun File.readTextOrNull(): String? = try { if (exists()) readText() else null } catch (_: IOException) { null }
