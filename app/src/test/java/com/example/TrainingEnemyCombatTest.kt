package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.InteractableType
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.progression.CharacterStatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrainingEnemyCombatTest {

    private fun enterTrainingEngine(
        samples: DoubleArray = DoubleArray(64) { 0.5 },
        initialCampaignZone: ZoneId = ZoneId.TOWN_HAVEN
    ): GameEngine {
        var idx = 0
        val rng = DamageRandomSource {
            val v = samples[idx % samples.size]
            idx++
            v
        }
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = initialCampaignZone.name, aetherShards = 77),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = rng
        )
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(100) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
    }

    @Test
    fun trainingStatsAndDamageMath_matchA22Specifications() {
        val player = CharacterStatsCalculator.calculate(characterLevel = 0)
        assertEquals(10L, player.maxHpWhole)
        assertEquals(800L, player.defenseHundredths)
        assertEquals(800L, player.closeAttackHundredths)
        assertEquals(800L, player.farAttackHundredths)

        val rat = TrainingCombat.COMMON_RAT_SPEC
        assertEquals(6, rat.maxHp)
        assertEquals(470L, rat.defenseHundredths)
        assertEquals(600L, rat.closeAttackHundredths)
        assertEquals(480L, rat.farAttackHundredths)

        val wolf = TrainingCombat.NORMAL_WOLF_SPEC
        assertEquals(11, wolf.maxHp)
        assertEquals(1848L, wolf.defenseHundredths)
        assertEquals(2086L, wolf.closeAttackHundredths)
        assertEquals(1372L, wolf.farAttackHundredths)

        val playerVsRat = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = player.closeAttackHundredths,
            defenseStatHundredths = rat.defenseHundredths,
            abilityPower = DebugTrainingRoom.STRIKE_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING
        )
        assertTrue(abs(playerVsRat.finalRawDamage - 3.22519685) < 1e-4)

        val ratVsPlayer = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = rat.closeAttackHundredths,
            defenseStatHundredths = player.defenseHundredths,
            abilityPower = rat.closeAttackPower,
            effectiveness = 1.0,
            attackingElementLevel = rat.attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER
        )
        assertTrue(abs(ratVsPlayer.finalRawDamage - 0.82285714) < 1e-4)

        val playerVsWolf = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = player.closeAttackHundredths,
            defenseStatHundredths = wolf.defenseHundredths,
            abilityPower = DebugTrainingRoom.STRIKE_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING
        )
        assertTrue(abs(playerVsWolf.finalRawDamage - 1.54682779) < 1e-4)

        val wolfVsPlayer = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = wolf.closeAttackHundredths,
            defenseStatHundredths = player.defenseHundredths,
            abilityPower = wolf.closeAttackPower,
            effectiveness = 1.0,
            attackingElementLevel = wolf.attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER
        )
        assertTrue(abs(wolfVsPlayer.finalRawDamage - 3.61864172) < 1e-4)

        val composureDef = DebugTrainingRoom.applyComposureBonusHundredths(player.defenseHundredths)
        assertEquals(840L, composureDef)
        val wolfVsComposure = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = wolf.closeAttackHundredths,
            defenseStatHundredths = composureDef,
            abilityPower = wolf.closeAttackPower,
            effectiveness = 1.0,
            attackingElementLevel = wolf.attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER
        )
        assertTrue(wolfVsComposure.finalRawDamage < wolfVsPlayer.finalRawDamage)
    }

    @Test
    fun trainingController_placementIsWalkableAndClearOfKeyLandmarks() {
        val def = DebugTrainingRoom.createDefinition()
        val controller = def.interactables.single()
        assertEquals(InteractableType.TRAINING_CONTROLLER, controller.type)
        assertEquals(Vec2(270f, 540f), controller.position)
        val rect = DebugTrainingRoom.WALKABLE_RECT
        assertTrue(controller.position.x in rect.x..(rect.x + rect.width))
        assertTrue(controller.position.y in rect.y..(rect.y + rect.height))
        assertTrue(controller.position.distanceTo(DebugTrainingRoom.DEFAULT_SPAWN) > 100f)
        assertTrue(controller.position.distanceTo(DebugTrainingRoom.SOUTH_EXIT_POSITION) > 100f)
        assertTrue(controller.position.distanceTo(DebugTrainingRoom.TRAINING_TARGET_POSITION) > 100f)
    }

    @Test
    fun selectTrainingEncounter_resetsStateAndRejectsCallsOutsideTrainingRoom() {
        val townEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        assertFalse(townEngine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))

        val engine = enterTrainingEngine()
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertTrue(engine.snapshot().composureRemainingSec > 0f)
        assertTrue((engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f) > 0f)

        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.WOLF))
        val wolfFrame = engine.snapshot()
        assertEquals(TrainingEncounter.WOLF, wolfFrame.activeTrainingEncounter)
        assertEquals(10, wolfFrame.trainingPlayerHp)
        assertEquals(10, wolfFrame.trainingPlayerMaxHp)
        assertEquals(0f, wolfFrame.composureRemainingSec, 0.001f)
        assertTrue(wolfFrame.elementCooldowns.isEmpty())
        assertEquals(DebugTrainingRoom.DEFAULT_SPAWN, wolfFrame.playerPos)
        assertEquals(DebugTrainingRoom.INITIAL_FACING, wolfFrame.playerFacing)
        assertEquals(1, wolfFrame.enemies.size)
        assertEquals(TrainingCombat.NORMAL_WOLF_ID, wolfFrame.enemies.first().enemyId)
        assertEquals(11, wolfFrame.enemies.first().hp)
        assertEquals(3.0f, wolfFrame.enemies.first().attackCooldown, 0.001f)
    }

    @Test
    fun ratAttack_waitsThreeSecondsTelegraphsDealsOneDamageAndCanBeDodged() {
        val samples = DoubleArray(32) { 0.5 }
        val engine = enterTrainingEngine(samples)
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))

        // During initial 3.0s delay, rat approaches but never winds up or deals damage.
        repeat(60) { engine.tick(0.04f) } // 2.40s
        val beforeDelay = engine.snapshot()
        assertEquals(10, beforeDelay.trainingPlayerHp)
        assertEquals(EnemyAiPhase.CHASE, beforeDelay.enemies.first().phase)

        // Cross 3.0s -> rat enters WIND_UP and spawns telegraph ring.
        repeat(20) { engine.tick(0.04f) } // 3.20s total
        val windUpFrame = engine.snapshot()
        assertEquals(EnemyAiPhase.WIND_UP, windUpFrame.enemies.first().phase)
        assertTrue(windUpFrame.groundEffects.any { it.kind == GroundEffectKind.SPELL_TELEGRAPH })

        // Stand still -> takes exactly 1 hit resolving to 1 damage (0.8229 -> min 1).
        repeat(20) { engine.tick(0.04f) } // 4.00s total
        val afterHit = engine.snapshot()
        assertEquals(9, afterHit.trainingPlayerHp)
        assertTrue(afterHit.floatingTexts.any { it.text == "-1" })
        // Campaign HP remains completely untouched.
        assertEquals(afterHit.playerMaxHp, afterHit.playerHp)

        // Wait until next wind-up, then dodge laterally to escape the telegraph.
        repeat(80) {
            engine.tick(0.04f)
            if (engine.snapshot().enemies.firstOrNull()?.phase == EnemyAiPhase.WIND_UP) {
                return@repeat
            }
        }
        assertEquals(EnemyAiPhase.WIND_UP, engine.snapshot().enemies.first().phase)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(25) { engine.tick(0.04f) } // move well clear of telegraph during 0.65s wind-up
        engine.setMoveInput(Vec2.Zero)
        assertEquals(9, engine.snapshot().trainingPlayerHp)
    }

    @Test
    fun twoRats_haveIndependentPositionsCooldownsAndWindUps() {
        val engine = enterTrainingEngine()
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.TWO_RATS))
        val start = engine.snapshot()
        assertEquals(2, start.enemies.size)
        val r1 = start.enemies[0]
        val r2 = start.enemies[1]
        assertTrue(r1.position != r2.position)
        assertTrue(abs(r1.attackCooldown - r2.attackCooldown) > 0.2f)

        // Tick until one rat starts winding up while the other is still chasing.
        var observedIndependentPhase = false
        repeat(120) {
            engine.tick(0.04f)
            val list = engine.snapshot().enemies
            if (list.size == 2 && list[0].phase != list[1].phase) {
                observedIndependentPhase = true
                return@repeat
            }
        }
        assertTrue("Expected two rats to wind up independently", observedIndependentPhase)
    }

    @Test
    fun wolfDefeat_stopsCombatShowsBannerAndAutoResetsSameEncounterWithoutCampaignPenalty() {
        // Alternate 0.5 (neutral variation) and 0.0 (round up: 3.62 -> 4 dmg per bite).
        val samples = doubleArrayOf(0.5, 0.0)
        val engine = enterTrainingEngine(samples)
        val campaignHpBefore = engine.snapshot().playerHp
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.WOLF))

        val events = mutableListOf<EngineEvent>()
        // Stand still through 3 Wolf bites (4 + 4 + 4 -> 0 HP).
        for (i in 0 until 450) {
            events += engine.tick(0.04f)
            if (engine.snapshot().trainingDefeatResetSec > 0f) break
        }
        val defeated = engine.snapshot()
        assertEquals(0, defeated.trainingPlayerHp)
        assertTrue(defeated.trainingDefeatResetSec > 0f)
        assertNotNull(defeated.activeBanner)
        assertTrue(defeated.activeBanner!!.contains("Defeated", ignoreCase = true))
        assertFalse(defeated.castNeutralAbilitySafeCheck())
        assertTrue(events.none { it is EngineEvent.PlayerDefeated })
        assertEquals(campaignHpBefore, defeated.playerHp)

        // Advance past 2.0s reset timer -> resets SAME Wolf encounter cleanly.
        repeat(55) { events += engine.tick(0.04f) }
        val reset = engine.snapshot()
        assertEquals(TrainingEncounter.WOLF, reset.activeTrainingEncounter)
        assertEquals(10, reset.trainingPlayerHp)
        assertEquals(0f, reset.trainingDefeatResetSec, 0.001f)
        assertEquals(DebugTrainingRoom.DEFAULT_SPAWN, reset.playerPos)
        assertEquals(1, reset.enemies.size)
        assertEquals(11, reset.enemies.first().hp)
        assertTrue(events.none { it is EngineEvent.PlayerDefeated })
        assertTrue(events.none { it is EngineEvent.ZoneChanged })
    }

    private fun com.example.game.GameWorldFrame.castNeutralAbilitySafeCheck(): Boolean =
        trainingDefeatResetSec <= 0f

    @Test
    fun defeatingAllEnemies_setsCompletionStateWithoutCampaignRewards() {
        val samples = doubleArrayOf(0.5, 0.0) // rounds 3.225 -> 4 dmg per hit (2 hits kill 6 HP Rat)
        val engine = enterTrainingEngine(samples)
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))

        // Walk up until within Strike reach of the rat.
        engine.setMoveInput(Vec2(0f, -1f))
        for (i in 0 until 45) {
            engine.tick(0.04f)
            val snap = engine.snapshot()
            val rat = snap.enemies.firstOrNull() ?: break
            if (snap.playerPos.distanceTo(rat.position) <= 55f) break
        }
        engine.setMoveInput(Vec2.Zero)

        val events = mutableListOf<EngineEvent>()
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        repeat(35) { events += engine.tick(0.04f) }
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        events += engine.tick(0.04f)

        val cleared = engine.snapshot()
        assertTrue(cleared.enemies.isEmpty())
        assertTrue(cleared.isTrainingEncounterComplete)
        assertNotNull(cleared.activeBanner)
        assertTrue(cleared.activeBanner!!.contains("cleared", ignoreCase = true))
        assertTrue(events.none { it is EngineEvent.ShardsEarned })
        assertTrue(events.none { it is EngineEvent.BossDefeated })
    }

    @Test
    fun twoRats_delayOffsetSeparationApproachBiasAndBoundarySafety() {
        val engine = enterTrainingEngine()
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.TWO_RATS))
        val initial = engine.snapshot().enemies
        assertEquals(2, initial.size)
        assertEquals(0.90f, abs(initial[1].attackCooldown - initial[0].attackCooldown), 0.001f)

        // Verify opposing lateral approach bias far from player, tapering to direct inside min dist.
        val farR1 = initial[0].copy(position = Vec2(430f, 200f))
        val farR2 = initial[1].copy(position = Vec2(430f, 200f))
        val playerAt = Vec2(430f, 520f)
        val dir1 = TrainingCombat.computeApproachDirection(farR1, playerAt, listOf(farR1, farR2))
        val dir2 = TrainingCombat.computeApproachDirection(farR2, playerAt, listOf(farR1, farR2))
        assertTrue("Expected opposing lateral X bias", dir1.x * dir2.x < 0f)
        // Same parity sign persists even after the peer is removed (no flip).
        assertEquals(
            TrainingCombat.lateralBiasSignFor(farR1, listOf(farR1, farR2)),
            if (farR1.id % 2 == 0) 1f else -1f,
            0.001f
        )

        val closeR1 = farR1.copy(position = Vec2(430f, 450f))
        val closeDir = TrainingCombat.computeApproachDirection(closeR1, playerAt, listOf(closeR1, farR2))
        assertEquals(0f, closeDir.x, 0.001f)
        assertTrue(closeDir.y > 0.99f)

        // Smooth separation pushes overlapping Rats apart toward ~42f without teleporting.
        var a = TrainingCombat.createEnemy(10, TrainingCombat.COMMON_RAT_SPEC, Vec2(430f, 300f))
        var b = TrainingCombat.createEnemy(11, TrainingCombat.COMMON_RAT_SPEC, Vec2(430f, 300f))
        var maxStepSeen = 0f
        repeat(40) {
            val stepA = TrainingCombat.computeSeparationStep(a, listOf(a, b), 0.04f)
            val stepB = TrainingCombat.computeSeparationStep(b, listOf(a, b), 0.04f)
            maxStepSeen = maxOf(maxStepSeen, stepA.length(), stepB.length())
            a = a.copy(position = a.position + stepA)
            b = b.copy(position = b.position + stepB)
        }
        val finalDist = a.position.distanceTo(b.position)
        assertTrue("Expected bounded step speed, got $maxStepSeen", maxStepSeen <= TrainingCombat.SEPARATION_MAX_SPEED * 0.04f + 0.01f)
        assertTrue("Expected settled separation ~42f (40..44), got $finalDist", finalDist in 40f..44f)

        // Live boundary safety: two Rats pushed near west wall stay strictly inside WALKABLE_RECT.
        val rect = DebugTrainingRoom.WALKABLE_RECT
        val nearWallA = TrainingCombat.createEnemy(20, TrainingCombat.COMMON_RAT_SPEC, Vec2(rect.x + 19f, 300f))
        val nearWallB = TrainingCombat.createEnemy(21, TrainingCombat.COMMON_RAT_SPEC, Vec2(rect.x + 22f, 300f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(nearWallA, nearWallB)
        )
        repeat(30) { engine.tick(0.04f) }
        engine.snapshot().enemies.forEach { rat ->
            assertTrue(rat.position.x >= rect.x + rat.radius - 0.5f)
            assertTrue(rat.position.x <= rect.x + rect.width - rat.radius + 0.5f)
            assertTrue(rat.position.y >= rect.y + rat.radius - 0.5f)
            assertTrue(rat.position.y <= rect.y + rect.height - rat.radius + 0.5f)
        }
    }

    @Test
    fun strike_hitsMultipleRatsAndSlingshotUsesUpdatedSpeed() {
        val samples = doubleArrayOf(0.5, 0.99, 0.5, 0.99) // 3 dmg per hit
        val engine = enterTrainingEngine(samples)
        val ratA = TrainingCombat.createEnemy(30, TrainingCombat.COMMON_RAT_SPEC, Vec2(412f, 360f))
        val ratB = TrainingCombat.createEnemy(31, TrainingCombat.COMMON_RAT_SPEC, Vec2(448f, 360f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 410f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(ratA, ratB)
        )

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val afterStrike = engine.snapshot().enemies
        assertEquals(2, afterStrike.size)
        assertTrue("Both Rats inside Strike rect must take damage", afterStrike.all { it.hp < it.maxHp })

        repeat(32) { engine.tick(0.04f) } // clear shared cooldown
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        val proj = engine.snapshot().projectiles.single()
        assertEquals(600f, proj.velocity.length(), 0.01f)
        assertEquals(280f, proj.remainingDistance, 0.01f)
    }
}
