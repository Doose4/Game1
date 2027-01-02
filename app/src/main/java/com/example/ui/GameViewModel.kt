package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.HapticEffect
import com.example.audio.HapticPlayer
import com.example.audio.SoundPlayer
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.game.DebugCharacterProgressionSnapshot
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.FrameTimingSnapshot
import com.example.game.FrameTimingTracker
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.OpeningAdventureRoom
import com.example.game.RoomRegistry
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneRegistry
import com.example.game.adventure.AdventureRoomResolution
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSaveOperationKind
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.AdventureSessionUiState
import com.example.game.adventure.DefeatEncounterKind
import com.example.game.adventure.ProductionAdventureRoomResolver
import com.example.game.adventure.ProductionEncounterRuntime
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.environment.ContextualInteractTarget
import com.example.game.environment.RewardLifecycleState
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentSlot
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface GameModal {
    data object Menu : GameModal
    data object TrainingEncounterSelector : GameModal
}

sealed interface AppLoadState {
    data object Loading : AppLoadState
    data object Ready : AppLoadState
    data class Error(val message: String) : AppLoadState
}

enum class AppScreenMode {
    TITLE,
    ADVENTURE,
    TRAINING,
    WORLD_PREVIEW
}

/**
 * Debug-injected configuration for running an isolated, ephemeral World Preview session
 * using the real engine, room transitions, combat, and progression calculators without
 * touching production adventure saves or hardcoding preview IDs in `src/main`.
 */
data class WorldPreviewLaunchConfig(
    val zoneRegistry: ZoneRegistry,
    val repositoryFactory: () -> AdventureRepository,
    val openingRoomId: String,
    val openingEntranceId: String,
    val townRoomId: String,
    val townEntranceId: String,
    val defaultPhase: String,
    val startingCurrencyAes: Long = 5L,
    val heroName: String = "Jusu",
    val residentPlaceholderResponses: Map<String, String> = emptyMap()
)

