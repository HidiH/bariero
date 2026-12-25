/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.core.HostStats
import de.hidi.bariero.core.RuleSet
import de.hidi.bariero.core.StatsSnapshot
import de.hidi.bariero.core.UserLists
import kotlinx.coroutines.launch

private enum class Show(val label: Int) { ALL(R.string.show_all), BLOCKED(R.string.show_blocked), ALLOWED(R.string.show_allowed) }
private enum class Order(val label: Int) { RECENT(R.string.order_recent), FREQUENT(R.string.order_frequent), NAME(R.string.order_name) }

/** Was gerade gilt, sobald sich eigene Regeln oder Listen aendern. */
@Composable
fun currentRules(graph: AppGraph): RuleSet {
    val user by graph.userLists.lists.collectAsStateWithLifecycle()
    val version by graph.lists.version.collectAsStateWithLifecycle()
    return remember(user, version) { graph.lists.rulesWith(user.rules()) }
}

/** Sperrt oder gibt frei, je nachdem, was gerade gilt. */
@Composable
fun rememberToggle(graph: AppGraph): (String) -> Unit {
    val messages = LocalMessages.current
    val blockedText = stringResource(R.string.message_blocked)
    val allowedText = stringResource(R.string.message_allowed)
    return remember(graph, messages, blockedText, allowedText) {
        fun toggle(host: String, announce: Boolean) {
            // Im Bereich der App: diese Seite kann schon zu sein, wenn jemand "Rueckgaengig" antippt
            graph.scope.launch {
                graph.changeRules { it.toggle(host, graph.lists.rules) }
                val blocked = graph.lists.rulesWith(graph.userLists.lists.value.rules()).verdict(host).blocked
                if (announce) messages.show((if (blocked) blockedText else allowedText).format(host)) { toggle(host, false) }
            }
        }
        { host -> toggle(host, true) }
    }
}

@Composable
fun ActivityScreen(graph: AppGraph) {
    val live by graph.stats.snapshots.collectAsStateWithLifecycle(null)
    // Die Liste springt nicht von selbst: sonst traefe der Finger die falsche Adresse. Neues
    // kommt beim Oeffnen und auf Knopfdruck.
    var shown by remember { mutableStateOf<StatsSnapshot?>(null) }
    LifecycleStartEffect(Unit) {
        shown = null
        onStopOrDispose {}
    }
    LaunchedEffect(live, shown) { if (shown == null) shown = live }

    var search by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(Show.ALL) }
    var order by rememberSaveable { mutableStateOf(Order.RECENT) }
    var details by rememberSaveable { mutableStateOf<String?>(null) }
    val rules = currentRules(graph)
    val toggle = rememberToggle(graph)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val rows = remember(shown, search, show, order, if (show == Show.ALL) null else rules) {
        val needle = search.trim()
        shown?.hosts.orEmpty()
            .filter { needle.isEmpty() || it.host.contains(needle, ignoreCase = true) || it.app?.contains(needle, ignoreCase = true) == true }
            .filter {
                when (show) {
                    Show.ALL -> true
                    Show.BLOCKED -> it.blocked > 0
                    Show.ALLOWED -> it.allowed > 0
                }
            }
            .sortedWith(
                when (order) {
                    Order.RECENT -> compareByDescending { it.last }
                    Order.FREQUENT -> compareByDescending {
                        when (show) {
                            Show.ALL -> it.total
                            Show.BLOCKED -> it.blocked
                            Show.ALLOWED -> it.allowed
                        }
                    }
                    Order.NAME -> compareBy { it.host }
                },
            )
    }
    val news = remember(live, shown) {
        val seen = shown?.hosts.orEmpty().maxOfOrNull { it.last } ?: 0
        live?.hosts.orEmpty().count { it.last > seen }
    }

    ScreenList(
        title = stringResource(R.string.tab_activity),
        state = list,
        actions = { OrderMenu(order) { order = it } },
        header = {
            SearchField(search, { search = it }, stringResource(R.string.search_activity))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (option in Show.entries) {
                    FilterChip(selected = show == option, onClick = { show = option }, label = { Text(stringResource(option.label)) })
                }
                if (news > 0 && shown != null) {
                    FilledTonalButton(
                        onClick = {
                            shown = live
                            scope.launch { list.scrollToItem(0) }
                        },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    ) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(pluralStringResource(R.plurals.new_requests, news, news))
                    }
                }
            }
        },
    ) {
        if (rows.isEmpty() && shown != null) item {
            EmptyHint(stringResource(if (search.isBlank() && show == Show.ALL) R.string.empty_activity else R.string.empty_search))
        }
        items(rows, key = { it.host }) { row ->
            HostRow(graph, row, rules.verdict(row.host).blocked, onOpen = { details = row.host }, onToggle = { toggle(row.host) })
        }
    }

    details?.let { host ->
        DomainSheet(graph, host, live?.hosts?.firstOrNull { it.host == host }, rules, toggle) { details = null }
    }
}

@Composable
private fun OrderMenu(order: Order, onChange: (Order) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_sort), stringResource(R.string.action_sort)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in Order.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    onClick = {
                        open = false
                        onChange(option)
                    },
                    trailingIcon = { if (option == order) Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun HostRow(graph: AppGraph, row: HostStats, blocked: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    Panel {
        Row(
            Modifier.clickable(onClick = onOpen).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StateIcon(blocked)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    breakable(row.host), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val parts = buildList {
                    add(ago(row.last))
                    add(pluralStringResource(R.plurals.times, row.total, row.total.formatted()))
                    row.app?.let { add(remember(it) { graph.apps.name(it) }) }
                }
                Text(
                    parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            ToggleButton(row.host, blocked, onToggle)
        }
    }
}

@Composable
fun StateIcon(blocked: Boolean) {
    val colors = LocalStateColors.current
    Icon(
        painterResource(if (blocked) R.drawable.ic_block else R.drawable.ic_check),
        contentDescription = stringResource(if (blocked) R.string.state_blocked else R.string.state_allowed),
        tint = if (blocked) colors.blocked else colors.allowed,
        modifier = Modifier.size(24.dp),
    )
}

/** Sagt, was passiert, nicht was gilt. Was gilt, zeigt das Symbol am Anfang der Zeile. */
@Composable
fun ToggleButton(host: String, blocked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalStateColors.current
    val label = stringResource(if (blocked) R.string.action_allow else R.string.action_block)
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.widthIn(min = 100.dp).semantics { contentDescription = "$label: $host" },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (blocked) colors.allowed else colors.blocked),
    ) { Text(label, maxLines = 1) }
}

/** Nimmt einen Eintrag der eigenen Regeln zurueck, mit Ausweg. */
@Composable
fun rememberChange(graph: AppGraph): (String, (UserLists) -> UserLists) -> Unit {
    val messages = LocalMessages.current
    return remember(graph, messages) {
        { text, change ->
            // Wie oben: das Fenster mit dem Knopf ist beim "Rueckgaengig" laengst zu
            graph.scope.launch {
                val before = graph.userLists.lists.value
                graph.changeRules(change)
                messages.show(text) { graph.scope.launch { graph.changeRules { before } } }
            }
        }
    }
}
