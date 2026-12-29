package com.example.game.combat

import com.example.game.CombatLoadout
import com.example.game.ElementType
import com.example.game.Vec2
import kotlin.math.max
import kotlin.math.min

/**
 * Authoritative Earth abilities for Gate A2.4b live multi-element combat.
 *
 * Physical gesture mappings:
 * - [STONEBREAKER] -> [CombatKeyGesture.TAP]
 * - [BOULDER_TOSS] -> [CombatKeyGesture.FLICK_UP]
 * - [STONEGUARD] -> [CombatKeyGesture.FLICK_DOWN]
 */
enum class EarthAbility(
    val displayName: String,
    val shortPreviewLabel: String,
    val gesture: CombatKeyGesture
) {
    STONEBREAKER("Stonebreaker", "● BREAKER", CombatKeyGesture.TAP),
    BOULDER_TOSS("Boulder Toss", "▲ BOULDER", CombatKeyGesture.FLICK_UP),
    STONEGUARD("Stoneguard", "▼ GUARD", CombatKeyGesture.FLICK_DOWN)
}

/**
 * Pure gesture-to-ability mapping for [ElementType.EARTH].
 */
object EarthGestureMapping {
    fun abilityFor(gesture: CombatKeyGesture): EarthAbility = when (gesture) {
        CombatKeyGesture.TAP -> EarthAbility.STONEBREAKER
        CombatKeyGesture.FLICK_UP -> EarthAbility.BOULDER_TOSS
        CombatKeyGesture.FLICK_DOWN -> EarthAbility.STONEGUARD
    }
}

/**
 * Gate A2.4b Earth ability tuning constants and pure-Kotlin formulas.
 *
 * Physical knockback displacement and wall recovery are intentionally deferred;
 * provisional knockback target distances are recorded on release/projectile metadata
 * for subsequent displacement integration.
 */
object EarthAbilitySpecs {
    const val EARTH_TEST_ELEMENT_LEVEL: Int = 1
    const val EARTH_NEUTRAL_TARGET_EFFECTIVENESS: Double = 1.0

    // Stonebreaker (EARTH + TAP) — Close Attack, forward oriented rectangle.
    const val STONEBREAKER_POWER: Double = 0.48
    const val STONEBREAKER_WIDTH_UNITS: Float = 72f
    const val STONEBREAKER_HALF_WIDTH_UNITS: Float = STONEBREAKER_WIDTH_UNITS / 2f
    const val STONEBREAKER_REACH_UNITS: Float = 85f
    const val STONEBREAKER_WINDUP_SEC: Float = 0.30f
    const val STONEBREAKER_WINDUP_MOVE_FACTOR: Float = 0.65f
    const val STONEBREAKER_CAST_LOCK_SEC: Float = 0.20f
    const val STONEBREAKER_COOLDOWN_SEC: Float = 1.80f
    const val STONEBREAKER_KNOCKBACK_TARGET_UNITS: Float = 55f
    const val STONEBREAKER_IMPACT_VISUAL_SEC: Float = 0.16f

    // Boulder Toss (EARTH + FLICK_UP) — Far Attack, non-piercing swept projectile.
    const val BOULDER_TOSS_POWER: Double = 0.65
    const val BOULDER_TOSS_SPEED_UNITS_PER_SEC: Float = 340f
    const val BOULDER_TOSS_MAX_RANGE_UNITS: Float = 360f
    const val BOULDER_TOSS_RADIUS: Float = 24f
    const val BOULDER_TOSS_WINDUP_SEC: Float = 0.65f
    const val BOULDER_TOSS_WINDUP_MOVE_FACTOR: Float = 0.40f
    const val BOULDER_TOSS_CAST_LOCK_SEC: Float = 0.25f
    const val BOULDER_TOSS_COOLDOWN_SEC: Float = 2.70f
    const val BOULDER_TOSS_KNOCKBACK_TARGET_UNITS: Float = 90f

