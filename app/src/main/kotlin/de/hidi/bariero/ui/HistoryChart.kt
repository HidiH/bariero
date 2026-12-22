/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.hidi.bariero.R
import de.hidi.bariero.core.HourStats
import de.hidi.bariero.core.StatsStore
import java.util.Date

private const val HOURS = 24

/** Gestapelte Saeulen der letzten 24 Stunden. Antippen zeigt die Werte einer Stunde. */
@Composable
fun HistoryChart(all: List<HourStats>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalStateColors.current
    val text = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = text)
    val measurer = rememberTextMeasurer()

    val now = System.currentTimeMillis() / StatsStore.HOUR
    val hours = remember(all, now) {
        val known = all.associateBy { it.hour }
        List(HOURS) { i -> (now - HOURS + 1 + i).let { known[it] ?: HourStats(it, 0, 0) } }
    }
    var selectedHour by remember { mutableStateOf<Long?>(null) }
    val selected = hours.firstOrNull { it.hour == selectedHour }
    val blocked = selected?.blocked ?: hours.sumOf { it.blocked }
    val allowed = selected?.allowed ?: hours.sumOf { it.allowed }
    val clock = android.text.format.DateFormat.getTimeFormat(context)
    fun time(hour: Long) = clock.format(Date(hour * StatsStore.HOUR))

    val period = selected?.let { stringResource(R.string.history_hour, time(it.hour), time(it.hour + 1)) }
        ?: stringResource(R.string.history_day)
    val summary = stringResource(R.string.history_summary, period, blocked.formatted(), allowed.formatted())

    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = summary }) {
        Text(period, style = MaterialTheme.typography.bodySmall, color = text)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Legend(colors.chartBlocked, stringResource(R.string.history_blocked, blocked.formatted()))
            Legend(colors.chartAllowed, stringResource(R.string.history_allowed, allowed.formatted()))
        }
        Spacer(Modifier.height(12.dp))
        val highest = niceCeiling(hours.maxOf { it.blocked + it.allowed })
        val ticks = remember(hours) { listOf(0, 6, 12, 18).map { it to time(hours[it].hour) } }
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).pointerInput(hours, highest) {
                detectTapGestures { at ->
                    val gutter = measurer.measure(highest.formatted(), labelStyle).size.width + 6.dp.toPx()
                    val index = ((at.x - gutter) / ((size.width - gutter) / HOURS.toFloat())).toInt().coerceIn(0, HOURS - 1)
                    val hour = hours[index].hour
                    selectedHour = if (selectedHour == hour) null else hour
                }
            },
        ) {
            val labelHeight = 18.dp.toPx()
            val base = size.height - labelHeight
            // Eigener Rand fuer die Achsenbeschriftung, sonst verdecken die Saeulen sie
            val gutter = measurer.measure(highest.formatted(), labelStyle).size.width + 6.dp.toPx()
            val slot = (size.width - gutter) / HOURS
            val bar = minOf(slot * 0.68f, 24.dp.toPx())
            val gap = 2.dp.toPx()
            val radius = minOf(4.dp.toPx(), bar / 2)

            for (part in listOf(0.5f, 1f)) {
                val y = base - (base - labelHeight) * part
                drawLine(line, Offset(gutter, y), Offset(size.width, y), 1f)
                drawText(measurer, (highest * part).toInt().formatted(), Offset(0f, y - 8.dp.toPx()), labelStyle)
            }
            drawLine(line, Offset(gutter, base), Offset(size.width, base), 1f)

            hours.forEachIndexed { i, hour ->
                val left = gutter + i * slot + (slot - bar) / 2
                val scale = (base - labelHeight) / highest
                val fade = if (selectedHour == null || hour.hour == selectedHour) 1f else 0.35f
                val blockedTop = base - hour.blocked * scale
                var top = blockedTop
                if (hour.allowed > 0) {
                    val bottom = if (hour.blocked > 0) blockedTop - gap else base
                    top = minOf(bottom - 1f, blockedTop - hour.allowed * scale)
                    drawPath(column(left, top, bar, bottom, radius), colors.chartAllowed.copy(alpha = fade))
                }
                if (hour.blocked > 0) {
                    val round = if (hour.allowed > 0) 0f else radius
                    drawPath(column(left, blockedTop, bar, base, round), colors.chartBlocked.copy(alpha = fade))
                }
            }
            for ((index, label) in ticks) {
                drawText(measurer, label, Offset(gutter + index * slot, base + 3.dp.toPx()), labelStyle)
            }
        }
    }
}

/** Oben rund, unten gerade auf der Grundlinie */
private fun column(left: Float, top: Float, width: Float, bottom: Float, radius: Float) = Path().apply {
    val corner = CornerRadius(minOf(radius, (bottom - top).coerceAtLeast(0f)))
    addRoundRect(RoundRect(Rect(left, top, left + width, bottom), topLeft = corner, topRight = corner))
}

private fun niceCeiling(value: Int): Int {
    var step = 10
    while (true) {
        for (factor in intArrayOf(1, 2, 4, 6, 10)) if (step * factor >= value) return step * factor
        step *= 10
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp)) { Canvas(Modifier.size(10.dp)) { drawRoundRect(color, cornerRadius = CornerRadius(3.dp.toPx())) } }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
