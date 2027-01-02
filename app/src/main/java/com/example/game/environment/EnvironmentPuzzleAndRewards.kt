package com.example.game.environment

import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.ObstacleRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem
import kotlin.math.min

/**
 * Focused helper for pressure plate occupancy, simultaneous continuous puzzle completion,
 * reward reveal, and atomic/partial Aes pickup lifecycle transitions.
 */
internal object EnvironmentPuzzleAndRewards {
    const val DEFAULT_REWARD_INTERACT_MARGIN: Float = 14f

    fun updatePlatesAndPuzzles(
        plates: MutableList<PressurePlateState>,
        puzzlesById: Map<String, PuzzleDef>,
        completedPuzzleIds: MutableSet<String>,
        boulders: MutableList<MovableBoulderState>,
        playerPos: Vec2,
        playerRadius: Float,
        enemies: List<EnemyEntity>,
        rewards: MutableList<RewardRuntimeState>,
        events: MutableList<EngineEvent>,
        activePhases: Set<String> = emptySet(),
        walkableRects: List<com.example.game.RoomRect> = emptyList(),
        obstacles: List<ObstacleRect> = emptyList(),
        onBoulderSettled: (() -> Unit)? = null,
        onPlayerUnstuck: ((Vec2) -> Unit)? = null,
        dt: Float = 0f,
        terrainRegions: List<TerrainRegion> = emptyList(),
        breakables: List<BreakableObjectState> = emptyList(),
        isTerrainPermitted: ((Vec2, Float) -> Boolean)? = null
    ) {
        var currentPlayerPos = playerPos
        if (dt > 0f && boulders.isNotEmpty()) {
            currentPlayerPos = advanceSettlingBoulders(
                boulders = boulders,
                breakables = breakables,
                dt = dt,
                currentPlayerPos = currentPlayerPos,
                playerRadius = playerRadius,
                walkableRects = walkableRects,
                obstacles = obstacles,
                terrainRegions = terrainRegions,
                isTerrainPermitted = isTerrainPermitted,
                onPlayerUnstuck = onPlayerUnstuck
            )
        }
        if (plates.isEmpty() && puzzlesById.isEmpty()) return
        for (pi in plates.indices) {
            val plate = plates[pi]
            val occupants = LinkedHashSet<String>()
            if (plate.allowPlayer && currentPlayerPos.distanceTo(plate.position) <= plate.radius + playerRadius * 0.5f) {
                occupants += EnvironmentSystem.PLAYER_CREATURE_KEY
            }
            if (plate.allowEnemy) {
                for (enemy in enemies) {
                    if (enemy.hp > 0 &&
                        enemy.position.distanceTo(plate.position) <= plate.radius + enemy.radius * 0.5f
                    ) {
                        occupants += "ENEMY_${enemy.id}"
                    }
                }
            }
            if (plate.allowBoulder) {
                for (boulder in boulders) {
                    if (boulder.position.distanceTo(plate.position) <= plate.radius + boulder.collisionRadius * 0.5f) {
                        occupants += "BOULDER_${boulder.id}"
                    }
                }
            }
            val wasOccupied = plate.occupantKeys.isNotEmpty()
            val isOccupied = occupants.isNotEmpty()
            val pressed = when (plate.activationMode) {
                PressurePlateMode.CONSTANT_PRESSURE -> isOccupied
                PressurePlateMode.TOGGLE -> if (!wasOccupied && isOccupied) !plate.isPressed else plate.isPressed
            }
            val stateChanged = pressed != plate.isPressed
            if (stateChanged || occupants != plate.occupantKeys) {
                plates[pi] = plate.copy(isPressed = pressed, occupantKeys = occupants)
            }
            if (stateChanged) {
                events += EngineEvent.EnvironmentalAudioTriggered(
                    kind = if (pressed) {
                        EnvironmentalAudioKind.PLATE_ACTIVATED
                    } else {
                        EnvironmentalAudioKind.PLATE_RELEASED
                    },
                    objectId = plate.id,
                    isActive = pressed
                )
            }
        }

        val plateById = plates.associateBy { it.id }
        val boulderIndexById = HashMap<String, Int>(boulders.size)
        for (bi in boulders.indices) {
            boulderIndexById[boulders[bi].id] = bi
        }
        for ((puzzleId, puzzle) in puzzlesById) {
            if (puzzleId in completedPuzzleIds) continue
            if (puzzle.requiredPlateIds.isEmpty() && puzzle.requiredBoulderPositions.isEmpty()) continue
            if (!PhaseAvailability.isActive(puzzle.phaseCondition, activePhases)) continue
            if (puzzle.prerequisitePuzzleIds.any { it !in completedPuzzleIds }) continue
            val platesSatisfied = puzzle.requiredPlateIds.all { reqId ->
                plateById[reqId]?.isPressed == true
            }
            if (!platesSatisfied) continue
            val tolerance = puzzle.boulderDestinationTolerance.coerceAtLeast(0.5f)
            val destinationsSatisfied = puzzle.requiredBoulderPositions.all { (boulderId, targetPos) ->
                val bi = boulderIndexById[boulderId] ?: return@all false
                val b = boulders[bi]
                !b.isSettled && b.position.distanceTo(targetPos) <= tolerance
            }
            if (!destinationsSatisfied) continue

            completedPuzzleIds += puzzleId
            val settleTargets = LinkedHashMap<String, Vec2>()
            puzzle.requiredBoulderPositions.forEach { (id, pos) -> settleTargets[id] = pos }
            puzzle.completedBoulderPositions.forEach { (id, pos) -> settleTargets.putIfAbsent(id, pos) }
            val settleDuration = puzzle.boulderSettleDurationSec.coerceAtLeast(0f)
            var settledAny = false
            for ((boulderId, settlePos) in settleTargets) {
                val bi = boulderIndexById[boulderId] ?: continue
                val b = boulders[bi]
                val distToTarget = b.position.distanceTo(settlePos)
                val shouldAnimateSettle = settleDuration > 0f && distToTarget > 0.5f
                if (shouldAnimateSettle) {
                    boulders[bi] = b.copy(
                        activeLaunch = null,
                        isSettled = true,
                        activeSettle = SettlingBoulder(
                            startPos = b.position,
                            targetPos = settlePos,
                            durationSec = settleDuration,
                            elapsedSec = 0f
                        )
                    )
                } else {
                    boulders[bi] = b.copy(
                        position = settlePos,
                        activeLaunch = null,
                        isSettled = true,
                        activeSettle = null
                    )
                    currentPlayerPos = separatePlayerFromBoulder(
                        currentPlayerPos = currentPlayerPos,
                        playerRadius = playerRadius,
                        boulderPos = settlePos,
                        boulderRadius = b.collisionRadius,
                        walkableRects = walkableRects,
                        obstacles = obstacles,
                        onPlayerUnstuck = onPlayerUnstuck
                    )
                }
                settledAny = true
                events += EngineEvent.EnvironmentalAudioTriggered(
                    kind = EnvironmentalAudioKind.BOULDER_SETTLED,
                    objectId = boulderId,
                    isActive = true
                )
            }
            if (settledAny) {
                onBoulderSettled?.invoke()
            }
            puzzle.revealedRewardId?.let { rid -> revealReward(rewards, rid) }
            events += EngineEvent.PuzzleCompleted(
                puzzleId = puzzleId,
                revealedRewardId = puzzle.revealedRewardId
            )
        }
    }

