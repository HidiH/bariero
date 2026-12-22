/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import de.hidi.bariero.R

/**
 * Was den Filter davon abhaelt, im Hintergrund weiterzulaufen oder nach einem Neustart
 * wiederzukommen. Angeboten wird nur, was es auf dem Geraet gibt.
 */
enum class Safeguard(@param:StringRes val title: Int, @param:StringRes val why: Int) {
    /** Der Nutzer hat die App selbst auf "Eingeschraenkt" gestellt */
    BACKGROUND(R.string.safe_background, R.string.safe_background_why),
    /** Eigene Erlaubnis vieler Hersteller */
    AUTOSTART(R.string.safe_autostart, R.string.safe_autostart_why),
    ALWAYS_ON(R.string.safe_always_on, R.string.safe_always_on_why),
    BATTERY(R.string.safe_battery, R.string.safe_battery_why),
    /** Android legt Apps still, die monatelang nicht gebraucht wurden */
    UNUSED(R.string.safe_unused, R.string.safe_unused_why),
}

enum class SafeState { OK, MISSING, UNKNOWN }

object Reliability {

    /** @param alwaysOn vom laufenden Dienst erfragt, sonst null */
    fun check(context: Context, alwaysOn: Boolean?, confirmed: Boolean): Map<Safeguard, SafeState> = buildMap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val restricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
            // Nur zeigen, wenn es klemmt: sonst ist es keine Einstellung, um die man sich kuemmern muss
            if (restricted) put(Safeguard.BACKGROUND, SafeState.MISSING)
        }
        if (vendor != null && vendor.autostart.isNotEmpty()) {
            val state = autostart(context)
            put(Safeguard.AUTOSTART, if (state == SafeState.UNKNOWN && confirmed) SafeState.OK else state)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(Safeguard.ALWAYS_ON, alwaysOn.toState())
        put(Safeguard.BATTERY, context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName).toState())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) put(Safeguard.UNUSED, context.packageManager.isAutoRevokeWhitelisted.toState())
    }

    private fun Boolean?.toState() = when (this) {
        true -> SafeState.OK
        false -> SafeState.MISSING
        null -> SafeState.UNKNOWN
    }

    /** Wege zur passenden Einstellung, der genaueste zuerst. */
    @SuppressLint("BatteryLife") // Die Regel gilt fuer Google Play, und dort darf ein Werbeblocker ohnehin nicht hinein
    fun intents(context: Context, safeguard: Safeguard): List<Intent> {
        val app = "package:${context.packageName}".toUri()
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        return when (safeguard) {
            Safeguard.BACKGROUND -> listOf(details)
            Safeguard.AUTOSTART -> vendor?.autostart.orEmpty() + details
            Safeguard.ALWAYS_ON -> listOf(Intent(Settings.ACTION_VPN_SETTINGS))
            Safeguard.BATTERY -> listOf(
                // Xiaomi beantwortet die Nachfrage sonst mit einer eigenen Seite. Dort steht dann schon
                // "Keine Beschraenkungen", waehrend Android die Ausnahme weiter fehlt.
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app).setPackage("com.android.settings"),
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            )
            Safeguard.UNUSED -> listOf(IntentCompat.createManageUnusedAppRestrictionsIntent(context, context.packageName), details)
        }
    }

    class Vendor(val name: String, val autostart: List<Intent>, guide: String?) {
        /** Anleitungen von dontkillmyapp.com, CC BY 4.0, Urbandroid Team. Nur verlinkt. */
        val guide = "https://dontkillmyapp.com/" + guide.orEmpty() + "?app=Bariero"
    }

    /**
     * Die Seiten sind nirgends offiziell beschrieben, ausser bei Samsung. Namen nach AutoStarter
     * (MIT, judemanutd) und i2pd-android (BSD, PurpleI2P). Was es auf dem Geraet nicht gibt, wird
     * beim Oeffnen uebersprungen.
     */
    val vendor: Vendor? = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> Vendor(
            "Xiaomi", listOf(page("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")), "xiaomi",
        )
        "samsung" -> Vendor(
            "Samsung",
            listOf(
                // "Nie schlafende Apps", siehe developer.samsung.com/mobile/app-management.html
                Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2),
                page("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            ),
            "samsung",
        )
        "huawei" -> Vendor("Huawei", HUAWEI, "huawei")
        "honor" -> Vendor(
            "Honor", listOf(page("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity")) + HUAWEI, "huawei",
        )
        "oppo", "realme", "oneplus" -> Vendor(
            Build.MANUFACTURER,
            listOf(
                page("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                page("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                page("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
                page("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
            ),
            Build.MANUFACTURER.lowercase(),
        )
        "vivo", "iqoo" -> Vendor(
            "Vivo",
            listOf(
                page("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            ),
            "vivo",
        )
        "asus" -> Vendor("Asus", listOf(page("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity")), "asus")
        "motorola", "sony", "lenovo", "google" -> Vendor(Build.MANUFACTURER, emptyList(), Build.MANUFACTURER.lowercase())
        else -> null
    }

    /** Allgemeine Anleitung, wenn der Hersteller unbekannt ist */
    val guide get() = vendor?.guide ?: "https://dontkillmyapp.com/?app=Bariero"

    private val HUAWEI
        get() = listOf(
            "startupmgr.ui.StartupNormalAppListActivity", "appcontrol.activity.StartupAppControlActivity", "optimize.process.ProtectActivity",
        ).map { page("com.huawei.systemmanager", "com.huawei.systemmanager.$it") }

    private fun page(app: String, name: String) = Intent().setComponent(ComponentName(app, name))

    /** Nur bei Xiaomi laesst sich der Zustand erfragen, auch dort nicht offiziell. */
    private fun autostart(context: Context): SafeState {
        if (vendor?.name != "Xiaomi") return SafeState.UNKNOWN
        return try {
            val mode = AppOpsManager::class.java
                .getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
                .invoke(context.getSystemService(AppOpsManager::class.java), MIUI_OP_AUTO_START, Process.myUid(), context.packageName)
            (mode == AppOpsManager.MODE_ALLOWED).toState()
        } catch (_: ReflectiveOperationException) {
            SafeState.UNKNOWN
        } catch (_: RuntimeException) {
            SafeState.UNKNOWN
        }
    }

    private const val MIUI_OP_AUTO_START = 10008

    /** Warum die App zuletzt beendet wurde, fuer das Protokoll. Verraet mehr als jede Einstellung. */
    fun lastExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val info = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return null
        val age = (System.currentTimeMillis() - info.timestamp) / 60_000
        return "Zuletzt beendet vor $age min, Grund ${info.reason}${info.description?.let { " ($it)" }.orEmpty()}"
    }
}
