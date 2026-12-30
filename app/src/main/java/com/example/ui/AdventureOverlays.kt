package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.billing.BillingUiState
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.game.DebugCharacterProgressionSnapshot
import com.example.game.EarthProgressionSummary
import com.example.game.ElementType
import com.example.game.FrameTimingSnapshot
import com.example.game.OpeningAdventureRoom
import com.example.game.TrainingEncounter
import com.example.game.TrainingProgressionSummary
import com.example.game.adventure.AdventureSessionUiState
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.game.progression.ExperienceCurve
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder

@Composable
fun TitleSettingsDialog(
    userSettings: UserSettings,
    billingState: BillingUiState,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onUpdateVibrationEnabled: (Boolean) -> Unit,
    onLaunchBillingPurchase: (String) -> Unit,
    onRefreshBilling: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scale = userSettings.textScale.multiplier

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.80f))
            .padding(18.dp)
            .testTag("title_settings_dialog"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModalHeader(title = "Settings", scale = scale, onDismiss = onDismiss)
                SettingsControlsContent(
                    userSettings = userSettings,
                    textScaleFactor = scale,
                    onUpdateSfxVolume = onUpdateSfxVolume,
                    onUpdateTextScale = onUpdateTextScale,
                    onUpdateKitingAutoAim = onUpdateKitingAutoAim,
                    onUpdateVibrationEnabled = onUpdateVibrationEnabled
                )
                SupportBillingCard(
                    billingState = billingState,
                    textScaleFactor = scale,
                    onLaunchBillingPurchase = onLaunchBillingPurchase,
                    onRefreshBilling = onRefreshBilling
                )
            }
        }
    }
}

