package com.example.game.progression

/**
 * Immutable configuration for permanent character statistic calculations.
 *
 * Base ratings are pre-multiplier ratings, not effective starting combat values.
 * Growth uses exact integer percentages where `growthPercent = base + perLevel * level`,
 * representing `0.10 + 0.04 * characterLevel`.
 *
 * Training-policy context (enforced separately by [CharacterTrainingPolicy], not this
 * calculator): this calculator accepts any validated non-negative training ranks.
 */
data class CharacterStatsConfig(
    val maxHpBaseRating: Long = DEFAULT_MAX_HP_BASE_RATING,
    val defenseBaseRating: Long = DEFAULT_DEFENSE_BASE_RATING,
    val closeAttackBaseRating: Long = DEFAULT_CLOSE_ATTACK_BASE_RATING,
    val farAttackBaseRating: Long = DEFAULT_FAR_ATTACK_BASE_RATING,
    val baseGrowthPercent: Long = DEFAULT_BASE_GROWTH_PERCENT,
    val growthPercentPerLevel: Long = DEFAULT_GROWTH_PERCENT_PER_LEVEL
) {
    init {
        require(maxHpBaseRating >= 0L) { "maxHpBaseRating must be non-negative (was $maxHpBaseRating)." }
        require(defenseBaseRating >= 0L) { "defenseBaseRating must be non-negative (was $defenseBaseRating)." }
        require(closeAttackBaseRating >= 0L) {
            "closeAttackBaseRating must be non-negative (was $closeAttackBaseRating)."
        }
        require(farAttackBaseRating >= 0L) {
            "farAttackBaseRating must be non-negative (was $farAttackBaseRating)."
        }
        require(baseGrowthPercent >= 0L) { "baseGrowthPercent must be non-negative (was $baseGrowthPercent)." }
        require(growthPercentPerLevel >= 0L) {
            "growthPercentPerLevel must be non-negative (was $growthPercentPerLevel)."
        }
    }

    companion object {
        const val DEFAULT_MAX_HP_BASE_RATING: Long = 100L
        const val DEFAULT_DEFENSE_BASE_RATING: Long = 80L
        const val DEFAULT_CLOSE_ATTACK_BASE_RATING: Long = 80L
        const val DEFAULT_FAR_ATTACK_BASE_RATING: Long = 80L
        const val DEFAULT_BASE_GROWTH_PERCENT: Long = 10L
        const val DEFAULT_GROWTH_PERCENT_PER_LEVEL: Long = 4L

        val DEFAULT = CharacterStatsConfig()
    }
}

/**
 * Immutable bundle of independent, non-negative training ranks supplied to
 * [CharacterStatsCalculator].
 *
 * This type validates non-negativity only. Training-point acquisition, spending,
 * redistribution, and budget caps belong to [CharacterTraining] and
 * [CharacterTrainingPolicy].
 */
data class CharacterTrainingRanks(
    val maxHpRanks: Long = 0L,
    val defenseRanks: Long = 0L,
    val closeAttackRanks: Long = 0L,
    val farAttackRanks: Long = 0L
) {
    init {
        require(maxHpRanks >= 0L) { "maxHpRanks must be non-negative (was $maxHpRanks)." }
        require(defenseRanks >= 0L) { "defenseRanks must be non-negative (was $defenseRanks)." }
        require(closeAttackRanks >= 0L) { "closeAttackRanks must be non-negative (was $closeAttackRanks)." }
        require(farAttackRanks >= 0L) { "farAttackRanks must be non-negative (was $farAttackRanks)." }
    }

    companion object {
        val NONE = CharacterTrainingRanks()
    }
}

/**
 * Immutable bundle of independent, non-negative permanent crystal charm bonus
 * rating points supplied to [CharacterStatsCalculator].
 *
 * Values represent permanent bonus rating points added alongside base ratings and
 * monster-earned training ranks before level multiplication. They are never raw
 * training points, never convert into training ranks, and are never restricted by
 * [CharacterTrainingPolicy] budgets.
 *
 * Regional identifiers, charm definitions, victory ordering, and collection state
 * belong to the future charm system.
 */
data class CharacterCharmBonuses(
    val maxHpBonus: Long = 0L,
    val defenseBonus: Long = 0L,
    val closeAttackBonus: Long = 0L,
    val farAttackBonus: Long = 0L
) {
    init {
        require(maxHpBonus >= 0L) { "maxHpBonus must be non-negative (was $maxHpBonus)." }
        require(defenseBonus >= 0L) { "defenseBonus must be non-negative (was $defenseBonus)." }
        require(closeAttackBonus >= 0L) {
            "closeAttackBonus must be non-negative (was $closeAttackBonus)."
        }
        require(farAttackBonus >= 0L) { "farAttackBonus must be non-negative (was $farAttackBonus)." }
    }

    companion object {
        val NONE = CharacterCharmBonuses()
    }
}

