package com.example.game.adventure

import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRecord
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.game.EnemyEntity
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentPermissionEvaluator
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.PermanentCharacterStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * Shared safety snapshot used for manual save and Return Home eligibility checks.
 */
data class AdventureSafetyContext(
    val enemies: List<EnemyEntity> = emptyList(),
    val allowTrainingDummyException: Boolean = false,
    val isEncounterWaveLocked: Boolean = false,
    val isAttackCommitted: Boolean = false,
    val isDisplacementUnresolved: Boolean = false,
    val isEncounterLocked: Boolean = false,
    val isDefeated: Boolean = false,
    val isDefeatPending: Boolean = false
)

/**
 * Reuses [EquipmentPermissionEvaluator] so manual saving and equipment swapping share
 * one consistent safety definition while adding encounter-lock and defeat-resolution checks.
 */
object AdventureSaveEligibility {
    fun evaluateManualSave(context: AdventureSafetyContext): EquipmentChangePermission {
        if (context.isDefeated || context.isDefeatPending) {
            return EquipmentChangePermission(false, "Cannot save while defeat is unresolved.")
        }
        val equipmentCheck = EquipmentPermissionEvaluator.evaluate(
            enemies = context.enemies,
            allowTrainingDummyException = context.allowTrainingDummyException,
            isEncounterWaveLocked = context.isEncounterWaveLocked,
            isAttackCommitted = context.isAttackCommitted,
            isDisplacementUnresolved = context.isDisplacementUnresolved,
            isDefeated = context.isDefeated
        )
        if (!equipmentCheck.allowed) {
            return equipmentCheck
        }
        if (context.isEncounterLocked) {
            return EquipmentChangePermission(false, "Cannot save during a locked encounter.")
        }
        return EquipmentChangePermission.ALLOWED
    }
}

/**
 * Reusable Return Home eligibility policy including the initial Hometown arrival gate.
 * Does not create or assume Hometown content exists yet.
 */
object ReturnHomeEligibility {
    fun evaluate(
        hasArrivedAtHometown: Boolean,
        isAlreadyInHometown: Boolean,
        safetyContext: AdventureSafetyContext
    ): EquipmentChangePermission {
        if (!hasArrivedAtHometown) {
            return EquipmentChangePermission(false, "Reach Hometown first to unlock Return Home.")
        }
        if (isAlreadyInHometown) {
            return EquipmentChangePermission(false, "Already in Hometown.")
        }
        val safeCheck = AdventureSaveEligibility.evaluateManualSave(safetyContext)
        if (!safeCheck.allowed) {
            return EquipmentChangePermission(false, safeCheck.reason ?: "Return Home unavailable right now.")
        }
        return EquipmentChangePermission.ALLOWED
    }
}

enum class SaveIndicatorState {
    IDLE,
    SAVING,
    SAVED_BRIEF,
    FAILED
}

enum class OverwriteConfirmationStep {
    NONE,
    STEP_1_SUMMARY,
    STEP_2_FINAL
}

/**
 * Summary displayed ONLY inside the first New Adventure overwrite confirmation dialog.
 * Never rendered on the ordinary title screen.
 */
data class AdventureOverwriteSummary(
    val heroName: String,
    val characterLevel: Int,
    val locationLabel: String,
    val activePlaytimeMs: Long,
    val crystalCount: Int
) {
    val activePlaytimeFormatted: String
        get() = formatPlaytime(activePlaytimeMs)

    companion object {
        fun fromRecord(
            record: AdventureRecord,
            roomLabelResolver: (String) -> String = { it }
        ): AdventureOverwriteSummary = AdventureOverwriteSummary(
            heroName = record.permanentState.heroName,
            characterLevel = ExperienceCurve.levelForXpUnits(record.permanentState.characterXpUnits),
            locationLabel = roomLabelResolver(record.resumeState.roomId),
            activePlaytimeMs = record.permanentState.activePlaytimeMs,
            crystalCount = record.permanentState.collectedCharms.size
        )

        fun formatPlaytime(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
            }
        }
    }
}

/**
 * Explicit cold-restore contract describing the restored persistent state and cleared
 * transient combat state after process termination or Continue.
 */
data class ColdRestorePlan(
    val adventureId: String,
    val saveRevision: Long,
    val instanceId: String,
    val permanentState: AdventurePermanentState,
    val resumeState: AdventureResumeState,
    val restoredActualHp: Long,
    val restartedFromEncounterEntry: Boolean,
    val transientAttacksCleared: Boolean = true,
    val transientProjectilesCleared: Boolean = true,
    val transientCooldownsCleared: Boolean = true,
    val transientEffectsCleared: Boolean = true,
    val transientDisplacementCleared: Boolean = true,
    val transientDamageLedgersCleared: Boolean = true
)

enum class DefeatEncounterKind {
    STANDARD,
    OPENING_EXEMPT,
    OPTIONAL_SECRET_BOSS_EXEMPT
}

data class DefeatResolutionOutcome(
    val eventKey: String,
    val applied: Boolean,
    val encounterKind: DefeatEncounterKind,
    val carriedAesBefore: Long,
    val carriedAesLost: Long,
    val carriedAesAfter: Long,
    val storedAesProtected: Long,
    val naniDefeatSupplyEligible: Boolean,
    val restoredHp: Long,
    val retryResumeState: AdventureResumeState
)

/**
 * Reusable exact-integer defeat recovery policy:
 * - Penalty = floor(carriedAes * 0.30) using overflow-safe integer arithmetic.
 * - Stored Aes is always protected.
 * - Opening and optional secret boss encounters are exempt from penalty.
 * - Retains progression, training, equipment, charms, permanent rewards, and consumed inventory.
 * - Sets nonstacking Nani defeat supply eligibility on non-exempt defeats.
 * - Restores full HP at the Retry Checkpoint and clears current-section ordinary defeated
 *   placements while preserving permanent victories and other sections.
 */
object DefeatRecoveryCalculator {
    /** Maximum FIFO-retained defeat event IDs to keep persisted JSON compact. */
    const val MAX_RESOLVED_DEFEAT_EVENT_IDS: Int = 16

    fun calculatePenalty(carriedAes: Long, encounterKind: DefeatEncounterKind): Long {
        if (encounterKind != DefeatEncounterKind.STANDARD || carriedAes <= 0L) return 0L
        return (carriedAes / 10L) * 3L + ((carriedAes % 10L) * 3L) / 10L
    }

    /**
     * Resolves full recovery Max HP from current approved permanent stats (effective character
     * level, earned monster training ranks, and optional crystal charm bonuses), never falling
     * below the persisted level-up baseline snapshot.
     */
    fun resolveCurrentMaxHpWhole(
        permanentState: AdventurePermanentState,
        charmBonuses: CharacterCharmBonuses = CharacterCharmBonuses.NONE
    ): Long {
        val snapshot = permanentState.levelUpSnapshot.toDomain()
        val effectiveLevel = maxOf(
            snapshot.characterLevel,
            ExperienceCurve.levelForXpUnits(permanentState.characterXpUnits)
        )
        val computedStats = CharacterStatsCalculator.calculate(
            characterLevel = effectiveLevel,
            trainingRanks = permanentState.training.toDomain().toCharacterTrainingRanks(),
            charmBonuses = charmBonuses
        )
        return maxOf(snapshot.maxHpWhole, computedStats.maxHpWhole)
    }

