/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.hidi.bariero.R
import de.hidi.bariero.core.Settings
import de.hidi.bariero.data.DnsServers
import de.hidi.bariero.ui.MainActivity
import java.text.NumberFormat
import java.util.Calendar
import java.util.Date

object Notifications {

    const val STATUS_ID = 1
    private const val CHANNEL = "status"

    fun status(
        context: Context,
        settings: Settings,
        state: TunnelState,
        recent: List<String>,
        blockedToday: Int,
        dnsStatus: DnsStatus,
    ): Notification {
        createChannel(context)
        val paused = settings.isPaused(System.currentTimeMillis())
        // Laeuft der Tunnel nicht, fragt auch niemand
        val dns = if (state == TunnelState.ON) dnsStatus else DnsStatus()
        val problem = when {
            dns.trouble && dns.detour -> context.getString(R.string.notice_dns_both_title)
            dns.portal -> context.getString(R.string.notice_portal_title)
            dns.trouble -> context.getString(R.string.notice_dns_title)
            else -> null
        }
        val title = when {
            paused -> context.getString(R.string.notification_paused, DateFormat.getTimeFormat(context).format(Date(settings.pausedUntil)))
            state == TunnelState.NO_APPS -> context.getString(R.string.state_no_apps)
            state == TunnelState.FAILED -> context.getString(R.string.state_failed)
            state == TunnelState.STARTING || state == TunnelState.OFF -> context.getString(R.string.state_starting)
            problem != null -> problem
            else -> context.getString(R.string.status_on)
        }
        val blocked = context.resources.getQuantityString(
            R.plurals.notification_blocked_today, blockedToday, NumberFormat.getIntegerInstance().format(blockedToday),
        )
        // Vor der Anmeldung nuetzt der Umweg meist nichts, dafuer steht er dann nur in der App
        val offer = dns.canDetour && !dns.portal
        val lines = listOfNotNull(
            // Der Titel nennt dann schon die Pause
            problem.takeIf { paused },
            when {
                dns.trouble && dns.detour -> context.getString(R.string.notice_dns_both_text)
                dns.portal -> context.getString(R.string.notice_portal_text)
                offer -> context.getString(R.string.notification_dns_offer) +
                    if (DnsServers.filters(settings)) " " + context.getString(R.string.notice_dns_filters) else ""
                dns.trouble -> context.getString(R.string.notice_dns_text)
                dns.detour -> context.getString(R.string.notification_detour)
                else -> blocked
            },
            if (dns.detour && !dns.trouble) blocked else null,
            if (recent.isEmpty()) null else context.getString(R.string.notification_recent, recent.joinToString(", ")),
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bariero)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(title)
            .setContentText(lines.first())
            .setContentIntent(activity(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // Auf dem Sperrbildschirm haben besuchte Adressen nichts verloren
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (lines.size > 1 || dns.trouble) builder.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        if (paused) builder.addAction(0, context.getString(R.string.action_resume), action(context, ActionReceiver.RESUME))
        else builder.addAction(0, context.getString(R.string.action_pause_5), action(context, ActionReceiver.PAUSE))
        builder.addAction(0, context.getString(R.string.action_turn_off), action(context, ActionReceiver.OFF))
        // Zuletzt, damit die anderen beiden ihren Platz behalten und niemand aus Versehen zustimmt
        if (offer) builder.addAction(
            NotificationCompat.Action.Builder(null, context.getString(R.string.action_network_dns), action(context, ActionReceiver.DETOUR, dns.offer))
                .setAuthenticationRequired(true)
                .build(),
        )
        return builder.build()
    }

    /** Der Filter sollte laufen, darf aus dem Hintergrund aber nicht starten. */
    fun stopped(context: Context): Notification {
        createChannel(context)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bariero)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(context.getString(R.string.notification_stopped))
            .setContentText(context.getString(R.string.notification_stopped_text))
            .setContentIntent(activity(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createChannel(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_status_description)
                setShowBadge(false)
            },
        )
    }

    fun show(context: Context, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(context).notify(STATUS_ID, notification)
    }

    private fun activity(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    /** @param network steht in der Adresse, weil Android Auftraege, die sich nur in Extras unterscheiden, gleichsetzt */
    private fun action(context: Context, action: String, network: Long? = null) = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ActionReceiver::class.java).setAction(action).setData(network?.let { Uri.fromParts("netz", it.toString(), null) }),
        PendingIntent.FLAG_IMMUTABLE,
    )
}

fun startOfToday(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
