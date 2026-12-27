package com.example

import com.example.data.CampaignSave
import com.example.game.CombatSlot
import com.example.game.DebugTrainingRoom
import com.example.game.EarthProgressionSession
import com.example.game.EarthProgressionStage
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbility
import com.example.game.combat.EnemyAttackGeometry
import com.example.game.combat.EnemyAttackRuntimeState
import com.example.game.combat.MultiAttackEnemyCatalog
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterStatsCalculator
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarthTrainerPeonProgressionTest {

    private fun enterTrainingEngine(
        roll: Double = 0.5,
        save: CampaignSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name)
    ): GameEngine {
        val engine = GameEngine(
            initialSave = save,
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
        return engine
    }

    private fun stepSeconds(engine: GameEngine, seconds: Float, dt: Float = 0.04f): List<EngineEvent> {
        val all = mutableListOf<EngineEvent>()
        var elapsed = 0f
        while (elapsed + 1e-5f < seconds) {
            val step = minOf(dt, seconds - elapsed)
            all += engine.tick(step)
            elapsed += step
        }
        return all
    }

    // -------------------------------------------------------------------------
    // 1. Exact enemy stats & fixed HP
    // -------------------------------------------------------------------------

    @Test
    fun earthTrainerAndPeon_matchExactSpecificationStatsAndFixedHp() {
        val trainer = TrainingCombat.EARTH_TRAINER_SPEC
        assertEquals(2, trainer.characterLevel)
        assertEquals(55, trainer.maxHp)
        assertEquals(2160L, trainer.defenseHundredths)
        assertEquals(2790L, trainer.closeAttackHundredths)
        assertEquals(1440L, trainer.farAttackHundredths)

        val trainerCfg = MultiAttackEnemyCatalog.EARTH_TRAINER_CONFIG
        assertEquals(0.075, trainerCfg.attackById(MultiAttackEnemyCatalog.TRAINER_HEAVY_SWING_ID)!!.power, 1e-6)
        assertEquals(0.110, trainerCfg.attackById(MultiAttackEnemyCatalog.TRAINER_UNCONTROLLED_SLAM_ID)!!.power, 1e-6)
        assertEquals(0.085, trainerCfg.attackById(MultiAttackEnemyCatalog.TRAINER_STUMBLING_RUSH_ID)!!.power, 1e-6)
        assertEquals(0.60f, trainerCfg.stoneguardTriggerHpFraction, 1e-4f)
        assertEquals(0.20f, trainerCfg.stoneguardMoveOverride!!, 1e-4f)
        assertEquals(1, trainerCfg.selfWallMinHp)

        val peon = TrainingCombat.EARTH_PEON_SPEC
        assertEquals(5, peon.characterLevel)
        assertEquals(153, peon.maxHp)
        assertEquals(3660L, peon.defenseHundredths)
        assertEquals(5670L, peon.closeAttackHundredths)
        assertEquals(3990L, peon.farAttackHundredths)
        assertEquals(0.057, peon.closeAttackPower, 1e-6)

        val peonCfg = MultiAttackEnemyCatalog.EARTH_PEON_CONFIG
        assertEquals(0.057, peonCfg.attackById(MultiAttackEnemyCatalog.PEON_GAUNTLET_STRIKE_ID)!!.power, 1e-6)
        assertEquals(0.074, peonCfg.attackById(MultiAttackEnemyCatalog.PEON_HEAVY_GAUNTLET_ID)!!.power, 1e-6)
        val boulder = peonCfg.attackById(MultiAttackEnemyCatalog.PEON_BOULDER_TOSS_ID)!!
        assertEquals(0.057, boulder.power, 1e-6)
        assertEquals(EnemyAttackGeometry.PROJECTILE, boulder.geometry)
        assertTrue(boulder.useFarAttackStat)

        // Earth Peon HP must stay fixed at 153 regardless of player level preset.
        val engine = enterTrainingEngine()
        for (level in listOf(0, 2, 15, 50)) {
            engine.setTrainingCharacterLevelPreset(level)
            engine.selectTrainingEncounter(TrainingEncounter.EARTH_PEON)
            val spawned = engine.snapshot().enemies.single()
            assertEquals("Peon HP must not scale with player Lv $level", 153, spawned.maxHp)
            assertEquals(153, spawned.hp)
        }
    }

    // -------------------------------------------------------------------------
    // 2. Multi-attack selection, execution, self-wall damage floor, projectile
    // -------------------------------------------------------------------------

    @Test
    fun multiAttackSelection_coversAllThreeTrainerAndPeonAttacks() {
        val tState = EnemyAttackRuntimeState(initialDelaySec = 0f)
        val tCfg = MultiAttackEnemyCatalog.EARTH_TRAINER_CONFIG

        val rush = MultiAttackEnemyCatalog.selectNextAttack(tCfg, tState, distanceToPlayer = 180f)
        assertEquals(MultiAttackEnemyCatalog.TRAINER_STUMBLING_RUSH_ID, rush?.id)
        tState.startCooldown(rush!!)

        val melee1 = MultiAttackEnemyCatalog.selectNextAttack(tCfg, tState, distanceToPlayer = 80f)
        assertNotNull(melee1)
        tState.startCooldown(melee1!!)

        val melee2 = MultiAttackEnemyCatalog.selectNextAttack(tCfg, tState, distanceToPlayer = 80f)
        assertNotNull(melee2)
        assertTrue("Expected distinct close-range Trainer attacks", melee1.id != melee2!!.id)

        val pState = EnemyAttackRuntimeState(initialDelaySec = 0f)
        val pCfg = MultiAttackEnemyCatalog.EARTH_PEON_CONFIG
        val boulder = MultiAttackEnemyCatalog.selectNextAttack(pCfg, pState, distanceToPlayer = 220f)
        assertEquals(MultiAttackEnemyCatalog.PEON_BOULDER_TOSS_ID, boulder?.id)
        pState.startCooldown(boulder!!)

        val g1 = MultiAttackEnemyCatalog.selectNextAttack(pCfg, pState, distanceToPlayer = 70f)
        assertNotNull(g1)
        pState.startCooldown(g1!!)

        val g2 = MultiAttackEnemyCatalog.selectNextAttack(pCfg, pState, distanceToPlayer = 70f)
        assertNotNull(g2)
        assertTrue("Expected distinct close-range Peon attacks", g1.id != g2!!.id)
    }

    @Test
    fun trainerStumblingRush_wallCollisionStaggersAndCannotDropHpBelowOne() {
        val engine = enterTrainingEngine()
        engine.setTrainingCharacterLevelPreset(50)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_TRAINER)
        val initialEnemy = engine.snapshot().enemies.single()

        // Position Trainer near the north wall with 2 HP so self-wall damage (4) would kill if unclamped.
        val nearWallTrainer = initialEnemy.copy(
            position = Vec2(430f, 110f),
            facing = Vec2(0f, -1f),
            hp = 2,
            phase = EnemyAiPhase.WIND_UP,
            phaseTimer = 0.02f,
            trainingTrackTimerSec = 0f,
            activeAttackId = MultiAttackEnemyCatalog.TRAINER_STUMBLING_RUSH_ID
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(nearWallTrainer)
        )
        // Ensure attack state matches active charge release.
        stepSeconds(engine, 0.04f)
        val state = engine.getEnemyAttackStateForTest(nearWallTrainer.id)
        assertNotNull(state)
        state!!.activeAttackId = MultiAttackEnemyCatalog.TRAINER_STUMBLING_RUSH_ID
        state.chargeActive = true
        state.chargeDirection = Vec2(0f, -1f)
        state.chargeRemainingDist = 210f
        state.chargeHasHitPlayer = false

        val events = stepSeconds(engine, 0.6f)
        val afterWall = engine.snapshot().enemies.singleOrNull()
        assertNotNull("Trainer must survive self-wall impact", afterWall)
        assertEquals("Self-wall collision cannot drop Trainer below 1 HP", 1, afterWall!!.hp)
        assertTrue(events.any { it is EngineEvent.WallImpactOccurred && !it.isPlayer && it.enemyId == nearWallTrainer.id })
        assertTrue(afterWall.staggerTimer > 0f || afterWall.phase == EnemyAiPhase.RECOVER)
    }

    @Test
    fun peonBoulderToss_spawnsEnemyBoulderProjectileAndCanHitPlayer() {
        val engine = enterTrainingEngine()
        engine.setTrainingCharacterLevelPreset(2)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PEON)
        val hpBefore = engine.snapshot().trainingPlayerHp
        val initialPeon = engine.snapshot().enemies.single()

        // Put Peon directly north at 350u so after 1.10s initialDelaySec it sits in Boulder Toss range (125..360u).
        val positioned = initialPeon.copy(
            position = Vec2(430f, 140f),
            facing = Vec2(0f, 1f),
            phase = EnemyAiPhase.CHASE,
            phaseTimer = 0f
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 490f),
            extraEnemies = listOf(positioned)
        )

        var sawBoulder = false
        var sawDamage = false
        repeat(100) {
            engine.tick(0.04f)
            val snap = engine.snapshot()
            if (snap.projectiles.any { it.isEnemyTrainingProjectile && !it.fromPlayer }) {
                sawBoulder = true
            }
            if (snap.trainingPlayerHp < hpBefore) {
                sawDamage = true
            }
        }
        assertTrue("Expected Peon to spawn enemy Boulder Toss projectile", sawBoulder)
        assertTrue("Expected Peon Boulder Toss projectile to damage player standing still", sawDamage)
    }

    // -------------------------------------------------------------------------
    // 3. Trainer uncontrolled Stoneguard (60% trigger, 6 temp HP, 10s, 20% move)
    // -------------------------------------------------------------------------

    @Test
    fun trainerStoneguard_activatesOnceAt60Percent_absorbsBreaksAndExpiresWithoutBreak() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(5)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_TRAINER)

        val trainerId = engine.snapshot().enemies.single().id
        // Move Trainer closer and hit with Neutral Strike / Stonebreaker until <= 33 HP.
        val closeTrainer = engine.snapshot().enemies.single().copy(position = Vec2(430f, 360f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(closeTrainer)
        )

        var guardActivated = false
        repeat(12) {
            if (!guardActivated) {
                engine.clearElementCooldownForTest(ElementType.NEUTRAL)
                engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
                engine.tick(0.04f)
                val snap = engine.snapshot()
                if (snap.enemyStoneguardTempHp > 0) {
                    guardActivated = true
                    assertEquals("55 * 0.10 half-up must be 6 temp HP", 6, snap.enemyStoneguardTempHp)
                    assertTrue(snap.enemyStoneguardRemainingSec in 9.5f..10.1f)
                    val state = engine.getEnemyAttackStateForTest(trainerId)
                    assertEquals(0.20f, state!!.stoneguard.moveSpeedMultiplier(), 1e-4f)
                }
            }
        }
        assertTrue("Expected Trainer Stoneguard to trigger at <= 60% HP", guardActivated)

        // Wait out Neutral cast lock before breaking Trainer Stoneguard with Stonebreaker.
        stepSeconds(engine, 0.30f)
        val breakEvents = mutableListOf<EngineEvent>()
        engine.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue("Stonebreaker must activate after cast lock", engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        breakEvents += stepSeconds(engine, 0.5f)
        assertTrue(
            "Expected StoneguardBroken event when breaking Trainer shield",
            breakEvents.any { it is EngineEvent.StoneguardBroken }
        )
        assertEquals(0, engine.snapshot().enemyStoneguardTempHp)

        // Further hits must NOT reactivate Stoneguard.
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        engine.tick(0.04f)
        assertEquals(0, engine.snapshot().enemyStoneguardTempHp)

        // Natural expiration check (separate engine).
        val expEngine = enterTrainingEngine(roll = 0.5)
        expEngine.setTrainingCharacterLevelPreset(5)
        expEngine.selectTrainingEncounter(TrainingEncounter.EARTH_TRAINER)
        val expTrainer = expEngine.snapshot().enemies.single().copy(
            position = Vec2(430f, 360f),
            hp = 35
        )
        expEngine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(expTrainer)
        )
        expEngine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        expEngine.tick(0.04f)
        assertEquals(6, expEngine.snapshot().enemyStoneguardTempHp)
        // Advance > 10s keeping player safe far away or via direct state tick.
        val expState = expEngine.getEnemyAttackStateForTest(expTrainer.id)!!
        val expired = expState.stoneguard.tick(10.1f)
        assertTrue(expired)
        assertFalse(expState.stoneguard.isActive)
        assertEquals(0, expState.stoneguard.tempHp)
    }

    // -------------------------------------------------------------------------
    // 4. Interruption, telegraph cleanup & room exit locking
    // -------------------------------------------------------------------------

    @Test
    fun interruptionAndDeath_cleanUpBothCircleAndRectEnemyTelegraphs() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(30)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_TRAINER)

        val trainer = engine.snapshot().enemies.single().copy(
            position = Vec2(430f, 360f),
            facing = Vec2(0f, 1f),
            phase = EnemyAiPhase.CHASE
        )
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(trainer)
        )

        // Wait until Trainer spawns a telegraph (RECT_PREP or SPELL_TELEGRAPH).
        var sawEnemyTelegraph = false
        repeat(60) {
            if (!sawEnemyTelegraph) {
                engine.tick(0.04f)
                sawEnemyTelegraph = engine.snapshot().groundEffects.any {
                    !it.fromPlayer && (
                        it.kind == GroundEffectKind.RECT_PREP ||
                            it.kind == GroundEffectKind.SPELL_TELEGRAPH
                        )
                }
            }
        }
        assertTrue("Expected Trainer to produce an enemy telegraph", sawEnemyTelegraph)

        // Interrupt via Stonebreaker knockback.
        engine.clearElementCooldownForTest(ElementType.EARTH)
        engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP)
        val events = stepSeconds(engine, 0.4f)
        assertTrue(
            "Expected AttackInterrupted or enemy defeated",
            events.any { it is EngineEvent.AttackInterrupted && !it.isPlayer } ||
                engine.snapshot().enemies.isEmpty()
        )
        val remainingEnemyTelegraphs = engine.snapshot().groundEffects.filter {
            !it.fromPlayer && (
                it.kind == GroundEffectKind.RECT_PREP ||
                    it.kind == GroundEffectKind.SPELL_TELEGRAPH
                )
        }
        assertTrue("Enemy telegraphs must be cleaned up on interrupt/death", remainingEnemyTelegraphs.isEmpty())
    }

    @Test
    fun roomTraversal_lockedDuringTrainerAndPeon_unlockedOnVictoryResetAndOpeningWolf() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(50)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_TRAINER)

        val exitPos = engine.snapshot().zone.exits.first().position
        assertTrue("Trainer encounter must lock room exit", engine.snapshot().isTrainingRoomExitLocked)
        assertNull("Locked exit must hide nearbyExit", engine.snapshot().nearbyExit)

        // Walking directly onto the exit while Trainer lives must NOT leave the room.
        val farTrainer = engine.snapshot().enemies.single().copy(position = Vec2(430f, 180f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = exitPos,
            extraEnemies = listOf(farTrainer)
        )
        stepSeconds(engine, 0.3f)
        assertEquals(DebugTrainingRoom.ZONE_ID, engine.snapshot().zone.id)

        // Switching to Wolf unlocks exit.
        engine.selectTrainingEncounter(TrainingEncounter.WOLF)
        assertFalse("Wolf encounter must keep room exit unlocked", engine.snapshot().isTrainingRoomExitLocked)

        // Peon locks exit; defeating Peon unlocks exit.
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PEON)
        assertTrue("Peon encounter must lock room exit", engine.snapshot().isTrainingRoomExitLocked)
        val lowPeon = engine.snapshot().enemies.single().copy(position = Vec2(430f, 360f), hp = 1)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(lowPeon)
        )
        engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        stepSeconds(engine, 0.08f)
        assertTrue(engine.snapshot().enemies.isEmpty())
        assertFalse("Defeating Peon must unlock room exit", engine.snapshot().isTrainingRoomExitLocked)
    }

    // -------------------------------------------------------------------------
    // 5. Full Earth Progression simulation & reward deduplication
    // -------------------------------------------------------------------------

    @Test
    fun earthProgression_fullTwoEncounterFlow_rewardsDeduplicationAndIsolation() {
        val initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name)
        val engine = enterTrainingEngine(roll = 0.5, save = initialSave)
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)

        // Start: Lv 2, Neutral only, Earth locked.
        val startSnap = engine.snapshot()
        val startProg = startSnap.earthProgression!!
        assertEquals(EarthProgressionStage.TRAINER, startProg.stage)
        assertEquals(2, startProg.characterLevel)
        assertEquals(300L, startProg.characterTotalXpWhole)
        assertFalse(startProg.earthUnlocked)
        assertEquals(setOf(ElementType.NEUTRAL), startSnap.effectiveLiveElements)
        assertTrue(startSnap.unlockedEarthAbilities.isEmpty())
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))

        // Level/preset overrides must NOT disturb Earth Progression state.
        engine.setTrainingCharacterLevelPreset(50)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        assertEquals(2, engine.snapshot().earthProgression!!.characterLevel)
        assertTrue(engine.snapshot().unlockedEarthAbilities.isEmpty())

        // Defeat Trainer -> +210 XP (510 total, still Lv 2), +2 Def training, Earth Lv 1, LEFT auto-equip, TAP only.
        val lowTrainer = engine.snapshot().enemies.single().copy(position = Vec2(430f, 360f), hp = 1)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(lowTrainer)
        )
        engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        val afterTrainer = engine.snapshot()
        val tProg = afterTrainer.earthProgression!!
        assertEquals(EarthProgressionStage.AWAITING_PEON_TRANSITION, tProg.stage)
        assertEquals(2, tProg.characterLevel)
        assertEquals(510L, tProg.characterTotalXpWhole)
        assertEquals(2L, tProg.defenseTrainingPoints)
        assertTrue(tProg.earthUnlocked)
        assertEquals(1, tProg.earthLevel)
        assertEquals(100L, tProg.earthTotalXpWhole)
        assertEquals(setOf(EarthAbility.STONEBREAKER), tProg.unlockedEarthAbilities)
        assertEquals(ElementType.EARTH, afterTrainer.effectiveLiveCombatLoadout.equippedIn(CombatSlot.LEFT))
        assertFalse("Exit must unlock after Trainer victory", afterTrainer.isTrainingRoomExitLocked)

        // UP & DOWN remain locked with zero cooldown consumed.
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 0.001f)

        // Deduplication check on EarthProgressionSession directly.
        val dedup = EarthProgressionSession()
        assertTrue(dedup.onTrainerDefeated(15).first)
        assertFalse(dedup.onTrainerDefeated(15).first)
        assertEquals(510L, dedup.toSummary(15).characterTotalXpWhole)
        assertEquals(2L, dedup.toSummary(15).defenseTrainingPoints)

        // Explicit Lv 4 pre-boss well transition heals full & preserves earned progress.
        assertTrue(engine.advanceEarthProgressionToPeon())
        val peonStart = engine.snapshot()
        val pStart = peonStart.earthProgression!!
        assertEquals(EarthProgressionStage.PEON, pStart.stage)
        assertEquals(4, pStart.characterLevel)
        assertEquals(2L, pStart.defenseTrainingPoints)
        assertEquals(1, pStart.earthLevel)
        assertEquals(pStart.maxHp, pStart.currentHp)
        assertEquals(setOf(EarthAbility.STONEBREAKER), pStart.unlockedEarthAbilities)
        assertEquals(153, peonStart.enemies.single().maxHp)

        // Defeat player during Peon -> must retry Peon without losing progress or duplicating rewards.
        val lethalPeon = peonStart.enemies.single().copy(position = Vec2(430f, 380f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(lethalPeon)
        )
        assertTrue(engine.snapshot().isTrainingRoomExitLocked)
        var sawDefeatReset = false
        repeat(600) {
            if (!sawDefeatReset) {
                engine.tick(0.04f)
                if (engine.snapshot().trainingDefeatResetSec > 0f) {
                    sawDefeatReset = true
                }
            }
        }
        assertTrue("Expected player standing still to be defeated by Peon", sawDefeatReset)
        // Complete the defeat reset countdown.
        stepSeconds(engine, DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC + 0.2f)
        val afterRetry = engine.snapshot()
        val rProg = afterRetry.earthProgression!!
        assertEquals("Defeat during Peon must retry PEON stage", EarthProgressionStage.PEON, rProg.stage)
        assertEquals(4, rProg.characterLevel)
        assertEquals(2L, rProg.defenseTrainingPoints)
        assertEquals(1, rProg.earthLevel)
        assertEquals(setOf(EarthAbility.STONEBREAKER), rProg.unlockedEarthAbilities)
        assertEquals(rProg.maxHp, rProg.currentHp)
        assertEquals(153, afterRetry.enemies.single().hp)

        // Defeat Peon -> unlocks UP & DOWN, preserves Earth XP/level, applies crystal (1,2,1,1), full heal, 0 Peon XP.
        val xpBeforePeon = pStart.characterTotalXpWhole
        val lowPeon = engine.snapshot().enemies.single().copy(position = Vec2(430f, 360f), hp = 1)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = Vec2(430f, 420f),
            extraEnemies = listOf(lowPeon)
        )
        engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        val afterPeon = engine.snapshot()
        val pEnd = afterPeon.earthProgression!!
        assertEquals(EarthProgressionStage.COMPLETE, pEnd.stage)
        assertEquals("Peon must grant 0 permanent character XP", xpBeforePeon, pEnd.characterTotalXpWhole)
        assertEquals(1, pEnd.earthLevel)
        assertEquals(100L, pEnd.earthTotalXpWhole)
        assertEquals(
            setOf(EarthAbility.STONEBREAKER, EarthAbility.BOULDER_TOSS, EarthAbility.STONEGUARD),
            pEnd.unlockedEarthAbilities
        )
        assertTrue(pEnd.crystalBonusesApplied)
        assertEquals(pEnd.maxHp, pEnd.currentHp)
        val expectedLv4Crystal = CharacterStatsCalculator.calculate(
            characterLevel = 4,
            charmBonuses = CharacterCharmBonuses(1, 2, 1, 1)
        )
        assertEquals(expectedLv4Crystal.maxHpWhole.toInt(), pEnd.maxHp)
        assertEquals(expectedLv4Crystal.defenseFormatted, pEnd.defenseFormatted)
        assertEquals(expectedLv4Crystal.closeAttackFormatted, pEnd.closeAttackFormatted)
        assertEquals(expectedLv4Crystal.farAttackFormatted, pEnd.farAttackFormatted)

        // Deduplication check for Peon.
        assertTrue(dedup.advanceToPeonTransition())
        assertTrue(dedup.onPeonDefeated().first)
        assertFalse(dedup.onPeonDefeated().first)
        assertEquals(expectedLv4Crystal.maxHpWhole.toInt(), dedup.toSummary(26).maxHp)

        // Return to practice target keeps acquired Earth abilities & crystal stats live.
        assertTrue(engine.spawnEarthProgressionPracticeTarget())
        val practice = engine.snapshot()
        assertTrue(practice.enemies.single().isTrainingTarget)
        assertEquals(
            setOf(EarthAbility.STONEBREAKER, EarthAbility.BOULDER_TOSS, EarthAbility.STONEGUARD),
            practice.unlockedEarthAbilities
        )
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertTrue(engine.snapshot().stoneguardTempHp > 0)

        // Switching away resets cleanly with zero Earth progression lingering.
        engine.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        assertNull(engine.snapshot().earthProgression)
    }

    // -------------------------------------------------------------------------
    // 6. Deterministic representative combat simulations
    // -------------------------------------------------------------------------

    @Test
    fun deterministicSimulation_earthTrainerAndPeon_reportClearMetrics() {
        // --- Earth Trainer (Lv 2, Neutral Only) ---
        val tEngine = enterTrainingEngine(roll = 0.5)
        tEngine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        var tTicks = 0
        var tHits = 0
        var tDodges = 0
        var tGuardSeen = false
        while (tTicks < 3000) {
            val snap = tEngine.snapshot()
            if (snap.enemies.isEmpty() || snap.earthProgression?.stage != EarthProgressionStage.TRAINER) break
            if (snap.enemyStoneguardTempHp > 0) tGuardSeen = true
            val enemy = snap.enemies.first()
            val toEnemy = enemy.position - snap.playerPos
            val dist = toEnemy.length()
            val enemyTelegraphActive = snap.groundEffects.any {
                !it.fromPlayer && (it.kind == GroundEffectKind.RECT_PREP || it.kind == GroundEffectKind.SPELL_TELEGRAPH)
            }
            if (enemyTelegraphActive) {
                val perp = Vec2(-toEnemy.y, toEnemy.x).normalized()
                tEngine.setMoveInput(perp)
                tDodges++
            } else if (dist > 82f) {
                tEngine.setMoveInput(toEnemy.normalized())
            } else {
                tEngine.setMoveInput(Vec2.Zero)
                if (tEngine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)) tHits++
            }
            tEngine.tick(0.04f)
            tTicks++
        }
        val tEnd = tEngine.snapshot().earthProgression!!
        println(
            "TRAINER_SIM_SUMMARY stage=${tEnd.stage} ticks=$tTicks timeSec=${"%.2f".format(tTicks * 0.04f)} " +
                "playerHp=${tEnd.currentHp}/${tEnd.maxHp} strikes=$tHits dodgeTicks=$tDodges guardSeen=$tGuardSeen"
        )
        assertEquals(EarthProgressionStage.AWAITING_PEON_TRANSITION, tEnd.stage)
        assertTrue("Trainer should trigger Stoneguard in representative fight", tGuardSeen)

        // --- Earth Peon (Lv 4 well + Trainer rewards + Earth TAP) ---
        assertTrue(tEngine.advanceEarthProgressionToPeon())
        var pTicks = 0
        var pNeutral = 0
        var pBreaker = 0
        while (pTicks < 4500) {
            val snap = tEngine.snapshot()
            if (snap.enemies.isEmpty() || snap.earthProgression?.stage != EarthProgressionStage.PEON) break
            val enemy = snap.enemies.first()
            val toEnemy = enemy.position - snap.playerPos
            val dist = toEnemy.length()
            val danger = snap.groundEffects.any {
                !it.fromPlayer && (it.kind == GroundEffectKind.RECT_PREP || it.kind == GroundEffectKind.SPELL_TELEGRAPH)
            } || snap.projectiles.any { it.isEnemyTrainingProjectile }
            if (danger) {
                val perp = Vec2(-toEnemy.y, toEnemy.x).normalized()
                tEngine.setMoveInput(perp)
            } else if (dist > 78f) {
                tEngine.setMoveInput(toEnemy.normalized())
            } else {
                tEngine.setMoveInput(Vec2.Zero)
                if (tEngine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP)) {
                    pBreaker++
                } else if (tEngine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)) {
                    pNeutral++
                }
            }
            tEngine.tick(0.04f)
            pTicks++
        }
        val pEnd = tEngine.snapshot().earthProgression!!
        println(
            "PEON_SIM_SUMMARY stage=${pEnd.stage} ticks=$pTicks timeSec=${"%.2f".format(pTicks * 0.04f)} " +
                "playerHp=${pEnd.currentHp}/${pEnd.maxHp} breaker=$pBreaker neutral=$pNeutral " +
                "abilities=${pEnd.unlockedEarthAbilities.map { it.name }}"
        )
        assertEquals(EarthProgressionStage.COMPLETE, pEnd.stage)
    }
}