    fun applyDefeat(
        eventKey: String,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        encounterKind: DefeatEncounterKind = DefeatEncounterKind.STANDARD,
        retryCheckpointResume: AdventureResumeState? = null,
        currentSectionOrdinaryPlacementIds: Set<String>? = null,
        resolvedPermanentStats: PermanentCharacterStats? = null,
        charmBonuses: CharacterCharmBonuses = CharacterCharmBonuses.NONE
    ): Pair<AdventurePermanentState, DefeatResolutionOutcome> {
        val penalty = calculatePenalty(permanentState.carriedAes, encounterKind)
        val remainingAes = (permanentState.carriedAes - penalty).coerceAtLeast(0L)
        val nextNaniEligible = permanentState.naniDefeatSupplyEligible ||
            encounterKind == DefeatEncounterKind.STANDARD
        val fullHp = resolvedPermanentStats?.maxHpWhole
            ?: resolveCurrentMaxHpWhole(permanentState, charmBonuses)
        val targetBase = retryCheckpointResume ?: resumeState
        val combinedDefeatedPlacements = LinkedHashSet<String>(
            resumeState.defeatedEnemyPlacementIds.size + targetBase.defeatedEnemyPlacementIds.size
        ).apply {
            addAll(targetBase.defeatedEnemyPlacementIds)
            addAll(resumeState.defeatedEnemyPlacementIds)
        }
        val preservedPlacements = combinedDefeatedPlacements.filterTo(LinkedHashSet()) { id ->
            id in permanentState.permanentVictoryIds ||
                (currentSectionOrdinaryPlacementIds != null && id !in currentSectionOrdinaryPlacementIds)
        }
        val retryResume = targetBase.copy(
            defeatedEnemyPlacementIds = preservedPlacements,
            checkpointId = targetBase.checkpointId ?: resumeState.checkpointId
        )
        val boundedDefeatIds = LinkedHashSet<String>(permanentState.resolvedDefeatEventIds.size + 1).apply {
            addAll(permanentState.resolvedDefeatEventIds)
            remove(eventKey)
            add(eventKey)
        }
        while (boundedDefeatIds.size > MAX_RESOLVED_DEFEAT_EVENT_IDS) {
            val iterator = boundedDefeatIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        val nextPerm = permanentState.copy(
            actualHp = fullHp,
            carriedAes = remainingAes,
            naniDefeatSupplyEligible = nextNaniEligible,
            resolvedDefeatEventIds = boundedDefeatIds
        )
        val outcome = DefeatResolutionOutcome(
            eventKey = eventKey,
            applied = true,
            encounterKind = encounterKind,
            carriedAesBefore = permanentState.carriedAes,
            carriedAesLost = penalty,
            carriedAesAfter = remainingAes,
            storedAesProtected = permanentState.storedAes,
            naniDefeatSupplyEligible = nextNaniEligible,
            restoredHp = fullHp,
            retryResumeState = retryResume
        )
        return nextPerm to outcome
    }
}

enum class AdventureSaveOperationKind {
    CREATE_INITIAL,
    REPLACE,
    ENTER_ROOM,
    MANUAL_SAVE,
    MAJOR_REWARD,
    COMPLETED_ENCOUNTER,
    DEFEAT_RECOVERY
}

sealed interface AdventureSessionEventResult {
    data class Saved(
        val record: AdventureRecord,
        val operationKind: AdventureSaveOperationKind? = null
    ) : AdventureSessionEventResult
    data class DuplicateIgnored(val eventKey: String) : AdventureSessionEventResult
    data class RejectedEligibility(val reason: String) : AdventureSessionEventResult
    data class Failed(val reason: String) : AdventureSessionEventResult
    data class Rejected(val reason: String) : AdventureSessionEventResult
}

data class AdventureSessionUiState(
    val loadState: AdventureLoadState = AdventureLoadState.Empty,
    val hasExistingAdventure: Boolean = false,
    val currentRecord: AdventureRecord? = null,
    val workingPermanentState: AdventurePermanentState? = null,
    val workingResumeState: AdventureResumeState? = null,
    val isInAdventure: Boolean = false,
    val isAppBackgrounded: Boolean = false,
    val isDedicatedPauseActive: Boolean = false,
    val isExplicitResumeRequired: Boolean = false,
    val isDialogueOrMenuOpen: Boolean = false,
    val saveIndicatorState: SaveIndicatorState = SaveIndicatorState.IDLE,
    val lastSaveFailureMessage: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val activePlaytimeMs: Long = 0L,
    val showUnsavedQuitWarning: Boolean = false,
    val overwriteStep: OverwriteConfirmationStep = OverwriteConfirmationStep.NONE,
    val overwriteSummary: AdventureOverwriteSummary? = null,
    val canManualSave: EquipmentChangePermission = EquipmentChangePermission.ALLOWED,
    val canReturnHome: EquipmentChangePermission = EquipmentChangePermission(
        false,
        "Reach Hometown first to unlock Return Home."
    ),
    val lastRestoredPlan: ColdRestorePlan? = null,
    val activeEncounterEntrySnapshot: AdventureResumeState? = null,
    val activeEncounterEntryActualHp: Long? = null,
    val lastNotice: String? = null,
    val isDebugIsolatedProof: Boolean = false
) {
    val isSimulationFrozen: Boolean
        get() = !isInAdventure || isAppBackgrounded || isDedicatedPauseActive || isExplicitResumeRequired

    val shouldCountPlaytime: Boolean
        get() = isInAdventure && !isAppBackgrounded && !isDedicatedPauseActive && !isExplicitResumeRequired
}

/**
 * Authoritative local adventure session controller for Gate A5.2.
 *
 * Guarantees:
 * - Single offline adventure record serialized through [saveMutex] and [AdventureRepository].
 * - Room-entry autosave persists resolved destination room and entrance (no per-frame writes).
 * - Manual saving reuses [EquipmentPermissionEvaluator] rules and preserves retry checkpoints.
 * - Background suspension preserves exact in-memory state, requires explicit Resume on return,
 *   never triggers Resume on ordinary launch, and never overwrites unsafe encounter-entry snapshots.
 * - Playtime counts gameplay, dialogue, and ordinary menus; excludes title, background, and pause.
 * - Cold restore loads saved `actualHp` without automatic healing and clears transient combat state.
 * - Two-step New Adventure confirmation commits replacement atomically only after final step.
 */
class AdventureSessionController(
    private val repository: AdventureRepository,
    private val scope: CoroutineScope,
    private val adventureId: String = AdventureRepository.PRIMARY_ADVENTURE_ID,
    private val roomLabelResolver: (String) -> String = { it },
    private val briefSavedDurationMs: Long = 1800L,
    private val isDebugIsolatedProof: Boolean = false,
    private val minSavingDisplayDurationMs: Long = 750L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class PendingPostCommit(
        val commitGeneration: Long,
        val eventKey: String? = null,
        val workingPermanentState: AdventurePermanentState? = null,
        val workingResumeState: AdventureResumeState? = null,
        val clearEncounterLock: Boolean = false,
        val clearDefeatFlags: Boolean = false,
        val noticeOnSuccess: String? = null
    )

    private val _uiState = MutableStateFlow(
        AdventureSessionUiState(isDebugIsolatedProof = isDebugIsolatedProof)
    )
    val uiState: StateFlow<AdventureSessionUiState> = _uiState.asStateFlow()

    private val saveMutex = Mutex()
    private val completedEventKeys = mutableSetOf<String>()
    private val inFlightEventKeys = mutableSetOf<String>()
    private var safetyContext = AdventureSafetyContext()
    private var hasArrivedAtHometown = false
    private var isInHometown = false
    private var activeEncounterLocked = false
    private var activeEncounterEntryActualHp: Long? = null
    private data class PendingOperation(
        val pendingWrite: com.example.data.PendingAdventureWrite,
        val kind: AdventureSaveOperationKind,
        val resetSessionOnSuccess: Boolean,
        val postCommit: PendingPostCommit
    )

    private var saveGeneration: Long = 0L
    private var savingShownAtMs: Long = 0L
    private var pendingOperation: PendingOperation? = null
    private var pendingBriefClearJob: Job? = null
    private var timingBaselineResetPending = false
    private var pendingPlaytimeMs: Long = 0L

    private fun flushPendingPlaytime() {
        val delta = pendingPlaytimeMs
        if (delta <= 0L) return
        pendingPlaytimeMs = 0L
        _uiState.update { state -> state.copy(activePlaytimeMs = state.activePlaytimeMs + delta) }
    }

    val consumeTimingBaselineReset: Boolean
        get() {
            val pending = timingBaselineResetPending
            timingBaselineResetPending = false
            return pending
        }

    private fun effectiveSafetyContext(raw: AdventureSafetyContext = safetyContext): AdventureSafetyContext =
        raw.copy(isEncounterLocked = raw.isEncounterLocked || activeEncounterLocked)

    suspend fun loadOrRefresh(): AdventureLoadState {
        val loaded = repository.loadAdventure(adventureId)
        if (loaded is AdventureLoadState.Loaded) {
            hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in loaded.record.permanentState.progressionIds
            if (_uiState.value.isInAdventure) flushPendingPlaytime() else pendingPlaytimeMs = 0L
        } else if (loaded is AdventureLoadState.Empty) {
            hasArrivedAtHometown = false
            isInHometown = false
            pendingPlaytimeMs = 0L
        }
        _uiState.update { state ->
            when (loaded) {
                is AdventureLoadState.Loaded -> state.copy(
                    loadState = loaded,
                    hasExistingAdventure = true,
                    currentRecord = loaded.record,
                    activePlaytimeMs = if (state.isInAdventure) state.activePlaytimeMs else loaded.record.permanentState.activePlaytimeMs,
                    canManualSave = AdventureSaveEligibility.evaluateManualSave(effectiveSafetyContext()),
                    canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effectiveSafetyContext())
                )
                AdventureLoadState.Empty -> state.copy(
                    loadState = loaded,
                    hasExistingAdventure = false,
                    currentRecord = null,
                    activePlaytimeMs = 0L
                )
                is AdventureLoadState.UnsupportedVersion,
                is AdventureLoadState.Corrupt,
                is AdventureLoadState.Error -> state.copy(
                    loadState = loaded,
                    hasExistingAdventure = loaded !is AdventureLoadState.Error,
                    lastSaveFailureMessage = when (loaded) {
                        is AdventureLoadState.UnsupportedVersion ->
                            "Saved adventure uses unsupported format v${loaded.payloadFormatVersion}. Existing save was preserved."
                        is AdventureLoadState.Corrupt ->
                            "Saved adventure could not be read: ${loaded.reason}"
                        is AdventureLoadState.Error -> loaded.message
                    }
                )
            }
        }
        return loaded
    }

