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
import de.hidi.bariero.core.Lenient
import de.hidi.bariero.core.StatsSnapshot
import de.hidi.bariero.core.StatsStore
import de.hidi.bariero.core.Verdict
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Das Original schrieb bei jeder einzelnen DNS-Anfrage die ganze Statistik auf dem Hauptthread und
 * fror dadurch ein. Hier wird im Speicher gezaehlt und nur selten gespeichert: lieber fehlen nach
 * einem Absturz ein paar Minuten, als dass das Geraet staendig schreibt.
 */
class StatsRepository(context: Context, private val scope: CoroutineScope) {

    private val store = StatsStore()
    private val file = File(context.filesDir, "statistik.json")
    private val disk = Mutex()
    private val saveScheduled = AtomicBoolean(false)
    private val version = MutableStateFlow(0L)

    /** Zuletzt gezeigter Stand, damit beim Oeffnen nicht erst Nullen dastehen */
    @Volatile
    var latest = StatsSnapshot()
        private set

    /** Aktueller Stand, hoechstens einmal je Sekunde und nur solange jemand zuschaut. */
    val snapshots: Flow<StatsSnapshot> = version
        .transform {
            latest = snapshot()
            emit(latest)
            delay(1000)
        }
        .flowOn(Dispatchers.Default)

    /** Zaehlt hoch, sobald es Neues gibt */
    val changes: Flow<Long> = version

    init {
        scope.launch(Dispatchers.IO) { disk.withLock { load() } }
    }

    fun record(host: String, verdict: Verdict, app: String?) {
        store.record(host, verdict, app, System.currentTimeMillis())
        version.update { it + 1 }
        saveSoon()
    }

    fun recentlyBlocked() = store.recentlyBlocked()

    fun blockedSince(time: Long) = store.blockedSince(time)

    private fun snapshot() = store.snapshot(System.currentTimeMillis())

    /** Auch auf der Platte sofort, sonst waere nach einem Prozessende alles wieder da. */
    fun clear() {
        scope.launch(Dispatchers.IO) {
            disk.withLock {
                store.clear(System.currentTimeMillis())
                version.update { it + 1 }
                write()
            }
        }
    }

    private fun load() {
        val text = file.readTextOrNull()
        if (text != null) {
            try {
                store.merge(Lenient.decodeFromString(StatsSnapshot.serializer(), text))
            } catch (ex: IllegalArgumentException) {
                Journal.warn("Statistik unlesbar, beginne von vorn", ex)
            }
        }
        version.update { it + 1 }
    }

    /** Sofort speichern, etwa beim Ausschalten. */
    fun save() {
        scope.launch(Dispatchers.IO) { disk.withLock { write() } }
    }

    private fun saveSoon() {
        if (!saveScheduled.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            delay(SAVE_DELAY)
            saveScheduled.set(false)
            disk.withLock { write() }
        }
    }

    private fun write() {
        try {
            file.replaceText(Lenient.encodeToString(StatsSnapshot.serializer(), snapshot()))
        } catch (ex: java.io.IOException) {
            Journal.warn("Statistik nicht gespeichert", ex)
        }
    }

    private companion object {
        const val SAVE_DELAY = 10 * 60_000L
    }
}
