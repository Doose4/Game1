package com.example.game.combat

import com.example.game.ElementType
import com.example.game.Vec2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Configurable provisional tuning for Gate A2.4c physical knockback,
 * wall impact collision damage/stagger, and directional wall recovery.
 *
 * Pure Kotlin and independent of Android, Compose, and GameEngine.
 */
data class KnockbackConfig(
    val durationSec: Float = DEFAULT_DURATION_SEC,
    val playerControlFactor: Float = DEFAULT_PLAYER_CONTROL_FACTOR,
    val shieldBreakMinorFallbackUnits: Float = DEFAULT_SHIELD_BREAK_MINOR_FALLBACK_UNITS,
    val minWallImpactQualifyingUnits: Float = DEFAULT_MIN_WALL_IMPACT_QUALIFYING_UNITS,
    val wallImpactDamageHp: Int = DEFAULT_WALL_IMPACT_DAMAGE_HP,
    val wallImpactStaggerSec: Float = DEFAULT_WALL_IMPACT_STAGGER_SEC,
    val wallRecoveryMaxAngleDeg: Float = DEFAULT_WALL_RECOVERY_MAX_ANGLE_DEG,
    val wallRecoveryPreContactSec: Float = DEFAULT_WALL_RECOVERY_PRE_CONTACT_SEC,
    val wallRecoveryPostContactSec: Float = DEFAULT_WALL_RECOVERY_POST_CONTACT_SEC,
    val enemyStaggerSec: Float = DEFAULT_ENEMY_STAGGER_SEC
) {
    val recoveryCosThreshold: Float =
        cos(Math.toRadians(wallRecoveryMaxAngleDeg.toDouble())).toFloat()

    companion object {
        const val DEFAULT_DURATION_SEC: Float = 0.22f
        const val DEFAULT_PLAYER_CONTROL_FACTOR: Float = 0.35f
        const val DEFAULT_SHIELD_BREAK_MINOR_FALLBACK_UNITS: Float = 25f
        const val DEFAULT_MIN_WALL_IMPACT_QUALIFYING_UNITS: Float = 50f
        const val DEFAULT_WALL_IMPACT_DAMAGE_HP: Int = 1
        const val DEFAULT_WALL_IMPACT_STAGGER_SEC: Float = 0.30f
        const val DEFAULT_WALL_RECOVERY_MAX_ANGLE_DEG: Float = 25f
        const val DEFAULT_WALL_RECOVERY_PRE_CONTACT_SEC: Float = 0.150f
        const val DEFAULT_WALL_RECOVERY_POST_CONTACT_SEC: Float = 0.100f
        const val DEFAULT_ENEMY_STAGGER_SEC: Float = 0.30f
        const val MIN_RECOVERY_INPUT_MAGNITUDE: Float = 0.25f

        val DEFAULT: KnockbackConfig = KnockbackConfig()
    }
}

/**
 * Tracks a single smooth ease-out knockback displacement impulse on the player or an enemy.
 *
 * [totalDistance] stores the post-resistance distance before environmental obstruction
 * so wall-impact eligibility (`>= minWallImpactQualifyingUnits`) stays exact.
 * [sourceElement] preserves the initiating player element for wall-impact attribution,
 * or `null` for non-player/environmental knockback.
 */
