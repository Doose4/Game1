package com.example.game.environment

import com.example.game.EngineEvent
import com.example.game.GamePalette
import com.example.game.GameSoundEffect
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.ObstacleRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem

/**
 * Tuning parameters for reusable contextual interaction selection and deduplication.
 */
data class ContextualInteractionConfig(
    val interactMargin: Float = DEFAULT_INTERACT_MARGIN,
    val facingPreferenceUnits: Float = DEFAULT_FACING_PREFERENCE_UNITS,
    val hysteresisMarginUnits: Float = DEFAULT_HYSTERESIS_MARGIN_UNITS,
    val bellRingCooldownSec: Float = DEFAULT_BELL_RING_COOLDOWN_SEC
) {
    companion object {
        const val DEFAULT_INTERACT_MARGIN: Float = 14f
        const val DEFAULT_FACING_PREFERENCE_UNITS: Float = 10f
        const val DEFAULT_HYSTERESIS_MARGIN_UNITS: Float = 8f
        const val DEFAULT_BELL_RING_COOLDOWN_SEC: Float = 0.25f

        val DEFAULT: ContextualInteractionConfig = ContextualInteractionConfig()
    }
}

/**
 * Zero-allocation reusable resolver for selecting, stabilizing, and activating nearby
 * contextual interactions ([InteractionVerb.PICK_UP], [InteractionVerb.TALK],
 * [InteractionVerb.READ], [InteractionVerb.OPEN], [InteractionVerb.RING], [InteractionVerb.EXAMINE]).
 *
 * Keeps selection, facing preference, hysteresis stability, range/line-of-sight validation,
 * and activation deduplication cleanly outside `GameEngine`.
 */
