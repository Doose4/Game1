package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.TrainingProgressionSession
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.progression.TrainingStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class OpeningSequenceProgressionTest {

    private fun enterTrainingEngine(
        samples: DoubleArray = DoubleArray(64) { 0.5 }
    ): GameEngine {
        var idx = 0
        val rng = DamageRandomSource {
            val v = samples[idx % samples.size]
            idx++
            v
        }
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name, aetherShards = 55),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = rng
        )
        engine.setMoveInput(Vec2(0f, -1f))
        var guard = 0
        while (guard < 120) {
            guard++
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
    }

    private fun walkCloseAndSlayAllEnemies(
        engine: GameEngine,
        eventsOut: MutableList<EngineEvent> = mutableListOf()
    ) {
        var guard = 0
        while (engine.snapshot().enemies.any { it.isTrainingEnemy } && guard < 1200) {
            guard++
            val snap = engine.snapshot()
            val target = snap.enemies.firstOrNull { it.isTrainingEnemy } ?: break
            val dist = snap.playerPos.distanceTo(target.position)
            if (dist > 56f) {
                engine.setMoveInput((target.position - snap.playerPos).normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                    engine.castNeutralAbility(NeutralAbility.STRIKE)
                }
            }
            eventsOut += engine.tick(0.04f)
        }
        engine.setMoveInput(Vec2.Zero)
    }

    @Test
    fun fullOpeningSequence_matchesRequiredA23dTestVectorsAndStats() {
        val samples = doubleArrayOf(0.5, 0.0)
        val engine = enterTrainingEngine(samples)
        val events = mutableListOf<EngineEvent>()

        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        val start = engine.snapshot()
        val startProg = requireNotNull(start.trainingProgression)
        assertEquals(0, startProg.characterLevel)
        assertEquals(0L, startProg.characterTotalXpWhole)
        assertEquals(0f, startProg.characterXpProgress, 0.0001f)
        assertEquals(1, startProg.neutralLevel)
        assertEquals(100L, startProg.neutralTotalXpWhole)
        assertEquals(10, start.trainingPlayerHp)
        assertEquals(10, start.trainingPlayerMaxHp)
        assertEquals(1, startProg.waveNumber)
        assertEquals(1, start.enemies.size)

        // Wave 1: One Rat -> 10 char XP, 20 Neutral XP, 1 HP training.
        walkCloseAndSlayAllEnemies(engine, events)
        val afterW1 = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(10L, afterW1.characterTotalXpWhole)
        assertEquals(0, afterW1.characterLevel)
        assertEquals(120L, afterW1.neutralTotalXpWhole)
        assertEquals(1, afterW1.neutralLevel)
        assertEquals(1L, afterW1.hpTraining)

        // Confirm ~2.0s inter-wave delay keeps movement and cooldown ticking without healing.
        val hpBeforeInterWave = engine.snapshot().trainingPlayerHp
        val posBeforeInterWave = engine.snapshot().playerPos
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(20) { engine.tick(0.04f) } // 0.80s into inter-wave delay
        engine.setMoveInput(Vec2.Zero)
        val midDelay = engine.snapshot()
        assertTrue("Expected player movement during inter-wave delay", midDelay.playerPos.x > posBeforeInterWave.x + 20f)
        assertTrue("Expected Wave 2 not spawned yet at 0.80s", midDelay.enemies.isEmpty())
        assertEquals(hpBeforeInterWave, midDelay.trainingPlayerHp)

        // Cross remaining 1.20s -> Wave 2 spawns with Two Rats and no inter-wave heal.
        repeat(35) { engine.tick(0.04f) } // 2.20s elapsed
        val wave2 = engine.snapshot()
        assertEquals(2, requireNotNull(wave2.trainingProgression).waveNumber)
        assertEquals(2, wave2.enemies.size)
        assertEquals(hpBeforeInterWave, wave2.trainingPlayerHp)

        // Wave 2: Two Rats -> cumulative 30 char XP (0.30 bar), 160 Neutral XP (Lv 1), 3 HP training.
        walkCloseAndSlayAllEnemies(engine, events)
        val after3Rats = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(30L, after3Rats.characterTotalXpWhole)
        assertEquals(0, after3Rats.characterLevel)
        assertEquals(0.30f, after3Rats.characterXpProgress, 0.0005f)
        assertEquals(160L, after3Rats.neutralTotalXpWhole)
        assertEquals(1, after3Rats.neutralLevel)
        assertEquals(3L, after3Rats.hpTraining)
        assertEquals(0L, after3Rats.defenseTraining)
        assertEquals(0L, after3Rats.closeTraining)
        assertEquals(0L, after3Rats.farTraining)
        assertEquals(10, after3Rats.maxHp)

        // Wait through Wave 2 -> Wave 3 inter-wave delay (2.0s).
        repeat(55) { engine.tick(0.04f) }
        val wave3 = engine.snapshot()
        assertEquals(3, requireNotNull(wave3.trainingProgression).waveNumber)
        assertEquals(1, wave3.enemies.size)
        assertEquals(TrainingCombat.NORMAL_WOLF_ID, wave3.enemies.first().enemyId)

        // Wave 3: Wolf -> track HP immediately before finishing blow to confirm exact +8 level-up heal rule.
        var hpBeforeFinalBlow = engine.snapshot().trainingPlayerHp
        var guard = 0
        while (engine.snapshot().enemies.any { it.isTrainingEnemy } && guard < 1200) {
            guard++
            val snap = engine.snapshot()
            hpBeforeFinalBlow = snap.trainingPlayerHp
            val target = snap.enemies.firstOrNull { it.isTrainingEnemy } ?: break
            val dist = snap.playerPos.distanceTo(target.position)
            if (dist > 56f) {
                engine.setMoveInput((target.position - snap.playerPos).normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                    engine.castNeutralAbility(NeutralAbility.STRIKE)
                }
            }
            events += engine.tick(0.04f)
        }
        engine.setMoveInput(Vec2.Zero)

        val finalFrame = engine.snapshot()
        val finalProg = requireNotNull(finalFrame.trainingProgression)
        assertTrue(finalProg.isComplete)
        assertTrue(finalFrame.isTrainingEncounterComplete)
        assertEquals(110L, finalProg.characterTotalXpWhole)
        assertEquals(1, finalProg.characterLevel)
        assertEquals(0.05f, finalProg.characterXpProgress, 0.0005f)
        assertEquals(320L, finalProg.neutralTotalXpWhole)
        assertEquals(2, finalProg.neutralLevel)
        assertEquals(3L, finalProg.hpTraining)
        assertEquals(0L, finalProg.defenseTraining)
        assertEquals(1L, finalProg.closeTraining)
        assertEquals(0L, finalProg.farTraining)
        assertEquals(4L, finalProg.totalTrainingPoints)
        assertEquals(14, finalProg.maxHp)
        assertEquals(14, finalFrame.trainingPlayerMaxHp)
        assertEquals(min(14, hpBeforeFinalBlow + 8), finalFrame.trainingPlayerHp)
        assertEquals("11.20", finalProg.defenseFormatted)
        assertEquals("11.20", finalProg.closeAttackFormatted)
        assertEquals("11.20", finalProg.farAttackFormatted)
        assertEquals(1L, finalFrame.xpLevelUpEventId)
        val charNotice = requireNotNull(finalFrame.levelUpNoticeText)
        assertTrue(charNotice.contains("Level 1!"))
        assertFalse(charNotice.contains("heal", ignoreCase = true))
        assertEquals("Neutral Lv 2", finalFrame.neutralLevelUpNoticeText)
        assertTrue(events.none { it is EngineEvent.ShardsEarned })

        // Level-up notice expires cleanly after ~1.5s without interrupting play.
        repeat(45) { engine.tick(0.04f) }
        assertNull(engine.snapshot().levelUpNoticeText)
        assertNull(engine.snapshot().neutralLevelUpNoticeText)
    }

    @Test
    fun openingSequence_defeatRetriesCurrentWavePreservesProgressAndPreventsDuplicateRewards() {
        val samples = doubleArrayOf(0.5, 0.0)
        val engine = enterTrainingEngine(samples)
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

        // Clear Wave 1 (One Rat) -> 10 char XP, 120 Neutral XP, 1 HP training.
        walkCloseAndSlayAllEnemies(engine)
        repeat(55) { engine.tick(0.04f) } // enter Wave 2 (Two Rats)
        assertEquals(2, engine.snapshot().enemies.size)

        // Kill ONLY the first Rat in Wave 2 -> 20 char XP, 140 Neutral XP, 2 HP training.
        var slainOne = false
        var killGuard = 0
        while (killGuard < 300) {
            killGuard++
            val snap = engine.snapshot()
            if (snap.enemies.size == 1) {
                slainOne = true
                break
            }
            val target = snap.enemies.firstOrNull() ?: break
            if (snap.playerPos.distanceTo(target.position) > 54f) {
                engine.setMoveInput((target.position - snap.playerPos).normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                    engine.castNeutralAbility(NeutralAbility.STRIKE)
                }
            }
            engine.tick(0.04f)
        }
        engine.setMoveInput(Vec2.Zero)
        assertTrue("Expected one Rat defeated in Wave 2", slainOne)
        val midWaveProg = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(20L, midWaveProg.characterTotalXpWhole)
        assertEquals(140L, midWaveProg.neutralTotalXpWhole)
        assertEquals(2L, midWaveProg.hpTraining)

        // Stand still until the surviving Rat defeats the player.
        var defeatGuard = 0
        while (defeatGuard < 1500) {
            defeatGuard++
            engine.tick(0.04f)
            if (engine.snapshot().trainingDefeatResetSec > 0f) break
        }
        assertEquals(0, engine.snapshot().trainingPlayerHp)
        assertTrue(engine.snapshot().trainingDefeatResetSec > 0f)

        // Wait out 2.0s defeat reset -> retries Wave 2 with HP restored and progress retained!
        repeat(55) { engine.tick(0.04f) }
        val retried = engine.snapshot()
        val retriedProg = requireNotNull(retried.trainingProgression)
        assertEquals(2, retriedProg.waveNumber)
        assertEquals(2, retried.enemies.size)
        assertEquals(10, retried.trainingPlayerHp)
        assertEquals(20L, retriedProg.characterTotalXpWhole)
        assertEquals(2L, retriedProg.hpTraining)

        // Defeat BOTH respawned Rats -> already-defeated slot MUST NOT grant duplicate rewards!
        walkCloseAndSlayAllEnemies(engine)
        val afterRetryClear = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(30L, afterRetryClear.characterTotalXpWhole) // NOT 40!
        assertEquals(160L, afterRetryClear.neutralTotalXpWhole) // NOT 180!
        assertEquals(3L, afterRetryClear.hpTraining) // NOT 4!
    }

    @Test
    fun independentEncounters_explicitRestartAndLeavingTrainingIsolateProgression() {
        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.0))

        // Independent ONE_RAT awards zero progression.
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))
        assertNull(engine.snapshot().trainingProgression)
        walkCloseAndSlayAllEnemies(engine)
        assertNull(engine.snapshot().trainingProgression)
        assertEquals(10, engine.snapshot().trainingPlayerMaxHp)

        // Explicit restart of OPENING_SEQUENCE begins completely fresh.
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        walkCloseAndSlayAllEnemies(engine)
        assertEquals(10L, requireNotNull(engine.snapshot().trainingProgression).characterTotalXpWhole)
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        val restarted = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(0L, restarted.characterTotalXpWhole)
        assertEquals(100L, restarted.neutralTotalXpWhole)
        assertEquals(0L, restarted.totalTrainingPoints)
        assertEquals(1, restarted.waveNumber)

        // Leaving training room via southern exit discards all temporary progression.
        assertTrue(engine.snapshot().zone.exits.isNotEmpty())
        engine.setMoveInput(Vec2(0f, 1f))
        var exitGuard = 0
        while (exitGuard < 120) {
            exitGuard++
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == ZoneId.TOWN_HAVEN.name) break
        }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
        assertNull(engine.snapshot().trainingProgression)
    }

    @Test
    fun session_preventsOverkillHandlesMultiLevelOnceTrainingRanksAndNoRevive() {
        val session = TrainingProgressionSession()
        // Overkill check: enemy had 6 HP, hit clamped to 0 removes only 6 HP.
        session.registerEnemy(99, "slot_rat", TrainingProgressionSession.RAT_REWARD_SPEC)
        session.recordDamage(99, ElementType.NEUTRAL, hpBefore = 6, hpAfter = -40)
        assertEquals(6L, session.ledgerFor(99)!!.totalActualDamage)
        val ratOutcome = session.onEnemyDefeated(99, currentHp = 7)
        assertTrue(ratOutcome.awarded)
        assertEquals(10_000L, ratOutcome.characterXpGainedUnits)
        assertEquals(20_000L, ratOutcome.neutralXpGainedUnits)

        // 4 raw HP training points grants 1 rank immediately: exact maxHpHundredths = 101 * 10 = 1010L (10.10 -> 10 whole),
        // without changing current HP (7).
        session.applyManualRewardsForTest(trainingStat = TrainingStat.MAX_HP, trainingPoints = 3L, currentHp = 7)
        assertEquals(4L, session.training.maxHpPoints)
        assertEquals(1L, session.training.completedRanksOf(TrainingStat.MAX_HP))
        assertEquals(1010L, session.permanentStats.maxHpHundredths)
        assertEquals(10, session.maxHpWhole)

        // Multi-level advancement in one grant: 300 whole XP total crosses Lv 0 -> Lv 2 in one summary & one burst event.
        val multi = session.applyManualRewardsForTest(characterXpUnits = 290_000L, currentHp = 7)
        assertEquals(2, session.characterTrack.level)
        assertEquals(1L, multi.xpLevelUpEventId)
        assertEquals(2, multi.characterLevelResolution!!.levelsGained)
        val multiNotice = requireNotNull(multi.characterLevelUpNotice)
        assertTrue(multiNotice.contains("Level 2!"))
        assertFalse(multiNotice.contains("heal", ignoreCase = true))

        // Full healing cap verification: at Lv 1 after full clear (max HP 14, entitlement 8), 6 -> 14 and 10 -> 14.
        val capSession = TrainingProgressionSession()
        val capOutcome = capSession.applyManualRewardsForTest(characterXpUnits = 110_000L, currentHp = 10)
        assertEquals(14, capOutcome.updatedMaxHp)
        assertEquals(14, capOutcome.updatedCurrentHp)
        assertEquals(8L, requireNotNull(capOutcome.characterLevelResolution).requestedHealing)
        assertEquals(4L, requireNotNull(capOutcome.characterLevelResolution).actualHealingApplied)

        // No-revive check: defeated character (currentHp == 0) never revives on level-up.
        val deadOutcome = session.applyManualRewardsForTest(characterXpUnits = 300_000L, currentHp = 0)
        assertEquals(3, session.characterTrack.level)
        assertEquals(0, deadOutcome.updatedCurrentHp)
        assertEquals(0L, requireNotNull(deadOutcome.characterLevelResolution).actualHealingApplied)
    }

    @Test
    fun composureModifiesProgressedStatsDynamically() {
        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        // Clear all 3 waves to reach Lv 1 stats (11.20 = 1120 hundredths).
        walkCloseAndSlayAllEnemies(engine)
        repeat(55) { engine.tick(0.04f) }
        walkCloseAndSlayAllEnemies(engine)
        repeat(55) { engine.tick(0.04f) }
        walkCloseAndSlayAllEnemies(engine)

        val base = engine.currentNeutralCombatStats()
        assertEquals(1120L, base.defenseHundredths)
        assertEquals(1120L, base.closeAttackHundredths)
        assertEquals(1120L, base.farAttackHundredths)

        repeat(40) { engine.tick(0.04f) } // clear cooldown
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        val buffed = engine.currentNeutralCombatStats()
        assertEquals(DebugTrainingRoom.applyComposureBonusHundredths(1120L), buffed.defenseHundredths)
        assertEquals(1176L, buffed.closeAttackHundredths)
        assertEquals(1176L, buffed.farAttackHundredths)
    }

    @Test
    fun wolfTuning_tracksForFirst015sLocksRemaining0525sUsesPrepStartIntervalAndRemainsDodgeable() {
        val wolf = TrainingCombat.NORMAL_WOLF_SPEC
        assertEquals(11, wolf.maxHp)
        assertEquals(1848L, wolf.defenseHundredths)
        assertEquals(0.12, wolf.closeAttackPower, 1e-6)
        assertEquals(185f, wolf.moveSpeed, 0.01f)
        assertEquals(3.00f, wolf.initialDelaySec, 0.001f)
        assertEquals(2.50f, wolf.attackIntervalSec, 0.001f)
        assertEquals(0.675f, wolf.windUpSec, 0.001f)
        assertEquals(0.15f, wolf.windUpTrackingSec, 0.001f)
        assertEquals(0.40f, wolf.recoverySec, 0.001f)
        assertEquals(75f, wolf.lungeDistance, 0.01f)
        assertEquals(115f, wolf.attackRange, 0.01f)
        assertEquals(0.75f, wolf.windUpMoveSpeedFraction, 0.001f)
        assertEquals(38f, wolf.telegraphRadius, 0.01f)
        assertTrue(wolf.intervalFromPrepStart)

        val engine = enterTrainingEngine(DoubleArray(32) { 0.5 })
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.WOLF))

        // Wait until Wolf enters WIND_UP.
        var windGuard = 0
        while (windGuard < 140) {
            windGuard++
            engine.tick(0.04f)
            if (engine.snapshot().enemies.firstOrNull()?.phase == EnemyAiPhase.WIND_UP) break
        }
        val windStart = engine.snapshot()
        val w0 = windStart.enemies.first()
        assertEquals(EnemyAiPhase.WIND_UP, w0.phase)
        // Prep-start interval immediately starts cooldown at 2.50s.
        assertTrue("Expected prep-start cooldown near 2.50s, got ${w0.attackCooldown}", w0.attackCooldown in 2.40f..2.50f)

        // Move right during the first 0.12s (inside 0.15s tracking window) -> telegraph follows player.
        val initialTelegraph = windStart.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(3) { engine.tick(0.04f) } // 0.12s
        val trackedTelegraph = engine.snapshot().groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertTrue("Expected telegraph to track player during first 0.15s", trackedTelegraph.x > initialTelegraph.x + 5f)

        // Cross past 0.15s -> telegraph MUST lock strictly while player continues dodging clear.
        repeat(2) { engine.tick(0.04f) } // 0.20s total windup
        val lockedTelegraph = engine.snapshot().groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        repeat(8) { engine.tick(0.04f) } // 0.52s total windup (still in windup, locked!)
        val stillLockedTelegraph = engine.snapshot().groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertTrue(abs(stillLockedTelegraph.x - lockedTelegraph.x) < 0.01f)
        assertTrue(abs(stillLockedTelegraph.y - lockedTelegraph.y) < 0.01f)

        // Complete wind-up -> player dodged cleanly (HP stays 10) and Wolf enters recovery.
        repeat(8) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)
        val afterDodge = engine.snapshot()
        assertEquals(10, afterDodge.trainingPlayerHp)
        assertTrue(afterDodge.enemies.first().attackCooldown > 1.0f)
    }
}
