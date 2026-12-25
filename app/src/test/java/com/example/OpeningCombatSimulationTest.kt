package com.example

import com.example.game.ElementType
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolution
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.DamageRandomSource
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
import java.util.Locale
import kotlin.random.Random

/**
 * Pure-JVM Gate A2.2c simulation and regression test suite verifying cooperation
 * between the Gate A2.2 combat damage pipeline (`CombatDamageCalculator` ->
 * `CombatDamageResolver`) and the Gate A2.1 progression components using the
 * representative opening Common Rat and Normal Wolf fixtures.
 *
 * All fixtures, timing schedules, and Composure experiments are strictly test-only.
 * No production files or enemy catalogs are modified.
 *
 * Timing tie-break assumption disclosed for stationary combat experiments:
 * - When a player attack and an enemy attack share the exact same scheduled timestamp,
 *   the player attack resolves first. If that hit defeats the enemy, the enemy does
 *   not execute its attack on that tick.
 */
class OpeningCombatSimulationTest {

    // --- Test-only fixture definitions ---

    private data class EnemyFixture(
        val id: String,
        val species: String,
        val stats: PermanentCharacterStats,
        val biteAbilityPower: Double,
        val attackIntervalMs: Long,
        val baseXp: Long,
        val xpCreatureLevel: Int,
        val trainingStat: TrainingStat,
        val trainingPoints: Long,
        val attackingElementLevel: Int = 1 // Neutral attack multiplier 1.0, independent of creature level
    )

    private data class NeutralAttackFixture(
        val name: String,
        val useCloseAttack: Boolean,
        val abilityPower: Double,
        val cooldownMs: Long,
        val damageEffectiveness: Double = 1.0,
        val learningRelationship: LearningRelationship = LearningRelationship.SAME_ELEMENT
    )

    private enum class ComposureMode {
        NONE,
        AT_COMBAT_START,
        PRE_CAST
    }

    private data class ComposureConfig(
        val statBonusPercent: Long = 5L,
        val durationMs: Long = 4_000L,
        val cooldownMs: Long = 1_500L
    ) {
        fun isActiveAt(timeMs: Long, activatedAtMs: Long?): Boolean {
            if (activatedAtMs == null) return false
            return timeMs >= activatedAtMs && timeMs < activatedAtMs + durationMs
        }

        fun boostHundredths(baseHundredths: Long): Long =
            Math.multiplyExact(baseHundredths, 100L + statBonusPercent) / 100L
    }

    private data class EnemyInstance(
        val instanceId: String,
        val fixture: EnemyFixture,
        val currentHp: Long,
        val ledger: EnemyDamageLedger,
        val rewardSettled: Boolean = false
    ) {
        val isAlive: Boolean
            get() = currentHp > 0L
    }

    private data class ProgressionState(
        val characterTrack: ProgressionTrack,
        val neutralTrack: ProgressionTrack,
        val training: CharacterTraining,
        val currentStats: PermanentCharacterStats,
        val levelUpSnapshot: CharacterLevelUpSnapshot,
        val currentHp: Long,
        val summaries: List<PermanentStatGainSummary>,
        val lastResolution: CharacterLevelUpResolution? = null,
        val settledEnemyIds: Set<String> = emptySet()
    )

    private data class EncounterOutcome(
        val playerWon: Boolean,
        val durationMs: Long,
        val playerHits: Int,
        val enemyHits: Int,
        val remainingPlayerHp: Long,
        val enemyInstances: List<EnemyInstance>,
        val timedOut: Boolean
    )

    private data class BatchStats(
        val trials: Int,
        val victories: Int,
        val victoryRatePercent: Double,
        val avgPlayerHits: Double,
        val avgEnemyHits: Double,
        val avgVictoryDurationMs: Double,
        val avgRemainingPlayerHpOnVictory: Double,
        val timeouts: Int
    )

    private val strike = NeutralAttackFixture(
        name = "Strike",
        useCloseAttack = true,
        abilityPower = 0.32,
        cooldownMs = 1_200L
    )

    private val slingshot = NeutralAttackFixture(
        name = "Slingshot",
        useCloseAttack = false,
        abilityPower = 0.32,
        cooldownMs = 1_500L
    )

    private val composure = ComposureConfig()

    private fun openingRatFixture(id: String = "rat"): EnemyFixture = EnemyFixture(
        id = id,
        species = "Common Rat",
        stats = CharacterStatsCalculator.calculate(
            characterLevel = 0,
            config = CharacterStatsConfig(
                maxHpBaseRating = 63L,
                defenseBaseRating = 47L,
                closeAttackBaseRating = 60L,
                farAttackBaseRating = 48L
            )
        ),
        biteAbilityPower = 0.16,
        attackIntervalMs = 3_000L,
        baseXp = 10L,
        xpCreatureLevel = 0,
        trainingStat = TrainingStat.MAX_HP,
        trainingPoints = 1L
    )

    private fun openingWolfFixture(id: String = "wolf"): EnemyFixture = EnemyFixture(
        id = id,
        species = "Normal Wolf",
        stats = CharacterStatsCalculator.calculate(
            characterLevel = 1,
            config = CharacterStatsConfig(
                maxHpBaseRating = 82L,
                defenseBaseRating = 132L,
                closeAttackBaseRating = 149L,
                farAttackBaseRating = 98L
            )
        ),
        biteAbilityPower = 0.12,
        attackIntervalMs = 3_000L,
        baseXp = 80L,
        xpCreatureLevel = 1,
        trainingStat = TrainingStat.CLOSE_ATTACK,
        trainingPoints = 1L
    )

