/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero

import android.app.Application
import android.content.Context
import de.hidi.bariero.core.UserLists
import de.hidi.bariero.data.AppsRepository
import de.hidi.bariero.data.Journal
import de.hidi.bariero.data.ListRepository
import de.hidi.bariero.data.Reliability
import de.hidi.bariero.data.SettingsStore
import de.hidi.bariero.data.StatsRepository
import de.hidi.bariero.data.UserListStore
import de.hidi.bariero.vpn.DnsEngine
import de.hidi.bariero.vpn.NetworkWatcher
import de.hidi.bariero.vpn.RefreshJob
import de.hidi.bariero.vpn.ScreenWatcher
import de.hidi.bariero.vpn.TunnelController
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class BarieroApp : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        Journal.info("Start, Fassung ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.SDK_INT}")
        Reliability.lastExit(this)?.let(Journal::info)
        graph = AppGraph(this)
        RefreshJob.schedule(this, graph.settings.current.wifiOnly)
    }
}

/** Alles, was es in der App genau einmal gibt. */
class AppGraph(context: Context) {
    /** Ein Fehler im Hintergrund, etwa bei vollem Speicher, soll nicht den Filter mitreissen. */
    private val onError = CoroutineExceptionHandler { _, ex -> Journal.warn("Unerwarteter Fehler", ex) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + onError)
    val settings = SettingsStore(context, scope)
    val userLists = UserListStore(context)
    val stats = StatsRepository(context, scope)
    val lists = ListRepository(context, scope, settings, userLists)
    val apps = AppsRepository(context)
    val network = NetworkWatcher(context)
    val screen = ScreenWatcher(context)
    val engine = DnsEngine(context, scope, settings, lists, stats, network, screen)
    val tunnel = TunnelController(context, settings)

    init {
        scope.launch {
            // Startet Android den Dienst selbst, ist er bis dahin da
            delay(SERVICE_STARTS)
            tunnel.recover()
        }
        scope.launch {
            network.info.map { it.connected }.distinctUntilChanged().filter { it }.collect {
                delay(NETWORK_SETTLES)
                lists.refreshIfStale()
            }
        }
    }

    /** Haelt den Filter an. */
    fun pause(minutes: Int) {
        tunnel.pause(minutes)
        if (engine.blocksRemembered) tunnel.flushDnsCache()
    }

    /** Aendert die eigenen Regeln und sorgt dafuer, dass sie sofort greifen. */
    suspend fun changeRules(change: (UserLists) -> UserLists) {
        val before = userLists.lists.value
        userLists.update(change)
        val after = userLists.lists.value
        // Beim Freigeben ist das selten noetig: gesperrte Antworten merkt sich Android nur Sekunden,
        // ausser die App hat bei dunklem Bildschirm gefragt
        val stricter = (after.blocked - before.blocked.toSet()).isNotEmpty() || (before.allowed - after.allowed.toSet()).isNotEmpty()
        if (stricter || engine.blocksRemembered) tunnel.flushDnsCache()
    }

    private companion object {
        const val NETWORK_SETTLES = 3000L
        const val SERVICE_STARTS = 3000L
    }
}

val Context.graph: AppGraph get() = (applicationContext as BarieroApp).graph
