/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.system.OsConstants
import androidx.annotation.MainThread
import de.hidi.bariero.core.AppMode
import de.hidi.bariero.core.Settings
import de.hidi.bariero.data.AppFilter
import de.hidi.bariero.data.Journal
import de.hidi.bariero.graph
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ein Tunnel nur fuer DNS: hinein fuehren allein die Adressen unserer gedachten DNS-Server, der
 * uebrige Verkehr laeuft wie ohne VPN. Es geht nichts ueber fremde Server.
 */
class BarieroVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var loop: TunnelLoop? = null
    private var observing = false
    private var evenRound = false
    private var lastStart = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        // Laeuft er schon, soll dort nicht kurz etwas Falsches stehen
        val state = graph.tunnel.state.value
        val notification =
            if (observing) notification(state)
            else Notifications.status(this, graph.settings.current, state, emptyList(), 0, DnsStatus())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(Notifications.STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(Notifications.STATUS_ID, notification)
        }

        // So startet Android ein "durchgehend aktives VPN", etwa nach dem Neustart
        if (intent?.action == SERVICE_INTERFACE) graph.settings.update { it.copy(enabled = true) }
        if (!graph.settings.current.enabled) {
            shutDown()
            return START_NOT_STICKY
        }
        // Jedes Mal: nach schnellem Aus und Ein laeuft derselbe Dienst weiter, die Waechter sind aber fort
        GuardJob.schedule(this)
        GuardService.start(this)
        if (!observing) {
            observing = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                graph.tunnel.alwaysOn = { isAlwaysOn }
                graph.tunnel.lockdown = { isLockdownEnabled }
            }
            observe()
        }
        scope.launch { synchronized(lock) { if (loop == null) establish() } }
        return START_STICKY
    }

    @OptIn(FlowPreview::class)
    private fun observe() {
        val graph = graph
        val settings = graph.settings.settings

        scope.launch {
            settings.map { it.enabled }.distinctUntilChanged().collect {
                if (!it) withContext(Dispatchers.Main) { shutDown() }
            }
        }
        scope.launch {
            val apps = settings.map { Triple(it.appMode, it.appRules, it.selectedApps) }.distinctUntilChanged().drop(1).map { }
            merge(apps, graph.tunnel.flushRequests).debounce(REBUILD_DELAY).collect { establish() }
        }
        scope.launch {
            settings.map { it.pausedUntil }.distinctUntilChanged().collectLatest { until ->
                val left = until - System.currentTimeMillis()
                if (until > 0) {
                    if (left > 0) delay(left)
                    graph.tunnel.resume()
                }
            }
        }
        scope.launch {
            val shown = settings.map { Triple(it.enabled, it.pausedUntil, it.dns) }.distinctUntilChanged()
            combine(shown, graph.tunnel.state, graph.screen.on, graph.engine.status) { _, state, on, _ -> state to on }.collectLatest { (state, on) ->
                if (!settings.value.enabled) return@collectLatest
                updateNotification(state)
                // Bei dunklem Bildschirm sieht sie niemand, beim Einschalten wird sie aufgefrischt
                if (!on) return@collectLatest
                var seen = graph.stats.recentlyBlocked()
                graph.stats.changes.drop(1).conflate().collect {
                    delay(NOTIFICATION_DELAY)
                    val blocked = graph.stats.recentlyBlocked()
                    if (blocked != seen) {
                        seen = blocked
                        updateNotification(state)
                    }
                }
            }
        }
    }

    private fun updateNotification(state: TunnelState) = Notifications.show(this, notification(state))

    private fun notification(state: TunnelState) = Notifications.status(
        this, graph.settings.current, state, graph.stats.recentlyBlocked(), graph.stats.blockedSince(startOfToday()), graph.engine.status.value,
    )

    private fun establish() = synchronized(lock) {
        if (!graph.settings.current.enabled) return
        val old = loop
        if (old == null) graph.tunnel.report(TunnelState.STARTING)
        val settings = graph.settings.current
        if (settings.appMode == AppMode.SELECTED && installedOnly(settings.selectedApps).isEmpty()) {
            // Ohne Auswahl wuerde Android alle Apps in den Tunnel schicken
            old?.close()
            loop = null
            graph.tunnel.report(TunnelState.NO_APPS)
            return
        }
        val descriptor = try {
            configure(settings).establish()
        } catch (ex: RuntimeException) {
            Journal.warn("Tunnel nicht aufgebaut", ex)
            null
        }
        if (descriptor == null) {
            Journal.warn("Android verweigert den Tunnel")
            old?.close()
            loop = null
            graph.tunnel.report(TunnelState.FAILED)
            return
        }
        loop = TunnelLoop(descriptor, graph.engine::handle, ::onBroken)
        old?.close()
        graph.tunnel.report(TunnelState.ON)
        Journal.info(if (old == null) "Tunnel steht" else "Tunnel erneuert")
    }

    private fun configure(settings: Settings): Builder {
        val builder = Builder()
            .setSession("Bariero")
            .setMtu(1500)
            .setBlocking(true)
            // IPv6 laeuft am Tunnel vorbei, sonst waere es gesperrt
            .allowFamily(OsConstants.AF_INET6)
        try {
            builder.addAddress(ADDRESS, 24)
        } catch (_: IllegalArgumentException) {
            builder.addAddress(FALLBACK_ADDRESS, 24)
        }
        for (server in SERVERS) {
            val address = InetAddress.getByName(server)
            builder.addDnsServer(address)
            builder.addRoute(address, 32)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        val add: (String) -> Builder = when (settings.appMode) {
            AppMode.ALL -> builder::addDisallowedApplication
            AppMode.SELECTED -> builder::addAllowedApplication
        }
        val apps = installedOnly(
            when (settings.appMode) {
                AppMode.ALL -> AppFilter.excluded(settings) + packageName
                AppMode.SELECTED -> settings.selectedApps
            },
        ).sorted()
        apps.forEach { add(it) }
        // Bei gleicher App-Liste fuehrt Android das alte Netz samt gemerkten DNS-Antworten weiter,
        // und eben Gesperrtes ginge noch durch. Ein doppelter Eintrag aendert an der Auswahl
        // nichts, erzwingt aber ein neues Netz.
        evenRound = !evenRound
        if (evenRound) add(apps.first())
        return builder
    }

    private fun installedOnly(apps: Set<String>) = apps.filter {
        try {
            packageManager.getApplicationInfo(it, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Der Tunnel ist weg, ohne dass wir ihn geschlossen haben. */
    private fun onBroken(broken: TunnelLoop) {
        scope.launch {
            delay(REBUILD_DELAY)
            synchronized(lock) {
                // Inzwischen schon ersetzt
                if (loop !== broken) return@launch
                loop = null
            }
            if (prepare(this@BarieroVpnService) == null) establish() else giveUp()
        }
    }

    /** Ein anderes VPN hat uebernommen, oder die Erlaubnis wurde entzogen. */
    override fun onRevoke() = giveUp()

    private fun giveUp() {
        Journal.info("VPN-Erlaubnis entzogen")
        // Beendet wird der Dienst dort, wo die Einstellung beobachtet wird
        graph.settings.update { it.copy(enabled = false, pausedUntil = 0) }
    }

    /** Auf dem Hauptthread, damit sich ein neuer Start nicht dazwischenschiebt. */
    @MainThread
    private fun shutDown() {
        // Inzwischen wieder eingeschaltet
        if (graph.settings.current.enabled) return
        synchronized(lock) {
            loop?.close()
            loop = null
        }
        graph.tunnel.report(TunnelState.OFF)
        GuardJob.cancel(this)
        GuardService.stop(this)
        // Aus und wieder ein ist ein neuer Anfang
        graph.engine.endDetour()
        graph.stats.save()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Mit Nummer: ist schon ein neuer Start unterwegs, bleibt der Dienst
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        graph.tunnel.alwaysOn = { null }
        graph.tunnel.lockdown = { false }
        scope.cancel()
        synchronized(lock) {
            loop?.close()
            loop = null
        }
        graph.tunnel.report(TunnelState.OFF)
        super.onDestroy()
    }

    private companion object {
        // Fuer Dokumentation reserviertes Netz (RFC 5737), kommt im Internet nicht vor
        const val ADDRESS = "203.0.113.69"
        const val FALLBACK_ADDRESS = "192.168.50.1"
        val SERVERS = listOf("203.0.113.1", "203.0.113.2")
        const val REBUILD_DELAY = 1200L
        const val NOTIFICATION_DELAY = 15_000L
    }
}
