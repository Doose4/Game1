package com.example

import com.example.game.ElementType
import com.example.game.progression.ElementalMastery
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import com.example.game.progression.ProgressionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTrackTest {

    // --- Required Test Vectors (1 through 8) ---

    @Test
    fun vector1_grantJustBelowLevelOne_staysLevelZero() {
        val before = ProgressionTrack.restore(0L)
        val result = before.grantXp(99_999L)

        assertEquals(99_999L, result.updatedTrack.totalXpUnits)
        assertEquals(0, result.updatedTrack.level)
        assertEquals(99_999L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(emptyList<Int>(), result.crossedLevels)
        assertEquals(0, result.levelsGained)
        assertEquals(99_999L, result.acceptedXpUnits)
        assertEquals(0L, result.discardedXpUnits)
    }

    @Test
    fun vector2_grantOneUnitToReachLevelOne_crossesLevelOne() {
        val before = ProgressionTrack.restore(99_999L)
        val result = before.grantXp(1L)

        assertEquals(100_000L, result.updatedTrack.totalXpUnits)
        assertEquals(1, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(listOf(1), result.crossedLevels)
        assertEquals(0, result.previousLevel)
        assertEquals(1, result.newLevel)
        assertEquals(1, result.levelsGained)
    }

    @Test
    fun vector3_multiLevelGrant_crossesLevelsTwoAndThreeWithCarryover() {
        val before = ProgressionTrack.restore(295_000L)
        val result = before.grantXp(650_000L)

        assertEquals(945_000L, result.updatedTrack.totalXpUnits)
        assertEquals(3, result.updatedTrack.level)
        assertEquals(345_000L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(listOf(2, 3), result.crossedLevels)
        assertEquals(1, result.previousLevel)
        assertEquals(3, result.newLevel)
        assertEquals(2, result.levelsGained)
    }

    @Test
    fun vector4_zeroGrantAtLevelOne_makesNoChange() {
        val before = ProgressionTrack.restore(100_000L)
        val result = before.grantXp(0L)

        assertEquals(100_000L, result.updatedTrack.totalXpUnits)
        assertEquals(1, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(emptyList<Int>(), result.crossedLevels)
        assertEquals(0L, result.acceptedXpUnits)
        assertEquals(0L, result.discardedXpUnits)
    }

    @Test
    fun vector5_oneUnitIntoMasteryLevelForty() {
        val before = ProgressionTrack.restore(81_999_999L)
        val result = before.grantXp(1L)

        assertEquals(82_000_000L, result.updatedTrack.totalXpUnits)
        assertEquals(40, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(listOf(40), result.crossedLevels)
    }

    @Test
    fun vector6_oneUnitIntoLevelFortyOne() {
        val before = ProgressionTrack.restore(86_099_999L)
        val result = before.grantXp(1L)

        assertEquals(86_100_000L, result.updatedTrack.totalXpUnits)
        assertEquals(41, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(listOf(41), result.crossedLevels)
    }

    @Test
    fun vector7_grantExceedingCap_acceptsRemainingAndDiscardsExcess() {
        val before = ProgressionTrack.restore(127_499_000L)
        val result = before.grantXp(50_000L)

        assertEquals(127_500_000L, result.updatedTrack.totalXpUnits)
        assertEquals(50, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(listOf(50), result.crossedLevels)
        assertEquals(1_000L, result.acceptedXpUnits)
        assertEquals(49_000L, result.discardedXpUnits)
        assertTrue(result.updatedTrack.isMaxLevel)
        assertEquals(0L, result.updatedTrack.xpRemainingToNextLevelUnits)
        assertEquals(0L, result.updatedTrack.xpRequiredForNextLevelUnits)
        assertEquals(1.0, result.updatedTrack.progressRatio, 0.0)
    }

    @Test
    fun vector8_grantAtMaxLevel_discardsEntireReward() {
        val before = ProgressionTrack.restore(127_500_000L)
        val result = before.grantXp(100_000L)

        assertEquals(127_500_000L, result.updatedTrack.totalXpUnits)
        assertEquals(50, result.updatedTrack.level)
        assertEquals(0L, result.updatedTrack.xpIntoCurrentLevelUnits)
        assertEquals(emptyList<Int>(), result.crossedLevels)
        assertEquals(0L, result.acceptedXpUnits)
        assertEquals(100_000L, result.discardedXpUnits)
    }

    // --- All 51 Cumulative Thresholds & Boundary Checks ---

    @Test
    fun curve_validatesAll51CumulativeThresholdsAndBoundaries() {
        var runningWholeXp = 0L
        for (level in 0..50) {
            if (level > 0) {
                runningWholeXp += 100L * level
            }
            val expectedUnits = runningWholeXp * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
            assertEquals(
                "thresholdWholeXp($level)",
                runningWholeXp,
                ExperienceCurve.thresholdWholeXp(level)
            )
            assertEquals(
                "thresholdUnits($level)",
                expectedUnits,
                ExperienceCurve.thresholdUnits(level)
            )

            val atThreshold = ProgressionTrack.restore(expectedUnits)
            assertEquals("at level $level", level, atThreshold.level)
            assertEquals(0L, atThreshold.xpIntoCurrentLevelUnits)

            if (level > 0) {
                val belowThreshold = ProgressionTrack.restore(expectedUnits - 1L)
                assertEquals("below level $level", level - 1, belowThreshold.level)
            }

            if (level < 50) {
                val expectedIntervalUnits = 100L * (level + 1) * 1_000L
                assertEquals(
                    "interval at level $level",
                    expectedIntervalUnits,
                    ExperienceCurve.xpRequiredForNextLevelUnits(level)
                )
                assertEquals(expectedIntervalUnits, atThreshold.xpRemainingToNextLevelUnits)

                val aboveThreshold = ProgressionTrack.restore(expectedUnits + 1L)
                assertEquals("above level $level", level, aboveThreshold.level)
                assertEquals(1L, aboveThreshold.xpIntoCurrentLevelUnits)
                assertEquals(expectedIntervalUnits - 1L, aboveThreshold.xpRemainingToNextLevelUnits)
            }
        }
        assertEquals(127_500_000L, ExperienceCurve.MAX_XP_UNITS)
    }

    // --- Initialization, Restoration & Independence ---

    @Test
    fun initialization_characterStartsZeroAndElementStartsLevelOne() {
        val character = ProgressionTrack.newCharacter()
        assertEquals(0, character.level)
        assertEquals(0L, character.totalXpUnits)
        assertEquals(0L, character.xpIntoCurrentLevelUnits)
        assertEquals(100_000L, character.xpRequiredForNextLevelUnits)
        assertEquals(100_000L, character.xpRemainingToNextLevelUnits)
        assertFalse(character.isMaxLevel)

        val element = ProgressionTrack.newUnlockedElement()
        assertEquals(1, element.level)
        assertEquals(100_000L, element.totalXpUnits)
        assertEquals(0L, element.xpIntoCurrentLevelUnits)
        assertEquals(200_000L, element.xpRequiredForNextLevelUnits)
        assertEquals(200_000L, element.xpRemainingToNextLevelUnits)
        assertFalse(element.isMaxLevel)
    }

    @Test
    fun elementTrack_canExceedCharacterLevelIndependently() {
        val character = ProgressionTrack.newCharacter()
        val fireTrack = ProgressionTrack.newUnlockedElement().grantXp(5_000_000L).updatedTrack

        assertEquals(0, character.level)
        assertTrue(fireTrack.level > character.level)
    }

    @Test
    fun restoringTrack_doesNotReapplyStartingXp() {
        val restoredZero = ProgressionTrack.restore(0L)
        assertEquals(0L, restoredZero.totalXpUnits)
        assertEquals(0, restoredZero.level)

        val restoredElement = ProgressionTrack.restore(150_000L)
        assertEquals(150_000L, restoredElement.totalXpUnits)
        assertEquals(1, restoredElement.level)
        assertEquals(50_000L, restoredElement.xpIntoCurrentLevelUnits)
    }

    @Test
    fun restoringAboveCap_clampsToLevelFiftyMaxXp() {
        val restored = ProgressionTrack.restore(200_000_000L)
        assertEquals(ExperienceCurve.MAX_XP_UNITS, restored.totalXpUnits)
        assertEquals(50, restored.level)
        assertTrue(restored.isMaxLevel)
        assertEquals(0L, restored.xpIntoCurrentLevelUnits)
        assertEquals(0L, restored.xpRemainingToNextLevelUnits)
    }

    @Test
    fun previousTrackRemainsImmutable_andCrossedLevelsListIsUnmodifiable() {
        val original = ProgressionTrack.restore(50_000L)
        val result = original.grantXp(300_000L)

        assertEquals(50_000L, original.totalXpUnits)
        assertEquals(0, original.level)
        assertEquals(350_000L, result.updatedTrack.totalXpUnits)
        assertEquals(2, result.updatedTrack.level)

        @Suppress("UNCHECKED_CAST")
        val mutableAttempt = result.crossedLevels as MutableList<Int>
        var threw = false
        try {
            mutableAttempt.add(99)
        } catch (_: UnsupportedOperationException) {
            threw = true
        }
        assertTrue("Expected crossedLevels to be unmodifiable", threw)
    }

    // --- Validation, Overflow & Full Span ---

    @Test(expected = IllegalArgumentException::class)
    fun negativeGrant_isRejected() {
        ProgressionTrack.newCharacter().grantXp(-1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeRestore_isRejected() {
        ProgressionTrack.restore(-1L)
    }

    @Test
    fun longMaxValueGrant_safelyReachesCapWithoutOverflow() {
        val before = ProgressionTrack.restore(100_000L)
        val result = before.grantXp(Long.MAX_VALUE)

        val expectedAccepted = ExperienceCurve.MAX_XP_UNITS - 100_000L
        assertEquals(ExperienceCurve.MAX_XP_UNITS, result.updatedTrack.totalXpUnits)
        assertEquals(50, result.updatedTrack.level)
        assertEquals(expectedAccepted, result.acceptedXpUnits)
        assertEquals(Long.MAX_VALUE - expectedAccepted, result.discardedXpUnits)
        assertEquals((2..50).toList(), result.crossedLevels)
    }

    @Test
    fun singleGrantFromZero_crossesEveryLevelThroughFifty() {
        val result = ProgressionTrack.newCharacter().grantXp(ExperienceCurve.MAX_XP_UNITS)

        assertEquals(0, result.previousLevel)
        assertEquals(50, result.newLevel)
        assertEquals(50, result.levelsGained)
        assertEquals((1..50).toList(), result.crossedLevels)
        assertEquals(ExperienceCurve.MAX_XP_UNITS, result.acceptedXpUnits)
        assertEquals(0L, result.discardedXpUnits)
    }

    // --- Mastery & Ascension Helpers ---

    @Test
    fun elementalMasteryAndAscension_boundariesMatchSpecification() {
        assertFalse(ElementalMastery.isMastered(0))
        assertEquals(0, ElementalMastery.ascensionRank(0))

        assertFalse(ElementalMastery.isMastered(39))
        assertEquals(0, ElementalMastery.ascensionRank(39))

        assertTrue(ElementalMastery.isMastered(40))
        assertEquals(0, ElementalMastery.ascensionRank(40))

        assertTrue(ElementalMastery.isMastered(41))
        assertEquals(1, ElementalMastery.ascensionRank(41))

        assertTrue(ElementalMastery.isMastered(50))
        assertEquals(10, ElementalMastery.ascensionRank(50))
    }

    // --- Fractional Accumulation, Additivity & Calculator Interop ---

    @Test
    fun fractionalXpSurvivesMultipleGrants_andSplittingMatchesSingleGrant() {
        val splitResult = ProgressionTrack.newCharacter()
            .grantXp(333L).updatedTrack
            .grantXp(333L).updatedTrack
            .grantXp(334L).updatedTrack
            .grantXp(99_000L).updatedTrack

        val singleResult = ProgressionTrack.newCharacter().grantXp(100_000L).updatedTrack

        assertEquals(100_000L, splitResult.totalXpUnits)
        assertEquals(singleResult, splitResult)
        assertEquals(singleResult.level, splitResult.level)
    }

    @Test
    fun experienceRewardCalculatorOutputsApplyIndependentlyToTracks() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 3, hpAfter = 2)
            .record(ElementType.NEUTRAL, hpBefore = 2, hpAfter = 0)

        val reward = ExperienceRewardCalculator.calculate(
            baseXp = 1L,
            enemyLevel = 1,
            damageLedger = ledger
        ) { element ->
            if (element == ElementType.FIRE) LearningRelationship.ADVANTAGEOUS
            else LearningRelationship.ORDINARY
        }

        val charTrack = ProgressionTrack.newCharacter().grantXp(reward.characterXpUnits).updatedTrack
        val fireTrack = ProgressionTrack.newUnlockedElement()
            .grantXp(reward.elementXpUnitsOf(ElementType.FIRE)).updatedTrack
        val neutralTrack = ProgressionTrack.newUnlockedElement()
            .grantXp(reward.elementXpUnitsOf(ElementType.NEUTRAL)).updatedTrack
        val waterTrack = ProgressionTrack.newUnlockedElement()
            .grantXp(reward.elementXpUnitsOf(ElementType.WATER)).updatedTrack

        assertEquals(1_000L, charTrack.totalXpUnits)
        assertEquals(0, charTrack.level)

        assertEquals(100_667L, fireTrack.totalXpUnits)
        assertEquals(1, fireTrack.level)

        assertEquals(100_667L, neutralTrack.totalXpUnits)
        assertEquals(1, neutralTrack.level)

        assertEquals(100_000L, waterTrack.totalXpUnits)
        assertEquals(1, waterTrack.level)
    }
}
