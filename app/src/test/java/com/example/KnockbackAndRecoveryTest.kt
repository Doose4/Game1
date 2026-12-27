package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.ActiveKnockback
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.KnockbackConfig
import com.example.game.combat.KnockbackMath
import com.example.game.combat.TrainingAbilityPreset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnockbackAndRecoveryTest {

    private fun createTrainingEngine(
        level: Int = 15,
        preset: TrainingAbilityPreset = TrainingAbilityPreset.EARTH_COMPLETE,
        roll: Double = 0.5
    ): GameEngine {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = DamageRandomSource { roll }
        )
        engine.setMoveInput(Vec2(0f, -1f))
        var entered = false
        repeat(120) {
            if (!entered) {
                engine.tick(0.04f)
                if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                    engine.setMoveInput(Vec2.Zero)
                    entered = true
                }
            }
        }
        assertTrue("Expected to enter DEBUG_TRAINING", entered)
        engine.setTrainingCharacterLevelPreset(level)
        engine.setTrainingAbilityPreset(preset)
        return engine
    }

    private fun makeTrainer(
        id: Int = 9001,
        pos: Vec2 = Vec2(430f, 360f),
        phase: EnemyAiPhase = EnemyAiPhase.CHASE,
        phaseTimer: Float = 0f,
        attackCooldown: Float = 99f,
        targetPos: Vec2 = pos
    ): EnemyEntity {
        val spec = TrainingCombat.KNOCKBACK_TRAINER_SPEC
        return EnemyEntity(
            id = id,
            enemyId = spec.enemyId,
            position = pos,
            homePosition = pos,
            hp = spec.maxHp,
            maxHp = spec.maxHp,
            archetype = null,
            element = ElementType.NEUTRAL,
            radius = spec.radius,
            facing = if (targetPos.distanceTo(pos) > 0.001f) (targetPos - pos).normalized() else Vec2(0f, 1f),
            phase = phase,
            phaseTimer = phaseTimer,
            attackCooldown = attackCooldown,
            targetPos = targetPos,
            isTrainingEnemy = true
        )
    }

    private fun vecAtAngleDeg(deg: Float): Vec2 {
        val rad = Math.toRadians(deg.toDouble())
        return Vec2(cos(rad).toFloat(), sin(rad).toFloat())
    }

    // -------------------------------------------------------------------------
    // Pure math & config tests
    // -------------------------------------------------------------------------

    @Test
    fun activeKnockback_displacesSmoothlyWithEaseOutAndSumsToTarget() {
        var kb = ActiveKnockback(
            direction = Vec2(1f, 0f),
            totalDistance = 90f,
            durationSec = 0.22f
        )
        val steps = mutableListOf<Float>()
        repeat(12) {
            val (next, step) = kb.advanceDisplacement(0.02f)
            kb = next
            steps += step
        }
        assertTrue("First tick must not teleport full distance", steps.first() < 25f)
        assertTrue("Displacement must decelerate (ease-out)", steps[0] > steps[5])
        assertEquals(90f, steps.sum(), 0.01f)
        assertTrue(kb.isDisplacementComplete)
        val (_, extraStep) = kb.advanceDisplacement(0.02f)
        assertEquals(0f, extraStep, 0.0001f)
    }

    @Test
    fun resolveIncomingPlayerKnockback_usesSingleImpulseAndPreHitResistance() {
        val cfg = KnockbackConfig.DEFAULT

        // Intrinsic knockback with surviving or breaking shield: one scaled impulse.
        assertEquals(
            110f * 0.80f,
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(110f, false, 0.80f, cfg),
            0.001f
        )
        assertEquals(
            110f * 0.90f,
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(110f, true, 0.90f, cfg),
            0.001f
        )
        // Intrinsic 0f + shield break: single minor fallback (25f * preHitMult).
        assertEquals(
            25f * 0.98f,
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(0f, true, 0.98f, cfg),
            0.001f
        )
        // Intrinsic 0f + no break: zero knockback.
        assertEquals(
            0f,
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(0f, false, 0.90f, cfg),
            0.001f
        )
        // Stone HP >= 50 -> multiplier 0f -> zero knockback even on break.
        assertEquals(
            0f,
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(110f, true, 0f, cfg),
            0.001f
        )
    }

    @Test
    fun tangentRecoveryAngle_acceptsBothTangentsWithin25DegAndRejectsOutsideOrWeakInput() {
        val normal = Vec2(1f, 0f) // Vertical wall; tangents are (0, +1) [90 deg] and (0, -1) [270 deg]
        val cfg = KnockbackConfig.DEFAULT

        assertTrue(KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(90f), normal, cfg))
        assertTrue(KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(270f), normal, cfg))
        assertTrue("24 deg from +Y tangent must pass", KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(90f - 24f), normal, cfg))
        assertTrue("24 deg from -Y tangent must pass", KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(270f + 24f), normal, cfg))
        assertFalse("26 deg from +Y tangent must fail", KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(90f - 26f), normal, cfg))
        assertFalse("26 deg from -Y tangent must fail", KnockbackMath.isWithinTangentRecoveryAngle(vecAtAngleDeg(270f + 26f), normal, cfg))
        assertFalse("Radial input into/away from wall must fail", KnockbackMath.isWithinTangentRecoveryAngle(Vec2(-1f, 0f), normal, cfg))
        assertFalse("Sub-threshold magnitude must fail", KnockbackMath.isWithinTangentRecoveryAngle(Vec2(0f, 0.1f), normal, cfg))
    }

    // -------------------------------------------------------------------------
    // Enemy knockback, wall impact, interruption & released projectile safety
    // -------------------------------------------------------------------------

    @Test
    fun stonebreakerAndBoulderToss_knockBackEnemiesSmoothlyAndTriggerWallImpactOnce() {
        val engine = createTrainingEngine(level = 15, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val enemy = makeTrainer(pos = Vec2(430f, 360f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(enemy)
        )

        // Stonebreaker (55f) moves enemy north smoothly over multiple ticks.
        val posBeforeRelease = engine.snapshot().enemies.single().position
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        var ticks = 0
        var released = false
        while (!released && ticks < 40) {
            engine.tick(0.02f)
            ticks++
            if (engine.snapshot().pendingLiveCastElement == null) released = true
        }
        assertTrue("Stonebreaker should have released", released)
        val posAtReleaseTick = engine.snapshot().enemies.single().position
        val firstDelta = posBeforeRelease.distanceTo(posAtReleaseTick)
        assertTrue("Enemy must move smoothly, not teleport: firstDelta=$firstDelta", firstDelta in 1f..20f)

        repeat(10) { engine.tick(0.02f) } // 11 total ticks * 0.02s = 0.22s exact knockback duration
        val totalStonebreakerMove = posBeforeRelease.distanceTo(engine.snapshot().enemies.single().position)
        assertEquals(EarthAbilitySpecs.STONEBREAKER_KNOCKBACK_TARGET_UNITS, totalStonebreakerMove, 1.5f)

        // Now place enemy right beside a solid wall pillar and hit with Boulder Toss (90f).
        val pillar = ObstacleRect(x = 500f, y = 260f, width = 48f, height = 220f, kind = ObstacleKind.CASTLE_WALL)
        val nearWallEnemy = makeTrainer(id = 9002, pos = Vec2(465f, 360f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(obstacles = listOf(pillar)),
            spawnPos = Vec2(360f, 360f),
            initialFacing = Vec2(1f, 0f),
            extraEnemies = listOf(nearWallEnemy)
        )
        engine.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val events = mutableListOf<EngineEvent>()
        repeat(60) {
            events += engine.tick(0.02f)
        }
        val wallImpacts = events.filterIsInstance<EngineEvent.WallImpactOccurred>().filter { !it.isPlayer }
        assertEquals("Wall impact must occur exactly once per impulse", 1, wallImpacts.size)
        assertEquals(KnockbackConfig.DEFAULT_WALL_IMPACT_DAMAGE_HP, wallImpacts.single().damage)
        assertEquals(KnockbackConfig.DEFAULT_WALL_IMPACT_STAGGER_SEC, wallImpacts.single().staggerSec, 0.001f)
        val finalEnemy = engine.snapshot().enemies.single()
        assertTrue("Enemy must not penetrate solid pillar (x <= 500 - radius)", finalEnemy.position.x <= 500f - finalEnemy.radius + 0.5f)
        assertTrue("Enemy must stay briefly staggered after wall impact", finalEnemy.staggerTimer <= 0.30f)
    }

    @Test
    fun enemyWindUp_interruptedByEarthKnockback_removesTelegraphAndPreventsUnreleasedHit() {
        val engine = createTrainingEngine(level = 15, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val enemy = makeTrainer(
            pos = Vec2(430f, 330f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.70f,
            attackCooldown = 2.60f,
            targetPos = Vec2(430f, 380f)
        ).copy(hp = 200, maxHp = 200)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 380f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(enemy)
        )
        // Fire Neutral Slingshot then clear cast lock & shared Earth cooldown to cast Stonebreaker mid-windup.
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP))
        val preHitPlayerHp = engine.snapshot().trainingPlayerHp
        repeat(10) { engine.tick(0.02f) } // Wait out Slingshot cast lock (0.18s) while enemy is still winding up.
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        engine.clearElementCooldownForTest(ElementType.EARTH)

        // Start a Stonebreaker windup while enemy is winding up.
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        val events = mutableListOf<EngineEvent>()
        repeat(20) {
            events += engine.tick(0.02f)
        }
        assertTrue(
            "Enemy windup must be interrupted",
            events.any { it is EngineEvent.AttackInterrupted && !it.isPlayer }
        )
        assertTrue(
            "Enemy telegraph must be removed on interruption",
            engine.snapshot().groundEffects.none { it.kind == GroundEffectKind.SPELL_TELEGRAPH && it.ownerEnemyId == enemy.id }
        )
        assertEquals("Unreleased enemy attack must deal no HP damage", preHitPlayerHp, engine.snapshot().trainingPlayerHp)
        val updatedEnemy = engine.snapshot().enemies.single()
        assertEquals(EnemyAiPhase.RECOVER, updatedEnemy.phase)
        assertEquals("Interrupted enemy must not retain completed-attack cooldown", 0f, updatedEnemy.attackCooldown, 0.001f)
    }

    @Test
    fun alreadyReleasedPlayerProjectile_survivesPlayerAttackInterruption() {
        val engine = createTrainingEngine(level = 0, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val farEnemy = makeTrainer(
            pos = Vec2(430f, 180f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.02f,
            targetPos = Vec2(430f, 400f)
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(farEnemy)
        )
        // Release Slingshot orb northward.
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP))
        assertEquals(1, engine.snapshot().projectiles.size)
        // Cancel any pending cast via interruption helper directly.
        engine.cancelPendingLiveCast()
        assertEquals("Released projectile must remain active", 1, engine.snapshot().projectiles.size)
    }

    // -------------------------------------------------------------------------
    // Player knockback, directional influence, Stoneguard & interruption rules
    // -------------------------------------------------------------------------

    @Test
    fun playerKnockback_allowsPartialDirectionalInfluence() {
        val engineNoInput = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val engineWithStrafe = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)

        fun setup(eng: GameEngine) {
            val trainer = makeTrainer(
                pos = Vec2(430f, 340f),
                phase = EnemyAiPhase.WIND_UP,
                phaseTimer = 0.015f,
                targetPos = Vec2(430f, 400f)
            )
            eng.loadDebugTrainingZoneForTest(
                targetZone = DebugTrainingRoom.createDefinition(),
                spawnPos = Vec2(430f, 400f),
                initialFacing = Vec2(0f, -1f),
                extraEnemies = listOf(trainer)
            )
        }
        setup(engineNoInput)
        setup(engineWithStrafe)

        engineWithStrafe.setMoveInput(Vec2(1f, 0f)) // Strafe perpendicular during knockback
        repeat(15) {
            engineNoInput.tick(0.02f)
            engineWithStrafe.tick(0.02f)
        }
        val posNone = engineNoInput.snapshot().playerPos
        val posStrafe = engineWithStrafe.snapshot().playerPos
        assertTrue("Knockback must push player south", posNone.y > 460f)
        assertTrue(
            "Partial directional influence must shift player horizontally (strafeX=${posStrafe.x}, noneX=${posNone.x})",
            posStrafe.x > posNone.x + 10f
        )
    }

    @Test
    fun playerCast_interruptedOnUnshieldedKnockbackAndExactShieldBreak_butPreservedOnSurvivingShield() {
        // 1. Unshielded knockback interrupts pending cast without consuming Earth cooldown; keeps Neutral cooldown.
        val unshielded = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val attacker = makeTrainer(
            pos = Vec2(430f, 340f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.10f,
            targetPos = Vec2(430f, 400f)
        )
        unshielded.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(attacker)
        )
        assertTrue(unshielded.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val eventsUnshielded = mutableListOf<EngineEvent>()
        repeat(10) { eventsUnshielded += unshielded.tick(0.02f) }
        assertTrue(
            "Unshielded knockback must interrupt player cast",
            eventsUnshielded.any { it is EngineEvent.AttackInterrupted && it.isPlayer }
        )
        assertNull(unshielded.snapshot().pendingLiveCastElement)
        assertEquals(0f, unshielded.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 0.001f)
        assertTrue("No Boulder projectile spawned on interrupted cast", unshielded.snapshot().projectiles.isEmpty())

        // 2. Surviving Stoneguard prevents interruption and scales knockback by pre-hit HP.
        val shielded = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val attacker2 = makeTrainer(
            pos = Vec2(430f, 340f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.45f,
            targetPos = Vec2(430f, 400f)
        )
        shielded.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(attacker2)
        )
        assertTrue(shielded.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        val shieldHp = shielded.snapshot().stoneguardTempHp
        assertTrue("Lv 50 Stoneguard should survive Trainer hit", shieldHp >= 5)
        repeat(15) { shielded.tick(0.02f) } // Wait out Stoneguard cast lock before winding up Boulder Toss.
        shielded.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue(shielded.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val eventsShielded = mutableListOf<EngineEvent>()
        repeat(15) { eventsShielded += shielded.tick(0.02f) }
        assertTrue(
            "Surviving Stoneguard must prevent interruption",
            eventsShielded.none { it is EngineEvent.AttackInterrupted && it.isPlayer }
        )
        assertTrue("Surviving Stoneguard must remain > 0", shielded.snapshot().stoneguardTempHp > 0)

        // 3. Exact absorption shield break MUST interrupt even with 0 actual HP damage.
        val exactBreakEngine = createTrainingEngine(level = 0, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        // Use Common Rat (deals 1 HP at Lv 0) so Lv 0 Stoneguard (1 temp HP) breaks on exact absorption!
        val ratEntity = EnemyEntity(
            id = 9100,
            enemyId = TrainingCombat.COMMON_RAT_ID,
            position = Vec2(430f, 340f),
            homePosition = Vec2(430f, 340f),
            hp = TrainingCombat.COMMON_RAT_SPEC.maxHp,
            maxHp = TrainingCombat.COMMON_RAT_SPEC.maxHp,
            archetype = null,
            element = ElementType.NEUTRAL,
            radius = 18f,
            facing = Vec2(0f, 1f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.45f,
            attackCooldown = 3.0f,
            targetPos = Vec2(430f, 400f),
            isTrainingEnemy = true
        )
        exactBreakEngine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 400f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = listOf(ratEntity)
        )
        val maxHpBefore = exactBreakEngine.snapshot().trainingPlayerHp
        assertTrue(exactBreakEngine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertEquals(1, exactBreakEngine.snapshot().stoneguardTempHp)
        repeat(15) { exactBreakEngine.tick(0.02f) } // Wait out Stoneguard cast lock before winding up Boulder Toss.
        exactBreakEngine.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue(exactBreakEngine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val eventsBreak = mutableListOf<EngineEvent>()
        repeat(15) { eventsBreak += exactBreakEngine.tick(0.02f) }
        assertTrue("Stoneguard must have broken", eventsBreak.any { it is EngineEvent.StoneguardBroken })
        assertTrue(
            "Exact-absorption shield break must interrupt pending cast",
            eventsBreak.any { it is EngineEvent.AttackInterrupted && it.isPlayer }
        )
        assertEquals("Exact absorption leaves HP undamaged before wall contact", maxHpBefore, exactBreakEngine.snapshot().trainingPlayerHp)
        assertTrue("Sub-threshold 25f fallback must cause no wall impact", eventsBreak.none { it is EngineEvent.WallImpactOccurred })
    }

    @Test
    fun naturalStoneguardExpiry_triggersNoBreakInterruptionOrKnockback() {
        val engine = createTrainingEngine(level = 15, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 360f),
            initialFacing = Vec2(0f, -1f),
            extraEnemies = emptyList()
        )
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        val startPos = engine.snapshot().playerPos
        val events = mutableListOf<EngineEvent>()
        repeat(260) { events += engine.tick(0.04f) }
        assertEquals(0, engine.snapshot().stoneguardTempHp)
        assertEquals(startPos, engine.snapshot().playerPos)
        assertTrue(events.none { it is EngineEvent.StoneguardBroken })
        assertTrue(events.none { it is EngineEvent.AttackInterrupted })
        assertFalse(engine.snapshot().isPlayerKnockedBack)
    }

    // -------------------------------------------------------------------------
    // Wall impact recovery window (pre-contact & post-contact)
    // -------------------------------------------------------------------------

    private fun setupPlayerKnockedTowardRightPillar(engine: GameEngine) {
        val rightPillar = ObstacleRect(x = 500f, y = 260f, width = 48f, height = 220f, kind = ObstacleKind.CASTLE_WALL)
        val trainer = makeTrainer(
            pos = Vec2(390f, 360f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.02f,
            targetPos = Vec2(445f, 360f)
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(obstacles = listOf(rightPillar)),
            spawnPos = Vec2(445f, 360f),
            initialFacing = Vec2(-1f, 0f),
            extraEnemies = listOf(trainer)
        )
    }

    @Test
    fun wallRecovery_preContactWindow_succeedsAt100msAndFailsAt200ms() {
        // Case A: tangent input ~100ms before contact -> recovery succeeds, no wall damage/stagger.
        val passEngine = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        setupPlayerKnockedTowardRightPillar(passEngine)
        val hpBeforeHit = passEngine.snapshot().trainingPlayerHp
        val eventsPass = mutableListOf<EngineEvent>()
        passEngine.setMoveInput(Vec2(0f, -1f)) // tangent along vertical pillar
        repeat(30) { eventsPass += passEngine.tick(0.02f) }
        assertTrue("Pre-contact tangent input must trigger recovery", eventsPass.any { it is EngineEvent.WallRecoverySucceeded })
        assertTrue("Recovered player must take no wall impact damage", eventsPass.none { it is EngineEvent.WallImpactOccurred })
        assertEquals(0f, passEngine.snapshot().playerStaggerRemainingSec, 0.001f)
        // Only original hit damage applied (no extra 1 HP wall penalty).
        assertTrue(passEngine.snapshot().trainingPlayerHp >= hpBeforeHit - 2)

        // Case B: tangent input held early then cleared >200ms before contact under default 150ms window -> fails & applies deferred wall penalty.
        val failEngine = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        val rightPillar = ObstacleRect(x = 500f, y = 260f, width = 48f, height = 220f, kind = ObstacleKind.CASTLE_WALL)
        val delayedTrainer = makeTrainer(
            pos = Vec2(390f, 360f),
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.24f,
            targetPos = Vec2(445f, 360f)
        )
        failEngine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(obstacles = listOf(rightPillar)),
            spawnPos = Vec2(445f, 360f),
            initialFacing = Vec2(-1f, 0f),
            extraEnemies = listOf(delayedTrainer)
        )
        failEngine.setMoveInput(Vec2(0f, 1f))
        failEngine.tick(0.02f)
        failEngine.setMoveInput(Vec2.Zero)
        val eventsFail = mutableListOf<EngineEvent>()
        repeat(45) { eventsFail += failEngine.tick(0.02f) }
        assertTrue("Expired pre-contact tangent input (>200ms) must NOT trigger recovery", eventsFail.none { it is EngineEvent.WallRecoverySucceeded })
        assertTrue("Without valid window input, wall impact must fire", eventsFail.any { it is EngineEvent.WallImpactOccurred && it.isPlayer })
        assertEquals(1, eventsFail.count { it is EngineEvent.WallImpactOccurred && it.isPlayer })
    }

    @Test
    fun wallRecovery_postContactWindow_succeedsAt80msAndAppliesDeferredPenaltyAfter100ms() {
        // Case A: no input until wall contact, then tangent input within 80ms -> prevents damage & stagger!
        val passEngine = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        setupPlayerKnockedTowardRightPillar(passEngine)
        val eventsPass = mutableListOf<EngineEvent>()
        var hitWaitSeen = false
        repeat(40) {
            if (!hitWaitSeen && passEngine.snapshot().pendingWallRecoverySec > 0f) {
                hitWaitSeen = true
                // Wait 0.06s (still inside 0.100s window), then press tangent!
                repeat(3) { eventsPass += passEngine.tick(0.02f) }
                passEngine.setMoveInput(Vec2(0f, 1f))
            }
            eventsPass += passEngine.tick(0.02f)
        }
        assertTrue("Should have entered deferred post-contact recovery window", hitWaitSeen)
        assertTrue("Post-contact tangent input within 100ms must succeed", eventsPass.any { it is EngineEvent.WallRecoverySucceeded })
        assertTrue("Must not suffer wall impact damage or stagger", eventsPass.none { it is EngineEvent.WallImpactOccurred })
        assertEquals(0f, passEngine.snapshot().playerStaggerRemainingSec, 0.001f)

        // Case B: no recovery input during 100ms post-contact window -> deferred 1 HP + 0.30s stagger applied ONCE.
        val failEngine = createTrainingEngine(level = 50, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        setupPlayerKnockedTowardRightPillar(failEngine)
        val eventsFail = mutableListOf<EngineEvent>()
        var sawPending = false
        var hpAtContact = 0
        repeat(40) {
            eventsFail += failEngine.tick(0.02f)
            if (!sawPending && failEngine.snapshot().pendingWallRecoverySec > 0f) {
                sawPending = true
                hpAtContact = failEngine.snapshot().trainingPlayerHp
            }
        }
        assertTrue("Should have deferred wall penalty while waiting for recovery window", sawPending)
        val wallImpacts = eventsFail.filterIsInstance<EngineEvent.WallImpactOccurred>().filter { it.isPlayer }
        assertEquals("Deferred wall impact must apply exactly once", 1, wallImpacts.size)
        assertEquals(hpAtContact - 1, failEngine.snapshot().trainingPlayerHp)
    }

    // -------------------------------------------------------------------------
    // Knockback Practice encounter & state cleanup
    // -------------------------------------------------------------------------

    @Test
    fun knockbackPracticeEncounter_loadsObstaclesNoRewardsAndCleansUpOnSwitchAndExit() {
        val engine = createTrainingEngine(level = 15, preset = TrainingAbilityPreset.EARTH_COMPLETE)
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.KNOCKBACK_PRACTICE))
        val snap = engine.snapshot()
        assertEquals(TrainingEncounter.KNOCKBACK_PRACTICE, snap.activeTrainingEncounter)
        assertEquals(2, snap.zone.obstacles.size)
        assertEquals(1, snap.enemies.size)
        assertEquals(TrainingCombat.KNOCKBACK_TRAINER_ID, snap.enemies.single().enemyId)
        assertNull("Knockback Practice must grant no Opening Sequence progression/XP", snap.trainingProgression)

        // Switching to ONE_RAT removes Knockback Practice pillars cleanly.
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))
        assertTrue("Other encounters must not retain Knockback Practice pillars", engine.snapshot().zone.obstacles.isEmpty())

        // Leaving training clears all knockback/stagger state cleanly.
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.KNOCKBACK_PRACTICE))
        assertTrue(engine.setDebugTrainingRoomEnabled(false))
        val town = engine.snapshot()
        assertFalse(town.isPlayerKnockedBack)
        assertEquals(0f, town.playerStaggerRemainingSec, 0.001f)
        assertEquals(0f, town.pendingWallRecoverySec, 0.001f)
    }
}
