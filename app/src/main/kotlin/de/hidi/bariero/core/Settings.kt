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
import kotlinx.serialization.json.Json

/** Verzeiht unbekannte und fehlende Felder, damit alte und neue Fassungen einander lesen. */
val Lenient = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
enum class AppMode {
    /** Alle Apps ausser den ausgenommenen */
    ALL,
    /** Nur ausgewaehlte Apps */
    SELECTED,
}

@Serializable
data class CustomList(val id: String, val name: String, val url: String)

@Serializable
data class Settings(
    val enabled: Boolean = false,
    /** Bis dahin wird nichts gesperrt, Zeitpunkt in Millisekunden */
    val pausedUntil: Long = 0,

    val lists: Set<String> = DEFAULT_LISTS,
    val customLists: List<CustomList> = emptyList(),
    val wifiOnly: Boolean = false,

    val dns: String = DEFAULT_DNS,
    /** IP-Adressen oder eine https-Adresse, wenn [dns] auf [CUSTOM_DNS] steht */
    val customDns: String = "",
    val encryptDns: Boolean = true,
    /** Namen aus dem Heimnetz an den Router geben */
    val localNames: Boolean = true,

    val appMode: AppMode = AppMode.ALL,
    /** Abweichungen von der Voreinstellung: true = filtern, false = ausnehmen */
    val appRules: Map<String, Boolean> = emptyMap(),
    /** Fuer [AppMode.SELECTED] */
    val selectedApps: Set<String> = emptySet(),

    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val automation: Boolean = false,

    /** Der Dialog zu fehlenden Einstellungen war schon da */
    val reliabilityAsked: Boolean = false,
    /** Der Hinweis auf dem Startbildschirm wurde ausgeblendet */
    val reliabilityHidden: Boolean = false,
    /** Wo sich der Autostart nicht abfragen laesst: der Nutzer sagt, er sei eingeschaltet */
    val autostartConfirmed: Boolean = false,
) {
    fun isPaused(now: Long) = pausedUntil > now

    companion object {
        const val DEFAULT_DNS = "cloudflare"
        const val NETWORK_DNS = "network"
        const val CUSTOM_DNS = "custom"

        /**
         * Gemessen am 16.12.2026 an 3570 lebenden Werbeadressen, auf die sich mindestens drei
         * unbeteiligte Listen einigen: 96 % gesperrt (OISD Small allein: 46 %), und von 97 oft gebrauchten
         * Adressen nur Google Analytics und die IVW-Zaehlung.
         */
        val DEFAULT_LISTS = setOf("hagezi.pro", "hagezi.tif", "adguard")
    }
}

/** Die Sicherungsdatei. Enthaelt, was muehsam zusammengetragen wurde, aber keine Statistik. */
@Serializable
data class Backup(
    val format: Int = FORMAT,
    val created: Long = 0,
    val blocked: List<String> = emptyList(),
    val allowed: List<String> = emptyList(),
    val settings: Settings? = null,
) {
    fun encode(): String = Pretty.encodeToString(serializer(), this)

    /** Nimmt [current] und legt die Sicherung dazu; bei Widerspruch gilt die Sicherung. */
    fun mergeInto(current: UserLists): UserLists {
        val blocked = blocked.clean()
        val allowed = allowed.clean()
        return UserLists(
            allowed = (allowed + (current.allowed - blocked.toSet())).distinct(),
            blocked = (blocked + (current.blocked - allowed.toSet())).distinct(),
        )
    }

    /** Was auf dem Geraet bleibt: ob die App laeuft, haengt nicht an der Sicherung. */
    fun settingsFor(current: Settings): Settings =
        settings?.copy(
            enabled = current.enabled,
            pausedUntil = current.pausedUntil,
            reliabilityAsked = current.reliabilityAsked,
            reliabilityHidden = current.reliabilityHidden,
            autostartConfirmed = current.autostartConfirmed,
            customLists = settings.customLists.map { it.copy(id = safeId(it)) }.distinctBy { it.id },
        ) ?: current

    /** Aus der Kennung wird ein Dateiname. In einer fremden Sicherung koennte "../gesperrt" stehen. */
    private fun safeId(list: CustomList) =
        if (SAFE_ID.matches(list.id)) list.id else "eigene-" + Integer.toHexString(list.url.hashCode())

    companion object {
        const val FORMAT = 1
        private val SAFE_ID = Regex("eigene-[0-9a-z]+")
        private val Pretty = Json(Lenient) { prettyPrint = true }

        /** @throws IllegalArgumentException wenn es keine lesbare Sicherung ist */
        fun decode(text: String): Backup {
            val start = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (!start.startsWith("{")) {
                // Reine Adressliste, eine je Zeile
                val blocked = ArrayList<String>()
                val allowed = ArrayList<String>()
                start.lineSequence().forEach { line ->
                    ListParser.parse(line) {
                        if (it.startsWith(ListParser.EXCEPTION)) allowed += it.removePrefix(ListParser.EXCEPTION)
                        else blocked += it.removePrefix("*.")
                    }
                }
                require(blocked.isNotEmpty() || allowed.isNotEmpty()) { "Keine Adressen gefunden" }
                return Backup(blocked = blocked, allowed = allowed)
            }
            val backup = Lenient.decodeFromString(serializer(), start)
            require(backup.format in 1..FORMAT) { "Unbekanntes Format ${backup.format}" }
            require(backup.settings != null || backup.blocked.isNotEmpty() || backup.allowed.isNotEmpty()) { "Leer" }
            return backup
        }

        private fun List<String>.clean() = mapNotNull { entry ->
            if (entry.startsWith("*.")) ListParser.domain(entry.substring(2))?.let { "*.$it" }
            else ListParser.domain(entry)
        }.distinct()
    }
}