class ContextualInteractionResolver(
    val config: ContextualInteractionConfig = ContextualInteractionConfig.DEFAULT
) {
    private var stickyKind: ContextualInteractKind? = null
    private var stickyId: String? = null
    private val bellCooldownById: MutableMap<String, Float> = HashMap()

    fun reset() {
        stickyKind = null
        stickyId = null
        bellCooldownById.clear()
    }

    fun tickCooldowns(dt: Float) {
        if (dt <= 0f || bellCooldownById.isEmpty()) return
        val iter = bellCooldownById.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val rem = entry.value - dt
            if (rem <= 0f) iter.remove() else entry.setValue(rem)
        }
    }

    fun resolveVerb(node: InteractableNode): InteractionVerb =
        node.interactionVerb ?: when (node.type) {
            InteractableType.ELDER_DIALOGUE,
            InteractableType.PYRE_HERMIT,
            InteractableType.INTERACTION_NPC -> InteractionVerb.TALK
            InteractableType.LORE_TABLET,
            InteractableType.INTERACTION_SIGN -> InteractionVerb.READ
            InteractableType.INTERACTION_BELL -> InteractionVerb.RING
            InteractableType.MIRROR_PORTAL,
            InteractableType.SPELLWRIGHT_ALTAR,
            InteractableType.HEARTH_FOUNTAIN,
            InteractableType.TRAINING_CONTROLLER -> InteractionVerb.EXAMINE
        }

    fun resolveLabel(node: InteractableNode): String {
        val explicit = node.interactionVerb
        if (explicit != null) return explicit.defaultLabel
        return when (node.type) {
            InteractableType.TRAINING_CONTROLLER -> node.label
            else -> resolveVerb(node).defaultLabel
        }
    }

    fun findNearbyInteractable(
        interactables: List<InteractableNode>,
        playerPos: Vec2,
        obstacles: List<ObstacleRect>,
        activePhases: Set<String> = emptySet()
    ): InteractableNode? {
        var best: InteractableNode? = null
        var bestDist = Float.MAX_VALUE
        for (i in interactables.indices) {
            val node = interactables[i]
            if (!PhaseAvailability.isActive(node.phaseCondition, activePhases)) continue
            val dist = playerPos.distanceTo(node.position)
            if (dist > node.radius + config.interactMargin) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, node.position, obstacles)) continue
            if (dist < bestDist) {
                bestDist = dist
                best = node
            }
        }
        return best
    }

    /**
     * Evaluates all eligible rewards and interactables without allocating temporary lists.
     * Picks the lowest effective score (`distance - max(0, facingDot) * facingPreferenceUnits`),
     * preserving the sticky target unless a challenger beats it by [ContextualInteractionConfig.hysteresisMarginUnits].
     */
    fun resolve(
        playerPos: Vec2,
        playerRadius: Float,
        playerFacing: Vec2,
        interactables: List<InteractableNode>,
        environmentSystem: EnvironmentSystem,
        obstacles: List<ObstacleRect>
    ): ContextualInteractTarget? {
        val facingNorm = if (playerFacing.length() > 0.001f) playerFacing.normalized() else Vec2.Zero

        var bestKind: ContextualInteractKind? = null
        var bestId: String? = null
        var bestLabel = ""
        var bestAccent = GamePalette.BURNISHED_GOLD
        var bestVerb = InteractionVerb.EXAMINE
        var bestScore = Float.MAX_VALUE

        var currentStickyValid = false
        var currentStickyKind: ContextualInteractKind? = null
        var currentStickyId: String? = null
        var currentStickyLabel = ""
        var currentStickyAccent = GamePalette.BURNISHED_GOLD
        var currentStickyVerb = InteractionVerb.EXAMINE
        var currentStickyScore = Float.MAX_VALUE

        fun consider(
            kind: ContextualInteractKind,
            id: String,
            label: String,
            accent: Long,
            verb: InteractionVerb,
            pos: Vec2,
            dist: Float
        ) {
            val score = computeEffectiveScore(playerPos, facingNorm, pos, dist)
            if (score < bestScore) {
                bestKind = kind
                bestId = id
                bestLabel = label
                bestAccent = accent
                bestVerb = verb
                bestScore = score
            }
            if (kind == stickyKind && id == stickyId) {
                currentStickyValid = true
                currentStickyKind = kind
                currentStickyId = id
                currentStickyLabel = label
                currentStickyAccent = accent
                currentStickyVerb = verb
                currentStickyScore = score
            }
        }

        if (environmentSystem.hasActiveEnvironment) {
            val rewards = environmentSystem.currentRewardsView()
            for (i in rewards.indices) {
                val r = rewards[i]
                if ((r.lifecycle != RewardLifecycleState.REVEALED &&
                        r.lifecycle != RewardLifecycleState.PARTIALLY_COLLECTED) ||
                    r.remainingAes <= 0L
                ) {
                    continue
                }
                val dist = playerPos.distanceTo(r.position)
                if (dist > r.radius + playerRadius + config.interactMargin) continue
                if (CollisionSystem.segmentIntersectsObstacle(playerPos, r.position, obstacles)) continue
                consider(
                    kind = ContextualInteractKind.REWARD_PICKUP,
                    id = r.id,
                    label = InteractionVerb.PICK_UP.defaultLabel,
                    accent = GamePalette.BURNISHED_GOLD,
                    verb = InteractionVerb.PICK_UP,
                    pos = r.position,
                    dist = dist
                )
            }
        }

        val activePhases = environmentSystem.currentActivePhases()
        for (i in interactables.indices) {
            val node = interactables[i]
            if (!PhaseAvailability.isActive(node.phaseCondition, activePhases)) continue
            val dist = playerPos.distanceTo(node.position)
            if (dist > node.radius + config.interactMargin) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, node.position, obstacles)) continue
            consider(
                kind = ContextualInteractKind.INTERACTABLE,
                id = node.id,
                label = resolveLabel(node),
                accent = node.accentColorArgb,
                verb = resolveVerb(node),
                pos = node.position,
                dist = dist
            )
        }

        val chosenKind: ContextualInteractKind
        val chosenId: String
        val chosenLabel: String
        val chosenAccent: Long
        val chosenVerb: InteractionVerb
        if (bestKind == null || bestId == null) {
            stickyKind = null
            stickyId = null
            return null
        } else if (currentStickyValid &&
            currentStickyKind != null &&
            currentStickyId != null &&
            currentStickyScore <= bestScore + config.hysteresisMarginUnits
        ) {
            chosenKind = currentStickyKind
            chosenId = currentStickyId
            chosenLabel = currentStickyLabel
            chosenAccent = currentStickyAccent
            chosenVerb = currentStickyVerb
        } else {
            chosenKind = bestKind
            chosenId = bestId
            chosenLabel = bestLabel
            chosenAccent = bestAccent
            chosenVerb = bestVerb
        }

        stickyKind = chosenKind
        stickyId = chosenId
        return ContextualInteractTarget(
            kind = chosenKind,
            id = chosenId,
            label = chosenLabel,
            accentColorArgb = chosenAccent,
            verb = chosenVerb
        )
    }

    /**
     * Revalidates target ID, kind, range, line-of-sight, and eligibility before activating.
     */
    fun activate(
        expectedTarget: ContextualInteractTarget?,
        playerPos: Vec2,
        playerRadius: Float,
        playerFacing: Vec2,
        interactables: List<InteractableNode>,
        environmentSystem: EnvironmentSystem,
        obstacles: List<ObstacleRect>,
        onSpawnRewardFloatingText: (amountAes: Long) -> Unit
    ): List<EngineEvent> {
        val target = expectedTarget ?: resolve(
            playerPos = playerPos,
            playerRadius = playerRadius,
            playerFacing = playerFacing,
            interactables = interactables,
            environmentSystem = environmentSystem,
            obstacles = obstacles
        ) ?: return emptyList()

        return when (target.kind) {
            ContextualInteractKind.REWARD_PICKUP -> {
                val out = mutableListOf<EngineEvent>()
                val pickup = environmentSystem.collectRewardById(
                    rewardId = target.id,
                    playerPos = playerPos,
                    playerRadius = playerRadius,
                    obstacles = obstacles,
                    events = out,
                    margin = config.interactMargin
                ) ?: return emptyList()
                if (pickup.collectedAes > 0L) {
                    onSpawnRewardFloatingText(pickup.collectedAes)
                    out += EngineEvent.EnvironmentalAudioTriggered(
                        kind = EnvironmentalAudioKind.REWARD_COLLECTED,
                        objectId = pickup.rewardId
                    )
                    out += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
                }
                if (stickyKind == ContextualInteractKind.REWARD_PICKUP && stickyId == target.id) {
                    stickyKind = null
                    stickyId = null
                }
                out
            }

            ContextualInteractKind.INTERACTABLE -> {
                val node = interactables.firstOrNull { it.id == target.id } ?: return emptyList()
                if (!PhaseAvailability.isActive(node.phaseCondition, environmentSystem.currentActivePhases())) return emptyList()
                if (playerPos.distanceTo(node.position) > node.radius + config.interactMargin) return emptyList()
                if (CollisionSystem.segmentIntersectsObstacle(playerPos, node.position, obstacles)) return emptyList()
                val verb = resolveVerb(node)
                if (verb == InteractionVerb.RING) {
                    if ((bellCooldownById[node.id] ?: 0f) > 0f) return emptyList()
                    bellCooldownById[node.id] = config.bellRingCooldownSec
                    return listOf(
                        EngineEvent.EnvironmentalAudioTriggered(
                            kind = EnvironmentalAudioKind.BELL_RUNG,
                            objectId = node.id
                        ),
                        EngineEvent.SoundTriggered(GameSoundEffect.BELL_CHIME),
                        EngineEvent.InteractTriggered(node)
                    )
                }
                listOf(EngineEvent.InteractTriggered(node))
            }
        }
    }

    private fun computeEffectiveScore(
        playerPos: Vec2,
        facingNorm: Vec2,
        targetPos: Vec2,
        distance: Float
    ): Float {
        if (facingNorm.length() <= 0.001f || distance <= 0.001f) return distance
        val toTargetX = (targetPos.x - playerPos.x) / distance
        val toTargetY = (targetPos.y - playerPos.y) / distance
        val dot = (facingNorm.x * toTargetX + facingNorm.y * toTargetY).coerceIn(0f, 1f)
        return distance - dot * config.facingPreferenceUnits
    }
}
