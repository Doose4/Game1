package com.example.game.combat

import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTrainingRanks
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.PermanentCharacterStats
import kotlin.math.pow

/**
 * Classifies whether an attack is eligible for the additional monster-earned Defense
 * training mitigation modifier.
 */
enum class CombatDamageDirection {
    OUTGOING,
    INCOMING_DIRECT_TO_PLAYER,
    OTHER_INELIGIBLE
}

/**
 * Immutable configuration for deterministic raw combat damage calculations.
 *
 * Defaults reflect the approved Gate A2.2a working values:
 * - Elemental damage growth per level above level 1: `0.01` (`+1%` per level)
 * - Defense training mitigation reference rating: `80.0`
 * - Defense training mitigation exponent: `1.1`
 *
 * Ability power is always supplied per attack rather than fixed globally.
 */
data class CombatDamageConfig(
    val elementalGrowthPerLevel: Double = DEFAULT_ELEMENTAL_GROWTH_PER_LEVEL,
    val defenseTrainingReferenceRating: Double = DEFAULT_DEFENSE_TRAINING_REFERENCE_RATING,
    val defenseTrainingMitigationExponent: Double = DEFAULT_DEFENSE_TRAINING_MITIGATION_EXPONENT
) {
    init {
        require(elementalGrowthPerLevel.isFinite() && elementalGrowthPerLevel >= 0.0) {
            "elementalGrowthPerLevel must be finite and non-negative (was $elementalGrowthPerLevel)."
        }
        require(defenseTrainingReferenceRating.isFinite() && defenseTrainingReferenceRating > 0.0) {
            "defenseTrainingReferenceRating must be finite and positive (was $defenseTrainingReferenceRating)."
        }
        require(defenseTrainingMitigationExponent.isFinite() && defenseTrainingMitigationExponent >= 0.0) {
            "defenseTrainingMitigationExponent must be finite and non-negative (was $defenseTrainingMitigationExponent)."
        }
    }

    companion object {
        const val DEFAULT_ELEMENTAL_GROWTH_PER_LEVEL: Double = 0.01
        const val DEFAULT_DEFENSE_TRAINING_REFERENCE_RATING: Double = 80.0
        const val DEFAULT_DEFENSE_TRAINING_MITIGATION_EXPONENT: Double = 1.1

        const val PROVISIONAL_ORDINARY_PLAYER_ABILITY_POWER: Double = 0.32
        const val PROVISIONAL_EARTH_BOSS_ABILITY_POWER: Double = 0.057

        val DEFAULT = CombatDamageConfig()
    }
}

/**
 * Immutable deterministic breakdown of a single raw combat damage calculation.
 *
 * [finalRawDamage] is unrounded and applies no minimum positive damage floor.
 * When [isImmune] is `true` (`effectiveness == 0.0`), [finalRawDamage] is exactly `0.0`.
 */
data class CombatDamageResult(
    val attackEffective: Double,
    val defenseEffective: Double,
    val abilityPower: Double,
    val effectiveness: Double,
    val attackingElementLevel: Int,
    val direction: CombatDamageDirection,
    val elementalLevelMultiplier: Double,
    val defenseFactor: Double,
    val damageBeforeTrainingMitigation: Double,
    val trainingMitigationMultiplier: Double,
    val finalRawDamage: Double,
    val isImmune: Boolean
)

/**
 * Pure-Kotlin deterministic unrounded raw combat damage calculator for the A2.2
 * combat system.
 *
 * Does **not** replace or modify the legacy [DamageCalculator] used by the active
 * prototype.
 *
 * Unit contract:
 * - Stat inputs passed to `*Hundredths` APIs use the progression system's fixed-point
 *   hundredths (`CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT = 100L`):
 *   for example, `800L` hundredths = `8.00` effective Attack, `2430L` = `24.30` Defense.
 * - Conversion to `Double` occurs once at the calculation boundary so fractional
 *   statistics are preserved without integer truncation or overflow.
 *
 * Working formulas:
 * - `elementalLevelMultiplier = 1.0 + elementalGrowthPerLevel * (attackingElementLevel - 1)`
 * - `defenseFactor = (2.0 * A) / (A + D)` (requires `A + D > 0`)
 * - `baseRawDamage = A * P * defenseFactor * E * elementalLevelMultiplier`
 * - If `direction == INCOMING_DIRECT_TO_PLAYER`:
 *   `trainingMitigationMultiplier = (ref / (ref + earnedDefenseRank)) ^ exponent`
 *   where `earnedDefenseRank` counts ONLY completed monster-earned Defense training ranks.
 * - Otherwise `trainingMitigationMultiplier = 1.0`.
 * - `finalRawDamage = baseRawDamage * trainingMitigationMultiplier`
 *
 * Zero-value semantics:
 * - `effectiveness == 0.0` represents true immunity (`isImmune = true`, `finalRawDamage = 0.0`).
 * - `A == 0.0 && D == 0.0` is rejected as an invalid zero denominator.
 * - `A == 0.0` with `D > 0.0` produces `defenseFactor = 0.0` and `finalRawDamage = 0.0`.
 * - `D == 0.0` with `A > 0.0` produces `defenseFactor = 2.0`.
 * - `abilityPower == 0.0` produces `finalRawDamage = 0.0`.
 * - No minimum damage floor, randomness, or integer rounding is applied here.
 */
