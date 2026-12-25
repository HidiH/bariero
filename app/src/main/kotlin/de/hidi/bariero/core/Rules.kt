/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.core

enum class Verdict(val blocked: Boolean) {
    /** Steht auf keiner Liste */
    PASSED(false),
    /** Steht auf einer Sperrliste */
    BLOCKED(true),
    /** Vom Nutzer freigegeben */
    USER_ALLOWED(false),
    /** Vom Nutzer gesperrt */
    USER_BLOCKED(true),
}

/**
 * Die eigenen Regeln. Eine Sperre gilt immer auch fuer Unteradressen, eine Freigabe nur fuer
 * genau die Adresse, es sei denn, sie ist als "*.x.de" eingetragen. Passen mehrere, gewinnt die
 * genauere; bei Gleichstand die Freigabe.
 */
class UserRules internal constructor(
    private val allowedExact: Set<String>,
    private val allowedWild: Set<String>,
    private val blockedWild: Set<String>,
) {
    constructor(allowed: Collection<String>, blocked: Collection<String>) : this(
        allowed.filterNot { it.startsWith("*.") }.toHashSet(),
        allowed.filter { it.startsWith("*.") }.mapTo(HashSet()) { it.substring(2) },
        blocked.mapTo(HashSet()) { it.removePrefix("*.") },
    )

    fun verdict(host: String): Verdict? {
        if (host in allowedExact) return Verdict.USER_ALLOWED
        // Vom genauesten Namen zum allgemeinsten
        var name = host
        while (true) {
            if (name in allowedWild) return Verdict.USER_ALLOWED
            if (name in blockedWild) return Verdict.USER_BLOCKED
            val dot = name.indexOf('.')
            if (dot < 0) return null
            name = name.substring(dot + 1)
        }
    }

    /** Der Eintrag, der fuer [host] den Ausschlag gibt. */
    fun matching(host: String): String? {
        if (host in allowedExact) return host
        var name = host
        while (true) {
            if (name in allowedWild) return "*.$name"
            if (name in blockedWild) return name
            val dot = name.indexOf('.')
            if (dot < 0) return null
            name = name.substring(dot + 1)
        }
    }

    companion object {
        val EMPTY = UserRules(emptyList(), emptyList())
    }
}

/** Alles, was zum Entscheiden noetig ist. Unveraenderlich, wird als Ganzes ausgetauscht. */
class RuleSet(
    val user: UserRules,
    val blocklist: DomainSet,
    val exceptions: DomainSet,
) {
    fun verdict(host: String): Verdict = user.verdict(host) ?: when {
        host !in blocklist -> Verdict.PASSED
        host in exceptions -> Verdict.PASSED
        else -> Verdict.BLOCKED
    }

    fun with(user: UserRules) = RuleSet(user, blocklist, exceptions)

    companion object {
        val EMPTY = RuleSet(UserRules.EMPTY, DomainSet.EMPTY, DomainSet.EMPTY)
    }
}

/** Was der Nutzer selbst eingetragen hat, in der Reihenfolge des Eintragens. */
data class UserLists(val allowed: List<String>, val blocked: List<String>) {

    fun rules() = UserRules(allowed, blocked)

    fun allow(entry: String) = UserLists((listOf(entry) + (allowed - entry)), blocked - entry)
    fun block(entry: String) = UserLists(allowed - entry, (listOf(entry) + (blocked - entry)))
    fun remove(entry: String) = UserLists(allowed - entry, blocked - entry)

    /**
     * Kehrt um, was fuer [host] gerade gilt. Zuerst faellt ein eigener Eintrag weg; reicht das
     * nicht, weil eine Liste oder eine gesperrte Oberdomain weiter greift, kommt der
     * gegenteilige dazu.
     */
    fun toggle(host: String, rules: RuleSet): UserLists {
        val block = !rules.with(this.rules()).verdict(host).blocked
        val without = if (block) copy(allowed = allowed - host) else copy(blocked = blocked - host)
        return when {
            rules.with(without.rules()).verdict(host).blocked == block -> without
            block -> without.block(host)
            else -> without.allow(host)
        }
    }

    /**
     * Eigene Eintraege, ohne die sich nichts aendern wuerde: Sperren, die eine Sperrliste oder eine
     * eigene Sperre der Oberadresse samt allen Unteradressen abdeckt, und Freigaben fuer Adressen,
     * die ohnehin frei waeren.
     *
     * @param exceptions alle Ausnahmen aus den Sperrlisten. Liegt eine unterhalb einer eigenen
     *   Sperre, bleibt die Sperre, sonst kaeme dort etwas wieder durch.
     */
    fun redundant(rules: RuleSet, exceptions: Collection<String>): UserLists {
        // Nacheinander gegen den jeweils verbliebenen Rest pruefen: so kann nie ein Eintrag mit
        // einem anderen begruendet werden, der selbst schon gestrichen ist. Der Rest sind diese
        // Mengen; jedes Mal neue zu bauen, dauerte bei zehntausend Eintraegen Minuten.
        val restExact = allowed.filterNot { it.startsWith("*.") }.toHashSet()
        val restWild = allowed.filter { it.startsWith("*.") }.mapTo(HashSet()) { it.substring(2) }
        val restBlocked = blocked.mapTo(HashSet()) { it.removePrefix("*.") }
        val rest = UserRules(restExact, restWild, restBlocked)
        // "x.de" und "*.x.de" bedeuten beim Sperren dasselbe
        val spellings = blocked.groupingBy { it.removePrefix("*.") }.eachCountTo(HashMap())
        val excepted = exceptions.toHashSet()
        val aboveExcepted = exceptions.flatMapTo(HashSet(), ::withParents)
        val blocks = blocked.filter { entry ->
            val name = entry.removePrefix("*.")
            val last = spellings[name] == 1
            if (last) restBlocked -= name
            val covered = when (rest.verdict(name)) {
                Verdict.USER_BLOCKED -> true
                Verdict.USER_ALLOWED -> false
                else -> rules.blocklist.wildcard && name in rules.blocklist &&
                    name !in aboveExcepted && withParents(name).none { it in excepted }
            }
            if (covered) spellings[name] = spellings.getValue(name) - 1 else if (last) restBlocked += name
            covered
        }
        val remaining = rules.with(rest)
        val allows = allowed.filter { entry ->
            // Bei "*.x" muesste man alle Unteradressen kennen
            if (entry.startsWith("*.")) return@filter false
            restExact -= entry
            val needless = !remaining.verdict(entry).blocked
            if (!needless) restExact += entry
            needless
        }
        return UserLists(allowed = allows, blocked = blocks)
    }

    /** "a.b.de" zu "a.b.de", "b.de", "de" */
    private fun withParents(name: String): Sequence<String> =
        generateSequence(name) { if ('.' in it) it.substringAfter('.') else null }

    companion object {
        val EMPTY = UserLists(emptyList(), emptyList())
    }
}
