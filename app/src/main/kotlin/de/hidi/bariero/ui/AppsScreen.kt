/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import de.hidi.bariero.core.AppMode
import de.hidi.bariero.data.AppFilter

@Composable
fun AppsScreen(graph: AppGraph) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val apps by produceState(graph.apps.latest) { value = graph.apps.installed() }
    var search by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var onlyExcluded by rememberSaveable { mutableStateOf(false) }

    val shown = remember(apps, search, system, onlyExcluded, if (onlyExcluded) settings else null) {
        val needle = search.trim()
        apps?.filter { app ->
            val matches = needle.isEmpty() || app.name.contains(needle, true) || app.id.contains(needle, true)
            // Wer sucht oder nach Ausnahmen fragt, will auch System-Apps finden
            val visible = !app.hidden || system || needle.isNotEmpty() || onlyExcluded
            matches && visible && (!onlyExcluded || !AppFilter.isFiltered(app.id, settings))
        }
    }

    ScreenList(
        title = stringResource(R.string.tab_apps),
        header = {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    settings.appMode == AppMode.ALL, { graph.settings.update { it.copy(appMode = AppMode.ALL) } },
                    SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text(stringResource(R.string.apps_mode_all)) }
                SegmentedButton(
                    settings.appMode == AppMode.SELECTED, { graph.settings.update { it.copy(appMode = AppMode.SELECTED) } },
                    SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text(stringResource(R.string.apps_mode_selected)) }
            }
            Text(
                stringResource(if (settings.appMode == AppMode.ALL) R.string.apps_hint_all else R.string.apps_hint_selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
            )
            SearchField(search, { search = it }, stringResource(R.string.search_apps))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(onlyExcluded, { onlyExcluded = !onlyExcluded }, { Text(stringResource(R.string.apps_show_excluded)) })
                FilterChip(system, { system = !system }, { Text(stringResource(R.string.apps_show_system)) })
            }
        },
    ) {
        if (shown == null) item {
            Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
        } else if (shown.isEmpty()) item { EmptyHint(stringResource(R.string.empty_search)) }
        items(shown.orEmpty(), key = { it.id }) { app ->
            val filtered = AppFilter.isFiltered(app.id, settings)
            val preset = settings.appMode == AppMode.ALL && app.id in AppFilter.SENSITIVE && !filtered
            Panel {
                Row(
                    Modifier
                        .toggleable(value = filtered, role = Role.Switch) { on -> graph.settings.update { AppFilter.with(it, app.id, on) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon({ graph.apps.icon(app.id) }, app.id, 40.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (preset) stringResource(R.string.apps_preset) else stringResource(if (filtered) R.string.apps_filtered else R.string.apps_unfiltered),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = filtered, onCheckedChange = null)
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
