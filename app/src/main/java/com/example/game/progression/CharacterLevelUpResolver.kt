package com.example.game.progression

/**
 * Immutable baseline of permanent character statistics recorded at the preceding
 * character level-up.
 *
 * Wraps [PermanentCharacterStats] directly so exact hundredths, resolved whole
 * maximum HP ([maxHpWhole]), and character level stay consistent with
 * [CharacterStatsCalculator] without duplicating stat formulas or hardcoding
 * starting values.
 *
 * Training-only and charm-only changes must not replace this snapshot; it advances
 * only when actual character level advancement is resolved by [CharacterLevelUpResolver].
 */
data class CharacterLevelUpSnapshot(
    val stats: PermanentCharacterStats
) {
    init {
        require(stats.characterLevel in ExperienceCurve.MIN_LEVEL..ExperienceCurve.MAX_LEVEL) {
            "characterLevel must be in ${ExperienceCurve.MIN_LEVEL}..${ExperienceCurve.MAX_LEVEL} (was ${stats.characterLevel})."
        }
        require(stats.maxHpHundredths >= 0L) {
            "maxHpHundredths must be non-negative (was ${stats.maxHpHundredths})."
        }
        require(stats.defenseHundredths >= 0L) {
            "defenseHundredths must be non-negative (was ${stats.defenseHundredths})."
        }
        require(stats.closeAttackHundredths >= 0L) {
            "closeAttackHundredths must be non-negative (was ${stats.closeAttackHundredths})."
        }
        require(stats.farAttackHundredths >= 0L) {
            "farAttackHundredths must be non-negative (was ${stats.farAttackHundredths})."
        }
    }

    val characterLevel: Int
        get() = stats.characterLevel

    val maxHpWhole: Long
        get() = stats.maxHpWhole

    val maxHpHundredths: Long
        get() = stats.maxHpHundredths

    val defenseHundredths: Long
        get() = stats.defenseHundredths

    val closeAttackHundredths: Long
        get() = stats.closeAttackHundredths

    val farAttackHundredths: Long
        get() = stats.farAttackHundredths

    companion object {
        /**
         * Captures a level-up snapshot from already calculated permanent statistics.
         */
        fun fromStats(stats: PermanentCharacterStats): CharacterLevelUpSnapshot =
            CharacterLevelUpSnapshot(stats)
    }
}

/**
 * Immutable permanent stat gain summary intended for future nonblocking level-up
 * notifications.
 *
 * Healing values are intentionally excluded from this player-facing summary.
 * Fractional Defense and Attack gains remain exact in hundredths.
 */
data class PermanentStatGainSummary(
    val previousLevel: Int,
    val newLevel: Int,
    val levelsGained: Int,
    val maxHpWholeGain: Long,
    val defenseGainHundredths: Long,
    val closeAttackGainHundredths: Long,
    val farAttackGainHundredths: Long
)

/**
 * Immutable result of resolving potential character level advancement against the
 * preceding [CharacterLevelUpSnapshot].
 */
data class CharacterLevelUpResolution(
    val updatedCurrentHp: Long,
    val requestedHealing: Long,
    val actualHealingApplied: Long,
    val updatedSnapshot: CharacterLevelUpSnapshot,
    val levelsGained: Int,
    val statGainSummary: PermanentStatGainSummary?
) {
    val didAdvanceLevel: Boolean
        get() = levelsGained > 0
}

