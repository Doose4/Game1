package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.DebugCharacterProgressionSnapshot
import com.example.game.FrameTimingSnapshot
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import java.util.Locale

/**
 * Debug-only progression and simulation/cache diagnostics cards isolated in `src/debug`.
 */
@Composable
internal fun DebugProgressionStatsCard(
    stats: DebugCharacterProgressionSnapshot,
    textScaleFactor: Float
) {
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (15f * textScaleFactor).sp)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = (12.5f * textScaleFactor).sp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = (11.5f * textScaleFactor).sp)

    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid,
        border = BorderStroke(1.dp, EarthGreen.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("debug_progression_stats_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "DEV: Character Stats & Progression",
                style = titleStyle,
                color = EarthGreen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stats.sourceLabel,
                style = labelStyle,
                color = MutedSteel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Lv ${stats.characterLevel} · ${stats.characterTotalXpWhole} XP",
                    style = bodyStyle,
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "HP ${stats.currentHp}/${stats.maxHp}",
                    style = bodyStyle,
                    color = ParchmentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Def ${stats.defenseFormatted}",
                    style = labelStyle,
                    color = ParchmentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Close ${stats.closeAttackFormatted}",
                    style = labelStyle,
                    color = ParchmentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Far ${stats.farAttackFormatted}",
                    style = labelStyle,
                    color = ParchmentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = stats.activeElementSummary,
                style = labelStyle,
                color = ParchmentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val rawTraining = stats.rawTrainingSummary
            if (rawTraining != null) {
                Text(
                    text = "Diagnostics · Training: $rawTraining",
                    style = labelStyle,
                    color = MutedSteel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("debug_raw_training_line")
                )
            }
        }
    }
}

@Composable
internal fun DebugFrameTimingCard(
    snapshot: FrameTimingSnapshot,
    visualCacheStats: VisualCacheStats = VisualCacheStats(),
    textScaleFactor: Float,
    onSetEnabled: (Boolean) -> Unit,
    onReset: () -> Unit
) {
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (15f * textScaleFactor).sp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScaleFactor).sp)
    val simHzStr = String.format(Locale.US, "%.1f", snapshot.simUpdatesPerSec)
    val avgIntStr = String.format(Locale.US, "%.1f", snapshot.avgIntervalMs)
    val worstIntStr = String.format(Locale.US, "%.1f", snapshot.worstIntervalMs)
    val avgWorkStr = String.format(Locale.US, "%.2f", snapshot.avgWorkMs)
    val worstWorkStr = String.format(Locale.US, "%.2f", snapshot.worstFrameMs)
    val lastWorkStr = String.format(Locale.US, "%.2f", snapshot.lastFrameMs)
    val realSecStr = String.format(Locale.US, "%.2f", snapshot.realActiveElapsedSec)
    val simSecStr = String.format(Locale.US, "%.2f", snapshot.simulatedElapsedSec)
    val ratioStr = String.format(Locale.US, "%.2f", snapshot.simTimeRatio)
    val thresholdStr = String.format(Locale.US, "%.0f", snapshot.slowFrameThresholdMs)
    val avgDecStr = String.format(Locale.US, "%.2f", visualCacheStats.avgDecodeMs)
    val worstDecStr = String.format(Locale.US, "%.2f", visualCacheStats.worstDecodeMs)
    val lastDecStr = String.format(Locale.US, "%.2f", visualCacheStats.lastDecodeMs)
    val cacheKb = visualCacheStats.sizeBytes / 1024
    val maxMb = (visualCacheStats.maxBytes / (1024 * 1024)).coerceAtLeast(1)

    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid,
        border = BorderStroke(1.dp, SlateBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("debug_frame_timing_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "DEV: Simulation Timing",
                        style = titleStyle,
                        color = BurnishedGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Not rendered FPS · excludes pauses/background · slow>=${thresholdStr}ms.",
                        style = labelStyle,
                        color = MutedSteel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = snapshot.isEnabled,
                    onCheckedChange = onSetEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = BurnishedGold,
                        uncheckedThumbColor = MutedSteel,
                        uncheckedTrackColor = ObsidianElevated,
                        uncheckedBorderColor = SlateBorder
                    ),
                    modifier = Modifier.testTag("frame_timing_switch")
                )
            }
            Text(
                text = "Sim $simHzStr Hz · Updates ${snapshot.frameCount} · Slow ${snapshot.slowFrameCount}",
                style = labelStyle,
                color = ParchmentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("sim_timing_summary_line")
            )
            Text(
                text = "Interval avg ${avgIntStr}ms · worst ${worstIntStr}ms · >50ms ${snapshot.intervalsOver50msCount}",
                style = labelStyle,
                color = if (snapshot.intervalsOver50msCount > 0L) FireRed else MutedSteel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("sim_interval_line")
            )
            Text(
                text = "Tick+Snap avg ${avgWorkStr}ms · worst ${worstWorkStr}ms · last ${lastWorkStr}ms",
                style = labelStyle,
                color = if (snapshot.slowFrameCount > 0L) FireRed else MutedSteel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("sim_work_line")
            )
            Text(
                text = "Active ${realSecStr}s · Sim ${simSecStr}s (${ratioStr}x)",
                style = labelStyle,
                color = if (snapshot.realActiveElapsedSec > 0.5f && snapshot.simTimeRatio < 0.90f) FireRed else ParchmentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("sim_ratio_line")
            )
            HorizontalDivider(color = SlateBorder.copy(alpha = 0.6f))
            Text(
                text = "Assets hit ${visualCacheStats.hits} · miss ${visualCacheStats.misses} · dec ${visualCacheStats.decodeCount} · dedup ${visualCacheStats.dedupedWaitCount} · fail ${visualCacheStats.failureCount}",
                style = labelStyle,
                color = ParchmentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("asset_cache_counts_line")
            )
            Text(
                text = "Decode avg ${avgDecStr}ms · worst ${worstDecStr}ms · last ${lastDecStr}ms · ${cacheKb}KB/${maxMb}MB (${visualCacheStats.entryCount})",
                style = labelStyle,
                color = MutedSteel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("asset_cache_decode_line")
            )
            OutlinedButton(
                onClick = onReset,
                shape = CutCornerShape(6.dp),
                border = BorderStroke(1.dp, SlateBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ParchmentInk),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("frame_timing_reset_button")
            ) {
                Text("Reset Timing & Cache Counters", style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
