package com.example.game.environment

import com.example.game.ElementType
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.combat.KnockbackConfig
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure physical size classification for creatures and environmental objects.
 * Intentionally decoupled from HP, damage, speed, collision radius, and visual dimensions.
 */
enum class SizeCategory {
    SMALL,
    MEDIUM,
    LARGE,
    MASSIVE
}

/**
 * Visual presentation bounds kept separate from physical collision geometry and [SizeCategory].
 */
data class VisualBounds(
    val width: Float,
    val height: Float,
    val spriteKey: String? = null
)

/**
 * Semantic terrain classification used with [TerrainPermission].
 */
enum class TerrainKind {
    SOLID_GROUND,
    BRIDGE,
    WATER_HAZARD,
    RESTRICTED
}

/**
 * Configurable movement permissions for a terrain region or surface.
 * When multiple regions overlap, the most restrictive permission applies.
 */
data class TerrainPermission(
    val allowPlayer: Boolean = true,
    val allowEnemy: Boolean = true,
    val allowBoulder: Boolean = true
) {
    companion object {
        val ALL_ALLOWED = TerrainPermission(allowPlayer = true, allowEnemy = true, allowBoulder = true)
        val BRIDGE = TerrainPermission(allowPlayer = true, allowEnemy = true, allowBoulder = false)
        val IMPASSABLE = TerrainPermission(allowPlayer = false, allowEnemy = false, allowBoulder = false)
    }
}

/**
 * Rectangular terrain region overriding movement permissions for matching mover types.
 */
data class TerrainRegion(
    val id: String,
    val rect: RoomRect,
    val kind: TerrainKind = TerrainKind.SOLID_GROUND,
    val permission: TerrainPermission = TerrainPermission.ALL_ALLOWED
) {
    companion object {
        fun bridge(id: String, rect: RoomRect): TerrainRegion = TerrainRegion(
            id = id,
            rect = rect,
            kind = TerrainKind.BRIDGE,
            permission = TerrainPermission.BRIDGE
        )
    }
}

enum class EnvironmentalObjectKind {
    MOVABLE_BOULDER,
    BREAKABLE_BRANCH,
    BREAKABLE_BRAMBLE,
    PRESSURE_PLATE,
    REWARD_CACHE
}

enum class EnvironmentalFeedbackKind {
    BLOCKED_PUSH,
    BOULDER_LAUNCHED,
    BOULDER_STOPPED
}

/**
 * Configurable impact damage tier based on actual instantaneous speed at collision (units/sec).
 */
data class ImpactDamageTier(
    val minSpeedUnitsPerSec: Float,
    val damageHp: Int
)

/**
 * Reusable tuning constants for environmental pushing, launching, swept collision, and feedback.
 */
data class EnvironmentConfig(
    val pushSpeedFactor: Float = DEFAULT_PUSH_SPEED_FACTOR,
    val pushContactDelaySec: Float = DEFAULT_PUSH_CONTACT_DELAY_SEC,
    val cardinalForgivenessAngleDeg: Float = DEFAULT_CARDINAL_FORGIVENESS_ANGLE_DEG,
    val blockedPushFeedbackCooldownSec: Float = DEFAULT_BLOCKED_PUSH_COOLDOWN_SEC,
    val blockedPushShakeIntensity: Float = DEFAULT_BLOCKED_PUSH_SHAKE,
    val minLaunchKnockback: Float = DEFAULT_MIN_LAUNCH_KNOCKBACK,
    val displacementFactor: Float = DEFAULT_DISPLACEMENT_FACTOR,
    val launchDurationSec: Float = KnockbackConfig.DEFAULT_DURATION_SEC,
    val impactDamageTiers: List<ImpactDamageTier> = DEFAULT_IMPACT_DAMAGE_TIERS
) {
    /**
     * Converts resolved post-modifier knockback into launched boulder displacement distance,
     * or returns `0f` when below [minLaunchKnockback].
     */
    fun resolveLaunchDistance(appliedKnockback: Float): Float {
        if (!appliedKnockback.isFinite() || appliedKnockback < minLaunchKnockback) return 0f
        return appliedKnockback * displacementFactor
    }

    /**
     * Exact analytical instantaneous speed of a quadratic ease-out launch
     * `d(t) = D * (1 - (1 - t/T)^2)` at geometric travel distance [traveledDistance].
     *
     * Because speed is expressed strictly as a function of distance along the launch curve
     * (`v = (2D/T) * sqrt(1 - d/D)`), collision speed is independent of rendering frame rate `dt`.
     */
    fun computeEaseOutSpeedAtDistance(
        totalDistance: Float,
        durationSec: Float,
        traveledDistance: Float
    ): Float {
        if (totalDistance <= 0f || durationSec <= 0f) return 0f
        val remainingFraction = (1f - (traveledDistance / totalDistance)).coerceIn(0f, 1f)
        val initialSpeed = (2f * totalDistance) / durationSec
        return initialSpeed * sqrt(remainingFraction)
    }

    /**
     * Maps instantaneous collision speed (units/sec) to raw environmental physical HP damage.
     */
    fun impactDamageForSpeed(speedUnitsPerSec: Float): Int {
        if (!speedUnitsPerSec.isFinite() || speedUnitsPerSec <= 0f) return 0
        var damage = 0
        for (tier in impactDamageTiers) {
            if (speedUnitsPerSec >= tier.minSpeedUnitsPerSec) {
                damage = max(damage, tier.damageHp)
            }
        }
        return damage
    }

    companion object {
        const val DEFAULT_PUSH_SPEED_FACTOR: Float = 0.50f
        const val DEFAULT_PUSH_CONTACT_DELAY_SEC: Float = 0.15f
        const val DEFAULT_CARDINAL_FORGIVENESS_ANGLE_DEG: Float = 35f
        const val DEFAULT_BLOCKED_PUSH_COOLDOWN_SEC: Float = 0.35f
        const val DEFAULT_BLOCKED_PUSH_SHAKE: Float = 2.0f
        const val DEFAULT_MIN_LAUNCH_KNOCKBACK: Float = 40f
        const val DEFAULT_DISPLACEMENT_FACTOR: Float = 0.50f

        val DEFAULT_IMPACT_DAMAGE_TIERS: List<ImpactDamageTier> = listOf(
            ImpactDamageTier(minSpeedUnitsPerSec = 0f, damageHp = 0),
            ImpactDamageTier(minSpeedUnitsPerSec = 100f, damageHp = 2),
            ImpactDamageTier(minSpeedUnitsPerSec = 220f, damageHp = 4),
            ImpactDamageTier(minSpeedUnitsPerSec = 350f, damageHp = 6)
        )

        val DEFAULT: EnvironmentConfig = EnvironmentConfig()
    }
}

