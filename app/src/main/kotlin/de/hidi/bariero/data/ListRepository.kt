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
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.SystemClock
import de.hidi.bariero.BuildConfig
import de.hidi.bariero.core.CustomList
import de.hidi.bariero.core.DomainSet
import de.hidi.bariero.core.Lenient
import de.hidi.bariero.core.ListParser
import de.hidi.bariero.core.RuleSet
import de.hidi.bariero.core.Settings
import de.hidi.bariero.core.UserLists
import de.hidi.bariero.core.UserRules
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.OkHttpClient
import okhttp3.Request

/** Was ueber eine heruntergeladene Liste bekannt ist. */
@Serializable
data class ListState(
    val entries: Int = 0,
    /** Zuletzt erfolgreich beim Anbieter nachgefragt */
    val checked: Long = 0,
    /** Seitdem liegt der jetzige Inhalt vor */
    val changed: Long = 0,
    val etag: String? = null,
    val failed: Boolean = false,
)

/** @param ready nach dem Start ist nachgesehen, was da ist und was fehlt */
data class ListsStatus(val domains: Int = 0, val refreshing: Boolean = false, val loaded: Boolean = false, val ready: Boolean = false)

private class Unusable(message: String) : IOException(message)

/** Laedt Sperrlisten, uebersetzt sie in [RuleSet] und haelt sie aktuell. */
class ListRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val userLists: UserListStore,
) {

    private val directory = File(context.filesDir, "listen")
    private val compiled = File(directory, "regeln.bin")
    private val stateFile = File(directory, "stand.json")

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.MINUTES)
        .build()

    private val working = Mutex()

    /** Aus welchem Stand die geltenden Regeln uebersetzt sind, siehe [fingerprint] */
    @Volatile
    private var compiledFrom: Int? = null

    @Volatile
    private var lastAttempt = 0L

    @Volatile
    var rules: RuleSet = RuleSet.EMPTY
        private set

    private val mutableStates = MutableStateFlow<Map<String, ListState>>(emptyMap())
    val states: StateFlow<Map<String, ListState>> = mutableStates.asStateFlow()

    private val mutableStatus = MutableStateFlow(ListsStatus())
    val status: StateFlow<ListsStatus> = mutableStatus.asStateFlow()

    /** Zaehlt hoch, wenn sich aendert, was gesperrt wird */
    private val mutableVersion = MutableStateFlow(0)
    val version: StateFlow<Int> = mutableVersion.asStateFlow()

    private data class Wanted(val id: String, val url: String)

    init {
        scope.launch(Dispatchers.IO) {
            guarded { working.withLock { loadCompiled() } }
            var applied = settings.current.selection()
            guarded { refreshIfStale() }
            mutableStatus.update { it.copy(ready = true) }
            settings.settings.map { it.selection() }.distinctUntilChanged().collect {
                if (it != applied) {
                    applied = it
                    guarded { apply() }
                }
            }
        }
        scope.launch {
            userLists.lists.combine(version) { lists, _ -> lists }.collect { lists ->
                synchronized(this@ListRepository) { rules = rules.with(lists.rules()) }
            }
        }
    }

    /** Ein Fehler, etwa bei vollem Speicher, darf das Beobachten der Auswahl nicht beenden. */
    private suspend fun guarded(work: suspend () -> Unit) = try {
        work()
    } catch (ex: IOException) {
        Journal.warn("Listen nicht vollstaendig bearbeitet", ex)
    }

    private fun Settings.selection() = lists to customLists

    private fun wanted(): List<Wanted> {
        val current = settings.current
        return current.lists.mapNotNull(Catalog::find).map { Wanted(it.id, it.url) } +
            current.customLists.map { Wanted(it.id, it.url) }
    }

    private fun contentFile(id: String) = File(directory, "$id.txt")

    /**
     * Welche Listen in welcher Fassung vorliegen. Weicht das von [compiledFrom] ab, wurde die App
     * etwa zwischen Herunterladen und Uebersetzen beendet, und es gilt noch der alte Stand.
     */
    private fun fingerprint(): Int = wanted().filter { contentFile(it.id).exists() }
        .map { "${it.id} ${mutableStates.value[it.id]?.changed}" }.sorted().hashCode()

    private fun loadCompiled() {
        stateFile.readTextOrNull()?.let {
            try {
                mutableStates.value = Lenient.decodeFromString(STATES, it)
            } catch (ex: IllegalArgumentException) {
                Journal.warn("Stand der Listen unlesbar", ex)
            }
        }
        if (compiled.exists()) {
            try {
                DataInputStream(compiled.inputStream().buffered()).use { input ->
                    if (input.readInt() != MAGIC) throw IOException("Falsche Fassung")
                    val from = input.readInt()
                    publish(DomainSet.readFrom(input), DomainSet.readFrom(input))
                    compiledFrom = from
                }
            } catch (ex: IOException) {
                Journal.warn("Uebersetzte Listen unlesbar, baue sie neu", ex)
            }
        }
        if (compiledFrom != fingerprint()) compile()
    }

    private fun publish(blocklist: DomainSet, exceptions: DomainSet) {
        synchronized(this) {
            rules = RuleSet(userLists.lists.value.rules(), blocklist, exceptions)
        }
        mutableStatus.update { it.copy(domains = blocklist.size, loaded = blocklist.size > 0) }
        mutableVersion.update { it + 1 }
    }

    /** Uebersetzt, was heruntergeladen ist. */
    private fun compile() {
        val wanted = wanted()
        val files = wanted.map { contentFile(it.id) }.filter { it.exists() }
        if (files.isEmpty() && wanted.isNotEmpty()) {
            Journal.warn("Noch keine Liste geladen, es gilt der bisherige Stand")
            return
        }
        val from = fingerprint()
        val blocklist = DomainSet.Builder()
        val exceptions = DomainSet.Builder(wildcard = true)
        for (file in files) {
            file.forEachLine { line ->
                if (line.startsWith(ListParser.EXCEPTION)) exceptions.add(line.substring(ListParser.EXCEPTION.length))
                else blocklist.add(line)
            }
        }
        val newBlocklist = blocklist.build()
        val newExceptions = exceptions.build()
        publish(newBlocklist, newExceptions)
        compiledFrom = from
        try {
            compiled.replaceAtomically { stream ->
                DataOutputStream(stream).apply {
                    writeInt(MAGIC)
                    writeInt(from)
                    newBlocklist.writeTo(this)
                    newExceptions.writeTo(this)
                    flush()
                }
            }
        } catch (ex: IOException) {
            // Sie gelten trotzdem, und beim naechsten Start faellt der Unterschied auf
            Journal.warn("Uebersetzte Listen nicht gespeichert", ex)
        }
        Journal.info("Listen uebersetzt: ${newBlocklist.size} Domains aus ${files.size} Listen")
    }

    /** Auswahl hat sich geaendert: Fehlendes holen, Abgewaehltes wegraeumen. */
    private suspend fun apply() = working.withLock {
        val wanted = wanted()
        val missing = wanted.filter { !contentFile(it.id).exists() }
        // Schon Vorhandenes gilt sofort, auch wenn das Herunterladen dauert
        val previous = mutableStates.value.keys
        if (missing.size < wanted.size || wanted.isEmpty()) compile()
        if (missing.isNotEmpty()) {
            fetch(missing)
            compile()
        }
        removeUnused(previous)
    }

    /**
     * @param only welche Listen nachgefragt werden, ohne Angabe alle
     * @return false, wenn mindestens eine Liste nicht geladen werden konnte
     */
    suspend fun refresh(only: (String) -> Boolean = { true }): Boolean = withContext(Dispatchers.IO) {
        working.withLock {
            lastAttempt = SystemClock.elapsedRealtime()
            val wanted = wanted()
            if (wanted.isEmpty()) {
                compile()
                return@withLock true
            }
            fetch(wanted.filter { only(it.id) })
            val states = wanted.map { mutableStates.value[it.id] }
            if (compiledFrom != fingerprint()) compile()
            removeUnused(mutableStates.value.keys)
            states.all { it != null && !it.failed }
        }
    }

    /**
     * Holt nach, was veraltet ist oder zuletzt nicht zu erreichen war. Ohne Netz geschieht nichts.
     * Die empfohlene Auswahl wiegt je Durchgang etwa 5 MB und rechnet ein paar Sekunden. Am
     * Ladekabel geschieht das oefter, im Akkubetrieb seltener und im Mobilfunk am seltensten.
     */
    suspend fun refreshIfStale() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity.activeNetwork == null) return
        val metered = connectivity.isActiveNetworkMetered
        if (metered && settings.current.wifiOnly) return

        val now = System.currentTimeMillis()
        val maxAge = when {
            metered -> MAX_AGE_METERED
            context.getSystemService(BatteryManager::class.java).isCharging -> MAX_AGE_CHARGING
            else -> MAX_AGE
        }
        val due = wanted().map { it.id }.filter { id ->
            val state = mutableStates.value[id]
            state == null || state.failed || now - state.checked > maxAge
        }.toSet()
        val recently = lastAttempt > 0 && SystemClock.elapsedRealtime() - lastAttempt < RETRY_AFTER
        if (due.isNotEmpty() && !recently) refresh { it in due }
    }

    private suspend fun fetch(lists: List<Wanted>) {
        mutableStatus.update { it.copy(refreshing = true) }
        try {
            val parallel = Semaphore(3)
            coroutineScope {
                lists.map { async(Dispatchers.IO) { parallel.withPermit { fetch(it) } } }.awaitAll()
            }
            saveStates()
        } finally {
            mutableStatus.update { it.copy(refreshing = false) }
        }
    }

    private fun fetch(list: Wanted) {
        val now = System.currentTimeMillis()
        val old = mutableStates.value[list.id]
        val file = contentFile(list.id)
        val new = try {
            val request = Request.Builder().url(list.url)
                .header("User-Agent", "Bariero/${BuildConfig.VERSION_NAME} (Android)")
                .apply { if (old?.etag != null && file.exists()) header("If-None-Match", old.etag) }
                .build()
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 304 && old != null -> old.copy(checked = now, failed = false)
                    !response.isSuccessful -> throw Unusable("HTTP ${response.code}")
                    // Anmeldeseiten von WLANs kommen gern mit Status 200
                    response.body.contentType()?.subtype == "html" -> throw Unusable("Webseite statt Liste")
                    else -> {
                        var entries = 0
                        file.replaceAtomically { out ->
                            val writer = out.bufferedWriter()
                            response.body.charStream().forEachShortLine(MAX_LINE, MAX_LENGTH) { line ->
                                ListParser.parse(line) {
                                    writer.write(it)
                                    writer.write("\n")
                                    if (++entries > MAX_ENTRIES) throw Unusable("Zu viele Adressen")
                                }
                            }
                            writer.flush()
                            // Bricht vor dem Umbenennen ab, die alte Fassung bleibt also
                            if (entries == 0) throw Unusable("Keine Adressen enthalten")
                        }
                        ListState(entries, checked = now, changed = now, etag = response.header("ETag"))
                    }
                }
            }
        } catch (ex: IOException) {
            // Meldungen anderer Herkunft koennen Adressen enthalten und gehoeren nicht ins Protokoll
            val name = if (Catalog.find(list.id) != null) list.id else "(eigene)"
            if (ex is Unusable) Journal.warn("Liste $name nicht geladen: ${ex.message}")
            else Journal.warn("Liste $name nicht geladen", ex)
            (old ?: ListState()).copy(failed = true)
        } catch (ex: IllegalArgumentException) {
            Journal.warn("Adresse einer Liste ungueltig", ex)
            (old ?: ListState()).copy(failed = true)
        }
        mutableStates.update { it + (list.id to new) }
    }

    private fun removeUnused(candidates: Set<String>) {
        val wanted = wanted().map { it.id }.toSet()
        val unused = candidates - wanted
        if (unused.isEmpty()) return
        unused.forEach { contentFile(it).delete() }
        mutableStates.update { it - unused }
        saveStates()
    }

    private fun saveStates() = try {
        stateFile.replaceText(Lenient.encodeToString(STATES, mutableStates.value))
    } catch (ex: IOException) {
        Journal.warn("Stand der Listen nicht gespeichert", ex)
    }

    /** Welche der gewaehlten Listen [host] sperren. Durchsucht die Dateien, also nicht nebenbei aufrufen. */
    suspend fun blockedBy(host: String): List<String> = withContext(Dispatchers.IO) {
        val wildcardEverywhere = rules.blocklist.wildcard
        val names = HashSet<String>()
        var name = host
        while ('.' in name) {
            if (name == host || wildcardEverywhere) names += name
            names += "*.$name"
            name = name.substringAfter('.')
        }
        wanted().filter { list ->
            val file = contentFile(list.id)
            try {
                file.exists() && file.useLines { lines -> lines.any { it in names } }
            } catch (_: IOException) {
                false
            }
        }.map { list ->
            Catalog.find(list.id)?.name ?: settings.current.customLists.firstOrNull { it.id == list.id }?.name ?: list.id
        }
    }

    /** Eigene Regeln, die mit den jetzigen Listen nichts bewirken. Liest Dateien. */
    suspend fun redundant(lists: UserLists): UserLists = withContext(Dispatchers.IO) {
        // Ohne geladene Listen saehe jede Freigabe ueberfluessig aus
        if (!status.value.loaded || status.value.refreshing) return@withContext UserLists.EMPTY
        val exceptions = ArrayList<String>()
        for (list in wanted()) {
            val file = contentFile(list.id)
            if (file.exists()) file.forEachLine {
                if (it.startsWith(ListParser.EXCEPTION)) exceptions += it.removePrefix(ListParser.EXCEPTION)
            }
        }
        lists.redundant(rules, exceptions)
    }

    fun rulesWith(user: UserRules) = rules.with(user)

    companion object {
        private const val MAGIC = 0x424C4B32
        // Weit ueber den groessten bekannten Listen, aber noch im Speicher zu bewaeltigen
        private const val MAX_LINE = 4096
        private const val MAX_LENGTH = 150_000_000L
        private const val MAX_ENTRIES = 5_000_000
        private val MAX_AGE_CHARGING = TimeUnit.HOURS.toMillis(24)
        private val MAX_AGE = TimeUnit.HOURS.toMillis(60)
        private val MAX_AGE_METERED = TimeUnit.DAYS.toMillis(5)
        private val RETRY_AFTER = TimeUnit.MINUTES.toMillis(15)
        private val STATES = MapSerializer(String.serializer(), ListState.serializer())

        fun customList(name: String, url: String) =
            CustomList(id = "eigene-" + java.lang.Long.toHexString(System.currentTimeMillis()), name = name, url = url)
    }
}