    /**
     * Continues from the latest valid persisted record into an active session.
     * Restores exact `actualHp` without healing and clears all transient combat state.
     * Unfinished locked encounters restart from their entry snapshot without defeat penalties.
     */
    suspend fun continueAdventure(
        unfinishedLockedEncounterEntry: AdventureResumeState? = null,
        unfinishedLockedEncounterEntryHp: Long? = null,
        isRoomHometown: Boolean = false
    ): ColdRestorePlan? {
        val currentLoaded = repository.loadAdventure(adventureId)
        val record = (currentLoaded as? AdventureLoadState.Loaded)?.record ?: run {
            _uiState.update { it.copy(loadState = currentLoaded) }
            return null
        }

        val restartedFromEntry = unfinishedLockedEncounterEntry != null
        val targetResume = unfinishedLockedEncounterEntry ?: record.resumeState
        val restoredActualHp = if (restartedFromEntry && unfinishedLockedEncounterEntryHp != null) {
            unfinishedLockedEncounterEntryHp.coerceAtLeast(1L)
        } else {
            record.permanentState.actualHp
        }
        if (!restartedFromEntry && restoredActualHp <= 0L) {
            val reason = "Cannot continue an ordinary save with 0 HP. Existing save was preserved."
            _uiState.update {
                it.copy(
                    loadState = currentLoaded,
                    hasExistingAdventure = true,
                    currentRecord = record,
                    lastSaveFailureMessage = reason,
                    lastNotice = reason
                )
            }
            return null
        }
        val restoredPermanent = record.permanentState.copy(actualHp = restoredActualHp)
        val plan = ColdRestorePlan(
            adventureId = record.adventureId,
            saveRevision = record.saveRevision,
            instanceId = record.instanceId,
            permanentState = restoredPermanent,
            resumeState = targetResume,
            restoredActualHp = restoredActualHp,
            restartedFromEncounterEntry = restartedFromEntry
        )
        completedEventKeys.clear()
        inFlightEventKeys.clear()
        completedEventKeys += record.permanentState.permanentVictoryIds
        completedEventKeys += record.permanentState.resolvedDefeatEventIds
        pendingOperation = null
        hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in record.permanentState.progressionIds
        isInHometown = isRoomHometown
        activeEncounterLocked = restartedFromEntry
        activeEncounterEntryActualHp = if (restartedFromEntry) restoredActualHp else null
        safetyContext = AdventureSafetyContext(isEncounterLocked = restartedFromEntry)
        val effectiveSafety = effectiveSafetyContext()
        timingBaselineResetPending = true
        pendingPlaytimeMs = 0L

        _uiState.update {
            it.copy(
                loadState = currentLoaded,
                hasExistingAdventure = true,
                currentRecord = record,
                workingPermanentState = restoredPermanent,
                workingResumeState = targetResume,
                isInAdventure = true,
                isAppBackgrounded = false,
                isDedicatedPauseActive = false,
                isExplicitResumeRequired = false,
                isDialogueOrMenuOpen = false,
                hasUnsavedChanges = false,
                showUnsavedQuitWarning = false,
                overwriteStep = OverwriteConfirmationStep.NONE,
                overwriteSummary = null,
                activePlaytimeMs = record.permanentState.activePlaytimeMs,
                lastRestoredPlan = plan,
                activeEncounterEntrySnapshot = if (restartedFromEntry) targetResume else null,
                activeEncounterEntryActualHp = if (restartedFromEntry) restoredActualHp else null,
                canManualSave = AdventureSaveEligibility.evaluateManualSave(effectiveSafety),
                canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effectiveSafety),
                lastNotice = if (restartedFromEntry) {
                    "Restored from encounter entry."
                } else {
                    "Adventure resumed at ${roomLabelResolver(targetResume.roomId)}."
                }
            )
        }
        return plan
    }

    /**
     * Initiates New Adventure flow. If an adventure already exists, requires two
     * explicit confirmations before any replacement occurs.
     */
    suspend fun beginNewAdventureFlow(
        defaultHeroName: String = AdventurePermanentState.DEFAULT_HERO_NAME,
        startingResume: AdventureResumeState = defaultStartingResume(),
        startingCarriedAes: Long = 0L
    ): AdventureSessionEventResult? {
        val state = _uiState.value
        val existingRecord = state.currentRecord
        if (state.hasExistingAdventure && existingRecord != null) {
            _uiState.update {
                it.copy(
                    overwriteStep = OverwriteConfirmationStep.STEP_1_SUMMARY,
                    overwriteSummary = AdventureOverwriteSummary.fromRecord(existingRecord, roomLabelResolver)
                )
            }
            return null
        }
        return createFreshAdventure(defaultHeroName, startingResume, startingCarriedAes)
    }

    fun advanceOverwriteConfirmation() {
        _uiState.update { state ->
            if (state.overwriteStep == OverwriteConfirmationStep.STEP_1_SUMMARY) {
                state.copy(overwriteStep = OverwriteConfirmationStep.STEP_2_FINAL)
            } else {
                state
            }
        }
    }

    fun cancelOverwriteConfirmation() {
        _uiState.update {
            it.copy(
                overwriteStep = OverwriteConfirmationStep.NONE,
                overwriteSummary = null
            )
        }
    }

    /**
     * Atomically replaces an existing adventure ONLY when the user has completed both
     * confirmation steps. Preserves the existing valid save on validation or write failure.
     */
    suspend fun confirmFinalNewAdventureReplacement(
        heroName: String = AdventurePermanentState.DEFAULT_HERO_NAME,
        startingResume: AdventureResumeState = defaultStartingResume(),
        startingCarriedAes: Long = 0L
    ): AdventureSessionEventResult {
        val state = _uiState.value
        if (state.overwriteStep != OverwriteConfirmationStep.STEP_2_FINAL) {
            return AdventureSessionEventResult.Rejected("Final confirmation is required before replacing.")
        }
        val expectedRevision = state.currentRecord?.saveRevision
        val freshPermanent = AdventurePermanentState.fresh(heroName).let {
            if (startingCarriedAes > 0L) it.copy(carriedAes = startingCarriedAes) else it
        }
        return commitWrite(
            operationKind = AdventureSaveOperationKind.REPLACE,
            isReplacement = true,
            expectedRevision = expectedRevision,
            expectedInstanceId = null,
            permanent = freshPermanent,
            resume = startingResume,
            resetSessionOnSuccess = true,
            postCommit = PendingPostCommit(commitGeneration = saveGeneration)
        )
    }

    private suspend fun createFreshAdventure(
        heroName: String,
        startingResume: AdventureResumeState,
        startingCarriedAes: Long = 0L
    ): AdventureSessionEventResult {
        val freshPermanent = AdventurePermanentState.fresh(heroName).let {
            if (startingCarriedAes > 0L) it.copy(carriedAes = startingCarriedAes) else it
        }
        return commitWrite(
            operationKind = AdventureSaveOperationKind.CREATE_INITIAL,
            isReplacement = false,
            expectedRevision = null,
            expectedInstanceId = null,
            permanent = freshPermanent,
            resume = startingResume,
            resetSessionOnSuccess = true,
            postCommit = PendingPostCommit(commitGeneration = saveGeneration)
        )
    }

    /**
     * Enters a resolved destination room and autosaves the destination room and entrance.
     * For locked encounters, captures the entry snapshot so suspension or cold restart
     * never overwrites it with partial combat state.
     */
    suspend fun enterRoom(
        dungeonId: String? = null,
        sectionId: String? = null,
        roomId: String,
        entranceId: String? = null,
        visitId: String,
        checkpointId: String? = null,
        isLockedEncounter: Boolean = false,
        markHometownArrived: Boolean = false,
        isRoomHometown: Boolean = false,
        resetVisitDefeats: Boolean? = null
    ): AdventureSessionEventResult {
        flushPendingPlaytime()
        val currentState = _uiState.value
        val workingPerm = currentState.workingPermanentState
            ?: currentState.currentRecord?.permanentState
            ?: return AdventureSessionEventResult.Rejected("No active adventure loaded.")

        val nextProgressionIds = if (markHometownArrived) {
            workingPerm.progressionIds + PROGRESSION_FLAG_HOMETOWN_ARRIVED
        } else {
            workingPerm.progressionIds
        }
        hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in nextProgressionIds
        isInHometown = isRoomHometown
        activeEncounterLocked = isLockedEncounter
        val entryActualHp = if (isLockedEncounter) workingPerm.actualHp else null
        activeEncounterEntryActualHp = entryActualHp

        val currentResume = currentState.workingResumeState ?: currentState.currentRecord?.resumeState
        val preserveDefeats = if (resetVisitDefeats != null) {
            !resetVisitDefeats
        } else {
            currentResume?.visitId == visitId
        }
        val resolvedResume = AdventureResumeState(
            dungeonId = dungeonId,
            sectionId = sectionId,
            roomId = roomId,
            entranceId = entranceId,
            visitId = visitId,
            defeatedEnemyPlacementIds = if (preserveDefeats) {
                currentResume?.defeatedEnemyPlacementIds ?: emptySet()
            } else {
                emptySet()
            },
            checkpointId = checkpointId ?: currentResume?.checkpointId
        )
        val entrySnapshot = if (isLockedEncounter) resolvedResume else null
        val syncedPerm = workingPerm.copy(
            activePlaytimeMs = currentState.activePlaytimeMs,
            progressionIds = nextProgressionIds
        )
        val commitGeneration = ++saveGeneration
        val effectiveSafety = effectiveSafetyContext()
        _uiState.update {
            it.copy(
                workingPermanentState = syncedPerm,
                workingResumeState = resolvedResume,
                activeEncounterEntrySnapshot = entrySnapshot,
                activeEncounterEntryActualHp = entryActualHp,
                hasUnsavedChanges = true,
                canManualSave = AdventureSaveEligibility.evaluateManualSave(effectiveSafety),
                canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effectiveSafety)
            )
        }
        return saveCurrentSnapshotInternal(
            operationKind = AdventureSaveOperationKind.ENTER_ROOM,
            preserveCheckpoint = false,
            commitGeneration = commitGeneration
        )
    }

    /**
     * Records a major permanent reward once (deduplicated by [eventKey]) and saves atomically.
     * Working state and [completedEventKeys] update only after the write commits.
     */
    suspend fun recordMajorReward(
        eventKey: String,
        transform: (AdventurePermanentState) -> AdventurePermanentState
    ): AdventureSessionEventResult {
        if (eventKey in completedEventKeys || !inFlightEventKeys.add(eventKey)) {
            return AdventureSessionEventResult.DuplicateIgnored(eventKey)
        }
        try {
            flushPendingPlaytime()
            val state = _uiState.value
            val record = state.currentRecord
                ?: return AdventureSessionEventResult.Rejected("No persisted adventure exists yet.")
            val basePerm = state.workingPermanentState ?: record.permanentState
            val baseResume = state.workingResumeState ?: record.resumeState
            val updatedPerm = transform(basePerm).copy(activePlaytimeMs = state.activePlaytimeMs)
            val persistedPerm = if (activeEncounterLocked && state.activeEncounterEntrySnapshot != null) {
                updatedPerm.copy(
                    actualHp = activeEncounterEntryActualHp
                        ?: state.activeEncounterEntryActualHp
                        ?: updatedPerm.actualHp
                )
            } else {
                updatedPerm
            }
            val safeResume = if (activeEncounterLocked && state.activeEncounterEntrySnapshot != null) {
                state.activeEncounterEntrySnapshot
            } else {
                baseResume.copy(checkpointId = record.resumeState.checkpointId)
            }
            val commitGeneration = ++saveGeneration
            _uiState.update { it.copy(hasUnsavedChanges = true) }
            return commitWrite(
                operationKind = AdventureSaveOperationKind.MAJOR_REWARD,
                isReplacement = false,
                expectedRevision = record.saveRevision,
                expectedInstanceId = record.instanceId,
                permanent = persistedPerm,
                resume = safeResume,
                resetSessionOnSuccess = false,
                postCommit = PendingPostCommit(
                    commitGeneration = commitGeneration,
                    eventKey = eventKey,
                    workingPermanentState = updatedPerm,
                    workingResumeState = baseResume
                )
            )
        } finally {
            inFlightEventKeys.remove(eventKey)
        }
    }

    /**
     * Records a completed encounter once (deduplicated by [eventKey]), marks defeated
     * placements, clears any locked encounter-entry snapshot, and saves atomically.
     * Working state, locks, and [completedEventKeys] update only after the write commits.
     */
    suspend fun recordCompletedEncounter(
        eventKey: String,
        defeatedPlacementIds: Set<String> = emptySet(),
        permanentTransform: (AdventurePermanentState) -> AdventurePermanentState = { it }
    ): AdventureSessionEventResult {
        if (eventKey in completedEventKeys || !inFlightEventKeys.add(eventKey)) {
            return AdventureSessionEventResult.DuplicateIgnored(eventKey)
        }
        try {
            flushPendingPlaytime()
            val state = _uiState.value
            val record = state.currentRecord
                ?: return AdventureSessionEventResult.Rejected("No persisted adventure exists yet.")
            val basePerm = state.workingPermanentState ?: record.permanentState
            val baseResume = state.workingResumeState ?: record.resumeState
            val updatedPerm = permanentTransform(basePerm).copy(
                activePlaytimeMs = state.activePlaytimeMs,
                permanentVictoryIds = basePerm.permanentVictoryIds + eventKey
            )
            val updatedResume = baseResume.copy(
                defeatedEnemyPlacementIds = baseResume.defeatedEnemyPlacementIds + defeatedPlacementIds
            )
            val commitGeneration = ++saveGeneration
            _uiState.update { it.copy(hasUnsavedChanges = true) }
            return commitWrite(
                operationKind = AdventureSaveOperationKind.COMPLETED_ENCOUNTER,
                isReplacement = false,
                expectedRevision = record.saveRevision,
                expectedInstanceId = record.instanceId,
                permanent = updatedPerm,
                resume = updatedResume,
                resetSessionOnSuccess = false,
                postCommit = PendingPostCommit(
                    commitGeneration = commitGeneration,
                    eventKey = eventKey,
                    workingPermanentState = updatedPerm,
                    workingResumeState = updatedResume,
                    clearEncounterLock = true
                )
            )
        } finally {
            inFlightEventKeys.remove(eventKey)
        }
    }

    /**
     * Atomically resolves a player defeat exactly once per [eventKey]:
     * computes exact integer Aes penalty (respecting exemptions and protecting stored Aes),
     * sets nonstacking Nani supply eligibility, restores full HP from current permanent stats
     * at the Retry Checkpoint, clears current-section ordinary defeated placements (preserving
     * permanent victories and other sections), and persists permanent + resume state in a single
     * transaction. Post-commit cleanup also runs on [retryFailedSave].
     */
    suspend fun resolveDefeat(
        eventKey: String,
        encounterKind: DefeatEncounterKind = DefeatEncounterKind.STANDARD,
        retryCheckpointResume: AdventureResumeState? = null,
        currentSectionOrdinaryPlacementIds: Set<String>? = null,
        resolvedPermanentStats: PermanentCharacterStats? = null,
        charmBonuses: CharacterCharmBonuses = CharacterCharmBonuses.NONE
    ): AdventureSessionEventResult {
        flushPendingPlaytime()
        val state = _uiState.value
        val record = state.currentRecord
            ?: return AdventureSessionEventResult.Rejected("No persisted adventure exists yet.")
        val basePerm = state.workingPermanentState ?: record.permanentState
        val baseResume = state.activeEncounterEntrySnapshot
            ?: state.workingResumeState
            ?: record.resumeState
        if (eventKey in basePerm.resolvedDefeatEventIds || eventKey in completedEventKeys || !inFlightEventKeys.add(eventKey)) {
            return AdventureSessionEventResult.DuplicateIgnored(eventKey)
        }
        try {
            val (updatedPerm, outcome) = DefeatRecoveryCalculator.applyDefeat(
                eventKey = eventKey,
                permanentState = basePerm.copy(activePlaytimeMs = state.activePlaytimeMs),
                resumeState = baseResume,
                encounterKind = encounterKind,
                retryCheckpointResume = retryCheckpointResume,
                currentSectionOrdinaryPlacementIds = currentSectionOrdinaryPlacementIds,
                resolvedPermanentStats = resolvedPermanentStats,
                charmBonuses = charmBonuses
            )
            val commitGeneration = ++saveGeneration
            val notice = if (outcome.carriedAesLost > 0L) {
                "Recovered at retry checkpoint (-${outcome.carriedAesLost} Aes)."
            } else {
                "Recovered at retry checkpoint (no penalty)."
            }
            return commitWrite(
                operationKind = AdventureSaveOperationKind.DEFEAT_RECOVERY,
                isReplacement = false,
                expectedRevision = record.saveRevision,
                expectedInstanceId = record.instanceId,
                permanent = updatedPerm,
                resume = outcome.retryResumeState,
                resetSessionOnSuccess = false,
                postCommit = PendingPostCommit(
                    commitGeneration = commitGeneration,
                    eventKey = eventKey,
                    workingPermanentState = updatedPerm,
                    workingResumeState = outcome.retryResumeState,
                    clearEncounterLock = true,
                    clearDefeatFlags = true,
                    noticeOnSuccess = notice
                )
            )
        } finally {
            inFlightEventKeys.remove(eventKey)
        }
    }

    /**
     * Updates live in-memory safety flags without touching disk per frame.
     * Internal encounter locks always take precedence over an external `isEncounterLocked = false`.
     */
    fun updateSafetyContext(next: AdventureSafetyContext) {
        safetyContext = effectiveSafetyContext(next)
        val effective = effectiveSafetyContext()
        val nextManualSave = AdventureSaveEligibility.evaluateManualSave(effective)
        val nextReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effective)
        val current = _uiState.value
        if (nextManualSave == current.canManualSave && nextReturnHome == current.canReturnHome) return
        _uiState.update {
            if (it.canManualSave == nextManualSave && it.canReturnHome == nextReturnHome) {
                it
            } else {
                it.copy(
                    canManualSave = nextManualSave,
                    canReturnHome = nextReturnHome
                )
            }
        }
    }

    /**
     * Records an in-memory permanent change (such as HP loss) without persisting per frame.
     */
    fun mutateWorkingPermanentState(transform: (AdventurePermanentState) -> AdventurePermanentState) {
        _uiState.update { state ->
            val current = state.workingPermanentState ?: state.currentRecord?.permanentState ?: return@update state
            val updated = transform(current)
            hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in updated.progressionIds
            saveGeneration++
            val effective = effectiveSafetyContext()
            state.copy(
                workingPermanentState = updated,
                hasUnsavedChanges = true,
                canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effective)
            )
        }
    }

    /**
     * Records an ordinary enemy defeat and its computed reward in working memory exactly once
     * per [placementId] for the current visit, without forcing a per-kill disk write.
     * Persisted atomically on the next room transition, manual save, or Save & Quit.
     */
    fun recordOrdinaryVisitDefeat(
        placementId: String,
        permanentTransform: (AdventurePermanentState) -> AdventurePermanentState
    ): Boolean {
        flushPendingPlaytime()
        val state = _uiState.value
        val currentResume = state.workingResumeState ?: state.currentRecord?.resumeState ?: return false
        if (placementId in currentResume.defeatedEnemyPlacementIds) return false
        val currentPerm = state.workingPermanentState ?: state.currentRecord?.permanentState ?: return false
        val updatedPerm = permanentTransform(currentPerm)
        val updatedResume = currentResume.copy(
            defeatedEnemyPlacementIds = currentResume.defeatedEnemyPlacementIds + placementId
        )
        hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in updatedPerm.progressionIds
        saveGeneration++
        val effective = effectiveSafetyContext()
        _uiState.update {
            it.copy(
                workingPermanentState = updatedPerm,
                workingResumeState = updatedResume,
                hasUnsavedChanges = true,
                canManualSave = AdventureSaveEligibility.evaluateManualSave(effective),
                canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effective)
            )
        }
        return true
    }

    /**
     * Records permanent puzzle completion (and optional revealed reward ID) in working memory.
     * When [roomId] is supplied, IDs are stored as `roomId:localId` to prevent cross-room collisions.
     */
    fun recordPuzzleCompleted(
        puzzleId: String,
        revealedRewardId: String? = null,
        roomId: String? = null
    ): Boolean {
        val state = _uiState.value
        val currentPerm = state.workingPermanentState ?: state.currentRecord?.permanentState ?: return false
        val scopedPuzzleId = if (roomId != null) com.example.game.environment.RoomScopedIds.scope(roomId, puzzleId) else puzzleId
        val scopedRewardId = revealedRewardId?.let {
            if (roomId != null) com.example.game.environment.RoomScopedIds.scope(roomId, it) else it
        }
        val puzzleAlreadyDone = if (roomId != null) {
            com.example.game.environment.RoomScopedIds.matches(puzzleId, roomId, currentPerm.completedPuzzleIds)
        } else {
            scopedPuzzleId in currentPerm.completedPuzzleIds
        }
        val rewardAlreadyRevealed = scopedRewardId == null || if (roomId != null) {
            com.example.game.environment.RoomScopedIds.matches(revealedRewardId, roomId, currentPerm.revealedRewardIds) ||
                com.example.game.environment.RoomScopedIds.matches(revealedRewardId, roomId, currentPerm.collectedRewardIds)
        } else {
            scopedRewardId in currentPerm.revealedRewardIds || scopedRewardId in currentPerm.collectedRewardIds
        }
        if (puzzleAlreadyDone && rewardAlreadyRevealed) return false
        val nextRevealed = if (scopedRewardId != null && !rewardAlreadyRevealed) {
            currentPerm.revealedRewardIds + scopedRewardId
        } else {
            currentPerm.revealedRewardIds
        }
        mutateWorkingPermanentState { perm ->
            perm.copy(
                completedPuzzleIds = perm.completedPuzzleIds + scopedPuzzleId,
                revealedRewardIds = nextRevealed
            )
        }
        return true
    }

    /**
     * Records a reward becoming revealed (e.g., after a breakable is destroyed by player or enemy).
     */
    fun recordRewardRevealed(rewardId: String, roomId: String? = null): Boolean {
        val state = _uiState.value
        val currentPerm = state.workingPermanentState ?: state.currentRecord?.permanentState ?: return false
        val scopedRewardId = if (roomId != null) com.example.game.environment.RoomScopedIds.scope(roomId, rewardId) else rewardId
        val alreadyKnown = if (roomId != null) {
            com.example.game.environment.RoomScopedIds.matches(rewardId, roomId, currentPerm.revealedRewardIds) ||
                com.example.game.environment.RoomScopedIds.matches(rewardId, roomId, currentPerm.collectedRewardIds)
        } else {
            scopedRewardId in currentPerm.revealedRewardIds || scopedRewardId in currentPerm.collectedRewardIds
        }
        if (alreadyKnown) return false
        mutateWorkingPermanentState { perm ->
            perm.copy(revealedRewardIds = perm.revealedRewardIds + scopedRewardId)
        }
        return true
    }

    /**
     * Atomically applies a one-time or partial Aes reward pickup to working permanent state,
     * rejecting duplicate collection if [rewardId] is already marked collected (scoped or unscoped).
     */
    fun recordRewardCollected(
        rewardId: String,
        collectedAes: Long,
        remainingAes: Long,
        fullyCollected: Boolean,
        roomId: String? = null,
        previousRemainingAes: Long? = null
    ): Boolean {
        if (collectedAes <= 0L || remainingAes < 0L) return false
        if (previousRemainingAes != null) {
            if (previousRemainingAes < 0L || collectedAes > previousRemainingAes) return false
            if (previousRemainingAes - collectedAes != remainingAes) return false
        }
        val state = _uiState.value
        val currentPerm = state.workingPermanentState ?: state.currentRecord?.permanentState ?: return false
        val scopedRewardId = if (roomId != null) com.example.game.environment.RoomScopedIds.scope(roomId, rewardId) else rewardId
        if (!isValidRewardCollectionAgainst(currentPerm, rewardId, scopedRewardId, collectedAes, remainingAes, fullyCollected, roomId, previousRemainingAes)) {
            return false
        }
        var applied = false
        mutateWorkingPermanentState { perm ->
            if (!isValidRewardCollectionAgainst(perm, rewardId, scopedRewardId, collectedAes, remainingAes, fullyCollected, roomId, previousRemainingAes)) {
                return@mutateWorkingPermanentState perm
            }
            val nextCarried = try {
                Math.addExact(perm.carriedAes, collectedAes)
            } catch (_: ArithmeticException) {
                return@mutateWorkingPermanentState perm
            }
            val nextRemaining = perm.rewardRemainingAesById.toMutableMap()
            val nextCollected = if (fullyCollected || remainingAes == 0L) {
                nextRemaining.remove(scopedRewardId)
                nextRemaining.remove(rewardId)
                perm.collectedRewardIds + scopedRewardId
            } else {
                nextRemaining[scopedRewardId] = remainingAes
                perm.collectedRewardIds
            }
            applied = true
            perm.copy(
                carriedAes = nextCarried,
                revealedRewardIds = perm.revealedRewardIds + scopedRewardId,
                collectedRewardIds = nextCollected,
                rewardRemainingAesById = nextRemaining
            )
        }
        return applied
    }

    private fun isValidRewardCollectionAgainst(
        perm: AdventurePermanentState,
        rewardId: String,
        scopedRewardId: String,
        collectedAes: Long,
        remainingAes: Long,
        fullyCollected: Boolean,
        roomId: String?,
        previousRemainingAes: Long?
    ): Boolean {
        val alreadyCollected = if (roomId != null) {
            com.example.game.environment.RoomScopedIds.matches(rewardId, roomId, perm.collectedRewardIds)
        } else {
            scopedRewardId in perm.collectedRewardIds
        }
        if (alreadyCollected) return false
        if ((fullyCollected || remainingAes == 0L) && remainingAes != 0L) return false
        val storedRemaining = com.example.game.environment.RoomScopedIds.lookupRemainingAes(
            rewardId, roomId.orEmpty(), perm.rewardRemainingAesById
        )
        if (storedRemaining != null) {
            if (previousRemainingAes != null && storedRemaining != previousRemainingAes) return false
            if (collectedAes > storedRemaining || storedRemaining - collectedAes != remainingAes) return false
        } else if (previousRemainingAes != null && remainingAes > 0L && remainingAes >= previousRemainingAes) {
            return false
        }
        return try {
            Math.addExact(perm.carriedAes, collectedAes)
            true
        } catch (_: ArithmeticException) {
            false
        }
    }

    /**
     * Manual save enforcing [AdventureSaveEligibility] and preserving existing retry checkpoints.
     */
    suspend fun saveManually(): AdventureSessionEventResult {
        val effective = effectiveSafetyContext()
        val eligibility = AdventureSaveEligibility.evaluateManualSave(effective)
        if (!eligibility.allowed) {
            val reason = eligibility.reason ?: "Saving is currently unavailable."
            _uiState.update { it.copy(canManualSave = eligibility, lastNotice = reason) }
            return AdventureSessionEventResult.RejectedEligibility(reason)
        }
        return saveCurrentSnapshotInternal(
            operationKind = AdventureSaveOperationKind.MANUAL_SAVE,
            preserveCheckpoint = true
        )
    }

    /**
     * Attempts one controlled retry strictly for the matching retained pending operation.
     * Never writes when empty, stale, or mismatched, and never bypasses save eligibility.
     */
    suspend fun retryFailedSave(): AdventureSessionEventResult {
        return saveMutex.withLock {
            val existingPending = repository.pendingWrite.value
            val matchedOp = pendingOperation
            if (existingPending == null) {
                pendingOperation = null
                return@withLock AdventureSessionEventResult.Rejected("No failed save waiting to retry.")
            }
            if (matchedOp == null || matchedOp.pendingWrite !== existingPending) {
                return@withLock AdventureSessionEventResult.Rejected("Pending save changed or is stale; retry cancelled.")
            }
            markSaving()
            val result = repository.retryPendingWrite()
            if (result == null) {
                pendingOperation = null
                _uiState.update { it.copy(saveIndicatorState = SaveIndicatorState.IDLE) }
                AdventureSessionEventResult.Rejected("No failed save waiting to retry.")
            } else {
                mapWriteResult(
                    result = result,
                    operationKind = matchedOp.kind,
                    resetSessionOnSuccess = matchedOp.resetSessionOnSuccess,
                    postCommit = matchedOp.postCommit
                )
            }
        }
    }

    fun requestQuitToTitle() {
        val state = _uiState.value
        if (state.hasUnsavedChanges || state.saveIndicatorState == SaveIndicatorState.FAILED) {
            _uiState.update { it.copy(showUnsavedQuitWarning = true) }
        } else {
            returnToTitleInternal()
        }
    }

    fun cancelQuitWarning() {
        _uiState.update { it.copy(showUnsavedQuitWarning = false) }
    }

    fun confirmQuitWithoutSaving() {
        returnToTitleInternal()
    }

    suspend fun saveAndQuitToTitle(): AdventureSessionEventResult {
        val result = saveManually()
        if (result is AdventureSessionEventResult.Saved) {
            returnToTitleInternal()
        } else {
            _uiState.update { it.copy(showUnsavedQuitWarning = true) }
        }
        return result
    }

    private fun returnToTitleInternal() {
        flushPendingPlaytime()
        timingBaselineResetPending = true
        _uiState.update {
            it.copy(
                isInAdventure = false,
                isDedicatedPauseActive = false,
                isExplicitResumeRequired = false,
                isDialogueOrMenuOpen = false,
                showUnsavedQuitWarning = false,
                overwriteStep = OverwriteConfirmationStep.NONE,
                overwriteSummary = null
            )
        }
    }

    /**
     * Counts active playtime ONLY during gameplay, dialogue, and ordinary menus.
     * Excludes title screen, background suspension, and dedicated pause/resume screens.
     * Buffers sub-second increments and flushes to UI state at >= 1,000 ms (and immediately
     * before saves, transitions, pause, suspension, dialogue, or defeats) to avoid per-tick
     * full-UI StateFlow emissions.
     */
    fun tickPlaytime(deltaMs: Long) {
        if (deltaMs <= 0L) return
        if (!_uiState.value.shouldCountPlaytime) return
        pendingPlaytimeMs += deltaMs
        if (pendingPlaytimeMs >= PLAYTIME_UI_FLUSH_INTERVAL_MS) {
            flushPendingPlaytime()
        }
    }

    fun setDialogueOrMenuOpen(open: Boolean) {
        if (open) flushPendingPlaytime()
        _uiState.update { it.copy(isDialogueOrMenuOpen = open) }
    }

    fun setDedicatedPause(paused: Boolean) {
        if (paused) flushPendingPlaytime() else timingBaselineResetPending = true
        _uiState.update { it.copy(isDedicatedPauseActive = paused) }
    }

    /**
     * Preserves exact in-memory gameplay state and never overwrites unsafe encounter-entry
     * snapshots with partial combat state. Requires explicit Resume when returning.
     */
    fun onAppSuspended() {
        flushPendingPlaytime()
        timingBaselineResetPending = true
        _uiState.update { state ->
            if (!state.isInAdventure) {
                state.copy(isAppBackgrounded = true)
            } else {
                state.copy(
                    isAppBackgrounded = true,
                    isExplicitResumeRequired = true
                )
            }
        }
    }

    fun onAppForegrounded() {
        timingBaselineResetPending = true
        _uiState.update { state ->
            state.copy(isAppBackgrounded = false)
            // Intentionally leaves isExplicitResumeRequired untouched until confirmExplicitResume().
        }
    }

    fun confirmExplicitResume() {
        timingBaselineResetPending = true
        _uiState.update { it.copy(isExplicitResumeRequired = false) }
    }

    private suspend fun saveCurrentSnapshotInternal(
        operationKind: AdventureSaveOperationKind,
        preserveCheckpoint: Boolean,
        commitGeneration: Long = saveGeneration
    ): AdventureSessionEventResult {
        flushPendingPlaytime()
        val state = _uiState.value
        val record = state.currentRecord
            ?: return AdventureSessionEventResult.Rejected("No persisted adventure exists yet.")
        val rawPerm = state.workingPermanentState ?: record.permanentState
        val rawResume = state.workingResumeState ?: record.resumeState
        val lockProtected = activeEncounterLocked && state.activeEncounterEntrySnapshot != null
        // Keep encounter entry snapshot and entry HP safe instead of overwriting with mid-combat state.
        val safeResume = if (lockProtected) {
            state.activeEncounterEntrySnapshot
        } else if (preserveCheckpoint) {
            rawResume.copy(checkpointId = record.resumeState.checkpointId)
        } else {
            rawResume
        }
        val safeHp = if (lockProtected) {
            activeEncounterEntryActualHp ?: state.activeEncounterEntryActualHp ?: rawPerm.actualHp
        } else {
            rawPerm.actualHp
        }
        val permWithTime = rawPerm.copy(
            actualHp = safeHp,
            activePlaytimeMs = state.activePlaytimeMs
        )
        return commitWrite(
            operationKind = operationKind,
            isReplacement = false,
            expectedRevision = record.saveRevision,
            expectedInstanceId = record.instanceId,
            permanent = permWithTime,
            resume = safeResume,
            resetSessionOnSuccess = false,
            postCommit = PendingPostCommit(commitGeneration = commitGeneration)
        )
    }

    private suspend fun commitWrite(
        operationKind: AdventureSaveOperationKind,
        isReplacement: Boolean,
        expectedRevision: Long?,
        expectedInstanceId: String?,
        permanent: AdventurePermanentState,
        resume: AdventureResumeState,
        resetSessionOnSuccess: Boolean,
        postCommit: PendingPostCommit
    ): AdventureSessionEventResult = saveMutex.withLock {
        pendingOperation = null
        markSaving()
        val result = when {
            isReplacement -> repository.replaceAdventure(
                expectedRevision = expectedRevision,
                permanentState = permanent,
                resumeState = resume,
                adventureId = adventureId
            )
            expectedRevision == null || expectedInstanceId == null -> repository.createInitialAdventure(
                permanentState = permanent,
                resumeState = resume,
                adventureId = adventureId
            )
            else -> repository.saveAdventure(
                expectedRevision = expectedRevision,
                expectedInstanceId = expectedInstanceId,
                permanentState = permanent,
                resumeState = resume,
                adventureId = adventureId
            )
        }
        mapWriteResult(result, operationKind, resetSessionOnSuccess, postCommit)
    }

    private fun mapWriteResult(
        result: AdventureWriteResult,
        operationKind: AdventureSaveOperationKind,
        resetSessionOnSuccess: Boolean,
        postCommit: PendingPostCommit
    ): AdventureSessionEventResult = when (result) {
        is AdventureWriteResult.Committed -> {
            pendingOperation = null
            onCommitSuccess(result.record, resetSessionOnSuccess, postCommit)
            AdventureSessionEventResult.Saved(result.record, operationKind)
        }
        is AdventureWriteResult.FailedRetained -> {
            pendingOperation = PendingOperation(
                pendingWrite = result.pending,
                kind = operationKind,
                resetSessionOnSuccess = resetSessionOnSuccess,
                postCommit = postCommit
            )
            onCommitFailure(result.reason)
            AdventureSessionEventResult.Failed(result.reason)
        }
        is AdventureWriteResult.RejectedInvalidData -> {
            pendingOperation = null
            onCommitFailure(result.reason)
            AdventureSessionEventResult.Rejected(result.reason)
        }
        is AdventureWriteResult.RejectedUnsupportedVersion -> {
            pendingOperation = null
            val msg = "Unsupported format v${result.payloadFormatVersion}; existing save preserved."
            onCommitFailure(msg)
            AdventureSessionEventResult.Rejected(msg)
        }
        is AdventureWriteResult.RejectedStaleRevision -> {
            pendingOperation = null
            val msg = "Save skipped because a newer revision already exists."
            onCommitFailure(msg)
            AdventureSessionEventResult.Rejected(msg)
        }
        is AdventureWriteResult.RejectedInstanceMismatch -> {
            pendingOperation = null
            val msg = "Save rejected after adventure replacement."
            onCommitFailure(msg)
            AdventureSessionEventResult.Rejected(msg)
        }
    }

    private fun markSaving() {
        pendingBriefClearJob?.cancel()
        savingShownAtMs = clockMs()
        _uiState.update { it.copy(saveIndicatorState = SaveIndicatorState.SAVING) }
    }

    private fun onCommitSuccess(
        record: AdventureRecord,
        resetSessionOnSuccess: Boolean,
        postCommit: PendingPostCommit
    ) {
        if (resetSessionOnSuccess) {
            completedEventKeys.clear()
            inFlightEventKeys.clear()
            activeEncounterLocked = false
            activeEncounterEntryActualHp = null
            safetyContext = AdventureSafetyContext()
            hasArrivedAtHometown = PROGRESSION_FLAG_HOMETOWN_ARRIVED in record.permanentState.progressionIds
            isInHometown = false
        } else {
            if (postCommit.eventKey != null) {
                completedEventKeys.add(postCommit.eventKey)
            }
            if (postCommit.clearEncounterLock) {
                activeEncounterLocked = false
                activeEncounterEntryActualHp = null
                safetyContext = safetyContext.copy(
                    isEncounterLocked = false,
                    isEncounterWaveLocked = false
                )
            }
            if (postCommit.clearDefeatFlags) {
                safetyContext = safetyContext.copy(
                    isEncounterLocked = false,
                    isEncounterWaveLocked = false,
                    isAttackCommitted = false,
                    isDisplacementUnresolved = false,
                    isDefeated = false,
                    isDefeatPending = false
                )
            }
            if (PROGRESSION_FLAG_HOMETOWN_ARRIVED in record.permanentState.progressionIds) {
                hasArrivedAtHometown = true
            }
        }
        val authoritativeRecovery = postCommit.clearDefeatFlags
        val hasNewerMutations = !resetSessionOnSuccess && !authoritativeRecovery && saveGeneration > postCommit.commitGeneration
        val effectiveSafety = effectiveSafetyContext()
        val elapsedSavingMs = (clockMs() - savingShownAtMs).coerceAtLeast(0L)
        val remainingSavingMs = (minSavingDisplayDurationMs - elapsedSavingMs).coerceAtLeast(0L)

        if (resetSessionOnSuccess) pendingPlaytimeMs = 0L
        _uiState.update { state ->
            val nextWorkingPerm = when {
                resetSessionOnSuccess -> record.permanentState
                authoritativeRecovery -> postCommit.workingPermanentState ?: record.permanentState
                hasNewerMutations -> state.workingPermanentState ?: postCommit.workingPermanentState ?: record.permanentState
                postCommit.workingPermanentState != null -> postCommit.workingPermanentState
                else -> state.workingPermanentState ?: record.permanentState
            }
            val nextWorkingResume = when {
                resetSessionOnSuccess -> record.resumeState
                authoritativeRecovery -> postCommit.workingResumeState ?: record.resumeState
                hasNewerMutations -> state.workingResumeState ?: postCommit.workingResumeState ?: record.resumeState
                postCommit.workingResumeState != null -> postCommit.workingResumeState
                else -> state.workingResumeState ?: record.resumeState
            }
            val clearEntry = resetSessionOnSuccess || postCommit.clearEncounterLock
            val nextPlaytimeMs = if (resetSessionOnSuccess) 0L else maxOf(state.activePlaytimeMs, record.permanentState.activePlaytimeMs)
            state.copy(
                loadState = AdventureLoadState.Loaded(record),
                hasExistingAdventure = true,
                currentRecord = record,
                workingPermanentState = nextWorkingPerm,
                workingResumeState = nextWorkingResume,
                activeEncounterEntrySnapshot = if (clearEntry) null else state.activeEncounterEntrySnapshot,
                activeEncounterEntryActualHp = if (clearEntry) null else state.activeEncounterEntryActualHp,
                isInAdventure = if (resetSessionOnSuccess) true else state.isInAdventure,
                isDedicatedPauseActive = if (resetSessionOnSuccess) false else state.isDedicatedPauseActive,
                isExplicitResumeRequired = if (resetSessionOnSuccess) false else state.isExplicitResumeRequired,
                activePlaytimeMs = nextPlaytimeMs,
                saveIndicatorState = if (remainingSavingMs > 0L) SaveIndicatorState.SAVING else SaveIndicatorState.SAVED_BRIEF,
                lastSaveFailureMessage = null,
                hasUnsavedChanges = hasNewerMutations,
                overwriteStep = OverwriteConfirmationStep.NONE,
                overwriteSummary = null,
                showUnsavedQuitWarning = false,
                canManualSave = AdventureSaveEligibility.evaluateManualSave(effectiveSafety),
                canReturnHome = ReturnHomeEligibility.evaluate(hasArrivedAtHometown, isInHometown, effectiveSafety),
                lastNotice = when {
                    resetSessionOnSuccess -> "New adventure started."
                    postCommit.noticeOnSuccess != null -> postCommit.noticeOnSuccess
                    else -> state.lastNotice
                }
            )
        }
        pendingBriefClearJob?.cancel()
        pendingBriefClearJob = scope.launch {
            if (remainingSavingMs > 0L) {
                delay(remainingSavingMs)
                _uiState.update { state ->
                    if (state.saveIndicatorState == SaveIndicatorState.SAVING) {
                        state.copy(saveIndicatorState = SaveIndicatorState.SAVED_BRIEF)
                    } else {
                        state
                    }
                }
            }
            delay(briefSavedDurationMs)
            _uiState.update { state ->
                if (state.saveIndicatorState == SaveIndicatorState.SAVED_BRIEF) {
                    state.copy(saveIndicatorState = SaveIndicatorState.IDLE)
                } else {
                    state
                }
            }
        }
    }

    private fun onCommitFailure(reason: String) {
        pendingBriefClearJob?.cancel()
        _uiState.update {
            it.copy(
                saveIndicatorState = SaveIndicatorState.FAILED,
                lastSaveFailureMessage = reason,
                overwriteStep = if (it.overwriteStep != OverwriteConfirmationStep.NONE) {
                    OverwriteConfirmationStep.NONE
                } else {
                    it.overwriteStep
                },
                overwriteSummary = if (it.overwriteStep != OverwriteConfirmationStep.NONE) {
                    null
                } else {
                    it.overwriteSummary
                }
            )
        }
    }

    companion object {
        const val PROGRESSION_FLAG_HOMETOWN_ARRIVED: String = "FLAG_HOMETOWN_ARRIVED"
        const val PLAYTIME_UI_FLUSH_INTERVAL_MS: Long = 1_000L

        fun defaultStartingResume(): AdventureResumeState =
            com.example.game.OpeningAdventureRoom.defaultStartingResume()
    }
}
