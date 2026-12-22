/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kurzes Protokoll im Speicher zum Weitergeben bei Problemen. Hier stehen nie Adressen, App-Namen
 * oder Netznamen.
 */
object Journal {

    private const val TAG = "Bariero"
    private const val SIZE = 400
    private val lines = ArrayDeque<String>()

    fun info(text: String) {
        Log.i(TAG, text)
        add("I $text")
    }

    fun warn(text: String, cause: Throwable? = null) {
        val full = if (cause == null) text else "$text: ${cause.javaClass.simpleName}"
        Log.w(TAG, full)
        add("W $full")
    }

    @Synchronized
    private fun add(text: String) {
        if (lines.size == SIZE) lines.removeFirst()
        lines.addLast(SimpleDateFormat("dd.MM. HH:mm:ss", Locale.ROOT).format(Date()) + " " + text)
    }

    @Synchronized
    fun text() = lines.joinToString("\n")
}
