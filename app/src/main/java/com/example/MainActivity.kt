package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.audio.HapticFeedbackManager
import com.example.audio.SoundFxManager
import com.example.data.RoomAdventureRepository
import com.example.data.UserSettingsStore
import com.example.data.VeiledCompassDatabase
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.adventure.SaveIndicatorState
import com.example.ui.AdventurePauseMenuDialog
import com.example.ui.AppLoadState
import com.example.ui.AppScreenMode
import com.example.ui.DebugToolsHost
import com.example.ui.ExplicitResumeOverlay
import com.example.ui.GameHud
import com.example.ui.GameViewModel
import com.example.ui.OverwriteConfirmationDialog
import com.example.ui.SaveFailureRecoveryBanner
import com.example.ui.SaveIndicatorBadge
import com.example.ui.TitleScreen
import com.example.ui.TitleSettingsDialog
import com.example.ui.UnsavedQuitWarningDialog
import com.example.ui.ViewportObstacleStats
import com.example.ui.WorldCanvas
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.rendering.rememberVisualAssetCache
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.VeiledCompassTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VeiledCompassTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    GameSessionScreen(defaultHeroName = "Wanderer")
}

@Composable
private fun GameSessionScreen(defaultHeroName: String) {
    val context = LocalContext.current
    val hapticManager = remember(context) { HapticFeedbackManager(context.applicationContext) }

    val viewModel: GameViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = VeiledCompassDatabase.getInstance(app)
                GameViewModel(
                    adventureRepository = RoomAdventureRepository(db),
                    defaultHeroName = defaultHeroName,
                    settingsStore = UserSettingsStore(app),
                    soundPlayer = SoundFxManager(),
                    hapticPlayer = hapticManager,
                    releaseSoundOnClear = true
                )
            }
        }
    )

    val loadState by viewModel.loadState.collectAsStateWithLifecycle()
    val appScreenMode by viewModel.appScreenMode.collectAsStateWithLifecycle()
    val adventureUiState by viewModel.adventureUiState.collectAsStateWithLifecycle()
    val worldFrame by viewModel.worldFrame.collectAsStateWithLifecycle()
    val activeModal by viewModel.activeModal.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val userSettings by viewModel.userSettings.collectAsStateWithLifecycle()
    val frameTimingSnapshot by viewModel.frameTimingSnapshot.collectAsStateWithLifecycle()
    val worldPreviewPhase by viewModel.worldPreviewPhase.collectAsStateWithLifecycle()
    val previewAdventureUiState by viewModel.previewAdventureUiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showTitleSettings by rememberSaveable { mutableStateOf(false) }
    var showDeveloperTools by remember { mutableStateOf(false) }
    var showDebugAdventureProof by remember { mutableStateOf(false) }
    var isForegrounded by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val initiallyForegrounded = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        isForegrounded = initiallyForegrounded
        viewModel.setGameplayForegrounded(initiallyForegrounded)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isForegrounded = true
                    viewModel.setGameplayForegrounded(true)
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isForegrounded = false
                    viewModel.setGameplayForegrounded(false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setGameplayForegrounded(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var debugCharacterPresentationMode by remember { mutableStateOf(CharacterPresentationMode.GEOMETRIC) }
    var debugHoodAppearance by remember { mutableStateOf(HoodAppearance.HOOD_DOWN) }
    var debugSpriteDisplaySize by remember { mutableStateOf(40f to 60f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        when (val state = loadState) {
            AppLoadState.Loading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        color = BurnishedGold,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Attuning the Veiled Compass...",
                        style = MaterialTheme.typography.titleMedium,
                        color = ParchmentInk
                    )
                }
            }

            is AppLoadState.Error -> {
                Surface(
                    shape = CutCornerShape(12.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.5.dp, CrimsonDanger),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Unable to Load Realm",
                            style = MaterialTheme.typography.headlineSmall,
                            color = CrimsonDanger
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ParchmentInk
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { viewModel.retryBootstrap() },
                            shape = CutCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BurnishedGold,
                                contentColor = ObsidianVoid
                            )
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            AppLoadState.Ready -> {
                when (appScreenMode) {
                    AppScreenMode.TITLE -> {
                        TitleScreen(
                            hasExistingAdventure = adventureUiState.hasExistingAdventure,
                            textScaleFactor = userSettings.textScale.multiplier,
                            onContinue = viewModel::continueAdventure,
                            onNewAdventure = viewModel::startNewAdventure,
                            onOpenSettings = { showTitleSettings = true },
                            onOpenDeveloperTools = if (DebugToolsHost.isAvailable) {
                                { showDeveloperTools = true }
                            } else {
                                null
                            }
                        )

                        if (showTitleSettings) {
                            TitleSettingsDialog(
                                userSettings = userSettings,
                                onUpdateSfxVolume = viewModel::updateSfxVolume,
                                onUpdateTextScale = viewModel::updateTextScale,
                                onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                onDismiss = { showTitleSettings = false }
                            )
                        }

                        if (showDeveloperTools) {
                            DebugToolsHost.DeveloperToolsOverlay(
                                textScaleFactor = userSettings.textScale.multiplier,
                                onLaunchTrainingGrounds = {
                                    showDeveloperTools = false
                                    viewModel.launchStandaloneTrainingGrounds()
                                },
                                onStartOpeningPreview = {
                                    showDeveloperTools = false
                                    DebugToolsHost.buildWorldPreviewLaunchConfig(context)?.let { cfg ->
                                        viewModel.launchWorldPreview(cfg, startInTown = false)
                                    }
                                },
                                onStartTownPreview = {
                                    showDeveloperTools = false
                                    DebugToolsHost.buildWorldPreviewLaunchConfig(context)?.let { cfg ->
                                        viewModel.launchWorldPreview(cfg, startInTown = true)
                                    }
                                },
                                onOpenSaveDiagnostics = {
                                    showDeveloperTools = false
                                    showDebugAdventureProof = true
                                },
                                onDismiss = { showDeveloperTools = false }
                            )
                        }

                        if (adventureUiState.overwriteStep != OverwriteConfirmationStep.NONE) {
                            OverwriteConfirmationDialog(
                                step = adventureUiState.overwriteStep,
                                summary = adventureUiState.overwriteSummary,
                                onAdvanceToFinal = viewModel::advanceAdventureOverwriteStep,
                                onConfirmFinalReplace = viewModel::confirmFinalNewAdventureReplacement,
                                onCancel = viewModel::cancelAdventureOverwrite,
                                textScaleFactor = userSettings.textScale.multiplier
                            )
                        }
                    }

                    AppScreenMode.ADVENTURE -> {
                        val frame = worldFrame
                        if (frame != null) {
                            val visualCache = rememberVisualAssetCache()
                            WorldCanvas(
                                frame = frame,
                                textScaleFactor = userSettings.textScale.multiplier,
                                onTapWorld = viewModel::onWorldTapped,
                                characterPresentationMode = CharacterPresentationMode.GEOMETRIC,
                                hoodAppearance = HoodAppearance.HOOD_DOWN,
                                visualCache = visualCache,
                                resolveZoneById = viewModel::zoneById
                            )
                            val inputAllowed = activeModal == null &&
                                !adventureUiState.isSimulationFrozen &&
                                !adventureUiState.showUnsavedQuitWarning
                            GameHud(
                                frame = frame,
                                textScaleFactor = userSettings.textScale.multiplier,
                                onMoveInput = viewModel::setMoveInput,
                                onSelectElement = viewModel::selectElement,
                                onInteract = viewModel::interactWithNearby,
                                onOpenMenu = viewModel::openMenu,
                                combatLoadout = frame.effectiveLiveCombatLoadout,
                                neutralGesturePreviewEnabled = false,
                                liveElements = frame.effectiveLiveElements,
                                onLiveAbilityActivate = { element, gesture ->
                                    inputAllowed && viewModel.triggerLiveAbility(element, gesture)
                                },
                                inputEnabled = inputAllowed,
                                onContextualInteract = viewModel::interactWithContextual
                            )

                            SaveIndicatorBadge(
                                state = adventureUiState.saveIndicatorState,
                                modifier = Modifier.align(Alignment.TopEnd)
                            )

                            val failMsg = adventureUiState.lastSaveFailureMessage
                            if (adventureUiState.saveIndicatorState == SaveIndicatorState.FAILED && failMsg != null) {
                                SaveFailureRecoveryBanner(
                                    message = failMsg,
                                    onRetry = viewModel::retryAdventureSave,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .statusBarsPadding()
                                        .padding(top = 12.dp, start = 64.dp, end = 64.dp)
                                )
                            }

                            if (activeModal != null) {
                                AdventurePauseMenuDialog(
                                    adventureState = adventureUiState,
                                    userSettings = userSettings,
                                    currentHp = frame.trainingPlayerHp,
                                    maxHp = frame.trainingPlayerMaxHp,
                                    onSaveAdventure = viewModel::saveAdventureManually,
                                    onQuitToTitle = viewModel::requestQuitAdventureToTitle,
                                    onUpdateSfxVolume = viewModel::updateSfxVolume,
                                    onUpdateTextScale = viewModel::updateTextScale,
                                    onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                    onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                    onDismiss = viewModel::dismissModal
                                )
                            }

                            if (adventureUiState.showUnsavedQuitWarning) {
                                UnsavedQuitWarningDialog(
                                    canSaveAndQuit = adventureUiState.canManualSave.allowed,
                                    onSaveAndQuit = viewModel::saveAndQuitAdventureToTitle,
                                    onQuitWithoutSaving = viewModel::confirmQuitAdventureWithoutSaving,
                                    onCancel = viewModel::cancelAdventureQuitWarning,
                                    textScaleFactor = userSettings.textScale.multiplier
                                )
                            }

                            if (adventureUiState.isExplicitResumeRequired) {
                                ExplicitResumeOverlay(
                                    onResume = viewModel::confirmExplicitAdventureResume,
                                    textScaleFactor = userSettings.textScale.multiplier
                                )
                            }
                        }
                    }

                    AppScreenMode.TRAINING -> {
                        if (DebugToolsHost.isAvailable) {
                            val frame = worldFrame
                            if (frame != null) {
                                val visualCache = rememberVisualAssetCache()
                                var debugVisualCacheStats by remember(visualCache) {
                                    mutableStateOf(VisualCacheStats(maxBytes = visualCache.maxBytes))
                                }
                                WorldCanvas(
                                    frame = frame,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    onTapWorld = viewModel::onWorldTapped,
                                    characterPresentationMode = debugCharacterPresentationMode,
                                    hoodAppearance = debugHoodAppearance,
                                    visualCache = visualCache,
                                    resolveZoneById = viewModel::zoneById
                                )
                                GameHud(
                                    frame = frame,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    onMoveInput = viewModel::setMoveInput,
                                    onSelectElement = viewModel::selectElement,
                                    onInteract = viewModel::interactWithNearby,
                                    onOpenMenu = {
                                        viewModel.refreshFrameTimingSnapshot()
                                        debugVisualCacheStats = visualCache.stats()
                                        viewModel.openMenu()
                                    },
                                    combatLoadout = frame.effectiveLiveCombatLoadout,
                                    neutralGesturePreviewEnabled = true,
                                    liveElements = frame.effectiveLiveElements,
                                    onLiveAbilityActivate = { element, gesture ->
                                        viewModel.triggerLiveAbility(element, gesture)
                                    },
                                    inputEnabled = activeModal == null,
                                    onContextualInteract = viewModel::interactWithContextual
                                )

                                if (activeModal != null) {
                                    DebugToolsHost.TrainingGroundsMenuOverlay(
                                        frame = frame,
                                        viewModel = viewModel,
                                        userSettings = userSettings,
                                        frameTimingSnapshot = frameTimingSnapshot,
                                        visualCache = visualCache,
                                        visualCacheStats = debugVisualCacheStats,
                                        characterPresentationMode = debugCharacterPresentationMode,
                                        hoodAppearance = debugHoodAppearance,
                                        onSelectCharacterPresentationMode = { debugCharacterPresentationMode = it },
                                        onSelectHoodAppearance = { debugHoodAppearance = it },
                                        onUpdateCacheStats = { debugVisualCacheStats = it },
                                        onUpdateSfxVolume = viewModel::updateSfxVolume,
                                        onUpdateTextScale = viewModel::updateTextScale,
                                        onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                        onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                        onReturnToTitle = viewModel::returnToTitleFromTraining,
                                        onDismiss = viewModel::dismissModal
                                    )
                                }
                            }
                        }
                    }

                    AppScreenMode.WORLD_PREVIEW -> {
                        if (DebugToolsHost.isAvailable) {
                            val frame = worldFrame
                            if (frame != null) {
                                val visualCache = rememberVisualAssetCache()
                                val viewportStats = remember { ViewportObstacleStats() }
                                var debugVisualCacheStats by remember(visualCache) {
                                    mutableStateOf(VisualCacheStats(maxBytes = visualCache.maxBytes))
                                }
                                WorldCanvas(
                                    frame = frame,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    onTapWorld = viewModel::onWorldTapped,
                                    characterPresentationMode = debugCharacterPresentationMode,
                                    hoodAppearance = debugHoodAppearance,
                                    visualCache = visualCache,
                                    resolveZoneById = viewModel::zoneById,
                                    allowCharacterSpriteOutsideTraining = true,
                                    characterSpriteDisplaySize = debugSpriteDisplaySize,
                                    viewportObstacleStats = viewportStats
                                )
                                val inputAllowed = activeModal == null &&
                                    previewAdventureUiState?.isSimulationFrozen != true
                                GameHud(
                                    frame = frame,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    onMoveInput = viewModel::setMoveInput,
                                    onSelectElement = viewModel::selectElement,
                                    onInteract = viewModel::interactWithNearby,
                                    onOpenMenu = {
                                        viewModel.refreshFrameTimingSnapshot()
                                        debugVisualCacheStats = visualCache.stats()
                                        viewModel.openMenu()
                                    },
                                    combatLoadout = frame.effectiveLiveCombatLoadout,
                                    neutralGesturePreviewEnabled = false,
                                    liveElements = frame.effectiveLiveElements,
                                    onLiveAbilityActivate = { element, gesture ->
                                        inputAllowed && viewModel.triggerLiveAbility(element, gesture)
                                    },
                                    inputEnabled = inputAllowed,
                                    onContextualInteract = viewModel::interactWithContextual
                                )

                                if (activeModal != null) {
                                    DebugToolsHost.WorldPreviewMenuOverlay(
                                        frame = frame,
                                        viewModel = viewModel,
                                        userSettings = userSettings,
                                        frameTimingSnapshot = frameTimingSnapshot,
                                        visualCache = visualCache,
                                        visualCacheStats = debugVisualCacheStats,
                                        viewportObstacleStats = viewportStats,
                                        activePhase = worldPreviewPhase,
                                        characterPresentationMode = debugCharacterPresentationMode,
                                        spriteDisplaySize = debugSpriteDisplaySize,
                                        onSelectPhase = viewModel::setWorldPreviewPhase,
                                        onSelectCharacterPresentationMode = { debugCharacterPresentationMode = it },
                                        onSelectSpriteDisplaySize = { debugSpriteDisplaySize = it },
                                        onUpdateCacheStats = { debugVisualCacheStats = it },
                                        onResetPreview = { viewModel.resetWorldPreview() },
                                        onStartOpeningPreview = {
                                            DebugToolsHost.buildWorldPreviewLaunchConfig(context)?.let { cfg ->
                                                viewModel.launchWorldPreview(cfg, startInTown = false)
                                            }
                                        },
                                        onStartTownPreview = {
                                            DebugToolsHost.buildWorldPreviewLaunchConfig(context)?.let { cfg ->
                                                viewModel.launchWorldPreview(cfg, startInTown = true)
                                            }
                                        },
                                        onUpdateSfxVolume = viewModel::updateSfxVolume,
                                        onUpdateTextScale = viewModel::updateTextScale,
                                        onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                        onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                        onReturnToTitle = viewModel::returnToTitleFromWorldPreview,
                                        onDismiss = viewModel::dismissModal
                                    )
                                }

                                if (previewAdventureUiState?.isExplicitResumeRequired == true) {
                                    ExplicitResumeOverlay(
                                        onResume = viewModel::confirmExplicitWorldPreviewResume,
                                        textScaleFactor = userSettings.textScale.multiplier
                                    )
                                }
                            }
                        }
                    }
                }

                DebugToolsHost.RememberDebugProofHost(
                    visible = showDebugAdventureProof,
                    isForegrounded = isForegrounded,
                    textScaleFactor = userSettings.textScale.multiplier,
                    onClose = { showDebugAdventureProof = false }
                )
            }
        }

        if (statusMessage != null) {
            Surface(
                shape = CutCornerShape(8.dp),
                color = ObsidianSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, BurnishedGold),
                onClick = { viewModel.dismissStatusMessage() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 86.dp, start = 20.dp, end = 20.dp)
            ) {
                Text(
                    text = statusMessage ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ParchmentInk,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}
