package com.example

import com.example.data.AdventureDao
import com.example.data.AdventureDecodeResult
import com.example.data.AdventureEntity
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.AdventureTransactionRunner
import com.example.data.CampaignSave
import com.example.data.RoomAdventureRepository
import com.example.data.SavedCharmRecord
import com.example.data.SavedTrainingCounters
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.DefeatEncounterKind
import com.example.game.adventure.DefeatRecoveryCalculator
import com.example.game.adventure.SaveIndicatorState
import com.example.game.combat.DamageRandomSource
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.ExperienceCurve
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class GateA6CorrectnessTest {

    private fun newRepo(
        dao: InMemoryAdventureDao = InMemoryAdventureDao()
    ): RoomAdventureRepository = RoomAdventureRepository(
        dao = dao,
        transactionRunner = AdventureTransactionRunner { block -> block() },
        ioDispatcher = Dispatchers.Unconfined
    )

    private fun enterTrainingOpeningSequence(seedRoll: Double = 0.5): GameEngine {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name, aetherShards = 55),
            initialDebugTrainingRoomEnabled = true,
            neutralDamageRandomSource = DamageRandomSource { seedRoll }
        )
        engine.setMoveInput(Vec2(0f, -1f))
        var guard = 0
        while (guard < 120) {
            guard++
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                check(engine.selectTrainingEncounter(TrainingEncounter.OPENING_SEQUENCE)) {
                    "Failed to select OPENING_SEQUENCE"
                }
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
    }

    @Test
    fun internalEncounterLock_overridesExternalFalseSafetyContext() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(newRepo(), scope)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
            controller.enterRoom(
                roomId = "ROOM_HOMETOWN",
                visitId = "VISIT_HOME_1",
                markHometownArrived = true,
                isRoomHometown = true
            )
            controller.enterRoom(
                roomId = "ROOM_BOSS",
                visitId = "VISIT_BOSS_1",
                isLockedEncounter = true,
                isRoomHometown = false
            )

            // Caller mistakenly reports isEncounterLocked = false while internal lock is active.
            controller.updateSafetyContext(AdventureSafetyContext(isEncounterLocked = false))

            assertFalse(controller.uiState.value.canManualSave.allowed)
            assertFalse(controller.uiState.value.canReturnHome.allowed)
            assertTrue(controller.saveManually() is AdventureSessionEventResult.RejectedEligibility)

            // Completing the encounter clears the internal lock and restores eligibility.
            assertTrue(controller.recordCompletedEncounter("ENC_BOSS_1") is AdventureSessionEventResult.Saved)
            assertTrue(controller.uiState.value.canManualSave.allowed)
            assertTrue(controller.uiState.value.canReturnHome.allowed)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun lockedEncounter_preservesEntryHpAndSnapshotAcrossSuspensionAndColdRestore() = runBlocking {
        val dao = InMemoryAdventureDao()
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val c1 = AdventureSessionController(newRepo(dao), scope1)
            c1.loadOrRefresh()
            c1.beginNewAdventureFlow(defaultHeroName = "Lyra")
            val entryHp = c1.uiState.value.workingPermanentState!!.actualHp
            assertEquals(10L, entryHp)
            c1.enterRoom(
                dungeonId = "DUNG_QUARRY",
                sectionId = "SEC_1",
                roomId = "ROOM_LOCK",
                entranceId = "ENT_SOUTH",
                visitId = "VISIT_LOCK_1",
                checkpointId = "CHK_ENTRY",
                isLockedEncounter = true
            )
            val entrySnapshot = c1.uiState.value.activeEncounterEntrySnapshot
            assertNotNull(entrySnapshot)
            assertEquals(entryHp, c1.uiState.value.activeEncounterEntryActualHp)

            // Mid-encounter damage and suspension must not corrupt persisted entry HP or resume snapshot.
            c1.mutateWorkingPermanentState { it.copy(actualHp = 3L) }
            c1.onAppSuspended()
            c1.recordMajorReward("REWARD_MID_LOCK") { perm ->
                perm.copy(collectedCharms = listOf(SavedCharmRecord("CHARM_LOCK_01")))
            }

            val persisted = (newRepo(dao).loadAdventure() as AdventureLoadState.Loaded).record
            assertEquals(entryHp, persisted.permanentState.actualHp)
            assertEquals(entrySnapshot, persisted.resumeState)
            assertEquals(listOf(SavedCharmRecord("CHARM_LOCK_01")), persisted.permanentState.collectedCharms)

            // Cold restore restarts at encounter entry with entry HP (and explicit override support).
            val c2 = AdventureSessionController(newRepo(dao), scope2)
            c2.loadOrRefresh()
            val plan = c2.continueAdventure(
                unfinishedLockedEncounterEntry = entrySnapshot,
                unfinishedLockedEncounterEntryHp = entryHp
            )!!
            assertTrue(plan.restartedFromEncounterEntry)
            assertEquals(entryHp, plan.restoredActualHp)
            assertEquals(entrySnapshot, plan.resumeState)
            assertFalse(c2.uiState.value.canManualSave.allowed)
        } finally {
            scope1.cancel()
            scope2.cancel()
        }
    }

    @Test
    fun hometownArrivalFlag_persistsInProgressionIdsAcrossRestart() = runBlocking {
        val dao = InMemoryAdventureDao()
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val c1 = AdventureSessionController(newRepo(dao), scope1)
            c1.loadOrRefresh()
            c1.beginNewAdventureFlow(defaultHeroName = "Lyra")
            assertFalse(c1.uiState.value.canReturnHome.allowed)

            c1.enterRoom(
                roomId = "ROOM_HOMETOWN",
                visitId = "VISIT_HOME_1",
                markHometownArrived = true,
                isRoomHometown = true
            )
            // Already in hometown -> unavailable.
            assertFalse(c1.uiState.value.canReturnHome.allowed)
            c1.enterRoom(
                roomId = "ROOM_FIELD",
                visitId = "VISIT_FIELD_1",
                isRoomHometown = false
            )
            assertTrue(c1.uiState.value.canReturnHome.allowed)

            // Restart into a brand-new controller sharing only the persisted DAO.
            val c2 = AdventureSessionController(newRepo(dao), scope2)
            c2.loadOrRefresh()
            val record = (newRepo(dao).loadAdventure() as AdventureLoadState.Loaded).record
            assertTrue(
                AdventureSessionController.PROGRESSION_FLAG_HOMETOWN_ARRIVED in
                    record.permanentState.progressionIds
            )
            c2.continueAdventure(isRoomHometown = false)
            assertTrue(c2.uiState.value.canReturnHome.allowed)
        } finally {
            scope1.cancel()
            scope2.cancel()
        }
    }

    @Test
    fun failedRewardAndEncounterSaves_doNotMutateBeforeCommitOrDoubleApply() = runBlocking {
        val failNext = AtomicBoolean(false)
        val dao = InMemoryAdventureDao(failNextWrite = failNext)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(newRepo(dao), scope)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
            controller.enterRoom(
                roomId = "ROOM_LOCK",
                visitId = "VISIT_LOCK_1",
                isLockedEncounter = true
            )
            val startingXp = controller.uiState.value.workingPermanentState!!.characterXpUnits

            // Fail major reward write: working state must stay unmutated.
            failNext.set(true)
            val failedReward = controller.recordMajorReward("REWARD_ONCE") { perm ->
                perm.copy(
                    characterXpUnits = perm.characterXpUnits + 1000L,
                    collectedCharms = perm.collectedCharms + SavedCharmRecord("CHARM_ONCE")
                )
            }
            assertTrue(failedReward is AdventureSessionEventResult.Failed)
            assertEquals(startingXp, controller.uiState.value.workingPermanentState!!.characterXpUnits)
            assertTrue(controller.uiState.value.workingPermanentState!!.collectedCharms.isEmpty())

            // Retry same call after failure succeeds and applies reward strictly ONCE.
            failNext.set(false)
            val savedReward = controller.recordMajorReward("REWARD_ONCE") { perm ->
                perm.copy(
                    characterXpUnits = perm.characterXpUnits + 1000L,
                    collectedCharms = perm.collectedCharms + SavedCharmRecord("CHARM_ONCE")
                )
            }
            assertTrue(savedReward is AdventureSessionEventResult.Saved)
            assertEquals(startingXp + 1000L, controller.uiState.value.workingPermanentState!!.characterXpUnits)
            assertEquals(1, controller.uiState.value.workingPermanentState!!.collectedCharms.size)
            assertTrue(
                controller.recordMajorReward("REWARD_ONCE") { perm ->
                    perm.copy(characterXpUnits = perm.characterXpUnits + 9999L)
                } is AdventureSessionEventResult.DuplicateIgnored
            )

            // Fail encounter completion write: lock must stay active until commit succeeds.
            failNext.set(true)
            val failedEnc = controller.recordCompletedEncounter(
                eventKey = "ENC_ONCE",
                defeatedPlacementIds = setOf("PLACE_1"),
                permanentTransform = { it.copy(carriedAes = it.carriedAes + 10L) }
            )
            assertTrue(failedEnc is AdventureSessionEventResult.Failed)
            assertFalse(controller.uiState.value.canManualSave.allowed)
            assertNotNull(controller.uiState.value.activeEncounterEntrySnapshot)
            assertEquals(5L, controller.uiState.value.workingPermanentState!!.carriedAes)

            // Retry retained pending write succeeds, clears lock, and awards +10 Aes strictly ONCE.
            failNext.set(false)
            val retriedEnc = controller.retryFailedSave()
            assertTrue(retriedEnc is AdventureSessionEventResult.Saved)
            assertTrue(controller.uiState.value.canManualSave.allowed)
            assertNull(controller.uiState.value.activeEncounterEntrySnapshot)
            assertEquals(15L, controller.uiState.value.workingPermanentState!!.carriedAes)
            assertTrue("ENC_ONCE" in controller.uiState.value.workingPermanentState!!.permanentVictoryIds)
            assertTrue(
                controller.recordCompletedEncounter("ENC_ONCE") is AdventureSessionEventResult.DuplicateIgnored
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedDefeatRetry_runsFullPostCommitCleanup() = runBlocking {
        val failNext = AtomicBoolean(false)
        val dao = InMemoryAdventureDao(failNextWrite = failNext)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(newRepo(dao), scope)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
            controller.mutateWorkingPermanentState {
                it.copy(
                    carriedAes = 10L,
                    actualHp = 1L,
                    characterXpUnits = ExperienceCurve.thresholdUnits(4)
                )
            }
            controller.enterRoom(
                dungeonId = "DUNG_Q",
                sectionId = "SEC_1",
                roomId = "ROOM_ARENA",
                visitId = "VISIT_ARENA",
                checkpointId = "CHK_SAFE",
                isLockedEncounter = true
            )
            controller.updateSafetyContext(AdventureSafetyContext(isDefeatPending = true, isDefeated = true))
            val retryTarget = AdventureResumeState(
                dungeonId = "DUNG_Q",
                sectionId = "SEC_1",
                roomId = "ROOM_RETRY_SAFE",
                entranceId = "ENT_CHK",
                visitId = "VISIT_RETRY",
                checkpointId = "CHK_SAFE"
            )

            failNext.set(true)
            val failed = controller.resolveDefeat(
                eventKey = "DEF_RETRY_01",
                retryCheckpointResume = retryTarget
            )
            assertTrue(failed is AdventureSessionEventResult.Failed)
            assertFalse(controller.uiState.value.canManualSave.allowed)

            failNext.set(false)
            val retried = controller.retryFailedSave()
            assertTrue(retried is AdventureSessionEventResult.Saved)

            val state = controller.uiState.value
            assertTrue(state.canManualSave.allowed)
            assertNull(state.activeEncounterEntrySnapshot)
            assertNull(state.activeEncounterEntryActualHp)
            assertEquals("ROOM_RETRY_SAFE", state.workingResumeState?.roomId)
            assertEquals(7L, state.workingPermanentState?.carriedAes)
            assertEquals(26L, state.workingPermanentState?.actualHp)
            assertTrue(state.lastNotice?.contains("-3 Aes") == true)
            assertTrue(
                controller.resolveDefeat(
                    eventKey = "DEF_RETRY_01",
                    retryCheckpointResume = retryTarget
                ) is AdventureSessionEventResult.DuplicateIgnored
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun newerMutationDuringPendingSave_keepsDirtyStateAndWorkingValue() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val blockNextWrite = AtomicBoolean(false)
        val dao = InMemoryAdventureDao(blockWriteGate = { if (blockNextWrite.getAndSet(false)) gate else null })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(newRepo(dao), scope)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
            controller.mutateWorkingPermanentState { it.copy(actualHp = 10L) }

            blockNextWrite.set(true)
            val saveJob = async { controller.saveManually() }
            // Wait until the DAO update enters the gate (save is in flight).
            while (!dao.hasWaitingWriter()) {
                kotlinx.coroutines.yield()
            }

            // Mutate HP while save is in flight.
            controller.mutateWorkingPermanentState { it.copy(actualHp = 6L) }
            gate.complete(Unit)
            val result = saveJob.await()
            assertTrue(result is AdventureSessionEventResult.Saved)

            // Dirty flag MUST stay true and working HP MUST stay 6L (newer than committed 10L).
            assertTrue(controller.uiState.value.hasUnsavedChanges)
            assertEquals(6L, controller.uiState.value.workingPermanentState?.actualHp)
            assertEquals(10L, controller.uiState.value.currentRecord?.permanentState?.actualHp)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun defeatRecovery_usesCurrentPermanentStats_sectionClearing_andFifoCap() {
        val basePerm = AdventurePermanentState.fresh("Lyra").copy(
            actualHp = 1L,
            characterXpUnits = ExperienceCurve.thresholdUnits(4),
            training = SavedTrainingCounters(maxHpPoints = 20L),
            permanentVictoryIds = setOf("PERM_BOSS_1"),
            resolvedDefeatEventIds = (1..16).mapTo(LinkedHashSet()) { "DEF_OLD_$it" }
        )
        val expectedStats = CharacterStatsCalculator.calculate(
            characterLevel = 4,
            trainingRanks = basePerm.training.toDomain().toCharacterTrainingRanks(),
            charmBonuses = CharacterCharmBonuses(maxHpBonus = 5L)
        )
        val resumeState = AdventureResumeState(
            roomId = "ROOM_FIGHT",
            visitId = "VISIT_FIGHT",
            defeatedEnemyPlacementIds = setOf("SEC_A_ORD", "SEC_B_ORD", "PERM_BOSS_1")
        )
        val retryTarget = AdventureResumeState(
            roomId = "ROOM_RETRY",
            visitId = "VISIT_RETRY",
            defeatedEnemyPlacementIds = setOf("SEC_C_FROM_RETRY", "SEC_B_ORD_RETRY")
        )

        val (afterPerm, outcome) = DefeatRecoveryCalculator.applyDefeat(
            eventKey = "DEF_NEW_17",
            permanentState = basePerm,
            resumeState = resumeState,
            encounterKind = DefeatEncounterKind.STANDARD,
            retryCheckpointResume = retryTarget,
            currentSectionOrdinaryPlacementIds = setOf("SEC_B_ORD", "SEC_B_ORD_RETRY"),
            charmBonuses = CharacterCharmBonuses(maxHpBonus = 5L)
        )
        assertEquals(expectedStats.maxHpWhole, afterPerm.actualHp)
        assertEquals(
            setOf("SEC_C_FROM_RETRY", "SEC_A_ORD", "PERM_BOSS_1"),
            outcome.retryResumeState.defeatedEnemyPlacementIds
        )
        assertEquals(DefeatRecoveryCalculator.MAX_RESOLVED_DEFEAT_EVENT_IDS, afterPerm.resolvedDefeatEventIds.size)
        assertFalse("DEF_OLD_1" in afterPerm.resolvedDefeatEventIds)
        assertTrue("DEF_NEW_17" in afterPerm.resolvedDefeatEventIds)

        // Verify FIFO insertion order survives JSON encode/decode.
        val encoded = AdventureJsonCodec.encodePermanent(afterPerm, instanceId = "inst-fifo")
        val decoded = AdventureJsonCodec.decodePermanent(encoded, rowFormatVersion = 1)
        assertTrue(decoded is AdventureDecodeResult.Success)
        val decodedOrder = (decoded as AdventureDecodeResult.Success).value.state.resolvedDefeatEventIds.toList()
        assertEquals("DEF_OLD_2", decodedOrder.first())
        assertEquals("DEF_NEW_17", decodedOrder.last())

        // Passing null currentSectionOrdinaryPlacementIds clears all non-permanent placements.
        val (_, clearedAllOutcome) = DefeatRecoveryCalculator.applyDefeat(
            eventKey = "DEF_CLEAR_ALL",
            permanentState = basePerm,
            resumeState = resumeState,
            retryCheckpointResume = retryTarget,
            currentSectionOrdinaryPlacementIds = null
        )
        assertEquals(setOf("PERM_BOSS_1"), clearedAllOutcome.retryResumeState.defeatedEnemyPlacementIds)
    }

    @Test
    fun savingDiamond_staysVisibleForMinimumDurationWithoutDelayingCommitOrFailure() = runTest {
        var fakeClockMs = 1_000L
        val failNext = AtomicBoolean(false)
        val dao = InMemoryAdventureDao(failNextWrite = failNext)
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val indicatorScope = TestScope(testDispatcher)

        val controller = AdventureSessionController(
            repository = newRepo(dao),
            scope = indicatorScope,
            briefSavedDurationMs = 1800L,
            minSavingDisplayDurationMs = 750L,
            clockMs = { fakeClockMs }
        )
        controller.loadOrRefresh()
        // Fast save takes 10ms on fake clock -> DB commits immediately, diamond stays SAVING >= 750ms.
        val saveResult = controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
        assertTrue(saveResult is AdventureSessionEventResult.Saved)
        assertNotNull(dao.current())
        assertEquals(SaveIndicatorState.SAVING, controller.uiState.value.saveIndicatorState)

        advanceTimeBy(739L)
        runCurrent()
        assertEquals(SaveIndicatorState.SAVING, controller.uiState.value.saveIndicatorState)

        advanceTimeBy(11L)
        runCurrent()
        assertEquals(SaveIndicatorState.SAVED_BRIEF, controller.uiState.value.saveIndicatorState)

        advanceTimeBy(1800L)
        runCurrent()
        assertEquals(SaveIndicatorState.IDLE, controller.uiState.value.saveIndicatorState)

        // Failure immediately cancels minimum display timer and shows FAILED with zero delay.
        failNext.set(true)
        fakeClockMs += 5_000L
        val failed = controller.saveManually()
        assertTrue(failed is AdventureSessionEventResult.Failed)
        assertEquals(SaveIndicatorState.FAILED, controller.uiState.value.saveIndicatorState)
    }

    @Test
    fun engineWallImpact_recordsInitiatingElementAndKeepsNonPlayerUnattributed() {
        val engine = enterTrainingOpeningSequence()
        val enemy = engine.snapshot().enemies.first()
        val initialHp = enemy.hp

        // 1) Player-caused EARTH knockback slamming enemy into the arena wall.
        engine.applyEnemyKnockbackForTest(
            enemyId = enemy.id,
            direction = Vec2(1f, 0f),
            totalDistance = 2000f,
            sourceElement = ElementType.EARTH,
            wallImpactDamage = 2
        )
        var wallHit = false
        for (step in 0 until 40) {
            val earthEvents = engine.tick(0.025f)
            if (earthEvents.any { it is EngineEvent.WallImpactOccurred }) {
                wallHit = true
                break
            }
        }
        assertTrue("Expected player-caused EARTH wall impact", wallHit)
        val afterEarthLedger = engine.trainingDamageLedgerForTest(enemy.id)
        assertNotNull(afterEarthLedger)
        assertEquals(2L, afterEarthLedger!!.contributionOf(ElementType.EARTH))
        assertEquals(0L, afterEarthLedger.contributionOf(ElementType.NEUTRAL))
        assertEquals(0L, afterEarthLedger.unattributedDamage)
        assertEquals(initialHp - 2, engine.snapshot().enemies.first { it.id == enemy.id }.hp)

        // 2) Non-player knockback (sourceElement = null) stays unattributed with zero artificial element credit.
        engine.applyEnemyKnockbackForTest(
            enemyId = enemy.id,
            direction = Vec2(1f, 0f),
            totalDistance = 2000f,
            sourceElement = null,
            wallImpactDamage = 1
        )
        var envWallHit = false
        for (step in 0 until 40) {
            val envEvents = engine.tick(0.025f)
            if (envEvents.any { it is EngineEvent.WallImpactOccurred }) {
                envWallHit = true
                break
            }
        }
        assertTrue("Expected non-player wall impact", envWallHit)
        val afterEnvLedger = engine.trainingDamageLedgerForTest(enemy.id)!!
        assertEquals(2L, afterEnvLedger.contributionOf(ElementType.EARTH))
        assertEquals(0L, afterEnvLedger.contributionOf(ElementType.NEUTRAL))
        assertEquals(1L, afterEnvLedger.unattributedDamage)
        assertEquals(3L, afterEnvLedger.totalActualDamage)
    }

    private class InMemoryAdventureDao(
        private val failNextWrite: AtomicBoolean = AtomicBoolean(false),
        private val blockWriteGate: () -> CompletableDeferred<Unit>? = { null }
    ) : AdventureDao {
        private val stored = MutableStateFlow<AdventureEntity?>(null)
        @Volatile
        private var waitingWriter: Boolean = false

        fun current(): AdventureEntity? = stored.value
        fun hasWaitingWriter(): Boolean = waitingWriter

        override fun observeAdventure(adventureId: String): Flow<AdventureEntity?> =
            stored.map { if (it?.adventureId == adventureId) it else null }

        override suspend fun getAdventure(adventureId: String): AdventureEntity? =
            stored.value?.takeIf { it.adventureId == adventureId }

        override suspend fun insertAdventure(entity: AdventureEntity): Long {
            if (failNextWrite.get()) throw IllegalStateException("Injected failure")
            check(stored.value?.adventureId != entity.adventureId) { "Duplicate adventureId" }
            stored.value = entity
            return 1L
        }

        override suspend fun compareAndSwapAdventure(
            adventureId: String,
            expectedRevision: Long,
            newRevision: Long,
            payloadFormatVersion: Int,
            permanentStateJson: String,
            resumeStateJson: String,
            updatedAtMs: Long
        ): Int {
            val gate = blockWriteGate()
            if (gate != null) {
                waitingWriter = true
                try {
                    gate.await()
                } finally {
                    waitingWriter = false
                }
            }
            if (failNextWrite.get()) throw IllegalStateException("Injected failure")
            val current = stored.value ?: return 0
            if (current.adventureId != adventureId || current.saveRevision != expectedRevision) return 0
            stored.value = AdventureEntity(
                adventureId = adventureId,
                saveRevision = newRevision,
                payloadFormatVersion = payloadFormatVersion,
                permanentStateJson = permanentStateJson,
                resumeStateJson = resumeStateJson,
                updatedAtMs = updatedAtMs
            )
            return 1
        }
    }
}