    private fun advanceSettlingBoulders(
        boulders: MutableList<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        dt: Float,
        currentPlayerPos: Vec2,
        playerRadius: Float,
        walkableRects: List<com.example.game.RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        isTerrainPermitted: ((Vec2, Float) -> Boolean)?,
        onPlayerUnstuck: ((Vec2) -> Unit)?
    ): Vec2 {
        var playerPos = currentPlayerPos
        for (bi in boulders.indices) {
            val b = boulders[bi]
            val settle = b.activeSettle ?: continue
            val safeDuration = settle.durationSec.coerceAtLeast(0.001f)
            val nextElapsed = (settle.elapsedSec + dt).coerceAtMost(safeDuration)
            val p = (nextElapsed / safeDuration).coerceIn(0f, 1f)
            val easeOut = 1f - (1f - p) * (1f - p)
            val desiredPos = settle.startPos + (settle.targetPos - settle.startPos) * easeOut
            val blocked = (walkableRects.isNotEmpty() &&
                CollisionSystem.isPointBlocked(desiredPos, b.collisionRadius, walkableRects, obstacles)) ||
                (isTerrainPermitted != null && !isTerrainPermitted(desiredPos, b.collisionRadius)) ||
                isBlockedByOtherSolidProp(boulders, breakables, desiredPos, b.collisionRadius, b.id)

            if (!blocked) {
                val reachedTarget = nextElapsed >= safeDuration - 1e-5f ||
                    desiredPos.distanceTo(settle.targetPos) <= 0.25f
                val committedPos = if (reachedTarget) settle.targetPos else desiredPos
                boulders[bi] = b.copy(
                    position = committedPos,
                    activeSettle = if (reachedTarget) null else settle.copy(elapsedSec = nextElapsed)
                )
                playerPos = separatePlayerFromBoulder(
                    currentPlayerPos = playerPos,
                    playerRadius = playerRadius,
                    boulderPos = committedPos,
                    boulderRadius = b.collisionRadius,
                    walkableRects = walkableRects,
                    obstacles = obstacles,
                    onPlayerUnstuck = onPlayerUnstuck
                )
            } else {
                // Hold last safe position without tunneling or completing prematurely through an obstacle.
                boulders[bi] = b.copy(activeSettle = settle)
            }
        }
        return playerPos
    }

