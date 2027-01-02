package com.example.ui

import androidx.compose.runtime.Composable
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.game.FrameTimingSnapshot
import com.example.game.GameWorldFrame
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualCacheStats

/**
 * Release no-op implementation of [DebugToolsHost].
 * Release builds contain zero debug overlay, proof DB, or training menu UI code.
 */
object DebugToolsHost {
    val isAvailable: Boolean = false

    @Composable
    fun DeveloperToolsOverlay(
        textScaleFactor: Float,
        onLaunchTrainingGrounds: () -> Unit,
        onStartOpeningPreview: () -> Unit,
        onStartTownPreview: () -> Unit,
        onOpenSaveDiagnostics: () -> Unit,
        onDismiss: () -> Unit
    ) = Unit

    fun buildWorldPreviewLaunchConfig(context: android.content.Context): WorldPreviewLaunchConfig? = null

    @Composable
    fun WorldPreviewMenuOverlay(
        frame: GameWorldFrame,
        viewModel: GameViewModel,
        userSettings: UserSettings,
        frameTimingSnapshot: FrameTimingSnapshot,
        visualCache: VisualAssetCache,
        visualCacheStats: VisualCacheStats,
        viewportObstacleStats: ViewportObstacleStats,
        activePhase: String,
        characterPresentationMode: CharacterPresentationMode,
        spriteDisplaySize: Pair<Float, Float>,
        onSelectPhase: (String) -> Unit,
        onSelectCharacterPresentationMode: (CharacterPresentationMode) -> Unit,
        onSelectSpriteDisplaySize: (Pair<Float, Float>) -> Unit,
        onUpdateCacheStats: (VisualCacheStats) -> Unit,
        onResetPreview: () -> Unit,
        onStartOpeningPreview: () -> Unit,
        onStartTownPreview: () -> Unit,
        onUpdateSfxVolume: (Float) -> Unit,
        onUpdateTextScale: (HudTextScale) -> Unit,
        onUpdateKitingAutoAim: (Boolean) -> Unit,
        onUpdateVibrationEnabled: (Boolean) -> Unit,
        onReturnToTitle: () -> Unit,
        onDismiss: () -> Unit
    ) = Unit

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
    ) = Unit

    @Composable
    fun RememberDebugProofHost(
        visible: Boolean,
        isForegrounded: Boolean,
        textScaleFactor: Float,
        onClose: () -> Unit
    ) = Unit
}
