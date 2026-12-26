package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.WaterBlue

internal val VERTICAL_BAR_WIDTH = 24.dp
internal val VERTICAL_BAR_XP_STRIP_WIDTH = 8.dp
internal val VERTICAL_BAR_TEMP_HP_RIGHT_PEEK_WIDTH = 4.dp
internal val VERTICAL_BAR_TRACK_COLOR = Color(0xFF2B313F).copy(alpha = 0.72f)
private val TEMP_HP_GRAY = Color(0xFFB4BAC6)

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
 * - Non-touch-intercepting by design (no pointerInput or clickable modifiers).
 */
@Composable
fun VerticalStatusBar(
    currentHp: Int,
    maxHp: Int,
    modifier: Modifier = Modifier,
    xpFraction: Float = 0f,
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
            if (clampedXpFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(xpWidth)
                        .fillMaxHeight(clampedXpFraction)
                        .background(WaterBlue)
                        .testTag("vertical_status_bar_xp_fill")
                )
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