/**
 * Definition of a movable boulder prop inside a room.
 */
data class MovableBoulderDef(
    val id: String,
    val initialPos: Vec2,
    val collisionRadius: Float = 22f,
    val sizeCategory: SizeCategory = SizeCategory.MEDIUM,
    val visualBounds: VisualBounds = VisualBounds(width = 48f, height = 48f),
    val puzzleId: String? = null,
    val completedPos: Vec2? = null
)

/**
 * Active launch impulse on a [MovableBoulderState].
 * Tracks hit creature keys to enforce at most one hit per creature per launch.
 */
data class LaunchedBoulder(
    val direction: Vec2,
    val totalDistance: Float,
    val durationSec: Float,
    val elapsedSec: Float = 0f,
    val appliedDistance: Float = 0f,
    val sourceElement: ElementType? = null,
    val fromEnemy: Boolean = false,
    val sourceEntityKey: String? = null,
    val sourceEnemyId: Int? = null,
    val hitCreatureKeys: Set<String> = emptySet(),
    val hitBreakableIds: Set<String> = emptySet()
) {
    val isComplete: Boolean
        get() = elapsedSec >= durationSec || appliedDistance >= totalDistance - 1e-4f

    fun advance(dt: Float): Triple<LaunchedBoulder, Float, Float> {
        if (isComplete || dt <= 0f || totalDistance <= 0f) {
            return Triple(this, appliedDistance, 0f)
        }
        val safeDuration = max(0.001f, durationSec)
        val nextElapsed = minOf(safeDuration, elapsedSec + dt)
        val p = (nextElapsed / safeDuration).coerceIn(0f, 1f)
        val easeOut = 1f - (1f - p) * (1f - p)
        val targetCumulative = totalDistance * easeOut
        val startDistance = appliedDistance
        val step = max(0f, targetCumulative - startDistance)
        return Triple(
            copy(
                elapsedSec = nextElapsed,
                appliedDistance = startDistance + step
            ),
            startDistance,
            step
        )
    }
}

/**
 * Runtime state for a movable boulder in the active room.
 */
data class MovableBoulderState(
    val id: String,
    val position: Vec2,
    val collisionRadius: Float,
    val sizeCategory: SizeCategory,
    val visualBounds: VisualBounds,
    val puzzleId: String? = null,
    val completedPos: Vec2? = null,
    val activeLaunch: LaunchedBoulder? = null
)

/**
 * Definition of a single-hit destructible branch or bramble object.
 */
data class BreakableObjectDef(
    val id: String,
    val kind: EnvironmentalObjectKind = EnvironmentalObjectKind.BREAKABLE_BRANCH,
    val position: Vec2,
    val collisionRadius: Float = 20f,
    val sizeCategory: SizeCategory = SizeCategory.SMALL,
    val visualBounds: VisualBounds = VisualBounds(width = 44f, height = 44f),
    val revealedRewardId: String? = null,
    val puzzleId: String? = null
) {
    init {
        require(
            kind == EnvironmentalObjectKind.BREAKABLE_BRANCH ||
                kind == EnvironmentalObjectKind.BREAKABLE_BRAMBLE
        ) {
            "BreakableObjectDef kind must be BREAKABLE_BRANCH or BREAKABLE_BRAMBLE (was $kind)."
        }
    }
}