data class ActiveKnockback(
    val direction: Vec2,
    val totalDistance: Float,
    val durationSec: Float,
    val elapsedSec: Float = 0f,
    val appliedDistance: Float = 0f,
    val wallContacted: Boolean = false,
    val wallNormal: Vec2 = Vec2.Zero,
    val wallPenaltyResolved: Boolean = false,
    val wallPenaltyWaitSec: Float = 0f,
    val wallImpactDamage: Int = KnockbackConfig.DEFAULT_WALL_IMPACT_DAMAGE_HP,
    val wallImpactStaggerSec: Float = KnockbackConfig.DEFAULT_WALL_IMPACT_STAGGER_SEC,
    val sourceElement: ElementType? = null
) {
    val isDisplacementComplete: Boolean
        get() = elapsedSec >= durationSec || wallContacted

    /**
     * Advances the impulse by [dt] and returns the next state plus the scalar
     * displacement step for this tick. Returns `0f` once displacement is complete
     * or after striking a solid surface.
     */
    fun advanceDisplacement(dt: Float): Pair<ActiveKnockback, Float> {
        if (isDisplacementComplete || dt <= 0f || totalDistance <= 0f) {
            return this to 0f
        }
        val safeDuration = max(0.001f, durationSec)
        val nextElapsed = min(safeDuration, elapsedSec + dt)
        val p = (nextElapsed / safeDuration).coerceIn(0f, 1f)
        val easeOut = 1f - (1f - p) * (1f - p)
        val targetCumulative = totalDistance * easeOut
        val step = max(0f, targetCumulative - appliedDistance)
        return copy(
            elapsedSec = nextElapsed,
            appliedDistance = appliedDistance + step
        ) to step
    }

    fun qualifiesForWallImpact(minQualifyingUnits: Float): Boolean =
        totalDistance >= minQualifyingUnits
}

/**
 * Timestamped player movement input sample for pre-contact wall recovery checks.
 */
data class WallInputSample(
    val timeSec: Float,
    val input: Vec2
)

/**
 * Rolling ring-like history of recent player movement inputs for the pre-contact
 * directional wall-recovery window.
 */
class WallRecoveryInputBuffer {
    private val samples = ArrayDeque<WallInputSample>()

    fun record(timeSec: Float, input: Vec2, retainSec: Float = 0.30f) {
        samples.addLast(WallInputSample(timeSec, input))
        val cutoff = timeSec - retainSec
        while (samples.isNotEmpty() && samples.first().timeSec < cutoff) {
            samples.removeFirst()
        }
    }

    fun hasRecoveryInputSince(
        minTimeSec: Float,
        wallNormal: Vec2,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): Boolean = samples.any { sample ->
        sample.timeSec >= minTimeSec &&
            KnockbackMath.isWithinTangentRecoveryAngle(sample.input, wallNormal, config)
    }

    fun clear() {
        samples.clear()
    }
}

/**
 * Pure-Kotlin helpers for knockback impulse scaling and wall-tangent recovery checks.
 */
object KnockbackMath {

    /**
     * Resolves a single effective knockback distance for an incoming hit against the player.
     * - If Stoneguard survives or breaks, uses [preHitStoneguardKbMult] (`max(0, 1 - stoneHp * 0.02)`).
     * - If the hit has no intrinsic knockback (`hitKnockbackUnits <= 0f`) and broke Stoneguard,
     *   uses [config.shieldBreakMinorFallbackUnits] * [preHitStoneguardKbMult] (one impulse).
     * - Never stacks two separate impulses on a shield-breaking hit.
     */
    fun resolveIncomingPlayerKnockbackDistance(
        hitKnockbackUnits: Float,
        shieldBroke: Boolean,
        preHitStoneguardKbMult: Float,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): Float {
        val baseUnits = when {
            hitKnockbackUnits > 0f -> hitKnockbackUnits
            shieldBroke -> config.shieldBreakMinorFallbackUnits
            else -> 0f
        }
        if (baseUnits <= 0f) return 0f
        return max(0f, baseUnits * preHitStoneguardKbMult.coerceAtLeast(0f))
    }

    /**
     * Returns `true` when [input] has magnitude >= [KnockbackConfig.MIN_RECOVERY_INPUT_MAGNITUDE]
     * and lies within [KnockbackConfig.wallRecoveryMaxAngleDeg] of **either** surface tangent
     * perpendicular to [wallNormal].
     */
    fun isWithinTangentRecoveryAngle(
        input: Vec2,
        wallNormal: Vec2,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): Boolean {
        val inputLen = input.length()
        if (inputLen < KnockbackConfig.MIN_RECOVERY_INPUT_MAGNITUDE) return false
        val normalLen = wallNormal.length()
        if (normalLen < 1e-4f) return false
        val nx = wallNormal.x / normalLen
        val ny = wallNormal.y / normalLen
        // Both tangents are +/- (-ny, nx), so abs(dot) tests both simultaneously.
        val tx = -ny
        val ty = nx
        val ix = input.x / inputLen
        val iy = input.y / inputLen
        val absCosAngle = abs(ix * tx + iy * ty)
        return absCosAngle + 1e-4f >= config.recoveryCosThreshold
    }

