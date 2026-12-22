/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hidi.bariero.AppGraph
import de.hidi.bariero.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class Screen(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val parent: Screen? = null,
    /** Kuerzer, weil auf schmalen Telefonen fuenf nebeneinander passen muessen */
    @param:StringRes val label: Int = title,
) {
    HOME(R.string.tab_home, R.drawable.ic_shield),
    ACTIVITY(R.string.tab_activity, R.drawable.ic_activity),
    LISTS(R.string.tab_lists, R.drawable.ic_lists),
    APPS(R.string.tab_apps, R.drawable.ic_apps),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings, label = R.string.tab_settings_short),
    RULES(R.string.rules_title, R.drawable.ic_lists, LISTS),
    DNS(R.string.dns_title, R.drawable.ic_dns, SETTINGS),
    RELIABILITY(R.string.settings_reliability, R.drawable.ic_shield, SETTINGS),
    ABOUT(R.string.about_title, R.drawable.ic_shield, SETTINGS),
    ;

    val tab: Screen get() = parent ?: this
}

/** Kurze Meldung am unteren Rand, auf Wunsch mit "Rueckgaengig". */
class Messages(private val host: SnackbarHostState, private val scope: CoroutineScope, private val undoLabel: String) {
    fun show(text: String, undo: (() -> Unit)? = null) {
        scope.launch {
            // Die neueste Meldung zaehlt, aeltere nicht erst absitzen
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(
                message = text,
                actionLabel = if (undo != null) undoLabel else null,
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }
}

val LocalMessages = staticCompositionLocalOf<Messages> { error("Keine Meldungen") }

@Composable
fun AppRoot(graph: AppGraph) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val saved = rememberSaveableStateHolder()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.action_undo)
    val messages = remember(undo) { Messages(snackbars, scope, undo) }

    BackHandler(enabled = screen != Screen.HOME) { screen = screen.parent ?: Screen.HOME }

    CompositionLocalProvider(LocalMessages provides messages) {
        Surface(color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 600.dp
                Row {
                    if (wide) Rail(screen) { screen = it }
                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing.only(
                            if (wide) WindowInsetsSides.Vertical + WindowInsetsSides.End
                            else WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal,
                        ),
                        bottomBar = { if (!wide) Bar(screen) { screen = it } },
                        snackbarHost = { SnackbarHost(snackbars) },
                    ) { padding ->
                        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                            saved.SaveableStateProvider(screen.name) {
                                when (screen) {
                                    Screen.HOME -> HomeScreen(graph) { screen = it }
                                    Screen.ACTIVITY -> ActivityScreen(graph)
                                    Screen.LISTS -> ListsScreen(graph) { screen = it }
                                    Screen.APPS -> AppsScreen(graph)
                                    Screen.SETTINGS -> SettingsScreen(graph) { screen = it }
                                    Screen.RULES -> RulesScreen(graph) { screen = Screen.LISTS }
                                    Screen.DNS -> DnsScreen(graph) { screen = Screen.SETTINGS }
                                    Screen.RELIABILITY -> ReliabilityScreen(graph) { screen = Screen.SETTINGS }
                                    Screen.ABOUT -> AboutScreen { screen = Screen.SETTINGS }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val tabs = Screen.entries.filter { it.parent == null }

@Composable
private fun Bar(current: Screen, onSelect: (Screen) -> Unit) {
    NavigationBar {
        for (tab in tabs) {
            NavigationBarItem(
                selected = current.tab == tab,
                onClick = { onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun Rail(current: Screen, onSelect: (Screen) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
    ) {
        Spacer(Modifier.weight(1f))
        Column {
            for (tab in tabs) {
                NavigationRailItem(
                    modifier = Modifier.padding(vertical = 4.dp),
                    selected = current.tab == tab,
                    onClick = { onSelect(tab) },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                    label = { Text(stringResource(tab.label), maxLines = 1) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
    }
}