data class BreakableObjectState(
    val id: String,
    val kind: EnvironmentalObjectKind,
    val position: Vec2,
    val collisionRadius: Float,
    val sizeCategory: SizeCategory,
    val visualBounds: VisualBounds,
    val destroyed: Boolean = false,
    val revealedRewardId: String? = null,
    val puzzleId: String? = null
)

/**
 * Definition of a pressure plate triggered by continuous occupancy from permitted movers.
 */
data class PressurePlateDef(
    val id: String,
    val position: Vec2,
    val radius: Float = 24f,
    val visualBounds: VisualBounds = VisualBounds(width = 50f, height = 50f),
    val puzzleId: String? = null,
    val allowPlayer: Boolean = true,
    val allowEnemy: Boolean = true,
    val allowBoulder: Boolean = true
)

data class PressurePlateState(
    val id: String,
    val position: Vec2,
    val radius: Float,
    val visualBounds: VisualBounds,
    val puzzleId: String? = null,
    val allowPlayer: Boolean = true,
    val allowEnemy: Boolean = true,
    val allowBoulder: Boolean = true,
    val isPressed: Boolean = false,
    val occupantKeys: Set<String> = emptySet()
)

/**
 * Puzzle definition combining simultaneous plate occupancy and permanent completion.
 * No mandatory timers.
 */
data class PuzzleDef(
    val id: String,
    val requiredPlateIds: Set<String>,
    val continuousOccupancy: Boolean = true,
    val permanent: Boolean = true,
    val completedBoulderPositions: Map<String, Vec2> = emptyMap(),
    val revealedRewardId: String? = null
)

/**
 * Persistent reward lifecycle supporting hidden, revealed, partially collected, and collected.
 */
enum class RewardLifecycleState {
    HIDDEN,
    REVEALED,
    PARTIALLY_COLLECTED,
    COLLECTED
}

data class RewardDef(
    val id: String,
    val position: Vec2,
    val radius: Float = 24f,
    val visualBounds: VisualBounds = VisualBounds(width = 32f, height = 32f),
    val aesAmount: Long = 0L,
    val startsHidden: Boolean = false,
    val revealedByBreakableId: String? = null,
    val revealedByPuzzleId: String? = null
) {
    init {
        require(aesAmount >= 0L) { "RewardDef aesAmount must be non-negative (was $aesAmount)." }
    }
}

data class RewardRuntimeState(
    val id: String,
    val position: Vec2,
    val radius: Float,
    val visualBounds: VisualBounds,
    val lifecycle: RewardLifecycleState,
    val totalAes: Long,
    val remainingAes: Long,
    val revealedByBreakableId: String? = null,
    val revealedByPuzzleId: String? = null
)

/**
 * Room-level environmental object definitions attached optionally to [com.example.game.ZoneDefinition].
 */
data class RoomEnvironmentDef(
    val terrainRegions: List<TerrainRegion> = emptyList(),
    val boulders: List<MovableBoulderDef> = emptyList(),
    val breakables: List<BreakableObjectDef> = emptyList(),
    val plates: List<PressurePlateDef> = emptyList(),
    val puzzles: List<PuzzleDef> = emptyList(),
    val rewards: List<RewardDef> = emptyList()
) {
    val isEmpty: Boolean
        get() = terrainRegions.isEmpty() &&
            boulders.isEmpty() &&
            breakables.isEmpty() &&
            plates.isEmpty() &&
            puzzles.isEmpty() &&
            rewards.isEmpty()

    companion object {
        val EMPTY: RoomEnvironmentDef = RoomEnvironmentDef()
    }
}

/**
 * Immutable snapshot of active in-room environmental state for application suspension/resume.
 * Distinct from room re-entry, which resets incomplete puzzles.
 */
data class ActiveEnvironmentSnapshot(
    val roomId: String,
    val boulders: List<MovableBoulderState>,
    val breakables: List<BreakableObjectState>,
    val plates: List<PressurePlateState>,
    val completedPuzzleIds: Set<String>,
    val rewards: List<RewardRuntimeState>
)

/**
 * Immutable environmental object hit descriptor returned when sweeping projectiles.
 */
data class EnvironmentProjectileHit(
    val kind: EnvironmentalObjectKind,
    val id: String,
    val hitFraction: Float
)

/**
 * Result of attempting an atomic or partial Aes reward pickup.
 */
data class RewardPickupResult(
    val rewardId: String,
    val collectedAes: Long,
    val remainingAes: Long,
    val lifecycle: RewardLifecycleState
)
