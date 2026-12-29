package com.example

import com.example.data.CampaignSave
import com.example.game.CombatSlot
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ProjectileVisual
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbility
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.NeutralAbility
import com.example.game.combat.StoneguardState
import com.example.game.combat.TRAINING_CHARACTER_LEVEL_PRESETS
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.CharacterStatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarthCombatTest {

    private fun enterTrainingEngine(fixedSample: Double = 0.5): GameEngine {
        val rng = DamageRandomSource { fixedSample }
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = rng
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

    private fun makeRat(id: Int, pos: Vec2, hp: Int = 50): EnemyEntity = EnemyEntity(
        id = id,
        enemyId = TrainingCombat.COMMON_RAT_ID,
        position = pos,
        homePosition = pos,
        hp = hp,
        maxHp = hp,
        facing = Vec2(0f, 1f),
        archetype = null,
        element = ElementType.NEUTRAL,
        radius = TrainingCombat.COMMON_RAT_SPEC.radius,
        isMiniBoss = false,
        isBoss = false,
        isTrainingEnemy = true
    )

    private fun tickFor(engine: GameEngine, totalSec: Float, dt: Float = 0.05f): List<EngineEvent> {
        val allEvents = mutableListOf<EngineEvent>()
        var remaining = totalSec
        while (remaining > 1e-4f) {
            val step = minOf(dt, remaining)
            allEvents += engine.tick(step)
            remaining -= step
        }
        return allEvents
    }

    @Test
    fun trainingPresets_defaultsSlotsLevelStatsAndOpeningIsolation() {
        val engine = enterTrainingEngine()
        val initial = engine.snapshot()
        assertEquals(0, initial.trainingCharacterLevelPreset)
        assertEquals(TrainingAbilityPreset.NEUTRAL_ONLY, initial.trainingAbilityPreset)
        assertEquals(ElementType.NEUTRAL, initial.effectiveLiveCombatLoadout.equippedIn(CombatSlot.CENTER))
        assertNull(initial.effectiveLiveCombatLoadout.equippedIn(CombatSlot.LEFT))
        assertNull(initial.effectiveLiveCombatLoadout.equippedIn(CombatSlot.RIGHT))
        assertNull(initial.effectiveLiveCombatLoadout.equippedIn(CombatSlot.TOP))
        assertEquals(setOf(ElementType.NEUTRAL), initial.effectiveLiveElements)
        assertTrue(initial.unlockedEarthAbilities.isEmpty())

        // Verify all 6 level presets use CharacterStatsCalculator with zero training/charms/gear.
        assertEquals(listOf(0, 2, 5, 15, 30, 50), TRAINING_CHARACTER_LEVEL_PRESETS)
        for (level in TRAINING_CHARACTER_LEVEL_PRESETS) {
            assertTrue(engine.setTrainingCharacterLevelPreset(level))
            val expected = CharacterStatsCalculator.calculate(characterLevel = level)
            val snap = engine.snapshot()
            assertEquals(expected.maxHpWhole.toInt(), snap.trainingPlayerMaxHp)
            assertEquals(expected.maxHpWhole.toInt(), snap.trainingPlayerHp)
            assertEquals(expected, engine.currentNeutralCombatStats())
        }
        // Invalid level rejected.
        assertFalse(engine.setTrainingCharacterLevelPreset(12))

        // Earth Trainer unlocks ONLY Stonebreaker (TAP); FLICK_UP & FLICK_DOWN rejected with no cooldown.
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_TRAINER))
        val trainerSnap = engine.snapshot()
        assertEquals(ElementType.NEUTRAL, trainerSnap.effectiveLiveCombatLoadout.equippedIn(CombatSlot.CENTER))
        assertEquals(ElementType.EARTH, trainerSnap.effectiveLiveCombatLoadout.equippedIn(CombatSlot.LEFT))
        assertNull(trainerSnap.effectiveLiveCombatLoadout.equippedIn(CombatSlot.RIGHT))
        assertNull(trainerSnap.effectiveLiveCombatLoadout.equippedIn(CombatSlot.TOP))
        assertEquals(setOf(EarthAbility.STONEBREAKER), trainerSnap.unlockedEarthAbilities)
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertTrue(engine.snapshot().elementCooldowns.isEmpty())
        assertNull(engine.snapshot().pendingLiveCastElement)

        // Switching to Opening Sequence forces Lv 0 & Neutral Only even with presets set to Lv 50 + Earth Complete.
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE))
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE))
        val openSnap = engine.snapshot()
        assertEquals(10, openSnap.trainingPlayerMaxHp)
        assertEquals(setOf(ElementType.NEUTRAL), openSnap.effectiveLiveElements)
        assertTrue(openSnap.unlockedEarthAbilities.isEmpty())
        assertNull(openSnap.effectiveLiveCombatLoadout.equippedIn(CombatSlot.LEFT))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertTrue(engine.snapshot().elementCooldowns.isEmpty())
    }

    @Test
    fun stonebreaker_windupMoveLockCooldownAtReleaseMultiTargetObstacleAndDamageFormula() {
        val engine = enterTrainingEngine(fixedSample = 0.5)
        engine.setKitingAutoAim(false)
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_TRAINER))
        assertTrue(engine.setTrainingCharacterLevelPreset(5))

        // Spawn two targets inside the 72x85 forward rectangle, one outside, one behind obstacle.
        val zoneWithWall = DebugTrainingRoom.createDefinition().copy(
            obstacles = listOf(ObstacleRect(x = 415f, y = 460f, width = 95f, height = 10f, kind = ObstacleKind.CASTLE_WALL))
        )
        val playerSpawn = Vec2(430f, 520f)
        val ratHitLeft = makeRat(901, Vec2(400f, 480f), hp = 50)
        val ratHitRight = makeRat(902, Vec2(460f, 480f), hp = 50)
        val ratBlocked = makeRat(903, Vec2(430f, 445f), hp = 50) // behind obstacle
        val ratTooFar = makeRat(904, Vec2(430f, 390f), hp = 50) // beyond reach + radius
        engine.loadDebugTrainingZoneForTest(
            targetZone = zoneWithWall,
            spawnPos = playerSpawn,
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(ratHitLeft, ratHitRight, ratBlocked, ratTooFar)
        )

        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        val windUpSnap = engine.snapshot()
        // Cooldown NOT applied yet during windup!
        assertNull(windUpSnap.elementCooldowns[ElementType.EARTH])
        assertNull(windUpSnap.elementCooldowns[ElementType.NEUTRAL])
        assertEquals(ElementType.EARTH, windUpSnap.pendingLiveCastElement)
        assertEquals(CombatKeyGesture.TAP, windUpSnap.pendingLiveCastGesture)
        assertTrue(windUpSnap.groundEffects.any { it.kind == GroundEffectKind.RECT_PREP })
        // Cannot start another attack or Stoneguard while pending windup is active.
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))

        // Walk east during windup: speed should be 65% of 272 = 176.8 units/sec, facing stays committed NORTH.
        engine.setMoveInput(Vec2(1f, 0f))
        val beforeMove = engine.snapshot().playerPos
        tickFor(engine, 0.20f, dt = 0.05f)
        val afterMove = engine.snapshot().playerPos
        assertEquals(272f * 0.65f * 0.20f, afterMove.x - beforeMove.x, 0.5f)
        assertTrue(engine.snapshot().enemies.all { it.hp == 50 }) // unreleased!
        engine.setMoveInput(Vec2.Zero)

        // Advance remaining 0.10s -> release triggers!
        val events = tickFor(engine, 0.12f, dt = 0.02f)
        val releaseSnap = engine.snapshot()
        assertNull(releaseSnap.pendingLiveCastElement)
        assertEquals(EarthAbilitySpecs.STONEBREAKER_COOLDOWN_SEC, releaseSnap.elementCooldowns[ElementType.EARTH] ?: 0f, 0.05f)
        assertEquals(EarthAbilitySpecs.STONEBREAKER_COOLDOWN_SEC * 0.5f, releaseSnap.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.05f)
        assertTrue(releaseSnap.neutralCastLockSec > 0.15f)
        assertEquals(EarthAbilitySpecs.STONEBREAKER_KNOCKBACK_TARGET_UNITS, releaseSnap.lastKnockbackTargetUnits, 0.01f)
        assertTrue(releaseSnap.groundEffects.any { it.kind == GroundEffectKind.RECT_SLASH && it.element == ElementType.EARTH })

        // Verify exact A2.2 damage calculation with Earth level 1 and effectiveness 1.0.
        val lv5Stats = CharacterStatsCalculator.calculate(characterLevel = 5)
        val expectedRaw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = lv5Stats.closeAttackHundredths,
            defenseStatHundredths = TrainingCombat.COMMON_RAT_SPEC.defenseHundredths,
            abilityPower = EarthAbilitySpecs.STONEBREAKER_POWER,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        val expectedDmg = CombatDamageResolver.resolve(
            damageResult = expectedRaw,
            randomSource = DamageRandomSource { 0.5 },
            config = CombatDamageResolutionConfig.DEFAULT
        ).finalDamage.toInt()

        val enemiesById = releaseSnap.enemies.associateBy { it.id }
        assertEquals(50 - expectedDmg, enemiesById.getValue(901).hp) // open lane, no wall impact
        assertEquals(50 - expectedDmg - 1, enemiesById.getValue(902).hp) // knocked 55f north into obstacle (1 HP wall impact)
        assertEquals(50, enemiesById.getValue(903).hp) // obstacle blocked
        assertEquals(50, enemiesById.getValue(904).hp) // out of range
        val kbEvents = events.filterIsInstance<EngineEvent.KnockbackTargetRecorded>()
        assertEquals(2, kbEvents.size)
        assertTrue(kbEvents.all { it.targetUnits == 55f && it.element == ElementType.EARTH })
    }

    @Test
    fun boulderToss_windupSweptFirstHitObstacleStopAndCooldownOnMiss() {
        val engine = enterTrainingEngine(fixedSample = 0.5)
        engine.setKitingAutoAim(false)
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE))
        assertTrue(engine.setTrainingCharacterLevelPreset(5))

        // Two collinear Rats along NORTH: Boulder Toss must hit only the FIRST one (no piercing/splash).
        val zone = DebugTrainingRoom.createDefinition()
        val firstRat = makeRat(910, Vec2(430f, 380f), hp = 50)
        val secondRat = makeRat(911, Vec2(430f, 310f), hp = 50)
        engine.loadDebugTrainingZoneForTest(
            targetZone = zone,
            spawnPos = Vec2(430f, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(firstRat, secondRat)
        )

        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        assertNull(engine.snapshot().elementCooldowns[ElementType.EARTH])

        // Verify 40% movement speed during 0.65s windup.
        engine.setMoveInput(Vec2(1f, 0f))
        val p0 = engine.snapshot().playerPos
        tickFor(engine, 0.25f, dt = 0.05f)
        assertEquals(272f * 0.40f * 0.25f, engine.snapshot().playerPos.x - p0.x, 0.5f)
        engine.setMoveInput(Vec2.Zero)

        // Release at 0.65s.
        tickFor(engine, 0.42f, dt = 0.02f)
        val released = engine.snapshot()
        assertEquals(EarthAbilitySpecs.BOULDER_TOSS_COOLDOWN_SEC, released.elementCooldowns[ElementType.EARTH] ?: 0f, 0.05f)
        assertEquals(EarthAbilitySpecs.BOULDER_TOSS_COOLDOWN_SEC * 0.5f, released.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.05f)
        assertEquals(EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS, released.lastKnockbackTargetUnits, 0.01f)
        val boulder = released.projectiles.single()
        assertEquals(ProjectileVisual.BOULDER, boulder.visual)
        assertEquals(EarthAbilitySpecs.BOULDER_TOSS_RADIUS, boulder.radius, 0.01f)
        assertEquals(EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS, boulder.knockbackTargetUnits, 0.01f)
        assertFalse(boulder.piercing)

        // Advance until boulder reaches the first Rat (moving west so shot travels straight north from release point — reposition firstRat cleanly to release x).
        val releaseX = released.playerPos.x
        val alignedZone = DebugTrainingRoom.createDefinition()
        engine.loadDebugTrainingZoneForTest(
            targetZone = alignedZone,
            spawnPos = Vec2(releaseX, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(
                makeRat(920, Vec2(releaseX, 380f), hp = 50),
                makeRat(921, Vec2(releaseX, 300f), hp = 50)
            )
        )
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val events = tickFor(engine, 1.50f, dt = 0.02f)
        val afterHit = engine.snapshot()
        assertTrue(afterHit.projectiles.isEmpty())
        val map = afterHit.enemies.associateBy { it.id }
        assertTrue("First rat should be hit", map.getValue(920).hp < 50)
        assertEquals("Second rat must NOT be pierced", 50, map.getValue(921).hp)
        assertTrue(events.any { it is EngineEvent.KnockbackTargetRecorded && it.targetUnits == 90f })

        // Missed shot aimed away from enemies still consumes cooldown on release.
        engine.loadDebugTrainingZoneForTest(
            targetZone = alignedZone,
            spawnPos = Vec2(430f, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(makeRat(922, Vec2(700f, 520f), hp = 50))
        )
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        tickFor(engine, 0.70f, dt = 0.02f)
        assertTrue((engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f) > 2.0f)
    }

    @Test
    fun pendingCastCancellation_clearsWithoutDamageProjectileOrOffensiveCooldownAndKeepsUnrelatedCd() {
        val engine = enterTrainingEngine()
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE))

        // First trigger Composure so Neutral has an unrelated cooldown (~1.50s -> Earth gets 0.75s).
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN))
        tickFor(engine, 0.80f, dt = 0.05f)
        val neutralCdBefore = engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f
        assertTrue(neutralCdBefore > 0.5f)
        assertNull(engine.snapshot().elementCooldowns[ElementType.EARTH])

        // Start Boulder Toss windup, then cancel cleanly before release.
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        tickFor(engine, 0.20f, dt = 0.05f)
        assertNotNull(engine.snapshot().pendingLiveCastElement)
        assertTrue(engine.cancelPendingLiveCast())

        val afterCancel = engine.snapshot()
        assertNull(afterCancel.pendingLiveCastElement)
        assertTrue(afterCancel.projectiles.isEmpty())
        assertTrue(afterCancel.groundEffects.none { it.kind == GroundEffectKind.SPELL_TELEGRAPH && it.fromPlayer })
        // Offensive Earth cooldown NOT applied; unrelated Neutral cooldown preserved!
        assertNull(afterCancel.elementCooldowns[ElementType.EARTH])
        assertEquals(neutralCdBefore - 0.20f, afterCancel.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.08f)
    }

    @Test
    fun stoneguard_halfUpRoundingActivationRulesCoexistenceAndMultiplicativeMovement() {
        // Exact half-up rounding check across all level presets.
        assertEquals(1, EarthAbilitySpecs.computeStoneguardTempHp(10)) // 1.0 -> 1
        assertEquals(1, EarthAbilitySpecs.computeStoneguardTempHp(14)) // 1.4 -> 1
        assertEquals(2, EarthAbilitySpecs.computeStoneguardTempHp(15)) // 1.5 -> 2 (half-up!)
        assertEquals(3, EarthAbilitySpecs.computeStoneguardTempHp(25)) // 2.5 -> 3
        for (lvl in TRAINING_CHARACTER_LEVEL_PRESETS) {
            val maxHp = CharacterStatsCalculator.calculate(characterLevel = lvl).maxHpWhole.toInt()
            val expected = maxOf(1L, (maxHp.toLong() * 10L + 50L) / 100L).toInt()
            assertEquals("Level $lvl maxHp=$maxHp", expected, EarthAbilitySpecs.computeStoneguardTempHp(maxHp))
        }

        val engine = enterTrainingEngine()
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE))
        assertTrue(engine.setTrainingCharacterLevelPreset(50))

        // Composure + Stoneguard coexistence.
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN))
        assertTrue(engine.snapshot().composureRemainingSec > 3.5f)
        // Wait for Neutral's 0.75s shared CD on Earth to expire.
        tickFor(engine, 0.80f, dt = 0.05f)

        val expectedShield = EarthAbilitySpecs.computeStoneguardTempHp(engine.snapshot().trainingPlayerMaxHp)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        val guardSnap = engine.snapshot()
        assertEquals(expectedShield, guardSnap.stoneguardTempHp)
        assertEquals(10.0f, guardSnap.stoneguardRemainingSec, 0.05f)
        assertEquals(EarthAbilitySpecs.STONEGUARD_COOLDOWN_SEC, guardSnap.elementCooldowns[ElementType.EARTH] ?: 0f, 0.05f)
        assertEquals(EarthAbilitySpecs.STONEGUARD_OTHER_COOLDOWN_SEC, guardSnap.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.05f)
        assertEquals(EarthAbilitySpecs.STONEGUARD_CAST_LOCK_SEC, guardSnap.neutralCastLockSec, 0.05f)
        assertTrue("Composure must coexist with Stoneguard", guardSnap.composureRemainingSec > 2.5f)

        // Cannot refresh/stack while active even when cooldown is artificially cleared.
        engine.clearElementCooldownForTest(ElementType.EARTH)
        tickFor(engine, 0.20f, dt = 0.05f)
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertEquals(expectedShield, engine.snapshot().stoneguardTempHp)

        // Multiplicative movement: Stoneguard formula + Stonebreaker windup (0.65f).
        val expectedGuardMove = EarthAbilitySpecs.computeStoneguardMoveMultiplier(expectedShield)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        engine.setMoveInput(Vec2(1f, 0f))
        val x0 = engine.snapshot().playerPos.x
        tickFor(engine, 0.15f, dt = 0.05f)
        val x1 = engine.snapshot().playerPos.x
        assertEquals(272f * expectedGuardMove * 0.65f * 0.15f, x1 - x0, 0.6f)
        engine.cancelPendingLiveCast()

        // Trainer override 0.20f while shielded combines multiplicatively with Boulder Toss (0.40f).
        engine.setStoneguardTrainerMoveOverride(EarthAbilitySpecs.STONEGUARD_TRAINER_MOVE_OVERRIDE)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val x2 = engine.snapshot().playerPos.x
        tickFor(engine, 0.15f, dt = 0.05f)
        val x3 = engine.snapshot().playerPos.x
        assertEquals(272f * 0.20f * 0.40f * 0.15f, x3 - x2, 0.6f)
        engine.cancelPendingLiveCast()
        engine.setMoveInput(Vec2.Zero)

        // Natural expiration emits NO break event.
        val expiryEvents = tickFor(engine, 10.5f, dt = 0.05f)
        assertEquals(0, engine.snapshot().stoneguardTempHp)
        assertTrue(expiryEvents.none { it is EngineEvent.StoneguardBroken })
    }

    @Test
    fun stoneguard_exactBreakEventPreHitKnockbackOverflowAndHealingDoesNotRestore() {
        val state = StoneguardState()
        val granted = state.activate(displayedMaxHp = 100)
        assertEquals(10, granted)
        val expectedPreHitKb = EarthAbilitySpecs.computeStoneguardKnockbackMultiplier(10)
        assertEquals(0.80f, expectedPreHitKb, 0.001f)

        // Partial hit reduces shield; movement and KB multipliers recalculate.
        val partial = state.absorbDamage(4)
        assertEquals(0L, partial.actualHpDamage)
        assertEquals(4, partial.absorbedDamage)
        assertFalse(partial.broke)
        assertEquals(6, state.tempHp)
        assertEquals(0.94f, state.moveSpeedMultiplier(), 0.001f)
        assertEquals(0.88f, state.knockbackMultiplier(), 0.001f)

        // Exact depletion counts as break even with 0 actual HP damage, preserving pre-hit KB multiplier.
        val exactBreak = state.absorbDamage(6)
        assertEquals(0L, exactBreak.actualHpDamage)
        assertEquals(6, exactBreak.absorbedDamage)
        assertTrue(exactBreak.broke)
        assertEquals(0.88f, exactBreak.preHitKnockbackMultiplier, 0.001f)
        assertFalse(state.isActive)
        assertEquals(0, state.tempHp)

        // Overflow hit damages actual HP cleanly.
        state.activate(displayedMaxHp = 20) // 2 temp HP
        val overflow = state.absorbDamage(5)
        assertEquals(3L, overflow.actualHpDamage)
        assertEquals(2, overflow.absorbedDamage)
        assertTrue(overflow.broke)
        assertEquals(0.96f, overflow.preHitKnockbackMultiplier, 0.001f)

        // Engine-level break event during enemy attack warning + defeat/reset cleanup.
        val engine = enterTrainingEngine(fixedSample = 0.5)
        assertTrue(engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE))
        val wolf = EnemyEntity(
            id = 950,
            enemyId = TrainingCombat.NORMAL_WOLF_ID,
            position = Vec2(430f, 440f),
            homePosition = Vec2(430f, 440f),
            hp = 40,
            maxHp = 40,
            facing = Vec2(0f, 1f),
            archetype = null,
            element = ElementType.NEUTRAL,
            radius = TrainingCombat.NORMAL_WOLF_SPEC.radius,
            isMiniBoss = false,
            isBoss = false,
            isTrainingEnemy = true,
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.25f,
            targetPos = Vec2(430f, 520f)
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 520f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(wolf)
        )
        // May activate Stoneguard during enemy warning!
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertEquals(1, engine.snapshot().stoneguardTempHp)
        val hitEvents = tickFor(engine, 0.35f, dt = 0.05f)
        val broken = hitEvents.filterIsInstance<EngineEvent.StoneguardBroken>()
        assertEquals(1, broken.size)
        assertEquals(0.98f, broken.single().preHitKnockbackMultiplier, 0.001f)
        assertEquals(0, engine.snapshot().stoneguardTempHp)

        // Leaving room clears Stoneguard & presets completely (wait for break knockback to finish before recasting).
        tickFor(engine, 0.25f, dt = 0.05f)
        engine.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        engine.setMoveInput(Vec2(0f, 1f))
        var ticks = 0
        while (ticks < 100 && engine.snapshot().zone.id != ZoneId.TOWN_HAVEN.name) {
            ticks++
            engine.tick(0.04f)
        }
        engine.setMoveInput(Vec2.Zero)
        val townSnap = engine.snapshot()
        assertEquals(ZoneId.TOWN_HAVEN.name, townSnap.zone.id)
        assertEquals(0, townSnap.stoneguardTempHp)
        assertEquals(0f, townSnap.stoneguardRemainingSec, 0.001f)
        assertEquals(0, townSnap.trainingCharacterLevelPreset)
        assertEquals(TrainingAbilityPreset.NEUTRAL_ONLY, townSnap.trainingAbilityPreset)
    }
}
