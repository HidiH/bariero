/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import android.content.Context
import de.hidi.bariero.core.Backup
import de.hidi.bariero.core.Lenient
import de.hidi.bariero.core.Settings
import de.hidi.bariero.core.UserLists
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SettingsStore(context: Context, private val scope: CoroutineScope) {

    private val file = File(context.filesDir, "einstellungen.json")
    private val writing = Mutex()
    private val state = MutableStateFlow(load())
    val settings: StateFlow<Settings> = state.asStateFlow()
    val current get() = state.value

    private fun load(): Settings {
        file.readTextOrNull()?.let {
            try {
                return Lenient.decodeFromString(Settings.serializer(), it)
            } catch (ex: IllegalArgumentException) {
                Journal.warn("Einstellungen unlesbar, beginne mit der Voreinstellung", ex)
                return Settings()
            }
        }
        return Settings()
    }

    /** Gilt sofort, gespeichert wird im Hintergrund. */
    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val new = change(state.value)
        if (new == state.value) return
        state.value = new
        scope.launch(Dispatchers.IO) {
            // Immer den neuesten Stand schreiben, auch wenn sich Auftraege ueberholen
            writing.withLock { file.replaceText(Lenient.encodeToString(Settings.serializer(), state.value)) }
        }
    }
}

/** Eigene Sperren und Freigaben, eine Adresse je Zeile. */
class UserListStore(context: Context) {

    private val allowedFile = File(context.filesDir, "erlaubt.txt")
    private val blockedFile = File(context.filesDir, "gesperrt.txt")
    private val writing = Mutex()
    private val state = MutableStateFlow(UserLists(read(allowedFile), read(blockedFile)))
    val lists: StateFlow<UserLists> = state.asStateFlow()

    private fun read(file: File) =
        file.readTextOrNull().orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    /** Kehrt erst zurueck, wenn die Aenderung auf der Platte ist. */
    suspend fun update(change: (UserLists) -> UserLists) = writing.withLock {
        val old = state.value
        val new = change(old)
        withContext(Dispatchers.IO) {
            if (new.allowed != old.allowed) allowedFile.replaceText(new.allowed.joinToString("\n"))
            if (new.blocked != old.blocked) blockedFile.replaceText(new.blocked.joinToString("\n"))
        }
        state.value = new
    }
}

fun createBackup(lists: UserLists, settings: Settings, now: Long) =
    Backup(created = now, blocked = lists.blocked, allowed = lists.allowed, settings = settings)