    private fun isBlockedByOtherSolidProp(
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        pos: Vec2,
        radius: Float,
        ignoreBoulderId: String
    ): Boolean {
        for (other in boulders) {
            if (other.id == ignoreBoulderId) continue
            if (pos.distanceTo(other.position) < radius + other.collisionRadius - 0.01f) return true
        }
        for (br in breakables) {
            if (br.destroyed) continue
            if (pos.distanceTo(br.position) < radius + br.collisionRadius - 0.01f) return true
        }
        return false
    }

    private fun separatePlayerFromBoulder(
        currentPlayerPos: Vec2,
        playerRadius: Float,
        boulderPos: Vec2,
        boulderRadius: Float,
        walkableRects: List<com.example.game.RoomRect>,
        obstacles: List<ObstacleRect>,
        onPlayerUnstuck: ((Vec2) -> Unit)?
    ): Vec2 {
        val minDist = playerRadius + boulderRadius + 1f
        if (currentPlayerPos.distanceTo(boulderPos) >= minDist) return currentPlayerPos
        val away = if (currentPlayerPos.distanceTo(boulderPos) > 0.001f) {
            (currentPlayerPos - boulderPos).normalized()
        } else {
            Vec2(0f, 1f)
        }
        val desiredPos = boulderPos + away * minDist
        val safePos = if (walkableRects.isNotEmpty() &&
            CollisionSystem.isPointBlocked(desiredPos, playerRadius, walkableRects, obstacles)
        ) {
            CollisionSystem.findNearestUnblockedPosition(
                desiredPos, playerRadius, walkableRects, obstacles
            )
        } else {
            desiredPos
        }
        if (safePos != currentPlayerPos) {
            onPlayerUnstuck?.invoke(safePos)
            return safePos
        }
        return currentPlayerPos
    }

    fun revealReward(
        rewards: MutableList<RewardRuntimeState>,
        rewardId: String
    ): Boolean {
        val idx = rewards.indexOfFirst { it.id == rewardId }
        if (idx < 0) return false
        val reward = rewards[idx]
        if (reward.lifecycle != RewardLifecycleState.HIDDEN) return false
        rewards[idx] = reward.copy(lifecycle = RewardLifecycleState.REVEALED)
        return true
    }

    fun collectRewardAtomically(
        rewards: MutableList<RewardRuntimeState>,
        rewardId: String,
        events: MutableList<EngineEvent>?
    ): RewardPickupResult? {
        val idx = rewards.indexOfFirst { it.id == rewardId }
        if (idx < 0) return null
        val reward = rewards[idx]
        if (reward.lifecycle == RewardLifecycleState.HIDDEN ||
            reward.lifecycle == RewardLifecycleState.COLLECTED ||
            reward.remainingAes <= 0L
        ) {
            return null
        }
        val previousRemaining = reward.remainingAes
        val collected = previousRemaining
        rewards[idx] = reward.copy(remainingAes = 0L, lifecycle = RewardLifecycleState.COLLECTED)
        events?.add(
            EngineEvent.RewardCollected(
                rewardId = reward.id,
                collectedAes = collected,
                remainingAes = 0L,
                lifecycle = RewardLifecycleState.COLLECTED,
                previousRemainingAes = previousRemaining
            )
        )
        return RewardPickupResult(
            rewardId = reward.id,
            collectedAes = collected,
            remainingAes = 0L,
            lifecycle = RewardLifecycleState.COLLECTED,
            previousRemainingAes = previousRemaining
        )
    }