    private fun initialPlayerState(): ProgressionState {
        val characterTrack = ProgressionTrack.newCharacter()
        val neutralTrack = ProgressionTrack.newUnlockedElement()
        val training = CharacterTraining.empty()
        val startStats = CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = training.toCharacterTrainingRanks(),
            config = CharacterStatsConfig.DEFAULT,
            charmBonuses = CharacterCharmBonuses.NONE
        )
        return ProgressionState(
            characterTrack = characterTrack,
            neutralTrack = neutralTrack,
            training = training,
            currentStats = startStats,
            levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(startStats),
            currentHp = startStats.maxHpWhole,
            summaries = emptyList()
        )
    }

    private fun spawnEnemy(instanceId: String, fixture: EnemyFixture): EnemyInstance =
        EnemyInstance(
            instanceId = instanceId,
            fixture = fixture,
            currentHp = fixture.stats.maxHpWhole,
            ledger = EnemyDamageLedger.empty()
        )

    private fun resolvePlayerAttack(
        playerStats: PermanentCharacterStats,
        attack: NeutralAttackFixture,
        enemy: EnemyFixture,
        randomSource: DamageRandomSource,
        composureActive: Boolean = false
    ): CombatDamageResolution {
        val baseAttackHundredths = if (attack.useCloseAttack) {
            playerStats.closeAttackHundredths
        } else {
            playerStats.farAttackHundredths
        }
        val effectiveAttackHundredths = if (composureActive) {
            composure.boostHundredths(baseAttackHundredths)
        } else {
            baseAttackHundredths
        }
        val raw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = effectiveAttackHundredths,
            defenseStatHundredths = enemy.stats.defenseHundredths,
            abilityPower = attack.abilityPower,
            effectiveness = attack.damageEffectiveness,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING
        )
        return CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = randomSource,
            config = CombatDamageResolutionConfig.DEFAULT
        )
    }

    private fun resolveEnemyBite(
        enemy: EnemyFixture,
        playerStats: PermanentCharacterStats,
        playerTraining: CharacterTraining,
        randomSource: DamageRandomSource,
        composureActive: Boolean = false
    ): CombatDamageResolution {
        val effectiveDefenseHundredths = if (composureActive) {
            composure.boostHundredths(playerStats.defenseHundredths)
        } else {
            playerStats.defenseHundredths
        }
        val raw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = enemy.stats.closeAttackHundredths,
            defenseStatHundredths = effectiveDefenseHundredths,
            abilityPower = enemy.biteAbilityPower,
            effectiveness = 1.0,
            attackingElementLevel = enemy.attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = playerTraining.completedRanksOf(TrainingStat.DEFENSE)
        )
        return CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = randomSource,
            config = CombatDamageResolutionConfig.DEFAULT
        )
    }

    private fun applyHitToEnemy(
        enemy: EnemyInstance,
        damage: Long,
        element: ElementType = ElementType.NEUTRAL
    ): EnemyInstance {
        if (!enemy.isAlive || damage <= 0L) return enemy
        val hpBefore = enemy.currentHp
        val hpAfter = (hpBefore - damage).coerceAtLeast(0L)
        val updatedLedger = enemy.ledger.record(
            element = element,
            hpBefore = Math.toIntExact(hpBefore),
            hpAfter = Math.toIntExact(hpAfter)
        )
        return enemy.copy(currentHp = hpAfter, ledger = updatedLedger)
    }

    private fun settleDefeatedEnemy(
        state: ProgressionState,
        enemy: EnemyInstance,
        hpBeforeReward: Long = state.currentHp
    ): Pair<ProgressionState, EnemyInstance> {
        if (enemy.isAlive || enemy.rewardSettled || enemy.instanceId in state.settledEnemyIds) {
            return state to enemy
        }

        val reward = ExperienceRewardCalculator.calculate(
            baseXp = enemy.fixture.baseXp,
            enemyLevel = enemy.fixture.xpCreatureLevel,
            damageLedger = enemy.ledger,
            learningRelationshipFor = { LearningRelationship.SAME_ELEMENT }
        )

        val nextCharacterTrack = state.characterTrack.grantXp(reward.characterXpUnits).updatedTrack
        val nextNeutralTrack = state.neutralTrack
            .grantXp(reward.elementXpUnitsOf(ElementType.NEUTRAL))
            .updatedTrack
        val nextTraining = state.training
            .grant(enemy.fixture.trainingStat, enemy.fixture.trainingPoints)
            .updatedTraining

        val nextStats = CharacterStatsCalculator.calculate(
            characterLevel = nextCharacterTrack.level,
            trainingRanks = nextTraining.toCharacterTrainingRanks(),
            config = CharacterStatsConfig.DEFAULT,
            charmBonuses = CharacterCharmBonuses.NONE
        )

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = state.levelUpSnapshot,
            finalPermanentStats = nextStats,
            currentHp = hpBeforeReward
        )

        val nextSummaries = if (resolution.statGainSummary != null) {
            state.summaries + resolution.statGainSummary
        } else {
            state.summaries
        }

        val nextState = ProgressionState(
            characterTrack = nextCharacterTrack,
            neutralTrack = nextNeutralTrack,
            training = nextTraining,
            currentStats = nextStats,
            levelUpSnapshot = resolution.updatedSnapshot,
            currentHp = resolution.updatedCurrentHp,
            summaries = nextSummaries,
            lastResolution = resolution,
            settledEnemyIds = state.settledEnemyIds + enemy.instanceId
        )
        return nextState to enemy.copy(rewardSettled = true)
    }

    private fun runStationaryEncounter(
        playerStats: PermanentCharacterStats,
        playerTraining: CharacterTraining,
        startingPlayerHp: Long,
        attack: NeutralAttackFixture,
        enemyFixtures: List<EnemyFixture>,
        enemyFirstAttackDelayMs: Long,
        randomSource: DamageRandomSource,
        composureMode: ComposureMode = ComposureMode.NONE
    ): EncounterOutcome {
        val enemies = enemyFixtures.mapIndexed { idx, fixture ->
            spawnEnemy("${fixture.id}_$idx", fixture)
        }.toMutableList()
        val nextEnemyAttackAt = LongArray(enemies.size) { enemyFirstAttackDelayMs }

        var playerHp = startingPlayerHp
        val composureActivatedAt = when (composureMode) {
            ComposureMode.NONE -> null
            ComposureMode.AT_COMBAT_START -> 0L
            ComposureMode.PRE_CAST -> -composure.cooldownMs
        }
        var nextPlayerAttackAt = when (composureMode) {
            ComposureMode.NONE -> 0L
            ComposureMode.AT_COMBAT_START -> composure.cooldownMs
            ComposureMode.PRE_CAST -> 0L
        }
        var playerHits = 0
        var enemyHits = 0
        var lastEventTimeMs = 0L

        val maxIterations = 500
        val maxDurationMs = 600_000L

        var iterations = 0
        while (playerHp > 0L && enemies.any { it.isAlive } && iterations < maxIterations) {
            iterations++
            var earliestTime = nextPlayerAttackAt
            for (i in enemies.indices) {
                if (enemies[i].isAlive && nextEnemyAttackAt[i] < earliestTime) {
                    earliestTime = nextEnemyAttackAt[i]
                }
            }
            if (earliestTime > maxDurationMs) {
                return EncounterOutcome(
                    playerWon = false,
                    durationMs = lastEventTimeMs,
                    playerHits = playerHits,
                    enemyHits = enemyHits,
                    remainingPlayerHp = playerHp,
                    enemyInstances = enemies.toList(),
                    timedOut = true
                )
            }

            lastEventTimeMs = earliestTime
            val buffActive = composure.isActiveAt(earliestTime, composureActivatedAt)

            // Tie-break assumption: player attacks resolve first on simultaneous timestamps.
            if (nextPlayerAttackAt == earliestTime) {
                val targetIndex = enemies.indexOfFirst { it.isAlive }
                if (targetIndex >= 0) {
                    val resolution = resolvePlayerAttack(
                        playerStats = playerStats,
                        attack = attack,
                        enemy = enemies[targetIndex].fixture,
                        randomSource = randomSource,
                        composureActive = buffActive
                    )
                    enemies[targetIndex] = applyHitToEnemy(enemies[targetIndex], resolution.finalDamage)
                    playerHits++
                    nextPlayerAttackAt = earliestTime + attack.cooldownMs
                }
            }

            if (enemies.none { it.isAlive }) break

            for (i in enemies.indices) {
                if (enemies[i].isAlive && nextEnemyAttackAt[i] == earliestTime) {
                    val resolution = resolveEnemyBite(
                        enemy = enemies[i].fixture,
                        playerStats = playerStats,
                        playerTraining = playerTraining,
                        randomSource = randomSource,
                        composureActive = buffActive
                    )
                    playerHp = (playerHp - resolution.finalDamage).coerceAtLeast(0L)
                    enemyHits++
                    nextEnemyAttackAt[i] = earliestTime + enemies[i].fixture.attackIntervalMs
                    if (playerHp == 0L) break
                }
            }
        }

        val timedOut = playerHp > 0L && enemies.any { it.isAlive }
        return EncounterOutcome(
            playerWon = playerHp > 0L && enemies.none { it.isAlive },
            durationMs = lastEventTimeMs,
            playerHits = playerHits,
            enemyHits = enemyHits,
            remainingPlayerHp = playerHp,
            enemyInstances = enemies.toList(),
            timedOut = timedOut
        )
    }

    private fun runBatch(
        seed: Long,
        trials: Int,
        startingPlayerHp: Long,
        attack: NeutralAttackFixture,
        enemyFixtures: List<EnemyFixture>,
        enemyFirstAttackDelayMs: Long,
        composureMode: ComposureMode = ComposureMode.NONE
    ): BatchStats {
        val playerState = initialPlayerState()
        val randomSource = DamageRandomSource.fromRandom(Random(seed))
        var victories = 0
        var timeouts = 0
        var totalPlayerHits = 0L
        var totalEnemyHits = 0L
        var totalVictoryDurationMs = 0L
        var totalVictoryRemainingHp = 0L

        repeat(trials) {
            val outcome = runStationaryEncounter(
                playerStats = playerState.currentStats,
                playerTraining = playerState.training,
                startingPlayerHp = startingPlayerHp,
                attack = attack,
                enemyFixtures = enemyFixtures,
                enemyFirstAttackDelayMs = enemyFirstAttackDelayMs,
                randomSource = randomSource,
                composureMode = composureMode
            )
            totalPlayerHits += outcome.playerHits
            totalEnemyHits += outcome.enemyHits
            if (outcome.timedOut) timeouts++
            if (outcome.playerWon) {
                victories++
                totalVictoryDurationMs += outcome.durationMs
                totalVictoryRemainingHp += outcome.remainingPlayerHp
            }
        }

        return BatchStats(
            trials = trials,
            victories = victories,
            victoryRatePercent = (victories * 100.0) / trials.toDouble(),
            avgPlayerHits = totalPlayerHits.toDouble() / trials.toDouble(),
            avgEnemyHits = totalEnemyHits.toDouble() / trials.toDouble(),
            avgVictoryDurationMs = if (victories > 0) totalVictoryDurationMs.toDouble() / victories.toDouble() else 0.0,
            avgRemainingPlayerHpOnVictory = if (victories > 0) totalVictoryRemainingHp.toDouble() / victories.toDouble() else 0.0,
            timeouts = timeouts
        )
    }

    private fun allDistinctDamageOutcomes(
        produce: (DamageRandomSource) -> CombatDamageResolution
    ): Set<Long> {
        val variationRolls = listOf(0.0, 0.25, 0.5, 0.75, 0.999999999)
        val roundingRolls = listOf(0.0, 0.1, 0.25, 0.5, 0.75, 0.9, 0.999999999)
        val out = sortedSetOf<Long>()
        for (v in variationRolls) {
            for (r in roundingRolls) {
                out.add(produce(DamageRandomSource.fromSequence(v, r)).finalDamage)
            }
        }
        return out
    }

    private fun defeatDeterministically(
        state: ProgressionState,
        enemyInstance: EnemyInstance,
        attack: NeutralAttackFixture,
        samples: DoubleArray,
        hpBeforeReward: Long = state.currentHp
    ): Pair<ProgressionState, EnemyInstance> {
        val randomSource = DamageRandomSource.fromSequence(*samples)
        var current = enemyInstance
        while (current.isAlive) {
            val hit = resolvePlayerAttack(state.currentStats, attack, current.fixture, randomSource)
            current = applyHitToEnemy(current, hit.finalDamage)
        }
        return settleDefeatedEnemy(state, current, hpBeforeReward = hpBeforeReward)
    }

    // =========================================================================
    // Deterministic Correctness Tests (Tests 1–14)
    // =========================================================================

    @Test
    fun test1_startingPlayerStatistics() {
        val state = initialPlayerState()
        assertEquals(0, state.characterTrack.level)
        assertEquals(0L, state.characterTrack.totalXpUnits)
        assertEquals(1, state.neutralTrack.level)
        assertEquals(100_000L, state.neutralTrack.totalXpUnits)
        assertEquals(1_000L, state.currentStats.maxHpHundredths)
        assertEquals(10L, state.currentStats.maxHpWhole)
        assertEquals(800L, state.currentStats.defenseHundredths)
        assertEquals(800L, state.currentStats.closeAttackHundredths)
        assertEquals(800L, state.currentStats.farAttackHundredths)
        assertEquals(0L, state.training.totalRawPoints)
        assertEquals(state.currentStats, state.levelUpSnapshot.stats)
        assertEquals(10L, state.currentHp)
        assertTrue(state.summaries.isEmpty())
    }

    @Test
    fun test2_ratDamageRanges() {
        val player = initialPlayerState()
        val rat = openingRatFixture()
        assertEquals(6L, rat.stats.maxHpWhole)
        assertEquals(470L, rat.stats.defenseHundredths)
        assertEquals(600L, rat.stats.closeAttackHundredths)
        assertEquals(480L, rat.stats.farAttackHundredths)

        val strikeSample = resolvePlayerAttack(player.currentStats, strike, rat, DamageRandomSource.fromSequence(0.5, 0.5))
        val slingshotSample = resolvePlayerAttack(player.currentStats, slingshot, rat, DamageRandomSource.fromSequence(0.5, 0.5))
        assertEquals(3.22519685, strikeSample.rawDamage, 1e-8)
        assertEquals(strikeSample.rawDamage, slingshotSample.rawDamage, 0.0)

        assertEquals(
            setOf(3L, 4L),
            allDistinctDamageOutcomes { resolvePlayerAttack(player.currentStats, strike, rat, it) }
        )
        assertEquals(
            setOf(3L, 4L),
            allDistinctDamageOutcomes { resolvePlayerAttack(player.currentStats, slingshot, rat, it) }
        )
        assertEquals(
            setOf(1L),
            allDistinctDamageOutcomes { resolveEnemyBite(rat, player.currentStats, player.training, it) }
        )
    }

    @Test
    fun test3_wolfDamageRanges() {
        val player = initialPlayerState()
        val wolf = openingWolfFixture()
        assertEquals(11L, wolf.stats.maxHpWhole)
        assertEquals(1_848L, wolf.stats.defenseHundredths)
        assertEquals(2_086L, wolf.stats.closeAttackHundredths)
        assertEquals(1_372L, wolf.stats.farAttackHundredths)

        val strikeSample = resolvePlayerAttack(player.currentStats, strike, wolf, DamageRandomSource.fromSequence(0.5, 0.5))
        val slingshotSample = resolvePlayerAttack(player.currentStats, slingshot, wolf, DamageRandomSource.fromSequence(0.5, 0.5))
        assertEquals(1.54682779, strikeSample.rawDamage, 1e-8)
        assertEquals(strikeSample.rawDamage, slingshotSample.rawDamage, 0.0)

        assertEquals(
            setOf(1L, 2L),
            allDistinctDamageOutcomes { resolvePlayerAttack(player.currentStats, strike, wolf, it) }
        )
        assertEquals(
            setOf(1L, 2L),
            allDistinctDamageOutcomes { resolvePlayerAttack(player.currentStats, slingshot, wolf, it) }
        )
        assertEquals(
            setOf(3L, 4L),
            allDistinctDamageOutcomes { resolveEnemyBite(wolf, player.currentStats, player.training, it) }
        )
    }

    @Test
    fun test4_ratStrikeEncounter_defeatedInExactlyTwoHits() {
        val player = initialPlayerState()
        val lowestRolls = listOf(0.0, 0.999999999) // Always rolls 3 damage
        val highestRolls = listOf(0.999999999, 0.0) // Always rolls 4 damage

        for (pair in listOf(lowestRolls, highestRolls)) {
            var rat = spawnEnemy("rat_strike", openingRatFixture())
            val rng = DamageRandomSource.fromSequence(pair[0], pair[1], pair[0], pair[1])
            var hits = 0
            while (rat.isAlive) {
                val res = resolvePlayerAttack(player.currentStats, strike, rat.fixture, rng)
                rat = applyHitToEnemy(rat, res.finalDamage)
                hits++
            }
            assertEquals(2, hits)
            assertEquals(0L, rat.currentHp)
            assertEquals(6L, rat.ledger.totalActualDamage) // Overkill clamped to Rat max HP 6
        }
    }

    @Test
    fun test5_ratSlingshotEncounter_defeatedInExactlyTwoHits() {
        val player = initialPlayerState()
        val lowestRolls = listOf(0.0, 0.999999999) // Always rolls 3 damage (3 + 3 = 6)
        val highestRolls = listOf(0.999999999, 0.0) // Always rolls 4 damage (4 + 4 -> clamped to 6)

        for (pair in listOf(lowestRolls, highestRolls)) {
            var rat = spawnEnemy("rat_sling", openingRatFixture())
            val rng = DamageRandomSource.fromSequence(pair[0], pair[1], pair[0], pair[1])
            var hits = 0
            while (rat.isAlive) {
                val res = resolvePlayerAttack(player.currentStats, slingshot, rat.fixture, rng)
                assertTrue(res.finalDamage in 3L..4L)
                rat = applyHitToEnemy(rat, res.finalDamage)
                hits++
            }
            assertEquals(2, hits)
            assertEquals(0L, rat.currentHp)
            assertEquals(6L, rat.ledger.totalActualDamage)
        }
    }

    @Test
    fun test6_wolfEncounter_appliesDamageWithoutOverkillCredit() {
        val player = initialPlayerState()
        var wolf = spawnEnemy("wolf_overkill", openingWolfFixture())
        // 5 hits of 2 damage -> 1 HP left, then 6th hit of 2 damage -> clamped to 0 HP (total actual = 11)
        val rng = DamageRandomSource.fromSequence(
            0.99, 0.0,
            0.99, 0.0,
            0.99, 0.0,
            0.99, 0.0,
            0.99, 0.0,
            0.99, 0.0
        )
        var hits = 0
        while (wolf.isAlive) {
            val res = resolvePlayerAttack(player.currentStats, strike, wolf.fixture, rng)
            assertEquals(2L, res.finalDamage)
            wolf = applyHitToEnemy(wolf, res.finalDamage)
            hits++
        }
        assertEquals(6, hits)
        assertEquals(0L, wolf.currentHp)
        assertEquals(11L, wolf.ledger.totalActualDamage)
        assertEquals(11L, wolf.ledger.contributionOf(ElementType.NEUTRAL))

        // Post-defeat hit must not record additional damage.
        val afterExtra = applyHitToEnemy(wolf, 2L)
        assertEquals(11L, afterExtra.ledger.totalActualDamage)
    }

    @Test
    fun test7_independentEnemyLedgers_twoRatsRewardOnceEach() {
        val start = initialPlayerState()
        val ratA = spawnEnemy("rat_a", openingRatFixture("rat_a"))
        val ratB = spawnEnemy("rat_b", openingRatFixture("rat_b"))

        val (afterA, settledA) = defeatDeterministically(
            start, ratA, strike, doubleArrayOf(0.5, 0.99, 0.5, 0.99)
        )
        val (afterDuplicateA, stillSettledA) = settleDefeatedEnemy(afterA, settledA)
        assertEquals(afterA, afterDuplicateA)
        assertEquals(settledA, stillSettledA)

        val (afterB, settledB) = defeatDeterministically(
            afterDuplicateA, ratB, strike, doubleArrayOf(0.5, 0.0, 0.5, 0.0)
        )
        assertEquals(6L, settledA.ledger.totalActualDamage)
        assertEquals(6L, settledB.ledger.totalActualDamage)
        assertEquals(20_000L, afterB.characterTrack.totalXpUnits)
        assertEquals(140_000L, afterB.neutralTrack.totalXpUnits)
        assertEquals(2L, afterB.training.maxHpPoints)
        assertEquals(setOf("rat_a", "rat_b"), afterB.settledEnemyIds)
    }

    @Test
    fun test8_threeRatProgression() {
        var state = initialPlayerState()
        val startSnapshot = state.levelUpSnapshot
        val rats = (1..3).map { spawnEnemy("rat_$it", openingRatFixture("rat_$it")) }
        for (rat in rats) {
            state = defeatDeterministically(
                state, rat, strike, doubleArrayOf(0.5, 0.99, 0.5, 0.99)
            ).first
        }

        assertEquals(30_000L, state.characterTrack.totalXpUnits)
        assertEquals(0, state.characterTrack.level)
        assertEquals(160_000L, state.neutralTrack.totalXpUnits)
        assertEquals(1, state.neutralTrack.level)
        assertEquals(3L, state.training.maxHpPoints)
        assertEquals(0L, state.training.totalCompletedRanks)
        assertEquals(0L, state.lastResolution!!.actualHealingApplied)
        assertNull(state.lastResolution.statGainSummary)
        assertTrue(state.summaries.isEmpty())
        assertSame(startSnapshot, state.levelUpSnapshot)
    }

    @Test
    fun test9_completeOpeningProgression_threeRatsAndWolf() {
        var state = initialPlayerState()
        for (i in 1..3) {
            val rat = spawnEnemy("rat_$i", openingRatFixture("rat_$i"))
            state = defeatDeterministically(
                state, rat, strike, doubleArrayOf(0.5, 0.99, 0.5, 0.99)
            ).first
        }

        // Surviving player enters final Wolf defeat at 8 HP so +8 requested healing caps at 14 max HP.
        val wolf = spawnEnemy("wolf_final", openingWolfFixture())
        val (finalState, settledWolf) = defeatDeterministically(
            state = state,
            enemyInstance = wolf,
            attack = strike,
            samples = DoubleArray(12) { idx -> if (idx % 2 == 0) 0.99 else 0.0 },
            hpBeforeReward = 8L
        )
        assertTrue(settledWolf.rewardSettled)

        assertEquals(110_000L, finalState.characterTrack.totalXpUnits)
        assertEquals(1, finalState.characterTrack.level)
        assertEquals(320_000L, finalState.neutralTrack.totalXpUnits)
        assertEquals(2, finalState.neutralTrack.level)

        assertEquals(3L, finalState.training.maxHpPoints)
        assertEquals(0L, finalState.training.defensePoints)
        assertEquals(1L, finalState.training.closeAttackPoints)
        assertEquals(0L, finalState.training.farAttackPoints)
        assertEquals(0L, finalState.training.totalCompletedRanks)

        assertEquals(14L, finalState.currentStats.maxHpWhole)
        assertEquals(1_120L, finalState.currentStats.defenseHundredths)
        assertEquals(1_120L, finalState.currentStats.closeAttackHundredths)
        assertEquals(1_120L, finalState.currentStats.farAttackHundredths)

        // Healing reflects ONLY character 0 -> 1 (+4 max HP -> 8 requested); Neutral 1 -> 2 adds no healing.
        assertEquals(8L, finalState.lastResolution!!.requestedHealing)
        assertEquals(6L, finalState.lastResolution.actualHealingApplied)
        assertEquals(14L, finalState.currentHp)
        assertEquals(1, finalState.summaries.size)
        assertEquals(0, finalState.summaries[0].previousLevel)
        assertEquals(1, finalState.summaries[0].newLevel)
        assertEquals(4L, finalState.summaries[0].maxHpWholeGain)
    }

    @Test
    fun test10_skipWolf_continuationGrantsNoExtraRewards() {
        var state = initialPlayerState()
        for (i in 1..3) {
            state = defeatDeterministically(
                state,
                spawnEnemy("rat_$i", openingRatFixture("rat_$i")),
                strike,
                doubleArrayOf(0.5, 0.99, 0.5, 0.99)
            ).first
        }

        // Wolf skipped; simulated continuation invokes no further defeat settlements.
        val continuedState = state.copy()
        assertEquals(state, continuedState)
        assertEquals(0, continuedState.characterTrack.level)
        assertEquals(30_000L, continuedState.characterTrack.totalXpUnits)
        assertEquals(160_000L, continuedState.neutralTrack.totalXpUnits)
        assertEquals(3L, continuedState.training.maxHpPoints)
        assertEquals(0L, continuedState.training.closeAttackPoints)
        assertTrue(continuedState.summaries.isEmpty())
    }

    @Test
    fun test11_skipAllOpeningEnemies_noRewardsOrChanges() {
        val start = initialPlayerState()
        val afterContinuation = start.copy()
        assertEquals(0L, afterContinuation.characterTrack.totalXpUnits)
        assertEquals(0, afterContinuation.characterTrack.level)
        assertEquals(100_000L, afterContinuation.neutralTrack.totalXpUnits)
        assertEquals(1, afterContinuation.neutralTrack.level)
        assertEquals(0L, afterContinuation.training.totalRawPoints)
        assertEquals(start, afterContinuation)
    }

    @Test
    fun test12_partialOpeningCompletion_grantsOnlySelectedRewards() {
        var state = initialPlayerState()
        state = defeatDeterministically(
            state,
            spawnEnemy("rat_only", openingRatFixture()),
            slingshot,
            doubleArrayOf(0.9, 0.1, 0.9, 0.1)
        ).first
        state = defeatDeterministically(
            state,
            spawnEnemy("wolf_only", openingWolfFixture()),
            strike,
            DoubleArray(12) { idx -> if (idx % 2 == 0) 0.99 else 0.0 }
        ).first

        assertEquals(90_000L, state.characterTrack.totalXpUnits) // 10 + 80
        assertEquals(0, state.characterTrack.level)
        assertEquals(280_000L, state.neutralTrack.totalXpUnits) // 100 + 20 + 160
        assertEquals(1, state.neutralTrack.level)
        assertEquals(1L, state.training.maxHpPoints)
        assertEquals(1L, state.training.closeAttackPoints)
        assertEquals(0L, state.training.defensePoints)
        assertEquals(0L, state.training.farAttackPoints)
    }

    @Test
    fun test13_defeatedPlayer_neverRevivesOnLevelUp() {
        var state = initialPlayerState()
        for (i in 1..3) {
            state = defeatDeterministically(
                state,
                spawnEnemy("rat_$i", openingRatFixture("rat_$i")),
                strike,
                doubleArrayOf(0.5, 0.99, 0.5, 0.99)
            ).first
        }
        val (afterWolf, _) = defeatDeterministically(
            state = state,
            enemyInstance = spawnEnemy("wolf_ko", openingWolfFixture()),
            attack = strike,
            samples = DoubleArray(12) { idx -> if (idx % 2 == 0) 0.99 else 0.0 },
            hpBeforeReward = 0L
        )

        assertEquals(0L, afterWolf.currentHp)
        assertEquals(0L, afterWolf.lastResolution!!.actualHealingApplied)
        assertEquals(8L, afterWolf.lastResolution.requestedHealing)
        assertEquals(1, afterWolf.characterTrack.level)
        assertEquals(1, afterWolf.summaries.size)
    }

    @Test
    fun test14_deterministicReplay_identicalInputsProduceIdenticalResults() {
        fun runOpening(): Pair<ProgressionState, EncounterOutcome> {
            val start = initialPlayerState()
            val outcome = runStationaryEncounter(
                playerStats = start.currentStats,
                playerTraining = start.training,
                startingPlayerHp = start.currentHp,
                attack = strike,
                enemyFixtures = listOf(openingRatFixture("r1"), openingRatFixture("r2")),
                enemyFirstAttackDelayMs = 3_000L,
                randomSource = DamageRandomSource.fromSequence(
                    0.2, 0.7, 0.8, 0.1, 0.3, 0.6, 0.9, 0.2, 0.4, 0.5
                )
            )
            var state = start
            for (enemy in outcome.enemyInstances.filter { !it.isAlive }) {
                state = settleDefeatedEnemy(state, enemy, hpBeforeReward = outcome.remainingPlayerHp).first
            }
            return state to outcome
        }

        val runA = runOpening()
        val runB = runOpening()
        assertEquals(runA, runB)
    }

    // =========================================================================
    // Test-Only Composure Verification (Section 10)
    // =========================================================================

    @Test
    fun test15_composureDoesNotMutatePermanentStatsOrGrantRewards_andExpiresAt4000ms() {
        val state = initialPlayerState()
        val permanentSnapshot = state.currentStats.copy()
        val wolf = openingWolfFixture()

        assertEquals(840L, composure.boostHundredths(800L))
        assertTrue(composure.isActiveAt(0L, 0L))
        assertTrue(composure.isActiveAt(1_500L, 0L))
        assertTrue(composure.isActiveAt(3_999L, 0L))
        assertFalse(composure.isActiveAt(4_000L, 0L))
        assertFalse(composure.isActiveAt(4_500L, 0L))

        // Pre-cast at -1,500 ms leaves 2,500 ms active after combat begins at 0 ms.
        assertTrue(composure.isActiveAt(-1_500L, -1_500L))
        assertTrue(composure.isActiveAt(0L, -1_500L))
        assertTrue(composure.isActiveAt(2_499L, -1_500L))
        assertFalse(composure.isActiveAt(2_500L, -1_500L))

        val buffedAttack = resolvePlayerAttack(
            playerStats = state.currentStats,
            attack = strike,
            enemy = wolf,
            randomSource = DamageRandomSource.fromSequence(0.5, 0.5),
            composureActive = true
        )
        val unbuffedAttack = resolvePlayerAttack(
            playerStats = state.currentStats,
            attack = strike,
            enemy = wolf,
            randomSource = DamageRandomSource.fromSequence(0.5, 0.5),
            composureActive = false
        )
        val buffedDefense = resolveEnemyBite(
            enemy = wolf,
            playerStats = state.currentStats,
            playerTraining = state.training,
            randomSource = DamageRandomSource.fromSequence(0.5, 0.5),
            composureActive = true
        )

        assertEquals(8.40, buffedAttack.sourceResult.attackEffective, 1e-9)
        assertEquals(8.00, unbuffedAttack.sourceResult.attackEffective, 1e-9)
        assertEquals(8.40, buffedDefense.sourceResult.defenseEffective, 1e-9)
        assertTrue(buffedAttack.rawDamage > unbuffedAttack.rawDamage)
        assertEquals(permanentSnapshot, state.currentStats)
        assertEquals(0L, state.training.totalRawPoints)
        assertEquals(0L, state.characterTrack.totalXpUnits)
    }

    // =========================================================================
    // Reproducible Seeded Timing Experiments (Sections 9 & 10)
    // =========================================================================

    @Test
    fun experiment1_uncontestedAverageHitsToDefeat() {
        val trials = 10_000
        val player = initialPlayerState()
        val cases = listOf(
            Triple("Rat Strike (uncontested)", openingRatFixture(), strike),
            Triple("Rat Slingshot (uncontested)", openingRatFixture(), slingshot),
            Triple("Wolf Strike (uncontested)", openingWolfFixture(), strike),
            Triple("Wolf Slingshot (uncontested)", openingWolfFixture(), slingshot)
        )

        println("=== UNCONTESTED HITS TO DEFEAT ($trials trials each, seeded) ===")
        cases.forEachIndexed { idx, (label, enemyFixture, attack) ->
            val rng = DamageRandomSource.fromRandom(Random(10_000L + idx))
            var totalHits = 0L
            repeat(trials) {
                var enemy = spawnEnemy(enemyFixture.id, enemyFixture)
                while (enemy.isAlive) {
                    val res = resolvePlayerAttack(player.currentStats, attack, enemyFixture, rng)
                    enemy = applyHitToEnemy(enemy, res.finalDamage)
                    totalHits++
                }
            }
            val avgHits = totalHits.toDouble() / trials.toDouble()
            println(String.format(Locale.US, "%-30s avgHits=%.4f", label, avgHits))
            assertTrue(avgHits >= 1.0)
        }
    }

    @Test
    fun experiment2_combatTimingComparisons() {
        val trials = 10_000
        data class Scenario(
            val label: String,
            val playerHp: Long,
            val enemies: List<EnemyFixture>,
            val attack: NeutralAttackFixture,
            val firstDelayMs: Long,
            val seed: Long
        )

        val scenarios = listOf(
            Scenario("A1: 1 Rat (10 HP, Strike, 3000ms)", 10L, listOf(openingRatFixture("r1")), strike, 3_000L, 20_001L),
            Scenario("A2: 1 Rat (10 HP, Slingshot, 3000ms)", 10L, listOf(openingRatFixture("r1")), slingshot, 3_000L, 20_002L),
            Scenario("B1: 2 Rats (10 HP, Strike, 3000ms)", 10L, listOf(openingRatFixture("r1"), openingRatFixture("r2")), strike, 3_000L, 20_003L),
            Scenario("B2: 2 Rats (10 HP, Slingshot, 3000ms)", 10L, listOf(openingRatFixture("r1"), openingRatFixture("r2")), slingshot, 3_000L, 20_004L),
            Scenario("C1: Wolf (10 HP, Strike, 1500ms)", 10L, listOf(openingWolfFixture()), strike, 1_500L, 20_005L),
            Scenario("C2: Wolf (10 HP, Strike, 3000ms)", 10L, listOf(openingWolfFixture()), strike, 3_000L, 20_006L),
            Scenario("C3: Wolf (10 HP, Slingshot, 1500ms)", 10L, listOf(openingWolfFixture()), slingshot, 1_500L, 20_007L),
            Scenario("C4: Wolf (10 HP, Slingshot, 3000ms)", 10L, listOf(openingWolfFixture()), slingshot, 3_000L, 20_008L),
            Scenario("D1: Wolf (8 HP, Strike, 1500ms)", 8L, listOf(openingWolfFixture()), strike, 1_500L, 20_009L),
            Scenario("D2: Wolf (8 HP, Strike, 3000ms)", 8L, listOf(openingWolfFixture()), strike, 3_000L, 20_010L),
            Scenario("D3: Wolf (8 HP, Slingshot, 1500ms)", 8L, listOf(openingWolfFixture()), slingshot, 1_500L, 20_011L),
            Scenario("D4: Wolf (8 HP, Slingshot, 3000ms)", 8L, listOf(openingWolfFixture()), slingshot, 3_000L, 20_012L),
            Scenario("E1: Wolf (7 HP, Strike, 1500ms)", 7L, listOf(openingWolfFixture()), strike, 1_500L, 20_013L),
            Scenario("E2: Wolf (7 HP, Strike, 3000ms)", 7L, listOf(openingWolfFixture()), strike, 3_000L, 20_014L),
            Scenario("E3: Wolf (7 HP, Slingshot, 1500ms)", 7L, listOf(openingWolfFixture()), slingshot, 1_500L, 20_015L),
            Scenario("E4: Wolf (7 HP, Slingshot, 3000ms)", 7L, listOf(openingWolfFixture()), slingshot, 3_000L, 20_016L)
        )

        println("=== STATIONARY COMBAT TIMING COMPARISONS ($trials trials each, player-first tie-break) ===")
        for (s in scenarios) {
            val stats = runBatch(
                seed = s.seed,
                trials = trials,
                startingPlayerHp = s.playerHp,
                attack = s.attack,
                enemyFixtures = s.enemies,
                enemyFirstAttackDelayMs = s.firstDelayMs,
                composureMode = ComposureMode.NONE
            )
            println(
                String.format(
                    Locale.US,
                    "%-38s win=%6.2f%% avgP=%.3f avgE=%.3f avgDurMs=%7.1f avgRemHP=%.3f timeouts=%d",
                    s.label,
                    stats.victoryRatePercent,
                    stats.avgPlayerHits,
                    stats.avgEnemyHits,
                    stats.avgVictoryDurationMs,
                    stats.avgRemainingPlayerHpOnVictory,
                    stats.timeouts
                )
            )
            assertEquals(trials, stats.trials)
            assertEquals(0, stats.timeouts)
        }
    }

    @Test
    fun experiment3_composureComparison() {
        val trials = 10_000
        data class PairScenario(
            val label: String,
            val playerHp: Long,
            val enemies: List<EnemyFixture>,
            val attack: NeutralAttackFixture,
            val firstDelayMs: Long,
            val seed: Long
        )

        val cases = listOf(
            PairScenario("2 Rats (10 HP, Strike, 3000ms)", 10L, listOf(openingRatFixture("r1"), openingRatFixture("r2")), strike, 3_000L, 30_001L),
            PairScenario("2 Rats (10 HP, Slingshot, 3000ms)", 10L, listOf(openingRatFixture("r1"), openingRatFixture("r2")), slingshot, 3_000L, 30_002L),
            PairScenario("Wolf (10 HP, Strike, 1500ms)", 10L, listOf(openingWolfFixture()), strike, 1_500L, 30_003L),
            PairScenario("Wolf (10 HP, Strike, 3000ms)", 10L, listOf(openingWolfFixture()), strike, 3_000L, 30_004L),
            PairScenario("Wolf (10 HP, Slingshot, 1500ms)", 10L, listOf(openingWolfFixture()), slingshot, 1_500L, 30_005L),
            PairScenario("Wolf (10 HP, Slingshot, 3000ms)", 10L, listOf(openingWolfFixture()), slingshot, 3_000L, 30_006L),
            PairScenario("Wolf (8 HP, Strike, 3000ms)", 8L, listOf(openingWolfFixture()), strike, 3_000L, 30_007L),
            PairScenario("Wolf (7 HP, Strike, 3000ms)", 7L, listOf(openingWolfFixture()), strike, 3_000L, 30_008L)
        )

        println("=== COMPOSURE EXPERIMENT (+5% Atk/Def, 4000ms dur, 1500ms shared CD, $trials trials) ===")
        for (c in cases) {
            val unbuffed = runBatch(c.seed, trials, c.playerHp, c.attack, c.enemies, c.firstDelayMs, composureMode = ComposureMode.NONE)
            val atStart = runBatch(c.seed, trials, c.playerHp, c.attack, c.enemies, c.firstDelayMs, composureMode = ComposureMode.AT_COMBAT_START)
            val preCast = runBatch(c.seed, trials, c.playerHp, c.attack, c.enemies, c.firstDelayMs, composureMode = ComposureMode.PRE_CAST)
            println(
                String.format(
                    Locale.US,
                    "%-34s | NO_BUFF: win=%6.2f%% dur=%7.1f remHP=%.3f | AT_ZERO: win=%6.2f%% dur=%7.1f remHP=%.3f | PRE_CAST: win=%6.2f%% dur=%7.1f remHP=%.3f",
                    c.label,
                    unbuffed.victoryRatePercent,
                    unbuffed.avgVictoryDurationMs,
                    unbuffed.avgRemainingPlayerHpOnVictory,
                    atStart.victoryRatePercent,
                    atStart.avgVictoryDurationMs,
                    atStart.avgRemainingPlayerHpOnVictory,
                    preCast.victoryRatePercent,
                    preCast.avgVictoryDurationMs,
                    preCast.avgRemainingPlayerHpOnVictory
                )
            )
            assertEquals(0, unbuffed.timeouts)
            assertEquals(0, atStart.timeouts)
            assertEquals(0, preCast.timeouts)
        }
    }
}
