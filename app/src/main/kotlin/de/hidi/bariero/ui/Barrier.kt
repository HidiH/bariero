/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

enum class BarrierMood { OPEN, PAUSED, CLOSED }

/** Die Schranke aus dem App-Symbol: zu, wenn gesperrt wird, sonst offen. Antippen schaltet um. */
@Composable
fun Barrier(mood: BarrierMood, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalStateColors.current
    val angle by animateFloatAsState(
        if (mood == BarrierMood.CLOSED) 0f else -36f,
        spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "Schranke",
    )
    val lamp by animateColorAsState(
        when (mood) {
            BarrierMood.CLOSED -> colors.barrierRed
            BarrierMood.PAUSED -> colors.lampPaused
            BarrierMood.OPEN -> colors.lampOff
        },
        label = "Lampe",
    )
    Canvas(
        modifier
            .aspectRatio(1.6f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
    ) {
        val unit = size.width / 100f
        val ground = size.height - 3 * unit
        val pivot = Offset(17 * unit, ground - 21 * unit)
        val thickness = 9 * unit

        drawLine(colors.lampOff, Offset(2 * unit, ground), Offset(98 * unit, ground), 1.2f * unit, StrokeCap.Round)
        // Auflage auf der anderen Seite
        drawRoundRect(
            colors.barrierPost, Offset(86 * unit, pivot.y + thickness / 2), Size(4 * unit, ground - pivot.y - thickness / 2),
            CornerRadius(1 * unit),
        )

        rotate(angle, pivot) {
            val arm = Path().apply {
                addRoundRect(
                    RoundRect(
                        pivot.x - 9 * unit, pivot.y - thickness / 2, 93 * unit, pivot.y + thickness / 2,
                        CornerRadius(2.4f * unit),
                    ),
                )
            }
            clipPath(arm) {
                drawPath(arm, colors.barrierWhite)
                val step = 14 * unit
                var x = pivot.x - 14 * unit
                while (x < 100 * unit) {
                    drawPath(
                        Path().apply {
                            moveTo(x, pivot.y + thickness / 2)
                            lineTo(x + step / 2, pivot.y + thickness / 2)
                            lineTo(x + step / 2 + thickness * 0.66f, pivot.y - thickness / 2)
                            lineTo(x + thickness * 0.66f, pivot.y - thickness / 2)
                            close()
                        },
                        colors.barrierRed,
                    )
                    x += step
                }
            }
        }

        drawCircle(lamp.copy(alpha = if (mood == BarrierMood.OPEN) 0f else 0.22f), 6.2f * unit, Offset(pivot.x, pivot.y - 12 * unit))
        // Der Pfosten verdeckt das Lager und den Schein der Lampe
        drawRoundRect(
            colors.barrierPost, Offset(pivot.x - 5 * unit, pivot.y - 8 * unit), Size(10 * unit, ground - pivot.y + 8 * unit),
            CornerRadius(2 * unit),
        )
        drawCircle(colors.barrierWhite, 1.8f * unit, pivot)
        drawCircle(lamp, 3.6f * unit, Offset(pivot.x, pivot.y - 12 * unit))
    }
}
