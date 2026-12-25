package com.example

import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageConfig
import com.example.game.combat.CombatDamageDirection
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class CombatDamageCalculatorTest {

    private val eps = 1e-9

    // --- Test 1: Equal starting statistics ---

    @Test
    fun test1_equalStartingStatistics_produces2_56() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = CombatDamageConfig.PROVISIONAL_ORDINARY_PLAYER_ABILITY_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(8.0, result.attackEffective, eps)
        assertEquals(8.0, result.defenseEffective, eps)
        assertEquals(1.0, result.defenseFactor, eps)
        assertEquals(1.0, result.elementalLevelMultiplier, eps)
        assertEquals(1.0, result.trainingMitigationMultiplier, eps)
        assertEquals(2.56, result.finalRawDamage, eps)
        assertFalse(result.isImmune)
    }

    // --- Test 2: Equal level-5 statistics ---

    @Test
    fun test2_equalLevel5Statistics_produces7_68() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 2_400L,
            defenseStatHundredths = 2_400L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(24.0, result.attackEffective, eps)
        assertEquals(24.0, result.defenseEffective, eps)
        assertEquals(1.0, result.defenseFactor, eps)
        assertEquals(7.68, result.finalRawDamage, eps)
    }

    // --- Test 3: Higher Attack than Defense ---

    @Test
    fun test3_higherAttackThanDefense_produces4ThirdsFactor() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 1_600L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(4.0 / 3.0, result.defenseFactor, eps)
        assertEquals(16.0 * 0.32 * (4.0 / 3.0), result.finalRawDamage, eps)
    }

    // --- Test 4: Higher Defense than Attack ---

    @Test
    fun test4_higherDefenseThanAttack_produces2ThirdsFactor() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 1_600L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(2.0 / 3.0, result.defenseFactor, eps)
        assertEquals(8.0 * 0.32 * (2.0 / 3.0), result.finalRawDamage, eps)
    }

    // --- Test 5: Elemental scaling ---

    @Test
    fun test5_elementalLevelScaling_matchesApprovedMultipliersAndLevel50Damage() {
        val expectedByLevel = listOf(
            1 to 1.00,
            2 to 1.01,
            10 to 1.09,
            40 to 1.39,
            41 to 1.40,
            50 to 1.49
        )
        for ((level, expectedMult) in expectedByLevel) {
            assertEquals(
                "element level $level",
                expectedMult,
                CombatDamageCalculator.elementalLevelMultiplier(level),
                eps
            )
        }

        val level50 = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 50
        )
        assertEquals(1.49, level50.elementalLevelMultiplier, eps)
        assertEquals(3.8144, level50.finalRawDamage, eps)
    }

    // --- Test 6: Independent elemental effectiveness ---

    @Test
    fun test6_independentElementalEffectiveness_scalesLinearly() {
        val cases = listOf(
            0.5 to 1.28,
            1.0 to 2.56,
            2.0 to 5.12
        )
        for ((effectiveness, expectedDamage) in cases) {
            val result = CombatDamageCalculator.calculateFromHundredths(
                attackStatHundredths = 800L,
                defenseStatHundredths = 800L,
                abilityPower = 0.32,
                effectiveness = effectiveness,
                attackingElementLevel = 1
            )
            assertEquals(expectedDamage, result.finalRawDamage, eps)
        }
    }

    // --- Test 7: True immunity ---

    @Test
    fun test7_trueImmunity_returnsExactZeroWithoutMinimumFloor() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 16_800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 0.0,
            attackingElementLevel = 50
        )

        assertTrue(result.isImmune)
        assertEquals(0.0, result.damageBeforeTrainingMitigation, 0.0)
        assertEquals(0.0, result.finalRawDamage, 0.0)
    }

    // --- Test 8: Fractional damage below one ---

    @Test
    fun test8_fractionalDamageBelowOne_isPreservedUnrounded() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.05,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(0.40, result.finalRawDamage, eps)
        assertFalse(result.isImmune)
    }

    // --- Test 9: Zero monster-earned Defense ranks ---

    @Test
    fun test9_zeroDefenseRanks_hasExactOneMitigationMultiplier() {
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = 0L
        )

        assertEquals(1.0, result.trainingMitigationMultiplier, 0.0)
        assertEquals(2.56, result.finalRawDamage, eps)
    }

    // --- Test 10: Defense training mitigation ---

    @Test
    fun test10_defenseTrainingMitigation_matchesFormulaAndDecreasesMonotonically() {
        val ranks = listOf(0L, 1L, 8L, 16L, 32L)
        var previousMult = Double.POSITIVE_INFINITY

        for (rank in ranks) {
            val expectedMult = (80.0 / (80.0 + rank.toDouble())).pow(1.1)
            val result = CombatDamageCalculator.calculateFromHundredths(
                attackStatHundredths = 800L,
                defenseStatHundredths = 800L,
                abilityPower = 0.32,
                effectiveness = 1.0,
                attackingElementLevel = 1,
                direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
                earnedDefenseTrainingRanks = rank
            )

            assertEquals("rank $rank multiplier", expectedMult, result.trainingMitigationMultiplier, eps)
            assertEquals("rank $rank damage", 2.56 * expectedMult, result.finalRawDamage, eps)
            assertTrue("rank $rank should not increase multiplier", result.trainingMitigationMultiplier <= previousMult)
            previousMult = result.trainingMitigationMultiplier
        }
    }

    // --- Test 11: Outgoing damage unaffected ---

    @Test
    fun test11_outgoingAndIneligibleDamage_ignoreDefenseTrainingMitigation() {
        val playerStats = CharacterStatsCalculator.calculate(5)
        val outgoing = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = playerStats,
            useCloseAttack = true,
            defenderDefenseHundredths = 2_400L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(1.0, outgoing.trainingMitigationMultiplier, 0.0)
        assertEquals(7.68, outgoing.finalRawDamage, eps)

        val directWithIgnoredRank = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 2_400L,
            defenseStatHundredths = 2_400L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OTHER_INELIGIBLE,
            earnedDefenseTrainingRanks = 32L
        )
        assertEquals(1.0, directWithIgnoredRank.trainingMitigationMultiplier, 0.0)
        assertEquals(7.68, directWithIgnoredRank.finalRawDamage, eps)
    }

    // --- Test 12: Charm separation ---

    @Test
    fun test12_charmDefenseAffectsOrdinaryDefenseOnly_neverTrainingMitigation() {
        val maxDefenseTraining = CharacterTraining.restore(0L, 128L, 0L, 0L)
        val earnedRanks = maxDefenseTraining.toCharacterTrainingRanks()
        assertEquals(32L, earnedRanks.defenseRanks)

        val charms = CharacterCharmBonuses(defenseBonus = 16L)
        val playerStats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = earnedRanks,
            charmBonuses = charms
        )
        // Defense = (80 + 32 + 16) * 210 = 26880 hundredths = 268.80.
        assertEquals(26_880L, playerStats.defenseHundredths)

        val incoming = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 26_880L,
            defenderPlayerStats = playerStats,
            earnedDefenseRanks = earnedRanks,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        val expectedMitigation = (80.0 / (80.0 + 32.0)).pow(1.1) // strictly 32, NOT 48
        assertEquals(268.80, incoming.defenseEffective, eps)
        assertEquals(1.0, incoming.defenseFactor, eps)
        assertEquals(expectedMitigation, incoming.trainingMitigationMultiplier, eps)
    }

    // --- Test 13: Partial training points ---

    @Test
    fun test13_partialTrainingPoints_doNotApplyUntilRankCompleted() {
        val threePoints = CharacterTraining.empty().grant(TrainingStat.DEFENSE, 3L).updatedTraining
        val fourPoints = threePoints.grant(TrainingStat.DEFENSE, 1L).updatedTraining

        val stats3 = CharacterStatsCalculator.calculate(5, threePoints.toCharacterTrainingRanks())
        val stats4 = CharacterStatsCalculator.calculate(5, fourPoints.toCharacterTrainingRanks())

        val incoming3 = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 2_400L,
            defenderPlayerStats = stats3,
            earnedDefenseRanks = threePoints.toCharacterTrainingRanks(),
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        val incoming4 = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 2_400L,
            defenderPlayerStats = stats4,
            earnedDefenseRanks = fourPoints.toCharacterTrainingRanks(),
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(1.0, incoming3.trainingMitigationMultiplier, 0.0)
        assertEquals((80.0 / 81.0).pow(1.1), incoming4.trainingMitigationMultiplier, eps)
    }

    // --- Test 14: Fractional permanent statistics ---

    @Test
    fun test14_fractionalPermanentStats_preservedThroughoutDamageCalculation() {
        val training = CharacterTraining.empty().grant(TrainingStat.DEFENSE, 4L).updatedTraining
        val level1Stats = CharacterStatsCalculator.calculate(1, training.toCharacterTrainingRanks())
        // L1 (growth 14): Close Attack = 80 * 14 = 1120 (11.20), Defense = 81 * 14 = 1134 (11.34)
        val result = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = level1Stats,
            useCloseAttack = true,
            defenderDefenseHundredths = level1Stats.defenseHundredths,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        val expectedFactor = (2.0 * 11.20) / (11.20 + 11.34)
        val expectedDamage = 11.20 * 0.32 * expectedFactor
        assertEquals(11.20, result.attackEffective, eps)
        assertEquals(11.34, result.defenseEffective, eps)
        assertEquals(expectedFactor, result.defenseFactor, eps)
        assertEquals(expectedDamage, result.finalRawDamage, eps)
    }

    // --- Test 15: Configurable ability power ---

    @Test
    fun test15_perAttackAbilityPower_supportsOrdinaryAndBossCoefficients() {
        val ordinary = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = CombatDamageConfig.PROVISIONAL_ORDINARY_PLAYER_ABILITY_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        val boss = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = CombatDamageConfig.PROVISIONAL_EARTH_BOSS_ABILITY_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(2.56, ordinary.finalRawDamage, eps)
        assertEquals(0.456, boss.finalRawDamage, eps)
    }

    // --- Test 16: Configurable growth and mitigation ---

    @Test
    fun test16_customConfig_affectsOnlyIntendedComponents() {
        val customConfig = CombatDamageConfig(
            elementalGrowthPerLevel = 0.02,
            defenseTrainingReferenceRating = 100.0,
            defenseTrainingMitigationExponent = 1.5
        )
        val result = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 11, // 1 + 0.02 * 10 = 1.20
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = 25L, // (100 / 125) ^ 1.5 = 0.8 ^ 1.5
            config = customConfig
        )

        val expectedMitigation = (100.0 / 125.0).pow(1.5)
        assertEquals(1.0, result.defenseFactor, eps)
        assertEquals(1.20, result.elementalLevelMultiplier, eps)
        assertEquals(expectedMitigation, result.trainingMitigationMultiplier, eps)
        assertEquals(2.56 * 1.20 * expectedMitigation, result.finalRawDamage, eps)
    }

    // --- Test 17: Invalid inputs & zero cases ---

    @Test
    fun test17a_zeroAttackWithPositiveDefense_andZeroDefenseWithPositiveAttack() {
        val zeroAttack = CombatDamageCalculator.calculateFromHundredths(0L, 800L, 0.32, 1.0, 1)
        assertEquals(0.0, zeroAttack.defenseFactor, 0.0)
        assertEquals(0.0, zeroAttack.finalRawDamage, 0.0)
        assertFalse(zeroAttack.isImmune)

        val zeroDefense = CombatDamageCalculator.calculateFromHundredths(800L, 0L, 0.32, 1.0, 1)
        assertEquals(2.0, zeroDefense.defenseFactor, eps)
        assertEquals(5.12, zeroDefense.finalRawDamage, eps)

        val zeroPower = CombatDamageCalculator.calculateFromHundredths(800L, 800L, 0.0, 1.0, 1)
        assertEquals(0.0, zeroPower.finalRawDamage, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17b_bothAttackAndDefenseZero_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(0L, 0L, 0.32, 1.0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17c_negativeAttack_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(-1L, 800L, 0.32, 1.0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17d_negativeDefense_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, -1L, 0.32, 1.0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17e_nanAbilityPower_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, Double.NaN, 1.0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17f_infiniteEffectiveness_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, 0.32, Double.POSITIVE_INFINITY, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17g_negativeAbilityPower_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, -0.1, 1.0, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17h_negativeEffectiveness_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, 0.32, -0.5, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17i_elementLevelZero_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, 0.32, 1.0, 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17j_elementLevelAbove50_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(800L, 800L, 0.32, 1.0, 51)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17k_negativeDefenseRank_isRejected() {
        CombatDamageCalculator.calculateFromHundredths(
            800L, 800L, 0.32, 1.0, 1,
            CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = -1L
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun test17l_invalidConfigReferenceRating_isRejected() {
        CombatDamageConfig(defenseTrainingReferenceRating = 0.0)
    }

    @Test(expected = ArithmeticException::class)
    fun test17m_nonFiniteOverflowResult_throwsArithmeticException() {
        CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = Double.MAX_VALUE,
            effectiveness = 10.0,
            attackingElementLevel = 1
        )
    }

    // --- Test 18: Determinism and immutability ---

    @Test
    fun test18_identicalInputsProduceIdenticalResults_andLeaveInputsUnchanged() {
        val stats = CharacterStatsCalculator.calculate(5)
        val training = CharacterTraining.empty().grant(TrainingStat.DEFENSE, 8L).updatedTraining
        val first = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 2_400L,
            defenderPlayerStats = stats,
            earnedDefenseRanks = training.toCharacterTrainingRanks(),
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        val second = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 2_400L,
            defenderPlayerStats = stats,
            earnedDefenseRanks = training.toCharacterTrainingRanks(),
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(first, second)
        assertEquals(2_400L, stats.defenseHundredths)
        assertEquals(8L, training.defensePoints)
    }

    // --- Test 19: Progression compatibility (level 0 character, level 1 Neutral) ---

    @Test
    fun test19_level0CharacterCanUseLevel1NeutralAttack() {
        val level0Stats = CharacterStatsCalculator.calculate(0)
        assertEquals(0, level0Stats.characterLevel)

        val result = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = level0Stats,
            useCloseAttack = true,
            defenderDefenseHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )

        assertEquals(1.0, result.elementalLevelMultiplier, eps)
        assertEquals(2.56, result.finalRawDamage, eps)
        assertEquals(1, result.attackingElementLevel)
    }
}
