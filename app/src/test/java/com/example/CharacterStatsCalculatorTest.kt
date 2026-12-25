package com.example

import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterStatsConfig
import com.example.game.progression.CharacterTraining
import com.example.game.progression.CharacterTrainingRanks
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterStatsCalculatorTest {

    // --- Required Base Formula Tests (No Training) ---

    @Test
    fun baseStatsWithoutTraining_matchApprovedCheckpointLevels() {
        data class Expected(val level: Int, val hp: Long, val other: Long)
        val checkpoints = listOf(
            Expected(level = 0, hp = 1_000L, other = 800L),      // HP 10, others 8
            Expected(level = 1, hp = 1_400L, other = 1_120L),    // HP 14, others 11.2
            Expected(level = 5, hp = 3_000L, other = 2_400L),    // HP 30, others 24
            Expected(level = 10, hp = 5_000L, other = 4_000L),   // HP 50, others 40
            Expected(level = 25, hp = 11_000L, other = 8_800L),  // HP 110, others 88
            Expected(level = 40, hp = 17_000L, other = 13_600L), // HP 170, others 136
            Expected(level = 50, hp = 21_000L, other = 16_800L)  // HP 210, others 168
        )

        for (expected in checkpoints) {
            val stats = CharacterStatsCalculator.calculate(expected.level)
            assertEquals("level ${expected.level} HP", expected.hp, stats.maxHpHundredths)
            assertEquals("level ${expected.level} Defense", expected.other, stats.defenseHundredths)
            assertEquals("level ${expected.level} Close", expected.other, stats.closeAttackHundredths)
            assertEquals("level ${expected.level} Far", expected.other, stats.farAttackHundredths)
            assertEquals(expected.hp / 100L, stats.provisionalMaxHpWhole)
        }

        val level1 = CharacterStatsCalculator.calculate(1)
        assertEquals("11.20", level1.defenseFormatted)
        assertEquals(11.2, level1.defenseDecimal, 0.0)
        assertEquals(11.2, level1.closeAttackDecimal, 0.0)
        assertEquals(11.2, level1.farAttackDecimal, 0.0)
    }

    // --- Required Training Tests ---

    @Test
    fun level5WithThreeDefenseRanks_affectsOnlyDefense() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 5,
            trainingRanks = CharacterTrainingRanks(defenseRanks = 3L)
        )

        assertEquals(3_000L, stats.maxHpHundredths)
        assertEquals(2_490L, stats.defenseHundredths)
        assertEquals("24.90", stats.defenseFormatted)
        assertEquals(24.90, stats.defenseDecimal, 0.0)
        assertEquals(2_400L, stats.closeAttackHundredths)
        assertEquals(2_400L, stats.farAttackHundredths)
    }

    @Test
    fun level25WithTenCloseRanks_matchesExactHundredths() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 25,
            trainingRanks = CharacterTrainingRanks(closeAttackRanks = 10L)
        )

        assertEquals(11_000L, stats.maxHpHundredths)
        assertEquals(8_800L, stats.defenseHundredths)
        assertEquals(9_900L, stats.closeAttackHundredths)
        assertEquals("99.00", stats.closeAttackFormatted)
        assertEquals(8_800L, stats.farAttackHundredths)
    }

    @Test
    fun level50With64DefenseRanks_matchesExactHundredths() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = CharacterTrainingRanks(defenseRanks = 64L)
        )

        assertEquals(21_000L, stats.maxHpHundredths)
        assertEquals(30_240L, stats.defenseHundredths)
        assertEquals("302.40", stats.defenseFormatted)
        assertEquals(16_800L, stats.closeAttackHundredths)
        assertEquals(16_800L, stats.farAttackHundredths)
    }

    @Test
    fun level50With32RanksInEveryStat_matchesExactAndProvisionalHp() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = CharacterTrainingRanks(
                maxHpRanks = 32L,
                defenseRanks = 32L,
                closeAttackRanks = 32L,
                farAttackRanks = 32L
            )
        )

        assertEquals(27_720L, stats.maxHpHundredths)
        assertEquals("277.20", stats.maxHpFormatted)
        assertEquals(277L, stats.provisionalMaxHpWhole)
        assertEquals(23_520L, stats.defenseHundredths)
        assertEquals("235.20", stats.defenseFormatted)
        assertEquals(23_520L, stats.closeAttackHundredths)
        assertEquals("235.20", stats.closeAttackFormatted)
        assertEquals(23_520L, stats.farAttackHundredths)
        assertEquals("235.20", stats.farAttackFormatted)
    }

    @Test
    fun level50With64MaxHpRanks_matchesExactAndProvisionalHp() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = 64L)
        )

        assertEquals(34_440L, stats.maxHpHundredths)
        assertEquals("344.40", stats.maxHpFormatted)
        assertEquals(344L, stats.provisionalMaxHpWhole)
        assertEquals(16_800L, stats.defenseHundredths)
        assertEquals(16_800L, stats.closeAttackHundredths)
        assertEquals(16_800L, stats.farAttackHundredths)
    }

    @Test
    fun level0WithFiveMaxHpRanks_exactHalfRoundsUpProvisionally() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 0,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = 5L)
        )

        assertEquals(1_050L, stats.maxHpHundredths)
        assertEquals("10.50", stats.maxHpFormatted)
        assertEquals(11L, stats.provisionalMaxHpWhole)
    }

    // --- Additional Coverage ---

    @Test
    fun all51Levels_matchFormulaAndGrowMonotonically() {
        val ranks = CharacterTrainingRanks(
            maxHpRanks = 7L,
            defenseRanks = 11L,
            closeAttackRanks = 13L,
            farAttackRanks = 17L
        )
        var previous = CharacterStatsCalculator.calculate(0, ranks)
        for (level in ExperienceCurve.MIN_LEVEL..ExperienceCurve.MAX_LEVEL) {
            val expectedGrowth = 10L + 4L * level
            val stats = CharacterStatsCalculator.calculate(level, ranks)

            assertEquals(expectedGrowth, stats.growthPercent)
            assertEquals((100L + 7L) * expectedGrowth, stats.maxHpHundredths)
            assertEquals((80L + 11L) * expectedGrowth, stats.defenseHundredths)
            assertEquals((80L + 13L) * expectedGrowth, stats.closeAttackHundredths)
            assertEquals((80L + 17L) * expectedGrowth, stats.farAttackHundredths)

            if (level > 0) {
                assertTrue(stats.maxHpHundredths > previous.maxHpHundredths)
                assertTrue(stats.defenseHundredths > previous.defenseHundredths)
                assertTrue(stats.closeAttackHundredths > previous.closeAttackHundredths)
                assertTrue(stats.farAttackHundredths > previous.farAttackHundredths)
            }
            previous = stats
        }
    }

    @Test
    fun trainingGainsAreAddedBeforeMultiplication_noPrematureRounding() {
        // Level 1 (growthPercent = 14).
        // 1 rank of Close Attack adds 0.14 exactly.
        // 5 ranks add 0.70 (11.20 + 0.70 = 11.90 = 1190 hundredths), not 5 * 0 = 0.
        val oneRank = CharacterStatsCalculator.calculate(1, CharacterTrainingRanks(closeAttackRanks = 1L))
        val fiveRanks = CharacterStatsCalculator.calculate(1, CharacterTrainingRanks(closeAttackRanks = 5L))

        assertEquals(1_134L, oneRank.closeAttackHundredths)
        assertEquals("11.34", oneRank.closeAttackFormatted)
        assertEquals(1_190L, fiveRanks.closeAttackHundredths)
        assertEquals("11.90", fiveRanks.closeAttackFormatted)
    }

    @Test
    fun independentRanksAndSimultaneousRanks_doNotCrossContaminate() {
        val mixed = CharacterStatsCalculator.calculate(
            characterLevel = 10,
            trainingRanks = CharacterTrainingRanks(
                maxHpRanks = 2L,
                defenseRanks = 4L,
                closeAttackRanks = 6L,
                farAttackRanks = 8L
            )
        )
        assertEquals((100L + 2L) * 50L, mixed.maxHpHundredths)
        assertEquals((80L + 4L) * 50L, mixed.defenseHundredths)
        assertEquals((80L + 6L) * 50L, mixed.closeAttackHundredths)
        assertEquals((80L + 8L) * 50L, mixed.farAttackHundredths)
    }

    @Test
    fun precisionConstantIsIndependentFromXpPrecision() {
        assertEquals(100L, CharacterStatsCalculator.STAT_HUNDREDTHS_PER_POINT)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeCharacterLevel_isRejected() {
        CharacterStatsCalculator.calculate(-1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun characterLevelAbove50_isRejected() {
        CharacterStatsCalculator.calculate(51)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeMaxHpRank_isRejected() {
        CharacterTrainingRanks(maxHpRanks = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeDefenseRank_isRejected() {
        CharacterTrainingRanks(defenseRanks = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeCloseAttackRank_isRejected() {
        CharacterTrainingRanks(closeAttackRanks = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeFarAttackRank_isRejected() {
        CharacterTrainingRanks(farAttackRanks = -1L)
    }

    @Test
    fun largeNonOverflowingRankInput_computesExactly() {
        // Above Int.MAX_VALUE ranks: succeeds cleanly via Long arithmetic.
        val largeRank = 10_000_000_000L
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = CharacterTrainingRanks(defenseRanks = largeRank)
        )
        assertEquals((80L + largeRank) * 210L, stats.defenseHundredths)
    }

    @Test(expected = ArithmeticException::class)
    fun overflowingRankInput_throwsArithmeticExceptionInsteadOfWrapping() {
        CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = Long.MAX_VALUE)
        )
    }

    @Test
    fun compatibilityWithProgressionTrackLevel_andDeterministicEquality() {
        val track = ProgressionTrack.newCharacter().grantXp(1_500_000L).updatedTrack
        assertEquals(5, track.level)

        val ranks = CharacterTrainingRanks(maxHpRanks = 3L, defenseRanks = 2L)
        val first = CharacterStatsCalculator.calculate(track.level, ranks)
        val second = CharacterStatsCalculator.calculate(track.level, ranks, CharacterStatsConfig.DEFAULT)

        assertEquals(first, second)
        assertEquals(3_090L, first.maxHpHundredths)
        assertEquals(31L, first.provisionalMaxHpWhole)
        assertEquals(2_460L, first.defenseHundredths)
    }

    // --- Gate A2.1f.1: Permanent Crystal Charm Bonuses & Final Maximum HP Rounding ---

    @Test
    fun charmTest1_zeroCharmCompatibility_matchesExistingCalculation() {
        val withoutCharm = CharacterStatsCalculator.calculate(
            characterLevel = 10,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = 4L, defenseRanks = 2L)
        )
        val withZeroCharm = CharacterStatsCalculator.calculate(
            characterLevel = 10,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = 4L, defenseRanks = 2L),
            config = CharacterStatsConfig.DEFAULT,
            charmBonuses = CharacterCharmBonuses.NONE
        )

        assertEquals(withoutCharm, withZeroCharm)
        assertEquals(withoutCharm.maxHpWhole, withoutCharm.provisionalMaxHpWhole)
    }

    @Test
    fun charmTest2_standardEarthCharmFixture_level5NoTraining() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 5,
            charmBonuses = CharacterCharmBonuses(
                maxHpBonus = 1L,
                defenseBonus = 2L,
                closeAttackBonus = 1L,
                farAttackBonus = 1L
            )
        )

        assertEquals(3_030L, stats.maxHpHundredths)
        assertEquals("30.30", stats.maxHpFormatted)
        assertEquals(30L, stats.maxHpWhole)
        assertEquals(2_460L, stats.defenseHundredths)
        assertEquals("24.60", stats.defenseFormatted)
        assertEquals(2_430L, stats.closeAttackHundredths)
        assertEquals("24.30", stats.closeAttackFormatted)
        assertEquals(2_430L, stats.farAttackHundredths)
        assertEquals("24.30", stats.farAttackFormatted)
    }

    @Test
    fun charmTest3_enhancedFireCharmFixture_level25NoTraining() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 25,
            charmBonuses = CharacterCharmBonuses(
                maxHpBonus = 1L,
                defenseBonus = 1L,
                closeAttackBonus = 3L,
                farAttackBonus = 1L
            )
        )

        assertEquals(11_110L, stats.maxHpHundredths)
        assertEquals("111.10", stats.maxHpFormatted)
        assertEquals(8_910L, stats.defenseHundredths)
        assertEquals("89.10", stats.defenseFormatted)
        assertEquals(9_130L, stats.closeAttackHundredths)
        assertEquals("91.30", stats.closeAttackFormatted)
        assertEquals(8_910L, stats.farAttackHundredths)
        assertEquals("89.10", stats.farAttackFormatted)
    }

    @Test
    fun charmTest4_completedBraceletFixture_level50NoTraining() {
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            charmBonuses = CharacterCharmBonuses(
                maxHpBonus = 16L,
                defenseBonus = 16L,
                closeAttackBonus = 16L,
                farAttackBonus = 16L
            )
        )

        assertEquals(24_360L, stats.maxHpHundredths)
        assertEquals("243.60", stats.maxHpFormatted)
        assertEquals(244L, stats.maxHpWhole)
        assertEquals(20_160L, stats.defenseHundredths)
        assertEquals("201.60", stats.defenseFormatted)
        assertEquals(20_160L, stats.closeAttackHundredths)
        assertEquals("201.60", stats.closeAttackFormatted)
        assertEquals(20_160L, stats.farAttackHundredths)
        assertEquals("201.60", stats.farAttackFormatted)
    }

    @Test
    fun charmTest5_completedBraceletWithBalancedTraining_keepsTrainingUnchanged() {
        val training = CharacterTraining.restore(
            maxHpPoints = 64L,
            defensePoints = 64L,
            closeAttackPoints = 64L,
            farAttackPoints = 64L
        )
        val charms = CharacterCharmBonuses(
            maxHpBonus = 16L,
            defenseBonus = 16L,
            closeAttackBonus = 16L,
            farAttackBonus = 16L
        )

        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = training.toCharacterTrainingRanks(),
            charmBonuses = charms
        )

        assertEquals(27_720L, stats.maxHpHundredths)
        assertEquals("277.20", stats.maxHpFormatted)
        assertEquals(277L, stats.maxHpWhole)
        assertEquals(23_520L, stats.defenseHundredths)
        assertEquals("235.20", stats.defenseFormatted)
        assertEquals(23_520L, stats.closeAttackHundredths)
        assertEquals("235.20", stats.closeAttackFormatted)
        assertEquals(23_520L, stats.farAttackHundredths)
        assertEquals("235.20", stats.farAttackFormatted)

        assertEquals(64L, training.maxHpPoints)
        assertEquals(64L, training.defensePoints)
        assertEquals(64L, training.closeAttackPoints)
        assertEquals(64L, training.farAttackPoints)
        assertEquals(0L, training.remainingSharedCapacity)
    }

    @Test
    fun charmTest6_maxIndividualTrainingWithCharms_neverAltersEarnedDefenseRank() {
        val training = CharacterTraining.restore(
            maxHpPoints = 0L,
            defensePoints = 128L,
            closeAttackPoints = 0L,
            farAttackPoints = 0L
        )
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = training.toCharacterTrainingRanks(),
            charmBonuses = CharacterCharmBonuses(defenseBonus = 16L)
        )

        assertEquals(26_880L, stats.defenseHundredths)
        assertEquals("268.80", stats.defenseFormatted)
        assertEquals(32L, training.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(128L, training.defensePoints)
        assertEquals(21_000L, stats.maxHpHundredths)
        assertEquals(16_800L, stats.closeAttackHundredths)
        assertEquals(16_800L, stats.farAttackHundredths)
    }

    @Test
    fun charmTest7_hpRoundingBoundaries_andCompatibilityDelegate() {
        val cases = listOf(
            0L to 1L,
            40L to 1L,
            1_040L to 10L,
            1_050L to 11L,
            1_530L to 15L,
            3_060L to 31L
        )

        for ((hundredths, expectedWhole) in cases) {
            assertEquals(
                "roundMaxHpHundredths($hundredths)",
                expectedWhole,
                CharacterStatsCalculator.roundMaxHpHundredths(hundredths)
            )
            assertEquals(
                "roundMaxHpHundredthsProvisional($hundredths)",
                expectedWhole,
                CharacterStatsCalculator.roundMaxHpHundredthsProvisional(hundredths)
            )
        }

        // Exact HP hundredths remain unrounded independently of maxHpWhole.
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 0,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = 5L)
        )
        assertEquals(1_050L, stats.maxHpHundredths)
        assertEquals(11L, stats.maxHpWhole)
        assertEquals(11L, stats.provisionalMaxHpWhole)

        // Large non-overflowing HP value rounds cleanly.
        assertEquals(10_000_000_001L, CharacterStatsCalculator.roundMaxHpHundredths(1_000_000_000_050L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeMaxHpCharmBonus_isRejected() {
        CharacterCharmBonuses(maxHpBonus = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeDefenseCharmBonus_isRejected() {
        CharacterCharmBonuses(defenseBonus = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeCloseAttackCharmBonus_isRejected() {
        CharacterCharmBonuses(closeAttackBonus = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeFarAttackCharmBonus_isRejected() {
        CharacterCharmBonuses(farAttackBonus = -1L)
    }

    @Test(expected = ArithmeticException::class)
    fun combinedTrainingAndCharmOverflow_throwsArithmeticException() {
        CharacterStatsCalculator.calculate(
            characterLevel = 0,
            trainingRanks = CharacterTrainingRanks(maxHpRanks = Long.MAX_VALUE - 50L),
            charmBonuses = CharacterCharmBonuses(maxHpBonus = 1L)
        )
    }

    @Test
    fun individualCharmBonus_doesNotAffectUnrelatedStats_andIsDeterministic() {
        val ranks = CharacterTrainingRanks(maxHpRanks = 1L)
        val charms = CharacterCharmBonuses(farAttackBonus = 5L)
        val first = CharacterStatsCalculator.calculate(10, ranks, CharacterStatsConfig.DEFAULT, charms)
        val second = CharacterStatsCalculator.calculate(10, ranks, CharacterStatsConfig.DEFAULT, charms)

        assertEquals(first, second)
        assertEquals(5_050L, first.maxHpHundredths)
        assertEquals(51L, first.maxHpWhole)
        assertEquals(4_000L, first.defenseHundredths)
        assertEquals(4_000L, first.closeAttackHundredths)
        assertEquals(4_250L, first.farAttackHundredths)
    }
}
