package com.example

import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterLevelUpResolver
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.CharacterTrainingRanks
import com.example.game.progression.PermanentCharacterStats
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterLevelUpResolverTest {

    // --- Test 1: Starting baseline ---

    @Test
    fun test1_startingBaseline_snapshotPreservesDefaultLevel0Stats() {
        val startStats = CharacterStatsCalculator.calculate(0)
        val snapshot = CharacterLevelUpSnapshot.fromStats(startStats)

        assertEquals(0, snapshot.characterLevel)
        assertEquals(10L, snapshot.maxHpWhole)
        assertEquals(1_000L, snapshot.maxHpHundredths)
        assertEquals(800L, snapshot.defenseHundredths)
        assertEquals(800L, snapshot.closeAttackHundredths)
        assertEquals(800L, snapshot.farAttackHundredths)
        assertEquals(startStats, snapshot.stats)
    }

    // --- Test 2: Ordinary level-up ---

    @Test
    fun test2_ordinaryLevelUp_level0ToLevel1() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(0))
        val finalStats = CharacterStatsCalculator.calculate(1)

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = finalStats,
            currentHp = 5L
        )

        assertTrue(resolution.didAdvanceLevel)
        assertEquals(1, resolution.levelsGained)
        assertEquals(8L, resolution.requestedHealing)
        assertEquals(8L, resolution.actualHealingApplied)
        assertEquals(13L, resolution.updatedCurrentHp)
        assertEquals(1, resolution.updatedSnapshot.characterLevel)
        assertEquals(14L, resolution.updatedSnapshot.maxHpWhole)

        val summary = resolution.statGainSummary
        assertNotNull(summary)
        assertEquals(0, summary!!.previousLevel)
        assertEquals(1, summary.newLevel)
        assertEquals(1, summary.levelsGained)
        assertEquals(4L, summary.maxHpWholeGain)
        assertEquals(320L, summary.defenseGainHundredths)
        assertEquals(320L, summary.closeAttackGainHundredths)
        assertEquals(320L, summary.farAttackGainHundredths)
    }

    // --- Test 3: Approved Game Design healing example ---

    @Test
    fun test3_approvedHealingExample_previous100Training109Final113Current65() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(
            syntheticStats(level = 10, maxHpHundredths = 10_000L) // 100
        )
        val afterTrainingStats = syntheticStats(level = 10, maxHpHundredths = 10_900L) // 109
        val trainingOnly = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = afterTrainingStats,
            currentHp = 65L
        )
        assertFalse(trainingOnly.didAdvanceLevel)
        assertSame(prevSnapshot, trainingOnly.updatedSnapshot)
        assertEquals(65L, trainingOnly.updatedCurrentHp)

        val finalLevelUpStats = syntheticStats(level = 11, maxHpHundredths = 11_300L) // 113
        val levelUp = CharacterLevelUpResolver.resolve(
            previousSnapshot = trainingOnly.updatedSnapshot,
            finalPermanentStats = finalLevelUpStats,
            currentHp = trainingOnly.updatedCurrentHp
        )

        assertEquals(13L, levelUp.statGainSummary!!.maxHpWholeGain)
        assertEquals(26L, levelUp.requestedHealing)
        assertEquals(26L, levelUp.actualHealingApplied)
        assertEquals(91L, levelUp.updatedCurrentHp)
    }

    // --- Test 4: Training without advancement ---

    @Test
    fun test4_trainingWithoutAdvancement_grantsNoHealingAndRetainsSnapshot() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(5))
        val trained = CharacterTraining.empty().grant(TrainingStat.MAX_HP, 40L).updatedTraining // 10 ranks
        val sameLevelTrainedStats = CharacterStatsCalculator.calculate(
            characterLevel = 5,
            trainingRanks = trained.toCharacterTrainingRanks()
        )
        assertTrue(sameLevelTrainedStats.maxHpWhole > prevSnapshot.maxHpWhole)

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = sameLevelTrainedStats,
            currentHp = 20L
        )

        assertFalse(resolution.didAdvanceLevel)
        assertEquals(0, resolution.levelsGained)
        assertEquals(20L, resolution.updatedCurrentHp)
        assertEquals(0L, resolution.requestedHealing)
        assertEquals(0L, resolution.actualHealingApplied)
        assertNull(resolution.statGainSummary)
        assertSame(prevSnapshot, resolution.updatedSnapshot)
    }

    // --- Test 5: Training included exactly once in later level-up ---

    @Test
    fun test5_trainingIncludedOnceInLaterLevelUp() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(5))
        val trained = CharacterTraining.empty().grant(TrainingStat.MAX_HP, 40L).updatedTraining // 10 ranks
        val trainedLevel5 = CharacterStatsCalculator.calculate(5, trained.toCharacterTrainingRanks())

        val trainingStep = CharacterLevelUpResolver.resolve(prevSnapshot, trainedLevel5, currentHp = 10L)
        assertSame(prevSnapshot, trainingStep.updatedSnapshot)

        val trainedLevel6 = CharacterStatsCalculator.calculate(6, trained.toCharacterTrainingRanks())
        val expectedGain = trainedLevel6.maxHpWhole - prevSnapshot.maxHpWhole // 37 - 30 = 7
        assertEquals(37L, trainedLevel6.maxHpWhole)
        assertEquals(30L, prevSnapshot.maxHpWhole)
        assertEquals(7L, expectedGain)

        val levelUpStep = CharacterLevelUpResolver.resolve(
            previousSnapshot = trainingStep.updatedSnapshot,
            finalPermanentStats = trainedLevel6,
            currentHp = trainingStep.updatedCurrentHp
        )
        assertEquals(expectedGain, levelUpStep.statGainSummary!!.maxHpWholeGain)
        assertEquals(expectedGain * 2L, levelUpStep.requestedHealing)
        assertEquals(expectedGain * 2L, levelUpStep.actualHealingApplied)
        assertEquals(10L + expectedGain * 2L, levelUpStep.updatedCurrentHp)
    }

    // --- Test 6: Charm growth included in later level-up without full heal ---

    @Test
    fun test6_charmGrowthIncludedInLaterLevelUp_withoutFullHealing() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(5))
        val charms = CharacterCharmBonuses(
            maxHpBonus = 1L,
            defenseBonus = 2L,
            closeAttackBonus = 1L,
            farAttackBonus = 1L
        )
        val charmOnlyLevel5 = CharacterStatsCalculator.calculate(5, charmBonuses = charms)
        val charmOnlyStep = CharacterLevelUpResolver.resolve(prevSnapshot, charmOnlyLevel5, currentHp = 5L)
        assertNull(charmOnlyStep.statGainSummary)
        assertSame(prevSnapshot, charmOnlyStep.updatedSnapshot)
        assertEquals(5L, charmOnlyStep.updatedCurrentHp)

        val level6WithCharms = CharacterStatsCalculator.calculate(6, charmBonuses = charms)
        // Level 6 growthPercent = 34. HP = (100 + 1) * 34 = 3434 -> 34 whole (gain 4 vs L5 base 30).
        // Def = 82 * 34 = 2788 (gain 388 vs 2400).
        val levelUpStep = CharacterLevelUpResolver.resolve(
            previousSnapshot = charmOnlyStep.updatedSnapshot,
            finalPermanentStats = level6WithCharms,
            currentHp = 5L
        )

        assertEquals(4L, levelUpStep.statGainSummary!!.maxHpWholeGain)
        assertEquals(388L, levelUpStep.statGainSummary.defenseGainHundredths)
        assertEquals(8L, levelUpStep.requestedHealing)
        assertEquals(8L, levelUpStep.actualHealingApplied)
        assertEquals(13L, levelUpStep.updatedCurrentHp) // Not full-healed to 34
    }

    // --- Test 7: Maximum HP cap ---

    @Test
    fun test7_healingIsCappedAtFinalMaxHp() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(syntheticStats(level = 10, maxHpHundredths = 10_000L))
        val finalStats = syntheticStats(level = 11, maxHpHundredths = 11_000L)

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = finalStats,
            currentHp = 99L
        )

        assertEquals(10L, resolution.statGainSummary!!.maxHpWholeGain)
        assertEquals(20L, resolution.requestedHealing)
        assertEquals(11L, resolution.actualHealingApplied)
        assertEquals(110L, resolution.updatedCurrentHp)
    }

    // --- Test 8: Defeated character ---

    @Test
    fun test8_defeatedCharacter_neverRevivesButAdvancesSnapshotAndSummary() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(0))
        val finalStats = CharacterStatsCalculator.calculate(1)

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = finalStats,
            currentHp = 0L
        )

        assertEquals(0L, resolution.updatedCurrentHp)
        assertEquals(0L, resolution.actualHealingApplied)
        assertEquals(8L, resolution.requestedHealing)
        assertEquals(1, resolution.updatedSnapshot.characterLevel)
        assertEquals(14L, resolution.updatedSnapshot.maxHpWhole)
        assertEquals(4L, resolution.statGainSummary!!.maxHpWholeGain)
    }

    // --- Test 9: Multiple levels from one reward ---

    @Test
    fun test9_multipleLevelsFromOneReward_usesProgressionTrackAndSingleSummary() {
        val startTrack = ProgressionTrack.newCharacter()
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(
            CharacterStatsCalculator.calculate(startTrack.level)
        )

        val updatedTrack = startTrack.grantXp(600_000L).updatedTrack // exact level 3
        assertEquals(3, updatedTrack.level)
        val finalStats = CharacterStatsCalculator.calculate(updatedTrack.level)

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = finalStats,
            currentHp = 4L
        )

        assertEquals(3, resolution.levelsGained)
        assertEquals(12L, resolution.statGainSummary!!.maxHpWholeGain)
        assertEquals(24L, resolution.requestedHealing)
        assertEquals(18L, resolution.actualHealingApplied)
        assertEquals(22L, resolution.updatedCurrentHp)
        assertEquals(0, resolution.statGainSummary.previousLevel)
        assertEquals(3, resolution.statGainSummary.newLevel)
        assertEquals(3, resolution.statGainSummary.levelsGained)
    }

    // --- Test 10: Duplicate resolution protection ---

    @Test
    fun test10_duplicateResolution_neverGrantsSecondHealingOrSummary() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(0))
        val finalStats = CharacterStatsCalculator.calculate(1)

        val first = CharacterLevelUpResolver.resolve(prevSnapshot, finalStats, currentHp = 5L)
        val second = CharacterLevelUpResolver.resolve(
            previousSnapshot = first.updatedSnapshot,
            finalPermanentStats = finalStats,
            currentHp = first.updatedCurrentHp
        )

        assertFalse(second.didAdvanceLevel)
        assertEquals(0, second.levelsGained)
        assertEquals(0L, second.requestedHealing)
        assertEquals(0L, second.actualHealingApplied)
        assertEquals(first.updatedCurrentHp, second.updatedCurrentHp)
        assertNull(second.statGainSummary)
        assertSame(first.updatedSnapshot, second.updatedSnapshot)
    }

    // --- Test 11: Fractional permanent stat gains ---

    @Test
    fun test11_fractionalPermanentStatGains_preserveExactHundredths() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(5))
        val finalStats = CharacterStatsCalculator.calculate(
            characterLevel = 6,
            trainingRanks = CharacterTrainingRanks(
                defenseRanks = 1L,
                closeAttackRanks = 2L,
                farAttackRanks = 3L
            ),
            charmBonuses = CharacterCharmBonuses(
                defenseBonus = 2L,
                closeAttackBonus = 1L,
                farAttackBonus = 4L
            )
        )
        // L5 base (growth 30): Def/Close/Far = 2400.
        // L6 (growth 34):
        //   Def = (80+1+2)*34 = 83*34 = 2822 -> gain 422
        //   Close = (80+2+1)*34 = 83*34 = 2822 -> gain 422
        //   Far = (80+3+4)*34 = 87*34 = 2958 -> gain 558
        val resolution = CharacterLevelUpResolver.resolve(prevSnapshot, finalStats, currentHp = 10L)
        val summary = resolution.statGainSummary!!

        assertEquals(422L, summary.defenseGainHundredths)
        assertEquals(422L, summary.closeAttackGainHundredths)
        assertEquals(558L, summary.farAttackGainHundredths)
    }

    // --- Test 12: Maximum HP rounding boundaries ---

    @Test
    fun test12_maxHpGainSubtractsIndividuallyResolvedWholeValues() {
        // 10.49 -> 10, 11.50 -> 12. Resolved difference = 2 (rounding 1.01 would give 1).
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(
            syntheticStats(level = 1, maxHpHundredths = 1_049L)
        )
        val finalStats = syntheticStats(level = 2, maxHpHundredths = 1_150L)

        val resolution = CharacterLevelUpResolver.resolve(prevSnapshot, finalStats, currentHp = 5L)

        assertEquals(10L, prevSnapshot.maxHpWhole)
        assertEquals(12L, finalStats.maxHpWhole)
        assertEquals(2L, resolution.statGainSummary!!.maxHpWholeGain)
        assertEquals(4L, resolution.requestedHealing)
        assertEquals(4L, resolution.actualHealingApplied)
        assertEquals(9L, resolution.updatedCurrentHp)
    }

    // --- Test 13: Maximum character level ---

    @Test
    fun test13_maxCharacterLevel50_cannotRepeatedlyHeal() {
        val level50Snapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(50))
        val level50Stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            charmBonuses = CharacterCharmBonuses(maxHpBonus = 16L)
        )

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = level50Snapshot,
            finalPermanentStats = level50Stats,
            currentHp = 100L
        )

        assertFalse(resolution.didAdvanceLevel)
        assertEquals(0L, resolution.actualHealingApplied)
        assertEquals(100L, resolution.updatedCurrentHp)
        assertNull(resolution.statGainSummary)
        assertSame(level50Snapshot, resolution.updatedSnapshot)
    }

    // --- Test 14: Invalid inputs & overflow protection ---

    @Test(expected = IllegalArgumentException::class)
    fun test14a_negativeCurrentHp_isRejected() {
        val snapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(0))
        CharacterLevelUpResolver.resolve(snapshot, CharacterStatsCalculator.calculate(1), currentHp = -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test14b_backwardLevelTransition_isRejected() {
        val level5Snapshot = CharacterLevelUpSnapshot.fromStats(CharacterStatsCalculator.calculate(5))
        CharacterLevelUpResolver.resolve(
            previousSnapshot = level5Snapshot,
            finalPermanentStats = CharacterStatsCalculator.calculate(4),
            currentHp = 10L
        )
    }

    @Test(expected = ArithmeticException::class)
    fun test14c_uncappedHealingAdditionOverflow_throwsArithmeticException() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(syntheticStats(level = 0, maxHpHundredths = 100L))
        val finalStats = syntheticStats(level = 1, maxHpHundredths = 10_000L)
        CharacterLevelUpResolver.resolve(
            previousSnapshot = prevSnapshot,
            finalPermanentStats = finalStats,
            currentHp = Long.MAX_VALUE
        )
    }

    @Test
    fun test14d_currentHpAboveFinalMaxOnAdvancement_capsWithoutNegativeHealing() {
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(syntheticStats(level = 1, maxHpHundredths = 5_000L))
        val finalStats = syntheticStats(level = 2, maxHpHundredths = 4_000L)

        val resolution = CharacterLevelUpResolver.resolve(prevSnapshot, finalStats, currentHp = 45L)
        assertEquals(40L, resolution.updatedCurrentHp)
        assertEquals(0L, resolution.requestedHealing)
        assertEquals(0L, resolution.actualHealingApplied)
        assertEquals(-10L, resolution.statGainSummary!!.maxHpWholeGain)
    }

    // --- Test 15: Immutability ---

    @Test
    fun test15_inputsRemainUnchangedAfterResolution() {
        val track = ProgressionTrack.newCharacter()
        val training = CharacterTraining.empty().grant(TrainingStat.DEFENSE, 4L).updatedTraining
        val charms = CharacterCharmBonuses(closeAttackBonus = 3L)
        val prevStats = CharacterStatsCalculator.calculate(track.level, training.toCharacterTrainingRanks(), charmBonuses = charms)
        val prevSnapshot = CharacterLevelUpSnapshot.fromStats(prevStats)

        val nextTrack = track.grantXp(100_000L).updatedTrack
        val nextStats = CharacterStatsCalculator.calculate(nextTrack.level, training.toCharacterTrainingRanks(), charmBonuses = charms)

        val resolution = CharacterLevelUpResolver.resolve(prevSnapshot, nextStats, currentHp = 5L)

        assertEquals(0, track.level)
        assertEquals(0L, track.totalXpUnits)
        assertEquals(4L, training.defensePoints)
        assertEquals(3L, charms.closeAttackBonus)
        assertEquals(0, prevSnapshot.characterLevel)
        assertEquals(10L, prevSnapshot.maxHpWhole)
        assertEquals(1, resolution.updatedSnapshot.characterLevel)
    }

    private fun syntheticStats(
        level: Int,
        maxHpHundredths: Long,
        defenseHundredths: Long = 800L,
        closeAttackHundredths: Long = 800L,
        farAttackHundredths: Long = 800L
    ): PermanentCharacterStats = PermanentCharacterStats(
        characterLevel = level,
        growthPercent = 10L + 4L * level,
        maxHpHundredths = maxHpHundredths,
        defenseHundredths = defenseHundredths,
        closeAttackHundredths = closeAttackHundredths,
        farAttackHundredths = farAttackHundredths
    )
}
