/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.core.ListParser
import de.hidi.bariero.core.Settings
import de.hidi.bariero.core.UserLists
import de.hidi.bariero.data.Catalog
import de.hidi.bariero.data.Category
import de.hidi.bariero.data.ListRepository
import de.hidi.bariero.data.ListState
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun ListsScreen(graph: AppGraph, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val states by graph.lists.states.collectAsStateWithLifecycle()
    val status by graph.lists.status.collectAsStateWithLifecycle()
    val own by graph.userLists.lists.collectAsStateWithLifecycle()
    var onlyActive by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val messages = LocalMessages.current
    val refreshed = stringResource(R.string.message_lists_fresh)
    val failed = stringResource(R.string.message_lists_failed)
    val removed = stringResource(R.string.message_list_removed)
    val recommended = stringResource(R.string.message_lists_recommended)

    ScreenList(
        title = stringResource(R.string.tab_lists),
        actions = {
            if (status.refreshing) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.5.dp)
            else IconButton(onClick = {
                // Laeuft weiter, auch wenn man den Bildschirm verlaesst
                graph.scope.launch { messages.show(if (graph.lists.refresh()) refreshed else failed) }
            }) { Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.action_refresh_lists)) }
        },
    ) {
        item {
            Panel {
                SettingRow(
                    title = stringResource(R.string.rules_title),
                    text = stringResource(R.string.rules_summary, own.blocked.size.formatted(), own.allowed.size.formatted()),
                    icon = R.drawable.ic_lists,
                    onClick = { open(Screen.RULES) },
                )
            }
        }
        item {
            val count = settings.lists.size + settings.customLists.size
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pluralStringResource(R.plurals.lists_summary, count, count, status.domains.formatted()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                FilterChip(selected = onlyActive, onClick = { onlyActive = !onlyActive }, label = { Text(stringResource(R.string.show_active)) })
            }
        }

        if (settings.lists != Settings.DEFAULT_LISTS) item {
            Panel(color = MaterialTheme.colorScheme.secondaryContainer) {
                SettingRow(
                    title = stringResource(R.string.lists_recommended),
                    text = stringResource(R.string.lists_recommended_text),
                    icon = R.drawable.ic_shield,
                    onClick = {
                        val before = settings.lists
                        graph.settings.update { it.copy(lists = Settings.DEFAULT_LISTS) }
                        messages.show(recommended) { graph.settings.update { it.copy(lists = before) } }
                    },
                    trailing = {},
                )
            }
        }

        item { SectionTitle(stringResource(R.string.category_own)) }
        items(settings.customLists, key = { it.id }) { list ->
            ListRow(
                name = list.name, description = list.url, state = states[list.id], active = true, onChange = null,
                action = {
                    IconButton(onClick = {
                        graph.settings.update { it.copy(customLists = it.customLists - list) }
                        messages.show(removed.format(list.name)) {
                            graph.settings.update { it.copy(customLists = it.customLists + list) }
                        }
                    }) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.action_remove) + ": " + list.name) }
                },
            )
        }
        item {
            Panel {
                SettingRow(
                    title = stringResource(R.string.custom_list_add),
                    text = stringResource(R.string.custom_list_hint),
                    icon = R.drawable.ic_add,
                    onClick = { adding = true },
                    trailing = {},
                )
            }
        }

        for (category in Category.entries) {
            val sources = Catalog.sources.filter { it.category == category && (!onlyActive || it.id in settings.lists) }
            if (sources.isEmpty()) continue
            item(key = category.name) {
                Column {
                    SectionTitle(stringResource(category.title))
                    if (category == Category.DORMANT) Text(
                        stringResource(R.string.category_dormant_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            items(sources, key = { it.id }) { source ->
                ListRow(
                    name = source.name,
                    description = stringResource(source.description),
                    state = states[source.id],
                    active = source.id in settings.lists,
                    onChange = { on ->
                        graph.settings.update { it.copy(lists = if (on) it.lists + source.id else it.lists - source.id) }
                    },
                    action = {
                        IconButton(onClick = { context.openLink(source.homepage) }) {
                            Icon(
                                painterResource(R.drawable.ic_open), stringResource(R.string.action_homepage) + ": " + source.name,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }
        }
    }

    if (adding) AddListDialog(
        onAdd = { name, url ->
            graph.settings.update { it.copy(customLists = it.customLists + ListRepository.customList(name, url)) }
            adding = false
        },
        onClose = { adding = false },
    )
}

@Composable
private fun ListRow(
    name: String,
    description: String,
    state: ListState?,
    active: Boolean,
    onChange: ((Boolean) -> Unit)?,
    action: @Composable () -> Unit,
) {
    Panel {
        Row(
            Modifier
                .then(if (onChange != null) Modifier.toggleable(value = active, role = Role.Switch, onValueChange = onChange) else Modifier)
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (active && state != null) {
                    val failed = state.failed
                    Text(
                        when {
                            failed && state.entries > 0 -> stringResource(R.string.list_stale, state.entries.formatted())
                            failed -> stringResource(R.string.list_failed)
                            else -> stringResource(R.string.list_fresh, state.entries.formatted(), ago(state.checked))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            action()
            if (onChange != null) {
                Spacer(Modifier.width(4.dp))
                Switch(checked = active, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun AddListDialog(onAdd: (String, String) -> Unit, onClose: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val parsed = url.trim().toHttpUrlOrNull()?.takeIf { '.' in it.host }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.custom_list_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.custom_list_formats), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.custom_list_url)) },
                    isError = url.isNotBlank() && parsed == null,
                    supportingText = { if (url.isNotBlank() && parsed == null) Text(stringResource(R.string.custom_list_invalid)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.custom_list_name)) },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { onAdd(name.trim().ifEmpty { parsed!!.host }, parsed.toString()) }) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Die eigenen Sperren und Freigaben. */
@Composable
fun RulesScreen(graph: AppGraph, onBack: () -> Unit) {
    val lists by graph.userLists.lists.collectAsStateWithLifecycle()
    var showAllowed by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val change = rememberChange(graph)
    val messages = LocalMessages.current
    val removed = stringResource(R.string.message_rule_removed)
    val blockedText = stringResource(R.string.message_blocked)
    val allowedText = stringResource(R.string.message_allowed)

    val status by graph.lists.status.collectAsStateWithLifecycle()
    val version by graph.lists.version.collectAsStateWithLifecycle()
    val redundant by produceState(UserLists.EMPTY, lists, version, status.refreshing) { value = graph.lists.redundant(lists) }
    var tidying by rememberSaveable { mutableStateOf(false) }

    val entries = if (showAllowed) lists.allowed else lists.blocked
    val needless = if (showAllowed) redundant.allowed else redundant.blocked
    val needle = search.trim().lowercase()
    val found = remember(entries, needle) { if (needle.isEmpty()) entries else entries.filter { needle in it } }
    // Das Suchfeld ist zugleich das Eingabefeld: was es noch nicht gibt, laesst sich hinzufuegen
    val wildcard = needle.startsWith("*.")
    val candidate = ListParser.domain(needle.removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("*."))
        ?.let { if (wildcard && showAllowed) "*.$it" else it }?.takeIf { it !in entries }

    ScreenList(
        title = stringResource(R.string.rules_title),
        onBack = onBack,
        header = {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(!showAllowed, { showAllowed = false }, SegmentedButtonDefaults.itemShape(0, 2)) {
                    Text(stringResource(R.string.rules_blocked, lists.blocked.size.formatted()))
                }
                SegmentedButton(showAllowed, { showAllowed = true }, SegmentedButtonDefaults.itemShape(1, 2)) {
                    Text(stringResource(R.string.rules_allowed, lists.allowed.size.formatted()))
                }
            }
            Spacer(Modifier.height(8.dp))
            SearchField(search, { search = it }, stringResource(R.string.rules_search))
            Text(
                stringResource(if (showAllowed) R.string.rules_hint_allowed else R.string.rules_hint_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
            )
            // Ueber der Liste statt darin: er kommt erst nach dem Nachrechnen dazu, und eine Liste
            // fuegt oben Neues ausserhalb des sichtbaren Bereichs ein
            if (needless.isNotEmpty() && needle.isEmpty()) {
                Panel(Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    SettingRow(
                        title = pluralStringResource(R.plurals.tidy_title, needless.size, needless.size.formatted()),
                        text = stringResource(if (showAllowed) R.string.tidy_text_allowed else R.string.tidy_text_blocked),
                        icon = R.drawable.ic_check,
                        onClick = { tidying = true },
                    )
                }
            }
        },
    ) {
        if (candidate != null) item {
            Panel(color = MaterialTheme.colorScheme.primaryContainer) {
                SettingRow(
                    title = stringResource(if (showAllowed) R.string.rules_add_allowed else R.string.rules_add_blocked, candidate),
                    icon = R.drawable.ic_add,
                    onClick = {
                        scope.launch {
                            graph.changeRules { if (showAllowed) it.allow(candidate) else it.block(candidate) }
                            messages.show((if (showAllowed) allowedText else blockedText).format(candidate))
                        }
                        search = ""
                    },
                    trailing = {},
                )
            }
        }
        if (found.isEmpty() && candidate == null) item {
            EmptyHint(stringResource(if (needle.isEmpty()) R.string.rules_empty else R.string.empty_search))
        }
        items(found, key = { it }) { entry ->
            Panel {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateIcon(!showAllowed)
                    Spacer(Modifier.width(12.dp))
                    Text(breakable(entry), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(onClick = { change(removed.format(entry)) { it.remove(entry) } }) {
                        Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.action_remove) + ": " + entry)
                    }
                }
            }
        }
    }

    if (tidying && needless.isNotEmpty()) {
        val done = pluralStringResource(R.plurals.tidy_done, needless.size, needless.size.formatted())
        val drop = needless.toSet()
        AlertDialog(
            onDismissRequest = { tidying = false },
            title = { Text(pluralStringResource(R.plurals.tidy_title, needless.size, needless.size.formatted())) },
            text = {
                Column {
                    Text(stringResource(R.string.tidy_question), style = MaterialTheme.typography.bodyMedium)
                    LazyColumn(Modifier.padding(top = 12.dp).heightIn(max = 360.dp)) {
                        items(needless) { Text(breakable(it), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    tidying = false
                    change(done) { if (showAllowed) it.copy(allowed = it.allowed - drop) else it.copy(blocked = it.blocked - drop) }
                }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { TextButton({ tidying = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
