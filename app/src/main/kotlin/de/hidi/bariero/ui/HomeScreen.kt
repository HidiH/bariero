/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.core.StatsSnapshot
import de.hidi.bariero.core.StatsStore
import de.hidi.bariero.data.Autostart
import de.hidi.bariero.vpn.TunnelState
import de.hidi.bariero.vpn.startOfToday
import java.util.Date

@Composable
fun HomeScreen(graph: AppGraph, open: (Screen) -> Unit) {
    val stats by graph.stats.snapshots.collectAsStateWithLifecycle(graph.stats.latest)
    AutostartDialog(graph)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Hero(graph, Modifier.padding(vertical = 24.dp))
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Notices(graph, open)
                    Numbers(stats)
                    History(stats)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Hero(graph, Modifier.padding(top = 24.dp, bottom = 12.dp))
                Notices(graph, open)
                Numbers(stats)
                History(stats)
            }
        }
    }
}

/** Fragt einmal nach, sobald der Filter laeuft; danach erinnert nur noch der Hinweis. */
@Composable
private fun AutostartDialog(graph: AppGraph) {
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    if (settings.autostartAsked || state != TunnelState.ON || rememberAutostart() != Autostart.State.DENIED) return
    fun done() = graph.settings.update { it.copy(autostartAsked = true) }
    AlertDialog(
        onDismissRequest = ::done,
        icon = { Icon(painterResource(R.drawable.ic_power), contentDescription = null) },
        title = { Text(stringResource(R.string.autostart_title)) },
        text = { Text(stringResource(R.string.autostart_question)) },
        confirmButton = {
            TextButton(onClick = {
                done()
                context.openAutostart()
            }) { Text(stringResource(R.string.action_open_settings)) }
        },
        dismissButton = { TextButton(::done) { Text(stringResource(R.string.action_later)) } },
    )
}

@Composable
private fun Hero(graph: AppGraph, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val lists by graph.lists.status.collectAsStateWithLifecycle()
    val messages = LocalMessages.current
    val denied = stringResource(R.string.message_permission_denied)

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun start() {
        graph.tunnel.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val askVpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) start() else messages.show(denied)
    }

    // Nach einer Ablehnung fuehrt "Einschalten" zur Nachfrage von Android
    val running = state != TunnelState.OFF && state != TunnelState.FAILED
    val paused = running && settings.isPaused(System.currentTimeMillis())
    val toggle = {
        when {
            paused -> graph.tunnel.resume()
            running -> graph.tunnel.stop()
            else -> graph.tunnel.permissionRequest()?.let(askVpn::launch) ?: start()
        }
    }
    val mood = when {
        paused -> BarrierMood.PAUSED
        state == TunnelState.ON || state == TunnelState.STARTING -> BarrierMood.CLOSED
        else -> BarrierMood.OPEN
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Barrier(
            mood,
            label = stringResource(if (running && !paused) R.string.action_turn_off else if (paused) R.string.action_resume else R.string.action_turn_on),
            onClick = toggle,
            modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        Text(
            when {
                paused -> stringResource(R.string.notification_paused, DateFormat.getTimeFormat(context).format(Date(settings.pausedUntil)))
                state == TunnelState.ON -> stringResource(R.string.status_on)
                state == TunnelState.STARTING -> stringResource(R.string.state_starting)
                state == TunnelState.NO_APPS -> stringResource(R.string.state_no_apps)
                state == TunnelState.FAILED -> stringResource(R.string.state_failed)
                else -> stringResource(R.string.status_off)
            },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                paused -> stringResource(R.string.hero_paused)
                state == TunnelState.OFF -> stringResource(R.string.hero_off)
                state == TunnelState.NO_APPS -> stringResource(R.string.hero_no_apps)
                state == TunnelState.FAILED -> stringResource(R.string.hero_failed)
                lists.refreshing && !lists.loaded -> stringResource(R.string.hero_loading)
                else -> pluralStringResource(R.plurals.hero_on, lists.domains, lists.domains.formatted())
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (lists.refreshing && !lists.loaded) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(Modifier.width(160.dp))
        }
        Spacer(Modifier.height(20.dp))
        Controls(graph, running, paused, toggle)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(graph: AppGraph, running: Boolean, paused: Boolean, toggle: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            !running -> Button(onClick = toggle, modifier = Modifier.height(52.dp), contentPadding = ButtonDefaults.ContentPadding) {
                ButtonIcon(R.drawable.ic_power)
                Text(stringResource(R.string.action_turn_on))
            }
            paused -> {
                Button(onClick = toggle, modifier = Modifier.height(52.dp)) {
                    ButtonIcon(R.drawable.ic_play)
                    Text(stringResource(R.string.action_resume))
                }
                TurnOff(graph)
            }
            else -> {
                PauseButton { graph.tunnel.pause(it) }
                TurnOff(graph)
            }
        }
    }
}

