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
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import de.hidi.bariero.data.Journal
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkInfo(
    val connected: Boolean = false,
    /** Kennung dieser einen Verbindung. Nach dem naechsten Verbinden ist es eine andere. */
    val id: Long = NONE,
    val dns: List<InetAddress> = emptyList(),
    /**
     * "Privates DNS" steht in Android auf einem festen Anbieter. Dann gehen die Anfragen
     * verschluesselt an uns vorbei und nichts wird gesperrt.
     */
    val privateDns: String? = null,
    /** Vor dem Internet steht noch eine Anmeldeseite, etwa im Hotel */
    val portal: Boolean = false,
) {
    companion object {
        const val NONE = 0L
    }
}

/**
 * Das Netz unter dem Tunnel. Nach dem Standardnetz zu fragen fuehrt in die Irre: als solches meldet
 * Android den eigenen Tunnel, und Anfragen an dessen DNS-Server liefen im Kreis.
 */
class NetworkWatcher(context: Context) {

    private class Seen(var link: LinkProperties? = null, var capabilities: NetworkCapabilities? = null)

    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(NetworkInfo())
    val info: StateFlow<NetworkInfo> = state.asStateFlow()

    @Volatile
    var onChanged: () -> Unit = {}

    // Nur vom Faden der Rueckrufe benutzt
    private val networks = LinkedHashMap<Network, Seen>()
    private var current: Network? = null

    /** Dasselbe wie in [info], nur als Netz, an das sich Sockets binden lassen */
    @Volatile
    private var usable: Network? = null

    /** Seit Android 12 meldet das System nur das jeweils beste Netz, davor alle. */
    private val onlyBest = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (onlyBest) networks.clear()
            networks.getOrPut(network) { Seen() }
            // Eigenschaften folgen sofort danach
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            networks.getOrPut(network) { Seen() }.capabilities = capabilities
            publish()
        }

        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            networks.getOrPut(network) { Seen() }.link = link
            publish()
        }

        override fun onLost(network: Network) {
            networks.remove(network)
            publish()
        }
    }

    init {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val thread = HandlerThread("Netz").apply { start() }
            manager.registerBestMatchingNetworkCallback(request, callback, Handler(thread.looper))
        } else {
            manager.registerNetworkCallback(request, callback)
        }
    }

    private fun publish() {
        val best = networks.entries.filter { it.value.link != null }.maxByOrNull { rank(it.value) }
        val link = best?.value?.link
        usable = best?.key
        state.value = if (link == null) NetworkInfo() else NetworkInfo(
            connected = true,
            id = best.key.networkHandle,
            dns = link.dnsServers,
            privateDns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) link.privateDnsServerName else null,
            portal = best.value.capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true,
        )
        if (best?.key != current) {
            current = best?.key
            Journal.info(if (best == null) "Kein Netz" else "Netz gewechselt, ${link!!.dnsServers.size} DNS-Server")
            if (best != null) onChanged()
        }
    }

    /** Was so gebunden ist, geht durch dieses Netz oder gar nicht, auch wenn Android gerade wechselt. */
    fun binding(id: () -> Long) = object : Binding {
        override fun bind(socket: DatagramSocket) = network().bindSocket(socket)
        override fun bind(socket: Socket) = network().bindSocket(socket)
        private fun network() = usable?.takeIf { it.networkHandle == id() } ?: throw IOException("Netz gewechselt")
    }

    /** Wie Android selbst: was ins Internet kommt, vor allem anderen, Kabel und WLAN vor Mobilfunk. */
    private fun rank(seen: Seen): Int {
        val capabilities = seen.capabilities ?: return 0
        var rank = 1
        if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) rank += 4
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) rank += 2
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) rank += 1
        return rank
    }
}