    fun collectRewardPartial(
        rewards: MutableList<RewardRuntimeState>,
        rewardId: String,
        maxAmount: Long,
        events: MutableList<EngineEvent>?
    ): RewardPickupResult? {
        if (maxAmount <= 0L) return null
        val idx = rewards.indexOfFirst { it.id == rewardId }
        if (idx < 0) return null
        val reward = rewards[idx]
        if (reward.lifecycle == RewardLifecycleState.HIDDEN ||
            reward.lifecycle == RewardLifecycleState.COLLECTED ||
            reward.remainingAes <= 0L
        ) {
            return null
        }
        val previousRemaining = reward.remainingAes
        val collected = min(previousRemaining, maxAmount)
        val remaining = previousRemaining - collected
        val nextLifecycle = if (remaining == 0L) {
            RewardLifecycleState.COLLECTED
        } else {
            RewardLifecycleState.PARTIALLY_COLLECTED
        }
        rewards[idx] = reward.copy(remainingAes = remaining, lifecycle = nextLifecycle)
        events?.add(
            EngineEvent.RewardCollected(
                rewardId = reward.id,
                collectedAes = collected,
                remainingAes = remaining,
                lifecycle = nextLifecycle,
                previousRemainingAes = previousRemaining
            )
        )
        return RewardPickupResult(
            rewardId = reward.id,
            collectedAes = collected,
            remainingAes = remaining,
            lifecycle = nextLifecycle,
            previousRemainingAes = previousRemaining
        )
    }

    fun collectNearbyRewards(
        rewards: MutableList<RewardRuntimeState>,
        playerPos: Vec2,
        playerRadius: Float,
        events: MutableList<EngineEvent>
    ): List<RewardPickupResult> {
        if (rewards.isEmpty()) return emptyList()
        val collected = mutableListOf<RewardPickupResult>()
        for (i in rewards.indices) {
            val r = rewards[i]
            if (r.lifecycle != RewardLifecycleState.REVEALED &&
                r.lifecycle != RewardLifecycleState.PARTIALLY_COLLECTED
            ) continue
            if (playerPos.distanceTo(r.position) <= r.radius + playerRadius) {
                collectRewardAtomically(rewards, r.id, events)?.let { collected += it }
            }
        }
        return collected
    }
    fun findNearbyEligibleReward(
        rewards: List<RewardRuntimeState>,
        playerPos: Vec2,
        playerRadius: Float,
        obstacles: List<ObstacleRect>,
        margin: Float = DEFAULT_REWARD_INTERACT_MARGIN
    ): RewardRuntimeState? {
        if (rewards.isEmpty()) return null
        var best: RewardRuntimeState? = null
        var bestDist = Float.MAX_VALUE
        for (r in rewards) {
            if (!isRewardEligible(r)) continue
            val dist = playerPos.distanceTo(r.position)
            if (dist > r.radius + playerRadius + margin) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, r.position, obstacles)) continue
            if (dist < bestDist) {
                bestDist = dist
                best = r
            }
        }
        return best
    }

    fun collectRewardById(
        rewards: MutableList<RewardRuntimeState>,
        rewardId: String,
        playerPos: Vec2,
        playerRadius: Float,
        obstacles: List<ObstacleRect>,
        events: MutableList<EngineEvent>?,
        margin: Float = DEFAULT_REWARD_INTERACT_MARGIN
    ): RewardPickupResult? {
        val reward = rewards.firstOrNull { it.id == rewardId } ?: return null
        if (!isRewardEligible(reward)) return null
        if (playerPos.distanceTo(reward.position) > reward.radius + playerRadius + margin) return null
        if (CollisionSystem.segmentIntersectsObstacle(playerPos, reward.position, obstacles)) return null
        return collectRewardAtomically(rewards, rewardId, events)
    }

    private fun isRewardEligible(reward: RewardRuntimeState): Boolean =
        (reward.lifecycle == RewardLifecycleState.REVEALED ||
            reward.lifecycle == RewardLifecycleState.PARTIALLY_COLLECTED) &&
            reward.remainingAes > 0L
}
