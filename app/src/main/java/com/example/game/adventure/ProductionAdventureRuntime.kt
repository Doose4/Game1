package com.example.game.adventure

import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.AdventureValidation
import com.example.data.SavedElementProgress
import com.example.data.SavedLevelUpSnapshot
import com.example.data.SavedTrainingCounters
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.TrainingCombat
import com.example.game.TrainingEnemySpec
import com.example.game.TrainingProgressionSession
import com.example.game.TrainingRewardSpec
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.ZoneRegistry
import com.example.game.progression.CharacterLevelUpResolver
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat

/**
 * Explicit outcome of resolving a persisted adventure room and entrance through the active
 * [ZoneRegistry]. Never fabricates a fallback room or mutates saved data on failure.
 */
sealed interface AdventureRoomResolution {
    data class Resolved(
        val zone: ZoneDefinition,
        val spawnPos: Vec2,
        val initialFacing: Vec2,
        val resolvedEntranceId: String?
    ) : AdventureRoomResolution

    data class Unavailable(
        val roomId: String,
        val reason: String
    ) : AdventureRoomResolution

    data class InvalidEntrance(
        val roomId: String,
        val entranceId: String,
        val reason: String
    ) : AdventureRoomResolution
}

/**
 * Pure-Kotlin room and entrance resolution for production adventure sessions.
 */
object ProductionAdventureRoomResolver {

