package com.example.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.WaterBlue

internal val VERTICAL_BAR_WIDTH = 24.dp
internal val VERTICAL_BAR_XP_STRIP_WIDTH = 8.dp
internal val VERTICAL_BAR_TEMP_HP_RIGHT_PEEK_WIDTH = 4.dp
internal val VERTICAL_BAR_TRACK_COLOR = Color(0xFF2B313F).copy(alpha = 0.72f)
private val TEMP_HP_GRAY = Color(0xFFB4BAC6)

private const val XP_LEVEL_UP_ANIM_DURATION_MS = 760
private const val XP_GLOW_END_PROGRESS = 0.42f
private const val XP_CARRYOVER_START_PROGRESS = 0.48f

// Pre-allocated particle vectors (dx, dy, radiusDp) to keep level-up burst allocation-free.
private val GOLD_BURST_DX = floatArrayOf(1.1f, 0.85f, 1.35f, 0.6f, 1.25f, 0.9f, 1.45f, 0.7f, 1.0f, 0.45f)
private val GOLD_BURST_DY = floatArrayOf(-1.2f, -0.7f, -0.25f, -1.45f, 0.3f, 0.75f, 0.1f, -0.95f, 0.5f, 1.05f)
private val GOLD_BURST_RADII = floatArrayOf(2.6f, 2.0f, 2.4f, 1.8f, 2.2f, 2.0f, 2.5f, 1.7f, 2.1f, 1.9f)

/**
 * Resolves opacity for the minimalist vertical status bar:
 * - Full opacity (1f) during combat, injury, or active training.
 * - Reduced opacity (0.38f) when exploring at full health outside safe zones.
 * - Hidden (0f) when safe and fully healed outside active encounters.
 */
fun resolveVerticalStatusBarAlpha(
    currentHp: Int,
    maxHp: Int,
    isInCombat: Boolean,
    isActiveTraining: Boolean,
    isSafeZone: Boolean
): Float {
    val injured = currentHp < maxHp.coerceAtLeast(1)
    return when {
        injured || isInCombat || isActiveTraining -> 1f
        isSafeZone -> 0f
        else -> 0.38f
    }
}

/**
 * Minimalist borderless left-edge vertical status bar.
 *
 * Geometry:
 * - Total width: 24.dp (no border, visible translucent charcoal track)
 * - Actual HP: crimson fill rising from bottom across full width
 * - Character XP: blue fill overlaying leftmost 8.dp (1/3 ratio) from bottom upward
 * - Optional temporary HP: gray overlay rising from bottom while preserving the leftmost 8.dp XP
 *   strip and a narrow 4.dp right-edge sliver of underlying actual HP.
 * - On [xpLevelUpEventId] increment: fills XP strip to max with gold glow, emits a brief
 *   lightweight gold particle burst, then resets and fills carried-over [xpFraction].
 * - Non-touch-intercepting by design (no pointerInput or clickable modifiers).
 */
