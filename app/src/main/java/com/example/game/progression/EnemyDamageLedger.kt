package com.example.game.progression

import com.example.game.ElementType
import java.util.EnumMap

/**
 * Immutable record of actual HP removed from a single enemy lifetime, grouped by
 * the contributing [ElementType].
 *
 * Uses [Long] totals to prevent ordinary [Int] overflow across repeated hits.
 * Only positive HP reductions above zero are credited; overkill, healing, zero
 * damage, and hits against already-defeated targets return `this` unchanged.
 */
class EnemyDamageLedger private constructor(
    private val contributions: Map<ElementType, Long>,
    val totalActualDamage: Long
) {
    /**
     * Records a single HP transition for [element] and returns a ledger reflecting
     * the updated totals.
     *
     * Negative HP values are clamped to `0` before computing damage removed, so
     * overkill and hits against enemies already at `<= 0` HP grant no extra credit.
     * Callers are responsible for passing the true source element (including for
     * projectiles and lingering effects).
     */
    fun record(
        element: ElementType,
        hpBefore: Int,
        hpAfter: Int
    ): EnemyDamageLedger {
        val clampedBefore = hpBefore.coerceAtLeast(0).toLong()
        val clampedAfter = hpAfter.coerceAtLeast(0).toLong()
        val actualDamage = (clampedBefore - clampedAfter).coerceAtLeast(0L)
        if (actualDamage == 0L) return this

        val nextContributions = EnumMap<ElementType, Long>(ElementType::class.java)
        nextContributions.putAll(contributions)
        val previous = nextContributions[element] ?: 0L
        nextContributions[element] = previous + actualDamage

        return EnemyDamageLedger(
            contributions = nextContributions,
            totalActualDamage = totalActualDamage + actualDamage
        )
    }

    /**
     * Returns the total actual HP removed by [element], or `0L` if it did not contribute.
     */
    fun contributionOf(element: ElementType): Long = contributions[element] ?: 0L

    /**
     * Returns [element]'s share of [totalActualDamage] in `0.0..1.0`.
     * Returns `0.0` when [totalActualDamage] is `0L` to avoid division by zero.
     */
    fun contributionFraction(element: ElementType): Double {
        if (totalActualDamage <= 0L) return 0.0
        return contributionOf(element).toDouble() / totalActualDamage.toDouble()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EnemyDamageLedger) return false
        return totalActualDamage == other.totalActualDamage &&
            contributions == other.contributions
    }

    override fun hashCode(): Int {
        var result = contributions.hashCode()
        result = 31 * result + totalActualDamage.hashCode()
        return result
    }

    override fun toString(): String =
        "EnemyDamageLedger(totalActualDamage=$totalActualDamage, contributions=$contributions)"

    companion object {
        private val EMPTY = EnemyDamageLedger(
            contributions = EnumMap(ElementType::class.java),
            totalActualDamage = 0L
        )

        /**
         * Returns an empty, reusable ledger with zero recorded damage.
         */
        fun empty(): EnemyDamageLedger = EMPTY
    }
}