class GameViewModel(
    private val adventureRepository: AdventureRepository,
    private val defaultHeroName: String = "Wanderer",
    private val settingsStore: UserSettingsStore? = null,
    private val soundPlayer: SoundPlayer? = null,
    private val hapticPlayer: HapticPlayer? = null,
    private val zoneRegistry: ZoneRegistry = RoomRegistry,
    private val releaseSoundOnClear: Boolean = false
) : ViewModel() {

    private val _loadState = MutableStateFlow<AppLoadState>(AppLoadState.Loading)
    val loadState: StateFlow<AppLoadState> = _loadState.asStateFlow()

    private val _worldFrame = MutableStateFlow<GameWorldFrame?>(null)
    val worldFrame: StateFlow<GameWorldFrame?> = _worldFrame.asStateFlow()

    private val _activeModal = MutableStateFlow<GameModal?>(null)
    val activeModal: StateFlow<GameModal?> = _activeModal.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _userSettings = MutableStateFlow(settingsStore?.load() ?: UserSettings())
    val userSettings: StateFlow<UserSettings> = _userSettings.asStateFlow()

    private val frameTimingTracker = FrameTimingTracker()
    private val _frameTimingSnapshot = MutableStateFlow(frameTimingTracker.snapshot())
    val frameTimingSnapshot: StateFlow<FrameTimingSnapshot> = _frameTimingSnapshot.asStateFlow()

    private val _appScreenMode = MutableStateFlow(AppScreenMode.TITLE)
    val appScreenMode: StateFlow<AppScreenMode> = _appScreenMode.asStateFlow()

    val adventureController: AdventureSessionController = AdventureSessionController(
        repository = adventureRepository,
        scope = viewModelScope,
        roomLabelResolver = { roomId ->
            zoneRegistry.findById(roomId)?.let { "${it.title} (${it.id})" }
                ?: OpeningAdventureRoom.roomLabel(roomId)
        }
    )

    val adventureUiState: StateFlow<AdventureSessionUiState> = adventureController.uiState

    private var engine: GameEngine? = null
    private var trainingEngine: GameEngine? = null
    private var previewEngine: GameEngine? = null
    private var previewController: AdventureSessionController? = null
    private var previewConfig: WorldPreviewLaunchConfig? = null
    private data class PendingDefeatRecovery(
        val eventKey: String,
        val sessionGeneration: Long,
        val targetEngine: GameEngine,
        val targetController: AdventureSessionController,
        val isWorldPreview: Boolean
    )

    private var previewLaunchJob: Job? = null
    private var previewLaunchGeneration: Long = 0L
    private var previewUiStateJob: Job? = null
    private val _worldPreviewPhase = MutableStateFlow("")
    val worldPreviewPhase: StateFlow<String> = _worldPreviewPhase.asStateFlow()
    private val _previewAdventureUiState = MutableStateFlow<AdventureSessionUiState?>(null)
    val previewAdventureUiState: StateFlow<AdventureSessionUiState?> = _previewAdventureUiState.asStateFlow()
    private var statusDismissJob: Job? = null
    private var simulationJob: Job? = null
    private var transitionSaveJob: Job? = null
    private var adventureSessionGeneration: Long = 0L
    private var pendingDefeatRecovery: PendingDefeatRecovery? = null
    private var visitSequence: Long = 1L

    @Volatile
    private var isGameplayForegrounded: Boolean = true

    @Volatile
    private var resetSimulationTimingBaseline: Boolean = false

    private fun activeEngine(): GameEngine? = when (_appScreenMode.value) {
        AppScreenMode.TRAINING -> trainingEngine
        AppScreenMode.ADVENTURE -> engine
        AppScreenMode.WORLD_PREVIEW -> previewEngine
        AppScreenMode.TITLE -> null
    }

    private fun activeSessionController(): AdventureSessionController? = when (_appScreenMode.value) {
        AppScreenMode.ADVENTURE -> adventureController
        AppScreenMode.WORLD_PREVIEW -> previewController
        else -> null
    }

    private fun activeZoneRegistry(): ZoneRegistry = when (_appScreenMode.value) {
        AppScreenMode.WORLD_PREVIEW -> previewConfig?.zoneRegistry ?: zoneRegistry
        else -> zoneRegistry
    }

    init {
        soundPlayer?.setVolume(_userSettings.value.sfxVolume)
        hapticPlayer?.setEnabled(_userSettings.value.vibrationEnabled)
        bootstrap()
    }

    fun setGameplayForegrounded(foregrounded: Boolean) {
        val wasForegrounded = isGameplayForegrounded
        isGameplayForegrounded = foregrounded
        resetSimulationTimingBaseline = true
        if (!foregrounded) {
            clearMoveInput()
            activeEngine()?.stopEnvironmentalAudio()
            activeSessionController()?.onAppSuspended()
        } else if (!wasForegrounded) {
            activeSessionController()?.onAppForegrounded()
            resetSimulationTimingBaseline = true
        }
    }

    private fun bootstrap() {
        viewModelScope.launch {
            _loadState.value = AppLoadState.Loading
            adventureController.loadOrRefresh()
            _loadState.value = AppLoadState.Ready
            startSimulationLoop()
        }
    }

    fun startNewAdventure() {
        viewModelScope.launch {
            val result = adventureController.beginNewAdventureFlow(
                defaultHeroName = defaultHeroName,
                startingResume = OpeningAdventureRoom.defaultStartingResume()
            )
            when (result) {
                is AdventureSessionEventResult.Saved -> {
                    enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
                }
                is AdventureSessionEventResult.Failed -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.Rejected -> postStatusMessage(result.reason)
                else -> Unit
            }
        }
    }

    fun advanceAdventureOverwriteStep() {
        adventureController.advanceOverwriteConfirmation()
    }

    fun cancelAdventureOverwrite() {
        adventureController.cancelOverwriteConfirmation()
    }

    fun confirmFinalNewAdventureReplacement() {
        viewModelScope.launch {
            val result = adventureController.confirmFinalNewAdventureReplacement(
                heroName = defaultHeroName,
                startingResume = OpeningAdventureRoom.defaultStartingResume()
            )
            when (result) {
                is AdventureSessionEventResult.Saved -> {
                    enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
                }
                is AdventureSessionEventResult.Failed -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.Rejected -> postStatusMessage(result.reason)
                else -> Unit
            }
        }
    }

    fun continueAdventure() {
        viewModelScope.launch {
            val loaded = adventureController.loadOrRefresh()
            val candidateRecord = (loaded as? com.example.data.AdventureLoadState.Loaded)?.record
                ?: return@launch
            val resolution = ProductionAdventureRoomResolver.resolve(
                zoneRegistry = zoneRegistry,
                roomId = candidateRecord.resumeState.roomId,
                entranceId = candidateRecord.resumeState.entranceId
            )
            val resolvedZone = when (resolution) {
                is AdventureRoomResolution.Resolved -> resolution.zone
                is AdventureRoomResolution.Unavailable -> {
                    postStatusMessage(resolution.reason)
                    return@launch
                }
                is AdventureRoomResolution.InvalidEntrance -> {
                    postStatusMessage(resolution.reason)
                    return@launch
                }
            }
            val plan = adventureController.continueAdventure(
                isRoomHometown = resolvedZone.isHometown
            ) ?: return@launch
            enterAdventureFromRecord(plan.permanentState, plan.resumeState)
        }
    }

    private fun enterAdventureFromRecord(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState
    ): Boolean {
        val freshEngine = GameEngine(
            heroName = permanentState.heroName,
            zoneRegistry = zoneRegistry,
            initialDebugTrainingRoomEnabled = false
        ).apply {
            setKitingAutoAim(_userSettings.value.kitingAutoAim)
        }
        val resolution = freshEngine.enterAdventureRoom(permanentState, resumeState)
        if (resolution !is AdventureRoomResolution.Resolved) {
            val message = when (resolution) {
                is AdventureRoomResolution.Unavailable -> resolution.reason
                is AdventureRoomResolution.InvalidEntrance -> resolution.reason
            }
            postStatusMessage(message)
            return false
        }
        trainingEngine = null
        adventureSessionGeneration++
        pendingDefeatRecovery = null
        transitionSaveJob?.cancel()
        transitionSaveJob = null
        engine = freshEngine
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.ADVENTURE
        resetSimulationTimingBaseline = true
        val initialFrame = freshEngine.snapshot()
        _worldFrame.value = initialFrame
        updateAdventureSafetySnapshot(initialFrame)
        return true
    }

    fun saveAdventureManually() {
        viewModelScope.launch {
            val result = adventureController.saveManually()
            when (result) {
                is AdventureSessionEventResult.RejectedEligibility -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.Failed -> postStatusMessage(result.reason)
                else -> Unit
            }
        }
    }

    fun retryAdventureSave() {
        val expectedSessionGen = adventureSessionGeneration
        val expectedEngine = engine
        viewModelScope.launch {
            val result = adventureController.retryFailedSave()
            if (expectedSessionGen != adventureSessionGeneration || expectedEngine !== engine) {
                return@launch
            }
            when (result) {
                is AdventureSessionEventResult.Saved -> {
                    when (result.operationKind) {
                        AdventureSaveOperationKind.CREATE_INITIAL,
                        AdventureSaveOperationKind.REPLACE -> {
                            enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
                        }
                        AdventureSaveOperationKind.DEFEAT_RECOVERY -> {
                            if (pendingDefeatRecovery?.isWorldPreview == false) {
                                pendingDefeatRecovery = null
                            }
                            enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
                        }
                        AdventureSaveOperationKind.ENTER_ROOM -> {
                            engine?.syncAdventurePermanentState(result.record.permanentState)
                            engine?.completeAdventureTransition(result.record.resumeState)
                        }
                        else -> {
                            engine?.syncAdventurePermanentState(result.record.permanentState)
                        }
                    }
                }
                is AdventureSessionEventResult.Failed -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.Rejected -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.RejectedEligibility -> postStatusMessage(result.reason)
                else -> Unit
            }
        }
    }

    fun requestQuitAdventureToTitle() {
        adventureController.requestQuitToTitle()
        if (!adventureController.uiState.value.isInAdventure) {
            finalizeReturnToTitleFromAdventure()
        }
    }

    fun saveAndQuitAdventureToTitle() {
        viewModelScope.launch {
            val result = adventureController.saveAndQuitToTitle()
            when (result) {
                is AdventureSessionEventResult.Saved -> finalizeReturnToTitleFromAdventure()
                is AdventureSessionEventResult.Failed -> postStatusMessage(result.reason)
                is AdventureSessionEventResult.RejectedEligibility -> postStatusMessage(result.reason)
                else -> Unit
            }
        }
    }

    fun confirmQuitAdventureWithoutSaving() {
        adventureController.confirmQuitWithoutSaving()
        finalizeReturnToTitleFromAdventure()
    }

    fun cancelAdventureQuitWarning() {
        adventureController.cancelQuitWarning()
    }

    fun confirmExplicitAdventureResume() {
        adventureController.confirmExplicitResume()
        resetSimulationTimingBaseline = true
    }

    private fun finalizeReturnToTitleFromAdventure() {
        transitionSaveJob?.cancel()
        transitionSaveJob = null
        adventureSessionGeneration++
        pendingDefeatRecovery = null
        engine?.setMoveInput(Vec2.Zero)
        engine = null
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.TITLE
        _worldFrame.value = null
        resetSimulationTimingBaseline = true
        viewModelScope.launch {
            adventureController.loadOrRefresh()
        }
    }

    fun launchStandaloneTrainingGrounds() {
        if (!BuildConfig.DEBUG) return
        val sandbox = GameEngine(
            heroName = "Trainer",
            zoneRegistry = zoneRegistry,
            initialDebugTrainingRoomEnabled = true
        ).apply {
            setKitingAutoAim(_userSettings.value.kitingAutoAim)
            enterStandaloneTrainingGrounds()
        }
        trainingEngine = sandbox
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.TRAINING
        resetSimulationTimingBaseline = true
        _worldFrame.value = sandbox.snapshot()
    }

    fun returnToTitleFromTraining() {
        trainingEngine?.setMoveInput(Vec2.Zero)
        trainingEngine = null
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.TITLE
        _worldFrame.value = null
        resetSimulationTimingBaseline = true
    }

    fun launchWorldPreview(config: WorldPreviewLaunchConfig, startInTown: Boolean = false) {
        if (!BuildConfig.DEBUG) return
        previewConfig = config
        startWorldPreviewSession(config, startInTown = startInTown)
    }

    fun resetWorldPreview(startInTown: Boolean? = null) {
        if (!BuildConfig.DEBUG) return
        val config = previewConfig ?: return
        val launchTown = startInTown ?: (previewEngine?.currentRoomId() == config.townRoomId)
        startWorldPreviewSession(config, startInTown = launchTown)
    }

    fun setWorldPreviewPhase(phase: String) {
        if (!BuildConfig.DEBUG) return
        val active = previewEngine ?: return
        _worldPreviewPhase.value = phase
        active.setWorldPhases(setOf(phase))
        val snap = active.snapshot()
        _worldFrame.value = snap
        activeSessionController()?.let { updateAdventureSafetySnapshot(snap, it) }
    }

    fun confirmExplicitWorldPreviewResume() {
        previewController?.confirmExplicitResume()
        resetSimulationTimingBaseline = true
    }

    fun returnToTitleFromWorldPreview() {
        transitionSaveJob?.cancel()
        transitionSaveJob = null
        previewLaunchJob?.cancel()
        previewLaunchJob = null
        previewLaunchGeneration++
        previewUiStateJob?.cancel()
        previewUiStateJob = null
        adventureSessionGeneration++
        pendingDefeatRecovery = null
        previewEngine?.setMoveInput(Vec2.Zero)
        previewEngine?.stopEnvironmentalAudio()
        previewEngine = null
        previewController = null
        previewConfig = null
        _previewAdventureUiState.value = null
        _worldPreviewPhase.value = ""
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.TITLE
        _worldFrame.value = null
        resetSimulationTimingBaseline = true
    }

    private fun startWorldPreviewSession(config: WorldPreviewLaunchConfig, startInTown: Boolean) {
        transitionSaveJob?.cancel()
        transitionSaveJob = null
        previewLaunchJob?.cancel()
        previewLaunchJob = null
        previewUiStateJob?.cancel()
        previewUiStateJob = null
        val launchGen = ++previewLaunchGeneration
        adventureSessionGeneration++
        pendingDefeatRecovery = null
        previewEngine?.setMoveInput(Vec2.Zero)
        previewEngine?.stopEnvironmentalAudio()
        previewEngine = null
        previewController = null
        _previewAdventureUiState.value = null

        val startRoomId = if (startInTown) config.townRoomId else config.openingRoomId
        val startEntranceId = if (startInTown) config.townEntranceId else config.openingEntranceId
        val startZone = config.zoneRegistry.findById(startRoomId)
        if (startZone == null) {
            postStatusMessage("Preview room '$startRoomId' not found.")
            return
        }
        val isolatedRepository = config.repositoryFactory()
        val freshController = AdventureSessionController(
            repository = isolatedRepository,
            scope = viewModelScope,
            roomLabelResolver = { id ->
                config.zoneRegistry.findById(id)?.let { "${it.title} (${it.id})" } ?: id
            },
            isDebugIsolatedProof = true
        )
        val startingResume = AdventureResumeState(
            dungeonId = startZone.dungeonId,
            sectionId = startZone.sectionId,
            roomId = startRoomId,
            entranceId = startEntranceId,
            visitId = "PREVIEW_VIS_${++visitSequence}",
            checkpointId = startZone.checkpointId
        )
        val initialPermanent = AdventurePermanentState.fresh(
            heroName = config.heroName
        ).copy(carriedAes = config.startingCurrencyAes)
        val freshEngine = GameEngine(
            heroName = config.heroName,
            zoneRegistry = config.zoneRegistry,
            initialDebugTrainingRoomEnabled = false
        ).apply {
            setKitingAutoAim(_userSettings.value.kitingAutoAim)
            setWorldPhases(setOf(config.defaultPhase))
        }
        val res = freshEngine.enterAdventureRoom(initialPermanent, startingResume)
        if (res !is AdventureRoomResolution.Resolved) {
            val msg = when (res) {
                is AdventureRoomResolution.Unavailable -> res.reason
                is AdventureRoomResolution.InvalidEntrance -> res.reason
            }
            postStatusMessage(msg)
            return
        }

        previewLaunchJob = viewModelScope.launch {
            freshController.loadOrRefresh()
            val createResult = freshController.beginNewAdventureFlow(
                defaultHeroName = config.heroName,
                startingResume = startingResume,
                startingCarriedAes = config.startingCurrencyAes
            )
            if (launchGen != previewLaunchGeneration) return@launch
            when (createResult) {
                is AdventureSessionEventResult.Saved -> {
                    freshEngine.syncAdventurePermanentState(createResult.record.permanentState)
                    previewController = freshController
                    _previewAdventureUiState.value = freshController.uiState.value
                    previewUiStateJob = viewModelScope.launch {
                        freshController.uiState.collect { st -> _previewAdventureUiState.value = st }
                    }
                    _worldPreviewPhase.value = config.defaultPhase
                    previewEngine = freshEngine
                    _activeModal.value = null
                    _appScreenMode.value = AppScreenMode.WORLD_PREVIEW
                    resetSimulationTimingBaseline = true
                    val initialFrame = freshEngine.snapshot()
                    _worldFrame.value = initialFrame
                    updateAdventureSafetySnapshot(initialFrame, freshController)
                }
                is AdventureSessionEventResult.Failed -> postStatusMessage(createResult.reason)
                is AdventureSessionEventResult.Rejected -> postStatusMessage(createResult.reason)
                else -> postStatusMessage("Preview session could not be initialized.")
            }
        }
    }

    private fun updateAdventureSafetySnapshot(
        frame: GameWorldFrame,
        targetController: AdventureSessionController = adventureController
    ) {
        targetController.updateSafetyContext(
            AdventureSafetyContext(
                enemies = frame.enemies,
                allowTrainingDummyException = false,
                isEncounterWaveLocked = frame.isEncounterWaveLocked,
                isAttackCommitted = frame.pendingLiveCastElement != null,
                isDisplacementUnresolved = frame.isPlayerKnockedBack ||
                    frame.playerStaggerRemainingSec > 0f ||
                    frame.pendingWallRecoverySec > 0f,
                isEncounterLocked = frame.isEncounterLocked,
                isDefeated = frame.trainingPlayerHp <= 0,
                isDefeatPending = frame.isDefeatPending
            )
        )
    }

    private fun handleAdventureZoneChanged(
        event: EngineEvent.ZoneChanged,
        active: GameEngine? = engine,
        targetController: AdventureSessionController = adventureController,
        targetRegistry: ZoneRegistry = zoneRegistry
    ) {
        val activeEngine = active ?: return
        if (transitionSaveJob?.isActive == true) return
        val expectedSessionGen = adventureSessionGeneration
        val currentResume = targetController.uiState.value.workingResumeState
            ?: targetController.uiState.value.currentRecord?.resumeState
        val nextZone = targetRegistry.findById(event.newZone)
        val currentZone = event.previousZone.takeIf { it.isNotBlank() }?.let { targetRegistry.findById(it) }
        val visitTransition = if (nextZone != null) {
            ProductionAdventureRoomResolver.resolveVisitTransition(
                currentResume = currentResume,
                currentZone = currentZone,
                nextZone = nextZone,
                transitionSequence = ++visitSequence
            )
        } else {
            ProductionAdventureRoomResolver.VisitTransitionResolution(
                visitId = currentResume?.visitId ?: "VIS_${event.newZone.replace('.', '_')}_${++visitSequence}",
                resetVisitDefeats = event.isHometown,
                markHometownArrived = event.isHometown
            )
        }
        transitionSaveJob = viewModelScope.launch {
            val result = targetController.enterRoom(
                dungeonId = event.dungeonId,
                sectionId = event.sectionId,
                roomId = event.newZone,
                entranceId = event.entranceId,
                visitId = visitTransition.visitId,
                checkpointId = event.checkpointId,
                isLockedEncounter = event.isLockedEncounter,
                markHometownArrived = visitTransition.markHometownArrived,
                isRoomHometown = event.isHometown,
                resetVisitDefeats = visitTransition.resetVisitDefeats
            )
            if (expectedSessionGen != adventureSessionGeneration || activeEngine !== activeEngine()) {
                return@launch
            }
            when (result) {
                is AdventureSessionEventResult.Saved -> {
                    activeEngine.syncAdventurePermanentState(result.record.permanentState)
                    activeEngine.completeAdventureTransition(result.record.resumeState)
                }
                is AdventureSessionEventResult.Failed -> {
                    postStatusMessage(result.reason)
                    activeEngine.clearAdventureTransitionInFlight()
                }
                is AdventureSessionEventResult.Rejected -> {
                    postStatusMessage(result.reason)
                    activeEngine.clearAdventureTransitionInFlight()
                }
                else -> {
                    activeEngine.clearAdventureTransitionInFlight()
                }
            }
        }
    }

    private fun handleProductionPlayerDefeated(
        event: EngineEvent.ProductionPlayerDefeated,
        targetEngine: GameEngine,
        targetController: AdventureSessionController = adventureController,
        targetRegistry: ZoneRegistry = zoneRegistry,
        isWorldPreview: Boolean = false
    ) {
        val expectedSessionGen = adventureSessionGeneration
        val existingPending = pendingDefeatRecovery
        if (existingPending != null &&
            existingPending.eventKey == event.defeatEventKey &&
            existingPending.sessionGeneration == expectedSessionGen &&
            existingPending.targetEngine === targetEngine
        ) {
            return
        }
        pendingDefeatRecovery = PendingDefeatRecovery(
            eventKey = event.defeatEventKey,
            sessionGeneration = expectedSessionGen,
            targetEngine = targetEngine,
            targetController = targetController,
            isWorldPreview = isWorldPreview
        )
        val activeSection = targetRegistry.findById(event.roomId)?.sectionId
        val sectionOrdinaryPlacements = targetRegistry.allZones
            .filter { activeSection == null || it.id == event.roomId || it.sectionId == activeSection }
            .flatMap { zone ->
                zone.enemySpawns.flatMapIndexed { idx, spawn ->
                    buildList {
                        add(spawn.resolvedPlacementId(zone.id, idx))
                        spawn.placementId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }
            }
            .toSet()
        val encounterKind = if (event.isOpeningDefeatExempt) {
            DefeatEncounterKind.OPENING_EXEMPT
        } else {
            DefeatEncounterKind.STANDARD
        }
        val currentResume = targetController.uiState.value.activeEncounterEntrySnapshot
            ?: targetController.uiState.value.workingResumeState
            ?: targetController.uiState.value.currentRecord?.resumeState
        val retryCheckpointResume = ProductionAdventureRoomResolver.resolveRetryCheckpointResume(
            zoneRegistry = targetRegistry,
            currentResume = currentResume,
            failedRoomId = event.roomId
        )
        viewModelScope.launch {
            val result = targetController.resolveDefeat(
                eventKey = event.defeatEventKey,
                encounterKind = encounterKind,
                retryCheckpointResume = retryCheckpointResume,
                currentSectionOrdinaryPlacementIds = sectionOrdinaryPlacements
            )
            val currentActive = if (isWorldPreview) previewEngine else engine
            if (expectedSessionGen != adventureSessionGeneration || targetEngine !== currentActive) {
                return@launch
            }
            when (result) {
                is AdventureSessionEventResult.Saved -> {
                    if (pendingDefeatRecovery?.eventKey == event.defeatEventKey &&
                        pendingDefeatRecovery?.sessionGeneration == expectedSessionGen
                    ) {
                        pendingDefeatRecovery = null
                    }
                    recoverActiveSessionFromRecord(
                        permanentState = result.record.permanentState,
                        resumeState = result.record.resumeState,
                        isWorldPreview = isWorldPreview,
                        targetController = targetController
                    )
                }
                is AdventureSessionEventResult.DuplicateIgnored -> {
                    val persistedRecord = targetController.uiState.value.currentRecord
                    val alreadyResolved = persistedRecord != null &&
                        event.defeatEventKey in persistedRecord.permanentState.resolvedDefeatEventIds
                    if (alreadyResolved) {
                        if (pendingDefeatRecovery?.eventKey == event.defeatEventKey &&
                            pendingDefeatRecovery?.sessionGeneration == expectedSessionGen
                        ) {
                            pendingDefeatRecovery = null
                        }
                        val snap = targetEngine.snapshot()
                        if (snap.trainingPlayerHp <= 0 || snap.isDefeatPending) {
                            recoverActiveSessionFromRecord(
                                permanentState = persistedRecord.permanentState,
                                resumeState = persistedRecord.resumeState,
                                isWorldPreview = isWorldPreview,
                                targetController = targetController
                            )
                        }
                    }
                }
                is AdventureSessionEventResult.Failed -> {
                    postStatusMessage(result.reason)
                }
                is AdventureSessionEventResult.Rejected -> {
                    if (pendingDefeatRecovery?.eventKey == event.defeatEventKey &&
                        pendingDefeatRecovery?.sessionGeneration == expectedSessionGen
                    ) {
                        pendingDefeatRecovery = null
                    }
                    postStatusMessage(result.reason)
                }
                else -> Unit
            }
        }
    }

    private fun recoverActiveSessionFromRecord(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        isWorldPreview: Boolean,
        targetController: AdventureSessionController
    ) {
        if (isWorldPreview) {
            val active = previewEngine ?: return
            adventureSessionGeneration++
            active.enterAdventureRoom(permanentState, resumeState)
            active.setWorldPhases(setOf(_worldPreviewPhase.value))
            resetSimulationTimingBaseline = true
            val snap = active.snapshot()
            _worldFrame.value = snap
            updateAdventureSafetySnapshot(snap, targetController)
        } else {
            enterAdventureFromRecord(permanentState, resumeState)
        }
    }

    private fun startSimulationLoop() {
        if (simulationJob?.isActive == true) return
        simulationJob = viewModelScope.launch {
            var lastNs = System.nanoTime()
            var hasActiveIntervalBaseline = false
            while (isActive) {
                val now = System.nanoTime()
                val didResetBaseline = resetSimulationTimingBaseline
                if (didResetBaseline) {
                    lastNs = now
                    hasActiveIntervalBaseline = false
                    resetSimulationTimingBaseline = false
                }
                val rawIntervalNs = (now - lastNs).coerceAtLeast(0L)
                val dt = (rawIntervalNs / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = now

                val currentMode = _appScreenMode.value
                val activeEng = activeEngine()
                val activeCtrl = activeSessionController()
                val adventureFrozen = (currentMode == AppScreenMode.ADVENTURE || currentMode == AppScreenMode.WORLD_PREVIEW) &&
                    (activeCtrl?.uiState?.value?.isSimulationFrozen == true)
                val shouldSimulate = activeEng != null &&
                    isGameplayForegrounded &&
                    !adventureFrozen &&
                    _activeModal.value == null
                if (shouldSimulate) {
                    val measureTiming = BuildConfig.DEBUG && frameTimingTracker.isEnabled
                    val tickStartNs = if (measureTiming) System.nanoTime() else 0L
                    val events = activeEng.tick(dt)
                    val snap = activeEng.snapshot()
                    _worldFrame.value = snap
                    if (measureTiming) {
                        frameTimingTracker.recordFrameDurationNanos(System.nanoTime() - tickStartNs)
                        if (hasActiveIntervalBaseline && !didResetBaseline) {
                            frameTimingTracker.recordActiveIntervalNanos(rawIntervalNs, dt)
                        }
                    }
                    hasActiveIntervalBaseline = true
                    if ((currentMode == AppScreenMode.ADVENTURE || currentMode == AppScreenMode.WORLD_PREVIEW) && activeCtrl != null) {
                        val isPreview = currentMode == AppScreenMode.WORLD_PREVIEW
                        val reg = activeZoneRegistry()
                        activeCtrl.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                        var handledDefeatReward = false
                        events.forEach { event ->
                            when (event) {
                                is EngineEvent.SoundTriggered -> soundPlayer?.play(event.sound)
                                is EngineEvent.EnvironmentalAudioTriggered -> playEnvironmentalSound(event.kind)
                                is EngineEvent.PlayerDamaged -> hapticPlayer?.trigger(HapticEffect.PLAYER_DAMAGE)
                                is EngineEvent.BossDoorLocked -> hapticPlayer?.trigger(HapticEffect.BOSS_DOOR_LOCKED)
                                is EngineEvent.ProductionEnemyDefeated -> {
                                    handledDefeatReward = true
                                    activeCtrl.recordOrdinaryVisitDefeat(event.placementId) { perm ->
                                        event.resolvedPermanentState?.copy(activePlaytimeMs = perm.activePlaytimeMs)
                                            ?: ProductionEncounterRuntime.applyRewardToPermanentState(
                                                permanentState = perm,
                                                characterXpUnits = event.characterXpUnits,
                                                elementXpUnitsByElement = event.elementXpUnitsByElement,
                                                trainingStat = event.trainingStat,
                                                trainingPoints = event.trainingPoints,
                                                actualHpAfter = event.actualHpAfter.toLong()
                                            )
                                    }
                                }
                                is EngineEvent.ZoneChanged -> handleAdventureZoneChanged(
                                    event = event,
                                    active = activeEng,
                                    targetController = activeCtrl,
                                    targetRegistry = reg
                                )
                                is EngineEvent.ProductionPlayerDefeated -> handleProductionPlayerDefeated(
                                    event = event,
                                    targetEngine = activeEng,
                                    targetController = activeCtrl,
                                    targetRegistry = reg,
                                    isWorldPreview = isPreview
                                )
                                is EngineEvent.BreakableDestroyed -> {
                                    event.revealedRewardId?.let { rid ->
                                        if (activeCtrl.recordRewardRevealed(rid, roomId = activeEng.currentRoomId())) {
                                            syncEngineAdventurePermanentState(activeEng, activeCtrl)
                                        }
                                    }
                                }
                                is EngineEvent.RewardRevealed -> {
                                    if (activeCtrl.recordRewardRevealed(event.rewardId, roomId = activeEng.currentRoomId())) {
                                        syncEngineAdventurePermanentState(activeEng, activeCtrl)
                                    }
                                }
                                is EngineEvent.PuzzleCompleted -> {
                                    if (activeCtrl.recordPuzzleCompleted(
                                            puzzleId = event.puzzleId,
                                            revealedRewardId = event.revealedRewardId,
                                            roomId = activeEng.currentRoomId()
                                        )
                                    ) {
                                        syncEngineAdventurePermanentState(activeEng, activeCtrl)
                                    }
                                }
                                is EngineEvent.RewardCollected -> {
                                    if (activeCtrl.recordRewardCollected(
                                            rewardId = event.rewardId,
                                            collectedAes = event.collectedAes,
                                            remainingAes = event.remainingAes,
                                            fullyCollected = event.lifecycle == RewardLifecycleState.COLLECTED,
                                            roomId = activeEng.currentRoomId(),
                                            previousRemainingAes = event.previousRemainingAes
                                        )
                                    ) {
                                        syncEngineAdventurePermanentState(activeEng, activeCtrl)
                                    }
                                }
                                is EngineEvent.InteractTriggered -> {
                                    if (isPreview) handlePreviewInteractNode(event.node)
                                }
                                else -> Unit
                            }
                        }
                        val defeatPendingForActive = snap.isDefeatPending ||
                            snap.trainingPlayerHp <= 0 ||
                            (pendingDefeatRecovery?.targetEngine === activeEng)
                        if (!handledDefeatReward && !defeatPendingForActive) {
                            val workingHp = activeCtrl.uiState.value.workingPermanentState?.actualHp
                            if (workingHp != null && workingHp != snap.trainingPlayerHp.toLong()) {
                                activeCtrl.mutateWorkingPermanentState {
                                    it.copy(actualHp = snap.trainingPlayerHp.toLong())
                                }
                            }
                        }
                        val engineStillCurrent = activeEng === activeEngine()
                        if (engineStillCurrent) {
                            updateAdventureSafetySnapshot(snap, activeCtrl)
                        }
                    } else if (currentMode == AppScreenMode.TRAINING) {
                        events.forEach { event ->
                            when (event) {
                                is EngineEvent.SoundTriggered -> soundPlayer?.play(event.sound)
                                is EngineEvent.EnvironmentalAudioTriggered -> playEnvironmentalSound(event.kind)
                                is EngineEvent.PlayerDamaged -> hapticPlayer?.trigger(HapticEffect.PLAYER_DAMAGE)
                                is EngineEvent.InteractTriggered -> handleInteractNode(event.node)
                                else -> Unit
                            }
                        }
                    }
                } else {
                    if ((currentMode == AppScreenMode.ADVENTURE || currentMode == AppScreenMode.WORLD_PREVIEW) &&
                        isGameplayForegrounded && !adventureFrozen
                    ) {
                        activeCtrl?.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                    }
                    hasActiveIntervalBaseline = false
                    lastNs = System.nanoTime()
                }
                delay(16L)
            }
        }
    }

    private fun handlePreviewInteractNode(node: InteractableNode) {
        if (node.type == InteractableType.INTERACTION_BELL) return
        val response = previewConfig?.residentPlaceholderResponses?.get(node.id)
            ?: when (node.type) {
                InteractableType.INTERACTION_NPC -> "${node.label}: Placeholder town resident response."
                InteractableType.INTERACTION_SIGN -> "${node.label}: Placeholder sign text."
                else -> "${node.label}: Placeholder interaction."
            }
        postStatusMessage(response)
    }

    private fun playEnvironmentalSound(kind: com.example.game.environment.EnvironmentalAudioKind) {
        when (kind) {
            com.example.game.environment.EnvironmentalAudioKind.PLATE_ACTIVATED,
            com.example.game.environment.EnvironmentalAudioKind.PLATE_RELEASED ->
                soundPlayer?.play(com.example.game.GameSoundEffect.STONE_CLICK)
            com.example.game.environment.EnvironmentalAudioKind.BOULDER_SETTLED ->
                soundPlayer?.play(com.example.game.GameSoundEffect.BOULDER_SETTLE)
            else -> Unit
        }
    }

    private fun postStatusMessage(message: String) {
        _statusMessage.value = message
        statusDismissJob?.cancel()
        statusDismissJob = viewModelScope.launch {
            delay(2600L)
            _statusMessage.value = null
        }
    }

    private fun openModal(modal: GameModal) {
        activeEngine()?.setMoveInput(Vec2.Zero)
        _activeModal.value = modal
        activeSessionController()?.setDialogueOrMenuOpen(true)
    }

    fun setMoveInput(input: Vec2) {
        val active = activeEngine()
        val frozen = activeSessionController()?.uiState?.value?.isSimulationFrozen == true
        if (_activeModal.value != null || frozen) {
            active?.setMoveInput(Vec2.Zero)
            return
        }
        active?.setMoveInput(input)
    }

    fun clearMoveInput() {
        activeEngine()?.setMoveInput(Vec2.Zero)
    }

    fun selectElement(element: ElementType) {
        activeEngine()?.selectElement(element)
        _worldFrame.value = activeEngine()?.snapshot()
    }

    fun triggerLiveAbility(element: ElementType, gesture: CombatKeyGesture): Boolean {
        val activeEng = activeEngine() ?: return false
        if (!activeEng.isLiveNeutralCombatActive()) return false
        val activated = activeEng.castLiveAbility(element, gesture)
        if (activated) {
            _worldFrame.value = activeEng.snapshot()
        }
        return activated
    }

    fun onWorldTapped(worldPos: Vec2) {
        val frame = _worldFrame.value ?: return
        val candidates = mutableListOf<Pair<String, Float>>()
        frame.zone.interactables.forEach { node ->
            if (!com.example.game.environment.PhaseAvailability.isActive(node.phaseCondition, frame.activePhases)) {
                return@forEach
            }
            val d = worldPos.distanceTo(node.position)
            if (d <= maxOf(node.radius + 24f, 64f)) {
                candidates += node.id to d
            }
        }
        frame.zone.exits.forEach { exit ->
            val d = worldPos.distanceTo(exit.position)
            if (d <= maxOf(exit.radius + 24f, 64f)) {
                candidates += "exit_${exit.targetZone}" to d
            }
        }
        val nearestId = candidates.minByOrNull { it.second }?.first
        activeEngine()?.revealTappedEntity(nearestId)
        _worldFrame.value = activeEngine()?.snapshot()
    }

    private fun syncEngineAdventurePermanentState(
        targetEngine: GameEngine?,
        targetController: AdventureSessionController = adventureController
    ) {
        val perm = targetController.uiState.value.workingPermanentState
            ?: targetController.uiState.value.currentRecord?.permanentState
            ?: return
        targetEngine?.syncAdventurePermanentState(perm)
    }

    fun interactWithNearby() {
        interactWithContextual(_worldFrame.value?.contextualInteract)
    }

    fun interactWithContextual(target: ContextualInteractTarget? = null) {
        if (_activeModal.value != null) return
        val currentMode = _appScreenMode.value
        val activeCtrl = activeSessionController()
        if (activeCtrl?.uiState?.value?.isSimulationFrozen == true) return
        val activeEng = activeEngine() ?: return
        val events = activeEng.triggerContextualInteract(target)
        if (events.isEmpty()) return
        events.forEach { event ->
            when (event) {
                is EngineEvent.SoundTriggered -> soundPlayer?.play(event.sound)
                is EngineEvent.InteractTriggered -> {
                    when (currentMode) {
                        AppScreenMode.TRAINING -> handleInteractNode(event.node)
                        AppScreenMode.WORLD_PREVIEW -> handlePreviewInteractNode(event.node)
                        else -> Unit
                    }
                }
                is EngineEvent.RewardCollected -> {
                    if (activeCtrl != null &&
                        activeCtrl.recordRewardCollected(
                            rewardId = event.rewardId,
                            collectedAes = event.collectedAes,
                            remainingAes = event.remainingAes,
                            fullyCollected = event.lifecycle == RewardLifecycleState.COLLECTED,
                            roomId = activeEng.currentRoomId(),
                            previousRemainingAes = event.previousRemainingAes
                        )
                    ) {
                        syncEngineAdventurePermanentState(activeEng, activeCtrl)
                    }
                }
                else -> Unit
            }
        }
        _worldFrame.value = activeEng.snapshot()
    }

    private fun handleInteractNode(node: InteractableNode) {
        when (node.type) {
            InteractableType.TRAINING_CONTROLLER -> openModal(GameModal.TrainingEncounterSelector)
            else -> Unit
        }
    }

    fun selectTrainingEncounter(encounter: TrainingEncounter) {
        val target = trainingEngine ?: return
        if (target.selectTrainingEncounter(encounter)) {
            _worldFrame.value = target.snapshot()
        }
        dismissModal()
    }

    fun setEnvironmentalPracticeIncludeHostile(enabled: Boolean) {
        val target = trainingEngine ?: return
        if (target.setEnvironmentalPracticeIncludeHostile(enabled)) {
            _worldFrame.value = target.snapshot()
        }
    }

    fun selectTrainingCharacterLevel(level: Int) {
        val target = trainingEngine ?: return
        if (target.setTrainingCharacterLevelPreset(level)) {
            _worldFrame.value = target.snapshot()
        }
    }

    fun selectTrainingAbilityPreset(preset: TrainingAbilityPreset) {
        val target = trainingEngine ?: return
        if (target.setTrainingAbilityPreset(preset)) {
            _worldFrame.value = target.snapshot()
        }
    }

    fun advanceEarthProgressionToPeon() {
        val target = trainingEngine ?: return
        if (target.advanceEarthProgressionToPeon()) {
            _worldFrame.value = target.snapshot()
            dismissModal()
        }
    }

    fun spawnEarthProgressionPracticeTarget() {
        val target = trainingEngine ?: return
        if (target.spawnEarthProgressionPracticeTarget()) {
            _worldFrame.value = target.snapshot()
            dismissModal()
        }
    }

    fun setSyntheticEarthMaceOwned(owned: Boolean) {
        if (!BuildConfig.DEBUG) return
        val activeEng = trainingEngine ?: return
        val result = activeEng.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, owned)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun equipEarthMace() {
        if (!BuildConfig.DEBUG) return
        val activeEng = trainingEngine ?: return
        val result = activeEng.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun unequipWeapon() {
        if (!BuildConfig.DEBUG) return
        val activeEng = trainingEngine ?: return
        val result = activeEng.unequipSlot(EquipmentSlot.WEAPON)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun openMenu() {
        if (_appScreenMode.value == AppScreenMode.TITLE) return
        openModal(GameModal.Menu)
    }

    fun dismissModal() {
        _activeModal.value = null
        activeSessionController()?.setDialogueOrMenuOpen(false)
    }

    fun dismissStatusMessage() {
        statusDismissJob?.cancel()
        _statusMessage.value = null
    }

    fun updateSfxVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        val updated = _userSettings.value.copy(sfxVolume = clamped)
        _userSettings.value = updated
        soundPlayer?.setVolume(clamped)
        settingsStore?.save(updated)
    }

    fun updateTextScale(scale: HudTextScale) {
        val updated = _userSettings.value.copy(textScale = scale)
        _userSettings.value = updated
        settingsStore?.save(updated)
    }

    fun updateKitingAutoAim(enabled: Boolean) {
        val updated = _userSettings.value.copy(kitingAutoAim = enabled)
        _userSettings.value = updated
        engine?.setKitingAutoAim(enabled)
        trainingEngine?.setKitingAutoAim(enabled)
        previewEngine?.setKitingAutoAim(enabled)
        settingsStore?.save(updated)
    }

    fun updateVibrationEnabled(enabled: Boolean) {
        val updated = _userSettings.value.copy(vibrationEnabled = enabled)
        _userSettings.value = updated
        hapticPlayer?.setEnabled(enabled)
        settingsStore?.save(updated)
    }

    fun setFrameTimingDiagnosticsEnabled(enabled: Boolean) {
        if (!BuildConfig.DEBUG) return
        frameTimingTracker.setEnabled(enabled)
        if (enabled) {
            resetSimulationTimingBaseline = true
        }
        _frameTimingSnapshot.value = frameTimingTracker.snapshot()
    }

    fun resetFrameTimingDiagnostics() {
        if (!BuildConfig.DEBUG) return
        frameTimingTracker.reset()
        resetSimulationTimingBaseline = true
        _frameTimingSnapshot.value = frameTimingTracker.snapshot()
    }

    fun refreshFrameTimingSnapshot() {
        if (!BuildConfig.DEBUG) return
        _frameTimingSnapshot.value = frameTimingTracker.snapshot()
    }

    fun debugCharacterProgressionSnapshot(): DebugCharacterProgressionSnapshot? =
        if (BuildConfig.DEBUG) activeEngine()?.debugCharacterProgressionSnapshot() else null

    fun zoneById(zoneId: String): ZoneDefinition? = activeZoneRegistry().findById(zoneId)

    fun retryBootstrap() {
        bootstrap()
    }

    override fun onCleared() {
        simulationJob?.cancel()
        transitionSaveJob?.cancel()
        previewLaunchJob?.cancel()
        previewUiStateJob?.cancel()
        statusDismissJob?.cancel()
        previewEngine?.stopEnvironmentalAudio()
        engine?.stopEnvironmentalAudio()
        trainingEngine?.stopEnvironmentalAudio()
        if (releaseSoundOnClear) {
            soundPlayer?.release()
        }
        super.onCleared()
    }
}
