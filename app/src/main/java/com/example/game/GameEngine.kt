package com.example.game

import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.game.adventure.AdventureRoomResolution
import com.example.game.adventure.DefaultProductionEnemyProfileResolver
import com.example.game.adventure.ProductionAdventureRoomResolver
import com.example.game.adventure.ProductionEncounterRuntime
import com.example.game.adventure.ProductionEnemyProfileResolver
import com.example.game.combat.ActiveKnockback
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbility
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.EarthGestureMapping
import com.example.game.combat.EnemyAttackRuntimeState
import com.example.game.combat.KnockbackConfig
import com.example.game.combat.KnockbackMath
import com.example.game.combat.LiveAbilityCooldownCalculator
import com.example.game.combat.MultiAttackEnemyCatalog
import com.example.game.combat.NeutralAbility
import com.example.game.combat.NeutralAbilitySpecs
import com.example.game.combat.NeutralGestureMapping
import com.example.game.combat.PendingLiveCast
import com.example.game.combat.PlayerKnockbackResolution
import com.example.game.combat.ProjectileSystem
import com.example.game.combat.StoneguardState
import com.example.game.combat.TRAINING_CHARACTER_LEVEL_PRESETS
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.combat.TrainingEnemyUpdater
import com.example.game.combat.WallRecoveryInputBuffer
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentItem
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentModifierResolver
import com.example.game.equipment.EquipmentPermissionEvaluator
import com.example.game.equipment.EquipmentSlot
import com.example.game.equipment.LiveBaseAbilitySpecs
import com.example.game.equipment.ResolvedAbilitySpec
import com.example.game.environment.ActiveEnvironmentSnapshot
import com.example.game.environment.ContextualInteractTarget
import com.example.game.environment.ContextualInteractionResolver
import com.example.game.environment.EnvironmentConfig
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.PhaseAvailability
import com.example.game.environment.SizeCategory
import com.example.game.movement.CollisionSystem
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.PermanentCharacterStats
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Authoritative simulation coordinator for Veiled Compass.
 *
 * Delegates swept projectile stepping to [ProjectileSystem], enemy behavior/knockback/separation
 * to [TrainingEnemyUpdater], collision queries to [CollisionSystem], damage math to
 * [CombatDamageCalculator]/[CombatDamageResolver], and cooldown sharing to
 * [LiveAbilityCooldownCalculator].
 */
enum class EngineSessionMode {
    LEGACY_IDLE,
    ADVENTURE,
    TRAINING
}

