/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri

/**
 * HyperOS und MIUI starten Apps im Hintergrund nur mit einer eigenen Erlaubnis. Ohne sie bleibt der
 * Filter nach einem Neustart oder Update aus, selbst wenn das VPN auf "durchgehend aktiv" steht.
 */
object Autostart {

    enum class State { ALLOWED, DENIED, UNKNOWN }

    val needed = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** Eine Abfrage dafuer gibt es offiziell nicht. Klappt sie nicht, gilt der Zustand als unbekannt. */
    fun state(context: Context): State {
        if (!needed) return State.ALLOWED
        return try {
            val mode = AppOpsManager::class.java
                .getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
                .invoke(context.getSystemService(AppOpsManager::class.java), OP_AUTO_START, Process.myUid(), context.packageName)
            if (mode == AppOpsManager.MODE_ALLOWED) State.ALLOWED else State.DENIED
        } catch (_: ReflectiveOperationException) {
            State.UNKNOWN
        } catch (_: RuntimeException) {
            State.UNKNOWN
        }
    }

    /** Zuerst die Liste der Autostart-Apps, sonst die App-Info, wo der Schalter auch zu finden ist. */
    fun intents(context: Context) = listOf(
        Intent().setComponent(ComponentName(MIUI, "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
    )

    private const val MIUI = "com.miui.securitycenter"
    private const val OP_AUTO_START = 10008
}
