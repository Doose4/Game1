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
    val totalActualDamage: Long,
    val unattributedDamage: Long
) {
    /** Total actual HP removed that is attributed to player elements. */
    val attributedDamage: Long
        get() = totalActualDamage - unattributedDamage

    /** Share of [totalActualDamage] that was unattributed (0.0..1.0). */
    val unattributedFraction: Double
        get() = if (totalActualDamage <= 0L) 0.0 else unattributedDamage.toDouble() / totalActualDamage.toDouble()

    /**
     * Records a single player-attributed HP transition for [element] and returns a ledger
     * reflecting the updated totals.
     *
     * Negative HP values are clamped to `0` before computing actual HP removed, so overkill,
     * absorbed hits (`hpBefore == hpAfter`), healing (`hpAfter > hpBefore`), and hits against
     * already-defeated targets grant no extra credit. Callers preserve the true initiating
     * source element independently of damage type (including projectiles, lingering effects,
     * and player-caused knockback wall impacts).
     */
    fun record(
        element: ElementType,
        hpBefore: Int,
        hpAfter: Int
    ): EnemyDamageLedger {
        val actualDamage = actualHpRemoved(hpBefore, hpAfter)
        if (actualDamage == 0L) return this

        val nextContributions = EnumMap<ElementType, Long>(ElementType::class.java)
        nextContributions.putAll(contributions)
        val previous = nextContributions[element] ?: 0L
        nextContributions[element] = previous + actualDamage

        return EnemyDamageLedger(
            contributions = nextContributions,
            totalActualDamage = totalActualDamage + actualDamage,
            unattributedDamage = unattributedDamage
        )
    }

    /**
     * Records actual HP removed by an unattributed environmental or indirect source.
     * Increments [totalActualDamage] and [unattributedDamage] without assigning any
     * artificial elemental or Neutral contribution.
     */
    fun recordUnattributed(
        hpBefore: Int,
        hpAfter: Int
    ): EnemyDamageLedger {
        val actualDamage = actualHpRemoved(hpBefore, hpAfter)
        if (actualDamage == 0L) return this

        return EnemyDamageLedger(
            contributions = contributions,
            totalActualDamage = totalActualDamage + actualDamage,
            unattributedDamage = unattributedDamage + actualDamage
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
            unattributedDamage == other.unattributedDamage &&
            contributions == other.contributions
    }

    override fun hashCode(): Int {
        var result = contributions.hashCode()
        result = 31 * result + totalActualDamage.hashCode()
        result = 31 * result + unattributedDamage.hashCode()
        return result
    }

    override fun toString(): String =
        "EnemyDamageLedger(totalActualDamage=$totalActualDamage, unattributedDamage=$unattributedDamage, contributions=$contributions)"

    companion object {
        private val EMPTY = EnemyDamageLedger(
            contributions = EnumMap(ElementType::class.java),
            totalActualDamage = 0L,
            unattributedDamage = 0L
        )

        private fun actualHpRemoved(hpBefore: Int, hpAfter: Int): Long {
            val clampedBefore = hpBefore.coerceAtLeast(0).toLong()
            val clampedAfter = hpAfter.coerceAtLeast(0).toLong()
            return (clampedBefore - clampedAfter).coerceAtLeast(0L)
        }

        /**
         * Returns an empty, reusable ledger with zero recorded damage.
         */
        fun empty(): EnemyDamageLedger = EMPTY
    }
}
