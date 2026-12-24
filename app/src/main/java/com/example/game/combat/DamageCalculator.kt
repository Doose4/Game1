package com.example.game.combat

import kotlin.math.max

data class CooldownPair(
    val fullSec: Float,
    val halfSec: Float
)

/**
 * Pure-Kotlin combat math, spell scaling, and mitigation calculator.
 *
 * Operates exclusively on primitive numbers and booleans, keeping damage logic
 * decoupled from Android, Jetpack Compose, Room, and [com.example.data.CampaignSave].
 */
object DamageCalculator {

    const val FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE: Int = 6
    const val FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE: Int = 5

    fun computeSpellCooldowns(
        baseCooldownSec: Float,
        hasteMultiplier: Float
    ): CooldownPair {
        val fullCd = (baseCooldownSec * hasteMultiplier).coerceAtLeast(0.45f)
        val halfCd = (fullCd * 0.5f).coerceAtLeast(0.22f)
        return CooldownPair(fullSec = fullCd, halfSec = halfCd)
    }

    fun computePlayerSpellDamage(
        baseDamage: Int,
        isNeutral: Boolean,
        neutralRank: Int,
        potencyMultiplier: Float
    ): Int {
        val neutralMult = if (isNeutral) {
            when (neutralRank) {
                0 -> 1.0f
                1 -> 1.22f
                2 -> 1.35f
                3 -> 1.50f
                else -> 1.65f + (neutralRank - 4) * 0.12f
            }
        } else {
            1.0f
        }
        return (baseDamage * potencyMultiplier * neutralMult).toInt().coerceAtLeast(1)
    }

    fun scaledRange(
        baseRangeUnits: Float,
        isNeutral: Boolean,
        neutralRank: Int
    ): Float {
        if (!isNeutral) return baseRangeUnits
        val mult = when {
            neutralRank == 0 -> 1.0f
            neutralRank == 1 -> 1.18f
            neutralRank == 2 -> 1.24f
            else -> 1.32f
        }
        return baseRangeUnits * mult
    }

    fun scaledRadius(
        baseRadiusUnits: Float,
        isNeutral: Boolean,
        neutralRank: Int
    ): Float {
        if (!isNeutral) return baseRadiusUnits
        val mult = if (neutralRank < 3) 1.0f else 1.35f
        return baseRadiusUnits * mult
    }

    fun shouldUpgradeNeutralToSunder(
        isNeutral: Boolean,
        neutralRank: Int,
        hasBaseStatus: Boolean
    ): Boolean = isNeutral && neutralRank >= 2 && !hasBaseStatus

    fun computeEnemyDamage(
        rawDamage: Int,
        typeMultiplier: Float,
        inTyranny: Boolean,
        isSundered: Boolean
    ): Int {
        val tyrannyMult = if (inTyranny) 0.58f else 1.0f
        val sunderMult = if (isSundered) 1.30f else 1.0f
        return max(1, (rawDamage * tyrannyMult * typeMultiplier * sunderMult).toInt())
    }

    fun computePlayerIncomingDamage(
        rawDamage: Int,
        hasWard: Boolean
    ): Int = if (hasWard) max(1, (rawDamage * 0.60f).toInt()) else rawDamage

    fun computeScaledSubDamage(
        damage: Int,
        multiplier: Float,
        minDamage: Int = 1
    ): Int = max(minDamage, (damage * multiplier).toInt())
}
