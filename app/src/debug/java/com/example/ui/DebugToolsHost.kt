package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.game.FrameTimingSnapshot
import com.example.game.GameWorldFrame
import com.example.game.adventure.AdventureSessionController
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Debug-variant implementation of [DebugToolsHost].
 * Keeps all developer dialogs, Training Grounds menu, and isolated save proof strictly
 * inside `src/debug` so release builds carry zero debug UI or fault-injection code.
 */
object DebugToolsHost {
    val isAvailable: Boolean = true

    @Composable
    fun DeveloperToolsOverlay(
        textScaleFactor: Float,
        onLaunchTrainingGrounds: () -> Unit,
        onOpenSaveDiagnostics: () -> Unit,
        onDismiss: () -> Unit
    ) {
        DeveloperToolsDialog(
            textScaleFactor = textScaleFactor,
            onLaunchTrainingGrounds = onLaunchTrainingGrounds,
            onOpenSaveDiagnostics = onOpenSaveDiagnostics,
            onDismiss = onDismiss
        )
    }

    @Composable
    fun TrainingGroundsMenuOverlay(
        frame: GameWorldFrame,
        viewModel: GameViewModel,
        userSettings: UserSettings,
        frameTimingSnapshot: FrameTimingSnapshot,
        visualCache: VisualAssetCache,
        visualCacheStats: VisualCacheStats,
        characterPresentationMode: CharacterPresentationMode,
        hoodAppearance: HoodAppearance,
        onSelectCharacterPresentationMode: (CharacterPresentationMode) -> Unit,
        onSelectHoodAppearance: (HoodAppearance) -> Unit,
        onUpdateCacheStats: (VisualCacheStats) -> Unit,
        onUpdateSfxVolume: (Float) -> Unit,
        onUpdateTextScale: (HudTextScale) -> Unit,
        onUpdateKitingAutoAim: (Boolean) -> Unit,
        onUpdateVibrationEnabled: (Boolean) -> Unit,
        onReturnToTitle: () -> Unit,
        onDismiss: () -> Unit
    ) {
        TrainingGroundsMenuDialog(
            userSettings = userSettings,
            activeTrainingEncounter = frame.activeTrainingEncounter,
            trainingProgression = frame.trainingProgression,
            selectedTrainingCharacterLevel = frame.trainingCharacterLevelPreset,
            selectedTrainingAbilityPreset = frame.trainingAbilityPreset,
            environmentalPracticeIncludeHostile = frame.environmentalPracticeIncludeHostile,
            earthProgression = frame.earthProgression,
            debugProgressionSnapshot = viewModel.debugCharacterProgressionSnapshot(),
            frameTimingSnapshot = frameTimingSnapshot,
            visualCacheStats = visualCacheStats,
            equipmentLoadout = frame.equipmentLoadout,
            equipmentPermission = frame.equipmentPermission,
            debugCharacterPresentationMode = characterPresentationMode,
            debugHoodAppearance = hoodAppearance,
            onSelectTrainingEncounter = viewModel::selectTrainingEncounter,
            onToggleEnvironmentalPracticeHostile = viewModel::setEnvironmentalPracticeIncludeHostile,
            onSelectTrainingCharacterLevel = viewModel::selectTrainingCharacterLevel,
            onSelectTrainingAbilityPreset = viewModel::selectTrainingAbilityPreset,
            onAdvanceEarthProgressionToPeon = viewModel::advanceEarthProgressionToPeon,
            onSpawnEarthProgressionPracticeTarget = viewModel::spawnEarthProgressionPracticeTarget,
            onSetEarthMaceOwned = viewModel::setSyntheticEarthMaceOwned,
            onEquipEarthMace = viewModel::equipEarthMace,
            onUnequipWeapon = viewModel::unequipWeapon,
            onSelectDebugCharacterPresentationMode = onSelectCharacterPresentationMode,
            onSelectDebugHoodAppearance = onSelectHoodAppearance,
            onSetFrameTimingEnabled = { enabled ->
                viewModel.setFrameTimingDiagnosticsEnabled(enabled)
                onUpdateCacheStats(visualCache.stats())
            },
            onResetFrameTiming = {
                viewModel.resetFrameTimingDiagnostics()
                visualCache.resetStats()
                onUpdateCacheStats(visualCache.stats())
            },
            onUpdateSfxVolume = onUpdateSfxVolume,
            onUpdateTextScale = onUpdateTextScale,
            onUpdateKitingAutoAim = onUpdateKitingAutoAim,
            onUpdateVibrationEnabled = onUpdateVibrationEnabled,
            onReturnToTitle = onReturnToTitle,
            onDismiss = onDismiss
        )
    }

