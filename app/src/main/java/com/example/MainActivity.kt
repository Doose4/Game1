package com.example

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.billing.PlayBillingManager
import com.example.data.AndroidDialogueCatalogLoader
import com.example.data.AndroidEnemyCatalogLoader
import com.example.data.AndroidSpellCatalogLoader
import com.example.data.AndroidZoneCatalogLoader
import com.example.data.RoomCampaignRepository
import com.example.data.UserSettingsStore
import com.example.data.VeiledCompassDatabase
import com.example.game.ElementType
import com.example.game.adventure.AdventureSessionController
import com.example.ui.CampaignLoadState
import com.example.ui.DebugAdventureProofHolder
import com.example.ui.DebugAdventureProofOverlay
import com.example.ui.GameHud
import com.example.ui.GameModalOverlay
import com.example.ui.GameViewModel
import com.example.ui.TitleScreen
import com.example.ui.WorldCanvas
import com.example.ui.defaultCombatPadPreset
import com.example.ui.isDebugTrainingRoomEnabled
import com.example.ui.resolveActiveCombatPadPreset
import com.example.ui.resolveSelectedElementForLoadout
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
    val soundFxManager = remember { SoundFxManager() }
    val hapticManager = remember(context) { HapticFeedbackManager(context.applicationContext) }

    DisposableEffect(soundFxManager) {
        onDispose { soundFxManager.release() }
    }

    val viewModel: GameViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                AndroidSpellCatalogLoader.initialize(app)
                AndroidEnemyCatalogLoader.initialize(app)
                AndroidZoneCatalogLoader.initialize(app)
                AndroidDialogueCatalogLoader.initialize(app)
                val db = VeiledCompassDatabase.getInstance(app)
                GameViewModel(
                    repository = RoomCampaignRepository(db.campaignDao()),
                    defaultHeroName = defaultHeroName,
                    settingsStore = UserSettingsStore(app),
                    soundPlayer = soundFxManager,
                    hapticPlayer = hapticManager,
                    adventureRepository = com.example.data.RoomAdventureRepository(db)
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
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val proofScope = rememberCoroutineScope()
    val appContext = context.applicationContext
    val debugProofHolder = remember(appContext) {
        if (BuildConfig.DEBUG) DebugAdventureProofHolder.openShared(appContext) else null
    }
    val debugProofController = remember(debugProofHolder) {
        debugProofHolder?.let { holder ->
            AdventureSessionController(
                repository = holder.repository,
                scope = proofScope,
                roomLabelResolver = { id -> holder.roomLabels[id] ?: id },
                isDebugIsolatedProof = true
            )
        }
    }
    var showTitleSettings by rememberSaveable { mutableStateOf(false) }
    var showDeveloperTools by remember { mutableStateOf(false) }
    var showDebugAdventureProof by remember { mutableStateOf(false) }
    LaunchedEffect(debugProofController, showDebugAdventureProof) {
        if (BuildConfig.DEBUG && showDebugAdventureProof) {
            debugProofController?.loadOrRefresh()
        }
    }
    val billingManager = remember(context) {
        PlayBillingManager(
            context = context.applicationContext,
            initialSupporterPassOwned = userSettings.supporterPassOwned,
            initialTipsCount = userSettings.tipsCount,
            onEntitlementUpdated = { passOwned, tipIncrement, notice ->
                viewModel.recordBillingEntitlement(
                    supporterPassOwned = passOwned,
                    tipIncrement = tipIncrement,
                    statusNotice = notice
                )
            }
        )
    }
    val billingState by billingManager.state.collectAsStateWithLifecycle()

    DisposableEffect(billingManager, lifecycleOwner, debugProofController) {
        billingManager.start()
        viewModel.setGameplayForegrounded(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.setGameplayForegrounded(true)
                    debugProofController?.onAppForegrounded()
                    billingManager.refreshCatalogAndPurchases()
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    viewModel.setGameplayForegrounded(false)
                    debugProofController?.onAppSuspended()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setGameplayForegrounded(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
            billingManager.release()
        }
    }

    var debugCharacterPresentationMode by remember { mutableStateOf(CharacterPresentationMode.GEOMETRIC) }
    var debugHoodAppearance by remember { mutableStateOf(HoodAppearance.HOOD_DOWN) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        when (val state = loadState) {
            CampaignLoadState.Loading -> {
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

            is CampaignLoadState.Error -> {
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

            is CampaignLoadState.Ready -> {
                when (appScreenMode) {
                    com.example.ui.AppScreenMode.TITLE -> {
                        TitleScreen(
                            hasExistingAdventure = adventureUiState.hasExistingAdventure,
                            textScaleFactor = userSettings.textScale.multiplier,
                            onContinue = viewModel::continueAdventure,
                            onNewAdventure = viewModel::startNewAdventure,
                            onOpenSettings = { showTitleSettings = true },
                            onOpenDeveloperTools = if (BuildConfig.DEBUG) {
                                { showDeveloperTools = true }
                            } else {
                                null
                            }
                        )

                        if (showTitleSettings) {
                            com.example.ui.TitleSettingsDialog(
                                userSettings = userSettings,
                                billingState = billingState,
                                onUpdateSfxVolume = viewModel::updateSfxVolume,
                                onUpdateTextScale = viewModel::updateTextScale,
                                onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                onLaunchBillingPurchase = { productId ->
                                    activity?.let { billingManager.launchPurchase(it, productId) }
                                },
                                onRefreshBilling = billingManager::refreshCatalogAndPurchases,
                                onDismiss = { showTitleSettings = false }
                            )
                        }

                        if (BuildConfig.DEBUG && showDeveloperTools) {
                            com.example.ui.DeveloperToolsDialog(
                                textScaleFactor = userSettings.textScale.multiplier,
                                onLaunchTrainingGrounds = {
                                    showDeveloperTools = false
                                    viewModel.launchStandaloneTrainingGrounds()
                                },
                                onOpenSaveDiagnostics = {
                                    showDeveloperTools = false
                                    showDebugAdventureProof = true
                                },
                                onDismiss = { showDeveloperTools = false }
                            )
                        }

                        if (adventureUiState.overwriteStep != com.example.game.adventure.OverwriteConfirmationStep.NONE) {
                            com.example.ui.OverwriteConfirmationDialog(
                                step = adventureUiState.overwriteStep,
                                summary = adventureUiState.overwriteSummary,
                                onAdvanceToFinal = viewModel::advanceAdventureOverwriteStep,
                                onConfirmFinalReplace = viewModel::confirmFinalNewAdventureReplacement,
                                onCancel = viewModel::cancelAdventureOverwrite,
                                textScaleFactor = userSettings.textScale.multiplier
                            )
                        }
                    }

                    com.example.ui.AppScreenMode.ADVENTURE -> {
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
                                save = state.save,
                                textScaleFactor = userSettings.textScale.multiplier,
                                onMoveInput = viewModel::setMoveInput,
                                onSelectElement = viewModel::selectElement,
                                onCastSpell = viewModel::castSpell,
                                onInteract = viewModel::interactWithNearby,
                                onOpenMenu = viewModel::openMenu,
                                combatLoadout = frame.effectiveLiveCombatLoadout,
                                neutralGesturePreviewEnabled = false,
                                liveElements = frame.effectiveLiveElements,
                                onLiveAbilityActivate = { element, gesture ->
                                    inputAllowed && viewModel.triggerLiveAbility(element, gesture)
                                },
                                inputEnabled = inputAllowed
                            )

                            com.example.ui.SaveIndicatorBadge(
                                state = adventureUiState.saveIndicatorState,
                                modifier = Modifier.align(Alignment.TopEnd)
                            )

                            val failMsg = adventureUiState.lastSaveFailureMessage
                            if (adventureUiState.saveIndicatorState == com.example.game.adventure.SaveIndicatorState.FAILED && failMsg != null) {
                                com.example.ui.SaveFailureRecoveryBanner(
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
                                com.example.ui.AdventurePauseMenuDialog(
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
                                com.example.ui.UnsavedQuitWarningDialog(
                                    canSaveAndQuit = adventureUiState.canManualSave.allowed,
                                    onSaveAndQuit = viewModel::saveAndQuitAdventureToTitle,
                                    onQuitWithoutSaving = viewModel::confirmQuitAdventureWithoutSaving,
                                    onCancel = viewModel::cancelAdventureQuitWarning,
                                    textScaleFactor = userSettings.textScale.multiplier
                                )
                            }

                            if (adventureUiState.isExplicitResumeRequired) {
                                com.example.ui.ExplicitResumeOverlay(
                                    onResume = viewModel::confirmExplicitAdventureResume,
                                    textScaleFactor = userSettings.textScale.multiplier
                                )
                            }
                        }
                    }

                    com.example.ui.AppScreenMode.TRAINING -> {
                        if (BuildConfig.DEBUG) {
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
                                    save = state.save,
                                    textScaleFactor = userSettings.textScale.multiplier,
                                    onMoveInput = viewModel::setMoveInput,
                                    onSelectElement = viewModel::selectElement,
                                    onCastSpell = viewModel::castSpell,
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
                                    inputEnabled = activeModal == null
                                )

                                if (activeModal != null) {
                                    com.example.ui.TrainingGroundsMenuDialog(
                                        userSettings = userSettings,
                                        activeTrainingEncounter = frame.activeTrainingEncounter,
                                        trainingProgression = frame.trainingProgression,
                                        selectedTrainingCharacterLevel = frame.trainingCharacterLevelPreset,
                                        selectedTrainingAbilityPreset = frame.trainingAbilityPreset,
                                        earthProgression = frame.earthProgression,
                                        debugProgressionSnapshot = viewModel.debugCharacterProgressionSnapshot(),
                                        frameTimingSnapshot = frameTimingSnapshot,
                                        visualCacheStats = debugVisualCacheStats,
                                        equipmentLoadout = frame.equipmentLoadout,
                                        equipmentPermission = frame.equipmentPermission,
                                        debugCharacterPresentationMode = debugCharacterPresentationMode,
                                        debugHoodAppearance = debugHoodAppearance,
                                        onSelectTrainingEncounter = viewModel::selectTrainingEncounter,
                                        onSelectTrainingCharacterLevel = viewModel::selectTrainingCharacterLevel,
                                        onSelectTrainingAbilityPreset = viewModel::selectTrainingAbilityPreset,
                                        onAdvanceEarthProgressionToPeon = viewModel::advanceEarthProgressionToPeon,
                                        onSpawnEarthProgressionPracticeTarget = viewModel::spawnEarthProgressionPracticeTarget,
                                        onSetEarthMaceOwned = viewModel::setSyntheticEarthMaceOwned,
                                        onEquipEarthMace = viewModel::equipEarthMace,
                                        onUnequipWeapon = viewModel::unequipWeapon,
                                        onSelectDebugCharacterPresentationMode = { mode ->
                                            debugCharacterPresentationMode = mode
                                        },
                                        onSelectDebugHoodAppearance = { hood ->
                                            debugHoodAppearance = hood
                                        },
                                        onSetFrameTimingEnabled = { enabled ->
                                            viewModel.setFrameTimingDiagnosticsEnabled(enabled)
                                            debugVisualCacheStats = visualCache.stats()
                                        },
                                        onResetFrameTiming = {
                                            viewModel.resetFrameTimingDiagnostics()
                                            visualCache.resetStats()
                                            debugVisualCacheStats = visualCache.stats()
                                        },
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
                }

                if (BuildConfig.DEBUG && showDebugAdventureProof && debugProofController != null && debugProofHolder != null) {
                    DebugAdventureProofOverlay(
                        controller = debugProofController,
                        failWritesFlag = debugProofHolder.failWritesFlag,
                        roomLabelResolver = { id -> debugProofHolder.roomLabels[id] ?: id },
                        textScaleFactor = userSettings.textScale.multiplier,
                        onClose = { showDebugAdventureProof = false }
                    )
                }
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
