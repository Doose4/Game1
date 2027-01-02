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

        fun isPlayerAlive(): Boolean = true
    }

    private val pushing = EnvironmentPushing(config)
    private val ballistics = EnvironmentBallistics(config, pushing)

    private var activeRoomId: String = ""
    private var activePhases: Set<String> = emptySet()
    private var allTerrainRegions: List<TerrainRegion> = emptyList()
    private var terrainRegions: List<TerrainRegion> = emptyList()
    private val allBoulders: MutableList<MovableBoulderState> = mutableListOf()
    private val boulders: MutableList<MovableBoulderState> = mutableListOf()
    private val allBreakables: MutableList<BreakableObjectState> = mutableListOf()
    private val breakables: MutableList<BreakableObjectState> = mutableListOf()
    private val allPlates: MutableList<PressurePlateState> = mutableListOf()
    private val plates: MutableList<PressurePlateState> = mutableListOf()
    private val puzzlesById: MutableMap<String, PuzzleDef> = LinkedHashMap()
    private val completedPuzzleIds: MutableSet<String> = LinkedHashSet()
    private val allRewards: MutableList<RewardRuntimeState> = mutableListOf()
    private val rewards: MutableList<RewardRuntimeState> = mutableListOf()
    private val allWildlife: MutableList<WildlifeCritterState> = mutableListOf()
    private val wildlife: MutableList<WildlifeCritterState> = mutableListOf()
    private val activeMovingBoulders: MutableSet<String> = HashSet()
    private val movedBouldersThisTick: MutableSet<String> = HashSet()
    private val recordBoulderMoved: (String) -> Unit = { id -> movedBouldersThisTick.add(id) }
    private val isBoulderTerrainPermitted: (Vec2, Float) -> Boolean = { pos, radius ->
        pushing.isTerrainPermitted(terrainRegions, pos, radius, isBoulder = true)
    }

    val hasActiveEnvironment: Boolean
        get() = terrainRegions.isNotEmpty() ||
            boulders.isNotEmpty() ||
            breakables.isNotEmpty() ||
            plates.isNotEmpty() ||
            puzzlesById.isNotEmpty() ||
            rewards.isNotEmpty() ||
            wildlife.isNotEmpty()

    fun currentRoomId(): String = activeRoomId
    fun currentActivePhases(): Set<String> = activePhases
    fun isPhaseActive(phaseCondition: String?): Boolean = PhaseAvailability.isActive(phaseCondition, activePhases)
    fun scopedId(localId: String): String = RoomScopedIds.scope(activeRoomId, localId)
    fun currentBoulders(): List<MovableBoulderState> = boulders.toList()
    fun currentBreakables(): List<BreakableObjectState> = breakables.toList()
    fun currentPlates(): List<PressurePlateState> = plates.toList()
    fun currentRewards(): List<RewardRuntimeState> = rewards.toList()
    internal fun currentRewardsView(): List<RewardRuntimeState> = rewards
    fun currentWildlife(): List<WildlifeCritterState> = wildlife.toList()
    fun currentCompletedPuzzleIds(): Set<String> = completedPuzzleIds.toSet()
    fun currentTerrainRegions(): List<TerrainRegion> = terrainRegions
    fun activePushContactSec(): Float = pushing.activeContactSec
    fun activePushAccelSec(): Float = pushing.activePushAccelSec
    fun isPushEngaged(): Boolean = pushing.isPushEngaged
    fun isAnyBoulderMoving(): Boolean = activeMovingBoulders.isNotEmpty() || movedBouldersThisTick.isNotEmpty()
    fun isBoulderMoving(id: String): Boolean = id in activeMovingBoulders || id in movedBouldersThisTick
    fun clearPushContact() = pushing.clearContact()

    /**
     * Emits transition-driven [EnvironmentalAudioKind.BOULDER_MOVE_STARTED] and
     * [EnvironmentalAudioKind.BOULDER_MOVE_STOPPED] events once per start/stop transition
     * instead of spamming every frame.
     */
    fun flushBoulderMovementAudio(events: MutableList<EngineEvent>) {
        for (id in movedBouldersThisTick) {
            if (activeMovingBoulders.add(id)) {
                events += EngineEvent.EnvironmentalAudioTriggered(
                    kind = EnvironmentalAudioKind.BOULDER_MOVE_STARTED,
                    objectId = id,
                    isActive = true
                )
            }
        }
        if (activeMovingBoulders.isNotEmpty()) {
            val iter = activeMovingBoulders.iterator()
            while (iter.hasNext()) {
                val id = iter.next()
                if (id !in movedBouldersThisTick) {
                    iter.remove()
                    events += EngineEvent.EnvironmentalAudioTriggered(
                        kind = EnvironmentalAudioKind.BOULDER_MOVE_STOPPED,
                        objectId = id,
                        isActive = false
                    )
                }
            }
        }
        movedBouldersThisTick.clear()
    }

    /**
     * Emits [EnvironmentalAudioKind.BOULDER_MOVE_STOPPED] for any boulder currently tracked as moving
     * (used on pause, room exit, and reset so looping grinding audio hooks never stay stuck on).
     */
    fun stopAllBoulderMovementAudio(events: MutableList<EngineEvent>) {
        val toStop = LinkedHashSet<String>()
        toStop.addAll(activeMovingBoulders)
        toStop.addAll(movedBouldersThisTick)
        activeMovingBoulders.clear()
        movedBouldersThisTick.clear()
        for (id in toStop) {
            events += EngineEvent.EnvironmentalAudioTriggered(
                kind = EnvironmentalAudioKind.BOULDER_MOVE_STOPPED,
                objectId = id,
                isActive = false
            )
        }
    }

    /**
     * Updates active declarative world phases and rebuilds active runtime views without
     * losing state of temporarily inactive objects.
     */
    fun setActivePhases(phases: Set<String>, events: MutableList<EngineEvent>? = null) {
        if (phases == activePhases) return
        syncRuntimeListsBackToAll()
        activePhases = phases.toSet()
        rebuildActiveViewsFromAll()
        if (activeMovingBoulders.isNotEmpty() || movedBouldersThisTick.isNotEmpty()) {
            val activeIds = boulders.mapTo(HashSet(boulders.size)) { it.id }
            val iter = activeMovingBoulders.iterator()
            while (iter.hasNext()) {
                val id = iter.next()
                if (id !in activeIds) {
                    iter.remove()
                    events?.add(
                        EngineEvent.EnvironmentalAudioTriggered(
                            kind = EnvironmentalAudioKind.BOULDER_MOVE_STOPPED,
                            objectId = id,
                            isActive = false
                        )
                    )
                }
            }
            movedBouldersThisTick.removeAll { it !in activeIds }
        }
        pushing.clearContact()
    }

    private fun syncRuntimeListsBackToAll() {
        if (allBoulders.isNotEmpty() && boulders.isNotEmpty()) {
            val byId = boulders.associateBy { it.id }
            for (i in allBoulders.indices) byId[allBoulders[i].id]?.let { allBoulders[i] = it }
        }
        if (allBreakables.isNotEmpty() && breakables.isNotEmpty()) {
            val byId = breakables.associateBy { it.id }
            for (i in allBreakables.indices) byId[allBreakables[i].id]?.let { allBreakables[i] = it }
        }
        if (allPlates.isNotEmpty() && plates.isNotEmpty()) {
            val byId = plates.associateBy { it.id }
            for (i in allPlates.indices) byId[allPlates[i].id]?.let { allPlates[i] = it }
        }
        if (allRewards.isNotEmpty() && rewards.isNotEmpty()) {
            val byId = rewards.associateBy { it.id }
            for (i in allRewards.indices) byId[allRewards[i].id]?.let { allRewards[i] = it }
        }
        if (allWildlife.isNotEmpty() && wildlife.isNotEmpty()) {
            val byId = wildlife.associateBy { it.id }
            for (i in allWildlife.indices) byId[allWildlife[i].id]?.let { allWildlife[i] = it }
        }
    }

    private fun rebuildActiveViewsFromAll() {
        terrainRegions = allTerrainRegions.filter { isPhaseActive(it.phaseCondition) }
        boulders.clear()
        allBoulders.filterTo(boulders) { isPhaseActive(it.phaseCondition) }
        breakables.clear()
        allBreakables.filterTo(breakables) { isPhaseActive(it.phaseCondition) }
        plates.clear()
        allPlates.filterTo(plates) { isPhaseActive(it.phaseCondition) }
        rewards.clear()
        allRewards.filterTo(rewards) { isPhaseActive(it.phaseCondition) }
        wildlife.clear()
        allWildlife.filterTo(wildlife) { isPhaseActive(it.phaseCondition) }
    }

    fun clear() {
        activeRoomId = ""
        allTerrainRegions = emptyList()
        terrainRegions = emptyList()
        allBoulders.clear()
        boulders.clear()
        allBreakables.clear()
        breakables.clear()
        allPlates.clear()
        plates.clear()
        puzzlesById.clear()
        completedPuzzleIds.clear()
        allRewards.clear()
        rewards.clear()
        allWildlife.clear()
        wildlife.clear()
        activeMovingBoulders.clear()
        movedBouldersThisTick.clear()
        pushing.reset()
    }

    /**
     * Loads a room environment on room entry or re-entry.
     * Permanently completed puzzles retain their completion state and designated boulder positions;
     * incomplete puzzles reset cleanly; rewards restore persistent lifecycle state (matching both
     * room-scoped `roomId:localId` and legacy unscoped `localId`).
     */
    fun loadRoom(
        roomId: String,
        definition: RoomEnvironmentDef,
        persistentCompletedPuzzleIds: Set<String> = emptySet(),
        persistentRevealedRewardIds: Set<String> = emptySet(),
        persistentCollectedRewardIds: Set<String> = emptySet(),
        persistentRewardRemainingAesById: Map<String, Long> = emptyMap(),
        activePhases: Set<String> = this.activePhases
    ) {
        clear()
        activeRoomId = roomId
        this.activePhases = activePhases.toSet()
        allTerrainRegions = definition.terrainRegions.toList()

        for (puzzle in definition.puzzles) {
            puzzlesById[puzzle.id] = puzzle
            if (puzzle.permanent && RoomScopedIds.matches(puzzle.id, roomId, persistentCompletedPuzzleIds)) {
                completedPuzzleIds += puzzle.id
            }
        }

        for (def in definition.boulders) {
            val matchingCompletedPuzzle = when {
                def.puzzleId != null && def.puzzleId in completedPuzzleIds -> puzzlesById[def.puzzleId]
                else -> puzzlesById.values.firstOrNull { pz ->
                    pz.id in completedPuzzleIds && def.id in pz.completedBoulderPositions
                }
            }
            val designatedPos = if (matchingCompletedPuzzle != null) {
                matchingCompletedPuzzle.completedBoulderPositions[def.id]
                    ?: def.completedPos
                    ?: def.completedPositions.firstOrNull()
                    ?: def.initialPos
            } else {
                def.initialPos
            }
            allBoulders += MovableBoulderState(
                id = def.id,
                position = designatedPos,
                collisionRadius = def.collisionRadius,
                sizeCategory = def.sizeCategory,
                visualBounds = def.visualBounds,
                puzzleId = def.puzzleId,
                completedPos = def.completedPos ?: def.completedPositions.firstOrNull(),
                phaseCondition = def.phaseCondition,
                completedPositions = def.completedPositions,
                isSettled = matchingCompletedPuzzle != null
            )
        }

        for (def in definition.rewards) {
            val isCollected = RoomScopedIds.matches(def.id, roomId, persistentCollectedRewardIds)
            val remainingOverride = RoomScopedIds.lookupRemainingAes(def.id, roomId, persistentRewardRemainingAesById)
            val isRevealedByPuzzle = def.revealedByPuzzleId != null && def.revealedByPuzzleId in completedPuzzleIds
            val isRevealed = RoomScopedIds.matches(def.id, roomId, persistentRevealedRewardIds) || isRevealedByPuzzle
            val (lifecycle, remaining) = when {
                isCollected -> RewardLifecycleState.COLLECTED to 0L
                remainingOverride != null && remainingOverride <= 0L -> RewardLifecycleState.COLLECTED to 0L
                remainingOverride != null && remainingOverride < def.aesAmount ->
                    RewardLifecycleState.PARTIALLY_COLLECTED to remainingOverride.coerceAtLeast(0L)
                isRevealed || !def.startsHidden -> RewardLifecycleState.REVEALED to def.aesAmount
                else -> RewardLifecycleState.HIDDEN to def.aesAmount
            }
            allRewards += RewardRuntimeState(
                id = def.id,
                position = def.position,
                radius = def.radius,
                visualBounds = def.visualBounds,
                lifecycle = lifecycle,
                totalAes = def.aesAmount,
                remainingAes = remaining,
                revealedByBreakableId = def.revealedByBreakableId,
                revealedByPuzzleId = def.revealedByPuzzleId,
                phaseCondition = def.phaseCondition
            )
        }

        for (def in definition.breakables) {
            val linkedReward = def.revealedRewardId?.let { rid -> allRewards.firstOrNull { it.id == rid } }
            val destroyedByReward = linkedReward != null && linkedReward.lifecycle != RewardLifecycleState.HIDDEN
            val destroyedByPuzzle = def.puzzleId != null && def.puzzleId in completedPuzzleIds
            allBreakables += BreakableObjectState(
                id = def.id,
                kind = def.kind,
                position = def.position,
                collisionRadius = def.collisionRadius,
                sizeCategory = def.sizeCategory,
                visualBounds = def.visualBounds,
                destroyed = destroyedByReward || destroyedByPuzzle,
                revealedRewardId = def.revealedRewardId,
                puzzleId = def.puzzleId,
                phaseCondition = def.phaseCondition
            )
        }

        for (def in definition.plates) {
            val isCompleted = def.puzzleId != null && def.puzzleId in completedPuzzleIds
            allPlates += PressurePlateState(
                id = def.id,
                position = def.position,
                radius = def.radius,
                visualBounds = def.visualBounds,
                puzzleId = def.puzzleId,
                allowPlayer = def.allowPlayer,
                allowEnemy = def.allowEnemy,
                allowBoulder = def.allowBoulder,
                isPressed = isCompleted,
                phaseCondition = def.phaseCondition,
                activationMode = def.activationMode
            )
        }

        for (def in definition.wildlife) {
            val rewardAlreadyRevealed = def.revealedRewardId != null && (
                RoomScopedIds.matches(def.revealedRewardId, roomId, persistentRevealedRewardIds) ||
                    RoomScopedIds.matches(def.revealedRewardId, roomId, persistentCollectedRewardIds)
                )
            allWildlife += WildlifeCritterState(
                id = def.id,
                kind = def.kind,
                position = def.initialPos,
                triggerRadius = def.triggerRadius,
                fleeSpeed = def.fleeSpeed,
                escapeWaypoints = def.escapeWaypoints,
                isTriggered = rewardAlreadyRevealed,
                isGone = rewardAlreadyRevealed,
                revealedRewardId = def.revealedRewardId,
                phaseCondition = def.phaseCondition
            )
        }

        rebuildActiveViewsFromAll()
    }

    fun captureActiveSnapshot(): ActiveEnvironmentSnapshot {
        syncRuntimeListsBackToAll()
        return ActiveEnvironmentSnapshot(
            roomId = activeRoomId,
            boulders = allBoulders.toList(),
            breakables = allBreakables.toList(),
            plates = allPlates.toList(),
            completedPuzzleIds = completedPuzzleIds.toSet(),
            rewards = allRewards.toList()
        )
    }

    fun restoreActiveSnapshot(snapshot: ActiveEnvironmentSnapshot) {
        activeRoomId = snapshot.roomId
        allBoulders.clear()
        allBoulders.addAll(snapshot.boulders)
        allBreakables.clear()
        allBreakables.addAll(snapshot.breakables)
        allPlates.clear()
        allPlates.addAll(snapshot.plates)
        completedPuzzleIds.clear()
        completedPuzzleIds.addAll(snapshot.completedPuzzleIds)
        allRewards.clear()
        allRewards.addAll(snapshot.rewards)
        rebuildActiveViewsFromAll()
        activeMovingBoulders.clear()
        movedBouldersThisTick.clear()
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
            events = events,
            onBoulderMoved = recordBoulderMoved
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
        if (boulder.isSettled) return false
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
            events = events,
            onBoulderMoved = recordBoulderMoved
        )
    }

    fun updatePlatesAndPuzzles(
        playerPos: Vec2,
        playerRadius: Float,
        enemies: List<EnemyEntity>,
        events: MutableList<EngineEvent>,
        walkableRects: List<RoomRect> = emptyList(),
        obstacles: List<ObstacleRect> = emptyList(),
        onPlayerUnstuck: ((Vec2) -> Unit)? = null,
        dt: Float = 0f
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
            activePhases = activePhases,
            events = events,
            walkableRects = walkableRects,
            obstacles = obstacles,
            onBoulderSettled = { pushing.clearContact() },
            onPlayerUnstuck = onPlayerUnstuck,
            dt = dt,
            terrainRegions = terrainRegions,
            breakables = breakables,
            isTerrainPermitted = isBoulderTerrainPermitted
        )
    }

    /**
     * Advances untargetable fleeing wildlife critters along predetermined waypoints.
     * Immediately reveals any linked reward upon approach trigger; immune to attacks/displacement.
     */
    fun updateWildlife(
        playerPos: Vec2,
        dt: Float,
        events: MutableList<EngineEvent>
    ) {
        if (wildlife.isEmpty() || dt <= 0f) return
        for (i in wildlife.indices) {
            var critter = wildlife[i]
            if (critter.isGone) continue
            if (!critter.isTriggered) {
                if (playerPos.distanceTo(critter.position) <= critter.triggerRadius) {
                    val revealedId = critter.revealedRewardId
                    if (revealedId != null) {
                        val didReveal = EnvironmentPuzzleAndRewards.revealReward(rewards, revealedId)
                        if (didReveal) {
                            events += EngineEvent.RewardRevealed(rewardId = revealedId)
                        }
                    }
                    val firstTarget = critter.escapeWaypoints.firstOrNull()
                    val facing = if (firstTarget != null) {
                        (firstTarget - critter.position).normalized()
                    } else {
                        critter.facing
                    }
                    critter = critter.copy(
                        isTriggered = true,
                        isGone = critter.escapeWaypoints.isEmpty(),
                        facing = facing
                    )
                }
            }
            if (critter.isTriggered && !critter.isGone) {
                var remainingMove = critter.fleeSpeed * dt
                var pos = critter.position
                var wpIndex = critter.currentWaypointIndex
                var facing = critter.facing
                while (remainingMove > 0f && wpIndex < critter.escapeWaypoints.size) {
                    val target = critter.escapeWaypoints[wpIndex]
                    val delta = target - pos
                    val dist = delta.length()
                    if (dist <= remainingMove + 0.5f) {
                        pos = target
                        remainingMove = (remainingMove - dist).coerceAtLeast(0f)
                        if (dist > 0.01f) facing = delta.normalized()
                        wpIndex++
                    } else {
                        facing = delta.normalized()
                        pos = pos + facing * remainingMove
                        remainingMove = 0f
                    }
                }
                val done = wpIndex >= critter.escapeWaypoints.size
                critter = critter.copy(
                    position = pos,
                    facing = facing,
                    currentWaypointIndex = wpIndex,
                    isGone = done
                )
            }
            wildlife[i] = critter
        }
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

    fun findNearbyEligibleReward(
        playerPos: Vec2,
        playerRadius: Float,
        obstacles: List<ObstacleRect>
    ): RewardRuntimeState? = EnvironmentPuzzleAndRewards.findNearbyEligibleReward(
        rewards = rewards,
        playerPos = playerPos,
        playerRadius = playerRadius,
        obstacles = obstacles
    )

    fun collectRewardById(
        rewardId: String,
        playerPos: Vec2,
        playerRadius: Float,
        obstacles: List<ObstacleRect>,
        events: MutableList<EngineEvent>? = null,
        margin: Float = EnvironmentPuzzleAndRewards.DEFAULT_REWARD_INTERACT_MARGIN
    ): RewardPickupResult? = EnvironmentPuzzleAndRewards.collectRewardById(
        rewards = rewards,
        rewardId = rewardId,
        playerPos = playerPos,
        playerRadius = playerRadius,
        obstacles = obstacles,
        events = events,
        margin = margin
    )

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
        events += EngineEvent.EnvironmentalAudioTriggered(
            kind = EnvironmentalAudioKind.BRANCH_DESTROYED,
            objectId = br.id
        )
    }

    companion object {
        const val PLAYER_CREATURE_KEY: String = "PLAYER"
    }
}
