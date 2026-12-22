/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

import kotlinx.serialization.Serializable

/** Was zu einer Adresse gezaehlt wurde. */
@Serializable
data class HostStats(
    val host: String,
    val last: Long,
    val allowed: Int = 0,
    val blocked: Int = 0,
    /** Wie die letzte Anfrage ausging */
    val verdict: Verdict = Verdict.PASSED,
    /** Die App hinter der letzten Anfrage, soweit Android sie verraet */
    val app: String? = null,
) {
    val total get() = allowed + blocked
}

@Serializable
data class HourStats(val hour: Long, val allowed: Int, val blocked: Int)

@Serializable
data class StatsSnapshot(
    val blockedTotal: Long = 0,
    val since: Long = 0,
    val hours: List<HourStats> = emptyList(),
    val hosts: List<HostStats> = emptyList(),
)

/** Zaehlt im Speicher. Gespeichert wird von aussen, gebuendelt. */
class StatsStore(private val maxHosts: Int = MAX_HOSTS) {

    private class Counter(var last: Long, var allowed: Int, var blocked: Int, var verdict: Verdict, var app: String?)
    private class Hour(var allowed: Int, var blocked: Int)

    private val hosts = HashMap<String, Counter>()
    private val hours = HashMap<Long, Hour>()
    private val recentlyBlocked = ArrayDeque<String>()
    private var blockedTotal = 0L
    private var since = 0L

    @Synchronized
    fun record(host: String, verdict: Verdict, app: String?, now: Long) {
        val counter = hosts.getOrPut(host) { Counter(now, 0, 0, verdict, app) }
        counter.last = now
        counter.verdict = verdict
        if (app != null) counter.app = app
        val hour = hours.getOrPut(now / HOUR) { Hour(0, 0) }
        if (verdict.blocked) {
            counter.blocked++
            hour.blocked++
            blockedTotal++
            if (recentlyBlocked.firstOrNull() != host) {
                recentlyBlocked.remove(host)
                recentlyBlocked.addFirst(host)
                if (recentlyBlocked.size > RECENT) recentlyBlocked.removeLast()
            }
        } else {
            counter.allowed++
            hour.allowed++
        }
        if (since == 0L) since = now
    }

    /** Gespeichertes dazurechnen; was seit dem Start schon gezaehlt wurde, bleibt erhalten. */
    @Synchronized
    fun merge(saved: StatsSnapshot) {
        for (old in saved.hosts) {
            val current = hosts[old.host]
            if (current == null) {
                hosts[old.host] = Counter(old.last, old.allowed, old.blocked, old.verdict, old.app)
            } else {
                current.allowed += old.allowed
                current.blocked += old.blocked
                if (current.app == null) current.app = old.app
                if (old.last > current.last) {
                    current.last = old.last
                    current.verdict = old.verdict
                }
            }
        }
        for (old in saved.hours) {
            val current = hours.getOrPut(old.hour) { Hour(0, 0) }
            current.allowed += old.allowed
            current.blocked += old.blocked
        }
        blockedTotal += saved.blockedTotal
        if (saved.since > 0) since = if (since == 0L) saved.since else minOf(since, saved.since)
    }

    @Synchronized
    fun clear(now: Long) {
        hosts.clear()
        hours.clear()
        recentlyBlocked.clear()
        blockedTotal = 0
        since = now
    }

    @Synchronized
    fun recentlyBlocked(): List<String> = recentlyBlocked.toList()

    @Synchronized
    fun blockedSince(time: Long): Int = hours.entries.sumOf { (hour, it) -> if (hour >= time / HOUR) it.blocked else 0 }

    /** Kopie fuer Anzeige und Speichern. Wirft dabei weg, was zu viel oder zu alt ist. */
    @Synchronized
    fun snapshot(now: Long): StatsSnapshot {
        if (hosts.size > maxHosts) {
            hosts.entries.map { it.key to it.value.last }
                .sortedByDescending { it.second }
                .drop(maxHosts * 4 / 5)
                .forEach { hosts.remove(it.first) }
        }
        hours.keys.removeAll { it <= now / HOUR - KEEP_HOURS }
        return StatsSnapshot(
            blockedTotal = blockedTotal,
            since = since,
            hours = hours.map { (hour, it) -> HourStats(hour, it.allowed, it.blocked) }.sortedBy { it.hour },
            hosts = hosts.map { (host, it) -> HostStats(host, it.last, it.allowed, it.blocked, it.verdict, it.app) },
        )
    }

    companion object {
        const val HOUR = 3_600_000L
        const val KEEP_HOURS = 7 * 24
        private const val MAX_HOSTS = 5000
        private const val RECENT = 3 // So viele zeigt die Benachrichtigung
    }
}
