package com.example.game.progression

import java.util.Collections

/**
 * Authoritative shared experience curve for character and elemental progression tracks.
 *
 * All stored XP values use integer XP units defined by
 * [ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP] (`1000` units = `1` whole XP).
 *
 * Approved formulas:
 * - Cumulative threshold in whole XP: `T(L) = 50 * L * (L + 1)`
 * - Cumulative threshold in units: `T(L) * 1000`
 * - Interval required from level `L` to `L + 1`: `100 * (L + 1)` whole XP
 * - Valid levels: `0..50` inclusive
 * - Maximum stored cumulative XP: `127,500` whole XP (`127,500,000` XP units)
 *
 * Level lookup uses exact integer comparisons against a precomputed table of all 51
 * thresholds (no floating-point square roots).
 */
object ExperienceCurve {

    const val MIN_LEVEL: Int = 0
    const val MAX_LEVEL: Int = 50

    const val CHARACTER_START_LEVEL: Int = 0
    const val ELEMENT_START_LEVEL: Int = 1
    const val ELEMENT_MASTERY_LEVEL: Int = 40

    private const val CURVE_COEFFICIENT_WHOLE_XP: Long = 50L
    private const val INTERVAL_STEP_WHOLE_XP: Long = 100L

    private val THRESHOLD_UNITS_BY_LEVEL: LongArray = LongArray(MAX_LEVEL + 1) { level ->
        val wholeXp = CURVE_COEFFICIENT_WHOLE_XP * level.toLong() * (level.toLong() + 1L)
        wholeXp * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
    }

    val MAX_XP_UNITS: Long = THRESHOLD_UNITS_BY_LEVEL[MAX_LEVEL]

    /**
     * Returns the cumulative whole XP threshold `T(level)` for [level] in `0..50`.
     */
    fun thresholdWholeXp(level: Int): Long {
        requireValidLevel(level)
        return CURVE_COEFFICIENT_WHOLE_XP * level.toLong() * (level.toLong() + 1L)
    }

    /**
     * Returns the cumulative XP threshold in integer units for [level] in `0..50`.
     */
    fun thresholdUnits(level: Int): Long {
        requireValidLevel(level)
        return THRESHOLD_UNITS_BY_LEVEL[level]
    }

    /**
     * Returns the XP units required to advance from [level] to `level + 1`.
     * Returns `0L` when [level] is already [MAX_LEVEL].
     */
    fun xpRequiredForNextLevelUnits(level: Int): Long {
        requireValidLevel(level)
        if (level >= MAX_LEVEL) return 0L
        val wholeXp = INTERVAL_STEP_WHOLE_XP * (level.toLong() + 1L)
        return wholeXp * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
    }

    /**
     * Determines the authoritative level for [totalXpUnits] as the largest valid level
     * whose cumulative threshold is less than or equal to [totalXpUnits].
     *
     * @throws IllegalArgumentException if [totalXpUnits] is negative.
     */
    fun levelForXpUnits(totalXpUnits: Long): Int {
        require(totalXpUnits >= 0L) {
            "totalXpUnits must be non-negative (was $totalXpUnits)."
        }
        for (level in MAX_LEVEL downTo MIN_LEVEL) {
            if (totalXpUnits >= THRESHOLD_UNITS_BY_LEVEL[level]) {
                return level
            }
        }
        return MIN_LEVEL
    }

    private fun requireValidLevel(level: Int) {
        require(level in MIN_LEVEL..MAX_LEVEL) {
            "level must be in $MIN_LEVEL..$MAX_LEVEL (was $level)."
        }
    }
}

/**
 * Pure mastery and ascension helpers for elemental progression levels.
 *
 * Kept separate from [ProgressionTrack] so elemental mastery semantics are never
 * mistakenly applied to character progression.
 */
object ElementalMastery {

    const val MASTERY_LEVEL: Int = ExperienceCurve.ELEMENT_MASTERY_LEVEL

    /**
     * Returns `true` when an elemental track has reached mastery (`level >= 40`).
     */
    fun isMastered(elementLevel: Int): Boolean = elementLevel >= MASTERY_LEVEL

    /**
     * Returns elemental ascension rank `max(0, elementLevel - 40)`.
     */
    fun ascensionRank(elementLevel: Int): Int = (elementLevel - MASTERY_LEVEL).coerceAtLeast(0)
}

/**
 * Immutable result of applying a non-negative XP reward to a [ProgressionTrack].
 *
 * [crossedLevels] is an unmodifiable list ordered ascending from `previousLevel + 1`
 * through [newLevel].
 */
class ProgressionGrantResult internal constructor(
    val updatedTrack: ProgressionTrack,
    val previousLevel: Int,
    val newLevel: Int,
    crossedLevels: List<Int>,
    val acceptedXpUnits: Long,
    val discardedXpUnits: Long
) {
    private val safeCrossedLevels: List<Int> =
        if (crossedLevels.isEmpty()) {
            emptyList()
        } else {
            Collections.unmodifiableList(crossedLevels.toList())
        }

    val levelsGained: Int
        get() = newLevel - previousLevel

    val crossedLevels: List<Int>
        get() = safeCrossedLevels

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProgressionGrantResult) return false
        return updatedTrack == other.updatedTrack &&
            previousLevel == other.previousLevel &&
            newLevel == other.newLevel &&
            safeCrossedLevels == other.safeCrossedLevels &&
            acceptedXpUnits == other.acceptedXpUnits &&
            discardedXpUnits == other.discardedXpUnits
    }

    override fun hashCode(): Int {
        var result = updatedTrack.hashCode()
        result = 31 * result + previousLevel
        result = 31 * result + newLevel
        result = 31 * result + safeCrossedLevels.hashCode()
        result = 31 * result + acceptedXpUnits.hashCode()
        result = 31 * result + discardedXpUnits.hashCode()
        return result
    }

    override fun toString(): String =
        "ProgressionGrantResult(" +
            "previousLevel=$previousLevel, newLevel=$newLevel, " +
            "crossedLevels=$safeCrossedLevels, acceptedXpUnits=$acceptedXpUnits, " +
            "discardedXpUnits=$discardedXpUnits, updatedTrack=$updatedTrack)"
}

