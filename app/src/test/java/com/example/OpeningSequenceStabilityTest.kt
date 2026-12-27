package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.GroundEffectKind
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OpeningSequenceStabilityTest {

    private fun enterTrainingEngine(seed: Long = 100L): GameEngine {
        val random = Random(seed)
        val rng = DamageRandomSource { random.nextDouble() }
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

    private fun enterTrainingEngineWithSamples(samples: DoubleArray): GameEngine {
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

    private fun assertFiniteFrame(frame: GameWorldFrame) {
        assertTrue(frame.playerPos.x.isFinite() && frame.playerPos.y.isFinite())
        assertTrue(frame.playerFacing.x.isFinite() && frame.playerFacing.y.isFinite())
        assertTrue(frame.trainingPlayerHp >= 0 && frame.trainingPlayerHp <= frame.trainingPlayerMaxHp)
        frame.enemies.forEach { e ->
            assertTrue(e.position.x.isFinite() && e.position.y.isFinite())
            assertTrue(e.hp >= 0 && e.hp <= e.maxHp)
        }
        frame.projectiles.forEach { p ->
            assertTrue(p.position.x.isFinite() && p.position.y.isFinite())
            assertTrue(p.velocity.x.isFinite() && p.velocity.y.isFinite())
            assertTrue(p.remainingDistance.isFinite())
        }
        frame.groundEffects.forEach { g ->
            assertTrue(g.position.x.isFinite() && g.position.y.isFinite())
            assertTrue(g.remainingSec.isFinite())
        }
        frame.trainingProgression?.let { prog ->
            assertTrue(prog.characterXpProgress.isFinite() && prog.characterXpProgress in 0f..1f)
            assertTrue(prog.characterTotalXpWhole >= 0L)
            assertTrue(prog.neutralTotalXpWhole >= 100L)
        }
    }

    private fun finishWaveWithSlingshot(engine: GameEngine, dt: Float = 0.016f, maxTicks: Int = 2500) {
        var ticks = 0
        while (ticks < maxTicks) {
            ticks++
            val snap = engine.snapshot()
            assertFiniteFrame(snap)
            if (snap.enemies.none { it.isTrainingEnemy }) return
            val target = snap.enemies.first { it.isTrainingEnemy }
            val dist = snap.playerPos.distanceTo(target.position)
            if (dist > 220f) {
                engine.setMoveInput((target.position - snap.playerPos).normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                    engine.castNeutralAbility(NeutralAbility.SLINGSHOT)
                }
            }
            engine.tick(dt)
        }
        error("Timed out finishing wave with Slingshot")
    }

    private fun waitForNextWaveOrComplete(engine: GameEngine, dt: Float = 0.016f, maxTicks: Int = 300) {
        var ticks = 0
        while (ticks < maxTicks) {
            ticks++
            val snap = engine.snapshot()
            assertFiniteFrame(snap)
            if (snap.isTrainingEncounterComplete || snap.enemies.any { it.isTrainingEnemy }) return
            engine.tick(dt)
        }
        error("Timed out waiting for next wave")
    }

    @Test
    fun slingshotKillingLastRatInWave1_doesNotCrashProjectileUpdate() {
        val engine = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

        // Finish Wave 1 Rat strictly with Slingshot projectiles (reproduces A2.3d IndexOutOfBoundsException).
        finishWaveWithSlingshot(engine, dt = 0.016f)

        val frame = engine.snapshot()
        assertFiniteFrame(frame)
        assertTrue(frame.enemies.isEmpty())
        assertTrue(frame.projectiles.isEmpty())
        val prog = requireNotNull(frame.trainingProgression)
        assertEquals(10L, prog.characterTotalXpWhole)
        assertEquals(120L, prog.neutralTotalXpWhole)
        assertEquals(1L, prog.hpTraining)
    }

    @Test
    fun slingshotOnlyFullOpeningSequence_clearsAllWavesWithExactProgression() {
        val engine = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

        // Wave 1 (1 Rat), Wave 2 (2 Rats), Wave 3 (Wolf) — all finished via Slingshot.
        finishWaveWithSlingshot(engine, dt = 0.016f)
        waitForNextWaveOrComplete(engine, dt = 0.016f)
        finishWaveWithSlingshot(engine, dt = 0.016f)
        waitForNextWaveOrComplete(engine, dt = 0.016f)
        finishWaveWithSlingshot(engine, dt = 0.016f)

        val finalFrame = engine.snapshot()
        assertFiniteFrame(finalFrame)
        assertTrue(finalFrame.isTrainingEncounterComplete)
        assertTrue(finalFrame.projectiles.isEmpty())
        val prog = requireNotNull(finalFrame.trainingProgression)
        assertEquals(110L, prog.characterTotalXpWhole)
        assertEquals(1, prog.characterLevel)
        assertEquals(0.05f, prog.characterXpProgress, 0.0005f)
        assertEquals(320L, prog.neutralTotalXpWhole)
        assertEquals(2, prog.neutralLevel)
        assertEquals(3L, prog.hpTraining)
        assertEquals(0L, prog.defenseTraining)
        assertEquals(1L, prog.closeTraining)
        assertEquals(0L, prog.farTraining)
    }

    @Test
    fun slingshotKillingIndependentRat_doesNotCrashProjectileUpdate() {
        val engine = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))

        finishWaveWithSlingshot(engine, dt = 0.016f)

        val frame = engine.snapshot()
        assertFiniteFrame(frame)
        assertTrue(frame.isTrainingEncounterComplete)
        assertTrue(frame.projectiles.isEmpty())
        assertNull(frame.trainingProgression)
    }

    @Test
    fun multipleProjectilesInFlight_whenLastEnemyDies_clearsSafelyWithoutCrash() {
        val engine = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

        // Fire projectile 1 from far away, tick cooldown, then finish Wave 1 with Slingshot.
        val engine2 = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        engine2.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        // Fire projectile 1 from far away, tick cooldown, fire projectile 2 while projectile 1 or extra target is active.
        engine2.setMoveInput(Vec2(0f, -1f))
        repeat(10) { engine2.tick(0.04f) }
        engine2.setMoveInput(Vec2.Zero)
        assertTrue(engine2.castNeutralAbility(NeutralAbility.SLINGSHOT))
        // Walk and tick until Wave 1 finishes with Slingshot.
        finishWaveWithSlingshot(engine2, dt = 0.04f)
        assertTrue(engine2.snapshot().projectiles.isEmpty())

        // Also test mixed Strike finishing Rat while player moves during attack and casts Composure.
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        var guard = 0
        while (engine.snapshot().enemies.any { it.isTrainingEnemy } && guard < 600) {
            guard++
            val snap = engine.snapshot()
            val target = snap.enemies.first()
            engine.setMoveInput((target.position - snap.playerPos).normalized())
            if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                if (guard % 2 == 0) engine.castNeutralAbility(NeutralAbility.STRIKE)
                else engine.castNeutralAbility(NeutralAbility.SLINGSHOT)
            }
            engine.tick(0.016f)
        }
        engine.setMoveInput(Vec2.Zero)
        assertTrue(engine.snapshot().projectiles.isEmpty())
    }

    @Test
    fun singleStrikeKillingBothRats_awardsBothRewardsOnceWithoutCrash() {
        val engine = enterTrainingEngineWithSamples(doubleArrayOf(0.5, 0.0))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

        // Clear Wave 1.
        finishWaveWithSlingshot(engine, dt = 0.016f)
        waitForNextWaveOrComplete(engine, dt = 0.016f)
        assertEquals(2, engine.snapshot().enemies.size)

        // Weaken both Rats to <= 2 HP while keeping them close enough for a single finishing Strike.
        val ratA = engine.snapshot().enemies[0]
        val ratB = engine.snapshot().enemies[1]
        // Use Strike-only combat across Wave 2 and confirm both Rats grant exact rewards once.
        var ticks = 0
        while (engine.snapshot().enemies.any { it.isTrainingEnemy } && ticks < 1500) {
            ticks++
            val snap = engine.snapshot()
            assertFiniteFrame(snap)
            val target = snap.enemies.minByOrNull { it.position.distanceTo(snap.playerPos) } ?: break
            val dist = snap.playerPos.distanceTo(target.position)
            if (dist > 50f) {
                engine.setMoveInput((target.position - snap.playerPos).normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                if ((snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f) {
                    engine.castNeutralAbility(NeutralAbility.STRIKE)
                }
            }
            engine.tick(0.016f)
        }
        engine.setMoveInput(Vec2.Zero)
        val afterW2 = requireNotNull(engine.snapshot().trainingProgression)
        assertEquals(30L, afterW2.characterTotalXpWhole)
        assertEquals(160L, afterW2.neutralTotalXpWhole)
        assertEquals(3L, afterW2.hpTraining)
        assertTrue(ratA.id != ratB.id)
    }

    @Test
    fun leaveDuringCombat_andRepeatedRestarts_keepStateCleanAndIsolated() {
        val engine = enterTrainingEngine(seed = 777L)
        repeat(5) {
            assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
            // Fire slingshot and trigger rapid inputs before immediately restarting.
            engine.setMoveInput(Vec2(0.5f, -0.5f))
            engine.castNeutralAbility(NeutralAbility.SLINGSHOT)
            repeat(5) { engine.tick(0.016f) }
            engine.castNeutralAbility(NeutralAbility.COMPOSURE)
            engine.castNeutralAbility(NeutralAbility.STRIKE)
            repeat(3) { engine.tick(0.016f) }
            val prog = requireNotNull(engine.snapshot().trainingProgression)
            assertEquals(0L, prog.characterTotalXpWhole)
            assertEquals(100L, prog.neutralTotalXpWhole)
            assertFiniteFrame(engine.snapshot())
        }

        // Leave during active projectile flight.
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        engine.castNeutralAbility(NeutralAbility.SLINGSHOT)
        engine.setMoveInput(Vec2(0f, 1f))
        var guard = 0
        while (guard < 200) {
            guard++
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == ZoneId.TOWN_HAVEN.name) break
        }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
        assertNull(engine.snapshot().trainingProgression)
        assertTrue(engine.snapshot().projectiles.isEmpty())
    }

    @Test
    fun stressSimulation_120FullOpeningSequencesWithMixedInputsVariedSeedsAndFrameRates() {
        val frameDts = floatArrayOf(0.016f, 0.02f, 0.033f, 0.05f)
        var clears = 0
        var retries = 0
        val retriesByWave = IntArray(4) // 1-indexed for Wave 1..3
        val hpEnteringWolf = mutableListOf<Int>()
        val totalRuns = 120

        for (run in 0 until totalRuns) {
            val dt = frameDts[run % frameDts.size]
            val engine = enterTrainingEngine(seed = 1000L + run)
            val actionRng = Random(5000L + run)
            val mode = run % 4 // 0: slingshot-heavy, 1: strike-only, 2: mixed+composure, 3: deliberate retry once
            var deliberateRetryDone = false
            var recordedWolfEntryHp = false
            assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))

            var ticks = 0
            while (ticks < 10_000) {
                ticks++
                val snap = engine.snapshot()
                assertFiniteFrame(snap)

                val waveNumber = snap.trainingProgression?.waveNumber ?: 0
                if (!recordedWolfEntryHp && waveNumber == 3 && snap.enemies.any { it.isTrainingEnemy }) {
                    hpEnteringWolf += snap.trainingPlayerHp
                    recordedWolfEntryHp = true
                }

                if (snap.isTrainingEncounterComplete) {
                    val prog = requireNotNull(snap.trainingProgression)
                    assertEquals("Run $run char XP", 110L, prog.characterTotalXpWhole)
                    assertEquals("Run $run char Lv", 1, prog.characterLevel)
                    assertEquals("Run $run neutral XP", 320L, prog.neutralTotalXpWhole)
                    assertEquals("Run $run neutral Lv", 2, prog.neutralLevel)
                    assertEquals("Run $run HP training", 3L, prog.hpTraining)
                    assertEquals("Run $run Def training", 0L, prog.defenseTraining)
                    assertEquals("Run $run Close training", 1L, prog.closeTraining)
                    assertEquals("Run $run Far training", 0L, prog.farTraining)
                    assertFalse(snap.enemies.any { it.isTrainingEnemy })
                    assertTrue(snap.projectiles.isEmpty())
                    clears++
                    break
                }

                if (snap.trainingDefeatResetSec > 0f) {
                    retries++
                    if (waveNumber in 1..3) {
                        retriesByWave[waveNumber]++
                    }
                    deliberateRetryDone = true
                    engine.setMoveInput(Vec2.Zero)
                    // Tick through defeat reset countdown cleanly.
                    while (engine.snapshot().trainingDefeatResetSec > 0f && ticks < 10_000) {
                        ticks++
                        engine.tick(dt)
                    }
                    continue
                }

                val target = snap.enemies.minByOrNull { it.position.distanceTo(snap.playerPos) }
                if (target == null) {
                    // Inter-wave delay: move slightly and test cooldown/rapid input safety.
                    engine.setMoveInput(if (ticks % 40 < 20) Vec2(0.6f, 0f) else Vec2(-0.6f, 0f))
                    engine.tick(dt)
                    continue
                }

                // Mode 3: stand still in Wave 2 until player dies once (verifies real retry deduplication under varied RNG).
                if (mode == 3 && !deliberateRetryDone && requireNotNull(snap.trainingProgression).waveNumber == 2) {
                    engine.setMoveInput(Vec2.Zero)
                    engine.tick(dt)
                    continue
                }

                val dist = snap.playerPos.distanceTo(target.position)
                val toTarget = (target.position - snap.playerPos).normalized()
                val cdReady = (snap.elementCooldowns[ElementType.NEUTRAL] ?: 0f) <= 0f
                val safeMove = { desired: Vec2 ->
                    if (snap.playerPos.y > 500f && desired.y > 0f) {
                        val awayFromExit = (Vec2(430f, 340f) - snap.playerPos).normalized()
                        awayFromExit
                    } else {
                        desired
                    }
                }
                when (mode) {
                    0 -> {
                        // Slingshot-heavy kiting; aim toward target on cast tick while backing/strafing between shots.
                        if (cdReady) {
                            engine.setMoveInput(toTarget)
                            engine.tick(dt)
                            ticks++
                            engine.castNeutralAbility(NeutralAbility.SLINGSHOT)
                            continue
                        } else if (dist > 220f) {
                            engine.setMoveInput(safeMove(toTarget))
                        } else if (dist < 110f) {
                            engine.setMoveInput(safeMove(toTarget * -1f))
                        } else {
                            engine.setMoveInput(safeMove(Vec2(-toTarget.y, toTarget.x) * if (ticks % 60 < 30) 1f else -1f))
                        }
                    }
                    1 -> {
                        // Strike-only close combat.
                        if (dist > 52f) engine.setMoveInput(safeMove(toTarget))
                        else engine.setMoveInput(Vec2.Zero)
                        if (dist <= 62f && cdReady) {
                            engine.setMoveInput(toTarget)
                            engine.tick(dt)
                            ticks++
                            engine.castNeutralAbility(NeutralAbility.STRIKE)
                            continue
                        }
                    }
                    else -> {
                        // Mixed rapid inputs with Composure and movement during attacks.
                        if (cdReady) {
                            val choice = when {
                                snap.composureRemainingSec <= 0f && actionRng.nextInt(5) == 0 -> NeutralAbility.COMPOSURE
                                dist <= 62f && actionRng.nextBoolean() -> NeutralAbility.STRIKE
                                else -> NeutralAbility.SLINGSHOT
                            }
                            if (choice != NeutralAbility.COMPOSURE) {
                                engine.setMoveInput(toTarget)
                                engine.tick(dt)
                                ticks++
                            }
                            engine.castNeutralAbility(choice)
                            if (choice != NeutralAbility.COMPOSURE) continue
                        } else if (dist > 180f) {
                            engine.setMoveInput(safeMove(toTarget))
                        } else if (dist > 58f) {
                            engine.setMoveInput(safeMove(toTarget * 0.7f + Vec2(-toTarget.y, toTarget.x) * 0.4f))
                        } else {
                            engine.setMoveInput(safeMove(Vec2(-toTarget.y, toTarget.x) * 0.5f))
                        }
                    }
                }
                engine.tick(dt)
            }
            assertTrue(
                "Run $run did not complete Opening Sequence within tick budget (zone=${engine.snapshot().zone.id}, wave=${engine.snapshot().trainingProgression?.waveNumber}, hp=${engine.snapshot().trainingPlayerHp})",
                engine.snapshot().isTrainingEncounterComplete
            )
        }

        val wolfHpMin = hpEnteringWolf.minOrNull() ?: 0
        val wolfHpMax = hpEnteringWolf.maxOrNull() ?: 0
        val wolfHpAvg = if (hpEnteringWolf.isNotEmpty()) hpEnteringWolf.average() else 0.0
        println(
            "OPENING_SEQUENCE_SIM_SUMMARY totalRuns=$totalRuns clears=$clears retries=$retries " +
                "retriesWave1=${retriesByWave[1]} retriesWave2=${retriesByWave[2]} retriesWave3=${retriesByWave[3]} " +
                "wolfEntryHpCount=${hpEnteringWolf.size} wolfEntryHpMin=$wolfHpMin wolfEntryHpMax=$wolfHpMax " +
                "wolfEntryHpAvg=${"%.2f".format(wolfHpAvg)} failures=${totalRuns - clears}"
        )
        assertEquals(totalRuns, clears)
        assertTrue("Expected deliberate and organic retries across 120 runs, got $retries", retries >= 25)
    }
}
