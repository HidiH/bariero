/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.hidi.bariero.R
import de.hidi.bariero.graph
import de.hidi.bariero.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Kachel in den Schnelleinstellungen */
class TileToggle : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch {
            combine(graph.settings.settings, graph.tunnel.state, graph.engine.status) { settings, state, dns -> Triple(settings, state, dns) }
                .collect { (settings, state, dns) ->
                    val tile = qsTile ?: return@collect
                    val paused = settings.isPaused(System.currentTimeMillis())
                    tile.state = if (state == TunnelState.ON || state == TunnelState.STARTING) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    tile.label = getString(R.string.app_name)
                    val text = getString(
                        when {
                            state == TunnelState.OFF -> R.string.tile_off
                            state == TunnelState.FAILED -> R.string.state_failed
                            state == TunnelState.NO_APPS -> R.string.state_no_apps
                            paused -> R.string.tile_paused
                            state == TunnelState.STARTING -> R.string.state_starting
                            dns.detour -> R.string.tile_detour
                            else -> R.string.tile_on
                        },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = text
                    else tile.contentDescription = text
                    tile.updateTile()
                }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        when (graph.tunnel.state.value) {
            TunnelState.ON, TunnelState.STARTING -> graph.tunnel.stop()
            TunnelState.OFF, TunnelState.FAILED -> if (!graph.tunnel.start()) openApp()
            TunnelState.NO_APPS -> openApp()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