class GameEngine @JvmOverloads constructor(
    val heroName: String = "Wanderer",
    private val zoneRegistry: ZoneRegistry = RoomRegistry,
    initialDebugTrainingRoomEnabled: Boolean = false,
    neutralDamageRandomSource: DamageRandomSource? = null,
    private val productionEnemyResolver: ProductionEnemyProfileResolver = DefaultProductionEnemyProfileResolver,
    private val environmentConfig: EnvironmentConfig = EnvironmentConfig.DEFAULT,
    var playerSizeCategory: SizeCategory = SizeCategory.MEDIUM,
    private val defeatEventIdGenerator: () -> String = { java.util.UUID.randomUUID().toString().replace("-", "").take(16) }
) {
    private var sessionMode: EngineSessionMode = if (initialDebugTrainingRoomEnabled) {
        EngineSessionMode.TRAINING
    } else {
        EngineSessionMode.LEGACY_IDLE
    }
    private var debugTrainingRoomEnabled: Boolean = initialDebugTrainingRoomEnabled
    private var adventureRoomActive: Boolean = false
    private var activeAdventurePermanent: AdventurePermanentState? = null
    private var activeAdventureResume: AdventureResumeState? = null
    private var adventureVisitDefeatedPlacements: MutableSet<String> = mutableSetOf()
    private val productionEncounterRuntime = ProductionEncounterRuntime(productionEnemyResolver)
    private val environmentSystem = EnvironmentSystem(environmentConfig)
    private val contextualInteractionResolver = ContextualInteractionResolver()
    private var adventureTransitionInFlight: Boolean = false
    private var pendingProductionDefeatEventKey: String? = null
    private var adventurePermanentStats: PermanentCharacterStats? = null
    private var adventureNeutralLevel: Int = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
    private var adventureDefenseTrainingRanks: Long = 0L
    private var adventureCharacterXpProgress: Float = 0f
    private var adventureCharacterLevel: Int = 0
    private var explicitWorldPhases: Set<String>? = null
    private var activeObstacles: List<ObstacleRect> = emptyList()

    fun currentRoomId(): String = zone.id

    fun setWorldPhases(phases: Set<String>?) {
        explicitWorldPhases = phases?.toSet()
        val effective = currentEffectiveWorldPhases()
        environmentSystem.setActivePhases(effective, queuedEvents)
        rebuildActiveObstacles(effective, ensurePlayerUnstuck = true)
    }

    private fun currentEffectiveWorldPhases(): Set<String> =
        explicitWorldPhases ?: activeAdventurePermanent?.progressionIds ?: emptySet()

    private fun rebuildActiveObstacles(
        phases: Set<String> = currentEffectiveWorldPhases(),
        ensurePlayerUnstuck: Boolean = false
    ) {
        activeObstacles = if (zone.obstacles.isEmpty()) {
            emptyList()
        } else {
            zone.obstacles.filter { PhaseAvailability.isActive(it.phaseCondition, phases) }
        }
        if (ensurePlayerUnstuck) {
            playerPos = CollisionSystem.findNearestUnblockedPosition(
                pos = playerPos,
                radius = 18f,
                walkableRects = zone.walkableRects,
                obstacles = activeObstacles
            )
        }
    }

    fun stopEnvironmentalAudio(): List<EngineEvent> {
        val stopEvents = mutableListOf<EngineEvent>()
        environmentSystem.stopAllBoulderMovementAudio(stopEvents)
        return stopEvents
    }

    private var zone: ZoneDefinition = if (initialDebugTrainingRoomEnabled) {
        DebugTrainingRoom.createDefinition()
    } else {
        zoneRegistry.findById(OpeningAdventureRoom.ROOM_ID)
            ?: zoneRegistry.allZones.firstOrNull()
            ?: OpeningAdventureRoom.createDefinition()
    }
    private var playerPos: Vec2 = zone.defaultSpawn
    private var playerFacing: Vec2 = if (initialDebugTrainingRoomEnabled) {
        DebugTrainingRoom.INITIAL_FACING
    } else {
        OpeningAdventureRoom.INITIAL_FACING
    }
    private var playerHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
    private var playerMaxHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP

    private var selectedElement: ElementType = ElementType.NEUTRAL
    private val elementCooldowns = mutableMapOf<ElementType, Float>()
    private val elementCooldownMax = mutableMapOf<ElementType, Float>()
    private var globalCastLockSec: Float = 0f
    private var globalCastLockMaxSec: Float = 0.01f
    private var exitsPendingReentry: Set<String> = emptySet()
    private var kitingAutoAim: Boolean = true
    private var defeatHoldRemainingSec: Float = 0f

    private var tappedEntityId: String? = null
    private var tappedEntityTimerSec: Float = 0f

    private var moveInput: Vec2 = Vec2.Zero
    private var nextEntityId: Int = 1

    private val enemies = mutableListOf<EnemyEntity>()
    private val projectiles = mutableListOf<ProjectileEntity>()
    private val groundEffects = mutableListOf<GroundEffectEntity>()
    private val floatingTexts = mutableListOf<FloatingText>()
    private val ambientParticles = mutableListOf<AmbientParticle>()
    private val queuedEvents = mutableListOf<EngineEvent>()

    private var activeBanner: String? = zone.title
    private var bannerTimerSec: Float = 2.6f
    private var screenShake: Float = 0f

    private val rng = Random(42)
    private val neutralRng: DamageRandomSource =
        neutralDamageRandomSource ?: DamageRandomSource.fromRandom(rng)
    private val baseOpeningNeutralStats: PermanentCharacterStats =
        CharacterStatsCalculator.calculate(characterLevel = DebugTrainingRoom.NEUTRAL_PLAYER_CHAR_LEVEL)

    private var trainingTargetRespawnSec: Float = 0f
    private var neutralCastLockSec: Float = 0f
    private var composureRemainingSec: Float = 0f
    private var activeTrainingEncounter: TrainingEncounter = TrainingEncounter.TRAINING_TARGET
    private var environmentalPracticeIncludeHostile: Boolean = false
    private var trainingPlayerHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
    private var trainingPlayerMaxHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
    private var trainingDefeatResetSec: Float = 0f
    private var trainingEncounterComplete: Boolean = false
    private var trainingProgression: TrainingProgressionSession? = null
    private var levelUpNoticeText: String? = null
    private var neutralLevelUpNoticeText: String? = null
    private var levelUpNoticeTimerSec: Float = 0f
    private var lastXpLevelUpEventId: Long = 0L
    private var pendingTrainingClearOnWaveEnd: Boolean = false
    private var liveCombatLoadout: CombatLoadout = CombatLoadout.initial()
    private var trainingCharacterLevelPreset: Int = 0
    private var trainingAbilityPreset: TrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY
    private var pendingLiveCast: PendingLiveCast? = null
    private var pendingLiveCastEffectId: Int? = null
    private val stoneguardState: StoneguardState = StoneguardState()
    private var lastKnockbackTargetUnits: Float = 0f
    private var knockbackConfig: KnockbackConfig = KnockbackConfig.DEFAULT
    private var trainingClockSec: Float = 0f
    private var playerKnockback: ActiveKnockback? = null
    private var trainingPlayerStaggerSec: Float = 0f
    private val wallRecoveryInputBuffer = WallRecoveryInputBuffer()
    private val enemyKnockbacks = mutableMapOf<Int, ActiveKnockback>()
    private var earthProgression: EarthProgressionSession? = null
    private val enemyAttackStates = mutableMapOf<Int, EnemyAttackRuntimeState>()
    private val cooldownScratchKeys = mutableListOf<ElementType>()
    private var lastExitLockedState: Boolean = false
    private var equipmentLoadout: EquipmentLoadout = EquipmentLoadout()
    private var simulationElapsedSec: Float = 0f
    private var isPlayerMovingThisTick: Boolean = false

    private val enemyUpdaterHost = object : TrainingEnemyUpdater.Host {
        override val playerPos: Vec2 get() = this@GameEngine.playerPos
        override val enemies: MutableList<EnemyEntity> get() = this@GameEngine.enemies
        override val projectiles: MutableList<ProjectileEntity> get() = this@GameEngine.projectiles
        override val groundEffects: MutableList<GroundEffectEntity> get() = this@GameEngine.groundEffects
        override val enemyAttackStates: MutableMap<Int, EnemyAttackRuntimeState>
            get() = this@GameEngine.enemyAttackStates
        override val enemyKnockbacks: MutableMap<Int, ActiveKnockback>
            get() = this@GameEngine.enemyKnockbacks
        override val knockbackConfig: KnockbackConfig get() = this@GameEngine.knockbackConfig
        override val isDefeatResetActive: Boolean
            get() = !isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f || pendingProductionDefeatEventKey != null

        override fun allocateEntityId(): Int = nextEntityId++
        override fun moveWithCollision(pos: Vec2, radius: Float, delta: Vec2): Vec2 =
            this@GameEngine.moveWithCollision(pos, radius, delta)
        override fun moveWithCollisionDetailed(
            pos: Vec2,
            radius: Float,
            delta: Vec2,
            preferredDirection: Vec2
        ): CollisionSystem.CollisionMoveResult =
            this@GameEngine.moveWithCollisionDetailed(pos, radius, delta, preferredDirection)
        override fun removeEnemyTelegraphs(enemyId: Int?) =
            this@GameEngine.removeEnemyTelegraphs(enemyId)
        override fun spawnFloatingText(text: String, pos: Vec2, colorArgb: Long) =
            this@GameEngine.spawnFloatingText(text, pos, colorArgb)
        override fun recordEnemyWallDamage(
            enemyId: Int,
            sourceElement: ElementType?,
            hpBefore: Int,
            newHp: Int
        ) {
            if (isAdventureRoomActive()) {
                if (sourceElement != null) {
                    productionEncounterRuntime.recordDamage(enemyId, sourceElement, hpBefore, newHp)
                } else {
                    productionEncounterRuntime.recordUnattributedDamage(enemyId, hpBefore, newHp)
                }
            } else if (sourceElement != null) {
                trainingProgression?.recordDamage(enemyId, sourceElement, hpBefore, newHp)
            } else {
                trainingProgression?.recordUnattributedDamage(enemyId, hpBefore, newHp)
            }
        }
        override fun onEnemyDefeated(enemy: EnemyEntity) {
            if (enemy.isProductionEnemy) {
                handleProductionEnemyDefeated(enemy, queuedEvents)
            } else {
                handleTrainingEnemyDefeated(enemy)
            }
        }
        override fun flushPendingTrainingClear() = this@GameEngine.flushPendingTrainingClear()
        override fun resolveEnemySpec(enemy: EnemyEntity): TrainingEnemySpec? =
            if (enemy.isProductionEnemy) {
                productionEncounterRuntime.combatSpecForEntity(enemy)
            } else {
                TrainingCombat.specFor(enemy.enemyId)
            }
        override fun applyIncomingHitToPlayer(
            attackStatHundredths: Long,
            abilityPower: Double,
            attackingElementLevel: Int,
            knockbackUnits: Float,
            knockbackOrigin: Vec2,
            events: MutableList<EngineEvent>
        ) = applyIncomingTrainingDamageToPlayer(
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackingElementLevel = attackingElementLevel,
            knockbackUnits = knockbackUnits,
            knockbackOrigin = knockbackOrigin,
            events = events
        )
        override fun onEnemyMeleeAttackEnvironment(
            enemy: EnemyEntity,
            origin: Vec2,
            direction: Vec2,
            reach: Float,
            halfWidth: Float,
            knockbackUnits: Float,
            events: MutableList<EngineEvent>
        ) {
            environmentSystem.applyMeleeAttack(
                origin = origin,
                direction = direction,
                reach = reach,
                halfWidth = halfWidth,
                appliedKnockback = knockbackUnits,
                sourceElement = null,
                fromEnemy = true,
                sourceEntityKey = "ENEMY_${enemy.id}",
                sourceEnemyId = enemy.id,
                obstacles = activeObstacles,
                events = events
            )
        }
        override fun onEnemyCircleAttackEnvironment(
            enemy: EnemyEntity,
            center: Vec2,
            radius: Float,
            knockbackUnits: Float,
            events: MutableList<EngineEvent>
        ) {
            environmentSystem.applyCircleAttack(
                center = center,
                radius = radius,
                appliedKnockback = knockbackUnits,
                sourceElement = null,
                fromEnemy = true,
                sourceEntityKey = "ENEMY_${enemy.id}",
                sourceEnemyId = enemy.id,
                events = events
            )
        }
    }

    private val environmentImpactCallbacks = object : EnvironmentSystem.CombatImpactCallbacks {
        override fun onBoulderHitPlayer(
            boulderId: String,
            damage: Int,
            impactSpeed: Float,
            sourceElement: ElementType?,
            fromEnemy: Boolean,
            events: MutableList<EngineEvent>
        ) {
            applyEnvironmentalDamageToPlayer(
                boulderId = boulderId,
                damage = damage,
                impactSpeed = impactSpeed,
                sourceElement = sourceElement,
                fromEnemy = fromEnemy,
                events = events
            )
        }

        override fun onBoulderHitEnemy(
            enemyIndex: Int,
            enemy: EnemyEntity,
            boulderId: String,
            damage: Int,
            impactSpeed: Float,
            sourceElement: ElementType?,
            fromEnemy: Boolean,
            sourceEnemyId: Int?,
            events: MutableList<EngineEvent>
        ) {
            applyEnvironmentalDamageToEnemy(
                enemyIndex = enemyIndex,
                boulderId = boulderId,
                damage = damage,
                impactSpeed = impactSpeed,
                sourceElement = sourceElement,
                fromEnemy = fromEnemy,
                sourceEnemyId = sourceEnemyId,
                events = events
            )
        }

        override fun isPlayerAlive(): Boolean = trainingPlayerHp > 0
    }

    init {
        loadZoneInternal(zone, zone.defaultSpawn, initialFacing = playerFacing)
    }

    fun setMoveInput(input: Vec2) {
        if (!input.x.isFinite() || !input.y.isFinite()) {
            moveInput = Vec2.Zero
            return
        }
        if (defeatHoldRemainingSec > 0f || pendingProductionDefeatEventKey != null || (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f)) {
            moveInput = Vec2.Zero
            return
        }
        val len = input.length()
        moveInput = if (len > 1f) input.normalized() else input
    }

    fun selectElement(element: ElementType) {
        selectedElement = element
    }

    fun setKitingAutoAim(enabled: Boolean) {
        kitingAutoAim = enabled
    }

    fun revealTappedEntity(entityId: String?) {
        tappedEntityId = entityId
        tappedEntityTimerSec = if (entityId != null) 3.0f else 0f
    }

    fun isTrainingRoomActive(): Boolean =
        sessionMode == EngineSessionMode.TRAINING && zone.id == DebugTrainingRoom.ZONE_ID

    fun isAdventureRoomActive(): Boolean =
        sessionMode == EngineSessionMode.ADVENTURE && adventureRoomActive

    fun isLiveNeutralCombatActive(): Boolean =
        (isAdventureRoomActive() && zone.allowLiveCombat) || isTrainingRoomActive()

    fun isTrainingRoomExitLocked(): Boolean =
        isTrainingRoomActive() && enemies.any {
            it.hp > 0 && (
                it.enemyId == TrainingCombat.EARTH_TRAINER_ID ||
                    it.enemyId == TrainingCombat.EARTH_PEON_ID
                )
        }

    fun isEncounterLockedForAdventure(): Boolean =
        isAdventureRoomActive() && zone.isLockedEncounter && enemies.any { it.isProductionEnemy && it.hp > 0 }

    private fun isTrainingWaveLocked(): Boolean {
        val session = trainingProgression
        return isTrainingRoomActive() && session != null &&
            (session.interWaveTimerSec > 0f || !trainingEncounterComplete)
    }

    fun getEnemyAttackStateForTest(enemyId: Int): EnemyAttackRuntimeState? =
        enemyAttackStates[enemyId]

    /**
     * Resolves and loads a production adventure room and entrance from [zoneRegistry].
     * Never mutates engine state or overwrites saved data when the room or entrance is invalid.
     * Restores exact `actualHp` without auto-healing and clears transient combat state.
     */
    fun enterAdventureRoom(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState
    ): AdventureRoomResolution {
        val resolution = ProductionAdventureRoomResolver.resolve(
            zoneRegistry = zoneRegistry,
            roomId = resumeState.roomId,
            entranceId = resumeState.entranceId
        )
        if (resolution !is AdventureRoomResolution.Resolved) {
            return resolution
        }
        clearTrainingCombatState()
        productionEncounterRuntime.clear()
        productionEncounterRuntime.resetVisitRewards()
        pendingProductionDefeatEventKey = null
        defeatHoldRemainingSec = 0f
        adventureTransitionInFlight = false
        sessionMode = EngineSessionMode.ADVENTURE
        adventureRoomActive = true
        debugTrainingRoomEnabled = false
        activeAdventureResume = resumeState.copy(
            entranceId = resolution.resolvedEntranceId,
            dungeonId = resumeState.dungeonId ?: resolution.zone.dungeonId,
            sectionId = resumeState.sectionId ?: resolution.zone.sectionId,
            checkpointId = resumeState.checkpointId ?: resolution.zone.checkpointId
        )
        adventureVisitDefeatedPlacements = resumeState.defeatedEnemyPlacementIds.toMutableSet()
        syncAdventurePermanentState(permanentState)

        loadZoneInternal(
            targetZone = resolution.zone,
            spawnPos = resolution.spawnPos,
            initialFacing = resolution.initialFacing
        )
        val spawned = productionEncounterRuntime.spawnEnemiesForRoom(
            zone = resolution.zone,
            defeatedPlacementIds = adventureVisitDefeatedPlacements,
            nextEntityId = { nextEntityId++ }
        )
        enemies += spawned
        lastExitLockedState = isEncounterLockedForAdventure()

        val maxHp = (adventurePermanentStats?.maxHpWhole ?: 1L).toInt().coerceAtLeast(1)
        val actualHp = permanentState.actualHp.toInt().coerceIn(0, maxHp)
        trainingPlayerMaxHp = maxHp
        trainingPlayerHp = actualHp
        playerMaxHp = maxHp
        playerHp = actualHp
        selectedElement = ElementType.NEUTRAL
        showBanner("${resolution.zone.title} (${resolution.zone.id})", 2.4f)
        return resolution
    }

    /**
     * Updates derived adventure stats and loadouts from authoritative [AdventurePermanentState]
     * without resetting the room or healing the player.
     */
    fun syncAdventurePermanentState(permanentState: AdventurePermanentState) {
        activeAdventurePermanent = permanentState
        val charLevel = ExperienceCurve.levelForXpUnits(permanentState.characterXpUnits)
        val trainingRanks = permanentState.training.toDomain().toCharacterTrainingRanks()
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = charLevel,
            trainingRanks = trainingRanks
        )
        adventurePermanentStats = stats
        adventureNeutralLevel = permanentState.elements
            .firstOrNull { it.element == ElementType.NEUTRAL && it.acquired }
            ?.let { ExperienceCurve.levelForXpUnits(it.xpUnits) }
            ?: NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        adventureDefenseTrainingRanks = trainingRanks.defenseRanks
        adventureCharacterLevel = charLevel
        adventureCharacterXpProgress = permanentState.characterTrack().progressRatio.toFloat().coerceIn(0f, 1f)
        liveCombatLoadout = permanentState.combatLoadout
        equipmentLoadout = permanentState.equipmentLoadout
        val maxHp = stats.maxHpWhole.toInt().coerceAtLeast(1)
        trainingPlayerMaxHp = maxHp
        playerMaxHp = maxHp
        if (explicitWorldPhases == null) {
            environmentSystem.setActivePhases(permanentState.progressionIds, queuedEvents)
            rebuildActiveObstacles(permanentState.progressionIds, ensurePlayerUnstuck = true)
        }
    }

    fun completeAdventureTransition(targetResume: AdventureResumeState) {
        activeAdventureResume = targetResume
        adventureVisitDefeatedPlacements = targetResume.defeatedEnemyPlacementIds.toMutableSet()
        adventureTransitionInFlight = false
    }

    fun clearAdventureTransitionInFlight() {
        adventureTransitionInFlight = false
    }

    /**
     * Enters Training Grounds directly without touching any production room or save.
     * Intended strictly for the isolated BuildConfig.DEBUG Training Grounds session.
     */
    fun enterStandaloneTrainingGrounds() {
        sessionMode = EngineSessionMode.TRAINING
        adventureRoomActive = false
        activeAdventurePermanent = null
        activeAdventureResume = null
        adventureVisitDefeatedPlacements.clear()
        productionEncounterRuntime.clear()
        productionEncounterRuntime.resetVisitRewards()
        pendingProductionDefeatEventKey = null
        adventureTransitionInFlight = false
        adventurePermanentStats = null
        adventureNeutralLevel = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        adventureDefenseTrainingRanks = 0L
        adventureCharacterXpProgress = 0f
        adventureCharacterLevel = 0
        debugTrainingRoomEnabled = true
        val trainingZone = DebugTrainingRoom.createDefinition()
        loadZoneInternal(
            trainingZone,
            DebugTrainingRoom.DEFAULT_SPAWN,
            initialFacing = DebugTrainingRoom.INITIAL_FACING
        )
        selectedElement = ElementType.NEUTRAL
    }

    fun currentNeutralCombatStats(): PermanentCharacterStats {
        val baseStats = if (isAdventureRoomActive()) {
            adventurePermanentStats ?: CharacterStatsCalculator.calculate(characterLevel = 0)
        } else when (activeTrainingEncounter) {
            TrainingEncounter.OPENING_SEQUENCE ->
                trainingProgression?.permanentStats ?: baseOpeningNeutralStats
            TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.permanentStats
                    ?: CharacterStatsCalculator.calculate(characterLevel = EarthProgressionSession.START_CHARACTER_LEVEL)
            else -> CharacterStatsCalculator.calculate(characterLevel = trainingCharacterLevelPreset)
        }
        if (composureRemainingSec <= 0f) return baseStats
        return baseStats.copy(
            defenseHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.defenseHundredths
            ),
            closeAttackHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.closeAttackHundredths
            ),
            farAttackHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.farAttackHundredths
            )
        )
    }

    fun effectiveTrainingAbilityPreset(): TrainingAbilityPreset = when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE -> TrainingAbilityPreset.NEUTRAL_ONLY
        TrainingEncounter.EARTH_PROGRESSION -> {
            val unlocked = earthProgression?.unlockedEarthAbilities.orEmpty()
            when {
                EarthAbility.BOULDER_TOSS in unlocked || EarthAbility.STONEGUARD in unlocked ->
                    TrainingAbilityPreset.EARTH_COMPLETE
                EarthAbility.STONEBREAKER in unlocked -> TrainingAbilityPreset.EARTH_TRAINER
                else -> TrainingAbilityPreset.NEUTRAL_ONLY
            }
        }
        else -> trainingAbilityPreset
    }

    fun liveCombatLoadout(): CombatLoadout = if (isAdventureRoomActive()) {
        liveCombatLoadout
    } else when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE -> CombatLoadout.initial()
        TrainingEncounter.EARTH_PROGRESSION -> earthProgression?.loadout ?: CombatLoadout.initial()
        else -> liveCombatLoadout
    }

    fun setLiveCombatLoadout(loadout: CombatLoadout) {
        liveCombatLoadout = loadout
    }

    fun setStoneguardTrainerMoveOverride(overrideFactor: Float?) {
        stoneguardState.trainerMoveMultiplierOverride = overrideFactor
    }

    private fun activeWeaponForCurrentMode(): EquipmentItem? {
        if (!isLiveNeutralCombatActive()) return null
        if (!isAdventureRoomActive() && activeTrainingEncounter == TrainingEncounter.OPENING_SEQUENCE) return null
        return equipmentLoadout.equippedWeapon()
    }

    fun equipmentLoadoutSnapshot(): EquipmentLoadout = equipmentLoadout

    fun evaluateEquipmentChangePermission(
        allowTrainingDummyException: Boolean = isTrainingRoomActive()
    ): EquipmentChangePermission {
        val dummyAllowed = allowTrainingDummyException && isTrainingRoomActive()
        val isWaveLocked = isTrainingWaveLocked() || isEncounterLockedForAdventure()
        return EquipmentPermissionEvaluator.evaluate(
            enemies = enemies,
            allowTrainingDummyException = dummyAllowed,
            isEncounterWaveLocked = isWaveLocked,
            isAttackCommitted = pendingLiveCast != null,
            isDisplacementUnresolved = playerKnockback != null || trainingPlayerStaggerSec > 0f ||
                (playerKnockback?.let { it.wallContacted && !it.wallPenaltyResolved } == true),
            isDefeated = defeatHoldRemainingSec > 0f || pendingProductionDefeatEventKey != null ||
                (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f)
        )
    }

    fun setSyntheticEquipmentOwned(item: EquipmentItem, owned: Boolean): EquipmentChangePermission {
        if (!debugTrainingRoomEnabled || isAdventureRoomActive()) {
            return EquipmentChangePermission(false, "Debug equipment is disabled.")
        }
        if (!owned && equipmentLoadout.isEquipped(item.id)) {
            val permission = evaluateEquipmentChangePermission()
            if (!permission.allowed) return permission
        }
        equipmentLoadout = equipmentLoadout.withOwned(item.id, owned)
        return EquipmentChangePermission.ALLOWED
    }

    fun equipItem(itemId: String): EquipmentChangePermission {
        if (!equipmentLoadout.isOwned(itemId)) {
            return EquipmentChangePermission(false, "Item is not owned.")
        }
        val item = DebugEquipmentCatalog.findById(itemId)
            ?: return EquipmentChangePermission(false, "Unknown equipment item.")
        val permission = evaluateEquipmentChangePermission()
        if (!permission.allowed) return permission
        equipmentLoadout = equipmentLoadout.withEquipped(item)
        return EquipmentChangePermission.ALLOWED
    }

    fun unequipSlot(slot: EquipmentSlot): EquipmentChangePermission {
        if (equipmentLoadout.equippedId(slot) == null) {
            return EquipmentChangePermission.ALLOWED
        }
        val permission = evaluateEquipmentChangePermission()
        if (!permission.allowed) return permission
        equipmentLoadout = equipmentLoadout.withoutSlot(slot)
        return EquipmentChangePermission.ALLOWED
    }

    fun previewResolvedAbility(
        element: ElementType,
        gesture: CombatKeyGesture,
        weapon: EquipmentItem?
    ): ResolvedAbilitySpec? {
        val base = LiveBaseAbilitySpecs.baseFor(element, gesture) ?: return null
        return EquipmentModifierResolver.resolveAbility(base, weapon)
    }

    fun setTrainingCharacterLevelPreset(level: Int): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (level !in TRAINING_CHARACTER_LEVEL_PRESETS) return false
        trainingCharacterLevelPreset = level
        if (activeTrainingEncounter != TrainingEncounter.OPENING_SEQUENCE &&
            activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION
        ) {
            resetActiveTrainingEncounter(
                bannerText = "${activeTrainingEncounter.displayName} · Lv $level ready.",
                preserveSequenceProgress = false
            )
        }
        return true
    }

    fun setTrainingAbilityPreset(preset: TrainingAbilityPreset): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        trainingAbilityPreset = preset
        if (activeTrainingEncounter != TrainingEncounter.OPENING_SEQUENCE &&
            activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION
        ) {
            liveCombatLoadout = preset.buildLoadout()
            resetActiveTrainingEncounter(
                bannerText = "${activeTrainingEncounter.displayName} · ${preset.displayName} ready.",
                preserveSequenceProgress = false
            )
        }
        return true
    }

    fun advanceEarthProgressionToPeon(): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION) return false
        val session = earthProgression ?: return false
        if (!session.advanceToPeonTransition()) return false
        resetActiveTrainingEncounter(
            bannerText = "Lv 4 Well · Earth Peon ready.",
            preserveSequenceProgress = true
        )
        return true
    }

    fun spawnEarthProgressionPracticeTarget(): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION) return false
        val session = earthProgression ?: return false
        if (session.stage != EarthProgressionStage.COMPLETE) return false
        enemyAttackStates.clear()
        clearKnockbackState()
        cancelPendingLiveCast()
        neutralCastLockSec = 0f
        globalCastLockSec = 0f
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        projectiles.clear()
        groundEffects.clear()
        enemies.clear()
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        trainingPlayerMaxHp = session.maxHpWhole
        trainingPlayerHp = trainingPlayerMaxHp
        playerPos = clampToZoneShape(DebugTrainingRoom.DEFAULT_SPAWN)
        playerFacing = DebugTrainingRoom.INITIAL_FACING
        enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
        showBanner("Practice target ready · acquired Earth abilities active.", 2.4f)
        return true
    }

    internal fun clearElementCooldownForTest(element: ElementType) {
        elementCooldowns.remove(element)
        elementCooldownMax.remove(element)
    }

    internal fun setNeutralLevelForTest(level: Int) {
        trainingProgression?.setNeutralLevelForTest(level)
    }

    internal fun setEarthLevelForTest(level: Int) {
        earthProgression?.setEarthLevelForTest(level)
    }

    internal fun setDefenseTrainingPointsForTest(rawPoints: Long) {
        trainingProgression?.setDefenseTrainingPointsForTest(rawPoints)
        earthProgression?.setDefenseTrainingPointsForTest(rawPoints)
    }

    internal fun triggerIncomingHitForTest(
        attackStatHundredths: Long,
        abilityPower: Double,
        attackingElementLevel: Int,
        knockbackUnits: Float,
        knockbackOrigin: Vec2
    ): List<EngineEvent> {
        val events = mutableListOf<EngineEvent>()
        applyIncomingTrainingDamageToPlayer(
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackingElementLevel = attackingElementLevel,
            knockbackUnits = knockbackUnits,
            knockbackOrigin = knockbackOrigin,
            events = events
        )
        return events
    }

    internal fun pendingLiveCastAttackingElementLevelForTest(): Int? =
        pendingLiveCast?.attackingElementLevel

    internal fun applyEnemyKnockbackForTest(
        enemyId: Int,
        direction: Vec2,
        totalDistance: Float,
        sourceElement: ElementType?,
        wallImpactDamage: Int = knockbackConfig.wallImpactDamageHp
    ) {
        enemyKnockbacks[enemyId] = ActiveKnockback(
            direction = direction.normalized(),
            totalDistance = totalDistance,
            durationSec = knockbackConfig.durationSec,
            wallImpactDamage = wallImpactDamage,
            wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec,
            sourceElement = sourceElement
        )
    }

    internal fun trainingDamageLedgerForTest(enemyId: Int): EnemyDamageLedger? =
        trainingProgression?.ledgerFor(enemyId)

    /**
     * Cleanly cancels an active windup cast without applying unreleased damage,
     * spawning a projectile, or consuming the attack's completed cooldown.
     */
    fun cancelPendingLiveCast(): Boolean {
        if (pendingLiveCast == null) return false
        pendingLiveCastEffectId?.let { effId ->
            groundEffects.removeAll { it.id == effId }
        }
        pendingLiveCast = null
        pendingLiveCastEffectId = null
        return true
    }

    fun castLiveAbility(element: ElementType, gesture: CombatKeyGesture): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (defeatHoldRemainingSec > 0f || pendingProductionDefeatEventKey != null || trainingDefeatResetSec > 0f) return false
        if (trainingPlayerStaggerSec > 0f || playerKnockback != null) return false
        val activeLoadout = liveCombatLoadout()
        if (!activeLoadout.isEquipped(element)) return false
        val gestureUnlocked = if (isAdventureRoomActive()) {
            element == ElementType.NEUTRAL
        } else if (activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION) {
            earthProgression?.isGestureUnlocked(element, gesture) == true
        } else {
            effectiveTrainingAbilityPreset().isGestureUnlocked(element, gesture)
        }
        if (!gestureUnlocked) return false
        if (pendingLiveCast != null) return false
        if (neutralCastLockSec > 0f) return false
        if ((elementCooldowns[element] ?: 0f) > 0f) return false

        return when (element) {
            ElementType.NEUTRAL -> castNeutralAbilityInternal(NeutralGestureMapping.abilityFor(gesture))
            ElementType.EARTH -> castEarthAbilityInternal(EarthGestureMapping.abilityFor(gesture))
            else -> false
        }
    }

    fun castNeutralAbility(ability: NeutralAbility): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (defeatHoldRemainingSec > 0f || pendingProductionDefeatEventKey != null || trainingDefeatResetSec > 0f) return false
        if (trainingPlayerStaggerSec > 0f || playerKnockback != null) return false
        if (pendingLiveCast != null) return false
        if (neutralCastLockSec > 0f) return false
        if ((elementCooldowns[ElementType.NEUTRAL] ?: 0f) > 0f) return false

        return castNeutralAbilityInternal(ability)
    }

    private fun castNeutralAbilityInternal(ability: NeutralAbility): Boolean = when (ability) {
        NeutralAbility.STRIKE -> castNeutralStrike()
        NeutralAbility.SLINGSHOT -> castNeutralSlingshot()
        NeutralAbility.COMPOSURE -> castNeutralComposure()
    }

    private fun castEarthAbilityInternal(ability: EarthAbility): Boolean = when (ability) {
        EarthAbility.STONEBREAKER -> startEarthStonebreakerWindUp()
        EarthAbility.BOULDER_TOSS -> startEarthBoulderTossWindUp()
        EarthAbility.STONEGUARD -> castEarthStoneguard()
    }

    private fun startEarthStonebreakerWindUp(): Boolean {
        val resolved = EquipmentModifierResolver.resolveAbility(
            base = LiveBaseAbilitySpecs.EARTH_STONEBREAKER,
            equippedWeapon = activeWeaponForCurrentMode()
        )
        val dir = resolveNeutralAimDirection(resolved.reachUnits + 70f)
        val stats = currentNeutralCombatStats()
        val castId = nextEntityId++
        val effectId = nextEntityId++
        pendingLiveCast = PendingLiveCast(
            id = castId,
            element = ElementType.EARTH,
            gesture = CombatKeyGesture.TAP,
            earthAbility = EarthAbility.STONEBREAKER,
            committedFacing = dir,
            remainingWindUpSec = resolved.windUpSec,
            totalWindUpSec = resolved.windUpSec,
            moveSpeedFactor = resolved.moveSpeedFactor,
            postReleaseCastLockSec = resolved.castLockSec,
            releaseCooldownSec = resolved.cooldownSec,
            attackStatHundredths = stats.closeAttackHundredths,
            abilityPower = resolved.power,
            attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.EARTH),
            knockbackTargetUnits = resolved.knockbackUnits,
            reachUnits = resolved.reachUnits,
            widthUnits = resolved.widthUnits,
            impactVisualSec = resolved.impactVisualSec
        )
        pendingLiveCastEffectId = effectId
        groundEffects += GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.RECT_PREP,
            element = ElementType.EARTH,
            position = playerPos,
            facing = dir,
            radius = resolved.reachUnits,
            remainingSec = resolved.windUpSec,
            totalSec = resolved.windUpSec,
            damage = 0,
            fromPlayer = true,
            length = resolved.reachUnits,
            width = resolved.widthUnits
        )
        return true
    }

    private fun startEarthBoulderTossWindUp(): Boolean {
        val dir = resolveNeutralAimDirection(EarthAbilitySpecs.BOULDER_TOSS_MAX_RANGE_UNITS)
        val stats = currentNeutralCombatStats()
        val castId = nextEntityId++
        val effectId = nextEntityId++
        pendingLiveCast = PendingLiveCast(
            id = castId,
            element = ElementType.EARTH,
            gesture = CombatKeyGesture.FLICK_UP,
            earthAbility = EarthAbility.BOULDER_TOSS,
            committedFacing = dir,
            remainingWindUpSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            totalWindUpSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            moveSpeedFactor = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_MOVE_FACTOR,
            postReleaseCastLockSec = EarthAbilitySpecs.BOULDER_TOSS_CAST_LOCK_SEC,
            releaseCooldownSec = EarthAbilitySpecs.BOULDER_TOSS_COOLDOWN_SEC,
            attackStatHundredths = stats.farAttackHundredths,
            abilityPower = EarthAbilitySpecs.BOULDER_TOSS_POWER,
            attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.EARTH),
            knockbackTargetUnits = EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS
        )
        pendingLiveCastEffectId = effectId
        groundEffects += GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.TELEGRAPH,
            element = ElementType.EARTH,
            position = playerPos + dir * 24f,
            facing = dir,
            radius = EarthAbilitySpecs.BOULDER_TOSS_RADIUS,
            remainingSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            totalSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            damage = 0,
            fromPlayer = true
        )
        return true
    }

    private fun castEarthStoneguard(): Boolean {
        if (stoneguardState.isActive) return false
        val granted = stoneguardState.activate(displayedMaxHp = trainingPlayerMaxHp)
        applySharedLiveCooldown(ElementType.EARTH, EarthAbilitySpecs.STONEGUARD_COOLDOWN_SEC)
        neutralCastLockSec = EarthAbilitySpecs.STONEGUARD_CAST_LOCK_SEC
        spawnFloatingText("GUARD +$granted", playerPos + Vec2(0f, -40f), GamePalette.EARTH_GREEN)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        return true
    }

    private fun releasePendingLiveCast(cast: PendingLiveCast, events: MutableList<EngineEvent>) {
        pendingLiveCastEffectId?.let { effId ->
            groundEffects.removeAll { it.id == effId }
        }
        pendingLiveCast = null
        pendingLiveCastEffectId = null
        applySharedLiveCooldown(cast.element, cast.releaseCooldownSec)
        neutralCastLockSec = cast.postReleaseCastLockSec

        when (cast.earthAbility) {
            EarthAbility.STONEBREAKER -> {
                val reach = if (cast.reachUnits > 0f) cast.reachUnits else EarthAbilitySpecs.STONEBREAKER_REACH_UNITS
                val width = if (cast.widthUnits > 0f) cast.widthUnits else EarthAbilitySpecs.STONEBREAKER_WIDTH_UNITS
                val halfWidth = width * 0.5f
                val visualSec = if (cast.impactVisualSec > 0f) {
                    cast.impactVisualSec
                } else {
                    EarthAbilitySpecs.STONEBREAKER_IMPACT_VISUAL_SEC
                }
                events += EngineEvent.SoundTriggered(GameSoundEffect.CAST_CLOSE)
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.RECT_SLASH,
                    element = ElementType.EARTH,
                    position = playerPos,
                    facing = cast.committedFacing,
                    radius = reach,
                    remainingSec = visualSec,
                    totalSec = visualSec,
                    damage = 0,
                    fromPlayer = true,
                    length = reach,
                    width = width
                )
                lastKnockbackTargetUnits = cast.knockbackTargetUnits
                val hitIds = mutableSetOf<Int>()
                for (ei in enemies.indices) {
                    val enemy = enemies[ei]
                    if (enemy.hp <= 0 || enemy.id in hitIds) continue
                    val inRect = CollisionSystem.intersectsOrientedRectCircle(
                        origin = playerPos,
                        direction = cast.committedFacing,
                        reach = reach,
                        halfWidth = halfWidth,
                        circleCenter = enemy.position,
                        circleRadius = enemy.radius
                    )
                    if (!inRect) continue
                    if (CollisionSystem.segmentIntersectsObstacle(playerPos, enemy.position, activeObstacles)) {
                        continue
                    }
                    hitIds += enemy.id
                    val kbDir = if (enemy.position.distanceTo(playerPos) > 0.001f) {
                        (enemy.position - playerPos).normalized()
                    } else {
                        cast.committedFacing.normalized()
                    }
                    applyLiveTrainingDamage(
                        index = ei,
                        attackStatHundredths = cast.attackStatHundredths,
                        abilityPower = cast.abilityPower,
                        attackElement = ElementType.EARTH,
                        attackingElementLevel = cast.attackingElementLevel,
                        effectiveness = EarthAbilitySpecs.EARTH_NEUTRAL_TARGET_EFFECTIVENESS,
                        knockbackTargetUnits = cast.knockbackTargetUnits,
                        knockbackDirection = kbDir,
                        events = events
                    )
                    if (pendingTrainingClearOnWaveEnd) break
                }
                environmentSystem.applyMeleeAttack(
                    origin = playerPos,
                    direction = cast.committedFacing,
                    reach = reach,
                    halfWidth = halfWidth,
                    appliedKnockback = cast.knockbackTargetUnits,
                    sourceElement = ElementType.EARTH,
                    fromEnemy = false,
                    sourceEntityKey = EnvironmentSystem.PLAYER_CREATURE_KEY,
                    obstacles = activeObstacles,
                    events = events
                )
                flushPendingTrainingClear()
            }

            EarthAbility.BOULDER_TOSS -> {
                events += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)
                lastKnockbackTargetUnits = cast.knockbackTargetUnits
                projectiles += ProjectileEntity(
                    id = nextEntityId++,
                    fromPlayer = true,
                    element = ElementType.EARTH,
                    position = playerPos,
                    velocity = cast.committedFacing * EarthAbilitySpecs.BOULDER_TOSS_SPEED_UNITS_PER_SEC,
                    radius = EarthAbilitySpecs.BOULDER_TOSS_RADIUS,
                    damage = 0,
                    remainingDistance = EarthAbilitySpecs.BOULDER_TOSS_MAX_RANGE_UNITS,
                    piercing = false,
                    aoeOnHitRadius = 0f,
                    visual = ProjectileVisual.BOULDER,
                    isNeutralTrainingProjectile = true,
                    neutralAttackHundredths = cast.attackStatHundredths,
                    neutralAbilityPower = cast.abilityPower,
                    liveAttackElement = ElementType.EARTH,
                    liveAttackElementLevel = cast.attackingElementLevel,
                    liveAttackEffectiveness = EarthAbilitySpecs.EARTH_NEUTRAL_TARGET_EFFECTIVENESS,
                    knockbackTargetUnits = cast.knockbackTargetUnits
                )
            }

            else -> Unit
        }
    }

    private fun applySharedLiveCooldown(activatedElement: ElementType, durationSec: Float) {
        LiveAbilityCooldownCalculator.applySharedCooldown(
            cooldowns = elementCooldowns,
            cooldownMax = elementCooldownMax,
            activatedElement = activatedElement,
            abilityCooldownSec = durationSec,
            equippedElements = liveCombatLoadout().equippedBySlot.values
        )
    }

    private fun resolveNeutralAimDirection(aimRange: Float): Vec2 {
        if (kitingAutoAim) {
            val nearest = enemies
                .filter { it.hp > 0 && it.position.distanceTo(playerPos) <= aimRange }
                .minByOrNull { it.position.distanceTo(playerPos) }
            if (nearest != null) {
                playerFacing = (nearest.position - playerPos).normalized()
            }
        }
        return playerFacing.normalized()
    }

    private fun castNeutralStrike(): Boolean {
        val resolved = EquipmentModifierResolver.resolveAbility(
            base = LiveBaseAbilitySpecs.NEUTRAL_STRIKE,
            equippedWeapon = activeWeaponForCurrentMode()
        )
        val dir = resolveNeutralAimDirection(resolved.reachUnits + 70f)
        val stats = currentNeutralCombatStats()
        val attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.NEUTRAL)
        applySharedLiveCooldown(ElementType.NEUTRAL, resolved.cooldownSec)
        neutralCastLockSec = resolved.castLockSec
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_CLOSE)

        groundEffects += GroundEffectEntity(
            id = nextEntityId++,
            kind = GroundEffectKind.RECT_SLASH,
            element = ElementType.NEUTRAL,
            position = playerPos,
            facing = dir,
            radius = resolved.reachUnits,
            remainingSec = resolved.impactVisualSec,
            totalSec = resolved.impactVisualSec,
            damage = 0,
            fromPlayer = true,
            length = resolved.reachUnits,
            width = resolved.widthUnits
        )
        if (resolved.knockbackUnits > 0f) {
            lastKnockbackTargetUnits = resolved.knockbackUnits
        }

        val hitIds = mutableSetOf<Int>()
        for (ei in enemies.indices) {
            val enemy = enemies[ei]
            if (enemy.hp <= 0 || enemy.id in hitIds) continue
            val inRect = CollisionSystem.intersectsOrientedRectCircle(
                origin = playerPos,
                direction = dir,
                reach = resolved.reachUnits,
                halfWidth = resolved.halfWidthUnits,
                circleCenter = enemy.position,
                circleRadius = enemy.radius
            )
            if (!inRect) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, enemy.position, activeObstacles)) {
                continue
            }
            hitIds += enemy.id
            val kbDir = if (enemy.position.distanceTo(playerPos) > 0.001f) {
                (enemy.position - playerPos).normalized()
            } else {
                dir.normalized()
            }
            applyLiveTrainingDamage(
                index = ei,
                attackStatHundredths = stats.closeAttackHundredths,
                abilityPower = resolved.power,
                attackElement = ElementType.NEUTRAL,
                attackingElementLevel = attackingElementLevel,
                effectiveness = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS,
                knockbackTargetUnits = resolved.knockbackUnits,
                knockbackDirection = kbDir,
                events = queuedEvents
            )
            if (pendingTrainingClearOnWaveEnd) break
        }
        environmentSystem.applyMeleeAttack(
            origin = playerPos,
            direction = dir,
            reach = resolved.reachUnits,
            halfWidth = resolved.halfWidthUnits,
            appliedKnockback = resolved.knockbackUnits,
            sourceElement = ElementType.NEUTRAL,
            fromEnemy = false,
            sourceEntityKey = EnvironmentSystem.PLAYER_CREATURE_KEY,
            obstacles = activeObstacles,
            events = queuedEvents
        )
        flushPendingTrainingClear()
        return true
    }

    private fun castNeutralSlingshot(): Boolean {
        val dir = resolveNeutralAimDirection(NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS)
        val stats = currentNeutralCombatStats()
        val attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.NEUTRAL)
        applySharedLiveCooldown(ElementType.NEUTRAL, NeutralAbilitySpecs.SLINGSHOT_COOLDOWN_SEC)
        neutralCastLockSec = NeutralAbilitySpecs.SLINGSHOT_CAST_LOCK_SEC
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)

        projectiles += ProjectileEntity(
            id = nextEntityId++,
            fromPlayer = true,
            element = ElementType.NEUTRAL,
            position = playerPos,
            velocity = dir * NeutralAbilitySpecs.SLINGSHOT_SPEED_UNITS_PER_SEC,
            radius = NeutralAbilitySpecs.SLINGSHOT_PROJECTILE_RADIUS,
            damage = 0,
            remainingDistance = NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS,
            piercing = false,
            aoeOnHitRadius = 0f,
            visual = ProjectileVisual.ORB,
            isNeutralTrainingProjectile = true,
            neutralAttackHundredths = stats.farAttackHundredths,
            neutralAbilityPower = NeutralAbilitySpecs.SLINGSHOT_POWER,
            liveAttackElement = ElementType.NEUTRAL,
            liveAttackElementLevel = attackingElementLevel,
            liveAttackEffectiveness = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS
        )
        return true
    }

    private fun castNeutralComposure(): Boolean {
        applySharedLiveCooldown(ElementType.NEUTRAL, NeutralAbilitySpecs.COMPOSURE_COOLDOWN_SEC)
        neutralCastLockSec = NeutralAbilitySpecs.COMPOSURE_CAST_LOCK_SEC
        composureRemainingSec = NeutralAbilitySpecs.COMPOSURE_DURATION_SEC
        spawnFloatingText("COMPOSURE", playerPos + Vec2(0f, -38f), GamePalette.NEUTRAL_GRAY)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        return true
    }

    private fun resolveLiveAttackingElementLevel(element: ElementType): Int = when (element) {
        ElementType.NEUTRAL -> if (isAdventureRoomActive()) {
            adventureNeutralLevel
        } else {
            trainingProgression?.neutralTrack?.level ?: NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        }
        ElementType.EARTH -> earthProgression?.earthTrack?.level
            ?: EarthAbilitySpecs.EARTH_TEST_ELEMENT_LEVEL
        else -> NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
    }

    private fun currentEarnedDefenseTrainingRanks(): Long = if (isAdventureRoomActive()) {
        adventureDefenseTrainingRanks
    } else when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE ->
            trainingProgression?.training?.toCharacterTrainingRanks()?.defenseRanks ?: 0L
        TrainingEncounter.EARTH_PROGRESSION ->
            earthProgression?.training?.toCharacterTrainingRanks()?.defenseRanks ?: 0L
        else -> 0L
    }

    fun selectTrainingEncounter(encounter: TrainingEncounter): Boolean {
        if (!isTrainingRoomActive()) return false
        activeTrainingEncounter = encounter
        val banner = when (encounter) {
            TrainingEncounter.OPENING_SEQUENCE -> TrainingProgressionSession.OPENING_WAVES.first().label
            TrainingEncounter.EARTH_PROGRESSION -> EarthProgressionStage.TRAINER.label
            else -> "${encounter.displayName} ready."
        }
        resetActiveTrainingEncounter(bannerText = banner, preserveSequenceProgress = false)
        return true
    }

    fun setEnvironmentalPracticeIncludeHostile(enabled: Boolean): Boolean {
        if (!isTrainingRoomActive()) return false
        if (environmentalPracticeIncludeHostile == enabled) return false
        environmentalPracticeIncludeHostile = enabled
        if (activeTrainingEncounter == TrainingEncounter.ENVIRONMENTAL_PRACTICE) {
            val label = if (enabled) {
                "Environmental Practice · Hostile Rat added."
            } else {
                "Environmental Practice · Hostile Rat removed."
            }
            resetActiveTrainingEncounter(bannerText = label, preserveSequenceProgress = false)
        }
        return true
    }

    private fun spawnAndRegisterOpeningWave(session: TrainingProgressionSession) {
        session.clearActiveEnemyTracking()
        val spawns = TrainingCombat.spawnOpeningWave(session.waveIndex) { nextEntityId++ }
        spawns.forEach { spawn ->
            enemies += spawn.enemy
            session.registerEnemy(spawn.enemy.id, spawn.slotKey, spawn.rewardSpec)
        }
    }

    private fun clearLevelUpNotice() {
        levelUpNoticeText = null
        neutralLevelUpNoticeText = null
        levelUpNoticeTimerSec = 0f
    }

    private fun removeEnemyTelegraphs(enemyId: Int? = null) {
        groundEffects.removeAll { eff ->
            val isEnemyTelegraph = eff.kind == GroundEffectKind.TELEGRAPH ||
                (eff.kind == GroundEffectKind.RECT_PREP && !eff.fromPlayer)
            isEnemyTelegraph && (enemyId == null || eff.ownerEnemyId == enemyId)
        }
    }

    private fun flushPendingTrainingClear() {
        if (!pendingTrainingClearOnWaveEnd) return
        pendingTrainingClearOnWaveEnd = false
        projectiles.clear()
        removeEnemyTelegraphs(enemyId = null)
    }

    private fun resetActiveTrainingEncounter(
        bannerText: String,
        preserveSequenceProgress: Boolean = false
    ) {
        trainingTargetRespawnSec = 0f
        neutralCastLockSec = 0f
        globalCastLockSec = 0f
        composureRemainingSec = 0f
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        lastKnockbackTargetUnits = 0f
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        moveInput = Vec2.Zero
        if (zone.id == DebugTrainingRoom.ZONE_ID) {
            zone = when (activeTrainingEncounter) {
                TrainingEncounter.KNOCKBACK_PRACTICE -> DebugTrainingRoom.createDefinition(
                    obstacles = DebugTrainingRoom.createKnockbackPracticeObstacles()
                )
                TrainingEncounter.ENVIRONMENTAL_PRACTICE ->
                    DebugTrainingRoom.createEnvironmentalPracticeDefinition()
                else -> DebugTrainingRoom.createDefinition()
            }
            environmentSystem.stopAllBoulderMovementAudio(queuedEvents)
            environmentSystem.loadRoom(
                roomId = zone.id,
                definition = zone.environment,
                activePhases = currentEffectiveWorldPhases()
            )
            contextualInteractionResolver.reset()
        }
        playerPos = clampToZoneShape(DebugTrainingRoom.DEFAULT_SPAWN)
        playerFacing = DebugTrainingRoom.INITIAL_FACING
        projectiles.clear()
        groundEffects.clear()
        floatingTexts.clear()
        enemies.clear()
        enemyAttackStates.clear()

        when (activeTrainingEncounter) {
            TrainingEncounter.OPENING_SEQUENCE -> {
                earthProgression = null
                val session = if (preserveSequenceProgress && trainingProgression != null) {
                    trainingProgression!!.also { it.clearInterWaveTimer() }
                } else {
                    clearLevelUpNotice()
                    lastXpLevelUpEventId = 0L
                    TrainingProgressionSession().also { trainingProgression = it }
                }
                trainingPlayerMaxHp = session.maxHpWhole
                trainingPlayerHp = trainingPlayerMaxHp
                spawnAndRegisterOpeningWave(session)
            }
            TrainingEncounter.EARTH_PROGRESSION -> {
                trainingProgression = null
                clearLevelUpNotice()
                lastXpLevelUpEventId = 0L
                val session = if (preserveSequenceProgress && earthProgression != null) {
                    earthProgression!!
                } else {
                    EarthProgressionSession().also { earthProgression = it }
                }
                trainingPlayerMaxHp = session.maxHpWhole
                trainingPlayerHp = trainingPlayerMaxHp
                when (session.stage) {
                    EarthProgressionStage.TRAINER -> {
                        enemies += TrainingCombat.createEnemy(
                            entityId = nextEntityId++,
                            spec = TrainingCombat.EARTH_TRAINER_SPEC,
                            position = TrainingCombat.EARTH_TRAINER_SPAWN
                        )
                    }
                    EarthProgressionStage.PEON -> {
                        enemies += TrainingCombat.createEnemy(
                            entityId = nextEntityId++,
                            spec = TrainingCombat.EARTH_PEON_SPEC,
                            position = TrainingCombat.EARTH_PEON_SPAWN
                        )
                    }
                    EarthProgressionStage.COMPLETE -> {
                        enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
                    }
                    EarthProgressionStage.AWAITING_PEON_TRANSITION -> Unit
                }
            }
            else -> {
                trainingProgression = null
                earthProgression = null
                clearLevelUpNotice()
                lastXpLevelUpEventId = 0L
                val stats = CharacterStatsCalculator.calculate(characterLevel = trainingCharacterLevelPreset)
                trainingPlayerMaxHp = stats.maxHpWhole.toInt()
                trainingPlayerHp = trainingPlayerMaxHp
                enemies += TrainingCombat.spawnEncounter(activeTrainingEncounter) { nextEntityId++ }
                if (activeTrainingEncounter == TrainingEncounter.ENVIRONMENTAL_PRACTICE &&
                    environmentalPracticeIncludeHostile
                ) {
                    enemies += TrainingCombat.createEnemy(
                        entityId = nextEntityId++,
                        spec = TrainingCombat.COMMON_RAT_SPEC,
                        position = DebugTrainingRoom.ENV_PRACTICE_HOSTILE_RAT_POS
                    )
                }
            }
        }
        syncExitLockTransitionEvent(lockReason = activeTrainingEncounter.displayName)
        showBanner(bannerText, 2.2f)
    }

    private fun syncExitLockTransitionEvent(lockReason: String) {
        val nowLocked = isTrainingRoomExitLocked()
        if (nowLocked && !lastExitLockedState) {
            queuedEvents += EngineEvent.BossDoorLocked(lockReason)
        }
        lastExitLockedState = nowLocked
    }

    private fun clearKnockbackState() {
        playerKnockback = null
        trainingPlayerStaggerSec = 0f
        wallRecoveryInputBuffer.clear()
        enemyKnockbacks.clear()
    }

    private fun clearTrainingCombatState() {
        trainingTargetRespawnSec = 0f
        neutralCastLockSec = 0f
        composureRemainingSec = 0f
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        enemyAttackStates.clear()
        trainingClockSec = 0f
        lastKnockbackTargetUnits = 0f
        trainingCharacterLevelPreset = 0
        trainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY
        liveCombatLoadout = CombatLoadout.initial()
        trainingProgression = null
        earthProgression = null
        clearLevelUpNotice()
        lastXpLevelUpEventId = 0L
        trainingPlayerMaxHp = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
        trainingPlayerHp = trainingPlayerMaxHp
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        activeTrainingEncounter = TrainingEncounter.TRAINING_TARGET
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        equipmentLoadout = EquipmentLoadout()
    }

    fun triggerNearbyInteract(): EngineEvent? =
        triggerContextualInteract(expectedTarget = null).firstOrNull {
            it !is EngineEvent.SoundTriggered && it !is EngineEvent.EnvironmentalAudioTriggered
        }

    fun isAnyBoulderMoving(): Boolean = environmentSystem.isAnyBoulderMoving()

    /**
     * Delegates contextual interaction revalidation and activation to [ContextualInteractionResolver].
     */
    fun triggerContextualInteract(expectedTarget: ContextualInteractTarget? = null): List<EngineEvent> {
        if (defeatHoldRemainingSec > 0f) return emptyList()
        return contextualInteractionResolver.activate(
            expectedTarget = expectedTarget,
            playerPos = playerPos,
            playerRadius = 18f,
            playerFacing = playerFacing,
            interactables = zone.interactables,
            environmentSystem = environmentSystem,
            obstacles = activeObstacles,
            onSpawnRewardFloatingText = { amountAes ->
                spawnFloatingText("+$amountAes AES", playerPos + Vec2(0f, -42f), GamePalette.BURNISHED_GOLD)
            }
        )
    }

    fun tick(dtRaw: Float): List<EngineEvent> {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        simulationElapsedSec += dt
        isPlayerMovingThisTick = false
        val events = mutableListOf<EngineEvent>()
        if (queuedEvents.isNotEmpty()) {
            events += queuedEvents
            queuedEvents.clear()
        }

        if (tappedEntityTimerSec > 0f) {
            tappedEntityTimerSec -= dt
            if (tappedEntityTimerSec <= 0f) tappedEntityId = null
        }

        if (screenShake > 0f) screenShake = max(0f, screenShake - dt * 28f)
        if (bannerTimerSec > 0f) {
            bannerTimerSec -= dt
            if (bannerTimerSec <= 0f) activeBanner = null
        }
        environmentSystem.tickCooldowns(dt)
        contextualInteractionResolver.tickCooldowns(dt)

        if (elementCooldowns.isNotEmpty()) {
            cooldownScratchKeys.clear()
            cooldownScratchKeys.addAll(elementCooldowns.keys)
            for (i in cooldownScratchKeys.indices) {
                val key = cooldownScratchKeys[i]
                val rem = (elementCooldowns[key] ?: 0f) - dt
                if (rem <= 0f) {
                    elementCooldowns.remove(key)
                    elementCooldownMax.remove(key)
                } else {
                    elementCooldowns[key] = rem
                }
            }
        }
        if (globalCastLockSec > 0f) {
            globalCastLockSec = max(0f, globalCastLockSec - dt)
        }
        if (neutralCastLockSec > 0f) {
            neutralCastLockSec = max(0f, neutralCastLockSec - dt)
        }
        if (composureRemainingSec > 0f) {
            composureRemainingSec = max(0f, composureRemainingSec - dt)
        }
        if (isLiveNeutralCombatActive()) {
            trainingClockSec += dt
            wallRecoveryInputBuffer.record(trainingClockSec, moveInput)
            if (trainingPlayerStaggerSec > 0f) {
                trainingPlayerStaggerSec = max(0f, trainingPlayerStaggerSec - dt)
            }
            if (stoneguardState.isActive) {
                // Natural expiration clears shield with NO break event, interruption, or knockback.
                stoneguardState.tick(dt)
            }
        }
        if (levelUpNoticeTimerSec > 0f) {
            levelUpNoticeTimerSec = max(0f, levelUpNoticeTimerSec - dt)
            if (levelUpNoticeTimerSec <= 0f) {
                levelUpNoticeText = null
                neutralLevelUpNoticeText = null
            }
        }
        if (isAdventureRoomActive() && pendingProductionDefeatEventKey != null) {
            moveInput = Vec2.Zero
            if (defeatHoldRemainingSec > 0f) {
                defeatHoldRemainingSec = max(0f, defeatHoldRemainingSec - dt)
            }
            return events
        }
        if (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f) {
            trainingDefeatResetSec = max(0f, trainingDefeatResetSec - dt)
            moveInput = Vec2.Zero
            if (trainingDefeatResetSec <= 0f) {
                val retrySession = trainingProgression
                val retryEarth = earthProgression
                when {
                    retrySession != null -> resetActiveTrainingEncounter(
                        bannerText = "Retrying ${retrySession.currentWave.label}",
                        preserveSequenceProgress = true
                    )
                    retryEarth != null -> resetActiveTrainingEncounter(
                        bannerText = "Retrying ${retryEarth.stage.label}",
                        preserveSequenceProgress = true
                    )
                    else -> resetActiveTrainingEncounter(
                        bannerText = "${activeTrainingEncounter.displayName} reset."
                    )
                }
            }
            return events
        }
        if (isLiveNeutralCombatActive()) {
            val session = trainingProgression
            if (session != null && session.interWaveTimerSec > 0f) {
                if (session.tickInterWave(dt)) {
                    projectiles.clear()
                    removeEnemyTelegraphs(enemyId = null)
                    spawnAndRegisterOpeningWave(session)
                    showBanner(session.currentWave.label, 2.2f)
                }
            }
        }
        if (isLiveNeutralCombatActive() && trainingTargetRespawnSec > 0f) {
            trainingTargetRespawnSec = max(0f, trainingTargetRespawnSec - dt)
            if (trainingTargetRespawnSec <= 0f) {
                enemies.removeAll { it.isTrainingTarget }
                enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
            }
        }

        val castFactor = if (globalCastLockSec > 0f) 0.58f else 1f
        val windUpMoveFactor = if (isLiveNeutralCombatActive()) (pendingLiveCast?.moveSpeedFactor ?: 1f) else 1f
        val stoneguardMoveFactor = if (isLiveNeutralCombatActive()) stoneguardState.moveSpeedMultiplier() else 1f
        val basePlayerSpeed = 272f * castFactor * windUpMoveFactor * stoneguardMoveFactor
        if (isLiveNeutralCombatActive() && trainingPlayerStaggerSec > 0f) {
            // Staggered player cannot voluntarily move or advance casts.
            environmentSystem.clearPushContact()
        } else if (isLiveNeutralCombatActive() && playerKnockback != null) {
            environmentSystem.clearPushContact()
            advancePlayerKnockback(dt, basePlayerSpeed, events)
            if (trainingDefeatResetSec > 0f) return events
        } else if (moveInput.length() > 0.05f) {
            playerFacing = moveInput.normalized()
            val prevPos = playerPos
            playerPos = environmentSystem.movePlayerWithEnvironment(
                playerPos = playerPos,
                playerRadius = 18f,
                moveInput = moveInput,
                baseSpeed = basePlayerSpeed,
                dt = dt,
                walkableRects = zone.walkableRects,
                obstacles = activeObstacles,
                enemies = enemies,
                events = events
            )
            isPlayerMovingThisTick = playerPos.distanceTo(prevPos) > 0.01f
        } else {
            environmentSystem.clearPushContact()
        }

        if (isLiveNeutralCombatActive() && trainingPlayerStaggerSec <= 0f) {
            val activeCast = pendingLiveCast
            if (activeCast != null) {
                val remWindUp = activeCast.remainingWindUpSec - dt
                val effId = pendingLiveCastEffectId
                if (effId != null) {
                    val prepPos = if (activeCast.earthAbility == EarthAbility.BOULDER_TOSS) {
                        playerPos + activeCast.committedFacing * 24f
                    } else {
                        playerPos
                    }
                    for (gi in groundEffects.indices) {
                        if (groundEffects[gi].id == effId) {
                            groundEffects[gi] = groundEffects[gi].copy(
                                position = prepPos,
                                facing = activeCast.committedFacing
                            )
                            break
                        }
                    }
                }
                if (remWindUp <= 0f) {
                    releasePendingLiveCast(activeCast, events)
                } else {
                    pendingLiveCast = activeCast.copy(remainingWindUpSec = remWindUp)
                }
            }
        }

        // Exits overlapping spawn remain disarmed until the player walks completely out of them.
        if (exitsPendingReentry.isNotEmpty()) {
            exitsPendingReentry = exitsPendingReentry.filterTo(mutableSetOf()) { targetId ->
                val matching = zone.exits.firstOrNull { it.targetZone == targetId }
                matching != null && playerPos.distanceTo(matching.position) <= matching.radius + 14f
            }
        }

        val exitLockedNow = isTrainingRoomExitLocked() || isEncounterLockedForAdventure()
        val exit = if (exitLockedNow || adventureTransitionInFlight || pendingProductionDefeatEventKey != null) {
            null
        } else {
            zone.exits.firstOrNull {
                it.targetZone !in exitsPendingReentry && it.position.distanceTo(playerPos) <= it.radius
            }
        }
        if (exit != null) {
            val nextZone = zoneRegistry.findById(exit.targetZone)
            if (nextZone != null) {
                val previousZoneId = zone.id
                if (isAdventureRoomActive()) {
                    val resolvedDest = ProductionAdventureRoomResolver.resolveForExit(nextZone, exit)
                    val visitTransition = ProductionAdventureRoomResolver.resolveVisitTransition(
                        currentResume = activeAdventureResume,
                        currentZone = zone,
                        nextZone = resolvedDest.zone,
                        transitionSequence = 0L
                    )
                    if (visitTransition.resetVisitDefeats) {
                        adventureVisitDefeatedPlacements.clear()
                        productionEncounterRuntime.resetVisitRewards()
                    }
                    adventureTransitionInFlight = true
                    cancelPendingLiveCast()
                    clearKnockbackState()
                    enemyAttackStates.clear()
                    productionEncounterRuntime.clear()
                    loadZoneInternal(resolvedDest.zone, resolvedDest.spawnPos, resolvedDest.initialFacing)
                    val spawned = productionEncounterRuntime.spawnEnemiesForRoom(
                        zone = resolvedDest.zone,
                        defeatedPlacementIds = adventureVisitDefeatedPlacements,
                        nextEntityId = { nextEntityId++ }
                    )
                    enemies += spawned
                    lastExitLockedState = isEncounterLockedForAdventure()
                    events += EngineEvent.ZoneChanged(
                        newZone = resolvedDest.zone.id,
                        previousZone = previousZoneId,
                        entranceId = resolvedDest.resolvedEntranceId,
                        dungeonId = resolvedDest.zone.dungeonId ?: activeAdventureResume?.dungeonId,
                        sectionId = resolvedDest.zone.sectionId ?: activeAdventureResume?.sectionId,
                        checkpointId = resolvedDest.zone.checkpointId,
                        isLockedEncounter = resolvedDest.zone.isLockedEncounter,
                        isHometown = resolvedDest.zone.isHometown
                    )
                } else {
                    loadZoneInternal(nextZone, exit.spawnPos)
                    events += EngineEvent.ZoneChanged(
                        newZone = nextZone.id,
                        previousZone = previousZoneId,
                        entranceId = exit.targetEntranceId
                    )
                }
                return events
            }
        }

        updateAmbientParticles(dt)

        ProjectileSystem.updateProjectiles(
            projectiles = projectiles,
            enemies = enemies,
            playerPos = playerPos,
            walkableRects = zone.walkableRects,
            obstacles = activeObstacles,
            dt = dt,
            isPendingClear = { pendingTrainingClearOnWaveEnd },
            flushPendingClear = ::flushPendingTrainingClear,
            onHitEnemy = { idx, atkHund, power, elem, elemLvl, eff, kbUnits, kbDir, ev ->
                applyLiveTrainingDamage(
                    index = idx,
                    attackStatHundredths = atkHund,
                    abilityPower = power,
                    attackElement = elem,
                    attackingElementLevel = elemLvl,
                    effectiveness = eff,
                    knockbackTargetUnits = kbUnits,
                    knockbackDirection = kbDir,
                    events = ev
                )
            },
            onHitPlayer = ::applyIncomingTrainingDamageToPlayer,
            events = events,
            findEnvironmentHit = if (environmentSystem.hasActiveEnvironment) {
                { start, end, radius -> environmentSystem.findClosestProjectileHit(start, end, radius) }
            } else {
                null
            },
            onHitEnvironment = if (environmentSystem.hasActiveEnvironment) {
                { hit, dir, fromPlayer, elem, kbUnits, srcEnemyId, ev ->
                    environmentSystem.handleProjectileHit(
                        hit = hit,
                        direction = dir,
                        appliedKnockback = kbUnits,
                        sourceElement = if (fromPlayer) elem else null,
                        fromEnemy = !fromPlayer,
                        sourceEntityKey = if (fromPlayer) {
                            EnvironmentSystem.PLAYER_CREATURE_KEY
                        } else {
                            srcEnemyId?.let { "ENEMY_$it" }
                        },
                        sourceEnemyId = srcEnemyId,
                        events = ev
                    )
                }
            } else {
                null
            }
        )
        if (defeatHoldRemainingSec <= 0f) {
            updateGroundEffects(dt)
        }
        if (defeatHoldRemainingSec <= 0f) {
            TrainingEnemyUpdater.updateEnemies(enemyUpdaterHost, dt, events)
        }
        if (environmentSystem.hasActiveEnvironment && defeatHoldRemainingSec <= 0f) {
            environmentSystem.updateLaunchedBoulders(
                dt = dt,
                walkableRects = zone.walkableRects,
                obstacles = activeObstacles,
                playerPos = playerPos,
                playerRadius = 18f,
                playerSize = playerSizeCategory,
                enemies = enemies,
                callbacks = environmentImpactCallbacks,
                events = events
            )
            environmentSystem.updatePlatesAndPuzzles(
                playerPos = playerPos,
                playerRadius = 18f,
                enemies = enemies,
                events = events,
                walkableRects = zone.walkableRects,
                obstacles = activeObstacles,
                onPlayerUnstuck = { playerPos = it },
                dt = dt
            )
            environmentSystem.updateWildlife(
                playerPos = playerPos,
                dt = dt,
                events = events
            )
            environmentSystem.flushBoulderMovementAudio(events)
        }

        if (queuedEvents.isNotEmpty()) {
            events += queuedEvents
            queuedEvents.clear()
        }
        val initialEventCount = events.size
        for (ei in 0 until initialEventCount) {
            val ev = events[ei]
            if (ev is EngineEvent.EnvironmentalFeedback) {
                if (ev.shakeIntensity > 0f) screenShake = max(screenShake, ev.shakeIntensity)
                if (ev.playSound) events.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))
            }
        }

        for (idx in floatingTexts.indices.reversed()) {
            val ft = floatingTexts[idx]
            val rem = ft.remainingSec - dt
            if (rem <= 0f) {
                floatingTexts.removeAt(idx)
            } else {
                floatingTexts[idx] = ft.copy(
                    remainingSec = rem,
                    position = ft.position + Vec2(0f, -24f * dt)
                )
            }
        }

        return events
    }

    private fun updateGroundEffects(dt: Float) {
        val toRemove = mutableListOf<Int>()
        for (i in groundEffects.indices) {
            val eff = groundEffects[i]
            val rem = eff.remainingSec - dt
            if (rem <= 0f) {
                toRemove += i
            } else {
                groundEffects[i] = eff.copy(remainingSec = rem)
            }
        }
        for (ri in toRemove.indices.reversed()) {
            groundEffects.removeAt(toRemove[ri])
        }
    }

    private fun advancePlayerKnockback(
        dt: Float,
        basePlayerSpeed: Float,
        events: MutableList<EngineEvent>
    ) {
        val activeKb = playerKnockback ?: return
        if (activeKb.wallContacted && !activeKb.wallPenaltyResolved) {
            if (KnockbackMath.isWithinTangentRecoveryAngle(moveInput, activeKb.wallNormal, knockbackConfig)) {
                playerKnockback = null
                events += EngineEvent.WallRecoverySucceeded(activeKb.wallNormal)
                spawnFloatingText("RECOVER", playerPos + Vec2(0f, -38f), GamePalette.EMERALD_VITAL)
                if (moveInput.length() > 0.05f) {
                    playerFacing = moveInput.normalized()
                    playerPos = moveWithCollision(playerPos, 18f, moveInput * (basePlayerSpeed * dt))
                }
                return
            }
            val remWait = activeKb.wallPenaltyWaitSec - dt
            if (remWait <= 0f) {
                playerKnockback = null
                applyPlayerWallImpactPenalty(activeKb, events)
            } else {
                playerKnockback = activeKb.copy(wallPenaltyWaitSec = remWait)
            }
            return
        }

        val (nextKb, kbStep) = activeKb.advanceDisplacement(dt)
        val controlStep = if (moveInput.length() > 0.05f) {
            moveInput * (basePlayerSpeed * knockbackConfig.playerControlFactor * dt)
        } else {
            Vec2.Zero
        }
        val moveRes = moveWithCollisionDetailed(
            pos = playerPos,
            radius = 18f,
            delta = activeKb.direction * kbStep + controlStep,
            preferredDirection = activeKb.direction
        )
        playerPos = moveRes.position

        when (
            val resolution = KnockbackMath.resolvePlayerKnockbackStep(
                nextKb = nextKb,
                hitAny = moveRes.hitAny,
                wallNormal = moveRes.wallNormal,
                trainingClockSec = trainingClockSec,
                recoveryBuffer = wallRecoveryInputBuffer,
                config = knockbackConfig
            )
        ) {
            is PlayerKnockbackResolution.Recovered -> {
                playerKnockback = null
                events += EngineEvent.WallRecoverySucceeded(resolution.wallNormal)
                spawnFloatingText("RECOVER", playerPos + Vec2(0f, -38f), GamePalette.EMERALD_VITAL)
            }
            is PlayerKnockbackResolution.EnterWallGrace -> playerKnockback = resolution.nextKb
            PlayerKnockbackResolution.Completed -> playerKnockback = null
            is PlayerKnockbackResolution.InProgress -> playerKnockback = resolution.nextKb
        }
    }

    private fun applyPlayerWallImpactPenalty(
        kb: ActiveKnockback,
        events: MutableList<EngineEvent>
    ) {
        trainingPlayerHp = max(0, trainingPlayerHp - kb.wallImpactDamage)
        trainingPlayerStaggerSec = max(trainingPlayerStaggerSec, kb.wallImpactStaggerSec)
        screenShake = max(screenShake, 4.0f)
        spawnFloatingText(
            "WALL -${kb.wallImpactDamage}",
            playerPos + Vec2(0f, -40f),
            GamePalette.CRIMSON_DANGER
        )
        if (cancelPendingLiveCast()) {
            events += EngineEvent.AttackInterrupted(isPlayer = true, enemyId = null)
        }
        events += EngineEvent.WallImpactOccurred(
            isPlayer = true,
            enemyId = null,
            damage = kb.wallImpactDamage,
            staggerSec = kb.wallImpactStaggerSec
        )
        if (kb.wallImpactDamage > 0) {
            events += EngineEvent.PlayerDamaged(kb.wallImpactDamage)
        }
        if (trainingPlayerHp <= 0) {
            if (isAdventureRoomActive()) {
                triggerProductionDefeat(events)
            } else {
                triggerTrainingDefeatReset(events)
            }
        } else {
            events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
    }

    private fun clearTransientDefeatCombatState() {
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        enemyAttackStates.values.forEach { it.clearActiveAttack() }
        moveInput = Vec2.Zero
        removeEnemyTelegraphs(enemyId = null)
    }

    private fun triggerTrainingDefeatReset(events: MutableList<EngineEvent>) {
        trainingDefeatResetSec = DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC
        clearTransientDefeatCombatState()
        environmentSystem.stopAllBoulderMovementAudio(events)
        val defeatBanner = when {
            trainingProgression != null -> "Defeated — retrying wave…"
            earthProgression != null -> "Defeated — retrying encounter…"
            else -> "Defeated — resetting encounter…"
        }
        showBanner(defeatBanner, DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC)
        events += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
    }

    private fun triggerProductionDefeat(events: MutableList<EngineEvent>) {
        if (pendingProductionDefeatEventKey != null) return
        val safeRoom = zone.id.replace('.', '_')
        val token = defeatEventIdGenerator().trim().ifEmpty {
            java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        }
        val eventKey = "DEFEAT_${safeRoom}_$token"
        pendingProductionDefeatEventKey = eventKey
        defeatHoldRemainingSec = DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC
        clearTransientDefeatCombatState()
        environmentSystem.stopAllBoulderMovementAudio(events)
        showBanner("Defeated — recovering at checkpoint…", DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC)
        events += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
        events += EngineEvent.ProductionPlayerDefeated(
            roomId = zone.id,
            defeatEventKey = eventKey,
            isOpeningDefeatExempt = zone.isOpeningDefeatExempt
        )
    }

    private fun applyIncomingTrainingDamageToPlayer(
        attackStatHundredths: Long,
        abilityPower: Double,
        attackingElementLevel: Int,
        knockbackUnits: Float,
        knockbackOrigin: Vec2,
        events: MutableList<EngineEvent>
    ) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f || pendingProductionDefeatEventKey != null) return
        val defenderStats = currentNeutralCombatStats()
        val (_, dmgLong) = TrainingCombat.resolveIncomingAttack(
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackingElementLevel = attackingElementLevel,
            defenderDefenseHundredths = defenderStats.defenseHundredths,
            randomSource = neutralRng,
            earnedDefenseTrainingRanks = currentEarnedDefenseTrainingRanks()
        )
        val hadShield = stoneguardState.isActive
        val absorbResult = stoneguardState.absorbDamage(dmgLong)
        val actualHpDamage = absorbResult.actualHpDamage
        if (absorbResult.absorbedDamage > 0) {
            spawnFloatingText(
                "GUARD -${absorbResult.absorbedDamage}",
                playerPos + Vec2(0f, -44f),
                GamePalette.EARTH_GREEN
            )
        }
        if (absorbResult.broke) {
            events += EngineEvent.StoneguardBroken(
                preHitKnockbackMultiplier = absorbResult.preHitKnockbackMultiplier
            )
        }
        if (actualHpDamage > 0L) {
            trainingPlayerHp = max(0L, trainingPlayerHp.toLong() - actualHpDamage).toInt()
            spawnFloatingText("-$actualHpDamage", playerPos + Vec2(0f, -28f), GamePalette.CRIMSON_DANGER)
            events += EngineEvent.PlayerDamaged(actualHpDamage.toInt())
        }
        screenShake = 4.5f

        val kbDistance = KnockbackMath.resolveIncomingPlayerKnockbackDistance(
            hitKnockbackUnits = knockbackUnits,
            shieldBroke = absorbResult.broke,
            preHitStoneguardKbMult = absorbResult.preHitKnockbackMultiplier,
            config = knockbackConfig
        )

        if (trainingPlayerHp <= 0) {
            if (isAdventureRoomActive()) {
                triggerProductionDefeat(events)
            } else {
                triggerTrainingDefeatReset(events)
            }
            return
        }

        val shouldInterrupt = absorbResult.broke || (!hadShield && kbDistance > 0f)
        if (shouldInterrupt && cancelPendingLiveCast()) {
            events += EngineEvent.AttackInterrupted(isPlayer = true, enemyId = null)
        }
        if (kbDistance > 0f) {
            val kbDir = if (playerPos.distanceTo(knockbackOrigin) > 0.001f) {
                (playerPos - knockbackOrigin).normalized()
            } else {
                Vec2(0f, 1f)
            }
            playerKnockback = ActiveKnockback(
                direction = kbDir,
                totalDistance = kbDistance,
                durationSec = knockbackConfig.durationSec,
                wallImpactDamage = knockbackConfig.wallImpactDamageHp,
                wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec
            )
        }
        events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
    }

    private fun handleTrainingEnemyDefeated(updated: EnemyEntity) {
        enemyKnockbacks.remove(updated.id)
        enemyAttackStates.remove(updated.id)
        removeEnemyTelegraphs(updated.id)
        val session = trainingProgression
        if (session != null) {
            val outcome = session.onEnemyDefeated(updated.id, trainingPlayerHp)
            trainingPlayerMaxHp = outcome.updatedMaxHp
            trainingPlayerHp = outcome.updatedCurrentHp
            val xpWhole = outcome.characterXpGainedUnits / ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
            if (xpWhole > 0L) {
                spawnFloatingText(
                    "+$xpWhole XP",
                    updated.position + Vec2(0f, -44f),
                    GamePalette.BURNISHED_GOLD
                )
            }
            if (outcome.xpLevelUpEventId > lastXpLevelUpEventId) {
                lastXpLevelUpEventId = outcome.xpLevelUpEventId
            }
            if (outcome.characterLevelUpNotice != null || outcome.neutralLevelUpNotice != null) {
                levelUpNoticeText = outcome.characterLevelUpNotice
                neutralLevelUpNoticeText = outcome.neutralLevelUpNotice
                levelUpNoticeTimerSec = TrainingProgressionSession.LEVEL_UP_NOTICE_DURATION_SEC
            }
        }
        val earthSession = earthProgression
        if (earthSession != null && activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION) {
            pendingTrainingClearOnWaveEnd = true
            when (updated.enemyId) {
                TrainingCombat.EARTH_TRAINER_ID -> {
                    val (awarded, nextHp) = earthSession.onTrainerDefeated(trainingPlayerHp)
                    trainingPlayerMaxHp = earthSession.maxHpWhole
                    trainingPlayerHp = nextHp
                    trainingEncounterComplete = true
                    if (awarded) {
                        spawnFloatingText(
                            "+${EarthProgressionSession.TRAINER_CHARACTER_XP_WHOLE} XP",
                            updated.position + Vec2(0f, -48f),
                            GamePalette.BURNISHED_GOLD
                        )
                        showBanner(
                            "Trainer defeated! +${EarthProgressionSession.TRAINER_CHARACTER_XP_WHOLE} XP · Earth unlocked",
                            4.0f
                        )
                    }
                }
                TrainingCombat.EARTH_PEON_ID -> {
                    val (awarded, nextHp) = earthSession.onPeonDefeated()
                    trainingPlayerMaxHp = earthSession.maxHpWhole
                    trainingPlayerHp = nextHp
                    trainingEncounterComplete = true
                    if (awarded) {
                        showBanner(
                            "Peon defeated! Earth UP/DOWN & Crystal bonuses applied!",
                            4.0f
                        )
                    }
                }
            }
            lastExitLockedState = isTrainingRoomExitLocked()
            return
        }
        val anyAlive = enemies.any { it.isTrainingEnemy && it.hp > 0 }
        if (!anyAlive) {
            pendingTrainingClearOnWaveEnd = true
            if (session != null) {
                if (session.startInterWaveDelay()) {
                    showBanner(
                        "Wave ${session.waveIndex + 1} cleared! Next wave incoming…",
                        TrainingProgressionSession.INTER_WAVE_DELAY_SEC
                    )
                } else {
                    trainingEncounterComplete = true
                    showBanner("Opening Sequence complete!", 3.6f)
                }
            } else {
                trainingEncounterComplete = true
                showBanner("Encounter cleared! Use the Encounters console to select again.", 3.6f)
            }
        }
    }

    private fun applyLiveTrainingDamage(
        index: Int,
        attackStatHundredths: Long,
        abilityPower: Double,
        attackElement: ElementType,
        attackingElementLevel: Int,
        effectiveness: Double,
        knockbackTargetUnits: Float,
        knockbackDirection: Vec2 = Vec2(0f, -1f),
        events: MutableList<EngineEvent>?
    ) {
        val enemy = enemies[index]
        if (enemy.hp <= 0) return

        val combatSpec = when {
            enemy.isProductionEnemy -> productionEncounterRuntime.combatSpecForEntity(enemy)
            enemy.isTrainingEnemy -> TrainingCombat.specFor(enemy.enemyId)
            else -> null
        }
        val defenseHundredths = combatSpec?.defenseHundredths
            ?: DebugTrainingRoom.TRAINING_TARGET_DEFENSE_HUNDREDTHS
        val rawResult = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = attackStatHundredths,
            defenseStatHundredths = defenseHundredths,
            abilityPower = abilityPower,
            effectiveness = effectiveness,
            attackingElementLevel = attackingElementLevel,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        val resolution = CombatDamageResolver.resolve(
            damageResult = rawResult,
            randomSource = neutralRng,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        val finalDmgLong = resolution.finalDamage
        val multiConfig = MultiAttackEnemyCatalog.configFor(enemy.enemyId)
        val multiState = if (multiConfig != null && combatSpec != null) {
            enemyAttackStates.getOrPut(enemy.id) { EnemyAttackRuntimeState(combatSpec.initialDelaySec) }
        } else {
            null
        }

        var actualHpDamage = finalDmgLong
        var hadEnemyShield = false
        var enemyShieldBroke = false
        var enemyPreHitKbMult = 1f
        if (multiState != null && multiState.stoneguard.isActive) {
            hadEnemyShield = true
            val absorb = multiState.stoneguard.absorbDamage(finalDmgLong)
            actualHpDamage = absorb.actualHpDamage
            enemyShieldBroke = absorb.broke
            enemyPreHitKbMult = absorb.preHitKnockbackMultiplier
            if (absorb.absorbedDamage > 0) {
                spawnFloatingText(
                    "GUARD -${absorb.absorbedDamage}",
                    enemy.position + Vec2(0f, -44f),
                    GamePalette.EARTH_GREEN
                )
            }
            if (absorb.broke) {
                events?.add(EngineEvent.StoneguardBroken(absorb.preHitKnockbackMultiplier))
            }
        }

        val hpBefore = enemy.hp
        val newHpLong = max(0L, hpBefore.toLong() - actualHpDamage)
        val newHp = newHpLong.toInt()
        var updated = enemy.copy(hp = newHp)
        if (enemy.isProductionEnemy) {
            productionEncounterRuntime.recordDamage(enemy.id, attackElement, hpBefore, newHp)
        } else {
            trainingProgression?.recordDamage(enemy.id, attackElement, hpBefore, newHp)
        }

        if (multiConfig != null && multiState != null &&
            multiConfig.stoneguardTriggerHpFraction > 0f &&
            !multiState.stoneguardTriggered &&
            newHpLong > 0L
        ) {
            val threshold = (updated.maxHp * multiConfig.stoneguardTriggerHpFraction).toInt()
            if (newHpLong <= threshold) {
                multiState.stoneguardTriggered = true
                multiState.stoneguard.trainerMoveMultiplierOverride = multiConfig.stoneguardMoveOverride
                val granted = multiState.stoneguard.activate(displayedMaxHp = updated.maxHp)
                spawnFloatingText("STONEGUARD +$granted", enemy.position + Vec2(0f, -52f), GamePalette.EARTH_GREEN)
                showBanner("Earth Trainer raises an unstable Stoneguard!", 2.4f)
            }
        }

        val effectiveKb = if (hadEnemyShield && !enemyShieldBroke) {
            0f
        } else {
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(
                hitKnockbackUnits = knockbackTargetUnits,
                shieldBroke = enemyShieldBroke,
                preHitStoneguardKbMult = enemyPreHitKbMult,
                config = knockbackConfig
            )
        }

        if (knockbackTargetUnits > 0f) {
            events?.add(
                EngineEvent.KnockbackTargetRecorded(
                    enemyId = enemy.id,
                    element = attackElement,
                    targetUnits = knockbackTargetUnits
                )
            )
        }
        val shouldInterrupt = enemyShieldBroke || (!hadEnemyShield && effectiveKb > 0f)
        if (newHpLong > 0L && updated.isHostileCombatant && combatSpec != null && (effectiveKb > 0f || shouldInterrupt)) {
            val spec = combatSpec
            if (effectiveKb > 0f) {
                enemyKnockbacks[updated.id] = ActiveKnockback(
                    direction = knockbackDirection.normalized(),
                    totalDistance = effectiveKb,
                    durationSec = knockbackConfig.durationSec,
                    wallImpactDamage = knockbackConfig.wallImpactDamageHp,
                    wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec,
                    sourceElement = attackElement
                )
            }
            val wasCharging = multiState?.chargeActive == true
            if (shouldInterrupt && (updated.phase == EnemyAiPhase.WIND_UP || wasCharging)) {
                removeEnemyTelegraphs(updated.id)
                multiState?.clearActiveAttack()
                updated = updated.copy(
                    phase = EnemyAiPhase.RECOVER,
                    phaseTimer = spec.recoverySec,
                    trainingTrackTimerSec = 0f,
                    staggerTimer = max(updated.staggerTimer, knockbackConfig.enemyStaggerSec),
                    attackCooldown = if (spec.intervalFromPrepStart) 0f else updated.attackCooldown,
                    activeAttackId = null
                )
                events?.add(EngineEvent.AttackInterrupted(isPlayer = false, enemyId = updated.id))
            }
        }
        enemies[index] = updated

        if (actualHpDamage > 0L || !hadEnemyShield) {
            spawnFloatingText(actualHpDamage.toString(), enemy.position + Vec2(0f, -24f), attackElement.colorArgb)
        }
        events?.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))

        if (newHpLong <= 0L) {
            when {
                updated.isTrainingTarget -> {
                    trainingTargetRespawnSec = DebugTrainingRoom.TRAINING_TARGET_RESPAWN_SEC
                }
                updated.isProductionEnemy -> {
                    handleProductionEnemyDefeated(updated, events ?: queuedEvents)
                }
                updated.isTrainingEnemy -> {
                    handleTrainingEnemyDefeated(updated)
                }
            }
        }
    }

    private fun handleProductionEnemyDefeated(
        updated: EnemyEntity,
        events: MutableList<EngineEvent>
    ) {
        enemyKnockbacks.remove(updated.id)
        enemyAttackStates.remove(updated.id)
        removeEnemyTelegraphs(updated.id)
        val reward = productionEncounterRuntime.onEnemyDefeated(
            entityId = updated.id,
            defeatedPlacementIds = adventureVisitDefeatedPlacements
        )
        if (reward != null) {
            adventureVisitDefeatedPlacements.add(reward.placementId)
            val basePerm = activeAdventurePermanent
            var resolvedPerm: com.example.data.AdventurePermanentState? = null
            if (basePerm != null) {
                val prevLevel = ExperienceCurve.levelForXpUnits(basePerm.characterXpUnits)
                val updatedPerm = ProductionEncounterRuntime.applyRewardToPermanentState(
                    permanentState = basePerm,
                    characterXpUnits = reward.characterXpUnits,
                    elementXpUnitsByElement = reward.elementXpUnitsByElement,
                    trainingStat = reward.trainingStat,
                    trainingPoints = reward.trainingPoints,
                    actualHpAfter = trainingPlayerHp.toLong()
                )
                resolvedPerm = updatedPerm
                syncAdventurePermanentState(updatedPerm)
                trainingPlayerHp = updatedPerm.actualHp.toInt().coerceIn(0, trainingPlayerMaxHp)
                playerHp = trainingPlayerHp
                val nextLevel = ExperienceCurve.levelForXpUnits(updatedPerm.characterXpUnits)
                if (nextLevel > prevLevel) {
                    lastXpLevelUpEventId += 1L
                    levelUpNoticeText = "Level Up! Lv. $nextLevel"
                    neutralLevelUpNoticeText = null
                    levelUpNoticeTimerSec = 3.00f
                }
            }
            val xpWhole = reward.characterXpUnits / ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
            if (xpWhole > 0L) {
                spawnFloatingText(
                    "+$xpWhole XP",
                    updated.position + Vec2(0f, -44f),
                    GamePalette.BURNISHED_GOLD
                )
            }
            events += EngineEvent.ProductionEnemyDefeated(
                roomId = zone.id,
                placementId = reward.placementId,
                enemyId = reward.enemyId,
                characterXpUnits = reward.characterXpUnits,
                elementXpUnitsByElement = reward.elementXpUnitsByElement,
                trainingStat = reward.trainingStat,
                trainingPoints = reward.trainingPoints,
                actualHpAfter = trainingPlayerHp,
                resolvedPermanentState = resolvedPerm
            )
        }
        lastExitLockedState = isEncounterLockedForAdventure()
    }

    internal fun loadDebugTrainingZoneForTest(
        targetZone: ZoneDefinition,
        spawnPos: Vec2,
        initialFacing: Vec2? = null,
        extraEnemies: List<EnemyEntity> = emptyList()
    ) {
        val savedEncounter = activeTrainingEncounter
        val savedEarthProg = earthProgression
        val savedLevel = trainingCharacterLevelPreset
        val savedPreset = trainingAbilityPreset
        val savedLoadout = liveCombatLoadout
        loadZoneInternal(targetZone, spawnPos, initialFacing)
        activeTrainingEncounter = savedEncounter
        earthProgression = savedEarthProg
        trainingCharacterLevelPreset = savedLevel
        trainingAbilityPreset = savedPreset
        liveCombatLoadout = savedLoadout
        val stats = if (savedEncounter == TrainingEncounter.EARTH_PROGRESSION && savedEarthProg != null) {
            savedEarthProg.permanentStats
        } else {
            CharacterStatsCalculator.calculate(characterLevel = savedLevel)
        }
        trainingPlayerMaxHp = stats.maxHpWhole.toInt()
        trainingPlayerHp = trainingPlayerMaxHp
        if (extraEnemies.isNotEmpty()) {
            enemies.clear()
            enemies += extraEnemies
        }
    }

    private fun loadZoneInternal(
        targetZone: ZoneDefinition,
        spawnPos: Vec2,
        initialFacing: Vec2? = null
    ) {
        val wasTraining = zone.id == DebugTrainingRoom.ZONE_ID
        val enteringTraining = debugTrainingRoomEnabled && targetZone.id == DebugTrainingRoom.ZONE_ID
        if (wasTraining || enteringTraining) {
            clearTrainingCombatState()
        }
        zone = targetZone
        val effectivePhases = currentEffectiveWorldPhases()
        rebuildActiveObstacles(effectivePhases, ensurePlayerUnstuck = false)
        playerPos = clampToZoneShape(spawnPos)
        if (initialFacing != null) {
            playerFacing = initialFacing
        }
        exitsPendingReentry = zone.exits
            .filter { it.position.distanceTo(playerPos) <= it.radius + 14f }
            .map { it.targetZone }
            .toSet()
        tappedEntityId = null
        tappedEntityTimerSec = 0f
        projectiles.clear()
        groundEffects.clear()
        floatingTexts.clear()
        enemies.clear()

        if (enteringTraining) {
            enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
        }
        val activePerm = if (isAdventureRoomActive()) activeAdventurePermanent else null
        environmentSystem.stopAllBoulderMovementAudio(queuedEvents)
        environmentSystem.loadRoom(
            roomId = targetZone.id,
            definition = targetZone.environment,
            persistentCompletedPuzzleIds = activePerm?.completedPuzzleIds ?: emptySet(),
            persistentRevealedRewardIds = activePerm?.revealedRewardIds ?: emptySet(),
            persistentCollectedRewardIds = activePerm?.collectedRewardIds ?: emptySet(),
            persistentRewardRemainingAesById = activePerm?.rewardRemainingAesById ?: emptyMap(),
            activePhases = currentEffectiveWorldPhases()
        )
        contextualInteractionResolver.reset()
        lastExitLockedState = isTrainingRoomExitLocked()

        ambientParticles.clear()
        repeat(24) {
            ambientParticles += AmbientParticle(
                position = Vec2(rng.nextFloat() * zone.worldWidth, rng.nextFloat() * zone.worldHeight),
                velocity = Vec2(rng.nextFloat() * 20f - 10f, rng.nextFloat() * 20f - 10f),
                size = 2f + rng.nextFloat() * 3f,
                alpha = 0.25f + rng.nextFloat() * 0.45f,
                colorArgb = zone.particleColorArgb
            )
        }

        showBanner("${zone.title} — ${zone.virtueTheme}", 2.5f)
    }

    private fun updateAmbientParticles(dt: Float) {
        for (i in ambientParticles.indices) {
            val pt = ambientParticles[i]
            var nx = pt.position.x + pt.velocity.x * dt
            var ny = pt.position.y + pt.velocity.y * dt
            if (nx < 0f) nx += zone.worldWidth
            if (nx > zone.worldWidth) nx -= zone.worldWidth
            if (ny < 0f) ny += zone.worldHeight
            if (ny > zone.worldHeight) ny -= zone.worldHeight
            ambientParticles[i] = pt.copy(position = Vec2(nx, ny))
        }
    }

    private fun moveWithCollisionDetailed(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        preferredDirection: Vec2 = delta
    ): CollisionSystem.CollisionMoveResult =
        environmentSystem.moveEnemyWithEnvironmentDetailed(
            pos = pos,
            radius = radius,
            delta = delta,
            walkableRects = zone.walkableRects,
            obstacles = activeObstacles,
            preferredDirection = preferredDirection
        )

    private fun moveWithCollision(pos: Vec2, radius: Float, delta: Vec2): Vec2 =
        environmentSystem.moveEnemyWithEnvironment(
            pos = pos,
            radius = radius,
            delta = delta,
            walkableRects = zone.walkableRects,
            obstacles = activeObstacles
        )

    fun captureEnvironmentSnapshot(): ActiveEnvironmentSnapshot =
        environmentSystem.captureActiveSnapshot()

    fun restoreEnvironmentSnapshot(snapshot: ActiveEnvironmentSnapshot) {
        environmentSystem.restoreActiveSnapshot(snapshot)
    }

    private fun applyEnvironmentalDamageToPlayer(
        boulderId: String,
        damage: Int,
        impactSpeed: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        events: MutableList<EngineEvent>
    ) {
        if (trainingDefeatResetSec > 0f || pendingProductionDefeatEventKey != null) return
        val hadShield = stoneguardState.isActive
        val absorb = stoneguardState.absorbDamage(damage.toLong())
        val actualHpDamage = absorb.actualHpDamage
        if (absorb.absorbedDamage > 0) {
            spawnFloatingText(
                "GUARD -${absorb.absorbedDamage}",
                playerPos + Vec2(0f, -44f),
                GamePalette.EARTH_GREEN
            )
        }
        if (absorb.broke) {
            events += EngineEvent.StoneguardBroken(
                preHitKnockbackMultiplier = absorb.preHitKnockbackMultiplier
            )
        }
        if (actualHpDamage > 0L) {
            trainingPlayerHp = max(0L, trainingPlayerHp.toLong() - actualHpDamage).toInt()
            if (isAdventureRoomActive()) playerHp = trainingPlayerHp
            spawnFloatingText("IMPACT -$actualHpDamage", playerPos + Vec2(0f, -28f), GamePalette.CRIMSON_DANGER)
            events += EngineEvent.PlayerDamaged(actualHpDamage.toInt())
        } else if (damage > 0 && hadShield) {
            spawnFloatingText("GUARD", playerPos + Vec2(0f, -28f), GamePalette.EARTH_GREEN)
        }
        events += EngineEvent.EnvironmentalImpact(
            boulderId = boulderId,
            isPlayer = true,
            enemyId = null,
            damage = actualHpDamage.toInt(),
            impactSpeed = impactSpeed,
            sourceElement = sourceElement,
            fromEnemy = fromEnemy
        )
        if (damage > 0) {
            screenShake = max(screenShake, 3.5f)
            events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
        if (trainingPlayerHp <= 0) {
            if (isAdventureRoomActive()) {
                triggerProductionDefeat(events)
            } else {
                triggerTrainingDefeatReset(events)
            }
        }
    }

    private fun applyEnvironmentalDamageToEnemy(
        enemyIndex: Int,
        boulderId: String,
        damage: Int,
        impactSpeed: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        sourceEnemyId: Int?,
        events: MutableList<EngineEvent>
    ) {
        if (enemyIndex !in enemies.indices) return
        val enemy = enemies[enemyIndex]
        if (enemy.hp <= 0) return

        val combatSpec = when {
            enemy.isProductionEnemy -> productionEncounterRuntime.combatSpecForEntity(enemy)
            enemy.isTrainingEnemy -> TrainingCombat.specFor(enemy.enemyId)
            else -> null
        }
        val multiConfig = MultiAttackEnemyCatalog.configFor(enemy.enemyId)
        val multiState = if (multiConfig != null && combatSpec != null) {
            enemyAttackStates.getOrPut(enemy.id) { EnemyAttackRuntimeState(combatSpec.initialDelaySec) }
        } else {
            null
        }

        var actualHpDamage = damage.toLong().coerceAtLeast(0L)
        if (multiState != null && multiState.stoneguard.isActive) {
            val absorb = multiState.stoneguard.absorbDamage(actualHpDamage)
            actualHpDamage = absorb.actualHpDamage
            if (absorb.absorbedDamage > 0) {
                spawnFloatingText(
                    "GUARD -${absorb.absorbedDamage}",
                    enemy.position + Vec2(0f, -44f),
                    GamePalette.EARTH_GREEN
                )
            }
            if (absorb.broke) {
                events += EngineEvent.StoneguardBroken(absorb.preHitKnockbackMultiplier)
            }
        }

        val hpBefore = enemy.hp
        val rawNewHp = max(0L, hpBefore.toLong() - actualHpDamage).toInt()
        val protectTrainerSelfDefeat = fromEnemy && multiConfig != null && multiConfig.selfWallMinHp > 0
        val newHp = if (protectTrainerSelfDefeat) {
            max(multiConfig.selfWallMinHp, rawNewHp)
        } else {
            rawNewHp
        }
        val actualRemoved = max(0, hpBefore - newHp)
        val updated = enemy.copy(hp = newHp)
        enemies[enemyIndex] = updated

        if (actualRemoved > 0) {
            if (enemy.isProductionEnemy) {
                if (sourceElement != null && !fromEnemy) {
                    productionEncounterRuntime.recordDamage(enemy.id, sourceElement, hpBefore, newHp)
                } else {
                    productionEncounterRuntime.recordUnattributedDamage(enemy.id, hpBefore, newHp)
                }
            } else {
                if (sourceElement != null && !fromEnemy) {
                    trainingProgression?.recordDamage(enemy.id, sourceElement, hpBefore, newHp)
                } else {
                    trainingProgression?.recordUnattributedDamage(enemy.id, hpBefore, newHp)
                }
            }
            spawnFloatingText("IMPACT -$actualRemoved", enemy.position + Vec2(0f, -24f), GamePalette.CRIMSON_DANGER)
        }
        events += EngineEvent.EnvironmentalImpact(
            boulderId = boulderId,
            isPlayer = false,
            enemyId = enemy.id,
            damage = actualRemoved,
            impactSpeed = impactSpeed,
            sourceElement = if (fromEnemy) null else sourceElement,
            fromEnemy = fromEnemy
        )
        if (damage > 0) {
            events += EngineEvent.SoundTriggered(GameSoundEffect.HIT)
        }
        if (newHp <= 0) {
            when {
                updated.isTrainingTarget -> {
                    trainingTargetRespawnSec = DebugTrainingRoom.TRAINING_TARGET_RESPAWN_SEC
                }
                updated.isProductionEnemy -> handleProductionEnemyDefeated(updated, events)
                updated.isTrainingEnemy -> handleTrainingEnemyDefeated(updated)
            }
        }
    }

    private fun clampToZoneShape(pos: Vec2, margin: Float = CollisionSystem.DEFAULT_CLAMP_MARGIN): Vec2 =
        CollisionSystem.clampToZoneShape(
            pos = pos,
            worldWidth = zone.worldWidth,
            worldHeight = zone.worldHeight,
            walkableRects = zone.walkableRects,
            margin = margin
        )

    private fun findNearbyInteractable(): InteractableNode? =
        contextualInteractionResolver.findNearbyInteractable(
            interactables = zone.interactables,
            playerPos = playerPos,
            obstacles = activeObstacles,
            activePhases = currentEffectiveWorldPhases()
        )

    private fun findContextualInteractTarget(): ContextualInteractTarget? =
        contextualInteractionResolver.resolve(
            playerPos = playerPos,
            playerRadius = 18f,
            playerFacing = playerFacing,
            interactables = zone.interactables,
            environmentSystem = environmentSystem,
            obstacles = activeObstacles
        )

    private fun showBanner(text: String, durationSec: Float) {
        activeBanner = text
        bannerTimerSec = durationSec
    }

    private fun spawnFloatingText(text: String, pos: Vec2, colorArgb: Long) {
        if (floatingTexts.size >= MAX_FLOATING_TEXTS) {
            val evictIndex = floatingTexts.indexOfFirst { !it.text.endsWith(" XP") }
                .takeIf { it >= 0 } ?: 0
            floatingTexts.removeAt(evictIndex)
        }
        floatingTexts += FloatingText(
            id = nextEntityId++,
            text = text,
            position = pos,
            colorArgb = colorArgb,
            remainingSec = 0.9f
        )
    }

    fun debugCharacterProgressionSnapshot(): DebugCharacterProgressionSnapshot =
        buildDebugCharacterProgressionSnapshot(
            trainingProgression = trainingProgression,
            earthProgression = earthProgression,
            trainingCharacterLevelPreset = trainingCharacterLevelPreset,
            trainingAbilityPreset = trainingAbilityPreset,
            activeTrainingEncounter = activeTrainingEncounter,
            trainingPlayerHp = trainingPlayerHp,
            trainingPlayerMaxHp = trainingPlayerMaxHp,
            liveCombatStats = ::currentNeutralCombatStats,
            roomTitle = zone.title
        )

    fun snapshot(): GameWorldFrame {
        val exitLocked = isTrainingRoomExitLocked()
        val livingEnemies = enemies.filter { it.hp > 0 }
        val activeEnemyGuard = livingEnemies
            .firstNotNullOfOrNull { enemyAttackStates[it.id]?.stoneguard?.takeIf { sg -> sg.isActive } }
        val effectiveElements = when {
            isAdventureRoomActive() -> liveCombatLoadout.equippedBySlot.values
                .toSet()
                .ifEmpty { setOf(ElementType.NEUTRAL) }
            activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.liveElements ?: setOf(ElementType.NEUTRAL)
            else -> effectiveTrainingAbilityPreset().liveElements()
        }
        val effectiveEarthAbilities = when {
            isAdventureRoomActive() -> emptySet()
            activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.unlockedEarthAbilities ?: emptySet()
            else -> effectiveTrainingAbilityPreset().unlockedEarthAbilities()
        }
        return GameWorldFrame(
            zone = zone,
            playerPos = playerPos,
            playerFacing = playerFacing,
            playerHp = playerHp,
            playerMaxHp = playerMaxHp,
            selectedElement = selectedElement,
            elementCooldowns = if (elementCooldowns.isEmpty()) emptyMap() else elementCooldowns.toMap(),
            elementCooldownMax = if (elementCooldownMax.isEmpty()) emptyMap() else elementCooldownMax.toMap(),
            globalCastLockSec = globalCastLockSec,
            globalCastLockMaxSec = globalCastLockMaxSec,
            isDefeatOverlayActive = defeatHoldRemainingSec > 0f,
            defeatCountdownSec = defeatHoldRemainingSec,
            enemies = livingEnemies,
            projectiles = if (projectiles.isEmpty()) emptyList() else projectiles.toList(),
            groundEffects = if (groundEffects.isEmpty()) emptyList() else groundEffects.toList(),
            floatingTexts = if (floatingTexts.isEmpty()) emptyList() else floatingTexts.toList(),
            ambientParticles = ambientParticles.toList(),
            nearbyExit = if (exitLocked) null else zone.exits.firstOrNull { it.position.distanceTo(playerPos) <= it.radius + 12f },
            nearbyInteractable = findNearbyInteractable(),
            tappedEntityId = tappedEntityId,
            activeBanner = activeBanner,
            screenShake = screenShake,
            isLiveNeutralCombatActive = isLiveNeutralCombatActive(),
            composureRemainingSec = composureRemainingSec,
            neutralCastLockSec = neutralCastLockSec,
            trainingTargetRespawnSec = trainingTargetRespawnSec,
            trainingPlayerHp = trainingPlayerHp,
            trainingPlayerMaxHp = trainingPlayerMaxHp,
            activeTrainingEncounter = activeTrainingEncounter,
            trainingDefeatResetSec = trainingDefeatResetSec,
            isTrainingEncounterComplete = trainingEncounterComplete,
            trainingProgression = trainingProgression?.toSummary(trainingPlayerHp),
            levelUpNoticeText = levelUpNoticeText,
            neutralLevelUpNoticeText = neutralLevelUpNoticeText,
            xpLevelUpEventId = lastXpLevelUpEventId,
            stoneguardTempHp = stoneguardState.tempHp,
            stoneguardRemainingSec = stoneguardState.remainingSec,
            pendingLiveCastElement = pendingLiveCast?.element,
            pendingLiveCastGesture = pendingLiveCast?.gesture,
            pendingLiveCastProgress = pendingLiveCast?.let { cast ->
                (1f - (cast.remainingWindUpSec / cast.totalWindUpSec.coerceAtLeast(0.001f))).coerceIn(0f, 1f)
            } ?: 0f,
            lastKnockbackTargetUnits = lastKnockbackTargetUnits,
            trainingCharacterLevelPreset = trainingCharacterLevelPreset,
            trainingAbilityPreset = trainingAbilityPreset,
            effectiveLiveCombatLoadout = liveCombatLoadout(),
            effectiveLiveElements = effectiveElements,
            unlockedEarthAbilities = effectiveEarthAbilities,
            isPlayerKnockedBack = playerKnockback != null,
            playerStaggerRemainingSec = trainingPlayerStaggerSec,
            pendingWallRecoverySec = playerKnockback
                ?.takeIf { it.wallContacted && !it.wallPenaltyResolved }
                ?.wallPenaltyWaitSec
                ?: 0f,
            isTrainingRoomExitLocked = exitLocked,
            earthProgression = earthProgression?.toSummary(trainingPlayerHp),
            enemyStoneguardTempHp = activeEnemyGuard?.tempHp ?: 0,
            enemyStoneguardRemainingSec = activeEnemyGuard?.remainingSec ?: 0f,
            equipmentLoadout = equipmentLoadout,
            equipmentPermission = evaluateEquipmentChangePermission(),
            characterXpProgress = when {
                isAdventureRoomActive() -> adventureCharacterXpProgress
                trainingProgression != null ->
                    trainingProgression!!.characterTrack.progressRatio.toFloat().coerceIn(0f, 1f)
                earthProgression != null ->
                    earthProgression!!.characterTrack.progressRatio.toFloat().coerceIn(0f, 1f)
                else -> 0f
            },
            characterLevel = when {
                isAdventureRoomActive() -> adventureCharacterLevel
                trainingProgression != null -> trainingProgression!!.characterTrack.level
                earthProgression != null -> earthProgression!!.characterTrack.level
                trainingCharacterLevelPreset > 0 -> trainingCharacterLevelPreset
                else -> 0
            },
            simulationElapsedSec = simulationElapsedSec,
            isPlayerMoving = isPlayerMovingThisTick,
            isAdventureMode = isAdventureRoomActive(),
            isEncounterLocked = isEncounterLockedForAdventure(),
            isEncounterWaveLocked = isTrainingWaveLocked(),
            isDefeatPending = pendingProductionDefeatEventKey != null || trainingDefeatResetSec > 0f,
            boulders = if (environmentSystem.hasActiveEnvironment) environmentSystem.currentBoulders() else emptyList(),
            breakables = if (environmentSystem.hasActiveEnvironment) environmentSystem.currentBreakables() else emptyList(),
            pressurePlates = if (environmentSystem.hasActiveEnvironment) environmentSystem.currentPlates() else emptyList(),
            rewards = if (environmentSystem.hasActiveEnvironment) environmentSystem.currentRewards() else emptyList(),
            environmentalPracticeIncludeHostile = environmentalPracticeIncludeHostile,
            contextualInteract = findContextualInteractTarget(),
            activePhases = currentEffectiveWorldPhases(),
            wildlife = if (environmentSystem.hasActiveEnvironment) environmentSystem.currentWildlife() else emptyList()
        )
    }

    companion object {
        const val MAX_FLOATING_TEXTS: Int = 28
    }
}
