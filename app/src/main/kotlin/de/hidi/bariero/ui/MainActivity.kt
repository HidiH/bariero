/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.graph
import de.hidi.bariero.vpn.TunnelState

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle()
            val dark = isDark(settings.theme)
            LaunchedEffect(dark) {
                // Richtet sich nach der Einstellung in der App, nicht nach der von Android
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            BarieroTheme(settings.theme, settings.dynamicColor) { AppRoot(graph) }
        }
    }

    override fun onStart() {
        super.onStart()
        val tunnel = graph.tunnel
        // Sollte laufen, tut es aber nicht: etwa nachdem das System die App beendet hat
        if (graph.settings.current.enabled && tunnel.state.value == TunnelState.OFF) {
            val paused = graph.settings.current.pausedUntil
            if (tunnel.start()) graph.settings.update { it.copy(pausedUntil = paused) }
        }
    }
}
