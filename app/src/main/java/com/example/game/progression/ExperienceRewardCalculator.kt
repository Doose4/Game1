package com.example.game.progression

import com.example.game.ElementType
import java.math.BigInteger
import java.util.Collections
import java.util.EnumMap

/**
 * Learning-rate classification for elemental XP rewards.
 *
 * Kept intentionally independent from combat damage effectiveness so future
 * elemental matchups and XP tuning can evolve separately.
 */
enum class LearningRelationship(
    val numerator: Long,
    val denominator: Long
) {
    SAME_ELEMENT(2L, 1L),
    ADVANTAGEOUS(2L, 1L),
    ORDINARY(1L, 1L),
    RESISTED(1L, 2L)
}

/**
 * Immutable experience reward output for one caller-confirmed eligible enemy defeat.
 *
 * All values are expressed in integer XP units where
 * [ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP] (`1000`) units = `1` whole XP.
 */
class ExperienceRewardResult internal constructor(
    val characterXpUnits: Long,
    elementalXpUnits: Map<ElementType, Long>
) {
    private val safeElementalXpUnits: Map<ElementType, Long> =
        Collections.unmodifiableMap(
            EnumMap<ElementType, Long>(ElementType::class.java).apply {
                putAll(elementalXpUnits)
            }
        )

    /**
     * Unmodifiable view of elemental XP units awarded per contributing [ElementType].
     * Elements with zero damage contribution are omitted.
     */
    val rewardsByElement: Map<ElementType, Long>
        get() = safeElementalXpUnits

    /**
     * Returns the awarded XP units for [element], or `0L` if it did not contribute.
     */
    fun elementXpUnitsOf(element: ElementType): Long = safeElementalXpUnits[element] ?: 0L

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExperienceRewardResult) return false
        return characterXpUnits == other.characterXpUnits &&
            safeElementalXpUnits == other.safeElementalXpUnits
    }

    override fun hashCode(): Int {
        var result = characterXpUnits.hashCode()
        result = 31 * result + safeElementalXpUnits.hashCode()
        return result
    }

    override fun toString(): String =
        "ExperienceRewardResult(characterXpUnits=$characterXpUnits, rewardsByElement=$safeElementalXpUnits)"
}

/**
 * Pure-Kotlin deterministic calculator for character XP and independent elemental XP
 * from an [EnemyDamageLedger].
 *
 * Responsibility boundary:
 * - Assumes the caller has already verified that the defeat is eligible for rewards.
 *   Unowned environmental defeat policy belongs to the caller, not this calculator.
 * - Does not mutate the supplied ledger, track enemy deaths, enforce level caps,
 *   redirect capped XP, compute levels/stats/affinity, or touch saves.
 * - Uses exact [BigInteger] intermediate arithmetic and rounds each elemental result
 *   once using half-up integer rounding. If a final reward exceeds [Long.MAX_VALUE],
 *   an [ArithmeticException] is thrown rather than silently overflowing.
 */
object ExperienceRewardCalculator {

    const val XP_UNITS_PER_WHOLE_XP: Long = 1_000L

    private val BIG_UNITS_PER_XP: BigInteger = BigInteger.valueOf(XP_UNITS_PER_WHOLE_XP)
    private val BIG_MAX_LONG: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)

    /**
     * Resolves learning relationship precedence without calling damage-effectiveness math:
     * 1. [isSameElement] takes priority over resistance and never stacks with advantage (`2/1`).
     * 2. [isAdvantageous] grants `2/1`.
     * 3. [isResisted] grants `1/2`.
     * 4. Otherwise [LearningRelationship.ORDINARY] (`1/1`).
     */
    fun resolveLearningRelationship(
        isSameElement: Boolean,
        isAdvantageous: Boolean = false,
        isResisted: Boolean = false
    ): LearningRelationship = when {
        isSameElement -> LearningRelationship.SAME_ELEMENT
        isAdvantageous -> LearningRelationship.ADVANTAGEOUS
        isResisted -> LearningRelationship.RESISTED
        else -> LearningRelationship.ORDINARY
    }

    /**
     * Computes deterministic character and elemental XP reward units for one eligible defeat.
     *
     * Formulas:
     * - `R = baseXp * max(1, enemyLevel)`
     * - `characterXpUnits = R * 1000`
     * - For each contributing element with `h = damageLedger.contributionOf(element) > 0`:
     *   `elementXpUnits = roundHalfUp((R * 1000 * h * rel.numerator) / (H * rel.denominator))`
     *   where `H = damageLedger.totalActualDamage`.
     *
     * When `H == 0`, no elemental XP is awarded and division by zero is avoided.
     *
     * @throws IllegalArgumentException if [baseXp] is negative.
     * @throws ArithmeticException if a final reward exceeds [Long.MAX_VALUE].
     */
    fun calculate(
        baseXp: Long,
        enemyLevel: Int,
        damageLedger: EnemyDamageLedger,
        learningRelationshipFor: (ElementType) -> LearningRelationship
    ): ExperienceRewardResult {
        require(baseXp >= 0L) { "baseXp must be non-negative (was $baseXp)." }

        val effectiveLevel = enemyLevel.coerceAtLeast(1).toLong()
        val characterXpUnitsBig = BigInteger.valueOf(baseXp)
            .multiply(BigInteger.valueOf(effectiveLevel))
            .multiply(BIG_UNITS_PER_XP)
        val characterXpUnits = toCheckedNonNegativeLong(characterXpUnitsBig, "characterXpUnits")

        val totalDamage = damageLedger.totalActualDamage
        if (totalDamage <= 0L) {
            return ExperienceRewardResult(
                characterXpUnits = characterXpUnits,
                elementalXpUnits = emptyMap()
            )
        }

        val totalDamageBig = BigInteger.valueOf(totalDamage)
        val elementResults = EnumMap<ElementType, Long>(ElementType::class.java)

        for (element in ElementType.entries) {
            val contributed = damageLedger.contributionOf(element)
            if (contributed <= 0L) continue

            val relationship = learningRelationshipFor(element)
            val numerator = characterXpUnitsBig
                .multiply(BigInteger.valueOf(contributed))
                .multiply(BigInteger.valueOf(relationship.numerator))
            val denominator = totalDamageBig
                .multiply(BigInteger.valueOf(relationship.denominator))

            val roundedUnits = divideRoundHalfUp(numerator, denominator)
            elementResults[element] = toCheckedNonNegativeLong(
                roundedUnits,
                "elementXpUnits[${element.name}]"
            )
        }

        return ExperienceRewardResult(
            characterXpUnits = characterXpUnits,
            elementalXpUnits = elementResults
        )
    }

    /**
     * Exact integer half-up division for non-negative [numerator] and positive [denominator].
     */
    private fun divideRoundHalfUp(numerator: BigInteger, denominator: BigInteger): BigInteger {
        val quotientAndRemainder = numerator.divideAndRemainder(denominator)
        val quotient = quotientAndRemainder[0]
        val remainder = quotientAndRemainder[1]
        return if (remainder.shiftLeft(1) >= denominator) {
            quotient.add(BigInteger.ONE)
        } else {
            quotient
        }
    }

    private fun toCheckedNonNegativeLong(value: BigInteger, label: String): Long {
        if (value < BigInteger.ZERO || value > BIG_MAX_LONG) {
            throw ArithmeticException("$label exceeds supported non-negative Long range: $value")
        }
        return value.toLong()
    }
}
