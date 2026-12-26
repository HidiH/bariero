/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.data.Reliability
import de.hidi.bariero.data.SafeState
import de.hidi.bariero.data.Safeguard
import de.hidi.bariero.vpn.TunnelState

/** Wird nach jeder Rueckkehr in die App neu geprueft, etwa aus den Einstellungen. */
@Composable
fun rememberSafeguards(graph: AppGraph): Map<Safeguard, SafeState> {
    val context = LocalContext.current
    val tunnel by graph.tunnel.state.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    var round by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose {}
    }
    return remember(round, tunnel, settings.autostartConfirmed) {
        Reliability.check(context, graph.tunnel.alwaysOn(), settings.autostartConfirmed)
    }
}

/** Ob Android alles sperrt, was nicht durch das VPN laeuft. Geprueft wie oben. */
@Composable
fun rememberLockdown(graph: AppGraph): Boolean {
    val tunnel by graph.tunnel.state.collectAsStateWithLifecycle()
    var round by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose {}
    }
    return remember(round, tunnel) { graph.tunnel.lockdown() }
}

/** Fragt einmal nach, sobald der Filter laeuft; danach erinnert nur noch der Hinweis. */
@Composable
fun ReliabilityDialog(graph: AppGraph, open: () -> Unit) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    val missing = rememberSafeguards(graph).filterValues { it != SafeState.OK }.keys
    if (settings.reliabilityAsked || state != TunnelState.ON || missing.isEmpty()) return
    fun done() = graph.settings.update { it.copy(reliabilityAsked = true) }
    AlertDialog(
        onDismissRequest = ::done,
        icon = { Icon(painterResource(R.drawable.ic_shield), contentDescription = null) },
        title = { Text(stringResource(R.string.safe_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.safe_dialog_text))
                for (item in missing) Text("• " + stringResource(item.title))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                done()
                open()
            }) { Text(stringResource(R.string.action_set_up)) }
        },
        dismissButton = { TextButton(::done) { Text(stringResource(R.string.action_later)) } },
    )
}

/** Nur was sicher fehlt. Was sich nicht pruefen laesst, soll nicht staendig mahnen. */
@Composable
fun ReliabilityNotice(graph: AppGraph, open: () -> Unit) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    val missing = rememberSafeguards(graph).count { it.value == SafeState.MISSING }
    if (missing == 0 || state != TunnelState.ON || !settings.reliabilityAsked || settings.reliabilityHidden) return
    NoticeCard(
        pluralStringResource(R.plurals.safe_notice_title, missing, missing),
        stringResource(R.string.safe_notice_text),
        stringResource(R.string.action_set_up),
        open,
        second = stringResource(R.string.action_hide),
        onSecond = { graph.settings.update { it.copy(reliabilityHidden = true) } },
    )
}

@Composable
fun ReliabilityScreen(graph: AppGraph, onBack: () -> Unit) {
    val context = LocalContext.current
    val checks = rememberSafeguards(graph).toList()
    // Die Seite fuer ungenutzte Apps oeffnet Android nur, wenn ein Ergebnis erwartet wird
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    fun open(item: Safeguard) {
        Reliability.intents(context, item).any { intent -> launches(intent) { launcher.launch(it) } }
    }

    ScreenList(title = stringResource(R.string.settings_reliability), onBack = onBack) {
        item {
            Text(
                stringResource(R.string.safe_intro), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        items(checks, key = { it.first.name }) { (item, state) ->
            Panel {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val colors = LocalStateColors.current
                    Icon(
                        painterResource(if (state == SafeState.OK) R.drawable.ic_check else R.drawable.ic_warning),
                        contentDescription = null,
                        tint = when (state) {
                            SafeState.OK -> colors.allowed
                            SafeState.MISSING -> colors.blocked
                            SafeState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(item.title), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(
                                when (state) {
                                    SafeState.OK -> R.string.safe_ok
                                    SafeState.MISSING -> R.string.safe_missing
                                    SafeState.UNKNOWN -> R.string.safe_unknown
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(stringResource(item.why), Modifier.padding(start = 56.dp, end = 16.dp, top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.align(Alignment.End).padding(end = 8.dp, bottom = 4.dp)) {
                    if (item == Safeguard.AUTOSTART && state == SafeState.UNKNOWN) {
                        TextButton({ graph.settings.update { it.copy(autostartConfirmed = true) } }) { Text(stringResource(R.string.action_is_set)) }
                    }
                    TextButton({ open(item) }) { Text(stringResource(R.string.action_open_settings)) }
                }
            }
        }
        item {
            Panel {
                SettingRow(
                    title = stringResource(R.string.safe_guide), text = stringResource(R.string.safe_guide_text), icon = R.drawable.ic_open,
                    onClick = { context.openLink(Reliability.guide) },
                )
            }
        }
    }
}

private fun launches(intent: Intent, launch: (Intent) -> Unit): Boolean = try {
    launch(intent)
    true
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
