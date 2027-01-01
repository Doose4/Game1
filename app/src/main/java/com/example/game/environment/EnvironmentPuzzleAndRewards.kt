package com.example.game.environment

import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.Vec2
import kotlin.math.min

/**
 * Focused helper for pressure plate occupancy, simultaneous continuous puzzle completion,
 * reward reveal, and atomic/partial Aes pickup lifecycle transitions.
 */
internal object EnvironmentPuzzleAndRewards {

    fun updatePlatesAndPuzzles(
        plates: MutableList<PressurePlateState>,
        puzzlesById: Map<String, PuzzleDef>,
        completedPuzzleIds: MutableSet<String>,
        boulders: List<MovableBoulderState>,
        playerPos: Vec2,
        playerRadius: Float,
        enemies: List<EnemyEntity>,
        rewards: MutableList<RewardRuntimeState>,
        events: MutableList<EngineEvent>
    ) {
        if (plates.isEmpty() && puzzlesById.isEmpty()) return
        for (pi in plates.indices) {
            val plate = plates[pi]
            if (plate.puzzleId != null && plate.puzzleId in completedPuzzleIds) {
                if (!plate.isPressed) plates[pi] = plate.copy(isPressed = true)
                continue
            }
            val occupants = LinkedHashSet<String>()
            if (plate.allowPlayer && playerPos.distanceTo(plate.position) <= plate.radius + playerRadius * 0.5f) {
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
            val pressed = occupants.isNotEmpty()
            if (pressed != plate.isPressed || occupants != plate.occupantKeys) {
                plates[pi] = plate.copy(isPressed = pressed, occupantKeys = occupants)
            }
        }

        val plateById = plates.associateBy { it.id }
        for ((puzzleId, puzzle) in puzzlesById) {
            if (puzzleId in completedPuzzleIds || puzzle.requiredPlateIds.isEmpty()) continue
            val allPressed = puzzle.requiredPlateIds.all { reqId ->
                plateById[reqId]?.isPressed == true
            }
            if (allPressed) {
                completedPuzzleIds += puzzleId
                puzzle.revealedRewardId?.let { rid -> revealReward(rewards, rid) }
                events += EngineEvent.PuzzleCompleted(
                    puzzleId = puzzleId,
                    revealedRewardId = puzzle.revealedRewardId
                )
            }
        }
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
        val collected = reward.remainingAes
        rewards[idx] = reward.copy(remainingAes = 0L, lifecycle = RewardLifecycleState.COLLECTED)
        events?.add(
            EngineEvent.RewardCollected(
                rewardId = reward.id,
                collectedAes = collected,
                remainingAes = 0L,
                lifecycle = RewardLifecycleState.COLLECTED
            )
        )
        return RewardPickupResult(reward.id, collected, 0L, RewardLifecycleState.COLLECTED)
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
        val collected = min(reward.remainingAes, maxAmount)
        val remaining = reward.remainingAes - collected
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
                lifecycle = nextLifecycle
            )
        )
        return RewardPickupResult(reward.id, collected, remaining, nextLifecycle)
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
}
