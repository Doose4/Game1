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
import com.example.ui.CampaignLoadState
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
                val dao = VeiledCompassDatabase.getInstance(app).campaignDao()
                GameViewModel(
                    repository = RoomCampaignRepository(dao),
                    defaultHeroName = defaultHeroName,
                    settingsStore = UserSettingsStore(app),
                    soundPlayer = soundFxManager,
                    hapticPlayer = hapticManager
                )
            }
        }
    )

    val loadState by viewModel.loadState.collectAsStateWithLifecycle()
    val worldFrame by viewModel.worldFrame.collectAsStateWithLifecycle()
    val activeModal by viewModel.activeModal.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val userSettings by viewModel.userSettings.collectAsStateWithLifecycle()
    val frameTimingSnapshot by viewModel.frameTimingSnapshot.collectAsStateWithLifecycle()
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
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

    DisposableEffect(billingManager, lifecycleOwner) {
        billingManager.start()
        viewModel.setGameplayForegrounded(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.setGameplayForegrounded(true)
                    billingManager.refreshCatalogAndPurchases()
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    viewModel.setGameplayForegrounded(false)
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

    var hasEnteredWorld by rememberSaveable { mutableStateOf(false) }
    var combatPadPreset by remember { mutableStateOf(defaultCombatPadPreset(BuildConfig.DEBUG)) }
    var debugCharacterPresentationMode by remember { mutableStateOf(CharacterPresentationMode.GEOMETRIC) }
    var debugHoodAppearance by remember { mutableStateOf(HoodAppearance.HOOD_DOWN) }
    val activeCombatPadPreset = resolveActiveCombatPadPreset(combatPadPreset, BuildConfig.DEBUG)
    val trainingRoomEnabled = isDebugTrainingRoomEnabled(activeCombatPadPreset, BuildConfig.DEBUG)
    LaunchedEffect(trainingRoomEnabled) {
        viewModel.setDebugTrainingRoomEnabled(trainingRoomEnabled)
    }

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
                if (!hasEnteredWorld) {
                    TitleScreen(
                        save = state.save,
                        textScaleFactor = userSettings.textScale.multiplier,
                        onStartGame = { hasEnteredWorld = true },
                        onResetCampaign = {
                            viewModel.resetCampaign()
                            hasEnteredWorld = true
                        }
                    )
                } else {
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
                            characterPresentationMode = if (BuildConfig.DEBUG) {
                                debugCharacterPresentationMode
                            } else {
                                CharacterPresentationMode.GEOMETRIC
                            },
                            hoodAppearance = if (BuildConfig.DEBUG) {
                                debugHoodAppearance
                            } else {
                                HoodAppearance.HOOD_DOWN
                            },
                            visualCache = visualCache,
                            resolveZoneById = viewModel::zoneById
                        )
                        val isDebugLiveRoom = BuildConfig.DEBUG &&
                            activeCombatPadPreset.isNeutralGesturePreview &&
                            frame.isLiveNeutralCombatActive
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
                                if (BuildConfig.DEBUG) {
                                    debugVisualCacheStats = visualCache.stats()
                                }
                                viewModel.openMenu()
                            },
                            combatLoadout = if (isDebugLiveRoom) {
                                frame.effectiveLiveCombatLoadout
                            } else {
                                activeCombatPadPreset.loadout
                            },
                            neutralGesturePreviewEnabled = BuildConfig.DEBUG && activeCombatPadPreset.isNeutralGesturePreview,
                            liveElements = if (isDebugLiveRoom) {
                                frame.effectiveLiveElements
                            } else {
                                emptySet()
                            },
                            onLiveAbilityActivate = { element, gesture ->
                                isDebugLiveRoom && viewModel.triggerLiveAbility(element, gesture)
                            },
                            inputEnabled = activeModal == null
                        )

                        val modal = activeModal
                        if (modal != null) {
                            GameModalOverlay(
                                modal = modal,
                                save = state.save,
                                userSettings = userSettings,
                                billingState = billingState,
                                upgradeCostFn = viewModel::upgradeCostForRank,
                                onPurchaseUpgrade = viewModel::purchaseUpgrade,
                                onFastTravel = viewModel::fastTravelTo,
                                onUpdateSfxVolume = viewModel::updateSfxVolume,
                                onUpdateTextScale = viewModel::updateTextScale,
                                onUpdateKitingAutoAim = viewModel::updateKitingAutoAim,
                                onUpdateVibrationEnabled = viewModel::updateVibrationEnabled,
                                onLaunchBillingPurchase = { productId ->
                                    activity?.let { billingManager.launchPurchase(it, productId) }
                                },
                                onRefreshBilling = billingManager::refreshCatalogAndPurchases,
                                onResetCampaign = viewModel::resetCampaign,
                                onDismiss = viewModel::dismissModal,
                                debugProgressionSnapshot = viewModel.debugCharacterProgressionSnapshot(),
                                frameTimingSnapshot = frameTimingSnapshot,
                                visualCacheStats = if (BuildConfig.DEBUG) debugVisualCacheStats else VisualCacheStats(),
                                onSetFrameTimingEnabled = { enabled ->
                                    viewModel.setFrameTimingDiagnosticsEnabled(enabled)
                                    if (BuildConfig.DEBUG) {
                                        debugVisualCacheStats = visualCache.stats()
                                    }
                                },
                                onResetFrameTiming = {
                                    viewModel.resetFrameTimingDiagnostics()
                                    if (BuildConfig.DEBUG) {
                                        visualCache.resetStats()
                                        debugVisualCacheStats = visualCache.stats()
                                    }
                                },
                                zoneTitleFn = viewModel::zoneTitle,
                                availableZones = viewModel.availableZones,
                                selectedCombatPadPreset = activeCombatPadPreset,
                                onSelectCombatPadPreset = { next ->
                                    if (BuildConfig.DEBUG) {
                                        viewModel.clearMoveInput()
                                        combatPadPreset = next
                                        viewModel.setDebugTrainingRoomEnabled(
                                            isDebugTrainingRoomEnabled(next, BuildConfig.DEBUG)
                                        )
                                        val fallback = resolveSelectedElementForLoadout(
                                            currentSelected = frame.selectedElement,
                                            loadout = next.loadout
                                        )
                                        if (fallback != null) {
                                            viewModel.selectElement(fallback)
                                        }
                                    }
                                },
                                activeTrainingEncounter = frame.activeTrainingEncounter,
                                trainingProgression = frame.trainingProgression,
                                onSelectTrainingEncounter = { encounter ->
                                    if (BuildConfig.DEBUG) {
                                        viewModel.selectTrainingEncounter(encounter)
                                    }
                                },
                                selectedTrainingCharacterLevel = frame.trainingCharacterLevelPreset,
                                onSelectTrainingCharacterLevel = { level ->
                                    if (BuildConfig.DEBUG) {
                                        viewModel.selectTrainingCharacterLevel(level)
                                    }
                                },
                                selectedTrainingAbilityPreset = frame.trainingAbilityPreset,
                                onSelectTrainingAbilityPreset = { preset ->
                                    if (BuildConfig.DEBUG) {
                                        viewModel.selectTrainingAbilityPreset(preset)
                                    }
                                },
                                earthProgression = frame.earthProgression,
                                onAdvanceEarthProgressionToPeon = {
                                    if (BuildConfig.DEBUG) {
                                        viewModel.advanceEarthProgressionToPeon()
                                    }
                                },
                                onSpawnEarthProgressionPracticeTarget = {
                                    if (BuildConfig.DEBUG) {
                                        viewModel.spawnEarthProgressionPracticeTarget()
                                    }
                                },
                                equipmentLoadout = frame.equipmentLoadout,
                                equipmentPermission = frame.equipmentPermission,
                                onSetEarthMaceOwned = { owned ->
                                    if (BuildConfig.DEBUG) {
                                        viewModel.setSyntheticEarthMaceOwned(owned)
                                    }
                                },
                                onEquipEarthMace = {
                                    if (BuildConfig.DEBUG) {
                                        viewModel.equipEarthMace()
                                    }
                                },
                                onUnequipWeapon = {
                                    if (BuildConfig.DEBUG) {
                                        viewModel.unequipWeapon()
                                    }
                                },
                                debugCharacterPresentationMode = debugCharacterPresentationMode,
                                debugHoodAppearance = debugHoodAppearance,
                                onSelectDebugCharacterPresentationMode = { mode ->
                                    if (BuildConfig.DEBUG) {
                                        debugCharacterPresentationMode = mode
                                    }
                                },
                                onSelectDebugHoodAppearance = { hood ->
                                    if (BuildConfig.DEBUG) {
                                        debugHoodAppearance = hood
                                    }
                                }
                            )
                        }
                    }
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
