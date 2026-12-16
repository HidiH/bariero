/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import de.hidi.bariero.core.Dns
import de.hidi.bariero.core.Packet
import de.hidi.bariero.core.Settings
import de.hidi.bariero.core.Verdict
import de.hidi.bariero.data.DnsServers
import de.hidi.bariero.data.Journal
import de.hidi.bariero.data.ListRepository
import de.hidi.bariero.data.SettingsStore
import de.hidi.bariero.data.StatsRepository
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Entscheidet ueber jede DNS-Anfrage aus dem Tunnel und beantwortet sie. */
class DnsEngine(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val lists: ListRepository,
    private val stats: StatsRepository,
    private val network: NetworkWatcher,
    private val screen: ScreenWatcher,
) {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val packages = context.packageManager
    private val appNames = ConcurrentHashMap<Int, String>()

    /** Bis dahin hat sich Android womoeglich noch gesperrte Antworten gemerkt */
    @Volatile
    private var rememberedUntil = 0L

    /** Wirkt ein Freigeben erst spaeter, weil Android nicht noch einmal fragt? */
    val blocksRemembered get() = SystemClock.elapsedRealtime() < rememberedUntil

    private val workers = Dispatchers.IO.limitedParallelism(MAX_PARALLEL)
    private val pending = AtomicInteger()
    private val failures = AtomicInteger()

    private val router = PlainUpstream { network.info.value.dns }
    @Volatile
    private var upstream: Upstream = router

    private val mutableTrouble = MutableStateFlow(false)
    /** Der DNS-Server antwortet seit einer Weile nicht, obwohl ein Netz da ist */
    val trouble: StateFlow<Boolean> = mutableTrouble.asStateFlow()

    init {
        network.onChanged = {
            upstream.onNetworkChanged()
            failures.set(0)
            mutableTrouble.value = false
        }
        scope.launch {
            settings.settings.map { Triple(it.dns, it.customDns, it.encryptDns) }.distinctUntilChanged().collect {
                val old = upstream
                upstream = createUpstream(settings.current, router)
                failures.set(0)
                mutableTrouble.value = false
                if (old !== upstream) old.close()
            }
        }
    }

    fun handle(packet: Packet, reply: (ByteArray) -> Unit) {
        if (packet.protocol == Packet.TCP) {
            packet.tcpReset()?.let(reply)
            return
        }
        if (packet.destinationPort != DNS_PORT) return
        val query = packet.udpPayload() ?: return
        val question = Dns.question(query) ?: return

        val paused = settings.current.isPaused(System.currentTimeMillis())
        val verdict = if (paused) Verdict.PASSED else lists.rules.verdict(question.host)
        // Vor der Antwort nachsehen: danach ist der Socket der App womoeglich schon zu
        val app = owner(packet)
        if (verdict.blocked) {
            reply(packet.udpReply(Dns.blocked(query, question, blockedTtl())))
            stats.record(question.host, verdict, app)
            return
        }
        stats.record(question.host, verdict, app)

        if (pending.incrementAndGet() > MAX_PENDING) {
            // Ohne Netz staut es sich. Wer noch wartet, fragt von selbst noch einmal.
            pending.decrementAndGet()
            return
        }
        scope.launch(workers) {
            val local = settings.current.localNames && Dns.isLocal(question.host) && network.info.value.dns.isNotEmpty()
            try {
                val answer = (if (local) router else upstream).resolve(query, question)
                reply(packet.udpReply(answer))
                if (!local) succeeded()
            } catch (ex: IOException) {
                reply(packet.udpReply(Dns.failure(query, question)))
                // Fuer den Router gilt das nicht: viele kennen die Namen im Heimnetz schlicht nicht
                if (!local) failed(ex)
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    /**
     * Manche Apps fragen gesperrte Adressen im Sekundentakt an und wecken jedes Mal das Geraet. Bei
     * dunklem Bildschirm gibt gerade niemand etwas frei, da darf sich Android die Antwort merken.
     */
    private fun blockedTtl(): Int {
        if (screen.on.value) return TTL_SCREEN_ON
        rememberedUntil = SystemClock.elapsedRealtime() + TTL_SCREEN_OFF * 1000L
        return TTL_SCREEN_OFF
    }

    private fun succeeded() {
        failures.set(0)
        if (mutableTrouble.value) mutableTrouble.value = false
    }

    private fun failed(cause: IOException) {
        if (failures.incrementAndGet() >= TROUBLE_AFTER && network.info.value.connected && !mutableTrouble.value) {
            Journal.warn("DNS-Server antwortet nicht", cause)
            mutableTrouble.value = true
        }
    }

    /** Das Paket der App hinter der Anfrage, seit Android 10 zu erfahren. */
    private fun owner(packet: Packet): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val uid = try {
            connectivity.getConnectionOwnerUid(
                Packet.UDP,
                InetSocketAddress(InetAddress.getByAddress(packet.source), packet.sourcePort),
                InetSocketAddress(InetAddress.getByAddress(packet.destination), packet.destinationPort),
            )
        } catch (_: RuntimeException) {
            return null
        }
        if (uid < 0) return null
        return appNames.getOrPut(uid) { packages.getPackagesForUid(uid)?.minOrNull().orEmpty() }.ifEmpty { null }
    }

    companion object {
        private const val DNS_PORT = 53
        private const val TTL_SCREEN_ON = 5
        private const val TTL_SCREEN_OFF = 300
        private const val MAX_PARALLEL = 64
        private const val MAX_PENDING = 512
        private const val TROUBLE_AFTER = 6

        fun createUpstream(settings: Settings, router: Upstream): Upstream {
            val server = DnsServers.find(settings.dns)
            return when {
                settings.dns == Settings.NETWORK_DNS -> router
                settings.dns == Settings.CUSTOM_DNS -> custom(settings.customDns) ?: router
                server == null -> router
                server.https != null && (settings.encryptDns || !server.plain) ->
                    HttpsUpstream(server.https, server.addresses.map(InetAddress::getByName))
                else -> server.addresses.map(InetAddress::getByName).let { PlainUpstream { it } }
            }
        }

        /** "1.2.3.4, 5.6.7.8" oder "https://..."; null, wenn es keines von beidem ist */
        fun custom(text: String): Upstream? {
            val value = text.trim()
            if (value.startsWith("https://")) {
                return try { HttpsUpstream(value, emptyList()) } catch (_: IllegalArgumentException) { null }
            }
            val addresses = value.split(',', ' ', ';').filter { it.isNotBlank() }
            if (addresses.isEmpty() || !addresses.all(::isAddress)) return null
            // Reine Zahlen, hier fragt getByName niemanden
            val parsed = addresses.map { InetAddress.getByName(it) }
            return PlainUpstream { parsed }
        }

        private fun isAddress(text: String): Boolean {
            val v4 = text.split('.')
            if (v4.size == 4 && v4.all { part -> part.length in 1..3 && part.all(Char::isDigit) && part.toInt() <= 255 }) return true
            return text.count { it == ':' } >= 2 && text.all { it in "0123456789abcdefABCDEF:." }
        }
    }
}
