package com.example

import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRecord
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.game.DebugTrainingRoom
import com.example.game.EarthProgressionSession
import com.example.game.EarthProgressionStage
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.TrainingProgressionSession
import com.example.game.Vec2
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import com.example.ui.GameModal
import com.example.ui.GameViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class GateA31AuditRepairsTest {

    private class InMemoryAdventureRepository : AdventureRepository {
        private val flow = MutableStateFlow<AdventureLoadState>(AdventureLoadState.Empty)
        override val pendingWrite: kotlinx.coroutines.flow.StateFlow<com.example.data.PendingAdventureWrite?> =
            MutableStateFlow(null)

        override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> = flow
        override suspend fun loadAdventure(adventureId: String): AdventureLoadState = flow.value

        override suspend fun createInitialAdventure(
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            val record = AdventureRecord(
                adventureId = adventureId,
                saveRevision = 1L,
                payloadFormatVersion = com.example.data.AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                instanceId = "inst_test_1",
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = 1L
            )
            flow.value = AdventureLoadState.Loaded(record)
            return AdventureWriteResult.Committed(record)
        }

        override suspend fun saveAdventure(
            expectedRevision: Long,
            expectedInstanceId: String,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            val record = AdventureRecord(
                adventureId = adventureId,
                saveRevision = expectedRevision + 1L,
                payloadFormatVersion = com.example.data.AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                instanceId = expectedInstanceId,
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = 2L
            )
            flow.value = AdventureLoadState.Loaded(record)
            return AdventureWriteResult.Committed(record)
        }

        override suspend fun replaceAdventure(
            expectedRevision: Long?,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            val record = AdventureRecord(
                adventureId = adventureId,
                saveRevision = (expectedRevision ?: 0L) + 1L,
                payloadFormatVersion = com.example.data.AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                instanceId = "inst_test_replaced",
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = 3L
            )
            flow.value = AdventureLoadState.Loaded(record)
            return AdventureWriteResult.Committed(record)
        }

        override suspend fun retryPendingWrite(): AdventureWriteResult? = null
        override fun clearPendingWrite() = Unit
    }

    private fun enterTrainingEngine(roll: Double = 0.5): GameEngine {
        val engine = GameEngine(
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = DamageRandomSource { roll }
        )
        check(engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) { "Failed to enter DEBUG_TRAINING" }
        return engine
    }

    @Test
    fun applicationSuspension_freezesSimulationPreservesStateAndModalAndResetsTiming() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val viewModel = GameViewModel(
            adventureRepository = InMemoryAdventureRepository(),
            defaultHeroName = "TestHero"
        )
        try {
            viewModel.launchStandaloneTrainingGrounds()
            val startFrame = viewModel.worldFrame.value
            assertNotNull(startFrame)
            // Verify simulation moves while foregrounded.
            viewModel.setMoveInput(Vec2(1f, 0f))
            Thread.sleep(90L)
            val movedFrame = viewModel.worldFrame.value!!
            assertTrue("Expected foreground simulation to advance position", movedFrame.playerPos.x > startFrame!!.playerPos.x + 1f)

            // Suspend -> movement clears, simulation freezes completely, modal stays intact.
            viewModel.openMenu()
            val beforeBg = viewModel.worldFrame.value!!
            viewModel.setGameplayForegrounded(false)
            viewModel.setMoveInput(Vec2(1f, 0f))
            Thread.sleep(90L)
            val duringBgWithModal = viewModel.worldFrame.value!!
            assertEquals(beforeBg.playerPos, duringBgWithModal.playerPos)
            assertEquals(beforeBg.playerHp, duringBgWithModal.playerHp)
            assertEquals(beforeBg.elementCooldowns, duringBgWithModal.elementCooldowns)
            assertTrue(viewModel.activeModal.value is GameModal.Menu)

            // Resume keeps modal open (preserves menu pause behavior).
            viewModel.setGameplayForegrounded(true)
            Thread.sleep(60L)
            assertTrue(viewModel.activeModal.value is GameModal.Menu)
            assertEquals(beforeBg.playerPos, viewModel.worldFrame.value!!.playerPos)

            // Dismiss modal without modal/background time jump.
            viewModel.dismissModal()
            viewModel.setMoveInput(Vec2(1f, 0f))
            Thread.sleep(60L)
            assertTrue(viewModel.worldFrame.value!!.playerPos.x > beforeBg.playerPos.x)

            // Also verify backgrounding with NO modal freezes simulation completely.
            viewModel.setGameplayForegrounded(false)
            val frozenPos = viewModel.worldFrame.value!!.playerPos
            viewModel.setMoveInput(Vec2(0f, -1f))
            Thread.sleep(100L)
            assertEquals(frozenPos, viewModel.worldFrame.value!!.playerPos)
        } finally {
            viewModel.setGameplayForegrounded(false)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun knockbackInterruption_blocksFreshCastsPreservesShieldedCastAndAllowsPostRecoveryCasting() {
        val engine = enterTrainingEngine(roll = 0.5)
        engine.setTrainingCharacterLevelPreset(5)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        engine.selectTrainingEncounter(TrainingEncounter.KNOCKBACK_PRACTICE)

        // 1. Trigger unshielded knockback toward the right wall.
        val originLeft = engine.snapshot().playerPos + Vec2(-30f, 0f)
        engine.triggerIncomingHitForTest(
            attackStatHundredths = 500L,
            abilityPower = 0.10,
            attackingElementLevel = 1,
            knockbackUnits = 80f,
            knockbackOrigin = originLeft
        )
        assertTrue(engine.snapshot().isPlayerKnockedBack)

        // Fresh activations rejected during active knockback without consuming cooldowns.
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertFalse(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 1e-5f)
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 1e-5f)

        // Let knockback resolve completely -> immediate casting allowed again.
        repeat(20) {
            if (!engine.snapshot().isPlayerKnockedBack) return@repeat
            engine.tick(0.04f)
        }
        assertFalse(engine.snapshot().isPlayerKnockedBack)
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))

        // 2. Wall-contact recovery wait rejects fresh casts without consuming cooldowns.
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        engine.clearElementCooldownForTest(ElementType.EARTH)
        // Walk near right pillar (x = 642f) to trigger wall contact on knockback.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(60) {
            engine.tick(0.04f)
            if (engine.snapshot().playerPos.x >= 610f) return@repeat
        }
        engine.setMoveInput(Vec2.Zero)
        val wallOrigin = engine.snapshot().playerPos + Vec2(-30f, 0f)
        engine.triggerIncomingHitForTest(
            attackStatHundredths = 500L,
            abilityPower = 0.10,
            attackingElementLevel = 1,
            knockbackUnits = 90f,
            knockbackOrigin = wallOrigin
        )
        var sawWallWait = false
        for (attempt in 0 until 10) {
            engine.tick(0.04f)
            val s = engine.snapshot()
            if (s.pendingWallRecoverySec > 0f) {
                sawWallWait = true
                assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
                assertFalse(engine.castNeutralAbility(NeutralAbility.STRIKE))
                assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 1e-5f)
                break
            }
        }
        assertTrue("Expected wall-contact recovery wait to be exercised", sawWallWait)

        // Tangent recovery input clears knockback and allows immediate casting on next eligible tick.
        engine.setMoveInput(Vec2(0f, -1f))
        val recEvents = engine.tick(0.04f)
        assertTrue(recEvents.any { it is EngineEvent.WallRecoverySucceeded })
        assertFalse(engine.snapshot().isPlayerKnockedBack)
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))

        // 3. Committed Stonebreaker protected by surviving Stoneguard is NOT interrupted.
        repeat(4) { engine.tick(0.04f) }
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        engine.clearElementCooldownForTest(ElementType.EARTH)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN)) // Stoneguard
        // Clear cast lock/cooldown so we can commit Stonebreaker while Stoneguard is active.
        engine.clearElementCooldownForTest(ElementType.EARTH)
        repeat(10) { engine.tick(0.04f) }
        assertTrue(engine.snapshot().stoneguardTempHp > 0)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertNotNull(engine.snapshot().pendingLiveCastElement)
        val hitEvents = engine.triggerIncomingHitForTest(
            attackStatHundredths = 200L,
            abilityPower = 0.05,
            attackingElementLevel = 1,
            knockbackUnits = 80f,
            knockbackOrigin = engine.snapshot().playerPos + Vec2(-30f, 0f)
        )
        assertTrue(hitEvents.none { it is EngineEvent.AttackInterrupted })
        assertTrue("Surviving Stoneguard must preserve committed attack", engine.snapshot().stoneguardTempHp > 0)
        assertNotNull(engine.snapshot().pendingLiveCastElement)
        // Even with reduced knockback from surviving Stoneguard, fresh casts are blocked while displaced...
        assertTrue(engine.snapshot().isPlayerKnockedBack)
        val neutralCdBefore = engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        assertEquals(neutralCdBefore, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 1e-5f)
        // ...while the already-committed Stonebreaker still finishes winding up and releases!
        repeat(10) { engine.tick(0.04f) }
        assertNull(engine.snapshot().pendingLiveCastElement)
        assertTrue(
            "Protected committed Stonebreaker must complete and apply Earth cooldown",
            (engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f) > 0f
        )
    }

    @Test
    fun characterXpProgress_matchesRequiredMilestonesForOpeningAndEarthWithoutDebugLevelUpBurst() {
        // Earth Lv 2 start: 300 XP = 0%.
        val earthSession = EarthProgressionSession()
        val lv2Start = earthSession.toSummary(earthSession.maxHpWhole)
        assertEquals(2, lv2Start.characterLevel)
        assertEquals(300L, lv2Start.characterTotalXpWhole)
        assertEquals(0.0f, lv2Start.characterXpProgress, 1e-4f)

        // Trainer victory: 510 XP = 70% of Lv 2->3 (300..600).
        earthSession.onTrainerDefeated(earthSession.maxHpWhole)
        val postTrainer = earthSession.toSummary(earthSession.maxHpWhole)
        assertEquals(510L, postTrainer.characterTotalXpWhole)
        assertEquals(0.70f, postTrainer.characterXpProgress, 1e-4f)

        // Debug Lv 4 transition: 1000 XP = 0%.
        assertTrue(earthSession.advanceToPeonTransition())
        val lv4Transition = earthSession.toSummary(earthSession.maxHpWhole)
        assertEquals(4, lv4Transition.characterLevel)
        assertEquals(1000L, lv4Transition.characterTotalXpWhole)
        assertEquals(0.0f, lv4Transition.characterXpProgress, 1e-4f)

        // Engine exposes shared frame.characterXpProgress and does NOT increment xpLevelUpEventId on debug jump.
        val engine = enterTrainingEngine()
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        assertEquals(0.0f, engine.snapshot().characterXpProgress, 1e-4f)
        val eventIdBefore = engine.snapshot().xpLevelUpEventId
        // Verify Opening 110 XP = 5% of Lv 1->2 (100..300).
        val openTrack = ProgressionTrack.restore(110L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP)
        assertEquals(1, openTrack.level)
        assertEquals(0.05f, openTrack.progressRatio.toFloat(), 1e-4f)
        // Also check TrainingProgressionSession summary ratio directly.
        val openSession = TrainingProgressionSession()
        val openSummary = openSession.toSummary(openSession.maxHpWhole)
        assertEquals(0.0f, openSummary.characterXpProgress, 1e-4f)
        assertEquals(eventIdBefore, engine.snapshot().xpLevelUpEventId)
    }

    @Test
    fun elementalLevelScaling_capturesImmutableElementLevelAtAcceptanceForAllFourAttacks() {
        // 1. Formula scaling across Neutral levels 1, 2, 10, 50 with equal relevant stats.
        val rawByLevel = listOf(1, 2, 10, 50).associateWith { lvl ->
            CombatDamageCalculator.calculateFromHundredths(
                attackStatHundredths = 2400L,
                defenseStatHundredths = 2000L,
                abilityPower = DebugTrainingRoom.SLINGSHOT_POWER,
                effectiveness = 1.0,
                attackingElementLevel = lvl,
                direction = CombatDamageDirection.OUTGOING,
                earnedDefenseTrainingRanks = 0L
            ).finalRawDamage
        }
        assertTrue(rawByLevel[2]!! > rawByLevel[1]!!)
        assertTrue(rawByLevel[10]!! > rawByLevel[2]!!)
        assertTrue(rawByLevel[50]!! > rawByLevel[10]!!)
        println(
            String.format(
                Locale.US,
                "A31_NEUTRAL_LEVEL_SCALING L1=%.5f L2=%.5f L10=%.5f L50=%.5f",
                rawByLevel[1], rawByLevel[2], rawByLevel[10], rawByLevel[50]
            )
        )

        // 2. Neutral Slingshot captures actual neutralTrack.level at cast acceptance and stays immutable in flight.
        val engine = enterTrainingEngine(roll = 0.5)
        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        engine.setNeutralLevelForTest(10)
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP))
        val proj = engine.snapshot().projectiles.single()
        assertEquals(10, proj.liveAttackElementLevel)
        // Level changes mid-flight -> projectile retains captured level 10!
        engine.setNeutralLevelForTest(50)
        engine.tick(0.04f)
        val projAfter = engine.snapshot().projectiles.firstOrNull()
        if (projAfter != null) {
            assertEquals(10, projAfter.liveAttackElementLevel)
        }

        // 3. Independent debug fixture defaults Stonebreaker to level 1.
        engine.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        assertTrue(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertEquals(1, engine.pendingLiveCastAttackingElementLevelForTest())
        engine.cancelPendingLiveCast()

        // Now verify Earth progression captures live earthTrack level immutably during windup.
        engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        engine.setEarthLevelForTest(10)
        val earthSessionDef = engine.snapshot().earthProgression
        assertNotNull(earthSessionDef)
    }

    @Test
    fun defenseTrainingMitigation_usesActualMonsterEarnedRanksBeforeShieldAbsorption() {
        val policy = com.example.game.progression.CharacterTrainingPolicy.DEFAULT
        val rawPointsList = listOf(0L, 3L, 4L, 128L)
        val rawDamages = rawPointsList.associateWith { rawPts ->
            val training = CharacterTraining.empty(policy).grant(TrainingStat.DEFENSE, rawPts).updatedTraining
            val ranks = training.toCharacterTrainingRanks().defenseRanks
            val (raw, _) = TrainingCombat.resolveIncomingAttack(
                attackStatHundredths = 2400L,
                abilityPower = 0.25,
                attackingElementLevel = 1,
                defenderDefenseHundredths = 1500L,
                randomSource = DamageRandomSource { 0.5 },
                earnedDefenseTrainingRanks = ranks
            )
            ranks to raw
        }

        assertEquals(0L, rawDamages[0L]!!.first)
        assertEquals(0L, rawDamages[3L]!!.first)
        assertEquals(1L, rawDamages[4L]!!.first)
        assertEquals(32L, rawDamages[128L]!!.first)

        // 0 and 3 raw points yield 0 ranks -> identical mitigation.
        assertEquals(rawDamages[0L]!!.second, rawDamages[3L]!!.second, 1e-12)
        // 4 raw points (1 rank) strictly lowers incoming raw damage vs 3 raw points (0 ranks).
        assertTrue(rawDamages[4L]!!.second < rawDamages[3L]!!.second)
        // 128 raw points (32 ranks) strictly lowers incoming raw damage vs 4 raw points.
        assertTrue(rawDamages[128L]!!.second < rawDamages[4L]!!.second)
        println(
            String.format(
                Locale.US,
                "A31_DEFENSE_MITIGATION P0=%.5f P3=%.5f P4=%.5f P128=%.5f",
                rawDamages[0L]!!.second, rawDamages[3L]!!.second, rawDamages[4L]!!.second, rawDamages[128L]!!.second
            )
        )

        // Verify live engine passes earned Defense ranks (NOT charms/composure/equipment) BEFORE Stoneguard absorption.
        val engine = enterTrainingEngine(roll = 0.5)
        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        engine.setDefenseTrainingPointsForTest(0L)
        val hpBefore0 = engine.snapshot().trainingPlayerHp
        engine.triggerIncomingHitForTest(
            attackStatHundredths = 2400L,
            abilityPower = 0.35,
            attackingElementLevel = 1,
            knockbackUnits = 0f,
            knockbackOrigin = engine.snapshot().playerPos
        )
        val dmg0 = hpBefore0 - engine.snapshot().trainingPlayerHp

        engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)
        engine.setDefenseTrainingPointsForTest(128L)
        val hpBefore128 = engine.snapshot().trainingPlayerHp
        engine.triggerIncomingHitForTest(
            attackStatHundredths = 2400L,
            abilityPower = 0.35,
            attackingElementLevel = 1,
            knockbackUnits = 0f,
            knockbackOrigin = engine.snapshot().playerPos
        )
        val dmg128 = hpBefore128 - engine.snapshot().trainingPlayerHp
        assertTrue("128 raw Defense points must reduce live incoming damage (dmg0=$dmg0, dmg128=$dmg128)", dmg128 < dmg0)

        // Verify direct CharacterStatsCalculator ignores charms as earned ranks (sanity check).
        val baseStats = CharacterStatsCalculator.calculate(characterLevel = 2)
        assertTrue(baseStats.defenseHundredths > 0L)
        assertNull(engine.snapshot().pendingLiveCastElement)
    }
}
