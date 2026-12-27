package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.TrainingEnemySpec
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.progression.CharacterStatsConfig
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnemyAttackFlowTest {

    private fun enterTrainingEngine(samples: DoubleArray = DoubleArray(32) { 0.5 }): GameEngine {
        var idx = 0
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = DamageRandomSource {
                samples[idx % samples.size].also { idx++ }
            }
        )
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(120) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
    }

    private fun customTrainingZone(obstacles: List<ObstacleRect>): ZoneDefinition =
        DebugTrainingRoom.createDefinition().copy(
            walkableRects = listOf(RoomRect(80f, 80f, 700f, 600f)),
            obstacles = obstacles
        )

    @Test
    fun provisionalSpecs_matchApprovedA24aValues_andDefaultWindUpMovementIsZero() {
        val rat = TrainingCombat.COMMON_RAT_SPEC
        assertEquals(72f, rat.attackRange, 0.001f)
        assertEquals(0.65f, rat.windUpSec, 0.001f)
        assertEquals(0.30f, rat.windUpTrackingSec, 0.001f)
        assertEquals(0.65f, rat.windUpMoveSpeedFraction, 0.001f)
        assertEquals(40f, rat.windUpMinPlayerDistance, 0.001f)
        assertEquals(0f, rat.lungeDistance, 0.001f)

        val wolf = TrainingCombat.NORMAL_WOLF_SPEC
        assertEquals(115f, wolf.attackRange, 0.001f)
        assertEquals(0.675f, wolf.windUpSec, 0.001f)
        assertEquals(0.15f, wolf.windUpTrackingSec, 0.001f)
        assertEquals(0.75f, wolf.windUpMoveSpeedFraction, 0.001f)
        assertEquals(50f, wolf.windUpMinPlayerDistance, 0.001f)
        assertEquals(75f, wolf.lungeDistance, 0.001f)

        // Default spec has zero early-windup movement.
        val stationarySpec = TrainingEnemySpec(
            enemyId = "TEST_STATIC",
            displayName = "Static",
            characterLevel = 0,
            attackingElementLevel = 1,
            statsConfig = CharacterStatsConfig(63L, 47L, 60L, 48L),
            closeAttackPower = 0.16,
            initialDelaySec = 1f,
            attackIntervalSec = 2f,
            radius = 18f,
            moveSpeed = 100f,
            attackRange = 60f,
            hitReach = 60f,
            telegraphRadius = 25f,
            telegraphOffset = 20f,
            windUpSec = 0.5f,
            recoverySec = 0.3f,
            lungeDistance = 0f,
            windUpTrackingSec = 0.25f
        )
        assertEquals(0f, stationarySpec.windUpMoveSpeedFraction, 0.0001f)
        val enemy = TrainingCombat.createEnemy(1, stationarySpec, Vec2(430f, 300f))
            .copy(phase = EnemyAiPhase.WIND_UP, trainingTrackTimerSec = 0.25f)
        assertEquals(Vec2.Zero, TrainingCombat.computeWindUpApproachStep(enemy, stationarySpec, Vec2(430f, 400f), 0.04f))
    }

    @Test
    fun windUpApproach_respectsMinDistanceAndNeverOvershootsTrackingWindow() {
        val rat = TrainingCombat.COMMON_RAT_SPEC
        val trackingRat = TrainingCombat.createEnemy(1, rat, Vec2(430f, 450f))
            .copy(phase = EnemyAiPhase.WIND_UP, trainingTrackTimerSec = 0.02f)

        // Caps step by remaining tracking window (0.02s * 110 * 0.65 = 1.43u), not full dt (0.05s).
        val cappedByTrack = TrainingCombat.computeWindUpApproachStep(trackingRat, rat, Vec2(430f, 520f), 0.05f)
        assertEquals(1.43f, cappedByTrack.length(), 0.01f)

        // Already at or closer than min allowed distance -> zero movement.
        val tooCloseRat = trackingRat.copy(position = Vec2(430f, 480f), trainingTrackTimerSec = 0.30f)
        assertEquals(Vec2.Zero, TrainingCombat.computeWindUpApproachStep(tooCloseRat, rat, Vec2(430f, 520f), 0.04f))

        // Just slightly outside min dist (42u vs 40u) -> clamps to exactly 2u (zero overshoot).
        val nearMinRat = trackingRat.copy(position = Vec2(430f, 478f), trainingTrackTimerSec = 0.30f)
        val clampedToMin = TrainingCombat.computeWindUpApproachStep(nearMinRat, rat, Vec2(430f, 520f), 0.05f)
        assertEquals(2.0f, clampedToMin.length(), 0.01f)

        // Tracking expired -> zero movement.
        val lockedRat = trackingRat.copy(trainingTrackTimerSec = 0f)
        assertEquals(Vec2.Zero, TrainingCombat.computeWindUpApproachStep(lockedRat, rat, Vec2(430f, 520f), 0.04f))
    }

    @Test
    fun ratMovingWindUp_approachesFor030sLocksFinal035sAndRemainsDodgeable() {
        val engine = enterTrainingEngine()
        val rat = TrainingCombat.createEnemy(90, TrainingCombat.COMMON_RAT_SPEC, Vec2(430f, 452f), initialDelaySec = 0f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(emptyList()),
            spawnPos = Vec2(430f, 520f),
            extraEnemies = listOf(rat)
        )

        // Dist = 68u (inside 72u initiation range) -> immediately enters WIND_UP.
        engine.tick(0.01f)
        val startFrame = engine.snapshot()
        val r0 = startFrame.enemies.first()
        val t0 = startFrame.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertEquals(EnemyAiPhase.WIND_UP, r0.phase)

        // During early 0.24s tracking, Rat approaches player and telegraph tracks player shift.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(6) { engine.tick(0.04f) } // 0.24s (+0.01 = 0.25s total)
        val midFrame = engine.snapshot()
        val rMid = midFrame.enemies.first()
        val tMid = midFrame.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertTrue("Expected Rat to advance closer during early windup", rMid.position.y > r0.position.y + 4f || rMid.position.x > r0.position.x + 4f)
        assertTrue("Expected Rat telegraph to follow player during early tracking", tMid.x > t0.x + 8f)

        // Advance past 0.30s into locked window -> position, facing, and telegraph MUST freeze strictly.
        repeat(2) { engine.tick(0.04f) } // 0.33s total
        val lockFrame = engine.snapshot()
        val rLock = lockFrame.enemies.first()
        val tLock = lockFrame.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position

        repeat(6) { engine.tick(0.04f) } // 0.57s total (still winding up)
        val stillLocked = engine.snapshot()
        val rStill = stillLocked.enemies.first()
        val tStill = stillLocked.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertEquals(EnemyAiPhase.WIND_UP, rStill.phase)
        assertEquals(rLock.position.x, rStill.position.x, 0.001f)
        assertEquals(rLock.position.y, rStill.position.y, 0.001f)
        assertEquals(rLock.facing.x, rStill.facing.x, 0.001f)
        assertEquals(rLock.facing.y, rStill.facing.y, 0.001f)
        assertEquals(tLock.x, tStill.x, 0.001f)
        assertEquals(tLock.y, tStill.y, 0.001f)

        // Finish windup -> player dodged cleanly.
        repeat(6) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(10, engine.snapshot().trainingPlayerHp)
    }

    @Test
    fun wolfMovingWindUp_approachesRespectsMinDistLocksAndLungesToCommittedTarget() {
        val engine = enterTrainingEngine()
        val wolf = TrainingCombat.createEnemy(91, TrainingCombat.NORMAL_WOLF_SPEC, Vec2(430f, 412f), initialDelaySec = 0f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(emptyList()),
            spawnPos = Vec2(430f, 520f),
            extraEnemies = listOf(wolf)
        )

        // Dist = 108u (inside 115u range) -> enters WIND_UP immediately.
        engine.tick(0.01f)
        val w0 = engine.snapshot().enemies.first()
        assertEquals(EnemyAiPhase.WIND_UP, w0.phase)

        // Advance through 0.15s tracking while standing still -> approaches at 75% speed (185*0.75*0.14 = ~19.4u).
        repeat(4) { engine.tick(0.04f) } // 0.16s (+0.01 = 0.17s)
        val lockedFrame = engine.snapshot()
        val wLocked = lockedFrame.enemies.first()
        val tLocked = lockedFrame.groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertTrue("Expected Wolf to approach during first 0.15s", wLocked.position.y > w0.position.y + 15f)
        assertTrue("Expected Wolf to stay outside min distance", wLocked.position.distanceTo(lockedFrame.playerPos) >= 49.5f)

        // Move right after commitment -> telegraph stays strictly frozen and dodge succeeds.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(8) { engine.tick(0.04f) } // 0.49s total
        val tStill = engine.snapshot().groundEffects.first { it.kind == GroundEffectKind.SPELL_TELEGRAPH }.position
        assertEquals(tLocked.x, tStill.x, 0.001f)
        assertEquals(tLocked.y, tStill.y, 0.001f)

        // Complete windup -> Wolf lunges toward committed targetPos, player dodges.
        repeat(8) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)
        val after = engine.snapshot()
        assertEquals(10, after.trainingPlayerHp)
        assertTrue("Expected Wolf lunge displacement toward committed target", after.enemies.first().position.y > wLocked.position.y + 40f)
    }

    @Test
    fun windUpApproach_respectsSolidObstacles() {
        val engine = enterTrainingEngine()
        // Place a solid pillar directly between Rat (430, 452) and player (430, 520).
        val wall = ObstacleRect(x = 380f, y = 472f, width = 100f, height = 18f, kind = ObstacleKind.STONE_PILLAR)
        val rat = TrainingCombat.createEnemy(92, TrainingCombat.COMMON_RAT_SPEC, Vec2(430f, 452f), initialDelaySec = 0f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(listOf(wall)),
            spawnPos = Vec2(430f, 520f),
            extraEnemies = listOf(rat)
        )

        engine.tick(0.01f)
        repeat(8) { engine.tick(0.04f) }
        val rAfter = engine.snapshot().enemies.first()
        // Radius 18f above wall top (472f) => center.y must remain <= 454f.
        assertTrue("Rat must not tunnel through obstacle during windup approach, y=${rAfter.position.y}", rAfter.position.y <= 454.5f)
    }

    @Test
    fun cooldownWaitingBehavior_enemyStopsWithin85PercentRangeWhileOnCooldown() {
        val engine = enterTrainingEngine()
        val rat = TrainingCombat.createEnemy(93, TrainingCombat.COMMON_RAT_SPEC, Vec2(430f, 465f), initialDelaySec = 2.0f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(emptyList()),
            spawnPos = Vec2(430f, 520f), // dist = 55u <= 72 * 0.85 (61.2u)
            extraEnemies = listOf(rat)
        )

        val startPos = engine.snapshot().enemies.first().position
        repeat(10) { engine.tick(0.04f) }
        val after = engine.snapshot().enemies.first()
        assertEquals(EnemyAiPhase.CHASE, after.phase)
        assertTrue(abs(after.position.x - startPos.x) < 0.01f)
        assertTrue(abs(after.position.y - startPos.y) < 0.01f)
    }

    @Test
    fun multiTargetStrike_hitsTwoRatsOnceEachWithoutDuplicateEvents() {
        val engine = enterTrainingEngine(DoubleArray(32) { 0.5 })
        val r1 = TrainingCombat.createEnemy(94, TrainingCombat.COMMON_RAT_SPEC, Vec2(416f, 475f), initialDelaySec = 3.0f)
        val r2 = TrainingCombat.createEnemy(95, TrainingCombat.COMMON_RAT_SPEC, Vec2(444f, 475f), initialDelaySec = 3.0f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(emptyList()),
            spawnPos = Vec2(430f, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(r1, r2)
        )

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val frame = engine.snapshot()
        assertEquals(2, frame.enemies.size)
        assertTrue("Expected both Rats damaged equally from one Strike", frame.enemies.all { it.hp < it.maxHp })
        assertEquals(frame.enemies[0].hp, frame.enemies[1].hp)
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
    }
}
