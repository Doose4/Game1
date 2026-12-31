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
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.AdventureSessionUiState
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.TrainingAbilityPreset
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
    TRAINING
}

class GameViewModel(
    private val adventureRepository: AdventureRepository,
    private val defaultHeroName: String = "Wanderer",
    private val settingsStore: UserSettingsStore? = null,
    private val soundPlayer: SoundPlayer? = null,
    private val hapticPlayer: HapticPlayer? = null,
    private val zoneRegistry: ZoneRegistry = RoomRegistry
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
        roomLabelResolver = OpeningAdventureRoom::roomLabel
    )

    val adventureUiState: StateFlow<AdventureSessionUiState> = adventureController.uiState

    private var engine: GameEngine? = null
    private var trainingEngine: GameEngine? = null
    private var statusDismissJob: Job? = null
    private var simulationJob: Job? = null

    @Volatile
    private var isGameplayForegrounded: Boolean = true

    @Volatile
    private var resetSimulationTimingBaseline: Boolean = false

    private fun activeEngine(): GameEngine? = when (_appScreenMode.value) {
        AppScreenMode.TRAINING -> trainingEngine
        AppScreenMode.ADVENTURE -> engine
        AppScreenMode.TITLE -> null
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
            if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
                adventureController.onAppSuspended()
            }
        } else if (!wasForegrounded) {
            if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
                adventureController.onAppForegrounded()
            }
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
            val plan = adventureController.continueAdventure() ?: return@launch
            enterAdventureFromRecord(plan.permanentState, plan.resumeState)
        }
    }

    private fun enterAdventureFromRecord(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState
    ) {
        trainingEngine = null
        val freshEngine = GameEngine(
            heroName = permanentState.heroName,
            zoneRegistry = zoneRegistry,
            initialDebugTrainingRoomEnabled = false
        ).apply {
            setKitingAutoAim(_userSettings.value.kitingAutoAim)
            enterAdventureRoom(permanentState, resumeState)
        }
        engine = freshEngine
        _activeModal.value = null
        _appScreenMode.value = AppScreenMode.ADVENTURE
        resetSimulationTimingBaseline = true
        _worldFrame.value = freshEngine.snapshot()
        updateAdventureSafetySnapshot(freshEngine)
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
        viewModelScope.launch {
            val result = adventureController.retryFailedSave()
            if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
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

    private fun updateAdventureSafetySnapshot(active: GameEngine) {
        val frame = active.snapshot()
        adventureController.updateSafetyContext(
            AdventureSafetyContext(
                enemies = frame.enemies,
                allowTrainingDummyException = false,
                isEncounterWaveLocked = false,
                isAttackCommitted = frame.pendingLiveCastElement != null,
                isDisplacementUnresolved = frame.isPlayerKnockedBack || frame.playerStaggerRemainingSec > 0f,
                isEncounterLocked = false,
                isDefeated = frame.trainingPlayerHp <= 0,
                isDefeatPending = frame.trainingDefeatResetSec > 0f
            )
        )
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
                val adventureFrozen = currentMode == AppScreenMode.ADVENTURE &&
                    adventureController.uiState.value.isSimulationFrozen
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
                    if (currentMode == AppScreenMode.ADVENTURE) {
                        adventureController.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                        val workingHp = adventureController.uiState.value.workingPermanentState?.actualHp
                        if (workingHp != null && workingHp != snap.trainingPlayerHp.toLong()) {
                            adventureController.mutateWorkingPermanentState {
                                it.copy(actualHp = snap.trainingPlayerHp.toLong())
                            }
                        }
                        updateAdventureSafetySnapshot(activeEng)
                        events.forEach { event ->
                            when (event) {
                                is EngineEvent.SoundTriggered -> soundPlayer?.play(event.sound)
                                is EngineEvent.PlayerDamaged -> hapticPlayer?.trigger(HapticEffect.PLAYER_DAMAGE)
                                is EngineEvent.BossDoorLocked -> hapticPlayer?.trigger(HapticEffect.BOSS_DOOR_LOCKED)
                                else -> Unit
                            }
                        }
                    } else if (currentMode == AppScreenMode.TRAINING) {
                        events.forEach { event ->
                            when (event) {
                                is EngineEvent.SoundTriggered -> soundPlayer?.play(event.sound)
                                is EngineEvent.PlayerDamaged -> hapticPlayer?.trigger(HapticEffect.PLAYER_DAMAGE)
                                is EngineEvent.InteractTriggered -> handleInteractNode(event.node)
                                else -> Unit
                            }
                        }
                    }
                } else {
                    if (currentMode == AppScreenMode.ADVENTURE && isGameplayForegrounded && !adventureFrozen) {
                        adventureController.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                    }
                    hasActiveIntervalBaseline = false
                    lastNs = System.nanoTime()
                }
                delay(16L)
            }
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
        if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
            adventureController.setDialogueOrMenuOpen(true)
        }
    }

    fun setMoveInput(input: Vec2) {
        val active = activeEngine()
        if (_activeModal.value != null ||
            (_appScreenMode.value == AppScreenMode.ADVENTURE &&
                adventureController.uiState.value.isSimulationFrozen)
        ) {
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

    fun interactWithNearby() {
        val node = _worldFrame.value?.nearbyInteractable ?: return
        handleInteractNode(node)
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
        if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
            adventureController.setDialogueOrMenuOpen(false)
        }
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

    fun zoneById(zoneId: String): ZoneDefinition? = zoneRegistry.findById(zoneId)

    fun retryBootstrap() {
        bootstrap()
    }
}
