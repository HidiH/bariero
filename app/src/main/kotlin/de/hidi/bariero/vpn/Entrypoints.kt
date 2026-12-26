/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.app.Activity
import android.app.KeyguardManager
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import de.hidi.bariero.data.Journal
import de.hidi.bariero.graph
import de.hidi.bariero.ui.MainActivity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Nach Neustart und Update wieder einschalten, was vorher an war. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        context.graph.tunnel.recover()
    }
}

/** Knoepfe der Benachrichtigung. Von aussen nicht erreichbar. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tunnel = context.graph.tunnel
        when (intent.action) {
            OFF -> tunnel.stop()
            PAUSE -> context.graph.pause(5)
            RESUME -> tunnel.resume()
            // Vor Android 12 lassen sich die Knoepfe auch bei gesperrtem Geraet druecken
            DETOUR -> if (!context.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                intent.data?.schemeSpecificPart?.toLongOrNull()?.let(context.graph.engine::takeDetour)
            }
        }
    }

    companion object {
        const val OFF = "aus"
        const val PAUSE = "pause"
        const val RESUME = "weiter"
        const val DETOUR = "netz"
    }
}

/**
 * Steuerung durch andere Apps (Tasker, MacroDroid ...). Nur wirksam, wenn es in den Einstellungen
 * erlaubt ist, sonst koennte jede App den Filter abschalten.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.graph.settings.current.automation) return
        Journal.info("Befehl von einer anderen App")
        val tunnel = context.graph.tunnel
        when (intent.action) {
            "de.hidi.bariero.ON" -> tunnel.start()
            "de.hidi.bariero.OFF" -> tunnel.stop()
            "de.hidi.bariero.PAUSE" -> context.graph.pause(intent.getIntExtra("minutes", 5).coerceIn(1, 24 * 60))
            "de.hidi.bariero.RESUME" -> tunnel.resume()
        }
    }
}

/** Verknuepfungen beim langen Druck auf das App-Symbol; zeigt selbst nichts an. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tunnel = graph.tunnel
        when (intent.action) {
            "de.hidi.bariero.shortcut.TOGGLE" ->
                if (graph.settings.current.enabled) tunnel.stop()
                else if (!tunnel.start()) startActivity(Intent(this, MainActivity::class.java))
            "de.hidi.bariero.shortcut.PAUSE" -> if (graph.settings.current.enabled) graph.pause(5)
        }
        finish()
    }
}

/** Sieht zweimal am Tag nach, ob die Listen aelter als anderthalb Tage sind. */
class RefreshJob : JobService() {

    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        graph.tunnel.recover()
        work = graph.scope.launch {
            try {
                graph.lists.refreshIfStale()
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 10

        fun schedule(context: Context, wifiOnly: Boolean) {
            val job = JobInfo.Builder(ID, ComponentName(context, RefreshJob::class.java))
                .setPeriodic(TimeUnit.HOURS.toMillis(12))
                .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build()
            val scheduler = context.getSystemService(JobScheduler::class.java)
            // Unveraendert neu anzumelden wuerde die Frist jedes Mal von vorn beginnen lassen
            val existing = scheduler.getPendingJob(ID)
            @Suppress("DEPRECATION")
            if (existing == null || existing.networkType != job.networkType || !existing.isRequireBatteryNotLow) scheduler.schedule(job)
        }
    }
}

/**
 * Sieht stuendlich nach, ob der Filter noch laeuft. Angemeldet ist das nur, solange er an sein soll.
 * Der Auftrag liegt bei Android und kommt deshalb auch dann, wenn die App beendet wurde.
 */
class GuardJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        if (graph.settings.current.enabled) graph.tunnel.recover() else cancel(this)
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 11

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, GuardJob::class.java))
                    .setPeriodic(TimeUnit.HOURS.toMillis(1))
                    .setPersisted(true)
                    .build(),
            )
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(ID)
    }
}

/**
 * Holt den Filter nach einem Absturz oder Abbruch binnen Sekunden zurueck. Den VPN-Dienst selbst
 * startet Android dann nicht neu, weil es ihn beim Abbau des Tunnels vergisst. Dieser hier tut
 * nichts, haengt an nichts und wird deshalb wieder gestartet.
 */
class GuardService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!graph.settings.current.enabled) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Ohne Auftrag heisst: Android hat ihn nach einem Abbruch neu gestartet
        if (intent == null) graph.tunnel.recover()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            try {
                context.startService(Intent(context, GuardService::class.java))
            } catch (ex: IllegalStateException) {
                // Dann bleibt GuardJob
                Journal.warn("Waechter darf nicht starten", ex)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GuardService::class.java))
        }
    }
}