    // Stoneguard (EARTH + FLICK_DOWN) — immediate temporary HP shield.
    const val STONEGUARD_CAST_LOCK_SEC: Float = 0.15f
    const val STONEGUARD_COOLDOWN_SEC: Float = 6.00f
    const val STONEGUARD_OTHER_COOLDOWN_SEC: Float = 3.00f
    const val STONEGUARD_DURATION_SEC: Float = 10.00f
    const val STONEGUARD_TEMP_HP_PERCENT: Long = 10L
    const val STONEGUARD_MOVE_PENALTY_PER_HP: Float = 0.01f
    const val STONEGUARD_KNOCKBACK_PENALTY_PER_HP: Float = 0.02f
    const val STONEGUARD_TRAINER_MOVE_OVERRIDE: Float = 0.20f

    /**
     * Exact integer half-up rounding for `max(1, roundHalfUp(displayedMaxHP * 0.10))`.
     */
    fun computeStoneguardTempHp(displayedMaxHp: Int): Int {
        val safeMax = displayedMaxHp.coerceAtLeast(1).toLong()
        val raw = (Math.multiplyExact(safeMax, STONEGUARD_TEMP_HP_PERCENT) + 50L) / 100L
        return max(1L, raw).toInt()
    }

    /**
     * Movement speed multiplier while shielded.
     * Supports an optional trainer override (e.g., [STONEGUARD_TRAINER_MOVE_OVERRIDE]).
     */
    fun computeStoneguardMoveMultiplier(
        remainingStoneHp: Int,
        trainerOverride: Float? = null
    ): Float {
        if (remainingStoneHp <= 0) return 1f
        if (trainerOverride != null) return trainerOverride.coerceIn(0f, 1f)
        return max(0f, 1f - remainingStoneHp * STONEGUARD_MOVE_PENALTY_PER_HP)
    }

    /**
     * Knockback displacement multiplier for a given Stoneguard HP value.
     * Pass the pre-hit stone HP when resolving knockback on a shield-breaking hit.
     */
    fun computeStoneguardKnockbackMultiplier(remainingStoneHp: Int): Float {
        if (remainingStoneHp <= 0) return 1f
        return max(0f, 1f - remainingStoneHp * STONEGUARD_KNOCKBACK_PENALTY_PER_HP)
    }
}

/**
 * Result of routing mitigated incoming damage through an active [StoneguardState].
 */
data class StoneguardAbsorbResult(
    val actualHpDamage: Long,
    val absorbedDamage: Int,
    val broke: Boolean,
    val preHitKnockbackMultiplier: Float,
    val remainingTempHp: Int
)

/**
 * Reusable pure-Kotlin state machine for Earth's Stoneguard temporary HP shield.
 *
 * - Cannot refresh, replenish, or stack while active.
 * - Natural timer expiration clears the shield with NO break event.
 * - Exact depletion or overflow from damage triggers a single break result carrying
 *   the pre-hit knockback multiplier.
 */
class StoneguardState {
    var tempHp: Int = 0
        private set
    var remainingSec: Float = 0f
        private set
    var trainerMoveMultiplierOverride: Float? = null

    val isActive: Boolean
        get() = tempHp > 0 && remainingSec > 0f

    fun activate(displayedMaxHp: Int): Int {
        require(!isActive) { "Cannot reactivate Stoneguard while already active." }
        val granted = EarthAbilitySpecs.computeStoneguardTempHp(displayedMaxHp)
        tempHp = granted
        remainingSec = EarthAbilitySpecs.STONEGUARD_DURATION_SEC
        return granted
    }

    /**
     * Advances the active shield timer. Returns `true` if the shield expired naturally
     * on this tick (which must NOT emit a shield-break event).
     */
    fun tick(dt: Float): Boolean {
        if (!isActive || dt <= 0f) return false
        remainingSec = max(0f, remainingSec - dt)
        if (remainingSec <= 0f) {
            tempHp = 0
            remainingSec = 0f
            return true
        }
        return false
    }

