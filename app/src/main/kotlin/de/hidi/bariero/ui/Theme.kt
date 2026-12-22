/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import de.hidi.bariero.core.ThemeMode

/** Farben mit fester Bedeutung. Stehen nie allein, immer mit Symbol oder Text. */
@Immutable
class StateColors(
    val blocked: Color,
    val allowed: Color,
    /** Balken im Verlauf: Gesperrtes traegt die Farbe, der Rest tritt zurueck */
    val chartBlocked: Color,
    val chartAllowed: Color,
    val barrierRed: Color,
    val barrierWhite: Color,
    val barrierPost: Color,
    val lampOff: Color,
    val lampPaused: Color,
)

val LocalStateColors = staticCompositionLocalOf<StateColors> { error("Kein Theme") }

private val Light = lightColorScheme(
    primary = Color(0xFF1F4E79),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E5F5),
    onPrimaryContainer = Color(0xFF0B2A45),
    secondary = Color(0xFF4C6175),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE6F0),
    onSecondaryContainer = Color(0xFF17324D),
    tertiary = Color(0xFF8A5A00),
    tertiaryContainer = Color(0xFFFFE8C2),
    onTertiaryContainer = Color(0xFF3D2800),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFFBE0DE),
    onErrorContainer = Color(0xFF5C120D),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF14202C),
    surface = Color(0xFFF6F8FB),
    onSurface = Color(0xFF14202C),
    surfaceVariant = Color(0xFFE2E9F0),
    onSurfaceVariant = Color(0xFF4A5A6A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEDF2F7),
    surfaceContainerHigh = Color(0xFFE7EDF3),
    surfaceContainerHighest = Color(0xFFDFE7EF),
    outline = Color(0xFF74859A),
    outlineVariant = Color(0xFFCDD7E1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9CCAF5),
    onPrimary = Color(0xFF08304F),
    primaryContainer = Color(0xFF1E4568),
    onPrimaryContainer = Color(0xFFD5E8FA),
    secondary = Color(0xFFB4C8DB),
    onSecondary = Color(0xFF1C3144),
    secondaryContainer = Color(0xFF2A4054),
    onSecondaryContainer = Color(0xFFD3E3F2),
    tertiary = Color(0xFFF4BF6B),
    tertiaryContainer = Color(0xFF4F3800),
    onTertiaryContainer = Color(0xFFFFE0B0),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF6B1D1A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0D1620),
    onBackground = Color(0xFFE2EAF2),
    surface = Color(0xFF0D1620),
    onSurface = Color(0xFFE2EAF2),
    surfaceVariant = Color(0xFF243342),
    onSurfaceVariant = Color(0xFFAFBECC),
    surfaceContainerLowest = Color(0xFF0A121A),
    surfaceContainerLow = Color(0xFF16212E),
    surfaceContainer = Color(0xFF141F2B),
    surfaceContainerHigh = Color(0xFF1D2A38),
    surfaceContainerHighest = Color(0xFF263545),
    outline = Color(0xFF8496A8),
    outlineVariant = Color(0xFF324354),
)

private val LightStates = StateColors(
    blocked = Color(0xFFB92B34),
    allowed = Color(0xFF1B7348),
    chartBlocked = Color(0xFFD23B44),
    chartAllowed = Color(0xFF6F8CA6),
    barrierRed = Color(0xFFE5383B),
    barrierWhite = Color.White,
    barrierPost = Color(0xFF17324D),
    lampOff = Color(0xFFB9C6D3),
    lampPaused = Color(0xFFF2A11F),
)

private val DarkStates = StateColors(
    blocked = Color(0xFFFF9A9A),
    allowed = Color(0xFF7FD8A8),
    chartBlocked = Color(0xFFE8666C),
    chartAllowed = Color(0xFF5F7488),
    barrierRed = Color(0xFFE5484D),
    barrierWhite = Color(0xFFF1F5F9),
    barrierPost = Color(0xFF9DB4CA),
    lampOff = Color(0xFF33465A),
    lampPaused = Color(0xFFF2A11F),
)

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun BarieroTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    CompositionLocalProvider(LocalStateColors provides if (dark) DarkStates else LightStates) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
