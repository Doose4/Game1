package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.game.Vec2
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SlateBorder
import kotlin.math.hypot

@Composable
internal fun VirtualJoystick(
    accentColor: Color,
    onVectorChanged: (Vec2) -> Unit,
    modifier: Modifier = Modifier,
    inputEnabled: Boolean = true
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    val currentOnVectorChanged by rememberUpdatedState(onVectorChanged)
    val currentInputEnabled by rememberUpdatedState(inputEnabled)

    LaunchedEffect(inputEnabled) {
        if (!inputEnabled) {
            knobOffset = Offset.Zero
            currentOnVectorChanged(Vec2.Zero)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            knobOffset = Offset.Zero
            currentOnVectorChanged(Vec2.Zero)
        }
    }

    Box(
        modifier = modifier
            .size(128.dp)
            .testTag("virtual_joystick")
            .pointerInput(Unit) {
                var activePointerId: PointerId? = null

                fun resetJoystick() {
                    activePointerId = null
                    knobOffset = Offset.Zero
                    currentOnVectorChanged(Vec2.Zero)
                }

                fun applyPointerPos(pos: Offset) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadiusPx = (size.width * 0.40f).coerceAtLeast(24f)
                    val delta = pos - center
                    val dist = hypot(delta.x, delta.y)
                    val clamped = if (dist > maxRadiusPx) delta * (maxRadiusPx / dist) else delta
                    knobOffset = clamped

                    val rawNorm = (dist / maxRadiusPx).coerceIn(0f, 1f)
                    if (rawNorm < 0.12f || dist < 1f) {
                        currentOnVectorChanged(Vec2.Zero)
                    } else {
                        val scaledMag = ((rawNorm - 0.12f) / 0.58f).coerceIn(0f, 1f)
                        currentOnVectorChanged(
                            Vec2((delta.x / dist) * scaledMag, (delta.y / dist) * scaledMag)
                        )
                    }
                }

                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Main)
                            if (!currentInputEnabled) {
                                if (activePointerId != null) {
                                    resetJoystick()
                                }
                                continue
                            }

                            val currentId = activePointerId
                            if (currentId != null) {
                                val current = event.changes.firstOrNull { it.id == currentId }
                                if (current == null || !current.pressed) {
                                    if (current != null && !current.isConsumed) {
                                        current.consume()
                                    }
                                    resetJoystick()
                                    // Immediately fall through without awaitAllPointersUp so
                                    // a back-to-back touch in the same frame reacquires at once.
                                } else if (current.isConsumed) {
                                    resetJoystick()
                                } else {
                                    current.consume()
                                    applyPointerPos(current.position)
                                    continue
                                }
                            }

                            val newDown = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                            if (newDown != null) {
                                activePointerId = newDown.id
                                newDown.consume()
                                applyPointerPos(newDown.position)
                            }
                        }
                    }
                } finally {
                    resetJoystick()
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension * 0.44f

            drawCircle(
                color = ObsidianSurface.copy(alpha = 0.65f),
                radius = outerR,
                center = center
            )
            drawCircle(
                color = SlateBorder.copy(alpha = 0.85f),
                radius = outerR,
                center = center,
                style = Stroke(width = 2.5f)
            )

            val nubCenter = center + knobOffset * 0.72f
            val nubR = 20f
            val nubPath = Path().apply {
                moveTo(nubCenter.x, nubCenter.y - nubR)
                lineTo(nubCenter.x + nubR, nubCenter.y)
                lineTo(nubCenter.x, nubCenter.y + nubR)
                lineTo(nubCenter.x - nubR, nubCenter.y)
                close()
            }
            drawPath(path = nubPath, color = ObsidianElevated)
            drawPath(path = nubPath, color = accentColor, style = Stroke(width = 2.5f))
        }
    }
}