@Composable
private fun TurnOff(graph: AppGraph) {
    OutlinedButton(onClick = { graph.tunnel.stop() }, modifier = Modifier.height(52.dp)) {
        ButtonIcon(R.drawable.ic_power)
        Text(stringResource(R.string.action_turn_off))
    }
}

@Composable
private fun PauseButton(onPause: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Button(onClick = { open = true }, modifier = Modifier.height(52.dp)) {
            ButtonIcon(R.drawable.ic_pause)
            Text(stringResource(R.string.action_pause))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (minutes in listOf(5, 15, 60, 240)) {
                val label =
                    if (minutes < 60) pluralStringResource(R.plurals.minutes, minutes, minutes)
                    else pluralStringResource(R.plurals.hours, minutes / 60, minutes / 60)
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onPause(minutes)
                })
            }
        }
    }
}

@Composable
private fun ButtonIcon(icon: Int) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
}

/** Nur, was gerade wirklich stoert, und immer mit einem Ausweg. */
@Composable
private fun Notices(graph: AppGraph, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    val network by graph.network.info.collectAsStateWithLifecycle()
    val trouble by graph.engine.trouble.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val lists by graph.lists.status.collectAsStateWithLifecycle()
    val states by graph.lists.states.collectAsStateWithLifecycle()

    network.privateDns?.let { provider ->
        NoticeCard(
            stringResource(R.string.notice_private_dns_title),
            stringResource(R.string.notice_private_dns_text, provider),
            stringResource(R.string.action_open_settings),
            // Einen direkten Weg zu "Privates DNS" gibt es nicht auf jedem Geraet
            { context.openOrIgnore(Intent("android.settings.WIRELESS_SETTINGS")) },
        )
    }
    if (state == TunnelState.ON && trouble) {
        NoticeCard(
            stringResource(R.string.notice_dns_title),
            stringResource(R.string.notice_dns_text),
            stringResource(R.string.notice_dns_action),
            { open(Screen.DNS) },
        )
    }
    if (state == TunnelState.NO_APPS) {
        NoticeCard(
            stringResource(R.string.state_no_apps), stringResource(R.string.hero_no_apps),
            stringResource(R.string.notice_apps_action), { open(Screen.APPS) },
        )
    }
    if (state == TunnelState.ON && settings.autostartAsked && !settings.autostartHintHidden &&
        rememberAutostart() == Autostart.State.DENIED
    ) {
        NoticeCard(
            stringResource(R.string.autostart_title),
            stringResource(R.string.autostart_text),
            stringResource(R.string.action_open_settings),
            { context.openAutostart() },
            onHide = { graph.settings.update { it.copy(autostartHintHidden = true) } },
        )
    }
    val nothingSelected = settings.lists.isEmpty() && settings.customLists.isEmpty()
    when {
        nothingSelected -> NoticeCard(
            stringResource(R.string.notice_no_lists_title), stringResource(R.string.notice_no_lists_text),
            stringResource(R.string.notice_lists_action), { open(Screen.LISTS) },
        )
        !lists.loaded && !lists.refreshing && states.values.any { it.failed } -> NoticeCard(
            stringResource(R.string.notice_lists_failed_title), stringResource(R.string.notice_lists_failed_text),
            stringResource(R.string.notice_lists_action), { open(Screen.LISTS) },
        )
    }
}

@Composable
private fun Numbers(stats: StatsSnapshot) {
    val today = startOfToday() / StatsStore.HOUR
    val hours = stats.hours.filter { it.hour >= today }
    val blocked = hours.sumOf { it.blocked }
    val all = blocked + hours.sumOf { it.allowed }
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Number(blocked.formatted(), stringResource(R.string.number_today), Modifier.weight(1f))
        Number(
            if (all == 0) "–" else stringResource(R.string.percent, blocked * 100 / all),
            stringResource(R.string.number_share), Modifier.weight(1f),
        )
        Number(stats.blockedTotal.formatted(), stringResource(R.string.number_total), Modifier.weight(1f))
    }
}

@Composable
private fun Number(value: String, label: String, modifier: Modifier) {
    Panel(modifier.fillMaxHeight()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun History(stats: StatsSnapshot) {
    Panel {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.history_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            HistoryChart(stats.hours)
        }
    }
}
