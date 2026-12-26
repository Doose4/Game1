package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyCatalog
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.movement.CollisionSystem
import com.example.game.progression.CharacterStatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class NeutralLiveCombatTest {

    private fun enterTrainingEngine(
        randomSamples: DoubleArray = doubleArrayOf(0.5, 0.99, 0.5, 0.99),
        kitingAutoAim: Boolean = false
    ): GameEngine {
        var idx = 0
        val rng = DamageRandomSource { randomSamples[idx++ % randomSamples.size] }
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = rng
        )
        engine.setKitingAutoAim(kitingAutoAim)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(100) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        throw AssertionError("Failed to enter DEBUG_TRAINING.")
    }

    private fun dummyAt(id: Int, pos: Vec2, hp: Int = 6): EnemyEntity =
        DebugTrainingRoom.createTrainingTarget(id).copy(position = pos, homePosition = pos, hp = hp, maxHp = 6)

    private fun customTrainingZone(obstacles: List<ObstacleRect> = emptyList()): ZoneDefinition =
        DebugTrainingRoom.createDefinition().copy(
            obstacles = obstacles,
            walkableRects = listOf(RoomRect(80f, 80f, 700f, 600f))
        )

    // --- TRAINING TARGET ---

    @Test
    fun trainingTarget_spawnsCorrectlyRemainsStationaryTakesDamageRespawnsWithoutRewards() {
        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.99, 0.5, 0.99)) // resolves to 3 damage each
        val initial = engine.snapshot()
        assertTrue(initial.isLiveNeutralCombatActive)
        assertEquals(1, initial.enemies.size)
        val target = initial.enemies.first()
        assertTrue(target.isTrainingTarget)
        assertEquals(Vec2(430f, 320f), target.position)
        assertEquals(6, target.hp)
        assertEquals(6, target.maxHp)
        assertEquals(ElementType.NEUTRAL, target.element)
        assertEquals(20f, target.radius, 0.001f)
        assertNull(EnemyCatalog.findById(DebugTrainingRoom.TRAINING_TARGET_ID))

        // Stationary and non-attacking across ticks.
        val hpBefore = initial.playerHp
        repeat(40) {
            val events = engine.tick(0.05f)
            assertTrue(events.none { it is EngineEvent.ShardsEarned || it is EngineEvent.BossDefeated })
        }
        assertEquals(Vec2(430f, 320f), engine.snapshot().enemies.first().position)
        assertEquals(hpBefore, engine.snapshot().playerHp)

        // Two unbuffed Slingshots defeat target (3 + 3 = 6), zero rewards.
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        val hit1Events = mutableListOf<EngineEvent>()
        repeat(15) { hit1Events += engine.tick(0.04f) } // 0.60s: hit ~0.35s, floating text still visible
        assertEquals(3, engine.snapshot().enemies.first().hp)
        assertTrue(engine.snapshot().floatingTexts.any { it.text == "3" })
        assertTrue(hit1Events.none { it is EngineEvent.ShardsEarned || it is EngineEvent.BossDefeated })

        // Wait past remaining 1.50s cooldown and defeat.
        repeat(25) { engine.tick(0.04f) } // +1.00s (total 1.60s)
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        val defeatEvents = mutableListOf<EngineEvent>()
        repeat(15) { defeatEvents += engine.tick(0.04f) } // 0.60s: hits & defeats target
        assertTrue(engine.snapshot().enemies.isEmpty())
        assertTrue(engine.snapshot().trainingTargetRespawnSec > 0f)
        assertTrue(defeatEvents.none { it is EngineEvent.ShardsEarned || it is EngineEvent.BossDefeated })

        // Respawn after 1.50s total from defeat.
        repeat(35) { engine.tick(0.05f) } // +1.75s
        val respawned = engine.snapshot().enemies
        assertEquals(1, respawned.size)
        assertEquals(6, respawned.first().hp)
        assertEquals(Vec2(430f, 320f), respawned.first().position)
    }

    @Test
    fun leavingTrainingRoom_clearsTemporaryCombatState() {
        val engine = enterTrainingEngine()
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertTrue(engine.snapshot().composureRemainingSec > 0f)
        assertTrue((engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f) > 0f)

        // Leave via preset disable.
        assertTrue(engine.setDebugTrainingRoomEnabled(false))
        val after = engine.snapshot()
        assertEquals(ZoneId.TOWN_HAVEN.name, after.zone.id)
        assertFalse(after.isLiveNeutralCombatActive)
        assertEquals(0f, after.composureRemainingSec, 0.001f)
        assertEquals(0f, after.neutralCastLockSec, 0.001f)
        assertEquals(0f, after.trainingTargetRespawnSec, 0.001f)
        assertNull(after.elementCooldowns[ElementType.NEUTRAL])
        assertTrue(after.enemies.isEmpty())
        assertTrue(after.projectiles.isEmpty())
        assertTrue(after.groundEffects.isEmpty())
    }

    // --- STRIKE ---

    @Test
    fun strikeGeometry_hitsFrontEdgeAndRotatedFacingAndMissesBehindAndSides() {
        val origin = Vec2(430f, 400f)
        // Front center
        assertTrue(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(430f, 350f), 20f))
        // Exact front edge (70 + 20 = 90)
        assertTrue(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(430f, 310f), 20f))
        // Just beyond front edge
        assertFalse(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(430f, 309f), 20f))
        // Behind origin beyond circle radius
        assertFalse(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(430f, 421f), 20f))
        // Lateral boundary (halfWidth 24 + radius 20 = 44)
        assertTrue(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(474f, 360f), 20f))
        assertFalse(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(0f, -1f), 70f, 24f, Vec2(475f, 360f), 20f))
        // Rotated facing (east)
        assertTrue(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(1f, 0f), 70f, 24f, Vec2(490f, 415f), 20f))
        assertFalse(CollisionSystem.intersectsOrientedRectCircle(origin, Vec2(1f, 0f), 70f, 24f, Vec2(430f, 350f), 20f))
    }

    @Test
    fun strike_hitsOncePerTargetProducesExpectedRawAndResolvedDamageAndDefeatsInTwoHits() {
        // Sample 0.5 -> zero variation; sample 0.99 -> rounds 3.225... to 3; sample 0.1 -> rounds to 4.
        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.99, 0.5, 0.1))
        val target = dummyAt(900, Vec2(430f, 350f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(target)
        )

        val stats = CharacterStatsCalculator.calculate(characterLevel = 0)
        val raw = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = stats,
            useCloseAttack = true,
            defenderDefenseHundredths = 470L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertTrue(abs(raw.finalRawDamage - 3.2251968504) < 1e-6)

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val frame1 = engine.snapshot()
        assertEquals(3, frame1.enemies.first().hp)
        assertEquals(1.20f, frame1.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
        assertEquals(0.12f, frame1.neutralCastLockSec, 0.001f)
        val slash = frame1.groundEffects.firstOrNull { it.kind == GroundEffectKind.RECT_SLASH }
        assertNotNull(slash)
        assertEquals(0, slash!!.damage)
        assertEquals(70f, slash.length, 0.001f)
        assertEquals(48f, slash.width, 0.001f)
        assertEquals(0.12f, slash.totalSec, 0.001f)

        // Advance past visual (0.12s) and cooldown (1.20s): visual does not tick damage again.
        repeat(32) { engine.tick(0.04f) }
        assertTrue(engine.snapshot().groundEffects.isEmpty())
        assertEquals(3, engine.snapshot().enemies.first().hp)

        // Second hit resolves to 4 -> defeats target (3 -> 0).
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertTrue(engine.snapshot().enemies.isEmpty())
        assertEquals(1.50f, engine.snapshot().trainingTargetRespawnSec, 0.001f)
    }

    @Test
    fun strike_blockedBySolidObstacleAndMissStillStartsCooldown() {
        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.99))
        val wall = ObstacleRect(390f, 365f, 80f, 16f, ObstacleKind.STONE_PILLAR)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(obstacles = listOf(wall)),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(dummyAt(901, Vec2(430f, 340f)))
        )

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val after = engine.snapshot()
        assertEquals(6, after.enemies.first().hp) // blocked by obstacle
        assertEquals(1.20f, after.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
    }

    @Test
    fun strike_missesTargetBehindWhenAutoAimDisabled() {
        val engine = enterTrainingEngine(kitingAutoAim = false)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, 1f), // facing away from dummy at y=350
            extraEnemies = listOf(dummyAt(902, Vec2(430f, 350f)))
        )

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertEquals(6, engine.snapshot().enemies.first().hp)
        assertEquals(1.20f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
    }

    // --- SLINGSHOT ---

    @Test
    fun slingshot_equalRawToStrikeNonPiercingNoAoeFirstTargetAndAntiTunneling() {
        val stats = CharacterStatsCalculator.calculate(characterLevel = 0)
        val rawStrike = CombatDamageCalculator.calculateOutgoingFromStats(
            stats, useCloseAttack = true, 470L, 0.32, 1.0, 1
        ).finalRawDamage
        val rawSlingshot = CombatDamageCalculator.calculateOutgoingFromStats(
            stats, useCloseAttack = false, 470L, 0.32, 1.0, 1
        ).finalRawDamage
        assertEquals(rawStrike, rawSlingshot, 1e-12)

        val engine = enterTrainingEngine(doubleArrayOf(0.5, 0.99))
        val first = dummyAt(910, Vec2(430f, 350f))
        val behind = dummyAt(911, Vec2(430f, 280f))
        val side = dummyAt(912, Vec2(475f, 350f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(),
            spawnPos = Vec2(430f, 450f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(first, behind, side)
        )

        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertEquals(1, engine.snapshot().projectiles.size)
        val proj = engine.snapshot().projectiles.first()
        assertFalse(proj.piercing)
        assertEquals(0f, proj.aoeOnHitRadius, 0.001f)
        assertEquals(600f, proj.velocity.length(), 0.01f)
        assertEquals(280f, proj.remainingDistance, 0.01f)

        // Supported max frame interval (0.05f * 600 = 30u/tick) across thin target hits ONLY the first target without tunneling.
        val thinTarget = dummyAt(910, Vec2(430f, 350f)).copy(radius = 1f)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(),
            spawnPos = Vec2(430f, 450f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(thinTarget, behind, side)
        )
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        repeat(10) { engine.tick(0.05f) } // 0.50s = 260u max travel
        val after = engine.snapshot()
        assertTrue(after.projectiles.isEmpty())
        assertEquals(3, after.enemies.first { it.id == 910 }.hp)
        assertEquals(6, after.enemies.first { it.id == 911 }.hp)
        assertEquals(6, after.enemies.first { it.id == 912 }.hp)
    }

    @Test
    fun slingshot_expiresAtMaxRangeAndStopsOnObstacle() {
        val engine = enterTrainingEngine()
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(),
            spawnPos = Vec2(430f, 600f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(dummyAt(920, Vec2(430f, 250f))) // 350u away > 280u max range
        )
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        repeat(20) { engine.tick(0.04f) }
        assertTrue(engine.snapshot().projectiles.isEmpty())
        assertEquals(6, engine.snapshot().enemies.first().hp)

        // Thin obstacle blocks projectile at max supported 0.05f frame step.
        val wall = ObstacleRect(390f, 390f, 80f, 4f, ObstacleKind.STONE_PILLAR)
        engine.loadDebugTrainingZoneForTest(
            targetZone = customTrainingZone(obstacles = listOf(wall)),
            spawnPos = Vec2(430f, 450f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(dummyAt(921, Vec2(430f, 320f)))
        )
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        repeat(8) { engine.tick(0.05f) } // 0.40s = 208u travel
        assertTrue(engine.snapshot().projectiles.isEmpty())
        assertEquals(6, engine.snapshot().enemies.first().hp)
    }

    // --- COMPOSURE ---

    @Test
    fun composure_applies5PercentNoStackRefreshesAndExpiresCleanly() {
        val engine = enterTrainingEngine()
        val base = engine.currentNeutralCombatStats()
        assertEquals(800L, base.closeAttackHundredths)
        assertEquals(800L, base.farAttackHundredths)
        assertEquals(800L, base.defenseHundredths)

        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        val buffed = engine.currentNeutralCombatStats()
        assertEquals(840L, buffed.closeAttackHundredths)
        assertEquals(840L, buffed.farAttackHundredths)
        assertEquals(840L, buffed.defenseHundredths)
        assertEquals(4.0f, engine.snapshot().composureRemainingSec, 0.001f)
        assertEquals(6, engine.snapshot().enemies.first().hp) // zero direct damage

        // Invalid reapplication during 1.50s cooldown does not refresh.
        repeat(10) { engine.tick(0.05f) } // 0.50s elapsed -> 3.50s remaining
        assertFalse(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertEquals(3.50f, engine.snapshot().composureRemainingSec, 0.05f)
        assertEquals(1.00f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.05f)

        // Legal reapplication after cooldown refreshes to 4.0s without stacking.
        repeat(22) { engine.tick(0.05f) } // total 1.60s elapsed
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertEquals(4.0f, engine.snapshot().composureRemainingSec, 0.001f)
        assertEquals(840L, engine.currentNeutralCombatStats().closeAttackHundredths)

        // Expiration restores exact base stats.
        repeat(85) { engine.tick(0.05f) } // 4.25s elapsed
        assertEquals(0f, engine.snapshot().composureRemainingSec, 0.001f)
        assertEquals(800L, engine.currentNeutralCombatStats().closeAttackHundredths)
        assertEquals(800L, engine.currentNeutralCombatStats().farAttackHundredths)
        assertEquals(800L, engine.currentNeutralCombatStats().defenseHundredths)
    }

    // --- SHARED COOLDOWNS & MOVEMENT ---

    @Test
    fun sharedCooldowns_lockAllNeutralAbilitiesWithoutAffectingUnequippedElements() {
        val engine = enterTrainingEngine()

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertEquals(1.20f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
        assertNull(engine.snapshot().elementCooldowns[ElementType.FIRE])
        assertNull(engine.snapshot().elementCooldowns[ElementType.WATER])
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertFalse(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertEquals(1.20f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)

        repeat(23) { engine.tick(0.05f) } // 1.15s — still locked
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        repeat(2) { engine.tick(0.05f) } // 1.25s — unlocked
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertEquals(1.50f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
        assertFalse(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertFalse(engine.castNeutralAbility(NeutralAbility.COMPOSURE))

        repeat(29) { engine.tick(0.05f) } // 1.45s — still locked
        assertFalse(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        repeat(2) { engine.tick(0.05f) } // 1.55s — unlocked
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertEquals(1.50f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
        assertFalse(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
    }

    @Test
    fun movement_remainsFullSpeedDuringNeutralCastLocksAndPreservesLegacySlowdown() {
        val neutralEngine = enterTrainingEngine()
        val start = neutralEngine.snapshot().playerPos
        assertTrue(neutralEngine.castNeutralAbility(NeutralAbility.STRIKE))
        assertEquals(0.12f, neutralEngine.snapshot().neutralCastLockSec, 0.001f)
        neutralEngine.setMoveInput(Vec2(1f, 0f))
        repeat(2) { neutralEngine.tick(0.05f) } // 0.10s total within 0.12s cast lock
        val movedNeutral = neutralEngine.snapshot().playerPos.x - start.x
        assertEquals(27.2f, movedNeutral, 0.2f) // 272 * 0.10 * 1.00

        // Legacy spell still applies 0.58f cast lock slowdown.
        val legacyEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        val legStart = legacyEngine.snapshot().playerPos
        assertTrue(legacyEngine.castSpell(ElementType.NEUTRAL, SpellTier.FAST))
        legacyEngine.setMoveInput(Vec2(1f, 0f))
        repeat(2) { legacyEngine.tick(0.05f) } // 0.10s total within 0.12s legacy cast lock
        val movedLegacy = legacyEngine.snapshot().playerPos.x - legStart.x
        assertEquals(272f * 0.58f * 0.10f, movedLegacy, 0.2f)
    }

    @Test
    fun castNeutralAbility_rejectedOutsideTrainingRoomOrWhenDebugDisabled() {
        val townEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        assertFalse(townEngine.isLiveNeutralCombatActive())
        assertFalse(townEngine.castNeutralAbility(NeutralAbility.STRIKE))
        assertFalse(townEngine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertFalse(townEngine.castNeutralAbility(NeutralAbility.COMPOSURE))
    }
}
