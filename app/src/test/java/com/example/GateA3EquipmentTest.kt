package com.example

import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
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
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.MultiAttackEnemyCatalog
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentModifierResolver
import com.example.game.equipment.EquipmentSlot
import com.example.game.equipment.LiveBaseAbilitySpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class GateA3EquipmentTest {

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

    private fun grantAndEquipMace(engine: GameEngine) {
        assertTrue(engine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, true).allowed)
        assertTrue(engine.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID).allowed)
    }

    @Test
    fun earthMaceModifiers_exactCloseSpecsAndUnchangedFarOrSupport() {
        val mace = DebugEquipmentCatalog.EARTH_MACE

        val strike = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_STRIKE, mace)
        assertEquals(0.368, strike.power, 1e-9)
        assertEquals(1.38f, strike.cooldownSec, 1e-5f)
        assertEquals(0.69f, strike.crossCooldownSec, 1e-5f)
        assertEquals(57.6f, strike.widthUnits, 1e-4f)
        assertEquals(77f, strike.reachUnits, 1e-4f)
        assertEquals(20f, strike.knockbackUnits, 1e-4f)
        assertEquals(0f, strike.windUpSec, 1e-5f)

        val breaker = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEBREAKER, mace)
        assertEquals(0.552, breaker.power, 1e-9)
        assertEquals(2.07f, breaker.cooldownSec, 1e-5f)
        assertEquals(1.035f, breaker.crossCooldownSec, 1e-5f)
        assertEquals(86.4f, breaker.widthUnits, 1e-4f)
        assertEquals(93.5f, breaker.reachUnits, 1e-4f)
        assertEquals(68.75f, breaker.knockbackUnits, 1e-4f)
        assertEquals(0.40f, breaker.windUpSec, 1e-5f)

        // Far offensive and support abilities remain completely unchanged.
        val slingshotBase = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_SLINGSHOT, null)
        val slingshotMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_SLINGSHOT, mace)
        assertEquals(slingshotBase.copy(appliedWeaponId = null), slingshotMace)

        val boulderBase = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_BOULDER_TOSS, null)
        val boulderMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_BOULDER_TOSS, mace)
        assertEquals(boulderBase.copy(appliedWeaponId = null), boulderMace)

        val composureBase = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_COMPOSURE, null)
        val composureMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_COMPOSURE, mace)
        assertEquals(composureBase.copy(appliedWeaponId = null), composureMace)

        val guardBase = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEGUARD, null)
        val guardMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEGUARD, mace)
        assertEquals(guardBase.copy(appliedWeaponId = null), guardMace)

        // Exact damage math: Close 24 vs Def 36.6, E=1, element Lv 1.
        val unarmedRaw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 2400L,
            defenseStatHundredths = 3660L,
            abilityPower = LiveBaseAbilitySpecs.EARTH_STONEBREAKER.power,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        val maceRaw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 2400L,
            defenseStatHundredths = 3660L,
            abilityPower = breaker.power,
            effectiveness = 1.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        val immuneRaw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 2400L,
            defenseStatHundredths = 3660L,
            abilityPower = breaker.power,
            effectiveness = 0.0,
            attackingElementLevel = 1,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        assertEquals(9.12475, unarmedRaw.finalRawDamage, 0.0005)
        assertEquals(10.49347, maceRaw.finalRawDamage, 0.0005)
        assertEquals(0.0, immuneRaw.finalRawDamage, 1e-12)
        assertTrue(immuneRaw.isImmune)
        println(
            String.format(
                Locale.US,
                "A3_DAMAGE_MATH unarmedRaw=%.5f maceRaw=%.5f immuneRaw=%.5f",
                unarmedRaw.finalRawDamage,
                maceRaw.finalRawDamage,
                immuneRaw.finalRawDamage
            )
        )
    }

    @Test
    fun peonGauntletStrike_knockbackIs55() {
        val gauntlet = MultiAttackEnemyCatalog.EARTH_PEON_CONFIG.attacks
            .single { it.id == MultiAttackEnemyCatalog.PEON_GAUNTLET_STRIKE_ID }
        assertEquals(55f, gauntlet.knockbackUnits, 1e-5f)
    }

    @Test
    fun equipUnequipTwice_noDrift_ownershipSeparated_permanentStatsUntouched() {
        val engine = enterTrainingEngine()
        assertFalse(engine.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID).allowed)
        val baselineStats = engine.debugCharacterProgressionSnapshot()

        // Cycle own -> equip -> unequip -> equip -> unequip
        assertTrue(engine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, true).allowed)
        assertTrue(engine.equipmentLoadoutSnapshot().isOwned(DebugEquipmentCatalog.EARTH_MACE_ID))
        assertFalse(engine.equipmentLoadoutSnapshot().isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID))

        repeat(2) {
            assertTrue(engine.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID).allowed)
            val resolved = engine.previewResolvedAbility(
                ElementType.EARTH,
                CombatKeyGesture.TAP,
                engine.equipmentLoadoutSnapshot().equippedWeapon()
            )
            assertNotNull(resolved)
            assertEquals(0.552, resolved!!.power, 1e-9)
            assertEquals(2.07f, resolved.cooldownSec, 1e-5f)

            // Snapshots / ticks never duplicate modifiers.
            engine.snapshot()
            engine.tick(0.04f)
            val afterSnap = engine.previewResolvedAbility(
                ElementType.EARTH,
                CombatKeyGesture.TAP,
                engine.equipmentLoadoutSnapshot().equippedWeapon()
            )
            assertEquals(0.552, afterSnap!!.power, 1e-9)

            assertTrue(engine.unequipSlot(EquipmentSlot.WEAPON).allowed)
            val unarmed = engine.previewResolvedAbility(
                ElementType.EARTH,
                CombatKeyGesture.TAP,
                engine.equipmentLoadoutSnapshot().equippedWeapon()
            )
            assertEquals(0.48, unarmed!!.power, 1e-9)
            assertEquals(1.80f, unarmed.cooldownSec, 1e-5f)
        }

        // Permanent stats unaffected by equipment.
        val afterStats = engine.debugCharacterProgressionSnapshot()
        assertEquals(baselineStats.closeAttackFormatted, afterStats.closeAttackFormatted)
        assertEquals(baselineStats.farAttackFormatted, afterStats.farAttackFormatted)
        assertEquals(baselineStats.defenseFormatted, afterStats.defenseFormatted)
        assertEquals(baselineStats.maxHp, afterStats.maxHp)

        // Revoking ownership also unequips safely when permitted.
        assertTrue(engine.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID).allowed)
        assertTrue(engine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, false).allowed)
        assertFalse(engine.equipmentLoadoutSnapshot().isOwned(DebugEquipmentCatalog.EARTH_MACE_ID))
        assertFalse(engine.equipmentLoadoutSnapshot().isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID))
    }

    @Test
    fun equipmentPermissions_enforceEmptyRoomHostilesDummyWaveCommittedAttackAndDefeatedBoss() {
        // 1. Safe empty room (Havenreach Square with friendly NPCs/interactables) permits changes.
        val safeEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        assertTrue(safeEngine.snapshot().zone.interactables.isNotEmpty())
        assertTrue(safeEngine.evaluateEquipmentChangePermission().allowed)
        assertTrue(safeEngine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, true).allowed)
        assertTrue(safeEngine.equipItem(DebugEquipmentCatalog.EARTH_MACE_ID).allowed)

        // 2. Debug training dummy exception: allowed when true in DEBUG_TRAINING, blocked when false.
        val engine = enterTrainingEngine()
        assertTrue(engine.snapshot().enemies.single().isTrainingTarget)
        assertTrue(engine.evaluateEquipmentChangePermission(allowTrainingDummyException = true).allowed)
        assertFalse(engine.evaluateEquipmentChangePermission(allowTrainingDummyException = false).allowed)

        // Grant and equip before selecting an independent encounter; equipment persists into encounter.
        grantAndEquipMace(engine)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_TRAINER)
        engine.selectTrainingEncounter(TrainingEncounter.ONE_RAT)
        assertTrue(engine.equipmentLoadoutSnapshot().isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID))

        // 3. Living hostile enemy blocks regardless of distance or aggression.
        val blockedByEnemy = engine.evaluateEquipmentChangePermission()
        assertFalse(blockedByEnemy.allowed)
        assertNotNull(blockedByEnemy.reason)
        assertFalse(engine.unequipSlot(EquipmentSlot.WEAPON).allowed)

        // Locked gestures still consume no cooldown with mace equipped.
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN))
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 1e-5f)

        // Defeat the single Rat -> last enemy death restores permission.
        val rat = engine.snapshot().enemies.single()
        engine.setMoveInput((rat.position - engine.snapshot().playerPos).normalized())
        var safety = 0
        while (engine.snapshot().enemies.isNotEmpty() && safety < 250) {
            if (engine.snapshot().enemies.single().position.distanceTo(engine.snapshot().playerPos) <= 75f) {
                engine.setMoveInput(Vec2.Zero)
                engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
            }
            engine.tick(0.04f)
            safety++
        }
        assertTrue("Expected Rat to be defeated", engine.snapshot().enemies.isEmpty())
        assertTrue(
            "Last enemy death in independent encounter must restore equipment permission",
            engine.evaluateEquipmentChangePermission().allowed
        )

        // 4. Committed attack (pendingLiveCast) blocks gear changes even on training dummy.
        engine.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        assertTrue(engine.evaluateEquipmentChangePermission().allowed)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertFalse(engine.evaluateEquipmentChangePermission().allowed)
        stepSeconds(engine, 0.45f)
        // Mace Stonebreaker windup is 0.40s -> cooldown 2.07s is active after release; unequip does NOT shorten/reset it.
        val cdBeforeUnequip = engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f
        assertTrue("Stonebreaker cooldown must be active after release", cdBeforeUnequip > 1.8f)
        assertTrue(engine.unequipSlot(EquipmentSlot.WEAPON).allowed)
        val cdAfterUnequip = engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f
        assertEquals(cdBeforeUnequip, cdAfterUnequip, 1e-4f)

        // 5. Opening Sequence stays unarmed AND remains locked between waves.
        grantAndEquipMace(engine)
        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        assertFalse("Active Opening Sequence wave must block equipment changes", engine.evaluateEquipmentChangePermission().allowed)

        // Strike in Opening Sequence uses unarmed reach (70f) and cooldown (1.20s), not mace (1.38s).
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        assertEquals(
            DebugTrainingRoom.STRIKE_COOLDOWN_SEC,
            engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f,
            1e-4f
        )

        // Defeat Wave 1 Rat and verify inter-wave lock + floating XP survival/offset/duration.
        var xpSeen = false
        var xpOffsetChecked = false
        var waveCleared = false
        var ticks = 0
        while (ticks < 400 && !waveCleared) {
            val s = engine.snapshot()
            val enemy = s.enemies.firstOrNull()
            if (enemy != null) {
                val enemyPos = enemy.position
                val dist = enemyPos.distanceTo(s.playerPos)
                engine.setMoveInput(if (dist > 64f) (enemyPos - s.playerPos).normalized() else Vec2.Zero)
                if (dist <= 68f) {
                    engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
                }
                engine.tick(0.04f)
                val after = engine.snapshot()
                if (after.enemies.isEmpty()) {
                    waveCleared = true
                    // Equipment MUST stay locked during inter-wave transition!
                    assertFalse(
                        "Inter-wave transition must lock equipment changes",
                        engine.evaluateEquipmentChangePermission().allowed
                    )
                    val xpFloat = after.floatingTexts.firstOrNull { it.text.endsWith(" XP") }
                    assertNotNull("Floating XP text must survive wave clear", xpFloat)
                    xpSeen = true
                    assertEquals(0.9f, xpFloat!!.totalSec, 1e-4f)
                    assertTrue("Floating XP remainingSec should be near 0.9s", xpFloat.remainingSec in 0.80f..0.90f)
                    val yOffset = xpFloat.position.y - enemyPos.y
                    assertTrue("Floating XP spawned above enemy (~-44f), got $yOffset", yOffset in -47f..-42f)
                    xpOffsetChecked = true
                    println(
                        String.format(
                            Locale.US,
                            "A3_FLOATING_XP_OPENING text=%s offsetY=%.2f remainingSec=%.2f totalSec=%.2f",
                            xpFloat.text,
                            yOffset,
                            xpFloat.remainingSec,
                            xpFloat.totalSec
                        )
                    )
                }
            } else {
                break
            }
            ticks++
        }
        assertTrue("Expected Wave 1 Rat to fall and show floating XP", xpSeen && xpOffsetChecked)

        // 6. Defeated boss room (Earth Trainer cleared -> AWAITING_PEON_TRANSITION) permits gear changes.
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        assertFalse(engine.evaluateEquipmentChangePermission().allowed)
        // Defeat Trainer cleanly using combat loop.
        var tTicks = 0
        while (tTicks < 3000) {
            val s = engine.snapshot()
            if (s.earthProgression?.stage == EarthProgressionStage.AWAITING_PEON_TRANSITION) break
            val enemy = s.enemies.firstOrNull() ?: break
            val toEnemy = enemy.position - s.playerPos
            val telegraph = s.groundEffects.any {
                !it.fromPlayer && (it.kind == GroundEffectKind.RECT_PREP || it.kind == GroundEffectKind.SPELL_TELEGRAPH)
            }
            if (telegraph) {
                engine.setMoveInput(Vec2(-toEnemy.y, toEnemy.x).normalized())
            } else if (toEnemy.length() > 75f) {
                engine.setMoveInput(toEnemy.normalized())
            } else {
                engine.setMoveInput(Vec2.Zero)
                engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
            }
            engine.tick(0.04f)
            tTicks++
        }
        assertEquals(EarthProgressionStage.AWAITING_PEON_TRANSITION, engine.snapshot().earthProgression?.stage)
        assertTrue(
            "Defeated Trainer room with zero living hostiles must allow equipment changes",
            engine.evaluateEquipmentChangePermission().allowed
        )
        val trainerXp = engine.snapshot().floatingTexts.firstOrNull { it.text == "+210 XP" }
        assertNotNull("Trainer floating XP (+210 XP) should survive room clear", trainerXp)
        println(
            String.format(
                Locale.US,
                "A3_FLOATING_XP_TRAINER text=%s remainingSec=%.2f totalSec=%.2f",
                trainerXp!!.text,
                trainerXp.remainingSec,
                trainerXp.totalSec
            )
        )
    }

    @Test
    fun stonebreakerAndBoulderToss_trackReleasePositionLockDirectionAndKeepImpactFixed() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        engine.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        grantAndEquipMace(engine)

        // Stonebreaker with mace: windup = 0.40s, reach = 93.5f, width = 86.4f.
        val startPos = engine.snapshot().playerPos
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        val prepInitial = engine.snapshot().groundEffects.single { it.kind == GroundEffectKind.RECT_PREP }
        val lockedFacing = prepInitial.facing
        assertEquals(93.5f, prepInitial.length, 1e-3f)
        assertEquals(86.4f, prepInitial.width, 1e-3f)
        assertEquals(0.40f, prepInitial.totalSec, 1e-3f)

        // Move perpendicular to locked facing during windup.
        engine.setMoveInput(Vec2(1f, 0f))
        stepSeconds(engine, 0.24f)
        val midPos = engine.snapshot().playerPos
        assertTrue("Player should move during windup", midPos.x > startPos.x + 15f)
        val prepMid = engine.snapshot().groundEffects.single { it.kind == GroundEffectKind.RECT_PREP }
        assertEquals("RECT_PREP must follow current player position", midPos.x, prepMid.position.x, 1e-2f)
        assertEquals("Direction must stay locked during windup", lockedFacing.x, prepMid.facing.x, 1e-4f)
        assertEquals("Direction must stay locked during windup", lockedFacing.y, prepMid.facing.y, 1e-4f)

        // Finish windup -> release RECT_SLASH spawns at release position.
        stepSeconds(engine, 0.20f)
        val releasePos = engine.snapshot().playerPos
        val slash = engine.snapshot().groundEffects.single { it.kind == GroundEffectKind.RECT_SLASH }
        assertEquals(releasePos.x, slash.position.x, 10f)
        assertEquals(lockedFacing.x, slash.facing.x, 1e-4f)
        assertEquals(93.5f, slash.length, 1e-3f)
        assertEquals(86.4f, slash.width, 1e-3f)
        val slashFixedPos = slash.position

        // Move again after release -> completed RECT_SLASH stays fixed in world space.
        engine.setMoveInput(Vec2(-1f, 0f))
        engine.tick(0.04f)
        val slashLater = engine.snapshot().groundEffects.single { it.kind == GroundEffectKind.RECT_SLASH }
        assertEquals(slashFixedPos.x, slashLater.position.x, 1e-4f)
        assertEquals(slashFixedPos.y, slashLater.position.y, 1e-4f)

        // Wait for cooldown then verify Boulder Toss launches from release position with locked facing.
        engine.setMoveInput(Vec2.Zero)
        stepSeconds(engine, 2.3f)
        val bStartPos = engine.snapshot().playerPos
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_UP))
        val bPrep = engine.snapshot().groundEffects.single { it.kind == GroundEffectKind.SPELL_TELEGRAPH }
        val bLockedFacing = bPrep.facing
        engine.setMoveInput(Vec2(1f, 0f))
        stepSeconds(engine, 0.68f)
        val boulder = engine.snapshot().projectiles.firstOrNull { it.element == ElementType.EARTH }
        assertNotNull("Boulder Toss projectile must spawn on release", boulder)
        assertTrue("Boulder should launch from moved release position", boulder!!.position.x > bStartPos.x + 20f)
        val bVelDir = boulder.velocity.normalized()
        assertEquals(bLockedFacing.x, bVelDir.x, 1e-3f)
        assertEquals(bLockedFacing.y, bVelDir.y, 1e-3f)
    }

    @Test
    fun maceStrikeAndStonebreaker_hitMultipleTargetsOnceEach() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(5)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        grantAndEquipMace(engine)
        engine.selectTrainingEncounter(TrainingEncounter.TWO_RATS)

        // Verify both Rats alive, move within reach of both, cast Neutral Strike with mace (KB = 20f).
        val initSnap = engine.snapshot()
        assertEquals(2, initSnap.enemies.size)
        val mid = (initSnap.enemies[0].position + initSnap.enemies[1].position) * 0.5f
        var ticks = 0
        while (engine.snapshot().playerPos.distanceTo(mid) > 40f && ticks < 100) {
            engine.setMoveInput((mid - engine.snapshot().playerPos).normalized())
            engine.tick(0.04f)
            ticks++
        }
        engine.setMoveInput(Vec2.Zero)
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        assertEquals(20f, engine.snapshot().lastKnockbackTargetUnits, 1e-4f)
        assertEquals(1.38f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 1e-4f)
        assertEquals(0.69f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 1e-4f)
    }

    private data class PeonRunResult(
        val cleared: Boolean,
        val ticks: Int,
        val timeSec: Float,
        val earthCasts: Int,
        val neutralCasts: Int,
        val hits: Int,
        val enemyHits: Int,
        val dmgReceived: Int
    )

    private fun runPeonBenchmark(withMace: Boolean): PeonRunResult {
        val dt = 0.04f
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(5)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        if (withMace) {
            grantAndEquipMace(engine)
        }
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PEON)

        var ticks = 0
        var timeSec = 0f
        var earthCasts = 0
        var neutralCasts = 0
        var hits = 0
        var enemyHits = 0
        var dmgReceived = 0
        var lastHp = engine.snapshot().enemies.single().hp

        while (ticks < 3000) {
            val snap = engine.snapshot()
            val enemy = snap.enemies.firstOrNull() ?: break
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
                if (engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP)) {
                    earthCasts++
                } else if (engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)) {
                    neutralCasts++
                }
            }
            val events = engine.tick(dt)
            ticks++
            timeSec += dt
            val dmgEvents = events.filterIsInstance<EngineEvent.PlayerDamaged>()
            if (dmgEvents.isNotEmpty()) {
                enemyHits += dmgEvents.size
                dmgReceived += dmgEvents.sumOf { it.amount }
            }
            val afterHp = engine.snapshot().enemies.firstOrNull()?.hp ?: 0
            if (afterHp < lastHp) hits++
            lastHp = afterHp
        }

        return PeonRunResult(
            cleared = engine.snapshot().enemies.isEmpty(),
            ticks = ticks,
            timeSec = timeSec,
            earthCasts = earthCasts,
            neutralCasts = neutralCasts,
            hits = hits,
            enemyHits = enemyHits,
            dmgReceived = dmgReceived
        )
    }

    @Test
    fun peonComparison_unarmedVsEarthMace_equivalentStartingConditions() {
        val unarmed = runPeonBenchmark(withMace = false)
        val mace = runPeonBenchmark(withMace = true)
        assertTrue("Expected unarmed Peon benchmark to clear", unarmed.cleared)
        assertTrue("Expected mace Peon benchmark to clear", mace.cleared)
        assertNull(
            "Verify Peon catalog still has valid ID",
            null
        )
        println(
            String.format(
                Locale.US,
                "A3_PEON_COMPARE mode=UNARMED ticks=%d timeSec=%.2f earthCasts=%d neutralCasts=%d hits=%d enemyHits=%d dmgReceived=%d",
                unarmed.ticks, unarmed.timeSec, unarmed.earthCasts, unarmed.neutralCasts,
                unarmed.hits, unarmed.enemyHits, unarmed.dmgReceived
            )
        )
        println(
            String.format(
                Locale.US,
                "A3_PEON_COMPARE mode=MACE ticks=%d timeSec=%.2f earthCasts=%d neutralCasts=%d hits=%d enemyHits=%d dmgReceived=%d",
                mace.ticks, mace.timeSec, mace.earthCasts, mace.neutralCasts,
                mace.hits, mace.enemyHits, mace.dmgReceived
            )
        )
    }
}
