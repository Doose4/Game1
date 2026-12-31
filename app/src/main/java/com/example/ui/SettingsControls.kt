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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import kotlin.math.roundToInt

/**
 * Shared accessibility, audio, aiming, and haptic settings controls reused by
 * Title Settings, Adventure Pause Menu, and debug Training Grounds.
 */
@Composable
internal fun SettingsControlsContent(
    userSettings: UserSettings,
    textScaleFactor: Float,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onUpdateVibrationEnabled: (Boolean) -> Unit
) {
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (16f * textScaleFactor).sp)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = (13.5f * textScaleFactor).sp)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * textScaleFactor).sp)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = CutCornerShape(8.dp),
            color = ObsidianVoid,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sound Effects Volume", style = titleStyle, color = ParchmentInk)
                    Text(
                        text = "${(userSettings.sfxVolume * 100f).roundToInt()}%",
                        style = labelStyle,
                        color = BurnishedGold
                    )
                }
                Slider(
                    value = userSettings.sfxVolume,
                    onValueChange = onUpdateSfxVolume,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = BurnishedGold,
                        activeTrackColor = BurnishedGold,
                        inactiveTrackColor = SlateBorder
                    ),
                    modifier = Modifier.testTag("sfx_volume_slider")
                )
            }
        }

        Surface(
            shape = CutCornerShape(8.dp),
            color = ObsidianVoid,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("HUD & Dialogue Text Size", style = titleStyle, color = ParchmentInk)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HudTextScale.entries.forEach { option ->
                        val selected = option == userSettings.textScale
                        OutlinedButton(
                            onClick = { onUpdateTextScale(option) },
                            shape = CutCornerShape(6.dp),
                            border = BorderStroke(1.5.dp, if (selected) BurnishedGold else SlateBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) BurnishedGold.copy(alpha = 0.2f) else Color.Transparent,
                                contentColor = if (selected) BurnishedGold else ParchmentInk
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("text_scale_${option.name.lowercase()}")
                        ) {
                            Text(option.label, style = labelStyle)
                        }
                    }
                }
            }
        }

        Surface(
            shape = CutCornerShape(8.dp),
            color = ObsidianVoid,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text("Auto-Aim While Moving", style = titleStyle, color = ParchmentInk)
                    Text(
                        text = "Target the nearest foe in range even when backing away. Turn off to aim strictly where you move.",
                        style = bodyStyle,
                        color = MutedSteel
                    )
                }
                Switch(
                    checked = userSettings.kitingAutoAim,
                    onCheckedChange = onUpdateKitingAutoAim,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = BurnishedGold,
                        uncheckedThumbColor = MutedSteel,
                        uncheckedTrackColor = ObsidianElevated,
                        uncheckedBorderColor = SlateBorder
                    ),
                    modifier = Modifier.testTag("kiting_auto_aim_switch")
                )
            }
        }

        Surface(
            shape = CutCornerShape(8.dp),
            color = ObsidianVoid,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Vibration Feedback",
                        style = titleStyle,
                        color = ParchmentInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Haptic pulse when taking HP damage or when an encounter door locks. Follows device haptic settings.",
                        style = bodyStyle,
                        color = MutedSteel
                    )
                }
                Switch(
                    checked = userSettings.vibrationEnabled,
                    onCheckedChange = onUpdateVibrationEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = BurnishedGold,
                        uncheckedThumbColor = MutedSteel,
                        uncheckedTrackColor = ObsidianElevated,
                        uncheckedBorderColor = SlateBorder
                    ),
                    modifier = Modifier.testTag("vibration_switch")
                )
            }
        }
    }
}