@Composable
fun VerticalStatusBar(
    currentHp: Int,
    maxHp: Int,
    modifier: Modifier = Modifier,
    xpFraction: Float = 0f,
    xpLevelUpEventId: Long = 0L,
    tempHp: Int = 0,
    showNumericHp: Boolean = false,
    alpha: Float = 1f,
    textScaleFactor: Float = 1f
) {
    if (alpha <= 0f) return

    val safeMaxHp = maxHp.coerceAtLeast(1)
    val clampedHp = currentHp.coerceIn(0, safeMaxHp)
    val hpFraction = (clampedHp.toFloat() / safeMaxHp.toFloat()).coerceIn(0f, 1f)
    val clampedXpFraction = xpFraction.coerceIn(0f, 1f)
    val tempFraction = (tempHp.coerceAtLeast(0).toFloat() / safeMaxHp.toFloat()).coerceIn(0f, 1f)
    val xpWidth = VERTICAL_BAR_XP_STRIP_WIDTH
    val tempOverlayWidth =
        (VERTICAL_BAR_WIDTH - xpWidth - VERTICAL_BAR_TEMP_HP_RIGHT_PEEK_WIDTH).coerceAtLeast(0.dp)

    val burstProgress = remember { Animatable(0f) }
    var lastSeenEventId by remember { mutableLongStateOf(xpLevelUpEventId) }

    LaunchedEffect(xpLevelUpEventId) {
        if (xpLevelUpEventId > 0L && xpLevelUpEventId > lastSeenEventId) {
            lastSeenEventId = xpLevelUpEventId
            burstProgress.snapTo(0.001f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = XP_LEVEL_UP_ANIM_DURATION_MS, easing = LinearEasing)
            )
            burstProgress.snapTo(0f)
        } else {
            lastSeenEventId = xpLevelUpEventId
        }
    }

    val anim = burstProgress.value
    val isLevelUpAnimating = anim > 0f && anim < 1f
    val displayedXpFraction = when {
        !isLevelUpAnimating -> clampedXpFraction
        anim <= XP_GLOW_END_PROGRESS -> 1f
        anim < XP_CARRYOVER_START_PROGRESS -> 0f
        else -> {
            val t = ((anim - XP_CARRYOVER_START_PROGRESS) / (1f - XP_CARRYOVER_START_PROGRESS))
                .coerceIn(0f, 1f)
            clampedXpFraction * t
        }
    }
    val goldGlowAlpha = if (isLevelUpAnimating && anim <= XP_GLOW_END_PROGRESS) {
        val norm = anim / XP_GLOW_END_PROGRESS
        (if (norm < 0.35f) norm / 0.35f else (1f - norm) / 0.65f).coerceIn(0f, 1f) * 0.85f
    } else {
        0f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .alpha(alpha)
            .testTag("vertical_status_bar")
            .semantics {
                contentDescription = "Health $clampedHp of $safeMaxHp"
            }
    ) {
        Box(
            modifier = Modifier
                .width(VERTICAL_BAR_WIDTH)
                .weight(1f)
                .background(VERTICAL_BAR_TRACK_COLOR)
                .testTag("vertical_status_bar_track")
        ) {
            // Actual HP fill: crimson rising from bottom across full 24.dp width.
            if (hpFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .fillMaxHeight(hpFraction)
                        .background(CrimsonDanger)
                        .testTag("vertical_status_bar_hp_fill")
                )
            }

            // Optional temporary HP overlay: gray rising from bottom between XP strip and narrow HP peek.
            if (tempFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = xpWidth)
                        .width(tempOverlayWidth)
                        .fillMaxHeight(tempFraction)
                        .background(TEMP_HP_GRAY)
                        .testTag("vertical_status_bar_temp_hp_fill")
                )
            }

            // Character XP overlay: blue rising from bottom along the leftmost 8.dp (1/3 ratio, no gap).
            if (displayedXpFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(xpWidth)
                        .fillMaxHeight(displayedXpFraction)
                        .background(WaterBlue)
                        .testTag("vertical_status_bar_xp_fill")
                )
            }

            // Brief gold glow along the XP strip during level-up peak fill.
            if (goldGlowAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(xpWidth)
                        .fillMaxHeight()
                        .background(BurnishedGold.copy(alpha = goldGlowAlpha))
                        .testTag("vertical_status_bar_xp_glow")
                )
            }

            // Lightweight allocation-free gold particle burst originating near top of XP strip.
            if (isLevelUpAnimating) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val originX = xpWidth.toPx() * 0.5f
                    val originY = size.height * 0.08f
                    val spreadPx = 28.dp.toPx()
                    val particleAlpha = (1f - anim).coerceIn(0f, 1f) * 0.92f
                    val travel = anim
                    for (i in GOLD_BURST_DX.indices) {
                        val px = originX + GOLD_BURST_DX[i] * spreadPx * travel
                        val py = originY + GOLD_BURST_DY[i] * spreadPx * travel
                        drawCircle(
                            color = BurnishedGold.copy(alpha = particleAlpha),
                            radius = GOLD_BURST_RADII[i].dp.toPx() * (1f - 0.4f * travel),
                            center = Offset(px, py)
                        )
                    }
                }
            }
        }

        if (showNumericHp) {
            Text(
                text = "$clampedHp/$safeMaxHp",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = (9f * textScaleFactor).sp
                ),
                color = ParchmentInk,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .testTag("vertical_status_bar_numeric_hp")
            )
        }
    }
}