    fun resolve(
        zoneRegistry: ZoneRegistry,
        roomId: String,
        entranceId: String?
    ): AdventureRoomResolution {
        val cleanRoomId = roomId.trim()
        if (cleanRoomId.isEmpty()) {
            return AdventureRoomResolution.Unavailable(roomId, "Saved room ID is blank.")
        }
        val zone = zoneRegistry.findById(cleanRoomId)
            ?: return AdventureRoomResolution.Unavailable(
                cleanRoomId,
                "Saved room '$cleanRoomId' is not available in the active room registry."
            )
        if (zone.walkableRects.isEmpty()) {
            return AdventureRoomResolution.Unavailable(
                cleanRoomId,
                "Saved room '$cleanRoomId' has no walkable geometry."
            )
        }
        val cleanEntrance = entranceId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanEntrance != null && zone.entrances.isNotEmpty()) {
            val matched = zone.entrances.firstOrNull { it.id == cleanEntrance }
                ?: return AdventureRoomResolution.InvalidEntrance(
                    roomId = cleanRoomId,
                    entranceId = cleanEntrance,
                    reason = "Entrance '$cleanEntrance' was not found in room '$cleanRoomId'."
                )
            if (!matched.spawnPos.x.isFinite() || !matched.spawnPos.y.isFinite()) {
                return AdventureRoomResolution.InvalidEntrance(
                    roomId = cleanRoomId,
                    entranceId = cleanEntrance,
                    reason = "Entrance '$cleanEntrance' in room '$cleanRoomId' has invalid spawn coordinates."
                )
            }
            return AdventureRoomResolution.Resolved(
                zone = zone,
                spawnPos = matched.spawnPos,
                initialFacing = matched.facing,
                resolvedEntranceId = matched.id
            )
        }
        if (!zone.defaultSpawn.x.isFinite() || !zone.defaultSpawn.y.isFinite()) {
            return AdventureRoomResolution.Unavailable(
                cleanRoomId,
                "Saved room '$cleanRoomId' has invalid default spawn coordinates."
            )
        }
        val fallbackEntranceId = cleanEntrance ?: zone.entrances.firstOrNull()?.id
        return AdventureRoomResolution.Resolved(
            zone = zone,
            spawnPos = zone.defaultSpawn,
            initialFacing = Vec2(0f, -1f),
            resolvedEntranceId = fallbackEntranceId
        )
    }

    fun resolveForExit(
        targetZone: ZoneDefinition,
        exit: ZoneExit
    ): AdventureRoomResolution.Resolved {
        val targetEntId = exit.targetEntranceId?.trim()?.takeIf { it.isNotEmpty() }
        val matched = if (targetEntId != null) {
            targetZone.entrances.firstOrNull { it.id == targetEntId }
        } else {
            null
        }
        val spawnPos = matched?.spawnPos ?: exit.spawnPos
        val facing = matched?.facing ?: when (exit.direction) {
            com.example.game.CardinalDirection.NORTH -> Vec2(0f, -1f)
            com.example.game.CardinalDirection.SOUTH -> Vec2(0f, 1f)
            com.example.game.CardinalDirection.EAST -> Vec2(1f, 0f)
            com.example.game.CardinalDirection.WEST -> Vec2(-1f, 0f)
        }
        return AdventureRoomResolution.Resolved(
            zone = targetZone,
            spawnPos = spawnPos,
            initialFacing = facing,
            resolvedEntranceId = matched?.id ?: targetEntId
        )
    }

    /**
     * Authoritative outcome of evaluating a room transition for dungeon visit continuity.
     * - Ordinary and elite defeats persist across rooms and sections within the same dungeon visit.
     * - Returning Home (entering hometown), leaving hometown, or switching dungeons starts a new visit.
     */
    data class VisitTransitionResolution(
        val visitId: String,
        val resetVisitDefeats: Boolean,
        val markHometownArrived: Boolean
    )

    fun resolveVisitTransition(
        currentResume: AdventureResumeState?,
        currentZone: ZoneDefinition?,
        nextZone: ZoneDefinition,
        transitionSequence: Long
    ): VisitTransitionResolution {
        val currentVisit = currentResume?.visitId?.takeIf { it.isNotBlank() }
        val currentDungeon = (currentZone?.dungeonId ?: currentResume?.dungeonId)?.trim()?.takeIf { it.isNotEmpty() }
        val nextDungeon = nextZone.dungeonId?.trim()?.takeIf { it.isNotEmpty() }
        val enteringOrLeavingHometown = nextZone.isHometown || currentZone?.isHometown == true
        val changedDungeon = currentDungeon != null && nextDungeon != null && currentDungeon != nextDungeon
        val keepVisit = currentVisit != null && !enteringOrLeavingHometown && !changedDungeon
        val visitId = if (keepVisit) {
            currentVisit
        } else {
            val safeRoomToken = nextZone.id.replace('.', '_').replace(' ', '_')
            "VIS_${safeRoomToken}_$transitionSequence"
        }
        return VisitTransitionResolution(
            visitId = visitId,
            resetVisitDefeats = !keepVisit,
            markHometownArrived = nextZone.isHometown
        )
    }

    fun visitIdForTransition(
        currentResume: AdventureResumeState?,
        nextZone: ZoneDefinition,
        transitionSequence: Long,
        currentZone: ZoneDefinition? = null
    ): String = resolveVisitTransition(
        currentResume = currentResume,
        currentZone = currentZone,
        nextZone = nextZone,
        transitionSequence = transitionSequence
    ).visitId

    /**
     * Resolves a defeat retry destination resume state from explicit checkpoint room/entrance
     * metadata first, falling back deterministically to checkpointId matching (hometown, then
     * safe zone, then ascending room ID) so content ordering never alters recovery targets.
     */
    fun resolveRetryCheckpointResume(
        zoneRegistry: ZoneRegistry,
        currentResume: AdventureResumeState?,
        failedRoomId: String
    ): AdventureResumeState? {
        val failedZone = zoneRegistry.findById(failedRoomId)
        val explicitRoomId = failedZone?.retryCheckpointRoomId?.trim()?.takeIf { it.isNotEmpty() }
        val explicitTarget = explicitRoomId?.let { id ->
            zoneRegistry.findById(id)?.takeIf { it.walkableRects.isNotEmpty() }
        }
        val checkpointId = currentResume?.checkpointId?.trim()?.takeIf { it.isNotEmpty() }
            ?: failedZone?.checkpointId?.trim()?.takeIf { it.isNotEmpty() }

        val targetZone = if (explicitTarget != null) {
            explicitTarget
        } else {
            val matchingZones = if (checkpointId != null) {
                zoneRegistry.allZones
                    .filter { it.checkpointId?.trim() == checkpointId && it.walkableRects.isNotEmpty() }
                    .sortedBy { it.id }
            } else {
                emptyList()
            }
            matchingZones.firstOrNull { it.isHometown }
                ?: matchingZones.firstOrNull { it.isSafeZone }
                ?: matchingZones.firstOrNull()
                ?: failedZone?.takeIf { it.walkableRects.isNotEmpty() }
                ?: return null
        }

        val explicitEntranceId = if (explicitTarget != null) {
            failedZone.retryCheckpointEntranceId?.trim()?.takeIf { entId ->
                entId.isNotEmpty() && (targetZone.entrances.isEmpty() || targetZone.entrances.any { it.id == entId })
            }
        } else {
            null
        }
        val preferredEntranceId = explicitEntranceId ?: if (targetZone.id == currentResume?.roomId) {
            currentResume.entranceId?.takeIf { entId ->
                targetZone.entrances.isEmpty() || targetZone.entrances.any { it.id == entId }
            }
        } else {
            null
        }
        val resolvedEntranceId = preferredEntranceId ?: targetZone.entrances.minByOrNull { it.id }?.id
        val baseVisitId = currentResume?.visitId?.takeIf { it.isNotBlank() }
            ?: "VIS_${targetZone.id.replace('.', '_')}_RETRY"
        return AdventureResumeState(
            dungeonId = targetZone.dungeonId ?: currentResume?.dungeonId,
            sectionId = targetZone.sectionId ?: currentResume?.sectionId,
            roomId = targetZone.id,
            entranceId = resolvedEntranceId,
            visitId = baseVisitId,
            defeatedEnemyPlacementIds = currentResume?.defeatedEnemyPlacementIds ?: emptySet(),
            checkpointId = checkpointId ?: targetZone.checkpointId
        )
    }
}