    @Composable
    fun RememberDebugProofHost(
        visible: Boolean,
        isForegrounded: Boolean,
        textScaleFactor: Float,
        onClose: () -> Unit
    ) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val holder = remember(context) { DebugAdventureProofHolder.openShared(context) }
        val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
        val controller = remember(holder) {
            AdventureSessionController(
                repository = holder.repository,
                scope = scope,
                roomLabelResolver = { id -> holder.roomLabels[id] ?: id },
                isDebugIsolatedProof = true
            )
        }

        DisposableEffect(lifecycleOwner, controller) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> controller.onAppForegrounded()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> controller.onAppSuspended()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                scope.cancel()
            }
        }

        if (visible) {
            DebugAdventureProofOverlay(
                controller = controller,
                failWritesFlag = holder.failWritesFlag,
                roomLabelResolver = { id -> holder.roomLabels[id] ?: id },
                textScaleFactor = textScaleFactor,
                onClose = onClose
            )
        }
    }
}

@Composable
internal fun DeveloperToolsDialog(
    textScaleFactor: Float,
    onLaunchTrainingGrounds: () -> Unit,
    onOpenSaveDiagnostics: () -> Unit,
    onDismiss: () -> Unit
) {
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
                OverlayModalHeader(title = "Developer Tools", scale = textScaleFactor, onDismiss = onDismiss)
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
internal fun TrainingGroundsMenuDialog(
    userSettings: UserSettings,
    activeTrainingEncounter: com.example.game.TrainingEncounter,
    trainingProgression: com.example.game.TrainingProgressionSummary?,
    selectedTrainingCharacterLevel: Int,
    selectedTrainingAbilityPreset: com.example.game.combat.TrainingAbilityPreset,
    environmentalPracticeIncludeHostile: Boolean = false,
    earthProgression: com.example.game.EarthProgressionSummary?,
    debugProgressionSnapshot: com.example.game.DebugCharacterProgressionSnapshot?,
    frameTimingSnapshot: FrameTimingSnapshot,
    visualCacheStats: VisualCacheStats,
    equipmentLoadout: com.example.game.equipment.EquipmentLoadout,
    equipmentPermission: com.example.game.equipment.EquipmentChangePermission,
    debugCharacterPresentationMode: CharacterPresentationMode,
    debugHoodAppearance: HoodAppearance,
    onSelectTrainingEncounter: (com.example.game.TrainingEncounter) -> Unit,
    onToggleEnvironmentalPracticeHostile: (Boolean) -> Unit = {},
    onSelectTrainingCharacterLevel: (Int) -> Unit,
    onSelectTrainingAbilityPreset: (com.example.game.combat.TrainingAbilityPreset) -> Unit,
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
                OverlayModalHeader(title = "Training Grounds (Isolated)", scale = scale, onDismiss = onDismiss)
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
                    environmentalPracticeIncludeHostile = environmentalPracticeIncludeHostile,
                    trainingProgression = trainingProgression,
                    earthProgression = earthProgression,
                    equipmentLoadout = equipmentLoadout,
                    equipmentPermission = equipmentPermission,
                    textScaleFactor = scale,
                    onSelectEncounter = onSelectTrainingEncounter,
                    onToggleEnvironmentalPracticeHostile = onToggleEnvironmentalPracticeHostile,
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
