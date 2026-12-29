package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.EarthProgressionSession
import com.example.game.EarthProgressionStage
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EngineEvent
import com.example.game.FrameTimingTracker
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.LiveAbilityCooldownCalculator
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class GateA26VerificationTest {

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
        repeat(120) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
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

    @Test
    fun combatAudit_trainerAndPeon_verifyCooldownsHitsAndPreRewardHp() {
        val dt = 0.04f
        val engine = enterTrainingEngine(roll = 0.5)
        val trainerStartEvents = engine.tick(dt) // flush initial queued events? Wait—select first!
        assertTrue(trainerStartEvents.isEmpty() || trainerStartEvents.none { it is EngineEvent.BossDoorLocked })

        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        val trainerLockEvents = engine.tick(0.001f)
        assertEquals(
            "BossDoorLocked must fire once when entering Earth Trainer",
            1,
            trainerLockEvents.count { it is EngineEvent.BossDoorLocked }
        )

        var tTicks = 0
        var tTime = 0f
        var tCastAttempts = 0
        var tCastsAccepted = 0
        var tActualHits = 0
        var tEnemyAttackAttempts = 0
        var tEnemyHits = 0
        var tTotalDmgReceived = 0
        var tLastPlayerHpBeforeReward = engine.snapshot().trainingPlayerHp
        var tLastEnemyHp = engine.snapshot().enemies.single().hp
        var tLastEnemyGuard = engine.snapshot().enemyStoneguardTempHp
        var tPrevEnemyPhase = EnemyAiPhase.CHASE
        val tAcceptedTimes = mutableListOf<Float>()

        while (tTicks < 3000) {
            val snap = engine.snapshot()
            if (snap.enemies.isEmpty() || snap.earthProgression?.stage != EarthProgressionStage.TRAINER) break
            tLastPlayerHpBeforeReward = snap.trainingPlayerHp
            val enemy = snap.enemies.first()
            val toEnemy = enemy.position - snap.playerPos
            val dist = toEnemy.length()
            val enemyTelegraphActive = snap.groundEffects.any {
                !it.fromPlayer && (it.kind == GroundEffectKind.RECT_PREP || it.kind == GroundEffectKind.SPELL_TELEGRAPH)
            }
            if (enemyTelegraphActive) {
                engine.setMoveInput(Vec2(-toEnemy.y, toEnemy.x).normalized())
            } else if (dist > 82f) {
                engine.setMoveInput(toEnemy.normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                tCastAttempts++
                if (engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)) {
                    tCastsAccepted++
                    tAcceptedTimes += tTime
                }
            }
            val events = engine.tick(dt)
            tTicks++
            tTime += dt
            val after = engine.snapshot()
            val dmgEvents = events.filterIsInstance<EngineEvent.PlayerDamaged>()
            if (dmgEvents.isNotEmpty()) {
                tEnemyHits += dmgEvents.size
                tTotalDmgReceived += dmgEvents.sumOf { it.amount }
            }
            val afterEnemy = after.enemies.firstOrNull()
            val afterHp = afterEnemy?.hp ?: 0
            val afterGuard = after.enemyStoneguardTempHp
            if (afterHp < tLastEnemyHp || afterGuard < tLastEnemyGuard) {
                tActualHits++
            }
            if (afterEnemy != null) {
                if (tPrevEnemyPhase != EnemyAiPhase.WIND_UP && afterEnemy.phase == EnemyAiPhase.WIND_UP) {
                    tEnemyAttackAttempts++
                }
                tPrevEnemyPhase = afterEnemy.phase
            }
            tLastEnemyHp = afterHp
            tLastEnemyGuard = afterGuard
        }

        val trainerEnd = engine.snapshot()
        assertEquals(EarthProgressionStage.AWAITING_PEON_TRANSITION, trainerEnd.earthProgression?.stage)
        val trainerFloatingXp = trainerEnd.floatingTexts.map { it.text }.filter { it.endsWith(" XP") }
        assertTrue("Expected +210 XP floating text on Trainer defeat", "+210 XP" in trainerFloatingXp)
        assertFalse(
            "Trainer banner must not leak raw training numbers",
            trainerEnd.activeBanner?.contains("Training", ignoreCase = true) == true
        )
        println(
            String.format(
                Locale.US,
                "A26_TRAINER_DETAIL ticks=%d timeSec=%.2f attempts=%d accepted=%d hits=%d " +
                    "enemyAtkAttempts=%d enemyHits=%d dmgReceived=%d preRewardHp=%d postRewardHp=%d/%d " +
                    "firstCasts=%s",
                tTicks, tTime, tCastAttempts, tCastsAccepted, tActualHits,
                tEnemyAttackAttempts, tEnemyHits, tTotalDmgReceived, tLastPlayerHpBeforeReward,
                trainerEnd.trainingPlayerHp, trainerEnd.trainingPlayerMaxHp,
                tAcceptedTimes.take(6).joinToString(",") { String.format(Locale.US, "%.2f", it) }
            )
        )

        // --- Earth Peon ---
        assertTrue(engine.advanceEarthProgressionToPeon())
        val peonLockEvents = engine.tick(0.001f)
        assertEquals(
            "BossDoorLocked must fire once when entering Earth Peon",
            1,
            peonLockEvents.count { it is EngineEvent.BossDoorLocked }
        )

        var pTicks = 0
        var pTime = 0f
        var pNeutralAttempts = 0
        var pEarthAttempts = 0
        var pActualHits = 0
        var pEnemyAttackAttempts = 0
        var pEnemyHits = 0
        var pTotalDmgReceived = 0
        var pLastPlayerHpBeforeReward = engine.snapshot().trainingPlayerHp
        var pLastEnemyHp = engine.snapshot().enemies.single().hp
        var pPrevEnemyPhase = EnemyAiPhase.CHASE
        val pCastLog = mutableListOf<Pair<String, Float>>()

        var minNextEarthTime = 0f
        var minNextNeutralTime = 0f
        var lockFreeTime = 0f
        val earthCd = EarthAbilitySpecs.STONEBREAKER_COOLDOWN_SEC
        val earthWindUp = EarthAbilitySpecs.STONEBREAKER_WINDUP_SEC
        val neutralCd = DebugTrainingRoom.STRIKE_COOLDOWN_SEC
        val sharedEarthToNeutral = earthCd * LiveAbilityCooldownCalculator.OTHER_EQUIPPED_COOLDOWN_FACTOR
        val sharedNeutralToEarth = neutralCd * LiveAbilityCooldownCalculator.OTHER_EQUIPPED_COOLDOWN_FACTOR
        assertEquals(0.90f, sharedEarthToNeutral, 0.001f)
        assertEquals(0.60f, sharedNeutralToEarth, 0.001f)

        var cooldownViolations = 0
        while (pTicks < 4500) {
            val snap = engine.snapshot()
            if (snap.enemies.isEmpty() || snap.earthProgression?.stage != EarthProgressionStage.PEON) break
            pLastPlayerHpBeforeReward = snap.trainingPlayerHp
            val enemy = snap.enemies.first()
            val toEnemy = enemy.position - snap.playerPos
            val dist = toEnemy.length()
            val danger = snap.groundEffects.any {
                !it.fromPlayer && (it.kind == GroundEffectKind.RECT_PREP || it.kind == GroundEffectKind.SPELL_TELEGRAPH)
            } || snap.projectiles.any { it.isEnemyTrainingProjectile }
            if (danger) {
                engine.setMoveInput(Vec2(-toEnemy.y, toEnemy.x).normalized())
            } else if (dist > 78f) {
                engine.setMoveInput(toEnemy.normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                pEarthAttempts++
                if (engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP)) {
                    if (pTime + 0.05f < maxOf(minNextEarthTime, lockFreeTime)) {
                        cooldownViolations++
                    }
                    pCastLog += "E" to pTime
                    minNextEarthTime = pTime + earthWindUp + earthCd
                    minNextNeutralTime = maxOf(minNextNeutralTime, pTime + earthWindUp + sharedEarthToNeutral)
                    lockFreeTime = pTime + earthWindUp
                } else {
                    pNeutralAttempts++
                    if (engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)) {
                        if (pTime + 0.05f < maxOf(minNextNeutralTime, lockFreeTime)) {
                            cooldownViolations++
                        }
                        pCastLog += "N" to pTime
                        minNextNeutralTime = pTime + neutralCd
                        minNextEarthTime = maxOf(minNextEarthTime, pTime + sharedNeutralToEarth)
                    }
                }
            }
            val events = engine.tick(dt)
            pTicks++
            pTime += dt
            val after = engine.snapshot()
            val dmgEvents = events.filterIsInstance<EngineEvent.PlayerDamaged>()
            if (dmgEvents.isNotEmpty()) {
                pEnemyHits += dmgEvents.size
                pTotalDmgReceived += dmgEvents.sumOf { it.amount }
            }
            val afterEnemy = after.enemies.firstOrNull()
            val afterHp = afterEnemy?.hp ?: 0
            if (afterHp < pLastEnemyHp) {
                pActualHits++
            }
            if (afterEnemy != null) {
                if (pPrevEnemyPhase != EnemyAiPhase.WIND_UP && afterEnemy.phase == EnemyAiPhase.WIND_UP) {
                    pEnemyAttackAttempts++
                }
                pPrevEnemyPhase = afterEnemy.phase
            }
            pLastEnemyHp = afterHp
        }

        val peonEnd = engine.snapshot()
        assertEquals(EarthProgressionStage.COMPLETE, peonEnd.earthProgression?.stage)
        assertEquals("Zero cooldown or windup-lock violations allowed", 0, cooldownViolations)
        assertTrue(
            "Peon grants 0 permanent XP and must NOT spawn floating XP text",
            peonEnd.floatingTexts.none { it.text.endsWith(" XP") }
        )
        val earthCasts = pCastLog.count { it.first == "E" }
        val neutralCasts = pCastLog.count { it.first == "N" }
        println(
            String.format(
                Locale.US,
                "A26_PEON_DETAIL ticks=%d timeSec=%.2f earthAttempts=%d neutralAttempts=%d " +
                    "earthCasts=%d neutralCasts=%d actualHits=%d violations=%d " +
                    "enemyAtkAttempts=%d enemyHits=%d dmgReceived=%d preRewardHp=%d postRewardHp=%d/%d " +
                    "casts=%s",
                pTicks, pTime, pEarthAttempts, pNeutralAttempts,
                earthCasts, neutralCasts, pActualHits, cooldownViolations,
                pEnemyAttackAttempts, pEnemyHits, pTotalDmgReceived, pLastPlayerHpBeforeReward,
                peonEnd.trainingPlayerHp, peonEnd.trainingPlayerMaxHp,
                pCastLog.joinToString(",") { "${it.first}@${String.format(Locale.US, "%.2f", it.second)}" }
            )
        )
    }

    @Test
    fun contributionBasedElementalXp_splitsAccuratelyAcrossMultipleElements() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.EARTH, hpBefore = 100, hpAfter = 40)   // 60 damage
            .record(ElementType.NEUTRAL, hpBefore = 40, hpAfter = 0)   // 40 damage
        assertEquals(60L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(40L, ledger.contributionOf(ElementType.NEUTRAL))

        val award = ExperienceRewardCalculator.calculate(
            baseXp = 50L,
            enemyLevel = 2,
            damageLedger = ledger,
            learningRelationshipFor = { LearningRelationship.ORDINARY }
        )
        assertEquals(100_000L, award.characterXpUnits)
        val earthXp = award.elementXpUnitsOf(ElementType.EARTH)
        val neutralXp = award.elementXpUnitsOf(ElementType.NEUTRAL)
        assertEquals("60% Earth contribution should receive 60% of elemental XP", 60_000L, earthXp)
        assertEquals("40% Neutral contribution should receive 40% of elemental XP", 40_000L, neutralXp)
    }

    @Test
    fun stoneguardFullAbsorption_doesNotEmitPlayerDamagedHapticEvent() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(15)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT)
        // Activate Stoneguard (strong temp HP at Lv 15).
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        val guardBefore = engine.snapshot().stoneguardTempHp
        assertTrue("Expected positive Stoneguard temp HP", guardBefore > 0)

        // Move Rat right beside player and step until it strikes once.
        val rat = engine.snapshot().enemies.single().copy(position = engine.snapshot().playerPos + Vec2(0f, -38f))
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = engine.snapshot().playerPos,
            extraEnemies = listOf(rat)
        )
        // Re-apply Stoneguard after zone reload.
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        val hpBefore = engine.snapshot().trainingPlayerHp
        val events = stepSeconds(engine, 4.5f)
        val hpAfter = engine.snapshot().trainingPlayerHp
        assertEquals("Fully absorbed hit must preserve player HP", hpBefore, hpAfter)
        assertTrue(
            "PlayerDamaged haptic event must NOT fire when Stoneguard absorbs 100% of damage",
            events.none { it is EngineEvent.PlayerDamaged }
        )
    }

    @Test
    fun openingSequence_spawnsFloatingCharacterXpWithoutElementalOrTrainingText() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        val wave1 = engine.snapshot().enemies
        val rat = wave1.first().copy(position = engine.snapshot().playerPos + Vec2(0f, -36f), hp = 1)
        engine.loadDebugTrainingZoneForTest(
            targetZone = DebugTrainingRoom.createDefinition(),
            spawnPos = engine.snapshot().playerPos,
            extraEnemies = listOf(rat)
        )
        // Use a fresh progression session via selectTrainingEncounter then direct low-HP check:
        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        val liveRat = engine.snapshot().enemies.first()
        var safety = 0
        while (safety < 600 && engine.snapshot().enemies.any { it.id == liveRat.id }) {
            val e = engine.snapshot().enemies.first { it.id == liveRat.id }
            val to = e.position - engine.snapshot().playerPos
            if (to.length() > 75f) {
                engine.setMoveInput(to.normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
            }
            engine.tick(0.04f)
            safety++
        }
        val texts = engine.snapshot().floatingTexts.map { it.text }
        assertTrue("Expected +10 XP floating text for Rat defeat, got $texts", "+10 XP" in texts)
        assertTrue(
            "World floating text must NOT contain Neutral XP or training points: $texts",
            texts.none { it.contains("Neutral", ignoreCase = true) || it.contains("Training", ignoreCase = true) }
        )
    }

    @Test
    fun floatingTexts_stayBoundedUnderRapidCombatSpam() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        repeat(45) {
            engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
            engine.tick(0.001f)
            engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP)
            engine.tick(0.001f)
        }
        assertTrue(
            "floatingTexts must stay capped at MAX_FLOATING_TEXTS (${GameEngine.MAX_FLOATING_TEXTS})",
            engine.snapshot().floatingTexts.size <= GameEngine.MAX_FLOATING_TEXTS
        )
    }

    @Test
    fun frameTimingTracker_disabledByDefault_tracksSlowFramesAndResets() {
        val tracker = FrameTimingTracker(slowFrameThresholdMs = 20f)
        assertFalse(tracker.isEnabled)
        tracker.recordFrameDurationMs(35f)
        assertEquals(0L, tracker.snapshot().frameCount)
        assertEquals(0f, tracker.snapshot().worstFrameMs, 0.001f)

        tracker.setEnabled(true)
        tracker.recordFrameDurationMs(8.5f)
        tracker.recordFrameDurationMs(24.25f)
        tracker.recordFrameDurationNanos(12_000_000L)
        val snap = tracker.snapshot()
        assertTrue(snap.isEnabled)
        assertEquals(3L, snap.frameCount)
        assertEquals(1L, snap.slowFrameCount)
        assertEquals(24.25f, snap.worstFrameMs, 0.001f)
        assertEquals(12.0f, snap.lastFrameMs, 0.001f)

        tracker.reset()
        val resetSnap = tracker.snapshot()
        assertTrue("reset() keeps enabled state", resetSnap.isEnabled)
        assertEquals(0L, resetSnap.frameCount)
        assertEquals(0L, resetSnap.slowFrameCount)
        assertEquals(0f, resetSnap.worstFrameMs, 0.001f)
        assertEquals(0f, resetSnap.lastFrameMs, 0.001f)
    }
}