/**
 * Immutable, independent progression track storing only cumulative XP units.
 *
 * Level, progress, and remaining XP are always derived from [totalXpUnits] via
 * [ExperienceCurve] so XP and level can never become inconsistent.
 *
 * Cap handling:
 * - Rewards beyond [ExperienceCurve.MAX_XP_UNITS] (`127,500,000` units / level 50)
 *   are discarded on this track only (reported via [ProgressionGrantResult.discardedXpUnits]).
 * - [restore] clamps saved values above [ExperienceCurve.MAX_XP_UNITS] to the cap
 *   so restored tracks remain within valid bounds without granting starting XP again.
 * - Negative grants and negative restored values are rejected with [IllegalArgumentException].
 */
class ProgressionTrack private constructor(
    val totalXpUnits: Long
) {
    val level: Int
        get() = ExperienceCurve.levelForXpUnits(totalXpUnits)

    val isMaxLevel: Boolean
        get() = level >= ExperienceCurve.MAX_LEVEL

    val currentLevelThresholdUnits: Long
        get() = ExperienceCurve.thresholdUnits(level)

    val xpIntoCurrentLevelUnits: Long
        get() = if (isMaxLevel) 0L else totalXpUnits - currentLevelThresholdUnits

    val xpRequiredForNextLevelUnits: Long
        get() = ExperienceCurve.xpRequiredForNextLevelUnits(level)

    val xpRemainingToNextLevelUnits: Long
        get() = if (isMaxLevel) 0L else xpRequiredForNextLevelUnits - xpIntoCurrentLevelUnits

    /**
     * Presentation-only progress ratio in `0.0..1.0` within the current level interval.
     * At [ExperienceCurve.MAX_LEVEL], returns `1.0` without dividing by zero while
     * [xpIntoCurrentLevelUnits] and [xpRemainingToNextLevelUnits] remain `0L`.
     */
    val progressRatio: Double
        get() {
            if (isMaxLevel) return 1.0
            val required = xpRequiredForNextLevelUnits
            if (required <= 0L) return 1.0
            return xpIntoCurrentLevelUnits.toDouble() / required.toDouble()
        }

    /**
     * Returns an immutable [ProgressionGrantResult] reflecting the addition of
     * [amountUnits] XP units to this track without mutating `this`.
     *
     * Available capacity is computed prior to addition to prevent [Long] overflow,
     * including when [amountUnits] is [Long.MAX_VALUE].
     *
     * @throws IllegalArgumentException if [amountUnits] is negative.
     */
    fun grantXp(amountUnits: Long): ProgressionGrantResult {
        require(amountUnits >= 0L) {
            "amountUnits must be non-negative (was $amountUnits)."
        }

        val previousLevel = level
        val remainingCapacity = (ExperienceCurve.MAX_XP_UNITS - totalXpUnits).coerceAtLeast(0L)
        val acceptedUnits = minOf(amountUnits, remainingCapacity)
        val discardedUnits = amountUnits - acceptedUnits

        val updatedTrack = if (acceptedUnits == 0L) {
            this
        } else {
            ProgressionTrack(totalXpUnits + acceptedUnits)
        }

        val newLevel = updatedTrack.level
        val crossedLevels = if (newLevel > previousLevel) {
            (previousLevel + 1..newLevel).toList()
        } else {
            emptyList()
        }

        return ProgressionGrantResult(
            updatedTrack = updatedTrack,
            previousLevel = previousLevel,
            newLevel = newLevel,
            crossedLevels = crossedLevels,
            acceptedXpUnits = acceptedUnits,
            discardedXpUnits = discardedUnits
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProgressionTrack) return false
        return totalXpUnits == other.totalXpUnits
    }

    override fun hashCode(): Int = totalXpUnits.hashCode()

    override fun toString(): String =
        "ProgressionTrack(totalXpUnits=$totalXpUnits, level=$level)"

    companion object {
        private val NEW_CHARACTER = ProgressionTrack(
            ExperienceCurve.thresholdUnits(ExperienceCurve.CHARACTER_START_LEVEL)
        )

        private val NEW_UNLOCKED_ELEMENT = ProgressionTrack(
            ExperienceCurve.thresholdUnits(ExperienceCurve.ELEMENT_START_LEVEL)
        )

        /**
         * Initializes a new character track at level 0 with `0` XP units.
         */
        fun newCharacter(): ProgressionTrack = NEW_CHARACTER

        /**
         * Initializes a newly unlocked elemental track at level 1 with `100,000` XP units
         * (`100` whole XP) and zero progress toward level 2.
         */
        fun newUnlockedElement(): ProgressionTrack = NEW_UNLOCKED_ELEMENT

        /**
         * Restores a track directly from persisted cumulative XP units without
         * re-applying character or element starting XP.
         *
         * Negative values are rejected. Values above [ExperienceCurve.MAX_XP_UNITS]
         * are clamped to [ExperienceCurve.MAX_XP_UNITS] (level 50).
         */
        fun restore(storedTotalXpUnits: Long): ProgressionTrack {
            require(storedTotalXpUnits >= 0L) {
                "storedTotalXpUnits must be non-negative (was $storedTotalXpUnits)."
            }
            return ProgressionTrack(storedTotalXpUnits.coerceAtMost(ExperienceCurve.MAX_XP_UNITS))
        }
    }
}
