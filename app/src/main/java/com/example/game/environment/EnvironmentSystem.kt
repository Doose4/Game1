package com.example.game.environment

import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem

/**
 * Slim runtime coordinator for room environmental mechanics.
 *
 * Delegates cohesive logic to:
 * - [EnvironmentPushing] (terrain permissions, 0.15s sustained contact, cardinal pushing)
 * - [EnvironmentBallistics] (swept launch physics, frame-rate-independent damage, projectiles)
 * - [EnvironmentPuzzleAndRewards] (plate occupancy, puzzle completion, reward lifecycles)
 */
class EnvironmentSystem(
    val config: EnvironmentConfig = EnvironmentConfig.DEFAULT
) {
    interface CombatImpactCallbacks {
        fun onBoulderHitPlayer(
            boulderId: String,
            damage: Int,
            impactSpeed: Float,
            sourceElement: ElementType?,
            fromEnemy: Boolean,
            events: MutableList<EngineEvent>
        )

        fun onBoulderHitEnemy(
            enemyIndex: Int,
            enemy: EnemyEntity,
            boulderId: String,
            damage: Int,
            impactSpeed: Float,
            sourceElement: ElementType?,
            fromEnemy: Boolean,
            sourceEnemyId: Int?,
            events: MutableList<EngineEvent>
        )
    }

    private val pushing = EnvironmentPushing(config)
    private val ballistics = EnvironmentBallistics(config, pushing)

    private var activeRoomId: String = ""
    private var terrainRegions: List<TerrainRegion> = emptyList()
    private val boulders: MutableList<MovableBoulderState> = mutableListOf()
    private val breakables: MutableList<BreakableObjectState> = mutableListOf()
    private val plates: MutableList<PressurePlateState> = mutableListOf()
    private val puzzlesById: MutableMap<String, PuzzleDef> = LinkedHashMap()
    private val completedPuzzleIds: MutableSet<String> = LinkedHashSet()
    private val rewards: MutableList<RewardRuntimeState> = mutableListOf()

    val hasActiveEnvironment: Boolean
        get() = terrainRegions.isNotEmpty() ||
            boulders.isNotEmpty() ||
            breakables.isNotEmpty() ||
            plates.isNotEmpty() ||
            puzzlesById.isNotEmpty() ||
            rewards.isNotEmpty()

    fun currentBoulders(): List<MovableBoulderState> = boulders.toList()
    fun currentBreakables(): List<BreakableObjectState> = breakables.toList()
    fun currentPlates(): List<PressurePlateState> = plates.toList()
    fun currentRewards(): List<RewardRuntimeState> = rewards.toList()
    fun currentCompletedPuzzleIds(): Set<String> = completedPuzzleIds.toSet()
    fun currentTerrainRegions(): List<TerrainRegion> = terrainRegions
    fun activePushContactSec(): Float = pushing.activeContactSec
    fun isPushEngaged(): Boolean = pushing.isPushEngaged

    fun clear() {
        activeRoomId = ""
        terrainRegions = emptyList()
        boulders.clear()
        breakables.clear()
        plates.clear()
        puzzlesById.clear()
        completedPuzzleIds.clear()
        rewards.clear()
        pushing.reset()
    }

    /**
     * Loads a room environment on room entry or re-entry.
     * Permanently completed puzzles retain their completion state and designated boulder positions;
     * incomplete puzzles reset cleanly; rewards restore persistent lifecycle state.
     */
    fun loadRoom(
        roomId: String,
        definition: RoomEnvironmentDef,
        persistentCompletedPuzzleIds: Set<String> = emptySet(),
        persistentRevealedRewardIds: Set<String> = emptySet(),
        persistentCollectedRewardIds: Set<String> = emptySet(),
        persistentRewardRemainingAesById: Map<String, Long> = emptyMap()
    ) {
        clear()
        activeRoomId = roomId
        terrainRegions = definition.terrainRegions.toList()

        for (puzzle in definition.puzzles) {
            puzzlesById[puzzle.id] = puzzle
            if (puzzle.permanent && puzzle.id in persistentCompletedPuzzleIds) {
                completedPuzzleIds += puzzle.id
            }
        }

        for (def in definition.boulders) {
            val puzzleCompleted = def.puzzleId != null && def.puzzleId in completedPuzzleIds
            val designatedPos = if (puzzleCompleted) {
                puzzlesById[def.puzzleId]?.completedBoulderPositions?.get(def.id)
                    ?: def.completedPos
                    ?: def.initialPos
            } else {
                def.initialPos
            }
            boulders += MovableBoulderState(
                id = def.id,
                position = designatedPos,
                collisionRadius = def.collisionRadius,
                sizeCategory = def.sizeCategory,
                visualBounds = def.visualBounds,
                puzzleId = def.puzzleId,
                completedPos = def.completedPos
            )
        }

        for (def in definition.rewards) {
            val isCollected = def.id in persistentCollectedRewardIds
            val remainingOverride = persistentRewardRemainingAesById[def.id]
            val isRevealedByPuzzle = def.revealedByPuzzleId != null && def.revealedByPuzzleId in completedPuzzleIds
            val isRevealed = def.id in persistentRevealedRewardIds || isRevealedByPuzzle
            val (lifecycle, remaining) = when {
                isCollected -> RewardLifecycleState.COLLECTED to 0L
                remainingOverride != null && remainingOverride <= 0L -> RewardLifecycleState.COLLECTED to 0L
                remainingOverride != null && remainingOverride < def.aesAmount ->
                    RewardLifecycleState.PARTIALLY_COLLECTED to remainingOverride.coerceAtLeast(0L)
                isRevealed || !def.startsHidden -> RewardLifecycleState.REVEALED to def.aesAmount
                else -> RewardLifecycleState.HIDDEN to def.aesAmount
            }
            rewards += RewardRuntimeState(
                id = def.id,
                position = def.position,
                radius = def.radius,
                visualBounds = def.visualBounds,
                lifecycle = lifecycle,
                totalAes = def.aesAmount,
                remainingAes = remaining,
                revealedByBreakableId = def.revealedByBreakableId,
                revealedByPuzzleId = def.revealedByPuzzleId
            )
        }

        for (def in definition.breakables) {
            val linkedReward = def.revealedRewardId?.let { rid -> rewards.firstOrNull { it.id == rid } }
            val destroyedByReward = linkedReward != null && linkedReward.lifecycle != RewardLifecycleState.HIDDEN
            val destroyedByPuzzle = def.puzzleId != null && def.puzzleId in completedPuzzleIds
            breakables += BreakableObjectState(
                id = def.id,
                kind = def.kind,
                position = def.position,
                collisionRadius = def.collisionRadius,
                sizeCategory = def.sizeCategory,
                visualBounds = def.visualBounds,
                destroyed = destroyedByReward || destroyedByPuzzle,
                revealedRewardId = def.revealedRewardId,
                puzzleId = def.puzzleId
            )
        }

        for (def in definition.plates) {
            val isCompleted = def.puzzleId != null && def.puzzleId in completedPuzzleIds
            plates += PressurePlateState(
                id = def.id,
                position = def.position,
                radius = def.radius,
                visualBounds = def.visualBounds,
                puzzleId = def.puzzleId,
                allowPlayer = def.allowPlayer,
                allowEnemy = def.allowEnemy,
                allowBoulder = def.allowBoulder,
                isPressed = isCompleted
            )
        }
    }

    fun captureActiveSnapshot(): ActiveEnvironmentSnapshot = ActiveEnvironmentSnapshot(
        roomId = activeRoomId,
        boulders = boulders.toList(),
        breakables = breakables.toList(),
        plates = plates.toList(),
        completedPuzzleIds = completedPuzzleIds.toSet(),
        rewards = rewards.toList()
    )

    fun restoreActiveSnapshot(snapshot: ActiveEnvironmentSnapshot) {
        activeRoomId = snapshot.roomId
        boulders.clear()
        boulders.addAll(snapshot.boulders)
        breakables.clear()
        breakables.addAll(snapshot.breakables)
        plates.clear()
        plates.addAll(snapshot.plates)
        completedPuzzleIds.clear()
        completedPuzzleIds.addAll(snapshot.completedPuzzleIds)
        rewards.clear()
        rewards.addAll(snapshot.rewards)
        pushing.clearContact()
    }

    fun tickCooldowns(dt: Float) = pushing.tickCooldowns(dt)

    fun isTerrainPermitted(
        pos: Vec2,
        radius: Float,
        isPlayer: Boolean = false,
        isEnemy: Boolean = false,
        isBoulder: Boolean = false
    ): Boolean = pushing.isTerrainPermitted(terrainRegions, pos, radius, isPlayer, isEnemy, isBoulder)

    fun isBlockedBySolidProp(
        pos: Vec2,
        radius: Float,
        ignoreBoulderId: String? = null
    ): Boolean = pushing.isBlockedBySolidProp(boulders, breakables, pos, radius, ignoreBoulderId)

    fun snapCardinalPushDirection(input: Vec2): Vec2? = pushing.snapCardinalPushDirection(input)

    fun movePlayerWithEnvironment(
        playerPos: Vec2,
        playerRadius: Float,
        moveInput: Vec2,
        baseSpeed: Float,
        dt: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        enemies: List<EnemyEntity>,
        events: MutableList<EngineEvent>
    ): Vec2 {
        if (!hasActiveEnvironment) {
            pushing.clearContact()
            return CollisionSystem.moveWithCollision(
                playerPos, playerRadius, moveInput * (baseSpeed * dt), walkableRects, obstacles
            )
        }
        return pushing.movePlayer(
            playerPos = playerPos,
            playerRadius = playerRadius,
            moveInput = moveInput,
            baseSpeed = baseSpeed,
            dt = dt,
            walkableRects = walkableRects,
            obstacles = obstacles,
            terrainRegions = terrainRegions,
            boulders = boulders,
            breakables = breakables,
            enemies = enemies,
            events = events
        )
    }

    fun moveEnemyWithEnvironment(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>
    ): Vec2 {
        if (!hasActiveEnvironment) {
            return CollisionSystem.moveWithCollision(pos, radius, delta, walkableRects, obstacles)
        }
        return pushing.moveEnemy(pos, radius, delta, walkableRects, obstacles, terrainRegions, boulders, breakables)
    }

    fun moveEnemyWithEnvironmentDetailed(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        preferredDirection: Vec2 = delta
    ): CollisionSystem.CollisionMoveResult {
        if (!hasActiveEnvironment) {
            return CollisionSystem.moveWithCollisionDetailed(
                pos, radius, delta, walkableRects, obstacles, preferredDirection
            )
        }
        return pushing.moveEnemyDetailed(
            pos, radius, delta, walkableRects, obstacles, terrainRegions, boulders, breakables, preferredDirection
        )
    }

    fun launchBoulder(
        boulderId: String,
        direction: Vec2,
        appliedKnockback: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        sourceEntityKey: String? = null,
        sourceEnemyId: Int? = null,
        events: MutableList<EngineEvent>? = null
    ): Boolean {
        val idx = boulders.indexOfFirst { it.id == boulderId }
        if (idx < 0) return false
        val totalDistance = config.resolveLaunchDistance(appliedKnockback)
        if (totalDistance <= 0f) return false
        val boulder = boulders[idx]
        boulders[idx] = boulder.copy(
            activeLaunch = LaunchedBoulder(
                direction = direction.normalized(),
                totalDistance = totalDistance,
                durationSec = config.launchDurationSec,
                sourceElement = sourceElement,
                fromEnemy = fromEnemy,
                sourceEntityKey = sourceEntityKey,
                sourceEnemyId = sourceEnemyId
            )
        )
        pushing.clearContact()
        events?.add(
            EngineEvent.EnvironmentalFeedback(
                objectId = boulder.id,
                kind = EnvironmentalFeedbackKind.BOULDER_LAUNCHED,
                position = boulder.position,
                shakeIntensity = 2.5f,
                playSound = true
            )
        )
        return true
    }

    fun applyMeleeAttack(
        origin: Vec2,
        direction: Vec2,
        reach: Float,
        halfWidth: Float,
        appliedKnockback: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        sourceEntityKey: String?,
        sourceEnemyId: Int? = null,
        obstacles: List<ObstacleRect>,
        events: MutableList<EngineEvent>
    ) {
        if (!hasActiveEnvironment || reach <= 0f) return
        val dir = direction.normalized()
        for (i in breakables.indices) {
            val br = breakables[i]
            if (br.destroyed) continue
            val inRect = CollisionSystem.intersectsOrientedRectCircle(
                origin, dir, reach, halfWidth, br.position, br.collisionRadius
            )
            if (inRect && !CollisionSystem.segmentIntersectsObstacle(origin, br.position, obstacles)) {
                destroyBreakableAt(i, byPlayer = !fromEnemy, events = events)
            }
        }
        if (appliedKnockback >= config.minLaunchKnockback) {
            for (i in boulders.indices) {
                val b = boulders[i]
                val inRect = CollisionSystem.intersectsOrientedRectCircle(
                    origin, dir, reach, halfWidth, b.position, b.collisionRadius
                )
                if (!inRect || CollisionSystem.segmentIntersectsObstacle(origin, b.position, obstacles)) continue
                val kbDir = if (b.position.distanceTo(origin) > 0.001f) (b.position - origin).normalized() else dir
                launchBoulder(b.id, kbDir, appliedKnockback, sourceElement, fromEnemy, sourceEntityKey, sourceEnemyId, events)
            }
        }
    }

    fun applyCircleAttack(
        center: Vec2,
        radius: Float,
        appliedKnockback: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        sourceEntityKey: String?,
        sourceEnemyId: Int? = null,
        events: MutableList<EngineEvent>
    ) {
        if (!hasActiveEnvironment || radius <= 0f) return
        for (i in breakables.indices) {
            val br = breakables[i]
            if (!br.destroyed && center.distanceTo(br.position) <= radius + br.collisionRadius) {
                destroyBreakableAt(i, byPlayer = !fromEnemy, events = events)
            }
        }
        if (appliedKnockback >= config.minLaunchKnockback) {
            for (i in boulders.indices) {
                val b = boulders[i]
                if (center.distanceTo(b.position) <= radius + b.collisionRadius) {
                    val kbDir = if (b.position.distanceTo(center) > 0.001f) {
                        (b.position - center).normalized()
                    } else {
                        Vec2(0f, 1f)
                    }
                    launchBoulder(b.id, kbDir, appliedKnockback, sourceElement, fromEnemy, sourceEntityKey, sourceEnemyId, events)
                }
            }
        }
    }

    fun findClosestProjectileHit(
        start: Vec2,
        end: Vec2,
        projectileRadius: Float
    ): EnvironmentProjectileHit? = if (!hasActiveEnvironment) {
        null
    } else {
        ballistics.findClosestProjectileHit(boulders, breakables, start, end, projectileRadius)
    }

    fun handleProjectileHit(
        hit: EnvironmentProjectileHit,
        direction: Vec2,
        appliedKnockback: Float,
        sourceElement: ElementType?,
        fromEnemy: Boolean,
        sourceEntityKey: String?,
        sourceEnemyId: Int?,
        events: MutableList<EngineEvent>
    ) {
        when (hit.kind) {
            EnvironmentalObjectKind.BREAKABLE_BRANCH,
            EnvironmentalObjectKind.BREAKABLE_BRAMBLE -> {
                val idx = breakables.indexOfFirst { it.id == hit.id && !it.destroyed }
                if (idx >= 0) destroyBreakableAt(idx, byPlayer = !fromEnemy, events = events)
            }
            EnvironmentalObjectKind.MOVABLE_BOULDER -> {
                if (appliedKnockback >= config.minLaunchKnockback) {
                    launchBoulder(hit.id, direction, appliedKnockback, sourceElement, fromEnemy, sourceEntityKey, sourceEnemyId, events)
                }
            }
            else -> Unit
        }
    }

    fun updateLaunchedBoulders(
        dt: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        playerPos: Vec2,
        playerRadius: Float,
        playerSize: SizeCategory,
        enemies: List<EnemyEntity>,
        callbacks: CombatImpactCallbacks,
        events: MutableList<EngineEvent>
    ) {
        ballistics.updateLaunchedBoulders(
            dt = dt,
            walkableRects = walkableRects,
            obstacles = obstacles,
            terrainRegions = terrainRegions,
            boulders = boulders,
            breakables = breakables,
            playerPos = playerPos,
            playerRadius = playerRadius,
            playerSize = playerSize,
            enemies = enemies,
            callbacks = callbacks,
            onDestroyBreakable = ::destroyBreakableAt,
            events = events
        )
    }

    fun updatePlatesAndPuzzles(
        playerPos: Vec2,
        playerRadius: Float,
        enemies: List<EnemyEntity>,
        events: MutableList<EngineEvent>
    ) {
        EnvironmentPuzzleAndRewards.updatePlatesAndPuzzles(
            plates = plates,
            puzzlesById = puzzlesById,
            completedPuzzleIds = completedPuzzleIds,
            boulders = boulders,
            playerPos = playerPos,
            playerRadius = playerRadius,
            enemies = enemies,
            rewards = rewards,
            events = events
        )
    }

    fun revealReward(rewardId: String): Boolean =
        EnvironmentPuzzleAndRewards.revealReward(rewards, rewardId)

    fun collectRewardAtomically(
        rewardId: String,
        events: MutableList<EngineEvent>? = null
    ): RewardPickupResult? = EnvironmentPuzzleAndRewards.collectRewardAtomically(rewards, rewardId, events)

    fun collectRewardPartial(
        rewardId: String,
        maxAmount: Long,
        events: MutableList<EngineEvent>? = null
    ): RewardPickupResult? = EnvironmentPuzzleAndRewards.collectRewardPartial(rewards, rewardId, maxAmount, events)

    fun collectNearbyRewards(
        playerPos: Vec2,
        playerRadius: Float,
        events: MutableList<EngineEvent>
    ): List<RewardPickupResult> = EnvironmentPuzzleAndRewards.collectNearbyRewards(rewards, playerPos, playerRadius, events)

    private fun destroyBreakableAt(
        index: Int,
        byPlayer: Boolean,
        events: MutableList<EngineEvent>
    ) {
        val br = breakables[index]
        if (br.destroyed) return
        breakables[index] = br.copy(destroyed = true)
        val revealedId = br.revealedRewardId
        if (revealedId != null) {
            EnvironmentPuzzleAndRewards.revealReward(rewards, revealedId)
        }
        events += EngineEvent.BreakableDestroyed(
            breakableId = br.id,
            kind = br.kind,
            position = br.position,
            byPlayer = byPlayer,
            revealedRewardId = revealedId
        )
    }

    companion object {
        const val PLAYER_CREATURE_KEY: String = "PLAYER"
    }
}
