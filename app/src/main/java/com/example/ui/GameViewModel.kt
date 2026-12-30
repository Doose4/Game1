package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.HapticEffect
import com.example.audio.HapticPlayer
import com.example.audio.SoundPlayer
import com.example.data.AdventureRepository
import com.example.data.CampaignRepository
import com.example.data.CampaignSave
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.game.DebugCharacterProgressionSnapshot
import com.example.game.OpeningAdventureRoom
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.AdventureSessionUiState
import com.example.game.DebugTrainingRoom
import com.example.game.DialogueCatalog
import com.example.game.DialogueRegistry
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.FrameTimingSnapshot
import com.example.game.FrameTimingTracker
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.SpellTier
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.ZoneRegistry
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.NeutralAbility
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MenuTab(val label: String) {
    COMPASS("Compass"),
    GRIMOIRE("Grimoire"),
    SETTINGS("Settings")
}

sealed interface GameModal {
    data class Dialogue(val title: String, val body: String, val accentHex: Long? = null) : GameModal
    data class Menu(val initialTab: MenuTab = MenuTab.COMPASS) : GameModal
    data object EpilogueVictory : GameModal
    data object TrainingEncounterSelector : GameModal
}

sealed interface CampaignLoadState {
    data object Loading : CampaignLoadState
    data class Ready(val save: CampaignSave) : CampaignLoadState
    data class Error(val message: String) : CampaignLoadState
}

enum class UpgradeStat(val label: String, val description: String) {
    VITAL("Vitality", "+25 Max HP per rank"),
    HASTE("Cadence", "Faster spell cooldowns (-5.5% per rank)"),
    POWER("Potency", "+12% elemental spell damage per rank")
}

enum class AppScreenMode {
    TITLE,
    ADVENTURE,
    TRAINING
}

