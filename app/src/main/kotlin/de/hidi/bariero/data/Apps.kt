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
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import de.hidi.bariero.core.AppMode
import de.hidi.bariero.core.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** @param hidden gehoert zum System und hat kein Symbol auf dem Startbildschirm */
data class InstalledApp(val id: String, val name: String, val hidden: Boolean)

/** Welche App durch den Filter geht. */
object AppFilter {

    /**
     * Apps, die sich mit einem VPN schlecht vertragen: Downloads, Anrufe, Nachrichten, Navigation.
     * Das Original nahm sie stillschweigend aus; hier sind sie in der App-Liste zu sehen und
     * lassen sich umstellen.
     */
    val SENSITIVE = setOf(
        "com.android.vending", "com.android.providers.downloads", "com.google.android.apps.fireball",
        "com.google.android.apps.authenticator2", "com.google.android.apps.docs", "com.google.android.apps.tachyon",
        "com.google.android.gm", "com.google.android.apps.photos", "com.google.android.play.games",
        "org.thoughtcrime.securesms", "com.plexapp.android", "org.kde.kdeconnect_tp",
        "com.samsung.android.email.provider", "com.xda.labs", "com.android.incallui", "com.android.phone",
        "com.android.providers.telephony", "com.huawei.systemmanager", "com.android.service.ims.RcsServiceApp",
        "com.google.android.carriersetup", "com.google.android.ims", "com.codeaurora.ims",
        "com.android.carrierconfig", "ch.threema.app", "ch.threema.app.work", "ch.threema.app.hms",
        "ch.threema.app.work.hms", "com.xiaomi.discover", "eu.siacs.conversations", "org.jitsi.meet",
        "com.tomtom.speedcams.android.map", "com.tomtom.amigo.huawei", "com.tomtom.gplay.navapp",
        "com.m800.liveconnect.mobile.agent.prod", "com.m800.liveconnect.mobile.agent.tb",
    )

    fun isFiltered(app: String, settings: Settings): Boolean = when (settings.appMode) {
        AppMode.ALL -> settings.appRules[app] ?: (app !in SENSITIVE)
        AppMode.SELECTED -> app in settings.selectedApps
    }

    fun with(settings: Settings, app: String, filtered: Boolean): Settings = when (settings.appMode) {
        AppMode.ALL -> {
            val default = app !in SENSITIVE
            settings.copy(appRules = if (filtered == default) settings.appRules - app else settings.appRules + (app to filtered))
        }
        AppMode.SELECTED ->
            settings.copy(selectedApps = if (filtered) settings.selectedApps + app else settings.selectedApps - app)
    }

    /** Alle Ausnahmen fuer [AppMode.ALL] */
    fun excluded(settings: Settings): Set<String> =
        SENSITIVE.filterTo(HashSet()) { settings.appRules[it] != true } + settings.appRules.filterValues { !it }.keys
}

class AppsRepository(private val context: Context) {

    private val packages = context.packageManager

    /** Vom letzten Mal, zum sofortigen Anzeigen */
    @Volatile
    var latest: List<InstalledApp>? = null
        private set

    suspend fun installed(): List<InstalledApp> = withContext(Dispatchers.IO) {
        // Chrome oder YouTube sind auf vielen Geraeten vorinstalliert und gelten als System-Apps
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val startable = packages.queryIntentActivities(launcher, 0).mapTo(HashSet()) { it.activityInfo.packageName }
        packages.getInstalledApplications(0)
            .filter { it.packageName != context.packageName }
            .map {
                InstalledApp(
                    id = it.packageName,
                    name = packages.getApplicationLabel(it).toString(),
                    hidden = it.flags and ApplicationInfo.FLAG_SYSTEM != 0 && it.packageName !in startable,
                )
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .also { latest = it }
    }

    fun name(id: String): String = try {
        packages.getApplicationLabel(packages.getApplicationInfo(id, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        id
    }

    fun icon(id: String): Drawable? = try {
        packages.getApplicationIcon(id)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
