package com.example

import com.example.game.ElementType
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterLevelUpResolution
import com.example.game.progression.CharacterLevelUpResolver
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterStatsConfig
import com.example.game.progression.CharacterTraining
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import com.example.game.progression.PermanentCharacterStats
import com.example.game.progression.PermanentStatGainSummary
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM integration simulation verifying that the six Gate A2.1 progression
 * components cooperate deterministically across the approved opening sequence.
 *
 * Provisional test-local fixtures (NOT approved production enemy balance):
 * - Ordinary enemy (13.1.2, 13.1.3): baseXp = 10, level = 1, maxHp = 20
 * - Opening Wolf (13.1.4): baseXp = 80, level = 1, maxHp = 40
 * - Hit sequences, training drops, learning relationship overrides, and current HP
 *   values prior to each reward are test-local simulation inputs.
 */
class OpeningProgressionIntegrationTest {

    private data class EncounterFixture(
        val id: String,
        val baseXp: Long,
        val enemyLevel: Int,
        val hits: List<Pair<Int, Int>>, // (hpBefore, hpAfter)
        val trainingStat: TrainingStat? = null,
        val trainingPoints: Long = 0L
    )

    private data class SimulationState(
        val characterTrack: ProgressionTrack,
        val neutralTrack: ProgressionTrack,
        val training: CharacterTraining,
        val currentStats: PermanentCharacterStats,
        val levelUpSnapshot: CharacterLevelUpSnapshot,
        val currentHp: Long,
        val summaries: List<PermanentStatGainSummary>,
        val lastResolution: CharacterLevelUpResolution? = null
    )

