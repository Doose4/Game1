package com.example

import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.CharacterTrainingPolicy
import com.example.game.progression.CharacterTrainingRanks
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CharacterTrainingTest {

    // --- Required Test Cases (1 through 10) ---

    @Test
    fun test1_emptyState_hasZeroCountersRanksAndFullSharedCapacity() {
        val training = CharacterTraining.empty()

        for (stat in TrainingStat.entries) {
            assertEquals(0L, training.rawPointsOf(stat))
            assertEquals(0L, training.completedRanksOf(stat))
            assertEquals(0L, training.partialPointsOf(stat))
            assertEquals(128L, training.remainingIndividualCapacity(stat))
            assertEquals(128L, training.remainingGrantCapacity(stat))
        }
        assertEquals(0L, training.totalRawPoints)
        assertEquals(0L, training.totalCompletedRanks)
        assertEquals(256L, training.remainingSharedCapacity)
        assertEquals(CharacterTrainingRanks.NONE, training.toCharacterTrainingRanks())
    }

    @Test
    fun test2_partialAccumulation_completesRankOnFourthPoint() {
        val first = CharacterTraining.empty().grant(TrainingStat.DEFENSE, 3L)
        assertEquals(3L, first.updatedTraining.rawPointsOf(TrainingStat.DEFENSE))
        assertEquals(0L, first.updatedTraining.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(3L, first.updatedTraining.partialPointsOf(TrainingStat.DEFENSE))
        assertEquals(0L, first.ranksGained)

        val second = first.updatedTraining.grant(TrainingStat.DEFENSE, 1L)
        assertEquals(4L, second.updatedTraining.rawPointsOf(TrainingStat.DEFENSE))
        assertEquals(1L, second.updatedTraining.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(0L, second.updatedTraining.partialPointsOf(TrainingStat.DEFENSE))
        assertEquals(0L, second.previousRank)
        assertEquals(1L, second.updatedRank)
        assertEquals(1L, second.ranksGained)
    }

    @Test
    fun test3_multipleRanksFromSingleGrant() {
        val result = CharacterTraining.empty().grant(TrainingStat.CLOSE_ATTACK, 19L)

        assertEquals(19L, result.updatedTraining.rawPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(4L, result.updatedTraining.completedRanksOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(3L, result.updatedTraining.partialPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(4L, result.ranksGained)
    }

    @Test
    fun test4_individualLimit_capsAcceptedPointsAndLeavesOtherStatsUnchanged() {
        val start = CharacterTraining.restore(
            maxHpPoints = 0L,
            defensePoints = 127L,
            closeAttackPoints = 0L,
            farAttackPoints = 0L
        )
        val result = start.grant(TrainingStat.DEFENSE, 10L)

        assertEquals(1L, result.acceptedPoints)
        assertEquals(9L, result.discardedPoints)
        assertEquals(128L, result.updatedTraining.rawPointsOf(TrainingStat.DEFENSE))
        assertEquals(32L, result.updatedTraining.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.MAX_HP))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.FAR_ATTACK))
    }

    @Test
    fun test5_sharedLimit_capsAcceptedPointsAcrossStats() {
        val start = CharacterTraining.restore(
            maxHpPoints = 100L,
            defensePoints = 100L,
            closeAttackPoints = 40L,
            farAttackPoints = 15L
        )
        assertEquals(255L, start.totalRawPoints)

        val result = start.grant(TrainingStat.FAR_ATTACK, 10L)

        assertEquals(1L, result.acceptedPoints)
        assertEquals(9L, result.discardedPoints)
        assertEquals(16L, result.updatedTraining.rawPointsOf(TrainingStat.FAR_ATTACK))
        assertEquals(256L, result.updatedTraining.totalRawPoints)
        assertEquals(0L, result.updatedTraining.remainingSharedCapacity)
    }

    @Test
    fun test6_noRedistributionWhenTargetStatIsFull() {
        val start = CharacterTraining.restore(
            maxHpPoints = 128L,
            defensePoints = 0L,
            closeAttackPoints = 0L,
            farAttackPoints = 0L
        )
        val result = start.grant(TrainingStat.MAX_HP, 20L)

        assertEquals(0L, result.acceptedPoints)
        assertEquals(20L, result.discardedPoints)
        assertEquals(128L, result.updatedTraining.rawPointsOf(TrainingStat.MAX_HP))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.DEFENSE))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(0L, result.updatedTraining.rawPointsOf(TrainingStat.FAR_ATTACK))
    }

    @Test
    fun test7_maximumTraining_discardsAllAdditionalRewards() {
        val start = CharacterTraining.restore(
            maxHpPoints = 128L,
            defensePoints = 128L,
            closeAttackPoints = 0L,
            farAttackPoints = 0L
        )
        assertEquals(256L, start.totalRawPoints)
        assertEquals(
            CharacterTrainingRanks(maxHpRanks = 32L, defenseRanks = 32L, closeAttackRanks = 0L, farAttackRanks = 0L),
            start.toCharacterTrainingRanks()
        )

        for (stat in TrainingStat.entries) {
            val result = start.grant(stat, 15L)
            assertEquals(0L, result.acceptedPoints)
            assertEquals(15L, result.discardedPoints)
            assertSame(start, result.updatedTraining)
        }
    }

    @Test
    fun test8_balancedMaximum_integratesWithCharacterStatsCalculatorAtLevel50() {
        val training = CharacterTraining.restore(
            maxHpPoints = 64L,
            defensePoints = 64L,
            closeAttackPoints = 64L,
            farAttackPoints = 64L
        )

        assertEquals(16L, training.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(16L, training.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(16L, training.completedRanksOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(16L, training.completedRanksOf(TrainingStat.FAR_ATTACK))
        assertEquals(64L, training.totalCompletedRanks)
        assertEquals(0L, training.remainingSharedCapacity)

        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 50,
            trainingRanks = training.toCharacterTrainingRanks()
        )
        assertEquals(24_360L, stats.maxHpHundredths)
        assertEquals("243.60", stats.maxHpFormatted)
        assertEquals(244L, stats.provisionalMaxHpWhole)
        assertEquals(20_160L, stats.defenseHundredths)
        assertEquals("201.60", stats.defenseFormatted)
        assertEquals(20_160L, stats.closeAttackHundredths)
        assertEquals("201.60", stats.closeAttackFormatted)
        assertEquals(20_160L, stats.farAttackHundredths)
        assertEquals("201.60", stats.farAttackFormatted)
    }

    @Test
    fun test9_partialRanksAtSharedCapacity_arePreservedWithoutRedistributionOrRounding() {
        val training = CharacterTraining.restore(
            maxHpPoints = 63L,
            defensePoints = 63L,
            closeAttackPoints = 63L,
            farAttackPoints = 67L
        )

        assertEquals(256L, training.totalRawPoints)
        assertEquals(15L, training.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(15L, training.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(15L, training.completedRanksOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(16L, training.completedRanksOf(TrainingStat.FAR_ATTACK))
        assertEquals(61L, training.totalCompletedRanks)

        assertEquals(3L, training.partialPointsOf(TrainingStat.MAX_HP))
        assertEquals(3L, training.partialPointsOf(TrainingStat.DEFENSE))
        assertEquals(3L, training.partialPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(3L, training.partialPointsOf(TrainingStat.FAR_ATTACK))
    }

    @Test
    fun test10_immediateApplication_updatesStatsWithoutLevelingOrChangingXp() {
        val characterTrack = ProgressionTrack.newCharacter().grantXp(1_500_000L).updatedTrack
        assertEquals(5, characterTrack.level)

        val beforeTraining = CharacterTraining.empty()
        val beforeStats = CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = beforeTraining.toCharacterTrainingRanks()
        )
        assertEquals(2_400L, beforeStats.defenseHundredths)
        assertEquals("24.00", beforeStats.defenseFormatted)

        val grant = beforeTraining.grant(TrainingStat.DEFENSE, 4L)
        assertEquals(1L, grant.updatedTraining.completedRanksOf(TrainingStat.DEFENSE))

        val afterStats = CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = grant.updatedTraining.toCharacterTrainingRanks()
        )
        assertEquals(2_430L, afterStats.defenseHundredths)
        assertEquals("24.30", afterStats.defenseFormatted)
        assertEquals(1_500_000L, characterTrack.totalXpUnits)
        assertEquals(5, characterTrack.level)
    }

    // --- Additional Tests ---

    @Test
    fun zeroGrant_isSafeAndLeavesStateUnchanged() {
        val start = CharacterTraining.restore(10L, 20L, 30L, 40L)
        val result = start.grant(TrainingStat.MAX_HP, 0L)

        assertSame(start, result.updatedTraining)
        assertEquals(0L, result.requestedPoints)
        assertEquals(0L, result.acceptedPoints)
        assertEquals(0L, result.discardedPoints)
        assertEquals(0L, result.ranksGained)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeGrant_isRejected() {
        CharacterTraining.empty().grant(TrainingStat.MAX_HP, -1L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsNegativeCounter() {
        CharacterTraining.restore(-1L, 0L, 0L, 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsCounterAboveIndividualLimit() {
        CharacterTraining.restore(129L, 0L, 0L, 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsCombinedTotalAboveSharedLimit() {
        CharacterTraining.restore(100L, 100L, 50L, 7L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsOverflowingCombinedTotalWithoutWrapping() {
        val hugePolicy = CharacterTrainingPolicy(
            rawPointsPerRank = 4L,
            maxRawPointsPerStat = Long.MAX_VALUE,
            maxCombinedRawPoints = Long.MAX_VALUE
        )
        CharacterTraining.restore(
            maxHpPoints = Long.MAX_VALUE,
            defensePoints = Long.MAX_VALUE,
            closeAttackPoints = 0L,
            farAttackPoints = 0L,
            policy = hugePolicy
        )
    }

    @Test
    fun validRestore_preservesPartialProgressAndPreviousInstancesStayImmutable() {
        val original = CharacterTraining.restore(3L, 7L, 11L, 15L)
        val grant = original.grant(TrainingStat.MAX_HP, 2L)

        assertEquals(3L, original.rawPointsOf(TrainingStat.MAX_HP))
        assertEquals(0L, original.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(3L, original.partialPointsOf(TrainingStat.MAX_HP))

        assertEquals(5L, grant.updatedTraining.rawPointsOf(TrainingStat.MAX_HP))
        assertEquals(1L, grant.updatedTraining.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(1L, grant.updatedTraining.partialPointsOf(TrainingStat.MAX_HP))
        assertEquals(7L, grant.updatedTraining.rawPointsOf(TrainingStat.DEFENSE))
    }

    @Test
    fun veryLargeGrant_cannotOverflowAndRespectsCapacity() {
        val start = CharacterTraining.restore(100L, 50L, 50L, 50L)
        val result = start.grant(TrainingStat.MAX_HP, Long.MAX_VALUE)

        // Individual remaining = 28, shared remaining = 6 -> accepted = 6.
        assertEquals(6L, result.acceptedPoints)
        assertEquals(Long.MAX_VALUE - 6L, result.discardedPoints)
        assertEquals(106L, result.updatedTraining.rawPointsOf(TrainingStat.MAX_HP))
        assertEquals(256L, result.updatedTraining.totalRawPoints)
    }

    @Test
    fun alternatePolicy_derivesRankLimitsFromRawConfiguration() {
        val customPolicy = CharacterTrainingPolicy(
            rawPointsPerRank = 5L,
            maxRawPointsPerStat = 50L,
            maxCombinedRawPoints = 100L
        )
        assertEquals(10L, customPolicy.maxRanksPerStat)
        assertEquals(20L, customPolicy.maxCombinedRanks)

        val training = CharacterTraining.empty(customPolicy)
            .grant(TrainingStat.CLOSE_ATTACK, 23L).updatedTraining

        assertEquals(4L, training.completedRanksOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(3L, training.partialPointsOf(TrainingStat.CLOSE_ATTACK))
        assertEquals(27L, training.remainingIndividualCapacity(TrainingStat.CLOSE_ATTACK))
        assertEquals(77L, training.remainingSharedCapacity)
    }

    @Test(expected = IllegalArgumentException::class)
    fun policyRejectsZeroRawPointsPerRank() {
        CharacterTrainingPolicy(rawPointsPerRank = 0L)
    }

    @Test
    fun trainingWorksAtCharacterLevel50_andIsDeterministic() {
        val maxCharacter = ProgressionTrack.restore(127_500_000L)
        assertEquals(50, maxCharacter.level)

        val first = CharacterTraining.empty().grant(TrainingStat.FAR_ATTACK, 16L)
        val second = CharacterTraining.empty().grant(TrainingStat.FAR_ATTACK, 16L)

        assertEquals(first, second)
        assertEquals(4L, first.updatedTraining.completedRanksOf(TrainingStat.FAR_ATTACK))
        assertEquals(127_500_000L, maxCharacter.totalXpUnits)
    }
}
