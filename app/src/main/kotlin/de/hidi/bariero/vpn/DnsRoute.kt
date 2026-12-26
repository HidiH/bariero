/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import java.net.InetAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Wie es um den DNS-Server steht, fuer Startseite, Kachel und Benachrichtigung. */
data class DnsStatus(
    /** Der Server, der gerade dran ist, antwortet seit einer Weile nicht, obwohl ein Netz da ist */
    val trouble: Boolean = false,
    /** Das Netz verlangt erst eine Anmeldung, vorher antwortet vermutlich gar keiner */
    val portal: Boolean = false,
    /** Auf Wunsch antwortet der Server des Netzes statt des gewaehlten */
    val detour: Boolean = false,
    /** Das Netz, dessen Server einspringen koennte. Die Zustimmung nennt es wieder. */
    val offer: Long = NetworkInfo.NONE,
) {
    val canDetour get() = offer != NetworkInfo.NONE
}

/**
 * Welcher DNS-Server gerade dran ist: der gewaehlte oder, wo der gesperrt ist, der des Netzes.
 *
 * Auf den des Netzes geht es nie von selbst, denn dessen Betreiber sieht dann, was aufgerufen wird.
 * Das Einverstaendnis gilt fuer genau die Verbindung, in der es gegeben wurde, steht nur im Speicher
 * und endet, sobald der gewaehlte Server wieder antwortet.
 *
 * @param borrow baut den Zugang zum Server des Netzes. Beide Angaben gelten nur fuer den Augenblick.
 */
