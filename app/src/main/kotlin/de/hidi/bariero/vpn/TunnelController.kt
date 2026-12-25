/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import de.hidi.bariero.data.Journal
import de.hidi.bariero.data.SettingsStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TunnelState {
    OFF, STARTING, ON,
    /** Laeuft, aber es ist keine App ausgewaehlt */
    NO_APPS,
    /** Android verweigert den Tunnel */
    FAILED,
}

/** Ein- und Ausschalten von ueberall: App, Kachel, Benachrichtigung, Verknuepfung. */
class TunnelController(private val context: Context, private val settings: SettingsStore) {

    private val mutableState = MutableStateFlow(TunnelState.OFF)
    val state: StateFlow<TunnelState> = mutableState.asStateFlow()

    private val mutableFlush = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flushRequests: SharedFlow<Unit> = mutableFlush

    /** Null, wenn die Erlaubnis da ist, sonst die Nachfrage von Android. */
    fun permissionRequest(): Intent? = VpnService.prepare(context)

    /** @return false, wenn erst die App geoeffnet werden muss */
    fun start(): Boolean {
        if (permissionRequest() != null) return false
        settings.update { it.copy(enabled = true, pausedUntil = 0) }
        return startService()
    }

    /**
     * Schaltet wieder ein, was laufen sollte, es aber nicht tut. Android beendet die App etwa fuer
     * eine Datensicherung oder bei knappem Speicher und startet den Dienst danach nicht immer neu.
     * Eine Pause gilt weiter, und ein anderes VPN wird nicht verdraengt.
     */
    fun recover() {
        if (!settings.current.enabled || state.value != TunnelState.OFF && state.value != TunnelState.FAILED) return
        // Erst nachsehen, dann fragen: schon prepare() wuerde das andere VPN beenden
        if (otherVpnActive() || permissionRequest() != null) return
        Journal.info("Filter war aus, obwohl er laufen sollte, wird wieder eingeschaltet")
        if (!startService()) Notifications.show(context, Notifications.stopped(context))
    }

    private fun otherVpnActive(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") // Der Ersatz meldet sich erst spaeter, hier zaehlt der Augenblick
        return manager.allNetworks.any { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@any false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                // Unser eigenes ist nach einem Abbruch manchmal noch einen Moment zu sehen
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || capabilities.ownerUid != Process.myUid())
        }
    }

    private fun startService(): Boolean =
        try {
            ContextCompat.startForegroundService(context, Intent(context, BarieroVpnService::class.java))
            true
        } catch (ex: IllegalStateException) {
            // Seit Android 12 aus dem Hintergrund nur mit Ausnahme erlaubt
            Journal.warn("Dienst darf nicht aus dem Hintergrund starten", ex)
            false
        }

    fun stop() = settings.update { it.copy(enabled = false, pausedUntil = 0) }

    fun pause(minutes: Int) = settings.update {
        it.copy(pausedUntil = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes.toLong()))
    }

    fun resume() {
        settings.update { it.copy(pausedUntil = 0) }
        flushDnsCache()
    }

    /**
     * Android merkt sich DNS-Antworten. Was gerade gesperrt wurde, ginge sonst weiter durch, bis
     * die alte Antwort verfaellt. Offene Verbindungen der Apps reissen dabei kurz ab, also nur
     * rufen, wenn etwas dazugekommen ist. Mehrere Bitten hintereinander werden zusammengefasst.
     */
    fun flushDnsCache() {
        mutableFlush.tryEmit(Unit)
    }

    /** Ob Android den Dienst von selbst wieder startet. Null, solange er nicht laeuft. */
    @Volatile
    var alwaysOn: () -> Boolean? = { null }
        internal set

    /**
     * Ob Android "Verbindungen ohne VPN blockieren" durchsetzt. Durch unser VPN laeuft nur DNS, alles
     * andere kommt dann nicht mehr durch.
     */
    @Volatile
    var lockdown: () -> Boolean = { false }
        internal set

    internal fun report(state: TunnelState) {
        mutableState.value = state
    }
}