object CombatDamageCalculator {

    private val HUNDREDTHS_DIVISOR: Double =
        CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT.toDouble()

    /**
     * Computes the attacking elemental level multiplier `1 + growth * (L - 1)` for
     * learned elemental levels `1..50`.
     */
    fun elementalLevelMultiplier(
        attackingElementLevel: Int,
        config: CombatDamageConfig = CombatDamageConfig.DEFAULT
    ): Double {
        require(
            attackingElementLevel in ExperienceCurve.ELEMENT_START_LEVEL..ExperienceCurve.MAX_LEVEL
        ) {
            "attackingElementLevel must be in " +
                "${ExperienceCurve.ELEMENT_START_LEVEL}..${ExperienceCurve.MAX_LEVEL} " +
                "(was $attackingElementLevel)."
        }
        val delta = (attackingElementLevel - ExperienceCurve.ELEMENT_START_LEVEL).toDouble()
        val result = 1.0 + config.elementalGrowthPerLevel * delta
        return requireFiniteResult(result, "elementalLevelMultiplier")
    }

    /**
     * Computes the Defense training mitigation multiplier `(ref / (ref + rank)) ^ exponent`.
     *
     * [earnedDefenseRank] must represent completed monster-earned Defense ranks only
     * (never crystal charms, base Defense ratings, equipment, or partial raw points).
     */
    fun defenseTrainingMitigationMultiplier(
        earnedDefenseRank: Long,
        config: CombatDamageConfig = CombatDamageConfig.DEFAULT
    ): Double {
        require(earnedDefenseRank >= 0L) {
            "earnedDefenseRank must be non-negative (was $earnedDefenseRank)."
        }
        if (earnedDefenseRank == 0L) return 1.0
        val ref = config.defenseTrainingReferenceRating
        val denominator = ref + earnedDefenseRank.toDouble()
        require(denominator.isFinite() && denominator > 0.0) {
            "Defense mitigation denominator must be finite and positive (was $denominator)."
        }
        val ratio = ref / denominator
        val result = ratio.pow(config.defenseTrainingMitigationExponent)
        return requireFiniteResult(result, "defenseTrainingMitigationMultiplier")
    }