/**
 * Combat and reward profile used to instantiate a production enemy placement without
 * duplicating damage, stats, or XP formulas.
 */
data class ProductionEnemyCombatProfile(
    val enemyId: String,
    val combatSpec: TrainingEnemySpec,
    val element: ElementType = ElementType.NEUTRAL,
    val rewardSpec: TrainingRewardSpec? = null,
    val isMiniBoss: Boolean = false,
    val isBoss: Boolean = false
)

/**
 * Extensible resolver mapping stable production enemy definition IDs to runtime combat profiles.
 * Future MasterData creature JSON loaders can supply a custom implementation without changing
 * [com.example.game.GameEngine] or room transition logic.
 */
interface ProductionEnemyProfileResolver {
    fun resolve(enemyId: String): ProductionEnemyCombatProfile?
}

/**
 * Default production enemy resolver containing approved baseline enemy profiles using safe,
 * non-debug identifiers. Contains no synthetic presets or training-only overrides.
 */
object DefaultProductionEnemyProfileResolver : ProductionEnemyProfileResolver {
    const val COMMON_RAT_ID: String = "COMMON_RAT"
    const val NORMAL_WOLF_ID: String = "NORMAL_WOLF"

    private val COMMON_RAT_PROFILE = ProductionEnemyCombatProfile(
        enemyId = COMMON_RAT_ID,
        combatSpec = TrainingCombat.COMMON_RAT_SPEC.copy(enemyId = COMMON_RAT_ID),
        element = ElementType.NEUTRAL,
        rewardSpec = TrainingProgressionSession.RAT_REWARD_SPEC
    )

    private val NORMAL_WOLF_PROFILE = ProductionEnemyCombatProfile(
        enemyId = NORMAL_WOLF_ID,
        combatSpec = TrainingCombat.NORMAL_WOLF_SPEC.copy(enemyId = NORMAL_WOLF_ID),
        element = ElementType.NEUTRAL,
        rewardSpec = TrainingProgressionSession.WOLF_REWARD_SPEC
    )

    override fun resolve(enemyId: String): ProductionEnemyCombatProfile? = when (enemyId) {
        COMMON_RAT_ID -> COMMON_RAT_PROFILE
        NORMAL_WOLF_ID -> NORMAL_WOLF_PROFILE
        else -> null
    }
}

data class ProductionDefeatReward(
    val placementId: String,
    val enemyId: String,
    val characterXpUnits: Long,
    val elementXpUnitsByElement: Map<ElementType, Long>,
    val trainingStat: TrainingStat?,
    val trainingPoints: Long
)