/**
 * Deterministic, side-effect-free resolver for character level-up healing and
 * combined permanent stat gain summaries.
 *
 * Approved healing rules on actual character level advancement:
 * - `permanentHpGain = finalStats.maxHpWhole - previousSnapshot.maxHpWhole`
 *   (uses individually resolved whole HP values, never rounding a difference).
 * - `requestedHealing = 2 * max(0, permanentHpGain)`.
 * - Defeated characters (`currentHp == 0`) never revive (`updatedCurrentHp = 0`,
 *   `actualHealingApplied = 0`), while the snapshot still advances.
 * - Living characters heal up to `min(currentHp + requestedHealing, finalStats.maxHpWhole)`.
 * - Crossing multiple character levels in one resolution calculates healing, HP cap,
 *   snapshot advancement, and the summary once.
 *
 * Inconsistent-input policy:
 * - Rejects negative `currentHp`, negative stat values, levels outside `0..50`,
 *   and backward level transitions with [IllegalArgumentException].
 * - Uses checked [Long] arithmetic (`Math.addExact`, `Math.subtractExact`,
 *   `Math.multiplyExact`), throwing [ArithmeticException] instead of overflowing.
 * - When no level advancement occurs, `currentHp` and `previousSnapshot` are
 *   preserved untouched (no healing, no summary).
 * - If a living character somehow enters a level-up above `finalStats.maxHpWhole`,
 *   `updatedCurrentHp` is capped at `finalStats.maxHpWhole` and `actualHealingApplied`
 *   is reported as `0L` (never negative).
 *
 * Excludes equipment, temporary buffs/debuffs, elemental progression, crystal
 * collection full healing, notifications, UI, and persistence.
 */
object CharacterLevelUpResolver {

    const val HEALING_PER_HP_GAIN_MULTIPLIER: Long = 2L

    /**
     * Resolves level-up healing, updated baseline snapshot, and optional combined
     * stat gain summary without mutating any input or recalculating stat formulas.
     *
     * @throws IllegalArgumentException for negative HP, invalid levels, negative
     *   stats, or backward level transitions.
     * @throws ArithmeticException if intermediate healing or difference math overflows [Long].
     */
    fun resolve(
        previousSnapshot: CharacterLevelUpSnapshot,
        finalPermanentStats: PermanentCharacterStats,
        currentHp: Long
    ): CharacterLevelUpResolution {
        require(currentHp >= 0L) {
            "currentHp must be non-negative (was $currentHp)."
        }
        val finalSnapshot = CharacterLevelUpSnapshot.fromStats(finalPermanentStats)

        val previousLevel = previousSnapshot.characterLevel
        val finalLevel = finalSnapshot.characterLevel
        require(finalLevel >= previousLevel) {
            "Backward character level transition is invalid: $previousLevel -> $finalLevel."
        }

        if (finalLevel == previousLevel) {
            return CharacterLevelUpResolution(
                updatedCurrentHp = currentHp,
                requestedHealing = 0L,
                actualHealingApplied = 0L,
                updatedSnapshot = previousSnapshot,
                levelsGained = 0,
                statGainSummary = null
            )
        }

        val levelsGained = finalLevel - previousLevel
        val permanentHpGain = Math.subtractExact(
            finalSnapshot.maxHpWhole,
            previousSnapshot.maxHpWhole
        )
        val requestedHealing = Math.multiplyExact(
            permanentHpGain.coerceAtLeast(0L),
            HEALING_PER_HP_GAIN_MULTIPLIER
        )

        val updatedCurrentHp: Long
        val actualHealingApplied: Long
        if (currentHp == 0L) {
            updatedCurrentHp = 0L
            actualHealingApplied = 0L
        } else {
            val uncappedHp = Math.addExact(currentHp, requestedHealing)
            updatedCurrentHp = minOf(uncappedHp, finalSnapshot.maxHpWhole)
            actualHealingApplied = (updatedCurrentHp - currentHp).coerceAtLeast(0L)
        }

        val summary = PermanentStatGainSummary(
            previousLevel = previousLevel,
            newLevel = finalLevel,
            levelsGained = levelsGained,
            maxHpWholeGain = permanentHpGain,
            defenseGainHundredths = Math.subtractExact(
                finalSnapshot.defenseHundredths,
                previousSnapshot.defenseHundredths
            ),
            closeAttackGainHundredths = Math.subtractExact(
                finalSnapshot.closeAttackHundredths,
                previousSnapshot.closeAttackHundredths
            ),
            farAttackGainHundredths = Math.subtractExact(
                finalSnapshot.farAttackHundredths,
                previousSnapshot.farAttackHundredths
            )
        )

        return CharacterLevelUpResolution(
            updatedCurrentHp = updatedCurrentHp,
            requestedHealing = requestedHealing,
            actualHealingApplied = actualHealingApplied,
            updatedSnapshot = finalSnapshot,
            levelsGained = levelsGained,
            statGainSummary = summary
        )
    }
}