    /**
     * Absorbs already-mitigated incoming damage. Ordinary healing never restores [tempHp].
     */
    fun absorbDamage(mitigatedDamage: Long): StoneguardAbsorbResult {
        val safeDamage = mitigatedDamage.coerceAtLeast(0L)
        if (!isActive) {
            return StoneguardAbsorbResult(
                actualHpDamage = safeDamage,
                absorbedDamage = 0,
                broke = false,
                preHitKnockbackMultiplier = 1f,
                remainingTempHp = 0
            )
        }
        val preHitHp = tempHp
        val preHitKbMult = EarthAbilitySpecs.computeStoneguardKnockbackMultiplier(preHitHp)
        if (safeDamage == 0L) {
            return StoneguardAbsorbResult(
                actualHpDamage = 0L,
                absorbedDamage = 0,
                broke = false,
                preHitKnockbackMultiplier = preHitKbMult,
                remainingTempHp = preHitHp
            )
        }
        val absorbed = min(preHitHp.toLong(), safeDamage).toInt()
        val overflow = safeDamage - absorbed.toLong()
        tempHp = preHitHp - absorbed
        val broke = tempHp == 0
        if (broke) {
            remainingSec = 0f
        }
        return StoneguardAbsorbResult(
            actualHpDamage = overflow,
            absorbedDamage = absorbed,
            broke = broke,
            preHitKnockbackMultiplier = preHitKbMult,
            remainingTempHp = tempHp
        )
    }

    fun moveSpeedMultiplier(): Float = if (isActive) {
        EarthAbilitySpecs.computeStoneguardMoveMultiplier(tempHp, trainerMoveMultiplierOverride)
    } else {
        1f
    }

    fun knockbackMultiplier(): Float = if (isActive) {
        EarthAbilitySpecs.computeStoneguardKnockbackMultiplier(tempHp)
    } else {
        1f
    }

    fun clear() {
        tempHp = 0
        remainingSec = 0f
        trainerMoveMultiplierOverride = null
    }
}

/**
 * Committed pending cast during windup. Direction is locked at activation;
 * cooldown and post-release cast lock are applied only upon release.
 */
data class PendingLiveCast(
    val id: Int,
    val element: ElementType,
    val gesture: CombatKeyGesture,
    val earthAbility: EarthAbility?,
    val committedFacing: Vec2,
    val remainingWindUpSec: Float,
    val totalWindUpSec: Float,
    val moveSpeedFactor: Float,
    val postReleaseCastLockSec: Float,
    val releaseCooldownSec: Float,
    val attackStatHundredths: Long,
    val abilityPower: Double,
    val attackingElementLevel: Int,
    val knockbackTargetUnits: Float,
    val reachUnits: Float = 0f,
    val widthUnits: Float = 0f,
    val impactVisualSec: Float = 0f
) {
    val halfWidthUnits: Float
        get() = widthUnits * 0.5f
}

/**
 * Debug-only Training Console ability presets.
 * Opening Sequence always forces [NEUTRAL_ONLY] regardless of selection.
 */
enum class TrainingAbilityPreset(
    val displayName: String,
    val shortLabel: String
) {
    NEUTRAL_ONLY("Neutral Only", "Neutral"),
    EARTH_TRAINER("Earth Trainer", "Earth TAP"),
    EARTH_COMPLETE("Earth Complete", "Earth All");

    fun buildLoadout(): CombatLoadout = when (this) {
        NEUTRAL_ONLY -> CombatLoadout.initial()
        EARTH_TRAINER, EARTH_COMPLETE -> CombatLoadout.initial().learn(ElementType.EARTH)
    }

    fun liveElements(): Set<ElementType> = when (this) {
        NEUTRAL_ONLY -> setOf(ElementType.NEUTRAL)
        EARTH_TRAINER, EARTH_COMPLETE -> setOf(ElementType.NEUTRAL, ElementType.EARTH)
    }

    fun unlockedEarthAbilities(): Set<EarthAbility> = when (this) {
        NEUTRAL_ONLY -> emptySet()
        EARTH_TRAINER -> setOf(EarthAbility.STONEBREAKER)
        EARTH_COMPLETE -> EarthAbility.entries.toSet()
    }

    fun isGestureUnlocked(element: ElementType, gesture: CombatKeyGesture): Boolean = when (element) {
        ElementType.NEUTRAL -> true
        ElementType.EARTH -> EarthGestureMapping.abilityFor(gesture) in unlockedEarthAbilities()
        else -> false
    }
}

/**
 * Debug-only Training Console character level presets (zero training, charms, and equipment).
 */
val TRAINING_CHARACTER_LEVEL_PRESETS: List<Int> = listOf(0, 2, 5, 15, 30, 50)