    private fun initialState(): SimulationState {
        val characterTrack = ProgressionTrack.newCharacter()
        val neutralTrack = ProgressionTrack.newUnlockedElement()
        val training = CharacterTraining.empty()
        val startStats = CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = training.toCharacterTrainingRanks(),
            config = CharacterStatsConfig.DEFAULT,
            charmBonuses = CharacterCharmBonuses.NONE
        )
        val snapshot = CharacterLevelUpSnapshot.fromStats(startStats)
        return SimulationState(
            characterTrack = characterTrack,
            neutralTrack = neutralTrack,
            training = training,
            currentStats = startStats,
            levelUpSnapshot = snapshot,
            currentHp = startStats.maxHpWhole,
            summaries = emptyList()
        )
    }

    /**
     * Executes the approved 8-step reward application contract using ONLY the
     * existing production APIs without duplicating formulas.
     */
    private fun settleDefeat(
        state: SimulationState,
        fixture: EncounterFixture,
        hpBeforeReward: Long = state.currentHp,
        relationshipFor: (ElementType) -> LearningRelationship = { LearningRelationship.ORDINARY }
    ): SimulationState {
        // 1. Fresh ledger per enemy: record actual HP removed.
        var ledger = EnemyDamageLedger.empty()
        for ((hpBefore, hpAfter) in fixture.hits) {
            ledger = ledger.record(ElementType.NEUTRAL, hpBefore = hpBefore, hpAfter = hpAfter)
        }

        // 2. Calculate XP reward from ledger.
        val reward = ExperienceRewardCalculator.calculate(
            baseXp = fixture.baseXp,
            enemyLevel = fixture.enemyLevel,
            damageLedger = ledger,
            learningRelationshipFor = relationshipFor
        )

        // 3. Apply character XP.
        val nextCharacterTrack = state.characterTrack.grantXp(reward.characterXpUnits).updatedTrack

        // 4. Apply Neutral elemental XP independently.
        val nextNeutralTrack = state.neutralTrack
            .grantXp(reward.elementXpUnitsOf(ElementType.NEUTRAL))
            .updatedTrack

        // 5. Apply monster-earned training grant, if any.
        val nextTraining = if (fixture.trainingStat != null && fixture.trainingPoints > 0L) {
            state.training.grant(fixture.trainingStat, fixture.trainingPoints).updatedTraining
        } else {
            state.training
        }

        // 6. Recompute final permanent character statistics (level + updated training).
        val nextStats = CharacterStatsCalculator.calculate(
            characterLevel = nextCharacterTrack.level,
            trainingRanks = nextTraining.toCharacterTrainingRanks(),
            config = CharacterStatsConfig.DEFAULT,
            charmBonuses = CharacterCharmBonuses.NONE
        )

        // 7. Resolve character level-up healing and summary against preceding snapshot.
        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = state.levelUpSnapshot,
            finalPermanentStats = nextStats,
            currentHp = hpBeforeReward
        )

        // 8. Retain updated immutable state.
        val nextSummaries = if (resolution.statGainSummary != null) {
            state.summaries + resolution.statGainSummary
        } else {
            state.summaries
        }

        return SimulationState(
            characterTrack = nextCharacterTrack,
            neutralTrack = nextNeutralTrack,
            training = nextTraining,
            currentStats = nextStats,
            levelUpSnapshot = resolution.updatedSnapshot,
            currentHp = resolution.updatedCurrentHp,
            summaries = nextSummaries,
            lastResolution = resolution
        )
    }

    private fun ordinaryOpeningEncounters(
        trainingStat: TrainingStat? = null,
        trainingPointsPerKill: Long = 0L
    ): List<EncounterFixture> = listOf(
        EncounterFixture(
            id = "13.1.2_ordinary_1",
            baseXp = 10L,
            enemyLevel = 1,
            hits = listOf(20 to 12, 12 to 5, 5 to 0),
            trainingStat = trainingStat,
            trainingPoints = trainingPointsPerKill
        ),
        EncounterFixture(
            id = "13.1.3_ordinary_2",
            baseXp = 10L,
            enemyLevel = 1,
            hits = listOf(20 to 8, 8 to 0),
            trainingStat = trainingStat,
            trainingPoints = trainingPointsPerKill
        ),
        EncounterFixture(
            id = "13.1.3_ordinary_3",
            baseXp = 10L,
            enemyLevel = 1,
            hits = listOf(20 to 8, 8 to 0),
            trainingStat = trainingStat,
            trainingPoints = trainingPointsPerKill
        ),
        EncounterFixture(
            id = "13.1.4_wolf",
            baseXp = 80L,
            enemyLevel = 1,
            hits = listOf(40 to 25, 25 to 10, 10 to 0),
            trainingStat = trainingStat,
            trainingPoints = trainingPointsPerKill
        )
    )

    private fun runSequence(
        start: SimulationState = initialState(),
        encounters: List<EncounterFixture> = ordinaryOpeningEncounters(),
        relationshipFor: (ElementType) -> LearningRelationship = { LearningRelationship.ORDINARY }
    ): SimulationState {
        var state = start
        for (encounter in encounters) {
            state = settleDefeat(state, encounter, relationshipFor = relationshipFor)
        }
        return state
    }

    // --- Test 1: Initial State ---

    @Test
    fun test1_initialState_matchesApprovedDefaults() {
        val state = initialState()

        assertEquals(0, state.characterTrack.level)
        assertEquals(0L, state.characterTrack.totalXpUnits)
        assertEquals(1, state.neutralTrack.level)
        assertEquals(100_000L, state.neutralTrack.totalXpUnits)
        assertEquals(0L, state.training.totalRawPoints)
        assertEquals(0L, state.training.totalCompletedRanks)
        assertEquals(256L, state.training.remainingSharedCapacity)

        assertEquals(1_000L, state.currentStats.maxHpHundredths)
        assertEquals(10L, state.currentStats.maxHpWhole)
        assertEquals(800L, state.currentStats.defenseHundredths)
        assertEquals(800L, state.currentStats.closeAttackHundredths)
        assertEquals(800L, state.currentStats.farAttackHundredths)

        assertEquals(0, state.levelUpSnapshot.characterLevel)
        assertEquals(10L, state.levelUpSnapshot.maxHpWhole)
        assertEquals(800L, state.levelUpSnapshot.defenseHundredths)
        assertEquals(800L, state.levelUpSnapshot.closeAttackHundredths)
        assertEquals(800L, state.levelUpSnapshot.farAttackHundredths)
        assertTrue(state.summaries.isEmpty())
    }

    // --- Test 2: Complete Opening XP Progression ---

    @Test
    fun test2_completeOpeningXpProgression_tracksCumulativeXpLevelsAndSingleSummary() {
        val encounters = ordinaryOpeningEncounters()
        val after1 = settleDefeat(initialState(), encounters[0])
        assertEquals(10_000L, after1.characterTrack.totalXpUnits)
        assertEquals(0, after1.characterTrack.level)
        assertEquals(0, after1.summaries.size)

        val after2 = settleDefeat(after1, encounters[1])
        assertEquals(20_000L, after2.characterTrack.totalXpUnits)
        assertEquals(0, after2.characterTrack.level)
        assertEquals(0, after2.summaries.size)

        val after3 = settleDefeat(after2, encounters[2])
        assertEquals(30_000L, after3.characterTrack.totalXpUnits)
        assertEquals(0, after3.characterTrack.level)
        assertEquals(0, after3.summaries.size)

        val afterWolf = settleDefeat(after3, encounters[3])
        assertEquals(110_000L, afterWolf.characterTrack.totalXpUnits)
        assertEquals(1, afterWolf.characterTrack.level)
        assertEquals(10_000L, afterWolf.characterTrack.xpIntoCurrentLevelUnits)
        assertEquals(1, afterWolf.summaries.size)
        assertEquals(0, afterWolf.summaries[0].previousLevel)
        assertEquals(1, afterWolf.summaries[0].newLevel)
    }

    // --- Test 3: Ordinary Neutral Elemental Progression ---

    @Test
    fun test3_ordinaryNeutralElementalProgression_reaches210XpLevel1() {
        val finalState = runSequence()

        assertEquals(210_000L, finalState.neutralTrack.totalXpUnits)
        assertEquals(1, finalState.neutralTrack.level)
        assertEquals(110_000L, finalState.characterTrack.totalXpUnits)
        assertEquals(1, finalState.characterTrack.level)
    }

    // --- Test 4: Double Neutral Learning ---

    @Test
    fun test4_doubleNeutralLearning_reaches320XpLevel2WithoutExtraCharacterHealing() {
        val encounters = ordinaryOpeningEncounters()
        val after3 = encounters.take(3).fold(initialState()) { acc, encounter ->
            settleDefeat(acc, encounter) {
                ExperienceRewardCalculator.resolveLearningRelationship(isSameElement = true)
            }
        }
        val afterWolf = settleDefeat(
            state = after3,
            fixture = encounters[3],
            hpBeforeReward = 5L
        ) {
            ExperienceRewardCalculator.resolveLearningRelationship(isSameElement = true)
        }

        assertEquals(320_000L, afterWolf.neutralTrack.totalXpUnits)
        assertEquals(2, afterWolf.neutralTrack.level)
        assertEquals(110_000L, afterWolf.characterTrack.totalXpUnits)
        assertEquals(1, afterWolf.characterTrack.level)
        // Healing reflects ONLY character level 0 -> 1 (gain 4 -> heal 8 -> 5 + 8 = 13).
        assertEquals(8L, afterWolf.lastResolution!!.actualHealingApplied)
        assertEquals(13L, afterWolf.currentHp)
    }

    // --- Test 5: Resisted Elemental Learning ---

    @Test
    fun test5_resistedElementalLearning_reaches155XpWithoutSameElementOverride() {
        val finalState = runSequence {
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = false,
                isAdvantageous = false,
                isResisted = true
            )
        }

        assertEquals(155_000L, finalState.neutralTrack.totalXpUnits)
        assertEquals(1, finalState.neutralTrack.level)
        assertEquals(110_000L, finalState.characterTrack.totalXpUnits)
        assertEquals(1, finalState.characterTrack.level)
    }

    // --- Test 6: Opening Level-Up Healing Without Training ---

    @Test
    fun test6_openingLevelUpHealingWithoutTraining_matchesApprovedNumbers() {
        val encounters = ordinaryOpeningEncounters()
        val after3 = encounters.take(3).fold(initialState()) { acc, fixture ->
            settleDefeat(acc, fixture)
        }
        val afterWolf = settleDefeat(after3, encounters[3], hpBeforeReward = 5L)

        assertEquals(14L, afterWolf.currentStats.maxHpWhole)
        assertEquals(4L, afterWolf.summaries.single().maxHpWholeGain)
        assertEquals(8L, afterWolf.lastResolution!!.requestedHealing)
        assertEquals(8L, afterWolf.lastResolution.actualHealingApplied)
        assertEquals(13L, afterWolf.currentHp)
        assertEquals(320L, afterWolf.summaries.single().defenseGainHundredths)
        assertEquals(320L, afterWolf.summaries.single().closeAttackGainHundredths)
        assertEquals(320L, afterWolf.summaries.single().farAttackGainHundredths)
        assertEquals(1, afterWolf.levelUpSnapshot.characterLevel)
    }

    // --- Test 7: Training Across Encounters ---

    @Test
    fun test7_defenseTrainingAcrossFourEncounters_completesRankOnWolfDefeat() {
        val encounters = ordinaryOpeningEncounters(
            trainingStat = TrainingStat.DEFENSE,
            trainingPointsPerKill = 1L
        )

        val after1 = settleDefeat(initialState(), encounters[0])
        assertEquals(1L, after1.training.defensePoints)
        assertEquals(0L, after1.training.completedRanksOf(TrainingStat.DEFENSE))

        val after2 = settleDefeat(after1, encounters[1])
        assertEquals(2L, after2.training.defensePoints)
        assertEquals(0L, after2.training.completedRanksOf(TrainingStat.DEFENSE))

        val after3 = settleDefeat(after2, encounters[2])
        assertEquals(3L, after3.training.defensePoints)
        assertEquals(0L, after3.training.completedRanksOf(TrainingStat.DEFENSE))

        val afterWolf = settleDefeat(after3, encounters[3])
        assertEquals(4L, afterWolf.training.defensePoints)
        assertEquals(1L, afterWolf.training.completedRanksOf(TrainingStat.DEFENSE))
        assertEquals(1_134L, afterWolf.currentStats.defenseHundredths)
        assertEquals("11.34", afterWolf.currentStats.defenseFormatted)
        assertEquals(334L, afterWolf.summaries.single().defenseGainHundredths)
        assertEquals(110_000L, afterWolf.characterTrack.totalXpUnits)
        assertEquals(210_000L, afterWolf.neutralTrack.totalXpUnits)
    }

    // --- Test 8: HP Training Before Character Advancement ---

    @Test
    fun test8_hpTrainingBeforeAdvancement_includedOnceInLevelUpHealing() {
        // Test-local synthetic fixture: 20 raw HP points (5 ranks) earned across the 3 ordinary enemies.
        val encounters = listOf(
            EncounterFixture("13.1.2_ordinary_1", 10L, 1, listOf(20 to 0), TrainingStat.MAX_HP, 7L),
            EncounterFixture("13.1.3_ordinary_2", 10L, 1, listOf(20 to 0), TrainingStat.MAX_HP, 7L),
            EncounterFixture("13.1.3_ordinary_3", 10L, 1, listOf(20 to 0), TrainingStat.MAX_HP, 6L),
            EncounterFixture("13.1.4_wolf", 80L, 1, listOf(40 to 0))
        )

        val start = initialState()
        val after3 = encounters.take(3).fold(start) { acc, fixture ->
            settleDefeat(acc, fixture, hpBeforeReward = 3L)
        }
        assertEquals(20L, after3.training.maxHpPoints)
        assertEquals(5L, after3.training.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(1_050L, after3.currentStats.maxHpHundredths)
        assertEquals("10.50", after3.currentStats.maxHpFormatted)
        assertEquals(11L, after3.currentStats.maxHpWhole)
        assertEquals(3L, after3.currentHp) // Training alone never heals.
        assertSame(start.levelUpSnapshot, after3.levelUpSnapshot)
        assertEquals(10L, after3.levelUpSnapshot.maxHpWhole)
        assertTrue(after3.summaries.isEmpty())

        val afterWolf = settleDefeat(after3, encounters[3], hpBeforeReward = 3L)
        assertEquals(1_470L, afterWolf.currentStats.maxHpHundredths)
        assertEquals("14.70", afterWolf.currentStats.maxHpFormatted)
        assertEquals(15L, afterWolf.currentStats.maxHpWhole)
        assertEquals(5L, afterWolf.summaries.single().maxHpWholeGain)
        assertEquals(10L, afterWolf.lastResolution!!.requestedHealing)
        assertEquals(10L, afterWolf.lastResolution.actualHealingApplied)
        assertEquals(13L, afterWolf.currentHp)
    }

    // --- Test 9: Independent Elemental Advancement ---

    @Test
    fun test9_elementalAdvancementAlone_doesNotHealOrUpdateCharacterSnapshot() {
        val base = initialState()
        val nearLevel2 = base.copy(
            neutralTrack = ProgressionTrack.restore(295_000L),
            currentHp = 5L
        )
        val ordinary = ordinaryOpeningEncounters()[0]

        val after = settleDefeat(nearLevel2, ordinary)

        assertEquals(305_000L, after.neutralTrack.totalXpUnits)
        assertEquals(2, after.neutralTrack.level)
        assertEquals(10_000L, after.characterTrack.totalXpUnits)
        assertEquals(0, after.characterTrack.level)
        assertEquals(5L, after.currentHp)
        assertEquals(0L, after.lastResolution!!.actualHealingApplied)
        assertTrue(after.summaries.isEmpty())
        assertSame(nearLevel2.levelUpSnapshot, after.levelUpSnapshot)
    }

    // --- Test 10: Overkill and Separate Enemy Ledgers ---

    @Test
    fun test10_overkillAndSeparateEnemyLedgers_neverCarryDamageForward() {
        val enemy1Ledger = EnemyDamageLedger.empty()
            .record(ElementType.NEUTRAL, hpBefore = 20, hpAfter = 12)
            .record(ElementType.NEUTRAL, hpBefore = 12, hpAfter = 5)
            .record(ElementType.NEUTRAL, hpBefore = 5, hpAfter = -15) // overkill clamped
        assertEquals(20L, enemy1Ledger.totalActualDamage)
        assertEquals(20L, enemy1Ledger.contributionOf(ElementType.NEUTRAL))

        val enemy2Ledger = EnemyDamageLedger.empty()
            .record(ElementType.NEUTRAL, hpBefore = 20, hpAfter = 0)
        assertEquals(20L, enemy2Ledger.totalActualDamage)
        assertEquals(20L, enemy2Ledger.contributionOf(ElementType.NEUTRAL))

        val reward1 = ExperienceRewardCalculator.calculate(10L, 1, enemy1Ledger) {
            LearningRelationship.ORDINARY
        }
        val reward2 = ExperienceRewardCalculator.calculate(10L, 1, enemy2Ledger) {
            LearningRelationship.ORDINARY
        }
        assertEquals(10_000L, reward1.elementXpUnitsOf(ElementType.NEUTRAL))
        assertEquals(10_000L, reward2.elementXpUnitsOf(ElementType.NEUTRAL))
    }

    // --- Test 11: Duplicate Level-Up Resolution Protection ---

    @Test
    fun test11_duplicateLevelUpResolution_grantsNoSecondHealOrSummary() {
        val afterWolf = runSequence()
        val repeated = CharacterLevelUpResolver.resolve(
            previousSnapshot = afterWolf.levelUpSnapshot,
            finalPermanentStats = afterWolf.currentStats,
            currentHp = afterWolf.currentHp
        )

        assertFalse(repeated.didAdvanceLevel)
        assertEquals(0L, repeated.requestedHealing)
        assertEquals(0L, repeated.actualHealingApplied)
        assertEquals(afterWolf.currentHp, repeated.updatedCurrentHp)
        assertNull(repeated.statGainSummary)
        assertSame(afterWolf.levelUpSnapshot, repeated.updatedSnapshot)
    }

    // --- Test 12: Empty Room (13.1.1) and Puzzle Room (13.1.5) ---

    @Test
    fun test12_emptyAndPuzzleRooms_grantNoEnemyXpTrainingOrHealing() {
        val start = initialState()
        // 13.1.1 has zero enemy defeats -> state remains completely unchanged.
        val after1311 = runSequence(start = start, encounters = emptyList())
        assertEquals(start, after1311)

        val afterWolf = runSequence(start = after1311, encounters = ordinaryOpeningEncounters())
        // 13.1.5 push-object puzzle grants zero enemy XP, training, or healing.
        val after1315 = runSequence(start = afterWolf, encounters = emptyList())
        assertEquals(afterWolf, after1315)
    }

    // --- Test 13: Deterministic Repeated Simulation ---

    @Test
    fun test13_repeatedSimulation_producesIdenticalResults() {
        val encounters = ordinaryOpeningEncounters(
            trainingStat = TrainingStat.DEFENSE,
            trainingPointsPerKill = 1L
        )
        val runA = runSequence(initialState(), encounters)
        val runB = runSequence(initialState(), encounters)

        assertEquals(runA.characterTrack, runB.characterTrack)
        assertEquals(runA.neutralTrack, runB.neutralTrack)
        assertEquals(runA.training, runB.training)
        assertEquals(runA.currentStats, runB.currentStats)
        assertEquals(runA.levelUpSnapshot, runB.levelUpSnapshot)
        assertEquals(runA.currentHp, runB.currentHp)
        assertEquals(runA.summaries, runB.summaries)
    }

    // --- Test 14: Defeated Character Protection ---

    @Test
    fun test14_defeatedCharacter_neverRevivesOnWolfAdvancement() {
        val encounters = ordinaryOpeningEncounters()
        val after3 = encounters.take(3).fold(initialState()) { acc, fixture ->
            settleDefeat(acc, fixture)
        }
        val afterWolf = settleDefeat(after3, encounters[3], hpBeforeReward = 0L)

        assertEquals(0L, afterWolf.currentHp)
        assertEquals(0L, afterWolf.lastResolution!!.actualHealingApplied)
        assertEquals(8L, afterWolf.lastResolution.requestedHealing)
        assertEquals(1, afterWolf.characterTrack.level)
        assertEquals(110_000L, afterWolf.characterTrack.totalXpUnits)
        assertEquals(210_000L, afterWolf.neutralTrack.totalXpUnits)
        assertEquals(1, afterWolf.levelUpSnapshot.characterLevel)
        assertEquals(1, afterWolf.summaries.size)
    }
}