/**
 * Immutable permanent effective character statistics computed from character level,
 * monster-earned training ranks, and permanent crystal charm bonuses.
 *
 * All authoritative values are stored in fixed-point integer hundredths where
 * [CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT] (`100`) units = `1.00` effective
 * stat point. This precision is independent of XP precision (`1000` units per whole XP).
 *
 * Maximum HP retains its exact unrounded hundredths in [maxHpHundredths].
 * [maxHpWhole] rounds the final effective maximum HP once to the nearest whole number
 * (exact `.5` rounds upward) with a minimum value of `1`. Future encounter-specific
 * HP multipliers must operate on exact unrounded values before final rounding.
 * Defense and attack statistics are never truncated to whole numbers.
 */
data class PermanentCharacterStats(
    val characterLevel: Int,
    val growthPercent: Long,
    val maxHpHundredths: Long,
    val defenseHundredths: Long,
    val closeAttackHundredths: Long,
    val farAttackHundredths: Long
) {
    /**
     * Authoritative resolved whole Maximum HP rounded once nearest-whole half-up
     * with a minimum value of [CharacterStatsCalculator.MIN_MAX_HP_WHOLE] (`1`).
     */
    val maxHpWhole: Long
        get() = CharacterStatsCalculator.roundMaxHpHundredths(maxHpHundredths)

    /**
     * Compatibility delegate forwarding to [maxHpWhole].
     */
    val provisionalMaxHpWhole: Long
        get() = maxHpWhole

    val maxHpDecimal: Double
        get() = maxHpHundredths.toDouble() / CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT.toDouble()

    val defenseDecimal: Double
        get() = defenseHundredths.toDouble() / CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT.toDouble()

    val closeAttackDecimal: Double
        get() = closeAttackHundredths.toDouble() / CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT.toDouble()

    val farAttackDecimal: Double
        get() = farAttackHundredths.toDouble() / CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT.toDouble()

    val maxHpFormatted: String
        get() = CharacterStatsCalculator.formatHundredths(maxHpHundredths)

    val defenseFormatted: String
        get() = CharacterStatsCalculator.formatHundredths(defenseHundredths)

    val closeAttackFormatted: String
        get() = CharacterStatsCalculator.formatHundredths(closeAttackHundredths)

    val farAttackFormatted: String
        get() = CharacterStatsCalculator.formatHundredths(farAttackHundredths)
}

/**
 * Pure-Kotlin calculator for permanent effective character statistics.
 *
 * Formula (exact integer hundredths):
 * - `growthPercent = 10 + 4 * characterLevel` (equivalent to `0.10 + 0.04 * characterLevel`)
 * - `effectiveStatHundredths = (baseRating + earnedTrainingRank + charmBonus) * growthPercent`
 *
 * Responsibility boundary:
 * - Reuses valid character level bounds from [ExperienceCurve.MIN_LEVEL]..[ExperienceCurve.MAX_LEVEL].
 * - Keeps training ranks and charm bonuses as separate independent inputs.
 * - Uses checked [Long] arithmetic (`Math.addExact` / `Math.multiplyExact`), throwing
 *   [ArithmeticException] rather than silently overflowing on extreme inputs.
 * - Future encounter-specific boss HP multipliers must operate on exact unrounded
 *   hundredths before calling [roundMaxHpHundredths].
 * - Excludes current HP, healing, temporary HP/buffs, equipment, charm collection state,
 *   regional victory tracking, affinity, damage formulas/randomization, training-point
 *   budgets, XP grants, and persistence.
 */
object CharacterStatsCalculator {

    /**
     * Fixed-point precision for permanent statistics (`100` units = `1.00` stat point).
     * Intentionally separate from XP precision (`1000` units = `1` whole XP).
     */
    const val STAT_HUNDREDTHS_PER_POINT: Long = 100L

    /**
     * Minimum resolved whole Maximum HP after final rounding.
     */
    const val MIN_MAX_HP_WHOLE: Long = 1L

    private const val HALF_POINT_HUNDREDTHS: Long = STAT_HUNDREDTHS_PER_POINT / 2L

