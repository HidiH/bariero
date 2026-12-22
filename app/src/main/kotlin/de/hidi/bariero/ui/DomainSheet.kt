/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.core.HostStats
import de.hidi.bariero.core.RuleSet
import de.hidi.bariero.core.Verdict
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/** Alles zu einer Adresse: ob, warum und durch wen gesperrt, und was sich daran aendern laesst. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DomainSheet(
    graph: AppGraph,
    host: String,
    stats: HostStats?,
    rules: RuleSet,
    toggle: (String) -> Unit,
    onClose: () -> Unit,
) {
    val verdict = rules.verdict(host)
    val own = rules.user.matching(host)
    val domain = remember(host) { registrableDomain(host) }
    val change = rememberChange(graph)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SelectionContainer(Modifier.weight(1f)) {
                    Text(breakable(host), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(host, host))) } }) {
                    Icon(painterResource(R.drawable.ic_copy), stringResource(R.string.action_copy))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(verdict.blocked)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (verdict.blocked) R.string.state_blocked else R.string.state_allowed),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(reason(graph, host, verdict, own, rules), style = MaterialTheme.typography.bodyMedium)

            if (stats != null) {
                Spacer(Modifier.height(16.dp))
                Fact(stringResource(R.string.fact_last), ago(stats.last))
                Fact(stringResource(R.string.fact_blocked), stats.blocked.formatted())
                Fact(stringResource(R.string.fact_allowed), stats.allowed.formatted())
                stats.app?.let { app ->
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(stringResource(R.string.fact_app))
                        AppIcon({ graph.apps.icon(app) }, app, 24.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(remember(app) { graph.apps.name(app) }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { toggle(host); close() }) {
                    Text(stringResource(if (verdict.blocked) R.string.action_allow_this else R.string.action_block_this))
                }
                if (domain != null) {
                    val blocked = stringResource(R.string.message_blocked, domain)
                    val allowed = stringResource(R.string.message_allowed_all, domain)
                    if (domain != host || verdict.blocked) {
                        OutlinedButton(onClick = {
                            if (verdict.blocked) change(allowed) { it.remove(host).remove(domain).allow("*.$domain") }
                            else change(blocked) { it.remove("*.$domain").remove(host).block(domain) }
                            close()
                        }) {
                            Text(stringResource(if (verdict.blocked) R.string.action_allow_domain else R.string.action_block_domain, domain))
                        }
                    }
                }
                if (own != null) {
                    val removed = stringResource(R.string.message_rule_removed, own)
                    OutlinedButton(onClick = { change(removed) { it.remove(own) }; close() }) {
                        Text(stringResource(R.string.action_remove_rule))
                    }
                }
            }
        }
    }
}

@Composable
private fun reason(graph: AppGraph, host: String, verdict: Verdict, own: String?, rules: RuleSet): String = when (verdict) {
    Verdict.USER_BLOCKED, Verdict.USER_ALLOWED -> stringResource(R.string.reason_own, own.orEmpty())
    Verdict.PASSED -> stringResource(if (host in rules.blocklist) R.string.reason_exception else R.string.reason_none)
    Verdict.BLOCKED -> {
        val names by produceState<List<String>?>(null, host, rules) { value = graph.lists.blockedBy(host) }
        when (val found = names) {
            null -> stringResource(R.string.reason_searching)
            else -> if (found.isEmpty()) stringResource(R.string.reason_list_unknown)
            else stringResource(R.string.reason_lists, found.joinToString(", "))
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Label(label)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.width(140.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** "a.b.beispiel.co.uk" zu "beispiel.co.uk"; null bei Endungen und Namen aus dem Heimnetz */
fun registrableDomain(host: String): String? = try {
    HttpUrl.Builder().scheme("https").host(host).build().topPrivateDomain()
} catch (_: IllegalArgumentException) {
    null
}
