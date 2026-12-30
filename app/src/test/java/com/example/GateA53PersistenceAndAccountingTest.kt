package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureDecodeResult
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.data.CampaignEntity
import com.example.data.RoomAdventureRepository
import com.example.data.SavedCharmRecord
import com.example.data.SavedLevelUpSnapshot
import com.example.data.VeiledCompassDatabase
import com.example.game.ElementType
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.DefeatEncounterKind
import com.example.game.adventure.DefeatRecoveryCalculator
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.adventure.SaveIndicatorState
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentSlot
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import com.example.ui.DebugAdventureProofHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA53PersistenceAndAccountingTest {

    private lateinit var appContext: Application
    private lateinit var sessionScope: CoroutineScope
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        sessionScope.cancel()
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
            File("${file.path}-journal").delete()
        }
        tempDbFiles.clear()
    }

    private fun newDbFile(label: String): File {
        val file = File(appContext.cacheDir, "vc_a53_${label}_${UUID.randomUUID()}.db")
        tempDbFiles += file
        return file
    }

    @Test
    fun proofDatabaseIdentity_isIsolatedFromProductionAndLegacyCampaign() = runBlocking {
        assertNotEquals(
            VeiledCompassDatabase.DATABASE_NAME,
            DebugAdventureProofHolder.DEBUG_PROOF_DATABASE_NAME
        )

        val legacyFile = newDbFile("legacy")
        val proofFile = newDbFile("proof")

        val legacyDb = Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, legacyFile.absolutePath)
            .addMigrations(VeiledCompassDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        legacyDb.campaignDao().upsertCampaign(
            CampaignEntity(id = "primary", heroName = "LegacyHero", aetherShards = 777L)
        )

        val proofHolder = DebugAdventureProofHolder.openOwnedForTest(appContext, proofFile.absolutePath)
        try {
            val controller = AdventureSessionController(proofHolder.repository, sessionScope, isDebugIsolatedProof = true)
            controller.loadOrRefresh()
            val created = controller.beginNewAdventureFlow(defaultHeroName = "ProofHero")
            assertTrue(created is AdventureSessionEventResult.Saved)

            // Legacy campaign table remains untouched and proof DB has zero legacy rows.
            assertEquals("LegacyHero", legacyDb.campaignDao().getCampaign("primary")?.heroName)
            assertEquals(777L, legacyDb.campaignDao().getCampaign("primary")?.aetherShards)
            assertNull(legacyDb.adventureDao().getAdventure("primary_adventure"))
        } finally {
            proofHolder.closeIfOwned()
            legacyDb.close()
        }
    }

    @Test
    fun fileBackedProof_survivesCloseAndReopen_includingLockedEncounterEntry() = runBlocking {
        val proofFile = newDbFile("restart")

        // Process 1: create adventure, gain charm/HP damage/progress, enter locked encounter, close DB.
        val holder1 = DebugAdventureProofHolder.openOwnedForTest(appContext, proofFile.absolutePath)
        val c1 = AdventureSessionController(holder1.repository, sessionScope, isDebugIsolatedProof = true)
        c1.loadOrRefresh()
        assertTrue(c1.beginNewAdventureFlow(defaultHeroName = "Lyra") is AdventureSessionEventResult.Saved)
        c1.enterRoom(
            dungeonId = "DUNG_SHATTERED_QUARRY",
            sectionId = "SEC_BOSS",
            roomId = "ROOM_QUARRY_WEST",
            entranceId = "ENT_GATE_LOCKED",
            visitId = "VISIT_LOCK_01",
            checkpointId = "CHK_QUARRY_GATE",
            isLockedEncounter = true
        )
        c1.recordMajorReward("REWARD_EARTH_CHARM") { perm ->
            perm.copy(
                actualHp = 9L,
                characterXpUnits = ExperienceCurve.thresholdUnits(3) + 2_500L,
                collectedCharms = listOf(SavedCharmRecord("CHARM_EARTH_HEART")),
                progressionIds = setOf("FLAG_GATE_OPEN"),
                carriedAes = 12L,
                storedAes = 20L
            )
        }
        c1.recordCompletedEncounter(
            eventKey = "ENC_ANTECHAMBER",
            defeatedPlacementIds = setOf("PLACE_GUARD_A")
        )
        // Re-enter a locked encounter and mutate mid-combat HP; entry snapshot must survive restart.
        c1.enterRoom(
            dungeonId = "DUNG_SHATTERED_QUARRY",
            sectionId = "SEC_INNER",
            roomId = "ROOM_QUARRY_WEST",
            entranceId = "ENT_INNER_ARCH",
            visitId = "VISIT_LOCK_02",
            checkpointId = "CHK_INNER_ENTRY",
            isLockedEncounter = true
        )
        holder1.closeIfOwned()

        // Process 2: fresh Room DB handle on the same file.
        val holder2 = DebugAdventureProofHolder.openOwnedForTest(appContext, proofFile.absolutePath)
        try {
            val c2 = AdventureSessionController(holder2.repository, sessionScope, isDebugIsolatedProof = true)
            val loaded = c2.loadOrRefresh()
            assertTrue(loaded is AdventureLoadState.Loaded)
            assertTrue(c2.uiState.value.hasExistingAdventure)
            assertFalse(c2.uiState.value.isInAdventure)

            val plan = c2.continueAdventure()
            assertNotNull(plan)
            assertEquals(9L, plan!!.restoredActualHp)
            assertEquals(ExperienceCurve.thresholdUnits(3) + 2_500L, plan.permanentState.characterXpUnits)
            assertEquals(listOf(SavedCharmRecord("CHARM_EARTH_HEART")), plan.permanentState.collectedCharms)
            assertEquals(12L, plan.permanentState.carriedAes)
            assertEquals(20L, plan.permanentState.storedAes)
            assertEquals("ROOM_QUARRY_WEST", plan.resumeState.roomId)
            assertEquals("ENT_INNER_ARCH", plan.resumeState.entranceId)
            assertEquals("VISIT_LOCK_02", plan.resumeState.visitId)
            assertEquals("CHK_INNER_ENTRY", plan.resumeState.checkpointId)
            assertTrue(plan.permanentState.permanentVictoryIds.contains("ENC_ANTECHAMBER"))
        } finally {
            holder2.closeIfOwned()
        }
    }

    @Test
    fun failedOverwrite_preservesPriorAdventure_andStaleRetryCannotResurrectReplacement() = runBlocking {
        val proofFile = newDbFile("stale_retry")
        val failFlag = AtomicBoolean(false)
        val holder = DebugAdventureProofHolder.openOwnedForTest(
            appContext,
            proofFile.absolutePath,
            failWritesFlag = failFlag
        )
        try {
            val controller = AdventureSessionController(holder.repository, sessionScope, isDebugIsolatedProof = true)
            controller.loadOrRefresh()
            val original = (controller.beginNewAdventureFlow(defaultHeroName = "Lyra") as AdventureSessionEventResult.Saved).record

            // Inject failure during Step 2 overwrite -> prior adventure intact, banner shown.
            failFlag.set(true)
            controller.beginNewAdventureFlow()
            assertEquals(OverwriteConfirmationStep.STEP_1_SUMMARY, controller.uiState.value.overwriteStep)
            controller.advanceOverwriteConfirmation()
            val failedReplace = controller.confirmFinalNewAdventureReplacement(heroName = "Aria")
            assertTrue(failedReplace is AdventureSessionEventResult.Failed)
            assertEquals(SaveIndicatorState.FAILED, controller.uiState.value.saveIndicatorState)
            val stillLyra = (holder.repository.loadAdventure() as AdventureLoadState.Loaded).record
            assertEquals("Lyra", stillLyra.permanentState.heroName)
            assertEquals(original.instanceId, stillLyra.instanceId)

            // Retry after clearing fault commits the replacement atomically.
            failFlag.set(false)
            val retriedReplace = controller.retryFailedSave()
            assertTrue(retriedReplace is AdventureSessionEventResult.Saved)
            val replaced = (retriedReplace as AdventureSessionEventResult.Saved).record
            assertEquals("Aria", replaced.permanentState.heroName)
            assertNotEquals(original.instanceId, replaced.instanceId)

            // Delayed stale write after replacement is immediately rejected before DAO CAS.
            failFlag.set(true)
            val delayedStale = holder.repository.saveAdventure(
                expectedRevision = original.saveRevision,
                expectedInstanceId = original.instanceId,
                permanentState = original.permanentState.copy(heroName = "GhostLyra"),
                resumeState = original.resumeState
            )
            assertTrue(delayedStale is AdventureWriteResult.RejectedStaleRevision)

            // Also verify a pending write retained BEFORE replacement cannot resurrect old state on retry.
            val staleHolder = DebugAdventureProofHolder.openOwnedForTest(
                appContext,
                proofFile.absolutePath,
                failWritesFlag = AtomicBoolean(true)
            )
            try {
                val retained = staleHolder.repository.saveAdventure(
                    expectedRevision = replaced.saveRevision,
                    expectedInstanceId = replaced.instanceId,
                    permanentState = replaced.permanentState.copy(heroName = "StaleAria"),
                    resumeState = replaced.resumeState
                )
                assertTrue(retained is AdventureWriteResult.FailedRetained)
                assertNotNull(staleHolder.repository.pendingWrite.value)

                // Replace the adventure via the primary holder (bumps revision and generates fresh instanceId).
                failFlag.set(false)
                controller.beginNewAdventureFlow()
                controller.advanceOverwriteConfirmation()
                val third = (controller.confirmFinalNewAdventureReplacement(heroName = "Sora") as AdventureSessionEventResult.Saved).record
                assertNotEquals(replaced.instanceId, third.instanceId)

                // Retry the stale retained write -> rejected, pendingWrite cleared, Sora untouched.
                staleHolder.failWritesFlag.set(false)
                val staleRetry = staleHolder.repository.retryPendingWrite()
                assertTrue(staleRetry is AdventureWriteResult.RejectedStaleRevision)
                assertNull(staleHolder.repository.pendingWrite.value)
                assertEquals("Sora", (holder.repository.loadAdventure() as AdventureLoadState.Loaded).record.permanentState.heroName)
            } finally {
                staleHolder.closeIfOwned()
            }
        } finally {
            holder.closeIfOwned()
        }
    }

    @Test
    fun indirectDamageAccounting_matches100XpExample_andExcludesHealAbsorbOverkill() {
        // Exact spec verification: 100 XP enemy, 20 Earth + 80 unattributed = 100 Char XP & 20 Earth XP before modifiers.
        val mixedLedger = EnemyDamageLedger.empty()
            .record(ElementType.EARTH, hpBefore = 100, hpAfter = 80)
            .recordUnattributed(hpBefore = 80, hpAfter = 0)
        assertEquals(100L, mixedLedger.totalActualDamage)
        assertEquals(20L, mixedLedger.attributedDamage)
        assertEquals(80L, mixedLedger.unattributedDamage)
        assertEquals(0L, mixedLedger.contributionOf(ElementType.NEUTRAL))

        val ordinary = ExperienceRewardCalculator.calculate(
            baseXp = 100L,
            enemyLevel = 1,
            damageLedger = mixedLedger,
            learningRelationshipFor = { LearningRelationship.ORDINARY }
        )
        assertEquals(100_000L, ordinary.characterXpUnits)
        assertEquals(20_000L, ordinary.elementXpUnitsOf(ElementType.EARTH))
        assertEquals(0L, ordinary.elementXpUnitsOf(ElementType.NEUTRAL))

        // Learning modifiers apply after proportional allocation.
        val sameElement = ExperienceRewardCalculator.calculate(
            baseXp = 100L,
            enemyLevel = 1,
            damageLedger = mixedLedger,
            learningRelationshipFor = { LearningRelationship.SAME_ELEMENT }
        )
        assertEquals(40_000L, sameElement.elementXpUnitsOf(ElementType.EARTH))

        val resisted = ExperienceRewardCalculator.calculate(
            baseXp = 100L,
            enemyLevel = 1,
            damageLedger = mixedLedger,
            learningRelationshipFor = { LearningRelationship.RESISTED }
        )
        assertEquals(10_000L, resisted.elementXpUnitsOf(ElementType.EARTH))

        // Pure environmental defeat preserves character XP with zero artificial elemental/Neutral credit.
        val envOnly = EnemyDamageLedger.empty().recordUnattributed(hpBefore = 50, hpAfter = 0)
        val envReward = ExperienceRewardCalculator.calculate(
            baseXp = 100L,
            enemyLevel = 1,
            damageLedger = envOnly,
            learningRelationshipFor = { LearningRelationship.SAME_ELEMENT }
        )
        assertEquals(100_000L, envReward.characterXpUnits)
        assertTrue(envReward.rewardsByElement.isEmpty())

        // Healing, absorbed damage, damage after healing, overkill, and knockback wall attribution.
        val complex = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 85)     // 15 Fire direct
            .record(ElementType.FIRE, hpBefore = 85, hpAfter = 85)      // fully absorbed -> 0
            .record(ElementType.WATER, hpBefore = 85, hpAfter = 100)    // heal -> 0
            .recordUnattributed(hpBefore = 100, hpAfter = 100)          // absorbed env -> 0
            .recordUnattributed(hpBefore = 100, hpAfter = 70)           // 30 env after healing
            .record(ElementType.FIRE, hpBefore = 70, hpAfter = 50)      // 20 Fire knockback wall impact
            .recordUnattributed(hpBefore = 50, hpAfter = -999)          // 50 env (overkill excluded)
        assertEquals(115L, complex.totalActualDamage)
        assertEquals(35L, complex.contributionOf(ElementType.FIRE))
        assertEquals(80L, complex.unattributedDamage)
        assertEquals(0L, complex.contributionOf(ElementType.WATER))
        assertEquals(0L, complex.contributionOf(ElementType.NEUTRAL))
    }

    @Test
    fun defeatPenaltyBoundaries_exemptions_andRetention() {
        assertEquals(5L, AdventurePermanentState.STARTING_CARRIED_AES)

        // Exact integer floor(carriedAes * 0.30) boundary checks
        val expected = mapOf(
            0L to 0L,
            1L to 0L,
            3L to 0L,
            4L to 1L,
            5L to 1L,
            6L to 1L,
            7L to 2L,
            9L to 2L,
            10L to 3L,
            33L to 9L,
            34L to 10L,
            100L to 30L
        )
        expected.forEach { (carried, penalty) ->
            assertEquals(
                "Penalty mismatch for carriedAes=$carried",
                penalty,
                DefeatRecoveryCalculator.calculatePenalty(carried, DefeatEncounterKind.STANDARD)
            )
        }
        // Overflow safety on Long.MAX_VALUE
        assertEquals(
            (Long.MAX_VALUE / 10L) * 3L + ((Long.MAX_VALUE % 10L) * 3L) / 10L,
            DefeatRecoveryCalculator.calculatePenalty(Long.MAX_VALUE, DefeatEncounterKind.STANDARD)
        )

        // Exemptions incur zero penalty
        assertEquals(0L, DefeatRecoveryCalculator.calculatePenalty(100L, DefeatEncounterKind.OPENING_EXEMPT))
        assertEquals(0L, DefeatRecoveryCalculator.calculatePenalty(100L, DefeatEncounterKind.OPTIONAL_SECRET_BOSS_EXEMPT))

        // Retain progression, equipment, charms, permanent rewards, stored Aes; clear only current-section ordinary placements.
        val basePerm = AdventurePermanentState.fresh("Lyra").copy(
            actualHp = 1L,
            characterXpUnits = ExperienceCurve.thresholdUnits(4),
            equipmentLoadout = EquipmentLoadout(
                ownedIds = setOf("IRON_MACE"),
                equippedBySlot = mapOf(EquipmentSlot.WEAPON to "IRON_MACE")
            ),
            collectedCharms = listOf(SavedCharmRecord("CHARM_EARTH_HEART")),
            permanentVictoryIds = setOf("BOSS_PERM_01"),
            progressionIds = setOf("ITEM_CONSUMED_KEY"),
            carriedAes = 10L,
            storedAes = 50L
        )
        val baseResume = AdventureResumeState(
            dungeonId = "DUNG_QUARRY",
            sectionId = "SEC_B",
            roomId = "ROOM_FIGHT",
            entranceId = "ENT_EAST",
            visitId = "VISIT_FIGHT",
            defeatedEnemyPlacementIds = setOf("ORD_SEC_B_1", "BOSS_PERM_01", "ORD_SEC_A_OTHER"),
            checkpointId = "CHK_SEC_B"
        )
        val retryTarget = AdventureResumeState(
            dungeonId = "DUNG_QUARRY",
            sectionId = "SEC_B",
            roomId = "ROOM_RETRY_CHECKPOINT",
            entranceId = "ENT_CHK",
            visitId = "VISIT_RETRY",
            checkpointId = "CHK_SEC_B"
        )
        val (afterPerm, outcome) = DefeatRecoveryCalculator.applyDefeat(
            eventKey = "DEF_01",
            permanentState = basePerm,
            resumeState = baseResume,
            encounterKind = DefeatEncounterKind.STANDARD,
            retryCheckpointResume = retryTarget,
            currentSectionOrdinaryPlacementIds = setOf("ORD_SEC_B_1")
        )
        assertEquals(3L, outcome.carriedAesLost)
        assertEquals(7L, afterPerm.carriedAes)
        assertEquals(50L, afterPerm.storedAes)
        assertTrue(afterPerm.naniDefeatSupplyEligible)
        assertEquals(
            DefeatRecoveryCalculator.resolveCurrentMaxHpWhole(basePerm),
            afterPerm.actualHp
        )
        assertEquals(26L, afterPerm.actualHp)
        assertEquals(basePerm.equipmentLoadout, afterPerm.equipmentLoadout)
        assertEquals(basePerm.collectedCharms, afterPerm.collectedCharms)
        assertEquals(basePerm.characterXpUnits, afterPerm.characterXpUnits)
        assertEquals(basePerm.progressionIds, afterPerm.progressionIds)
        assertEquals("ROOM_RETRY_CHECKPOINT", outcome.retryResumeState.roomId)
        assertEquals(
            setOf("BOSS_PERM_01", "ORD_SEC_A_OTHER"),
            outcome.retryResumeState.defeatedEnemyPlacementIds
        )
        assertFalse("ORD_SEC_B_1" in outcome.retryResumeState.defeatedEnemyPlacementIds)

        // Exempt defeat preserves carriedAes and does not stack Nani eligibility.
        val (exemptPerm, exemptOutcome) = DefeatRecoveryCalculator.applyDefeat(
            eventKey = "DEF_SECRET",
            permanentState = basePerm,
            resumeState = baseResume,
            encounterKind = DefeatEncounterKind.OPTIONAL_SECRET_BOSS_EXEMPT
        )
        assertEquals(0L, exemptOutcome.carriedAesLost)
        assertEquals(10L, exemptPerm.carriedAes)
        assertFalse(exemptPerm.naniDefeatSupplyEligible)
    }

    @Test
    fun atomicDefeat_deduplicatesAndSurvivesRestartWithoutRepeatingPenalty() = runBlocking {
        val proofFile = newDbFile("defeat_restart")
        val h1 = DebugAdventureProofHolder.openOwnedForTest(appContext, proofFile.absolutePath)
        val c1 = AdventureSessionController(h1.repository, sessionScope, isDebugIsolatedProof = true)
        c1.loadOrRefresh()
        c1.beginNewAdventureFlow(defaultHeroName = "Lyra")
        c1.mutateWorkingPermanentState { it.copy(carriedAes = 10L, storedAes = 25L, actualHp = 1L) }
        c1.enterRoom(
            dungeonId = "DUNG_QUARRY",
            sectionId = "SEC_1",
            roomId = "ROOM_ARENA",
            entranceId = "ENT_NORTH",
            visitId = "VISIT_ARENA",
            checkpointId = "CHK_SAFE_ENTRY",
            isLockedEncounter = true
        )
        c1.updateSafetyContext(AdventureSafetyContext(isDefeatPending = true))
        val retryResume = AdventureResumeState(
            dungeonId = "DUNG_QUARRY",
            sectionId = "SEC_1",
            roomId = "ROOM_SAFE_ENTRY",
            entranceId = "ENT_SOUTH",
            visitId = "VISIT_RETRY",
            checkpointId = "CHK_SAFE_ENTRY"
        )

        val firstDefeat = c1.resolveDefeat(
            eventKey = "DEFEAT_ARENA_01",
            retryCheckpointResume = retryResume
        )
        assertTrue(firstDefeat is AdventureSessionEventResult.Saved)
        val savedAfterDefeat = (firstDefeat as AdventureSessionEventResult.Saved).record
        assertEquals(7L, savedAfterDefeat.permanentState.carriedAes)
        assertEquals(25L, savedAfterDefeat.permanentState.storedAes)
        assertTrue(savedAfterDefeat.permanentState.naniDefeatSupplyEligible)
        assertEquals(
            savedAfterDefeat.permanentState.levelUpSnapshot.toDomain().maxHpWhole,
            savedAfterDefeat.permanentState.actualHp
        )
        assertEquals("ROOM_SAFE_ENTRY", savedAfterDefeat.resumeState.roomId)

        // Duplicate call in same session is ignored without charging penalty again.
        val dupSameSession = c1.resolveDefeat(eventKey = "DEFEAT_ARENA_01", retryCheckpointResume = retryResume)
        assertTrue(dupSameSession is AdventureSessionEventResult.DuplicateIgnored)
        h1.closeIfOwned()

        // Restart process: continues at Retry Checkpoint with full HP and 7 Aes; replay still ignored.
        val h2 = DebugAdventureProofHolder.openOwnedForTest(appContext, proofFile.absolutePath)
        try {
            val c2 = AdventureSessionController(h2.repository, sessionScope, isDebugIsolatedProof = true)
            c2.loadOrRefresh()
            val plan = c2.continueAdventure()!!
            assertEquals("ROOM_SAFE_ENTRY", plan.resumeState.roomId)
            assertEquals(7L, plan.permanentState.carriedAes)
            assertEquals(25L, plan.permanentState.storedAes)
            assertTrue(plan.permanentState.naniDefeatSupplyEligible)
            assertEquals(plan.permanentState.levelUpSnapshot.toDomain().maxHpWhole, plan.restoredActualHp)

            val dupAfterRestart = c2.resolveDefeat(eventKey = "DEFEAT_ARENA_01", retryCheckpointResume = retryResume)
            assertTrue(dupAfterRestart is AdventureSessionEventResult.DuplicateIgnored)
            assertEquals(7L, (h2.repository.loadAdventure() as AdventureLoadState.Loaded).record.permanentState.carriedAes)
        } finally {
            h2.closeIfOwned()
        }
    }

    @Test
    fun a51PayloadWithoutAesOrDefeatFields_decodesBackwardCompatibly() {
        val base = AdventurePermanentState.fresh("LegacyV1")
        val fullJson = AdventureJsonCodec.encodePermanent(base, instanceId = "inst-a51")
        // Strip the 4 new A5.3 fields to simulate an exact A5.1 persisted JSON payload.
        val a51Json = fullJson
            .replace(Regex(",\"carriedAes\":\\d+"), "")
            .replace(Regex(",\"storedAes\":\\d+"), "")
            .replace(Regex(",\"naniDefeatSupplyEligible\":(true|false)"), "")
            .replace(Regex(",\"resolvedDefeatEventIds\":\\[[^\\]]*\\]"), "")

        val decoded = AdventureJsonCodec.decodePermanent(a51Json, rowFormatVersion = 1)
        assertTrue(decoded is AdventureDecodeResult.Success)
        val state = (decoded as AdventureDecodeResult.Success).value.state
        assertEquals("LegacyV1", state.heroName)
        assertEquals(AdventurePermanentState.STARTING_CARRIED_AES, state.carriedAes)
        assertEquals(0L, state.storedAes)
        assertFalse(state.naniDefeatSupplyEligible)
        assertTrue(state.resolvedDefeatEventIds.isEmpty())
    }
}