    /**
     * Computes the exact integer growth multiplier percentage for [characterLevel].
     *
     * @throws IllegalArgumentException if [characterLevel] is outside `0..50`.
     * @throws ArithmeticException on checked [Long] overflow with extreme custom configs.
     */
    fun growthPercentForLevel(
        characterLevel: Int,
        config: CharacterStatsConfig = CharacterStatsConfig.DEFAULT
    ): Long {
        require(characterLevel in ExperienceCurve.MIN_LEVEL..ExperienceCurve.MAX_LEVEL) {
            "characterLevel must be in ${ExperienceCurve.MIN_LEVEL}..${ExperienceCurve.MAX_LEVEL} (was $characterLevel)."
        }
        val levelTerm = Math.multiplyExact(config.growthPercentPerLevel, characterLevel.toLong())
        return Math.addExact(config.baseGrowthPercent, levelTerm)
    }

    /**
     * Computes permanent effective character statistics for [characterLevel],
     * [trainingRanks], and independent [charmBonuses].
     *
     * Training ranks and charm bonuses are added to each base rating before multiplying
     * by `growthPercent`, so no input is rounded prematurely. [charmBonuses] is placed
     * last to preserve existing positional 1-, 2-, and 3-argument call compatibility.
     *
     * @throws IllegalArgumentException if [characterLevel] is outside `0..50`.
     * @throws ArithmeticException if a computed value exceeds [Long.MAX_VALUE].
     */
    fun calculate(
        characterLevel: Int,
        trainingRanks: CharacterTrainingRanks = CharacterTrainingRanks.NONE,
        config: CharacterStatsConfig = CharacterStatsConfig.DEFAULT,
        charmBonuses: CharacterCharmBonuses = CharacterCharmBonuses.NONE
    ): PermanentCharacterStats {
        val growthPercent = growthPercentForLevel(characterLevel, config)
        return PermanentCharacterStats(
            characterLevel = characterLevel,
            growthPercent = growthPercent,
            maxHpHundredths = computeStatHundredths(
                config.maxHpBaseRating,
                trainingRanks.maxHpRanks,
                charmBonuses.maxHpBonus,
                growthPercent
            ),
            defenseHundredths = computeStatHundredths(
                config.defenseBaseRating,
                trainingRanks.defenseRanks,
                charmBonuses.defenseBonus,
                growthPercent
            ),
            closeAttackHundredths = computeStatHundredths(
                config.closeAttackBaseRating,
                trainingRanks.closeAttackRanks,
                charmBonuses.closeAttackBonus,
                growthPercent
            ),
            farAttackHundredths = computeStatHundredths(
                config.farAttackBaseRating,
                trainingRanks.farAttackRanks,
                charmBonuses.farAttackBonus,
                growthPercent
            )
        )
    }

    /**
     * Authoritative final Maximum HP rounding: nearest whole number with exact `.5`
     * rounding upward and a minimum resolved value of [MIN_MAX_HP_WHOLE] (`1`).
     *
     * Encounter-specific HP multipliers must be applied to exact unrounded hundredths
     * before calling this function.
     */
    fun roundMaxHpHundredths(hundredths: Long): Long {
        require(hundredths >= 0L) { "hundredths must be non-negative (was $hundredths)." }
        val whole = hundredths / STAT_HUNDREDTHS_PER_POINT
        val remainder = hundredths % STAT_HUNDREDTHS_PER_POINT
        val rounded = if (remainder >= HALF_POINT_HUNDREDTHS) whole + 1L else whole
        return rounded.coerceAtLeast(MIN_MAX_HP_WHOLE)
    }

    /**
     * Compatibility delegate forwarding to [roundMaxHpHundredths].
     */
    fun roundMaxHpHundredthsProvisional(hundredths: Long): Long =
        roundMaxHpHundredths(hundredths)

    /**
     * Locale-independent exact two-decimal display formatter for fixed-point hundredths.
     */
    fun formatHundredths(hundredths: Long): String {
        require(hundredths >= 0L) { "hundredths must be non-negative (was $hundredths)." }
        val whole = hundredths / STAT_HUNDREDTHS_PER_POINT
        val fraction = hundredths % STAT_HUNDREDTHS_PER_POINT
        val paddedFraction = fraction.toString().padStart(2, '0')
        return "$whole.$paddedFraction"
    }

    private fun computeStatHundredths(
        baseRating: Long,
        trainingRank: Long,
        charmBonus: Long,
        growthPercent: Long
    ): Long {
        val withTraining = Math.addExact(baseRating, trainingRank)
        val combinedRating = Math.addExact(withTraining, charmBonus)
        return Math.multiplyExact(combinedRating, growthPercent)
    }
}