class GameViewModel(
    private val repository: CampaignRepository,
    private val defaultHeroName: String = "Wanderer",
    private val settingsStore: UserSettingsStore? = null,
    private val soundPlayer: SoundPlayer? = null,
    private val hapticPlayer: HapticPlayer? = null,
    private val dialogueRegistry: DialogueRegistry = DialogueCatalog,
    private val zoneRegistry: ZoneRegistry = WorldZones,
    private val adventureRepository: AdventureRepository? = null
) : ViewModel() {

    private val _loadState = MutableStateFlow<CampaignLoadState>(CampaignLoadState.Loading)
    val loadState: StateFlow<CampaignLoadState> = _loadState.asStateFlow()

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

    val adventureController: AdventureSessionController? = adventureRepository?.let { repo ->
        AdventureSessionController(
            repository = repo,
            scope = viewModelScope,
            roomLabelResolver = OpeningAdventureRoom::roomLabel
        )
    }

    val adventureUiState: StateFlow<AdventureSessionUiState> =
        adventureController?.uiState ?: MutableStateFlow(AdventureSessionUiState()).asStateFlow()

    val availableZones: List<ZoneDefinition>
        get() = zoneRegistry.allZones

    private var engine: GameEngine? = null
    private var trainingEngine: GameEngine? = null
    private var latestSave: CampaignSave? = null
    private var pendingShardsBuffer: Int = 0
    private var debugTrainingRoomEnabled: Boolean = false
    private var statusDismissJob: Job? = null
    private var simulationJob: Job? = null
    @Volatile
    private var isGameplayForegrounded: Boolean = true
    @Volatile
    private var resetSimulationTimingBaseline: Boolean = false
    @Volatile
    private var legacySaveEpoch: Long = 0L
    private val saveMutex = Mutex()

    private fun activeEngine(): GameEngine? = when {
        adventureController == null -> engine
        _appScreenMode.value == AppScreenMode.TRAINING -> trainingEngine
        _appScreenMode.value == AppScreenMode.ADVENTURE -> engine
        else -> null
    }

    init {
        soundPlayer?.setVolume(_userSettings.value.sfxVolume)
        hapticPlayer?.setEnabled(_userSettings.value.vibrationEnabled)
        bootstrapAndObserve()
    }

    fun setGameplayForegrounded(foregrounded: Boolean) {
        val wasForegrounded = isGameplayForegrounded
        isGameplayForegrounded = foregrounded
        resetSimulationTimingBaseline = true
        if (!foregrounded) {
            clearMoveInput()
            if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
                adventureController?.onAppSuspended()
            }
        } else if (!wasForegrounded) {
            if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
                adventureController?.onAppForegrounded()
            }
            // Timing baseline reset ensures zero elapsed background time is simulated on resume.
            resetSimulationTimingBaseline = true
        }
    }

    private fun bootstrapAndObserve() {
        val controller = adventureController
        if (controller != null) {
            viewModelScope.launch {
                _loadState.value = CampaignLoadState.Loading
                controller.loadOrRefresh()
                // Production Room v2 entry never creates, converts, or overwrites legacy campaigns.
                val neutralPlaceholder = CampaignSave(
                    id = CampaignRepository.PRIMARY_CAMPAIGN_ID,
                    heroName = defaultHeroName,
                    currentZoneId = OpeningAdventureRoom.ROOM_ID,
                    discoveredZones = listOf(OpeningAdventureRoom.ROOM_ID)
                )
                latestSave = neutralPlaceholder
                _loadState.value = CampaignLoadState.Ready(neutralPlaceholder)
                startSimulationLoop()
            }
            return
        }

        viewModelScope.launch {
            _loadState.value = CampaignLoadState.Loading
            val ensured = repository.ensurePrimarySave(defaultHeroName)
            if (ensured.isFailure) {
                val err = ensured.exceptionOrNull()
                _loadState.value = CampaignLoadState.Error(
                    err?.localizedMessage ?: "Unable to initialize local campaign save."
                )
                return@launch
            }
            val initialSave = ensured.getOrThrow()
            onSaveUpdated(initialSave)
            startSimulationLoop()

            repository.observePrimarySave()
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing local campaign save", error)
                    postStatusMessage(error.localizedMessage ?: "Local save observation failed.")
                }
                .collect { saved ->
                    if (saved != null) {
                        onSaveUpdated(saved)
                    }
                }
        }
    }

    private fun onSaveUpdated(incoming: CampaignSave) {
        latestSave = incoming
        _loadState.value = CampaignLoadState.Ready(incoming)
        val currentEngine = engine
        if (currentEngine == null) {
            val created = GameEngine(
                initialSave = incoming,
                zoneRegistry = zoneRegistry,
                initialDebugTrainingRoomEnabled = debugTrainingRoomEnabled
            ).apply {
                setKitingAutoAim(_userSettings.value.kitingAutoAim)
            }
            engine = created
            _worldFrame.value = created.snapshot()
        } else {
            currentEngine.syncFromSave(incoming)
        }
    }

    // ---- Production Room v2 Adventure & Isolated Training Grounds controls ----

    fun startNewAdventure() {
        val controller = adventureController ?: return
        viewModelScope.launch {
            val result = controller.beginNewAdventureFlow(
                defaultHeroName = defaultHeroName,
                startingResume = OpeningAdventureRoom.defaultStartingResume()
            )
            if (result is AdventureSessionEventResult.Saved) {
                enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
            } else if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
            } else if (result is AdventureSessionEventResult.Rejected) {
                postStatusMessage(result.reason)
            }
        }
    }

    fun advanceAdventureOverwriteStep() {
        adventureController?.advanceOverwriteConfirmation()
    }

    fun cancelAdventureOverwrite() {
        adventureController?.cancelOverwriteConfirmation()
    }

    fun confirmFinalNewAdventureReplacement() {
        val controller = adventureController ?: return
        viewModelScope.launch {
            val result = controller.confirmFinalNewAdventureReplacement(
                heroName = defaultHeroName,
                startingResume = OpeningAdventureRoom.defaultStartingResume()
            )
            if (result is AdventureSessionEventResult.Saved) {
                enterAdventureFromRecord(result.record.permanentState, result.record.resumeState)
            } else if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
            } else if (result is AdventureSessionEventResult.Rejected) {
                postStatusMessage(result.reason)
            }
        }
    }

    fun continueAdventure() {
        val controller = adventureController ?: return
        viewModelScope.launch {
            val plan = controller.continueAdventure() ?: return@launch
            enterAdventureFromRecord(plan.permanentState, plan.resumeState)
        }
    }

    private fun enterAdventureFromRecord(
        permanentState: com.example.data.AdventurePermanentState,
        resumeState: com.example.data.AdventureResumeState
    ) {
        trainingEngine = null
        val freshEngine = GameEngine(
            initialSave = CampaignSave(
                id = CampaignRepository.PRIMARY_CAMPAIGN_ID,
                heroName = permanentState.heroName,
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                discoveredZones = listOf(resumeState.roomId)
            ),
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
        val controller = adventureController ?: return
        viewModelScope.launch {
            val result = controller.saveManually()
            if (result is AdventureSessionEventResult.RejectedEligibility) {
                postStatusMessage(result.reason)
            } else if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
            }
        }
    }

    fun retryAdventureSave() {
        val controller = adventureController ?: return
        viewModelScope.launch {
            val result = controller.retryFailedSave()
            if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
            }
        }
    }

    fun requestQuitAdventureToTitle() {
        val controller = adventureController ?: run {
            _appScreenMode.value = AppScreenMode.TITLE
            return
        }
        controller.requestQuitToTitle()
        if (!controller.uiState.value.isInAdventure) {
            finalizeReturnToTitleFromAdventure()
        }
    }

    fun saveAndQuitAdventureToTitle() {
        val controller = adventureController ?: return
        viewModelScope.launch {
            val result = controller.saveAndQuitToTitle()
            if (result is AdventureSessionEventResult.Saved) {
                finalizeReturnToTitleFromAdventure()
            } else if (result is AdventureSessionEventResult.Failed) {
                postStatusMessage(result.reason)
            } else if (result is AdventureSessionEventResult.RejectedEligibility) {
                postStatusMessage(result.reason)
            }
        }
    }

    fun confirmQuitAdventureWithoutSaving() {
        adventureController?.confirmQuitWithoutSaving()
        finalizeReturnToTitleFromAdventure()
    }

    fun cancelAdventureQuitWarning() {
        adventureController?.cancelQuitWarning()
    }

    fun confirmExplicitAdventureResume() {
        adventureController?.confirmExplicitResume()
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
            adventureController?.loadOrRefresh()
        }
    }

    fun launchStandaloneTrainingGrounds() {
        if (!BuildConfig.DEBUG) return
        // Completely isolated ephemeral GameEngine — never touches AdventureRepository or CampaignRepository.
        val sandbox = GameEngine(
            initialSave = CampaignSave(
                id = "DEBUG_TRAINING_ONLY",
                heroName = "Trainer",
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                discoveredZones = listOf(DebugTrainingRoom.ZONE_ID)
            ),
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
        val controller = adventureController ?: return
        val frame = active.snapshot()
        controller.updateSafetyContext(
            com.example.game.adventure.AdventureSafetyContext(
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
            var shardFlushTimer = 0f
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
                    adventureController?.uiState?.value?.isSimulationFrozen == true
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
                        val controller = adventureController
                        if (controller != null) {
                            controller.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                            val workingHp = controller.uiState.value.workingPermanentState?.actualHp
                            if (workingHp != null && workingHp != snap.trainingPlayerHp.toLong()) {
                                controller.mutateWorkingPermanentState { it.copy(actualHp = snap.trainingPlayerHp.toLong()) }
                            }
                            updateAdventureSafetySnapshot(activeEng)
                        }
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
                    } else {
                        if (events.isNotEmpty()) {
                            handleEngineEvents(events)
                        }
                        shardFlushTimer += dt
                        if (shardFlushTimer >= 4.0f && pendingShardsBuffer > 0) {
                            shardFlushTimer = 0f
                            flushPendingShards()
                        }
                    }
                } else {
                    if (currentMode == AppScreenMode.ADVENTURE && isGameplayForegrounded && !adventureFrozen) {
                        // Dialogue and ordinary menus count toward active adventure playtime.
                        adventureController?.tickPlaytime((dt * 1000f).toLong().coerceAtLeast(1L))
                    }
                    hasActiveIntervalBaseline = false
                    lastNs = System.nanoTime()
                }
                delay(16L)
            }
        }
    }

    private fun handleEngineEvents(events: List<EngineEvent>) {
        events.forEach { event ->
            when (event) {
                is EngineEvent.SoundTriggered -> {
                    soundPlayer?.play(event.sound)
                }

                is EngineEvent.ShardsEarned -> {
                    pendingShardsBuffer += event.amount
                }

                is EngineEvent.ZoneChanged -> {
                    if (event.newZone == DebugTrainingRoom.ZONE_ID) return@forEach
                    val save = latestSave ?: return@forEach
                    val flushed = pendingShardsBuffer
                    pendingShardsBuffer = 0
                    val updated = save.copy(
                        currentZoneId = event.newZone,
                        aetherShards = save.aetherShards + flushed,
                        discoveredZones = (save.discoveredZones + event.newZone).distinct()
                    )
                    persistProgress(updated)
                }

                is EngineEvent.BossDefeated -> {
                    val save = latestSave ?: return@forEach
                    val flushed = pendingShardsBuffer
                    pendingShardsBuffer = 0
                    val updatedSigils = if (event.rewardSigil != null) {
                        (save.unlockedSigils + event.rewardSigil.name).distinct()
                    } else {
                        save.unlockedSigils
                    }
                    val updated = save.copy(
                        aetherShards = save.aetherShards + flushed,
                        unlockedSigils = updatedSigils,
                        defeatedBosses = (save.defeatedBosses + event.bossId).distinct(),
                        campaignCompleted = save.campaignCompleted || event.isFinalSovereign
                    )
                    persistProgress(updated)
                    engine?.syncFromSave(updated)
                    _worldFrame.value = engine?.snapshot()
                    if (event.isFinalSovereign) {
                        openModal(GameModal.EpilogueVictory)
                    }
                }

                is EngineEvent.PlayerDefeated -> {
                    val save = latestSave ?: return@forEach
                    val flushed = pendingShardsBuffer
                    pendingShardsBuffer = 0
                    val updated = save.copy(
                        currentZoneId = event.returnedToZone,
                        aetherShards = save.aetherShards + flushed,
                        defeatsCount = save.defeatsCount + 1L
                    )
                    persistProgress(updated)
                }

                is EngineEvent.InteractTriggered -> {
                    handleInteractNode(event.node)
                }

                is EngineEvent.PlayerDamaged -> {
                    hapticPlayer?.trigger(HapticEffect.PLAYER_DAMAGE)
                }

                is EngineEvent.BossDoorLocked -> {
                    hapticPlayer?.trigger(HapticEffect.BOSS_DOOR_LOCKED)
                }

                is EngineEvent.StoneguardBroken,
                is EngineEvent.KnockbackTargetRecorded,
                is EngineEvent.WallImpactOccurred,
                is EngineEvent.WallRecoverySucceeded,
                is EngineEvent.AttackInterrupted -> Unit
            }
        }
    }

    private fun flushPendingShards() {
        val save = latestSave ?: return
        val amount = pendingShardsBuffer
        if (amount <= 0) return
        pendingShardsBuffer = 0
        persistProgress(save.copy(aetherShards = save.aetherShards + amount))
    }

    private fun persistProgress(updated: CampaignSave) {
        val writeEpoch = legacySaveEpoch
        latestSave = updated
        _loadState.value = CampaignLoadState.Ready(updated)
        viewModelScope.launch {
            saveMutex.withLock {
                if (writeEpoch != legacySaveEpoch) return@withLock
                val snapshotToSave = latestSave ?: updated
                val result = repository.saveProgress(snapshotToSave)
                if (result.isFailure) {
                    postStatusMessage(result.exceptionOrNull()?.localizedMessage ?: "Failed to save progress.")
                }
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
            adventureController?.setDialogueOrMenuOpen(true)
        }
    }

    fun setMoveInput(input: Vec2) {
        val active = activeEngine()
        if (_activeModal.value != null ||
            (_appScreenMode.value == AppScreenMode.ADVENTURE &&
                adventureController?.uiState?.value?.isSimulationFrozen == true)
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

    fun castSpell(element: ElementType, tier: SpellTier) {
        if (_appScreenMode.value == AppScreenMode.ADVENTURE) return
        activeEngine()?.castSpell(element, tier)
        _worldFrame.value = activeEngine()?.snapshot()
    }

    fun setDebugTrainingRoomEnabled(enabled: Boolean) {
        debugTrainingRoomEnabled = enabled
        if (adventureController != null) return
        val activeEng = engine ?: return
        if (activeEng.setDebugTrainingRoomEnabled(enabled)) {
            _worldFrame.value = activeEng.snapshot()
        }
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
            InteractableType.SPELLWRIGHT_ALTAR -> {
                flushPendingShards()
                openModal(GameModal.Menu(MenuTab.GRIMOIRE))
            }

            InteractableType.HEARTH_FOUNTAIN -> {
                engine?.healFullAtHearth()
                flushPendingShards()
                _worldFrame.value = engine?.snapshot()
                postStatusMessage("Hearth restored your vitality.")
            }

            InteractableType.MIRROR_PORTAL -> {
                val entered = engine?.tryEnterMirrorPortal() == true
                val frame = engine?.snapshot()
                _worldFrame.value = frame
                if (entered) {
                    val save = latestSave ?: return
                    val flushed = pendingShardsBuffer
                    pendingShardsBuffer = 0
                    val sanctumId = frame?.zone?.id ?: ZoneId.FINAL_SANCTUM.name
                    val updated = save.copy(
                        currentZoneId = sanctumId,
                        aetherShards = save.aetherShards + flushed,
                        discoveredZones = (save.discoveredZones + sanctumId).distinct()
                    )
                    persistProgress(updated)
                }
            }

            InteractableType.TRAINING_CONTROLLER -> {
                openModal(GameModal.TrainingEncounterSelector)
            }

            InteractableType.ELDER_DIALOGUE,
            InteractableType.PYRE_HERMIT,
            InteractableType.LORE_TABLET -> {
                val entry = dialogueRegistry.findByInteractableId(node.id)
                val loreFlag = if (entry != null) entry.loreFlagId else node.loreFlagId
                val title = entry?.title ?: node.dialogueTitle
                val body = entry?.body ?: node.dialogueBody
                val save = latestSave
                if (loreFlag != null && save != null && loreFlag !in save.discoveredLore) {
                    persistProgress(save.copy(discoveredLore = (save.discoveredLore + loreFlag).distinct()))
                }
                openModal(
                    GameModal.Dialogue(
                        title = title,
                        body = body
                    )
                )
            }
        }
    }

    fun selectTrainingEncounter(encounter: TrainingEncounter) {
        val target = if (_appScreenMode.value == AppScreenMode.TRAINING) trainingEngine else engine
        val selected = target?.selectTrainingEncounter(encounter) == true
        if (selected) {
            _worldFrame.value = target.snapshot()
        }
        dismissModal()
    }

    fun selectTrainingCharacterLevel(level: Int) {
        val target = if (_appScreenMode.value == AppScreenMode.TRAINING) trainingEngine else engine
        if (target?.setTrainingCharacterLevelPreset(level) == true) {
            _worldFrame.value = target.snapshot()
        }
    }

    fun selectTrainingAbilityPreset(preset: TrainingAbilityPreset) {
        val target = if (_appScreenMode.value == AppScreenMode.TRAINING) trainingEngine else engine
        if (target?.setTrainingAbilityPreset(preset) == true) {
            _worldFrame.value = target.snapshot()
        }
    }

    fun advanceEarthProgressionToPeon() {
        val target = if (_appScreenMode.value == AppScreenMode.TRAINING) trainingEngine else engine
        if (target?.advanceEarthProgressionToPeon() == true) {
            _worldFrame.value = target.snapshot()
            dismissModal()
        }
    }

    fun spawnEarthProgressionPracticeTarget() {
        val target = if (_appScreenMode.value == AppScreenMode.TRAINING) trainingEngine else engine
        if (target?.spawnEarthProgressionPracticeTarget() == true) {
            _worldFrame.value = target.snapshot()
            dismissModal()
        }
    }

    fun setSyntheticEarthMaceOwned(owned: Boolean) {
        if (!BuildConfig.DEBUG) return
        val activeEng = activeEngine() ?: return
        val result = activeEng.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, owned)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun equipEarthMace() {
        if (!BuildConfig.DEBUG) return
        val activeEng = activeEngine() ?: return
        val result = activeEng.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun unequipWeapon() {
        if (!BuildConfig.DEBUG) return
        val activeEng = activeEngine() ?: return
        val result = activeEng.unequipSlot(EquipmentSlot.WEAPON)
        _worldFrame.value = activeEng.snapshot()
        if (!result.allowed && !result.reason.isNullOrBlank()) {
            postStatusMessage(result.reason)
        }
    }

    fun openMenu(initialTab: MenuTab = MenuTab.COMPASS) {
        if (adventureController != null && _appScreenMode.value == AppScreenMode.TITLE) return
        if (adventureController == null) {
            flushPendingShards()
        }
        openModal(GameModal.Menu(initialTab))
    }

    fun dismissModal() {
        _activeModal.value = null
        if (_appScreenMode.value == AppScreenMode.ADVENTURE) {
            adventureController?.setDialogueOrMenuOpen(false)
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

    fun recordBillingEntitlement(
        supporterPassOwned: Boolean,
        tipIncrement: Int,
        statusNotice: String?
    ) {
        val current = _userSettings.value
        val updated = current.copy(
            supporterPassOwned = current.supporterPassOwned || supporterPassOwned,
            tipsCount = (current.tipsCount + tipIncrement.coerceAtLeast(0)).coerceAtLeast(0)
        )
        if (updated != current) {
            _userSettings.value = updated
            settingsStore?.save(updated)
        }
        if (!statusNotice.isNullOrBlank()) {
            postStatusMessage(statusNotice)
        }
    }

    fun upgradeCostForRank(currentRank: Int): Int = 20 + (currentRank * 15)

    fun purchaseUpgrade(stat: UpgradeStat) {
        val save = latestSave ?: return
        val currentRank = when (stat) {
            UpgradeStat.VITAL -> save.vitalRank.toInt()
            UpgradeStat.HASTE -> save.hasteRank.toInt()
            UpgradeStat.POWER -> save.powerRank.toInt()
        }
        if (currentRank >= 10) {
            postStatusMessage("${stat.label} is already at maximum rank.")
            return
        }
        val cost = upgradeCostForRank(currentRank)
        if (save.aetherShards < cost) {
            postStatusMessage("Need $cost Shards for ${stat.label} Rank ${currentRank + 1}.")
            return
        }
        val updated = when (stat) {
            UpgradeStat.VITAL -> save.copy(aetherShards = save.aetherShards - cost, vitalRank = save.vitalRank + 1L)
            UpgradeStat.HASTE -> save.copy(aetherShards = save.aetherShards - cost, hasteRank = save.hasteRank + 1L)
            UpgradeStat.POWER -> save.copy(aetherShards = save.aetherShards - cost, powerRank = save.powerRank + 1L)
        }
        val writeEpoch = legacySaveEpoch
        latestSave = updated
        _loadState.value = CampaignLoadState.Ready(updated)
        engine?.syncFromSave(updated)
        _worldFrame.value = engine?.snapshot()

        viewModelScope.launch {
            saveMutex.withLock {
                if (writeEpoch != legacySaveEpoch) return@withLock
                val snapshotToSave = latestSave ?: updated
                val result = repository.saveUpgrades(snapshotToSave)
                if (result.isFailure) {
                    postStatusMessage(result.exceptionOrNull()?.localizedMessage ?: "Upgrade save failed.")
                }
            }
        }
    }

    fun zoneById(zoneId: String): ZoneDefinition? = zoneRegistry.findById(zoneId)

    fun zoneTitle(zoneId: String): String = zoneRegistry.findById(zoneId)?.title ?: zoneId

    fun zoneTitle(zoneId: ZoneId): String = zoneTitle(zoneId.name)

    fun fastTravelTo(zoneId: String) {
        val save = latestSave ?: return
        val targetZone = zoneRegistry.findById(zoneId)
        if (targetZone == null) {
            postStatusMessage("Compass destination '$zoneId' is unavailable.")
            return
        }
        if (zoneId != ZoneId.TOWN_HAVEN.name && zoneId !in save.discoveredZones) {
            postStatusMessage("Explore ${targetZone.title} on foot first to attune its compass node.")
            return
        }
        engine?.warpToZone(zoneId)
        _activeModal.value = null
        val updated = save.copy(currentZoneId = zoneId)
        persistProgress(updated)
        _worldFrame.value = engine?.snapshot()
    }

    fun fastTravelTo(zoneId: ZoneId) = fastTravelTo(zoneId.name)

    fun resetCampaign() {
        val resetEpoch = ++legacySaveEpoch
        viewModelScope.launch {
            saveMutex.withLock {
                if (resetEpoch != legacySaveEpoch) return@withLock
                val result = repository.resetCampaign(defaultHeroName)
                if (result.isSuccess) {
                    pendingShardsBuffer = 0
                    val fresh = CampaignSave(
                        id = CampaignRepository.PRIMARY_CAMPAIGN_ID,
                        heroName = defaultHeroName,
                        currentZoneId = ZoneId.TOWN_HAVEN.name,
                        discoveredZones = listOf(ZoneId.TOWN_HAVEN.name)
                    )
                    latestSave = fresh
                    _loadState.value = CampaignLoadState.Ready(fresh)
                    engine = GameEngine(
                        initialSave = fresh,
                        zoneRegistry = zoneRegistry,
                        initialDebugTrainingRoomEnabled = debugTrainingRoomEnabled
                    ).apply {
                        setKitingAutoAim(_userSettings.value.kitingAutoAim)
                    }
                    _worldFrame.value = engine?.snapshot()
                    _activeModal.value = null
                    postStatusMessage("A new journey begins at Havenreach Square.")
                } else {
                    postStatusMessage(result.exceptionOrNull()?.localizedMessage ?: "Could not reset campaign.")
                }
            }
        }
    }

    fun retryBootstrap() {
        bootstrapAndObserve()
    }

    private companion object {
        const val TAG = "GameViewModel"
    }
}
