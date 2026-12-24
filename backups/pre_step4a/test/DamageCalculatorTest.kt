package com.example

import com.example.game.combat.DamageCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DamageCalculatorTest {

    @Test
    fun computeSpellCooldowns_appliesHasteAndEnforcesMinimumFloors() {
        val standard = DamageCalculator.computeSpellCooldowns(baseCooldownSec = 2.6f, hasteMultiplier = 1.0f)
        assertEquals(2.6f, standard.fullSec, 0.0001f)
        assertEquals(1.3f, standard.halfSec, 0.0001f)

        val hasted = DamageCalculator.computeSpellCooldowns(baseCooldownSec = 1.15f, hasteMultiplier = 0.78f)
        assertEquals(0.897f, hasted.fullSec, 0.0001f)
        assertEquals(0.4485f, hasted.halfSec, 0.0001f)

        // Floor boundary: fullSec floors at 0.45f -> halfSec = 0.225f (> 0.22f floor)
        val floored = DamageCalculator.computeSpellCooldowns(baseCooldownSec = 0.5f, hasteMultiplier = 0.5f)
        assertEquals(0.45f, floored.fullSec, 0.0001f)
        assertEquals(0.225f, floored.halfSec, 0.0001f)

        // Zero haste floors both full (0.45f) and half (0.225f, clamped if ever < 0.22f)
        val extreme = DamageCalculator.computeSpellCooldowns(baseCooldownSec = 0.1f, hasteMultiplier = 0.0f)
        assertEquals(0.45f, extreme.fullSec, 0.0001f)
        assertEquals(0.225f, extreme.halfSec, 0.0001f)
    }

    @Test
    fun computePlayerSpellDamage_coversNeutralRanks0To5NonNeutralAndFloor() {
        val baseNeutral = 34
        val expectedRank0To5 = mapOf(
            0 to 34, // 34 * 1.00 = 34.0
            1 to 41, // 34 * 1.22 = 41.48 -> 41
            2 to 45, // 34 * 1.35 = 45.90 -> 45
            3 to 51, // 34 * 1.50 = 51.00
            4 to 56, // 34 * 1.65 = 56.10 -> 56
            5 to 60  // 34 * 1.77 = 60.18 -> 60
        )
        expectedRank0To5.forEach { (rank, expected) ->
            assertEquals(
                "Neutral rank $rank damage mismatch",
                expected,
                DamageCalculator.computePlayerSpellDamage(
                    baseDamage = baseNeutral,
                    isNeutral = true,
                    neutralRank = rank,
                    potencyMultiplier = 1.0f
                )
            )
        }

        // Combined potency and Neutral rank 4 truncation check: (34 * 1.12f * 1.65f).toInt() = 62
        assertEquals(
            62,
            DamageCalculator.computePlayerSpellDamage(
                baseDamage = 34,
                isNeutral = true,
                neutralRank = 4,
                potencyMultiplier = 1.12f
            )
        )

        // Non-Neutral ignores neutralRank completely
        assertEquals(
            24,
            DamageCalculator.computePlayerSpellDamage(
                baseDamage = 22,
                isNeutral = false,
                neutralRank = 5,
                potencyMultiplier = 1.12f
            )
        )

        // Minimum damage floor of 1
        assertEquals(
            1,
            DamageCalculator.computePlayerSpellDamage(
                baseDamage = 0,
                isNeutral = false,
                neutralRank = 0,
                potencyMultiplier = 1.0f
            )
        )
    }

    @Test
    fun scaledRangeAndRadius_coverNeutralRanks0To5AndNonNeutral() {
        val expectedRangeMults = mapOf(
            0 to 1.0f,
            1 to 1.18f,
            2 to 1.24f,
            3 to 1.32f,
            4 to 1.32f,
            5 to 1.32f
        )
        expectedRangeMults.forEach { (rank, mult) ->
            assertEquals(
                100f * mult,
                DamageCalculator.scaledRange(100f, isNeutral = true, neutralRank = rank),
                0.0001f
            )
            assertEquals(
                100f,
                DamageCalculator.scaledRange(100f, isNeutral = false, neutralRank = rank),
                0.0001f
            )
        }

        val expectedRadiusMults = mapOf(
            0 to 1.0f,
            1 to 1.0f,
            2 to 1.0f,
            3 to 1.35f,
            4 to 1.35f,
            5 to 1.35f
        )
        expectedRadiusMults.forEach { (rank, mult) ->
            assertEquals(
                86f * mult,
                DamageCalculator.scaledRadius(86f, isNeutral = true, neutralRank = rank),
                0.0001f
            )
            assertEquals(
                86f,
                DamageCalculator.scaledRadius(86f, isNeutral = false, neutralRank = rank),
                0.0001f
            )
        }
    }

    @Test
    fun shouldUpgradeNeutralToSunder_respectsRankElementAndBaseStatus() {
        assertFalse(DamageCalculator.shouldUpgradeNeutralToSunder(isNeutral = true, neutralRank = 0, hasBaseStatus = false))
        assertFalse(DamageCalculator.shouldUpgradeNeutralToSunder(isNeutral = true, neutralRank = 1, hasBaseStatus = false))
        for (rank in 2..5) {
            assertTrue(DamageCalculator.shouldUpgradeNeutralToSunder(isNeutral = true, neutralRank = rank, hasBaseStatus = false))
            assertFalse(DamageCalculator.shouldUpgradeNeutralToSunder(isNeutral = true, neutralRank = rank, hasBaseStatus = true))
            assertFalse(DamageCalculator.shouldUpgradeNeutralToSunder(isNeutral = false, neutralRank = rank, hasBaseStatus = false))
        }
    }

    @Test
    fun computeEnemyDamage_preservesMultipliersTruncationOrderAndMinFloor() {
        // Resist only: (21 * 1.0f * 0.68f * 1.0f).toInt() = 14
        assertEquals(14, DamageCalculator.computeEnemyDamage(21, typeMultiplier = 0.68f, inTyranny = false, isSundered = false))

        // Advantage + Sunder: (22 * 1.0f * 1.50f * 1.30f).toInt() = 42
        assertEquals(42, DamageCalculator.computeEnemyDamage(22, typeMultiplier = 1.50f, inTyranny = false, isSundered = true))

        // Tyranny + Advantage + Sunder exact float order: (50 * 0.58f * 1.50f * 1.30f).toInt() = (56.55f).toInt() = 56
        assertEquals(56, DamageCalculator.computeEnemyDamage(50, typeMultiplier = 1.50f, inTyranny = true, isSundered = true))

        // Minimum floor of 1
        assertEquals(1, DamageCalculator.computeEnemyDamage(1, typeMultiplier = 0.68f, inTyranny = true, isSundered = false))
    }

    @Test
    fun computePlayerIncomingDamage_andScaledSubDamagePreserveFloors() {
        assertEquals(9, DamageCalculator.computePlayerIncomingDamage(9, hasWard = false))
        assertEquals(5, DamageCalculator.computePlayerIncomingDamage(9, hasWard = true))
        assertEquals(1, DamageCalculator.computePlayerIncomingDamage(1, hasWard = true))

        // Follow-up & split damage
        assertEquals(35, DamageCalculator.computeScaledSubDamage(62, 0.58f))
        assertEquals(1, DamageCalculator.computeScaledSubDamage(1, 0.55f))

        // Distinct Fire explosion (min=6) vs telegraph (min=5) self-burn floors
        assertEquals(6, DamageCalculator.FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE)
        assertEquals(5, DamageCalculator.FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE)
        assertEquals(
            6,
            DamageCalculator.computeScaledSubDamage(16, 0.25f, DamageCalculator.FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE)
        )
        assertEquals(
            5,
            DamageCalculator.computeScaledSubDamage(16, 0.25f, DamageCalculator.FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE)
        )
        assertEquals(
            21,
            DamageCalculator.computeScaledSubDamage(84, 0.25f, DamageCalculator.FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE)
        )
        assertEquals(
            10,
            DamageCalculator.computeScaledSubDamage(42, 0.25f, DamageCalculator.FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE)
        )
    }
}