private data class SpawnedProductionEnemy(
    val entityId: Int,
    val placementId: String,
    val enemyId: String,
    val profile: ProductionEnemyCombatProfile,
    val damageLedger: EnemyDamageLedger = EnemyDamageLedger.empty()
)

/**
 * Per-room runtime coordinator for production enemy placement spawning, damage attribution,
 * and single-grant defeat reward resolution. Keeps training presets and auto-reset fully isolated.
 */
class ProductionEncounterRuntime(
    private val profileResolver: ProductionEnemyProfileResolver = DefaultProductionEnemyProfileResolver
) {
    private val activeByEntityId = LinkedHashMap<Int, SpawnedProductionEnemy>()
    private val rewardedPlacementsThisVisit = LinkedHashSet<String>()

    fun clear() {
        activeByEntityId.clear()
    }

    fun resetVisitRewards() {
        rewardedPlacementsThisVisit.clear()
    }

    fun spawnEnemiesForRoom(
        zone: ZoneDefinition,
        defeatedPlacementIds: Set<String>,
        nextEntityId: () -> Int
    ): List<EnemyEntity> {
        activeByEntityId.clear()
        val spawned = mutableListOf<EnemyEntity>()
        zone.enemySpawns.forEachIndexed { index, spawn ->
            val placementId = spawn.resolvedPlacementId(zone.id, index)
            val legacyLocalId = spawn.placementId?.trim()?.takeIf { it.isNotEmpty() }
            val alreadyDefeated = placementId in defeatedPlacementIds ||
                (legacyLocalId != null && legacyLocalId in defeatedPlacementIds)
            if (alreadyDefeated) return@forEachIndexed
            if (AdventureValidation.isForbiddenDebugId(spawn.enemyId) ||
                AdventureValidation.isForbiddenDebugId(placementId)
            ) {
                return@forEachIndexed
            }
            val profile = profileResolver.resolve(spawn.enemyId) ?: return@forEachIndexed
            val spec = profile.combatSpec
            val entityId = nextEntityId()
            val entity = EnemyEntity(
                id = entityId,
                enemyId = profile.enemyId,
                position = spawn.position,
                homePosition = spawn.position,
                hp = spec.maxHp,
                maxHp = spec.maxHp,
                facing = Vec2(0f, 1f),
                phase = EnemyAiPhase.CHASE,
                phaseTimer = 0f,
                attackCooldown = spec.initialDelaySec,
                targetPos = spawn.position,
                element = profile.element,
                radius = spec.radius,
                isMiniBoss = profile.isMiniBoss,
                isBoss = profile.isBoss,
                isTrainingTarget = false,
                isTrainingEnemy = false,
                placementId = placementId,
                isProductionEnemy = true
            )
            activeByEntityId[entityId] = SpawnedProductionEnemy(
                entityId = entityId,
                placementId = placementId,
                enemyId = profile.enemyId,
                profile = profile
            )
            spawned += entity
        }
        return spawned
    }

    fun profileForEntity(entityId: Int): ProductionEnemyCombatProfile? =
        activeByEntityId[entityId]?.profile

    fun combatSpecForEntity(enemy: EnemyEntity): TrainingEnemySpec? =
        activeByEntityId[enemy.id]?.profile?.combatSpec
            ?: profileResolver.resolve(enemy.enemyId)?.combatSpec

    fun recordDamage(entityId: Int, element: ElementType, hpBefore: Int, hpAfter: Int) {
        val current = activeByEntityId[entityId] ?: return
        activeByEntityId[entityId] = current.copy(
            damageLedger = current.damageLedger.record(element, hpBefore, hpAfter)
        )
    }

    fun recordUnattributedDamage(entityId: Int, hpBefore: Int, hpAfter: Int) {
        val current = activeByEntityId[entityId] ?: return
        activeByEntityId[entityId] = current.copy(
            damageLedger = current.damageLedger.recordUnattributed(hpBefore, hpAfter)
        )
    }

    fun onEnemyDefeated(
        entityId: Int,
        defeatedPlacementIds: Set<String>
    ): ProductionDefeatReward? {
        val tracked = activeByEntityId.remove(entityId) ?: return null
        if (tracked.placementId in defeatedPlacementIds || !rewardedPlacementsThisVisit.add(tracked.placementId)) {
            return null
        }
        val rewardSpec = tracked.profile.rewardSpec
            ?: return ProductionDefeatReward(
                placementId = tracked.placementId,
                enemyId = tracked.enemyId,
                characterXpUnits = 0L,
                elementXpUnitsByElement = emptyMap(),
                trainingStat = null,
                trainingPoints = 0L
            )
        val xpResult = ExperienceRewardCalculator.calculate(
            baseXp = rewardSpec.baseXp,
            enemyLevel = rewardSpec.enemyLevel,
            damageLedger = tracked.damageLedger,
            learningRelationshipFor = { attackElement ->
                val eff = attackElement.effectivenessAgainst(tracked.profile.element)
                ExperienceRewardCalculator.resolveLearningRelationship(
                    isSameElement = attackElement == tracked.profile.element,
                    isAdvantageous = eff > 1.0f,
                    isResisted = eff < 1.0f
                )
            }
        )
        return ProductionDefeatReward(
            placementId = tracked.placementId,
            enemyId = tracked.enemyId,
            characterXpUnits = xpResult.characterXpUnits,
            elementXpUnitsByElement = xpResult.rewardsByElement,
            trainingStat = rewardSpec.trainingStat,
            trainingPoints = rewardSpec.trainingPoints
        )
    }

    companion object {
        /**
         * Pure helper applying a resolved production defeat reward to [AdventurePermanentState]
         * using the approved progression, training, stats, and level-up calculators.
         */
        fun applyRewardToPermanentState(
            permanentState: AdventurePermanentState,
            characterXpUnits: Long,
            elementXpUnitsByElement: Map<ElementType, Long>,
            trainingStat: TrainingStat?,
            trainingPoints: Long,
            actualHpAfter: Long
        ): AdventurePermanentState {
            val nextCharTrack = ProgressionTrack.restore(permanentState.characterXpUnits)
                .grantXp(characterXpUnits.coerceAtLeast(0L))
                .updatedTrack
            val nextTrainingDomain = if (trainingStat != null && trainingPoints > 0L) {
                permanentState.training.toDomain().grant(trainingStat, trainingPoints).updatedTraining
            } else {
                permanentState.training.toDomain()
            }
            val nextElements = permanentState.elements.toMutableList()
            for ((element, gainedUnits) in elementXpUnitsByElement) {
                if (gainedUnits <= 0L) continue
                val existingIndex = nextElements.indexOfFirst { it.element == element }
                if (existingIndex >= 0) {
                    val existing = nextElements[existingIndex]
                    if (existing.acquired) {
                        val updatedXp = ProgressionTrack.restore(existing.xpUnits)
                            .grantXp(gainedUnits)
                            .updatedTrack
                            .totalXpUnits
                        nextElements[existingIndex] = existing.copy(xpUnits = updatedXp)
                    }
                } else {
                    nextElements += SavedElementProgress(
                        element = element,
                        acquired = true,
                        xpUnits = ProgressionTrack.restore(0L).grantXp(gainedUnits).updatedTrack.totalXpUnits
                    )
                }
            }
            val permanentStats = CharacterStatsCalculator.calculate(
                characterLevel = nextCharTrack.level,
                trainingRanks = nextTrainingDomain.toCharacterTrainingRanks()
            )
            val resolution = CharacterLevelUpResolver.resolve(
                previousSnapshot = permanentState.levelUpSnapshot.toDomain(),
                finalPermanentStats = permanentStats,
                currentHp = actualHpAfter.coerceAtLeast(0L)
            )
            return permanentState.copy(
                characterXpUnits = nextCharTrack.totalXpUnits,
                actualHp = resolution.updatedCurrentHp,
                levelUpSnapshot = SavedLevelUpSnapshot.fromDomain(resolution.updatedSnapshot),
                training = SavedTrainingCounters.fromDomain(nextTrainingDomain),
                elements = nextElements
            )
        }
    }
}