    /**
     * Returns `true` when [kb] meets the minimum qualifying displacement distance and
     * its direction drives into the collided surface normal.
     */
    fun isWallImpactQualifying(
        kb: ActiveKnockback,
        hitAny: Boolean,
        wallNormal: Vec2,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): Boolean {
        if (!hitAny) return false
        val kbIntoWall = (kb.direction.x * wallNormal.x + kb.direction.y * wallNormal.y) < -0.15f
        return kbIntoWall && kb.qualifiesForWallImpact(config.minWallImpactQualifyingUnits)
    }

    /**
     * Resolves post-collision state transition for an enemy knockback impulse.
     */
    fun resolveEnemyKnockbackStep(
        previousKb: ActiveKnockback,
        nextKb: ActiveKnockback,
        kbStep: Float,
        hitAny: Boolean,
        wallNormal: Vec2,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): EnemyKnockbackResolution = when {
        kbStep <= 0f -> if (nextKb.isDisplacementComplete) {
            EnemyKnockbackResolution.Completed
        } else {
            EnemyKnockbackResolution.InProgress(nextKb)
        }
        hitAny && !previousKb.wallContacted -> {
            if (isWallImpactQualifying(nextKb, hitAny = true, wallNormal = wallNormal, config = config)) {
                EnemyKnockbackResolution.WallImpact(
                    damage = nextKb.wallImpactDamage,
                    staggerSec = nextKb.wallImpactStaggerSec
                )
            } else {
                EnemyKnockbackResolution.Completed
            }
        }
        nextKb.isDisplacementComplete -> EnemyKnockbackResolution.Completed
        else -> EnemyKnockbackResolution.InProgress(nextKb)
    }

    /**
     * Resolves post-collision state transition for a player knockback impulse, including
     * pre-contact tangent wall recovery and transition into the post-contact grace window.
     */
    fun resolvePlayerKnockbackStep(
        nextKb: ActiveKnockback,
        hitAny: Boolean,
        wallNormal: Vec2,
        trainingClockSec: Float,
        recoveryBuffer: WallRecoveryInputBuffer,
        config: KnockbackConfig = KnockbackConfig.DEFAULT
    ): PlayerKnockbackResolution = when {
        hitAny -> {
            if (isWallImpactQualifying(nextKb, hitAny = true, wallNormal = wallNormal, config = config)) {
                val preContactRecovered = recoveryBuffer.hasRecoveryInputSince(
                    minTimeSec = trainingClockSec - config.wallRecoveryPreContactSec,
                    wallNormal = wallNormal,
                    config = config
                )
                if (preContactRecovered) {
                    PlayerKnockbackResolution.Recovered(wallNormal)
                } else {
                    PlayerKnockbackResolution.EnterWallGrace(
                        nextKb.copy(
                            wallContacted = true,
                            wallNormal = wallNormal,
                            wallPenaltyWaitSec = config.wallRecoveryPostContactSec
                        )
                    )
                }
            } else {
                PlayerKnockbackResolution.Completed
            }
        }
        nextKb.isDisplacementComplete -> PlayerKnockbackResolution.Completed
        else -> PlayerKnockbackResolution.InProgress(nextKb)
    }
}

sealed interface EnemyKnockbackResolution {
    data class InProgress(val nextKb: ActiveKnockback) : EnemyKnockbackResolution
    data object Completed : EnemyKnockbackResolution
    data class WallImpact(val damage: Int, val staggerSec: Float) : EnemyKnockbackResolution
}

sealed interface PlayerKnockbackResolution {
    data class InProgress(val nextKb: ActiveKnockback) : PlayerKnockbackResolution
    data object Completed : PlayerKnockbackResolution
    data class Recovered(val wallNormal: Vec2) : PlayerKnockbackResolution
    data class EnterWallGrace(val nextKb: ActiveKnockback) : PlayerKnockbackResolution
}
