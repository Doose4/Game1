package com.example

import androidx.lifecycle.ViewModelStore
import com.example.audio.SoundFxManager
import com.example.audio.SoundPlayer
import com.example.audio.SoundTrackHandle
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRecord
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.data.PendingAdventureWrite
import com.example.game.EnemySpawn
import com.example.game.GameEngine
import com.example.game.GameSoundEffect
import com.example.game.MapZoneRegistry
import com.example.game.OpeningAdventureRoom
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSaveOperationKind
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.DefeatEncounterKind
import com.example.game.adventure.DefaultProductionEnemyProfileResolver
import com.example.ui.AppLoadState
import com.example.ui.AppScreenMode
import com.example.ui.GameViewModel
import com.example.ui.InMemoryPreviewAdventureRepository
import com.example.ui.WorldPreviewLaunchConfig
import com.example.ui.WorldPreviewSupport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class GateB17ReliabilityRegressionTest {

    private val openStores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        openStores.forEach { runCatching { it.clear() } }
        openStores.clear()
        Dispatchers.resetMain()
    }

    private fun managedViewModel(
        repo: AdventureRepository,
        zoneRegistry: MapZoneRegistry? = null,
        soundPlayer: SoundPlayer? = null,
        releaseSoundOnClear: Boolean = false
    ): Pair<GameViewModel, ViewModelStore> {
        val vm = if (zoneRegistry != null) {
            GameViewModel(
                adventureRepository = repo,
                zoneRegistry = zoneRegistry,
                soundPlayer = soundPlayer,
                releaseSoundOnClear = releaseSoundOnClear
            )
        } else {
            GameViewModel(
                adventureRepository = repo,
                soundPlayer = soundPlayer,
                releaseSoundOnClear = releaseSoundOnClear
            )
        }
        val store = ViewModelStore()
        // Register in store via ViewModelProvider so store.clear() invokes protected onCleared().
        val provider = androidx.lifecycle.ViewModelProvider(
            store,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = vm as T
            }
        )
        provider[GameViewModel::class.java]
        openStores += store
        return vm to store
    }

    private fun loadPreviewRegistry(): MapZoneRegistry {
        val candidates = listOf(
            File("src/debug/assets/world_preview.json"),
            File("app/src/debug/assets/world_preview.json")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate world_preview.json from ${File(".").absolutePath}")
        return WorldPreviewSupport.loadRegistryFromJson(file.readText())
    }

    private suspend fun awaitCondition(timeoutMs: Long = 3500L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(16L)
            }
        }
    }

    private fun previewConfig(
        registry: MapZoneRegistry,
        repoFactory: () -> AdventureRepository = { InMemoryPreviewAdventureRepository() }
    ): WorldPreviewLaunchConfig = WorldPreviewLaunchConfig(
        zoneRegistry = registry,
        repositoryFactory = repoFactory,
        openingRoomId = WorldPreviewSupport.OPENING_START_ROOM_ID,
        openingEntranceId = WorldPreviewSupport.OPENING_START_ENTRANCE_ID,
        townRoomId = WorldPreviewSupport.TOWN_ROOM_ID,
        townEntranceId = WorldPreviewSupport.TOWN_ENTRANCE_ID,
        defaultPhase = WorldPreviewSupport.PHASE_INTRO,
        startingCurrencyAes = 5L,
        heroName = "Jusu",
        residentPlaceholderResponses = WorldPreviewSupport.residentPlaceholderResponses
    )

    private fun hostileFixtureRegistry(): MapZoneRegistry {
        val safeRoom = ZoneDefinition(
            id = "13.1.01",
            title = "Safe Checkpoint",
            worldWidth = 800f,
            worldHeight = 600f,
            groundBaseColorArgb = 0xFF1A1E28L,
            groundAccentColorArgb = 0xFF283044L,
            particleColorArgb = 0xFFCCCCCCL,
            defaultSpawn = Vec2(400f, 300f),
            isSafeZone = true,
            isHometown = false,
            walkableRects = listOf(RoomRect(60f, 60f, 680f, 480f)),
            dungeonId = "D_TEST",
            sectionId = "SEC_TEST",
            checkpointId = "CHK_TEST_SAFE",
            entrances = listOf(RoomEntrance("ENT_SAFE", Vec2(400f, 300f), Vec2(0f, -1f))),
            allowLiveCombat = true,
            isOpeningDefeatExempt = false
        )
        val combatRoom = ZoneDefinition(
            id = "13.1.02",
            title = "Hostile Trial",
            worldWidth = 800f,
            worldHeight = 600f,
            groundBaseColorArgb = 0xFF1A1E28L,
            groundAccentColorArgb = 0xFF283044L,
            particleColorArgb = 0xFFCCCCCCL,
            defaultSpawn = Vec2(400f, 300f),
            isSafeZone = false,
            walkableRects = listOf(RoomRect(60f, 60f, 680f, 480f)),
            enemySpawns = listOf(
                EnemySpawn(
                    enemyId = DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID,
                    position = Vec2(400f, 290f),
                    placementId = "PL_HOSTILE_WOLF_1"
                ),
                EnemySpawn(
                    enemyId = DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID,
                    position = Vec2(410f, 300f),
                    placementId = "PL_HOSTILE_WOLF_2"
                ),
                EnemySpawn(
                    enemyId = DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID,
                    position = Vec2(390f, 300f),
                    placementId = "PL_HOSTILE_WOLF_3"
                )
            ),
            dungeonId = "D_TEST",
            sectionId = "SEC_TEST",
            checkpointId = "CHK_TEST_SAFE",
            entrances = listOf(RoomEntrance("ENT_COMBAT", Vec2(400f, 300f), Vec2(0f, -1f))),
            allowLiveCombat = true,
            isOpeningDefeatExempt = false
        )
        return MapZoneRegistry(listOf(safeRoom, combatRoom))
    }

    private class ControllableAdventureRepository(
        initialRecord: AdventureRecord? = null
    ) : AdventureRepository {
        private val _state = MutableStateFlow<AdventureLoadState>(
            if (initialRecord != null) AdventureLoadState.Loaded(initialRecord) else AdventureLoadState.Empty
        )
        private val _pendingWrite = MutableStateFlow<PendingAdventureWrite?>(null)
        override val pendingWrite: StateFlow<PendingAdventureWrite?> = _pendingWrite.asStateFlow()

        var currentRecord: AdventureRecord? = initialRecord
        private var nextRevision: Long = (initialRecord?.saveRevision ?: 0L) + 1L

        var createCalls: Int = 0
        var saveCalls: Int = 0
        var replaceCalls: Int = 0
        var retryCalls: Int = 0

        var failNextCreate: String? = null
        var failNextSave: String? = null
        var failNextReplace: String? = null
        var failNextRetry: String? = null

        var nextSaveStarted: CompletableDeferred<Unit>? = null
        var nextSaveGate: CompletableDeferred<Unit>? = null

        fun injectPendingWriteForTest(pending: PendingAdventureWrite?) {
            _pendingWrite.value = pending
        }

        fun setRecordForTest(record: AdventureRecord) {
            currentRecord = record
            _state.value = AdventureLoadState.Loaded(record)
        }

        override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> = _state.asStateFlow()

        override suspend fun loadAdventure(adventureId: String): AdventureLoadState = _state.value

        override suspend fun createInitialAdventure(
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            createCalls++
            failNextCreate?.let { err ->
                failNextCreate = null
                val pending = PendingAdventureWrite(
                    adventureId = adventureId,
                    expectedRevision = null,
                    expectedInstanceId = null,
                    isReplacement = false,
                    permanentState = permanentState,
                    resumeState = resumeState,
                    lastError = err
                )
                _pendingWrite.value = pending
                return AdventureWriteResult.FailedRetained(pending, err)
            }
            val existing = currentRecord
            if (existing != null) {
                return AdventureWriteResult.RejectedStaleRevision(0L, existing.saveRevision)
            }
            return commitNew(adventureId, permanentState, resumeState)
        }

        override suspend fun saveAdventure(
            expectedRevision: Long,
            expectedInstanceId: String,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            saveCalls++
            val started = nextSaveStarted
            val gate = nextSaveGate
            if (started != null || gate != null) {
                nextSaveStarted = null
                nextSaveGate = null
                started?.complete(Unit)
                gate?.await()
            }
            failNextSave?.let { err ->
                failNextSave = null
                val pending = PendingAdventureWrite(
                    adventureId = adventureId,
                    expectedRevision = expectedRevision,
                    expectedInstanceId = expectedInstanceId,
                    isReplacement = false,
                    permanentState = permanentState,
                    resumeState = resumeState,
                    lastError = err
                )
                _pendingWrite.value = pending
                return AdventureWriteResult.FailedRetained(pending, err)
            }
            val existing = currentRecord
                ?: return AdventureWriteResult.RejectedStaleRevision(expectedRevision, null)
            if (existing.saveRevision != expectedRevision) {
                return AdventureWriteResult.RejectedStaleRevision(expectedRevision, existing.saveRevision)
            }
            if (existing.instanceId != expectedInstanceId) {
                return AdventureWriteResult.RejectedInstanceMismatch(expectedInstanceId, existing.instanceId)
            }
            val updated = existing.copy(
                saveRevision = nextRevision++,
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = System.currentTimeMillis()
            )
            currentRecord = updated
            _pendingWrite.value = null
            _state.value = AdventureLoadState.Loaded(updated)
            return AdventureWriteResult.Committed(updated)
        }

        override suspend fun replaceAdventure(
            expectedRevision: Long?,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            replaceCalls++
            failNextReplace?.let { err ->
                failNextReplace = null
                val pending = PendingAdventureWrite(
                    adventureId = adventureId,
                    expectedRevision = expectedRevision,
                    expectedInstanceId = null,
                    isReplacement = true,
                    permanentState = permanentState,
                    resumeState = resumeState,
                    lastError = err
                )
                _pendingWrite.value = pending
                return AdventureWriteResult.FailedRetained(pending, err)
            }
            return commitNew(adventureId, permanentState, resumeState)
        }

        override suspend fun retryPendingWrite(): AdventureWriteResult? {
            retryCalls++
            val pending = _pendingWrite.value ?: return null
            failNextRetry?.let { err ->
                failNextRetry = null
                val nextPending = pending.copy(lastError = err)
                _pendingWrite.value = nextPending
                return AdventureWriteResult.FailedRetained(nextPending, err)
            }
            val expRev = pending.expectedRevision
            val expInst = pending.expectedInstanceId
            return when {
                pending.isReplacement -> replaceAdventure(
                    expRev,
                    pending.permanentState,
                    pending.resumeState,
                    pending.adventureId
                )
                expRev == null || expInst == null -> createInitialAdventure(
                    pending.permanentState,
                    pending.resumeState,
                    pending.adventureId
                )
                else -> saveAdventure(
                    expRev,
                    expInst,
                    pending.permanentState,
                    pending.resumeState,
                    pending.adventureId
                )
            }
        }

        override fun clearPendingWrite() {
            _pendingWrite.value = null
        }

        private fun commitNew(
            adventureId: String,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState
        ): AdventureWriteResult.Committed {
            val record = AdventureRecord(
                adventureId = adventureId,
                saveRevision = nextRevision++,
                payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                instanceId = UUID.randomUUID().toString(),
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = System.currentTimeMillis()
            )
            currentRecord = record
            _pendingWrite.value = null
            _state.value = AdventureLoadState.Loaded(record)
            return AdventureWriteResult.Committed(record)
        }
    }

    @Test
    fun worldPreviewOpeningLaunchesPlayableMovesAndRequiresExplicitResume() = runBlocking {
        val prodRepo = ControllableAdventureRepository()
        val (vm, _) = managedViewModel(prodRepo)
        awaitCondition { vm.loadState.value is AppLoadState.Ready }

        vm.launchWorldPreview(previewConfig(loadPreviewRegistry()), startInTown = false)
        awaitCondition {
            vm.appScreenMode.value == AppScreenMode.WORLD_PREVIEW &&
                vm.previewAdventureUiState.value?.isInAdventure == true
        }
        assertEquals(5L, vm.previewAdventureUiState.value?.currentRecord?.permanentState?.carriedAes)
        val startPos = vm.worldFrame.value!!.playerPos
        vm.setMoveInput(Vec2(1f, 0f))
        awaitCondition { vm.worldFrame.value!!.playerPos.x > startPos.x + 8f }

        vm.setGameplayForegrounded(false)
        assertTrue(vm.previewAdventureUiState.value?.isExplicitResumeRequired == true)
        vm.setGameplayForegrounded(true)
        assertTrue(vm.previewAdventureUiState.value?.isExplicitResumeRequired == true)
        assertTrue(vm.previewAdventureUiState.value?.isSimulationFrozen == true)
        val frozenPos = vm.worldFrame.value!!.playerPos
        vm.setMoveInput(Vec2(1f, 0f))
        delay(60L)
        assertEquals(frozenPos, vm.worldFrame.value!!.playerPos)

        vm.confirmExplicitWorldPreviewResume()
        assertFalse(vm.previewAdventureUiState.value!!.isExplicitResumeRequired)
        assertEquals(0, prodRepo.createCalls + prodRepo.saveCalls + prodRepo.replaceCalls)
    }

    @Test
    fun worldPreviewTownLaunchesPlayableAndResetCreatesNewIsolatedRepository() = runBlocking {
        val prodRepo = ControllableAdventureRepository()
        val createdRepos = mutableListOf<InMemoryPreviewAdventureRepository>()
        val (vm, _) = managedViewModel(prodRepo)
        awaitCondition { vm.loadState.value is AppLoadState.Ready }

        val config = previewConfig(
            registry = loadPreviewRegistry(),
            repoFactory = {
                InMemoryPreviewAdventureRepository().also { createdRepos += it }
            }
        )
        vm.launchWorldPreview(config, startInTown = true)
        awaitCondition {
            vm.appScreenMode.value == AppScreenMode.WORLD_PREVIEW &&
                vm.previewAdventureUiState.value?.isInAdventure == true
        }
        assertEquals(1, createdRepos.size)
        assertEquals(WorldPreviewSupport.TOWN_ROOM_ID, vm.worldFrame.value!!.zone.id)
        val startPos = vm.worldFrame.value!!.playerPos
        vm.setMoveInput(Vec2(0f, 1f))
        awaitCondition { vm.worldFrame.value!!.playerPos.y > startPos.y + 8f }

        vm.resetWorldPreview()
        awaitCondition {
            createdRepos.size == 2 &&
                vm.appScreenMode.value == AppScreenMode.WORLD_PREVIEW &&
                vm.previewAdventureUiState.value?.isInAdventure == true &&
                vm.worldFrame.value!!.playerPos.distanceTo(startPos) < 2f
        }
        assertNotSame(createdRepos[0], createdRepos[1])
        assertEquals(0, prodRepo.createCalls + prodRepo.saveCalls + prodRepo.replaceCalls)
    }

    @Test
    fun genuineSecondDeathAfterEngineRecreationResolvesAndDoesNotStrandAtZeroHp() = runBlocking {
        val registry = hostileFixtureRegistry()
        val initialRecord = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 1L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_1",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(
                actualHp = 1L,
                carriedAes = 100L,
                storedAes = 50L
            ),
            resumeState = AdventureResumeState(
                dungeonId = "D_TEST",
                sectionId = "SEC_TEST",
                roomId = "13.1.02",
                entranceId = "ENT_COMBAT",
                visitId = "VIS_1",
                checkpointId = "CHK_TEST_SAFE",
                defeatedEnemyPlacementIds = setOf("PL_ORDINARY_1")
            ),
            updatedAtMs = 1000L
        )
        val repo = ControllableAdventureRepository(initialRecord)
        val (vm, _) = managedViewModel(repo, registry)
        awaitCondition { vm.loadState.value is AppLoadState.Ready }

        vm.continueAdventure()
        awaitCondition { vm.appScreenMode.value == AppScreenMode.ADVENTURE }
        awaitCondition(timeoutMs = 5000L) {
            (repo.currentRecord?.permanentState?.resolvedDefeatEventIds?.size ?: 0) >= 1 &&
                vm.worldFrame.value?.trainingPlayerHp ?: 0 > 0
        }
        val afterFirst = repo.currentRecord!!
        assertEquals(70L, afterFirst.permanentState.carriedAes)
        assertEquals(50L, afterFirst.permanentState.storedAes)
        assertTrue(afterFirst.permanentState.naniDefeatSupplyEligible)

        // Move back into hostile room with 1 HP to trigger a genuine second death on a fresh engine.
        val secondEntry = afterFirst.copy(
            saveRevision = afterFirst.saveRevision + 1L,
            permanentState = afterFirst.permanentState.copy(actualHp = 1L),
            resumeState = initialRecord.resumeState.copy(visitId = "VIS_2")
        )
        repo.setRecordForTest(secondEntry)
        vm.adventureController.loadOrRefresh()
        vm.continueAdventure()
        awaitCondition(timeoutMs = 5000L) {
            vm.worldFrame.value?.zone?.id == "13.1.01" &&
                (repo.currentRecord?.permanentState?.resolvedDefeatEventIds?.size ?: 0) >= 2 &&
                vm.worldFrame.value?.trainingPlayerHp ?: 0 > 0
        }
        val afterSecond = repo.currentRecord!!
        assertEquals(2, afterSecond.permanentState.resolvedDefeatEventIds.size)
        assertEquals(49L, afterSecond.permanentState.carriedAes)
        assertTrue(vm.worldFrame.value!!.trainingPlayerHp > 0)
    }

    @Test
    fun duplicateDefeatEventIdNeverDebitsTwice() = runBlocking {
        val existing = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 1L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_dup",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(
                actualHp = 10L,
                carriedAes = 100L,
                storedAes = 40L
            ),
            resumeState = OpeningAdventureRoom.defaultStartingResume(),
            updatedAtMs = 1000L
        )
        val repo = ControllableAdventureRepository(existing)
        val controller = AdventureSessionController(repo, this)
        controller.continueAdventure()

        val first = controller.resolveDefeat("DEFEAT_SAME_ID", DefeatEncounterKind.STANDARD)
        assertTrue(first is AdventureSessionEventResult.Saved)
        val dup = controller.resolveDefeat("DEFEAT_SAME_ID", DefeatEncounterKind.STANDARD)
        assertTrue(dup is AdventureSessionEventResult.DuplicateIgnored)
        assertEquals(70L, repo.currentRecord!!.permanentState.carriedAes)
        assertEquals(1, repo.saveCalls)
    }

    @Test
    fun delayedDefeatSaveResolvesCheckpointAndDoesNotClobberRecoveryWithStaleZeroHpFrame() = runBlocking {
        val registry = hostileFixtureRegistry()
        val initialRecord = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 1L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_delay",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(
                actualHp = 1L,
                carriedAes = 100L,
                storedAes = 25L,
                permanentVictoryIds = setOf("PERM_BOSS_1")
            ),
            resumeState = AdventureResumeState(
                dungeonId = "D_TEST",
                sectionId = "SEC_TEST",
                roomId = "13.1.02",
                entranceId = "ENT_COMBAT",
                visitId = "VIS_DELAY_1",
                checkpointId = "CHK_TEST_SAFE",
                defeatedEnemyPlacementIds = setOf("PL_HOSTILE_WOLF_1", "PERM_BOSS_1")
            ),
            updatedAtMs = 1000L
        )
        val repo = ControllableAdventureRepository(initialRecord)
        val saveStarted = CompletableDeferred<Unit>()
        val saveGate = CompletableDeferred<Unit>()
        repo.nextSaveStarted = saveStarted
        repo.nextSaveGate = saveGate

        val (vm, _) = managedViewModel(repo, registry)
        awaitCondition { vm.loadState.value is AppLoadState.Ready }
        vm.continueAdventure()
        awaitCondition { vm.appScreenMode.value == AppScreenMode.ADVENTURE }

        withTimeout(5000L) { saveStarted.await() }
        delay(120L)
        saveGate.complete(Unit)

        awaitCondition(timeoutMs = 5000L) {
            (repo.currentRecord?.permanentState?.resolvedDefeatEventIds?.size ?: 0) == 1 &&
                vm.worldFrame.value?.zone?.id == "13.1.01" &&
                (vm.worldFrame.value?.trainingPlayerHp ?: 0) > 0
        }
        delay(120L)

        val committed = repo.currentRecord!!
        val uiState = vm.adventureUiState.value
        val workingPerm = uiState.workingPermanentState!!
        val workingResume = uiState.workingResumeState!!

        assertEquals("13.1.01", committed.resumeState.roomId)
        assertEquals("13.1.01", workingResume.roomId)
        assertEquals("CHK_TEST_SAFE", committed.resumeState.checkpointId)
        assertEquals("CHK_TEST_SAFE", workingResume.checkpointId)
        assertEquals(70L, committed.permanentState.carriedAes)
        assertEquals(70L, workingPerm.carriedAes)
        assertEquals(25L, committed.permanentState.storedAes)
        assertEquals(25L, workingPerm.storedAes)
        assertTrue(committed.permanentState.naniDefeatSupplyEligible)
        assertTrue(workingPerm.naniDefeatSupplyEligible)
        assertEquals(committed.permanentState.actualHp, workingPerm.actualHp)
        assertTrue(workingPerm.actualHp > 0L)
        assertEquals(setOf("PERM_BOSS_1"), committed.resumeState.defeatedEnemyPlacementIds)
        assertEquals(setOf("PERM_BOSS_1"), workingResume.defeatedEnemyPlacementIds)
        assertEquals(committed.permanentState.resolvedDefeatEventIds, workingPerm.resolvedDefeatEventIds)

        val nextSave = vm.adventureController.saveManually()
        assertTrue("Expected next save to succeed, got $nextSave", nextSave is AdventureSessionEventResult.Saved)
        val afterNext = (nextSave as AdventureSessionEventResult.Saved).record
        assertEquals(committed.permanentState.actualHp, afterNext.permanentState.actualHp)
        assertEquals(70L, afterNext.permanentState.carriedAes)
        assertEquals(25L, afterNext.permanentState.storedAes)
        assertEquals("13.1.01", afterNext.resumeState.roomId)
        assertTrue(afterNext.permanentState.naniDefeatSupplyEligible)
        assertEquals(setOf("PERM_BOSS_1"), afterNext.resumeState.defeatedEnemyPlacementIds)
        assertEquals(committed.permanentState.resolvedDefeatEventIds, afterNext.permanentState.resolvedDefeatEventIds)
    }

    @Test
    fun staleDefeatCallbackAfterQuitDoesNotHijackTitleOrNewSession() = runBlocking {
        val registry = hostileFixtureRegistry()
        val initialRecord = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 1L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_stale_cb",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(actualHp = 1L, carriedAes = 100L),
            resumeState = AdventureResumeState(
                dungeonId = "D_TEST",
                sectionId = "SEC_TEST",
                roomId = "13.1.02",
                entranceId = "ENT_COMBAT",
                visitId = "VIS_STALE",
                checkpointId = "CHK_TEST_SAFE"
            ),
            updatedAtMs = 1000L
        )
        val repo = ControllableAdventureRepository(initialRecord)
        val saveStarted = CompletableDeferred<Unit>()
        val saveGate = CompletableDeferred<Unit>()
        repo.nextSaveStarted = saveStarted
        repo.nextSaveGate = saveGate

        val (vm, _) = managedViewModel(repo, registry)
        awaitCondition { vm.loadState.value is AppLoadState.Ready }
        vm.continueAdventure()
        awaitCondition { vm.appScreenMode.value == AppScreenMode.ADVENTURE }

        withTimeout(5000L) { saveStarted.await() }
        vm.confirmQuitAdventureWithoutSaving()
        assertEquals(AppScreenMode.TITLE, vm.appScreenMode.value)

        saveGate.complete(Unit)
        delay(80L)
        assertEquals(
            "Stale defeat callback must not pull player back into adventure after quit",
            AppScreenMode.TITLE,
            vm.appScreenMode.value
        )
    }

    @Test
    fun emptyAndStaleRetryNeverWriteOrBypassEligibility() = runBlocking {
        val existing = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 1L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_retry_empty",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(actualHp = 6L),
            resumeState = OpeningAdventureRoom.defaultStartingResume(),
            updatedAtMs = 1000L
        )
        val repo = ControllableAdventureRepository(existing)
        val controller = AdventureSessionController(repo, this)
        controller.continueAdventure()
        controller.updateSafetyContext(AdventureSafetyContext(isEncounterLocked = true, isDefeated = true))

        val emptyResult = controller.retryFailedSave()
        assertTrue(emptyResult is AdventureSessionEventResult.Rejected)
        assertEquals(0, repo.saveCalls + repo.retryCalls)

        repo.injectPendingWriteForTest(
            PendingAdventureWrite(
                adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
                expectedRevision = 1L,
                expectedInstanceId = "inst_retry_empty",
                isReplacement = false,
                permanentState = existing.permanentState,
                resumeState = existing.resumeState,
                lastError = "stale foreign pending"
            )
        )
        val staleResult = controller.retryFailedSave()
        assertTrue(staleResult is AdventureSessionEventResult.Rejected)
        assertEquals(0, repo.saveCalls + repo.retryCalls)
    }

    @Test
    fun ordinaryContinueRejectsZeroHpAndPreservesExactSixOfTenHp() = runBlocking {
        val zeroRecord = AdventureRecord(
            adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
            saveRevision = 2L,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = "inst_zero",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(actualHp = 0L),
            resumeState = OpeningAdventureRoom.defaultStartingResume(),
            updatedAtMs = 1000L
        )
        val zeroRepo = ControllableAdventureRepository(zeroRecord)
        val zeroController = AdventureSessionController(zeroRepo, this)
        val zeroPlan = zeroController.continueAdventure()
        assertNull(zeroPlan)
        assertFalse(zeroController.uiState.value.isInAdventure)
        assertEquals(zeroRecord, zeroRepo.currentRecord)

        val sixRecord = zeroRecord.copy(
            instanceId = "inst_six",
            permanentState = AdventurePermanentState.fresh("Jusu").copy(actualHp = 6L)
        )
        val sixRepo = ControllableAdventureRepository(sixRecord)
        val sixController = AdventureSessionController(sixRepo, this)
        val sixPlan = sixController.continueAdventure()
        assertNotNull(sixPlan)
        assertEquals(6L, sixPlan!!.restoredActualHp)
        assertEquals(6L, sixPlan.permanentState.actualHp)
    }

    @Test
    fun retryAfterFailureSucceedsAcrossCreateReplaceRoomEntryAndDefeat() = runBlocking {
        // 1. CREATE (also verify repeated failure keeps matching operationKind)
        val repo = ControllableAdventureRepository()
        val controller = AdventureSessionController(repo, this)
        repo.failNextCreate = "disk full"
        assertTrue(controller.beginNewAdventureFlow("Jusu", OpeningAdventureRoom.defaultStartingResume()) is AdventureSessionEventResult.Failed)
        repo.failNextRetry = "still full"
        assertTrue(controller.retryFailedSave() is AdventureSessionEventResult.Failed)
        val retriedCreate = controller.retryFailedSave() as AdventureSessionEventResult.Saved
        assertEquals(AdventureSaveOperationKind.CREATE_INITIAL, retriedCreate.operationKind)
        assertTrue(controller.uiState.value.isInAdventure)

        // 2. ROOM ENTRY
        repo.failNextSave = "io error"
        assertTrue(
            controller.enterRoom(
                dungeonId = "WORLD_START",
                sectionId = "SEC_13_1",
                roomId = "13.1.01",
                entranceId = "ENT_START",
                visitId = "VIS_NEXT",
                checkpointId = "CHK_13_1_01"
            ) is AdventureSessionEventResult.Failed
        )
        val retriedRoom = controller.retryFailedSave() as AdventureSessionEventResult.Saved
        assertEquals(AdventureSaveOperationKind.ENTER_ROOM, retriedRoom.operationKind)
        assertEquals("VIS_NEXT", controller.uiState.value.currentRecord!!.resumeState.visitId)

        // 3. DEFEAT
        controller.mutateWorkingPermanentState { it.copy(carriedAes = 50L, actualHp = 0L) }
        repo.failNextSave = "temp lock"
        assertTrue(
            controller.resolveDefeat(
                eventKey = "DEF_EVT_1",
                encounterKind = DefeatEncounterKind.STANDARD
            ) is AdventureSessionEventResult.Failed
        )
        val retriedDefeat = controller.retryFailedSave() as AdventureSessionEventResult.Saved
        assertEquals(AdventureSaveOperationKind.DEFEAT_RECOVERY, retriedDefeat.operationKind)
        assertEquals(35L, controller.uiState.value.currentRecord!!.permanentState.carriedAes)
        assertTrue(controller.uiState.value.workingPermanentState!!.actualHp > 0L)

        // 4. REPLACE
        assertNull(controller.beginNewAdventureFlow("NewHero", OpeningAdventureRoom.defaultStartingResume()))
        controller.advanceOverwriteConfirmation()
        repo.failNextReplace = "replace fail"
        assertTrue(
            controller.confirmFinalNewAdventureReplacement("NewHero", OpeningAdventureRoom.defaultStartingResume())
                is AdventureSessionEventResult.Failed
        )
        val retriedReplace = controller.retryFailedSave() as AdventureSessionEventResult.Saved
        assertEquals(AdventureSaveOperationKind.REPLACE, retriedReplace.operationKind)
        assertEquals("NewHero", controller.uiState.value.currentRecord!!.permanentState.heroName)
        assertTrue(controller.uiState.value.isInAdventure)
    }

    @Test
    fun soundFxManagerGuaranteesCleanupAndZeroRejectionsAcrossRapidPlayReleaseAndRecreation() {
        val createdHandles = CopyOnWriteArrayList<TrackingTrackHandle>()
        val manager = SoundFxManager(
            trackFactory = { _, _ -> TrackingTrackHandle().also { createdHandles += it } },
            sleepMs = { throw InterruptedException("simulated shutdown interrupt") },
            executorFactory = { Executors.newSingleThreadExecutor() }
        )
        repeat(10) { manager.play(GameSoundEffect.HIT) }
        Thread.sleep(60L)
        manager.release()
        manager.play(GameSoundEffect.CAST_FAR)
        manager.release()
        Thread.sleep(40L)

        assertTrue("Expected at least one track handle created", createdHandles.isNotEmpty())
        createdHandles.forEach { handle ->
            assertEquals("Each track must release exactly once", 1, handle.releaseCount.get())
        }

        // Verify ViewModel ownership releases SoundPlayer only when ViewModelStore clears.
        val releaseCalls = AtomicInteger(0)
        val fakeSound = object : SoundPlayer {
            override fun setVolume(volume: Float) = Unit
            override fun play(effect: GameSoundEffect) = Unit
            override fun release() {
                releaseCalls.incrementAndGet()
            }
        }
        val (_, store) = managedViewModel(
            repo = ControllableAdventureRepository(),
            soundPlayer = fakeSound,
            releaseSoundOnClear = true
        )
        assertEquals(0, releaseCalls.get())
        store.clear()
        assertEquals(1, releaseCalls.get())
    }

    private class TrackingTrackHandle : SoundTrackHandle {
        val releaseCount = AtomicInteger(0)
        override fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int) = Unit
        override fun play() = Unit
        override fun stop() {
            if (releaseCount.get() > 0) throw IllegalStateException("stop after release")
        }
        override fun release() {
            releaseCount.incrementAndGet()
        }
    }
}