internal class DnsRoute(
    private val network: () -> NetworkInfo,
    private val router: Upstream,
    chosen: Upstream,
    private val clock: () -> Long,
    borrow: (servers: () -> List<InetAddress>, network: () -> Long) -> Upstream,
) {

    /**
     * Eine Anfrage und wem sie gilt. Ihr Ausgang zaehlt nur, solange das noch stimmt.
     *
     * @param round siehe [DnsRoute.round]
     * @param knock Nur nachgesehen, ob der gewaehlte Server wieder antwortet
     */
    class Attempt(val upstream: Upstream, val network: Long, val round: Int, val knock: Boolean = false)

    @Volatile
    var chosen = chosen
        private set

    /** Das Netz, dessen Server der Nutzer zugestimmt hat */
    @Volatile
    private var agreed = NetworkInfo.NONE

    private val borrowed = borrow({ network().takeIf { it.id == agreed }?.let(::others).orEmpty() }, { agreed })

    /** Zaehlt hoch, wenn es von vorn losgeht. Was vorher gefragt wurde, sagt dann nichts mehr. */
    private var round = 0

    private var seen = NetworkInfo.NONE
    private var portal = false

    // Der Server, der gerade dran ist
    private var failures = 0
    private var trouble = false
    private var troubleSince = 0L
    private var lasting = false

    // Nachsehen, ob der gewaehlte wieder antwortet
    private var lastKnock = 0L
    private var knocks = 0
    private var proofs = 0
    private var eager = false

    private val mutableStatus = MutableStateFlow(DnsStatus())
    val status: StateFlow<DnsStatus> = mutableStatus.asStateFlow()

    /** @return der bisherige Server */
    @Synchronized
    fun choose(upstream: Upstream): Upstream {
        val old = chosen
        chosen = upstream
        reset()
        return old
    }

    /** Alles auf Anfang, etwa beim Ausschalten. */
    @Synchronized
    fun reset() {
        round++
        agreed = NetworkInfo.NONE
        calm()
        publish(network())
    }

    /** Am Netz hat sich etwas geaendert. */
    @Synchronized
    fun refresh() = publish(network())

    /**
     * @param asked das Netz aus [DnsStatus.offer], das der Nutzer vor Augen hatte
     * @return false, wenn es inzwischen ein anderes ist oder der Umweg nicht mehr noetig
     */
    @Synchronized
    fun takeDetour(asked: Long): Boolean {
        val info = network()
        publish(info)
        if (asked == NetworkInfo.NONE || asked != status.value.offer) return false
        round++
        agreed = asked
        lastKnock = clock()
        knocks = 0
        proofs = 0
        eager = false
        calm()
        publish(info)
        return true
    }

    @Synchronized
    fun attempt(): Attempt {
        val id = network().id
        return Attempt(active(id), id, round)
    }

    /**
     * Ob es Zeit ist, beim gewaehlten Server wieder anzuklopfen. Wer einen Versuch bekommt, stellt
     * ihn auch.
     */
    @Synchronized
    fun knock(screenOn: Boolean): Attempt? {
        val id = network().id
        if (!detoured(id)) return null
        val wait = when {
            eager -> 0L
            !screenOn -> KNOCK_DARK
            // Anfangs war es vielleicht nur ein Aussetzer. Und antwortet auch das Netz nicht, ist nichts zu verlieren.
            trouble || knocks == 0 -> KNOCK_SOON
            else -> KNOCK
        }
        if (clock() - lastKnock < wait) return null
        lastKnock = clock()
        knocks++
        eager = false
        return Attempt(chosen, id, round, knock = true)
    }

    /** @return true, wenn damit das Ausweichen endet */
    @Synchronized
    fun answered(attempt: Attempt): Boolean {
        val info = network()
        if (attempt.network != info.id || attempt.round != round) return false
        if (!attempt.knock) {
            if (failures > 0) {
                calm()
                publish(info)
            }
            return false
        }
        // Ein Gluecksfall reicht nicht, sonst geht es staendig hin und her
        if (++proofs < PROOFS) {
            eager = true
            return false
        }
        reset()
        return true
    }

    /** @return true, wenn der Server damit als ausgefallen gilt */
    @Synchronized
    fun failed(attempt: Attempt): Boolean {
        val info = network()
        if (!info.connected || attempt.network != info.id || attempt.round != round) return false
        if (attempt.knock) {
            proofs = 0
            return false
        }
        if (info.id != seen) publish(info)
        val new = ++failures >= TROUBLE_AFTER && !trouble
        if (new) {
            trouble = true
            troubleSince = clock()
        }
        // An einer Verbindung haengen oft viele Anfragen, die zusammen scheitern. Zum Ausweichen
        // raten wir erst, wenn es laenger als ein Aussetzer dauert.
        if (trouble && clock() - troubleSince >= OFFER_AFTER) lasting = true
        publish(info)
        return new
    }

    private fun detoured(id: Long) = id != NetworkInfo.NONE && id == agreed

    private fun active(id: Long) = if (detoured(id)) borrowed else chosen

    /** Die Server des Netzes, die nicht schon der gewaehlte sind. Ein Pi-hole nennt oft auch der Router. */
    private fun others(info: NetworkInfo): List<InetAddress> {
        val tried = chosen.addresses
        return info.dns.filter { it !in tried }
    }

    private fun calm() {
        failures = 0
        trouble = false
        lasting = false
    }

    private fun publish(info: NetworkInfo) {
        if (info.id != seen) {
            // Ein anderes Netz, die Ausfaelle im alten sagen nichts mehr
            seen = info.id
            calm()
        } else if (portal && !info.portal) {
            // Angemeldet: vielleicht geht jetzt auch der gewaehlte Server
            calm()
            eager = true
        }
        portal = info.portal
        val detour = detoured(info.id)
        val helps = chosen !== router && others(info).isNotEmpty()
        mutableStatus.value = DnsStatus(
            trouble = trouble,
            portal = trouble && portal,
            detour = detour,
            offer = if (lasting && !detour && helps) info.id else NetworkInfo.NONE,
        )
    }

    companion object {
        const val TROUBLE_AFTER = 6
        const val OFFER_AFTER = 10_000L
        const val PROOFS = 2
        const val KNOCK_SOON = 30_000L
        const val KNOCK = 5 * 60_000L
        const val KNOCK_DARK = 30 * 60_000L
    }
}