    /**
     * Calculates deterministic unrounded raw damage from stat values supplied in
     * progression fixed-point hundredths (`100L` hundredths = `1.00` effective stat).
     *
     * @throws IllegalArgumentException for negative stats, negative/non-finite
     *   [abilityPower] or [effectiveness], invalid [attackingElementLevel], negative
     *   [earnedDefenseTrainingRanks], or `attack == 0 && defense == 0`.
     * @throws ArithmeticException if any intermediate or final result is non-finite.
     */
    fun calculateFromHundredths(
        attackStatHundredths: Long,
        defenseStatHundredths: Long,
        abilityPower: Double,
        effectiveness: Double,
        attackingElementLevel: Int,
        direction: CombatDamageDirection = CombatDamageDirection.OUTGOING,
        earnedDefenseTrainingRanks: Long = 0L,
        config: CombatDamageConfig = CombatDamageConfig.DEFAULT
    ): CombatDamageResult {
        require(attackStatHundredths >= 0L) {
            "attackStatHundredths must be non-negative (was $attackStatHundredths)."
        }
        require(defenseStatHundredths >= 0L) {
            "defenseStatHundredths must be non-negative (was $defenseStatHundredths)."
        }
        require(abilityPower.isFinite() && abilityPower >= 0.0) {
            "abilityPower must be finite and non-negative (was $abilityPower)."
        }
        require(effectiveness.isFinite() && effectiveness >= 0.0) {
            "effectiveness must be finite and non-negative (was $effectiveness)."
        }
        require(earnedDefenseTrainingRanks >= 0L) {
            "earnedDefenseTrainingRanks must be non-negative (was $earnedDefenseTrainingRanks)."
        }

        val attack = attackStatHundredths.toDouble() / HUNDREDTHS_DIVISOR
        val defense = defenseStatHundredths.toDouble() / HUNDREDTHS_DIVISOR
        val denominator = attack + defense
        require(denominator.isFinite() && denominator > 0.0) {
            "Attack and Defense cannot both be zero (attack=$attack, defense=$defense)."
        }

        val elementMult = elementalLevelMultiplier(attackingElementLevel, config)
        val defenseFactor = requireFiniteResult((2.0 * attack) / denominator, "defenseFactor")
        val isImmune = effectiveness == 0.0

        val mitigationMult = if (direction == CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER) {
            defenseTrainingMitigationMultiplier(earnedDefenseTrainingRanks, config)
        } else {
            1.0
        }

        val damageBeforeMitigation = if (isImmune) {
            0.0
        } else {
            requireFiniteResult(
                attack * abilityPower * defenseFactor * effectiveness * elementMult,
                "damageBeforeTrainingMitigation"
            )
        }

        val finalRawDamage = if (isImmune) {
            0.0
        } else {
            requireFiniteResult(
                damageBeforeMitigation * mitigationMult,
                "finalRawDamage"
            )
        }

        return CombatDamageResult(
            attackEffective = attack,
            defenseEffective = defense,
            abilityPower = abilityPower,
            effectiveness = effectiveness,
            attackingElementLevel = attackingElementLevel,
            direction = direction,
            elementalLevelMultiplier = elementMult,
            defenseFactor = defenseFactor,
            damageBeforeTrainingMitigation = damageBeforeMitigation,
            trainingMitigationMultiplier = mitigationMult,
            finalRawDamage = finalRawDamage,
            isImmune = isImmune
        )
    }

    /**
     * Convenience wrapper for outgoing player attacks using [PermanentCharacterStats].
     *
     * Never applies player Defense training mitigation. [attackingElementLevel] is
     * supplied independently of `attackerStats.characterLevel` so a level-0 character
     * can attack with a valid level-1 Neutral element.
     */
    fun calculateOutgoingFromStats(
        attackerStats: PermanentCharacterStats,
        useCloseAttack: Boolean,
        defenderDefenseHundredths: Long,
        abilityPower: Double,
        effectiveness: Double,
        attackingElementLevel: Int,
        config: CombatDamageConfig = CombatDamageConfig.DEFAULT
    ): CombatDamageResult {
        val attackHundredths = if (useCloseAttack) {
            attackerStats.closeAttackHundredths
        } else {
            attackerStats.farAttackHundredths
        }
        return calculateFromHundredths(
            attackStatHundredths = attackHundredths,
            defenseStatHundredths = defenderDefenseHundredths,
            abilityPower = abilityPower,
            effectiveness = effectiveness,
            attackingElementLevel = attackingElementLevel,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L,
            config = config
        )
    }

    /**
     * Convenience wrapper for eligible incoming direct attacks against the player.
     *
     * Uses `defenderPlayerStats.defenseHundredths` (which may include permanent
     * crystal charm Defense bonuses) for `D`, while deriving the additional training
     * mitigation modifier strictly from `earnedDefenseRanks.defenseRanks`.
     */
    fun calculateIncomingToPlayer(
        enemyAttackHundredths: Long,
        defenderPlayerStats: PermanentCharacterStats,
        earnedDefenseRanks: CharacterTrainingRanks = CharacterTrainingRanks.NONE,
        abilityPower: Double,
        effectiveness: Double,
        attackingElementLevel: Int,
        config: CombatDamageConfig = CombatDamageConfig.DEFAULT
    ): CombatDamageResult = calculateFromHundredths(
        attackStatHundredths = enemyAttackHundredths,
        defenseStatHundredths = defenderPlayerStats.defenseHundredths,
        abilityPower = abilityPower,
        effectiveness = effectiveness,
        attackingElementLevel = attackingElementLevel,
        direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
        earnedDefenseTrainingRanks = earnedDefenseRanks.defenseRanks,
        config = config
    )

    private fun requireFiniteResult(value: Double, label: String): Double {
        if (!value.isFinite()) {
            throw ArithmeticException("$label produced a non-finite result: $value")
        }
        return value
    }
}