@Composable
fun DeveloperToolsDialog(
    textScaleFactor: Float,
    onLaunchTrainingGrounds: () -> Unit,
    onOpenSaveDiagnostics: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!BuildConfig.DEBUG) return
    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.80f))
            .padding(18.dp)
            .testTag("developer_tools_dialog"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModalHeader(title = "Developer Tools", scale = textScaleFactor, onDismiss = onDismiss)
                Text(
                    text = "Debug-only tools. Completely isolated from production adventures and excluded from release builds.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = (12.5f * textScaleFactor).sp),
                    color = MutedSteel
                )
                Button(
                    onClick = onLaunchTrainingGrounds,
                    shape = CutCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BurnishedGold,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("dev_launch_training_button")
                ) {
                    Text(
                        text = "Launch Training Grounds",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = (14.5f * textScaleFactor).sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                OutlinedButton(
                    onClick = onOpenSaveDiagnostics,
                    shape = CutCornerShape(8.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("dev_open_save_diagnostics_button")
                ) {
                    Text(
                        text = "Isolated Save Diagnostics",
                        color = ParchmentInk,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = (14f * textScaleFactor).sp
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun AdventurePauseMenuDialog(
    adventureState: AdventureSessionUiState,
    userSettings: UserSettings,
    currentHp: Int,
    maxHp: Int,
    onSaveAdventure: () -> Unit,
    onQuitToTitle: () -> Unit,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onUpdateVibrationEnabled: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val scale = userSettings.textScale.multiplier
    var showSettings by remember { mutableStateOf(false) }

    val perm = adventureState.workingPermanentState ?: adventureState.currentRecord?.permanentState
    val roomId = adventureState.workingResumeState?.roomId
        ?: adventureState.currentRecord?.resumeState?.roomId
        ?: OpeningAdventureRoom.ROOM_ID
    val charLevel = perm?.let { ExperienceCurve.levelForXpUnits(it.characterXpUnits) } ?: 0
    val neutralLevel = perm?.elements
        ?.firstOrNull { it.element == ElementType.NEUTRAL && it.acquired }
        ?.let { ExperienceCurve.levelForXpUnits(it.xpUnits) } ?: 1
    val carriedAes = perm?.carriedAes ?: 0L
    val weaponLabel = perm?.equipmentLoadout?.equippedWeapon()?.name ?: "Unarmed"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.80f))
            .padding(18.dp)
            .testTag("adventure_pause_menu"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModalHeader(
                    title = if (showSettings) "Settings" else OpeningAdventureRoom.roomLabel(roomId),
                    scale = scale,
                    onDismiss = onDismiss
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showSettings = false },
                        shape = CutCornerShape(6.dp),
                        border = BorderStroke(1.5.dp, if (!showSettings) BurnishedGold else SlateBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("adventure_tab_overview")
                    ) {
                        Text("Adventure", color = if (!showSettings) BurnishedGold else ParchmentInk)
                    }
                    OutlinedButton(
                        onClick = { showSettings = true },
                        shape = CutCornerShape(6.dp),
                        border = BorderStroke(1.5.dp, if (showSettings) BurnishedGold else SlateBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("adventure_tab_settings")
                    ) {
                        Text("Settings", color = if (showSettings) BurnishedGold else ParchmentInk)
                    }
                }

                if (!showSettings) {
                    Surface(
                        shape = CutCornerShape(8.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            StatLine("Room", roomId, scale)
                            StatLine("Character", "Lv $charLevel", scale)
                            StatLine("Neutral", "Lv $neutralLevel", scale)
                            StatLine("HP", "$currentHp / $maxHp", scale)
                            StatLine("Aes", "$carriedAes", scale)
                            StatLine("Weapon", weaponLabel, scale)
                        }
                    }

                    Button(
                        onClick = onSaveAdventure,
                        enabled = adventureState.canManualSave.allowed,
                        shape = CutCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BurnishedGold,
                            contentColor = ObsidianVoid,
                            disabledContainerColor = SlateBorder.copy(alpha = 0.45f),
                            disabledContentColor = MutedSteel
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("adventure_manual_save_button")
                    ) {
                        Text("Save Adventure", fontWeight = FontWeight.Bold)
                    }
                    if (!adventureState.canManualSave.allowed && !adventureState.canManualSave.reason.isNullOrBlank()) {
                        Text(
                            text = adventureState.canManualSave.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedSteel
                        )
                    }

                    HorizontalDivider(color = SlateBorder)
                    OutlinedButton(
                        onClick = onQuitToTitle,
                        shape = CutCornerShape(8.dp),
                        border = BorderStroke(1.dp, FireRed.copy(alpha = 0.75f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = FireRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("adventure_quit_to_title_button")
                    ) {
                        Text("Quit to Title")
                    }
                } else {
                    SettingsControlsContent(
                        userSettings = userSettings,
                        textScaleFactor = scale,
                        onUpdateSfxVolume = onUpdateSfxVolume,
                        onUpdateTextScale = onUpdateTextScale,
                        onUpdateKitingAutoAim = onUpdateKitingAutoAim,
                        onUpdateVibrationEnabled = onUpdateVibrationEnabled
                    )
                }
            }
        }
    }
}

@Composable
fun TrainingGroundsMenuDialog(
    userSettings: UserSettings,
    activeTrainingEncounter: TrainingEncounter,
    trainingProgression: TrainingProgressionSummary?,
    selectedTrainingCharacterLevel: Int,
    selectedTrainingAbilityPreset: TrainingAbilityPreset,
    earthProgression: EarthProgressionSummary?,
    debugProgressionSnapshot: DebugCharacterProgressionSnapshot?,
    frameTimingSnapshot: FrameTimingSnapshot,
    visualCacheStats: VisualCacheStats,
    equipmentLoadout: EquipmentLoadout,
    equipmentPermission: EquipmentChangePermission,
    debugCharacterPresentationMode: CharacterPresentationMode,
    debugHoodAppearance: HoodAppearance,
    onSelectTrainingEncounter: (TrainingEncounter) -> Unit,
    onSelectTrainingCharacterLevel: (Int) -> Unit,
    onSelectTrainingAbilityPreset: (TrainingAbilityPreset) -> Unit,
    onAdvanceEarthProgressionToPeon: () -> Unit,
    onSpawnEarthProgressionPracticeTarget: () -> Unit,
    onSetEarthMaceOwned: (Boolean) -> Unit,
    onEquipEarthMace: () -> Unit,
    onUnequipWeapon: () -> Unit,
    onSelectDebugCharacterPresentationMode: (CharacterPresentationMode) -> Unit,
    onSelectDebugHoodAppearance: (HoodAppearance) -> Unit,
    onSetFrameTimingEnabled: (Boolean) -> Unit,
    onResetFrameTiming: () -> Unit,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onUpdateVibrationEnabled: (Boolean) -> Unit,
    onReturnToTitle: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!BuildConfig.DEBUG) return
    BackHandler(onBack = onDismiss)
    val scale = userSettings.textScale.multiplier

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.80f))
            .padding(16.dp)
            .testTag("training_menu_dialog"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, EarthGreen),
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModalHeader(title = "Training Grounds (Isolated)", scale = scale, onDismiss = onDismiss)
                Button(
                    onClick = onReturnToTitle,
                    shape = CutCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BurnishedGold,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("training_return_to_title_button")
                ) {
                    Text("Return to Title", fontWeight = FontWeight.Bold)
                }

                TrainingEncounterSelectorCard(
                    selectedEncounter = activeTrainingEncounter,
                    selectedCharacterLevel = selectedTrainingCharacterLevel,
                    selectedAbilityPreset = selectedTrainingAbilityPreset,
                    trainingProgression = trainingProgression,
                    earthProgression = earthProgression,
                    equipmentLoadout = equipmentLoadout,
                    equipmentPermission = equipmentPermission,
                    textScaleFactor = scale,
                    onSelectEncounter = onSelectTrainingEncounter,
                    onSelectCharacterLevel = onSelectTrainingCharacterLevel,
                    onSelectAbilityPreset = onSelectTrainingAbilityPreset,
                    onAdvanceEarthProgressionToPeon = onAdvanceEarthProgressionToPeon,
                    onSpawnEarthProgressionPracticeTarget = onSpawnEarthProgressionPracticeTarget,
                    onSetEarthMaceOwned = onSetEarthMaceOwned,
                    onEquipEarthMace = onEquipEarthMace,
                    onUnequipWeapon = onUnequipWeapon,
                    characterPresentationMode = debugCharacterPresentationMode,
                    hoodAppearance = debugHoodAppearance,
                    onSelectCharacterPresentationMode = onSelectDebugCharacterPresentationMode,
                    onSelectHoodAppearance = onSelectDebugHoodAppearance,
                    scrollable = false,
                    onCancel = onDismiss
                )

                if (debugProgressionSnapshot != null) {
                    DebugProgressionStatsCard(
                        stats = debugProgressionSnapshot,
                        textScaleFactor = scale
                    )
                }

                DebugFrameTimingCard(
                    snapshot = frameTimingSnapshot,
                    visualCacheStats = visualCacheStats,
                    textScaleFactor = scale,
                    onSetEnabled = onSetFrameTimingEnabled,
                    onReset = onResetFrameTiming
                )

                HorizontalDivider(color = SlateBorder)
                SettingsControlsContent(
                    userSettings = userSettings,
                    textScaleFactor = scale,
                    onUpdateSfxVolume = onUpdateSfxVolume,
                    onUpdateTextScale = onUpdateTextScale,
                    onUpdateKitingAutoAim = onUpdateKitingAutoAim,
                    onUpdateVibrationEnabled = onUpdateVibrationEnabled
                )
            }
        }
    }
}

@Composable
private fun ModalHeader(title: String, scale: Float, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = (20f * scale).sp,
                fontWeight = FontWeight.Bold
            ),
            color = BurnishedGold,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Close",
                tint = ParchmentInk
            )
        }
    }
}

@Composable
private fun StatLine(label: String, value: String, scale: Float) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = (12.5f * scale).sp),
            color = MutedSteel
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = (13f * scale).sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = ParchmentInk
        )
    }
}
