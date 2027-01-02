package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.data.PendingAdventureWrite
import com.example.data.RoomAdventureRepository
import com.example.data.VeiledCompassDatabase
import com.example.game.CardinalDirection
import com.example.game.ElementType
import com.example.game.EnemySpec
import com.example.game.EnemySpawn
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapEnemyRegistry
import com.example.game.MapZoneRegistry
import com.example.game.OpeningAdventureRoom
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.adventure.AdventureRoomResolution
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSaveEligibility
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.DefaultProductionEnemyProfileResolver
import com.example.game.adventure.DefeatEncounterKind
import com.example.game.adventure.ProductionAdventureRoomResolver
import com.example.game.adventure.ProductionEncounterRuntime
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.content.EnemyContentLoader
import com.example.game.content.ZoneContentLoader
import com.example.game.content.ZoneValidationException
import com.example.game.environment.RoomScopedIds
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.TrainingStat
import com.example.ui.AppScreenMode
import com.example.ui.GameViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Gate B1.0 verification suite using strictly injected multi-room fixtures (no temporary
 * playable campaign rooms added to production [com.example.game.RoomRegistry]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateB10ProductionRoomsTest {

    private lateinit var appContext: Application
    private val tempDbFiles = mutableListOf<File>()
    private val openDbs = mutableListOf<VeiledCompassDatabase>()

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        openDbs.forEach { db -> runCatching { db.close() } }
        openDbs.clear()
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
            File("${file.path}-journal").delete()
        }
        tempDbFiles.clear()
        Dispatchers.resetMain()
    }

    private fun openRepo(): RoomAdventureRepository {
        val dbFile = File(appContext.filesDir, "b10_test_${UUID.randomUUID()}.db")
        tempDbFiles += dbFile
        val db = Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        openDbs += db
        return RoomAdventureRepository(db, ioDispatcher = Dispatchers.Unconfined)
    }

    private fun roomOneWithExit(): ZoneDefinition = OpeningAdventureRoom.createDefinition().copy(
        exits = listOf(
            ZoneExit(
                label = "N: Rat Den",
                direction = CardinalDirection.NORTH,
                position = Vec2(430f, 120f),
                radius = 48f,
                targetZone = ROOM_TWO_ID,
                spawnPos = ROOM_TWO_SOUTH_SPAWN,
                accentColorArgb = 0xFFE5B85BL,
                targetEntranceId = ROOM_TWO_SOUTH_ENTRANCE
            )
        ),
        entrances = listOf(
            RoomEntrance(OpeningAdventureRoom.ENTRANCE_ID, OpeningAdventureRoom.DEFAULT_SPAWN, OpeningAdventureRoom.INITIAL_FACING),
            RoomEntrance(ROOM_ONE_NORTH_ENTRANCE, Vec2(430f, 130f), Vec2(0f, 1f))
        )
    )

    private fun roomTwoRatDen(isLockedEncounter: Boolean = false): ZoneDefinition = ZoneDefinition(
        id = ROOM_TWO_ID,
        title = "Rat Den",
        subtitle = "Room $ROOM_TWO_ID",
        difficultyLabel = "Test Fixture",
        worldWidth = 860f,
        worldHeight = 720f,
        groundBaseColorArgb = 0xFF1A1E28L,
        groundAccentColorArgb = 0xFF283044L,
        particleColorArgb = 0xFF9AA3B2L,
        defaultSpawn = ROOM_TWO_SOUTH_SPAWN,
        isSafeZone = false,
        walkableRects = listOf(RoomRect(80f, 80f, 700f, 560f)),
        exits = listOf(
            ZoneExit(
                label = "S: Clearing",
                direction = CardinalDirection.SOUTH,
                position = Vec2(430f, 600f),
                radius = 48f,
                targetZone = OpeningAdventureRoom.ROOM_ID,
                spawnPos = Vec2(430f, 130f),
                accentColorArgb = 0xFFE5B85BL,
                targetEntranceId = ROOM_ONE_NORTH_ENTRANCE
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(
                enemyId = DefaultProductionEnemyProfileResolver.COMMON_RAT_ID,
                position = Vec2(430f, 360f),
                placementId = RAT_PLACEMENT_ID
            )
        ),
        dungeonId = OpeningAdventureRoom.DUNGEON_ID,
        sectionId = OpeningAdventureRoom.SECTION_ID,
        checkpointId = OpeningAdventureRoom.CHECKPOINT_ID,
        entrances = listOf(
            RoomEntrance(ROOM_TWO_SOUTH_ENTRANCE, ROOM_TWO_SOUTH_SPAWN, Vec2(0f, -1f)),
            RoomEntrance(ROOM_TWO_ALT_ENTRANCE, Vec2(240f, 360f), Vec2(1f, 0f))
        ),
        isLockedEncounter = isLockedEncounter,
        isHometown = false,
        allowLiveCombat = true,
        isOpeningDefeatExempt = false
    )

    private fun twoRoomRegistry(lockedRoomTwo: Boolean = false): MapZoneRegistry =
        MapZoneRegistry(listOf(roomOneWithExit(), roomTwoRatDen(lockedRoomTwo)))

    @Test
    fun multiRoomTravel_resolvesEntrancesPreventsBounceBackAndSupportsBacktracking() = runBlocking {
        val registry = twoRoomRegistry()
        val engine = GameEngine(
            heroName = "Arden",
            zoneRegistry = registry,
            neutralDamageRandomSource = DamageRandomSource { 0.5 }
        )
        val initialPerm = AdventurePermanentState.fresh("Arden")
        val initialResume = OpeningAdventureRoom.defaultStartingResume()
        val startRes = engine.enterAdventureRoom(initialPerm, initialResume)
        assertTrue(startRes is AdventureRoomResolution.Resolved)
        assertTrue(engine.isAdventureRoomActive())
        assertEquals(OpeningAdventureRoom.ROOM_ID, engine.snapshot().zone.id)

        // Walk north into the exit doorway.
        engine.setMoveInput(Vec2(0f, -1f))
        var zoneChangedEvent: EngineEvent.ZoneChanged? = null
        repeat(160) {
            if (zoneChangedEvent == null) {
                zoneChangedEvent = engine.tick(0.04f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            }
        }
        assertNotNull("Expected ZoneChanged event when entering north doorway", zoneChangedEvent)
        val transition = zoneChangedEvent!!
        assertEquals(ROOM_TWO_ID, transition.newZone)
        assertEquals(OpeningAdventureRoom.ROOM_ID, transition.previousZone)
        assertEquals(ROOM_TWO_SOUTH_ENTRANCE, transition.entranceId)
        assertEquals(ROOM_TWO_ID, engine.snapshot().zone.id)
        assertEquals(ROOM_TWO_SOUTH_SPAWN.y, engine.snapshot().playerPos.y, 1f)

        // Standing still at the destination entrance overlapping the south return exit must NOT bounce back.
        engine.setMoveInput(Vec2.Zero)
        val idleEvents = engine.tick(0.04f)
        assertTrue(idleEvents.none { it is EngineEvent.ZoneChanged })
        assertEquals(ROOM_TWO_ID, engine.snapshot().zone.id)

        // Complete transition so return travel is unlocked.
        engine.completeAdventureTransition(
            AdventureResumeState(
                dungeonId = OpeningAdventureRoom.DUNGEON_ID,
                sectionId = OpeningAdventureRoom.SECTION_ID,
                roomId = ROOM_TWO_ID,
                entranceId = ROOM_TWO_SOUTH_ENTRANCE,
                visitId = initialResume.visitId,
                checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
            )
        )

        // Confirm ordinary Rat spawned with stable placementId and production flag.
        val rat = engine.snapshot().enemies.single()
        assertEquals(DefaultProductionEnemyProfileResolver.COMMON_RAT_ID, rat.enemyId)
        assertEquals(RoomScopedIds.scope(ROOM_TWO_ID, RAT_PLACEMENT_ID), rat.placementId)
        assertTrue(rat.isProductionEnemy)
        assertFalse(rat.isTrainingEnemy)

        // Verify live Neutral abilities work outside 13.1.01.
        assertTrue(engine.isLiveNeutralCombatActive())
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN)) // Composure
        assertTrue(engine.snapshot().composureRemainingSec > 0f)
    }

    @Test
    fun coldRestartIntoSecondRoom_restoresExactHpEntranceAndDefeatedPlacements() = runBlocking {
        val repo = openRepo()
        val registry = twoRoomRegistry()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(repo, scope)
            controller.loadOrRefresh()
            val created = controller.beginNewAdventureFlow(
                defaultHeroName = "Mira",
                startingResume = OpeningAdventureRoom.defaultStartingResume()
            )
            assertTrue(created is AdventureSessionEventResult.Saved)

            // Transition and record ordinary defeat during same visit.
            val entered = controller.enterRoom(
                dungeonId = OpeningAdventureRoom.DUNGEON_ID,
                sectionId = OpeningAdventureRoom.SECTION_ID,
                roomId = ROOM_TWO_ID,
                entranceId = ROOM_TWO_ALT_ENTRANCE,
                visitId = OpeningAdventureRoom.INITIAL_VISIT_ID,
                checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
            )
            assertTrue(entered is AdventureSessionEventResult.Saved)
            assertTrue(
                controller.recordOrdinaryVisitDefeat(RAT_PLACEMENT_ID) { perm ->
                    perm.copy(
                        actualHp = 7L,
                        characterXpUnits = 10_000L
                    )
                }
            )
            // Duplicate defeat call for same placement must be ignored.
            assertFalse(
                controller.recordOrdinaryVisitDefeat(RAT_PLACEMENT_ID) { perm ->
                    perm.copy(characterXpUnits = perm.characterXpUnits + 10_000L)
                }
            )
            assertTrue(controller.saveManually() is AdventureSessionEventResult.Saved)

            // Simulate cold restart with fresh engine and repository reload.
            val reloaded = repo.loadAdventure() as AdventureLoadState.Loaded
            val freshEngine = GameEngine(heroName = "Mira", zoneRegistry = registry)
            val res = freshEngine.enterAdventureRoom(reloaded.record.permanentState, reloaded.record.resumeState)
            assertTrue(res is AdventureRoomResolution.Resolved)
            val snap = freshEngine.snapshot()
            assertEquals(ROOM_TWO_ID, snap.zone.id)
            assertEquals(240f, snap.playerPos.x, 0.5f)
            assertEquals(360f, snap.playerPos.y, 0.5f)
            assertEquals(7, snap.trainingPlayerHp) // No auto-heal!
            assertTrue("Defeated Rat placement must stay absent after cold restart", snap.enemies.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unavailableOrInvalidSavedRoom_doesNotOverwriteValidAdventureData() = runBlocking {
        val repo = openRepo()
        val registry = twoRoomRegistry()
        val initial = repo.createInitialAdventure(
            permanentState = AdventurePermanentState.fresh("Rowan").copy(actualHp = 8L),
            resumeState = AdventureResumeState(
                dungeonId = OpeningAdventureRoom.DUNGEON_ID,
                sectionId = OpeningAdventureRoom.SECTION_ID,
                roomId = "99.9.99",
                entranceId = "ENT_MISSING",
                visitId = "VIS_OLD_1",
                checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
            )
        )
        assertTrue(initial is AdventureWriteResult.Committed)
        val savedRevision = (initial as AdventureWriteResult.Committed).record.saveRevision

        // Engine refuses invalid room without mutating state.
        val engine = GameEngine(heroName = "Rowan", zoneRegistry = registry)
        val badRoomRes = engine.enterAdventureRoom(initial.record.permanentState, initial.record.resumeState)
        assertTrue(badRoomRes is AdventureRoomResolution.Unavailable)
        assertFalse(engine.isAdventureRoomActive())

        // Invalid entrance on an existing room is also rejected safely.
        val badEntranceRes = engine.enterAdventureRoom(
            initial.record.permanentState,
            initial.record.resumeState.copy(roomId = ROOM_TWO_ID, entranceId = "ENT_DOES_NOT_EXIST")
        )
        assertTrue(badEntranceRes is AdventureRoomResolution.InvalidEntrance)
        assertFalse(engine.isAdventureRoomActive())

        // ViewModel Continue refuses to enter Adventure and preserves DB record verbatim.
        val vm = GameViewModel(
            adventureRepository = repo,
            defaultHeroName = "Rowan",
            zoneRegistry = registry
        )
        vm.continueAdventure()
        var attempts = 0
        while (vm.statusMessage.value == null && attempts < 100) {
            kotlinx.coroutines.delay(10L)
            attempts++
        }
        assertEquals(AppScreenMode.TITLE, vm.appScreenMode.value)
        assertNotNull(vm.statusMessage.value)

        val afterAttempt = repo.loadAdventure() as AdventureLoadState.Loaded
        assertEquals(savedRevision, afterAttempt.record.saveRevision)
        assertEquals("99.9.99", afterAttempt.record.resumeState.roomId)
        assertEquals(8L, afterAttempt.record.permanentState.actualHp)
    }

    @Test
    fun productionEnemyDefeat_awardsXpAndTrainingOnceAndPersistsAcrossBacktracking() = runBlocking {
        val registry = twoRoomRegistry()
        val engine = GameEngine(
            heroName = "Sera",
            zoneRegistry = registry,
            neutralDamageRandomSource = DamageRandomSource { 0.5 }
        )
        val perm = AdventurePermanentState.fresh("Sera")
        val resume = AdventureResumeState(
            dungeonId = OpeningAdventureRoom.DUNGEON_ID,
            sectionId = OpeningAdventureRoom.SECTION_ID,
            roomId = ROOM_TWO_ID,
            entranceId = ROOM_TWO_ALT_ENTRANCE,
            visitId = "VIS_RAT_HUNT",
            checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
        )
        assertTrue(engine.enterAdventureRoom(perm, resume) is AdventureRoomResolution.Resolved)

        // Move close to the Rat and defeat it using live Neutral Strike.
        engine.setMoveInput(Vec2(1f, 0f))
        var defeatEvent: EngineEvent.ProductionEnemyDefeated? = null
        repeat(400) {
            if (defeatEvent == null) {
                engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
                val evs = engine.tick(0.05f)
                defeatEvent = evs.filterIsInstance<EngineEvent.ProductionEnemyDefeated>().firstOrNull()
            }
        }
        assertNotNull("Expected ProductionEnemyDefeated event after killing Rat", defeatEvent)
        val defeated = defeatEvent!!
        assertEquals(RoomScopedIds.scope(ROOM_TWO_ID, RAT_PLACEMENT_ID), defeated.placementId)
        assertEquals(10L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP, defeated.characterXpUnits)
        assertEquals(
            20L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP,
            defeated.elementXpUnitsByElement[ElementType.NEUTRAL]
        )
        assertEquals(TrainingStat.MAX_HP, defeated.trainingStat)
        assertEquals(1L, defeated.trainingPoints)

        // Applying reward once yields exact XP & training.
        val afterReward = ProductionEncounterRuntime.applyRewardToPermanentState(
            permanentState = perm,
            characterXpUnits = defeated.characterXpUnits,
            elementXpUnitsByElement = defeated.elementXpUnitsByElement,
            trainingStat = defeated.trainingStat,
            trainingPoints = defeated.trainingPoints,
            actualHpAfter = defeated.actualHpAfter.toLong()
        )
        assertEquals(10_000L, afterReward.characterXpUnits)
        assertEquals(1L, afterReward.training.maxHpPoints)
        assertEquals(
            ExperienceCurve.thresholdUnits(ExperienceCurve.ELEMENT_START_LEVEL) + 20_000L,
            afterReward.elements.first { it.element == ElementType.NEUTRAL }.xpUnits
        )

        // Backtracking into 13.1.02 during the same visit keeps the defeated Rat absent.
        val revisitRes = engine.enterAdventureRoom(
            afterReward,
            resume.copy(defeatedEnemyPlacementIds = setOf(RAT_PLACEMENT_ID))
        )
        assertTrue(revisitRes is AdventureRoomResolution.Resolved)
        assertTrue(engine.snapshot().enemies.isEmpty())
    }

    @Test
    fun failedTransitionSave_preservesLatestValidSaveAndRetriesCleanly() = runBlocking {
        val baseRepo = openRepo()
        val flakyRepo = FailNextWriteAdventureRepository(baseRepo, failCount = 1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(flakyRepo, scope)
            controller.loadOrRefresh()
            flakyRepo.failCount = 0
            val created = controller.beginNewAdventureFlow("Talen", OpeningAdventureRoom.defaultStartingResume())
            assertTrue(created is AdventureSessionEventResult.Saved)
            val initialRecord = (created as AdventureSessionEventResult.Saved).record

            // Inject transient failure on next room transition autosave.
            flakyRepo.failCount = 1
            val failedTransition = controller.enterRoom(
                dungeonId = OpeningAdventureRoom.DUNGEON_ID,
                sectionId = OpeningAdventureRoom.SECTION_ID,
                roomId = ROOM_TWO_ID,
                entranceId = ROOM_TWO_SOUTH_ENTRANCE,
                visitId = OpeningAdventureRoom.INITIAL_VISIT_ID,
                checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
            )
            assertTrue(failedTransition is AdventureSessionEventResult.Failed)

            // Latest valid persisted save on disk remains room 13.1.01.
            val persistedDuringFailure = baseRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(initialRecord.saveRevision, persistedDuringFailure.record.saveRevision)
            assertEquals(OpeningAdventureRoom.ROOM_ID, persistedDuringFailure.record.resumeState.roomId)

            // Explicit retry commits the destination room cleanly.
            val retried = controller.retryFailedSave()
            assertTrue(retried is AdventureSessionEventResult.Saved)
            val persistedAfterRetry = baseRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(ROOM_TWO_ID, persistedAfterRetry.record.resumeState.roomId)
            assertEquals(ROOM_TWO_SOUTH_ENTRANCE, persistedAfterRetry.record.resumeState.entranceId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun productionDefeat_usesAdventureRecoveryAndPreservesOpeningExemption() = runBlocking {
        val repo = openRepo()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = AdventureSessionController(repo, scope)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow("Nora", OpeningAdventureRoom.defaultStartingResume())
            controller.mutateWorkingPermanentState { it.copy(carriedAes = 20L, storedAes = 10L) }
            controller.saveManually()

            // Opening-exempt defeat keeps all carried Aes and restores full HP.
            val openingOutcome = controller.resolveDefeat(
                eventKey = "DEFEAT_13_1_01_1",
                encounterKind = DefeatEncounterKind.OPENING_EXEMPT,
                currentSectionOrdinaryPlacementIds = setOf(RAT_PLACEMENT_ID)
            )
            assertTrue(openingOutcome is AdventureSessionEventResult.Saved)
            val afterOpening = (openingOutcome as AdventureSessionEventResult.Saved).record.permanentState
            assertEquals(20L, afterOpening.carriedAes)
            assertEquals(10L, afterOpening.storedAes)
            assertEquals(afterOpening.levelUpSnapshot.toDomain().maxHpWhole, afterOpening.actualHp)

            // Standard defeat applies exact 30% penalty on carried Aes while protecting stored Aes
            // and clears ordinary defeated placements for retry.
            controller.recordOrdinaryVisitDefeat(RAT_PLACEMENT_ID) { it }
            val standardOutcome = controller.resolveDefeat(
                eventKey = "DEFEAT_13_1_02_1",
                encounterKind = DefeatEncounterKind.STANDARD,
                currentSectionOrdinaryPlacementIds = setOf(RAT_PLACEMENT_ID)
            )
            assertTrue(standardOutcome is AdventureSessionEventResult.Saved)
            val afterStandard = (standardOutcome as AdventureSessionEventResult.Saved).record
            assertEquals(14L, afterStandard.permanentState.carriedAes)
            assertEquals(10L, afterStandard.permanentState.storedAes)
            assertTrue(afterStandard.resumeState.defeatedEnemyPlacementIds.isEmpty())
            assertTrue(afterStandard.permanentState.naniDefeatSupplyEligible)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun productionAndTrainingRemainIsolated_andSafetyContextEnforcesLocks() {
        val registry = twoRoomRegistry(lockedRoomTwo = true)
        val prodEngine = GameEngine(heroName = "Kael", zoneRegistry = registry)
        prodEngine.enterAdventureRoom(
            AdventurePermanentState.fresh("Kael"),
            AdventureResumeState(
                dungeonId = OpeningAdventureRoom.DUNGEON_ID,
                sectionId = OpeningAdventureRoom.SECTION_ID,
                roomId = ROOM_TWO_ID,
                entranceId = ROOM_TWO_SOUTH_ENTRANCE,
                visitId = "VIS_LOCK",
                checkpointId = OpeningAdventureRoom.CHECKPOINT_ID
            )
        )
        // Training presets & synthetic equipment are strictly rejected in production rooms.
        assertFalse(prodEngine.selectTrainingEncounter(TrainingEncounter.ONE_RAT))
        assertFalse(prodEngine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, true).allowed)

        // Authoritative safety fields reflect locked encounter and hostile presence.
        val snap = prodEngine.snapshot()
        assertTrue(snap.isAdventureMode)
        assertTrue(snap.isEncounterLocked)
        val savePerm = AdventureSaveEligibility.evaluateManualSave(
            AdventureSafetyContext(
                enemies = snap.enemies,
                isEncounterLocked = snap.isEncounterLocked,
                isEncounterWaveLocked = snap.isEncounterWaveLocked,
                isAttackCommitted = snap.pendingLiveCastElement != null,
                isDisplacementUnresolved = snap.isPlayerKnockedBack || snap.playerStaggerRemainingSec > 0f || snap.pendingWallRecoverySec > 0f,
                isDefeated = snap.trainingPlayerHp <= 0,
                isDefeatPending = snap.isDefeatPending
            )
        )
        assertFalse(savePerm.allowed)
    }

    @Test
    fun contentLoaders_supportOptionalLegacyFieldsEntrancesAndStablePlacements() {
        val enemyJson = """
            {
              "schemaVersion": 1,
              "enemies": [
                {
                  "id": "COMMON_RAT",
                  "displayName": "Common Rat",
                  "element": "NEUTRAL",
                  "baseHp": 6,
                  "moveSpeed": 110.0,
                  "radius": 18.0,
                  "attackDamage": 2,
                  "attackRange": 72.0,
                  "windUpSec": 0.65,
                  "cooldownSec": 3.0
                }
              ]
            }
        """.trimIndent()
        val enemies = EnemyContentLoader.loadFromJson(enemyJson)
        assertEquals(1, enemies.size)
        assertEquals("COMMON_RAT", enemies.single().id)
        val enemyRegistry = MapEnemyRegistry(enemies)

        val validZoneJson = """
            {
              "schemaVersion": 1,
              "zones": [
                {
                  "id": "13.1.01",
                  "title": "Start",
                  "subtitle": "Room",
                  "difficultyLabel": "Normal",
                  "worldWidth": 860.0,
                  "worldHeight": 720.0,
                  "groundBaseColor": "#FF1A1E28",
                  "groundAccentColor": "#FF283044",
                  "particleColor": "#FF9AA3B2",
                  "defaultSpawn": { "x": 430.0, "y": 440.0 },
                  "dungeonId": "WORLD_START",
                  "sectionId": "SEC_13_1",
                  "checkpointId": "CHK_1",
                  "entrances": [
                    { "id": "ENT_START", "spawnPos": { "x": 430.0, "y": 440.0 }, "facing": { "x": 0.0, "y": -1.0 } }
                  ],
                  "walkableRects": [ { "x": 80.0, "y": 80.0, "width": 700.0, "height": 560.0 } ],
                  "obstacles": [],
                  "exits": [
                    {
                      "label": "North",
                      "direction": "NORTH",
                      "position": { "x": 430.0, "y": 120.0 },
                      "radius": 44.0,
                      "targetZone": "13.1.02",
                      "spawnPos": { "x": 430.0, "y": 560.0 },
                      "accentColor": "#FFE5B85B",
                      "targetEntranceId": "ENT_SOUTH"
                    }
                  ],
                  "interactables": [],
                  "enemySpawns": []
                },
                {
                  "id": "13.1.02",
                  "title": "Den",
                  "subtitle": "Room",
                  "difficultyLabel": "Normal",
                  "worldWidth": 860.0,
                  "worldHeight": 720.0,
                  "groundBaseColor": "#FF1A1E28",
                  "groundAccentColor": "#FF283044",
                  "particleColor": "#FF9AA3B2",
                  "defaultSpawn": { "x": 430.0, "y": 560.0 },
                  "entrances": [
                    { "id": "ENT_SOUTH", "spawnPos": { "x": 430.0, "y": 560.0 } }
                  ],
                  "walkableRects": [ { "x": 80.0, "y": 80.0, "width": 700.0, "height": 560.0 } ],
                  "obstacles": [],
                  "exits": [],
                  "interactables": [],
                  "enemySpawns": [
                    { "enemyId": "COMMON_RAT", "placementId": "PL_DEN_RAT_1", "position": { "x": 430.0, "y": 360.0 } }
                  ]
                }
              ]
            }
        """.trimIndent()
        val zones = ZoneContentLoader.loadFromJson(validZoneJson, enemyRegistry = enemyRegistry)
        assertEquals("ENT_SOUTH", zones.first().exits.single().targetEntranceId)
        assertEquals("PL_DEN_RAT_1", zones.last().enemySpawns.single().placementId)

        // Unknown targetEntranceId is rejected cleanly.
        val badEntranceJson = validZoneJson
            .replace("\"targetEntranceId\": \"ENT_SOUTH\"", "\"targetEntranceId\": \"ENT_MISSING\"")
        try {
            ZoneContentLoader.loadFromJson(badEntranceJson, enemyRegistry = enemyRegistry)
            fail("Expected ZoneValidationException for unknown targetEntranceId")
        } catch (ex: ZoneValidationException) {
            assertTrue(ex.errors.any { it.field.endsWith(".targetEntranceId") })
        }

        // Duplicate placementId is rejected cleanly.
        val badPlacementJson = validZoneJson
            .replace(
                "{ \"enemyId\": \"COMMON_RAT\", \"placementId\": \"PL_DEN_RAT_1\", \"position\": { \"x\": 430.0, \"y\": 360.0 } }",
                "{ \"enemyId\": \"COMMON_RAT\", \"placementId\": \"PL_DEN_RAT_1\", \"position\": { \"x\": 430.0, \"y\": 360.0 } }, { \"enemyId\": \"COMMON_RAT\", \"placementId\": \"PL_DEN_RAT_1\", \"position\": { \"x\": 320.0, \"y\": 360.0 } }"
            )
        try {
            ZoneContentLoader.loadFromJson(badPlacementJson, enemyRegistry = enemyRegistry)
            fail("Expected ZoneValidationException for duplicate placementId")
        } catch (ex: ZoneValidationException) {
            assertTrue(ex.errors.any { it.field.endsWith(".placementId") })
        }
    }

    private class FailNextWriteAdventureRepository(
        private val delegate: RoomAdventureRepository,
        var failCount: Int
    ) : AdventureRepository {
        private val _pending = MutableStateFlow<PendingAdventureWrite?>(null)
        override val pendingWrite: StateFlow<PendingAdventureWrite?> = _pending

        override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> =
            delegate.observeAdventure(adventureId)

        override suspend fun loadAdventure(adventureId: String): AdventureLoadState =
            delegate.loadAdventure(adventureId)

        override suspend fun createInitialAdventure(
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult = delegate.createInitialAdventure(permanentState, resumeState, adventureId)

        override suspend fun saveAdventure(
            expectedRevision: Long,
            expectedInstanceId: String,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            if (failCount > 0) {
                failCount--
                val pending = PendingAdventureWrite(
                    adventureId = adventureId,
                    expectedRevision = expectedRevision,
                    expectedInstanceId = expectedInstanceId,
                    isReplacement = false,
                    permanentState = permanentState,
                    resumeState = resumeState,
                    lastError = "Injected write failure"
                )
                _pending.value = pending
                return AdventureWriteResult.FailedRetained(pending, "Injected write failure")
            }
            return delegate.saveAdventure(expectedRevision, expectedInstanceId, permanentState, resumeState, adventureId)
        }

        override suspend fun replaceAdventure(
            expectedRevision: Long?,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult = delegate.replaceAdventure(expectedRevision, permanentState, resumeState, adventureId)

        override suspend fun retryPendingWrite(): AdventureWriteResult? {
            val pending = _pending.value ?: return delegate.retryPendingWrite()
            val result = delegate.saveAdventure(
                expectedRevision = pending.expectedRevision ?: 0L,
                expectedInstanceId = pending.expectedInstanceId ?: "",
                permanentState = pending.permanentState,
                resumeState = pending.resumeState,
                adventureId = pending.adventureId
            )
            if (result is AdventureWriteResult.Committed) {
                _pending.value = null
            }
            return result
        }

        override fun clearPendingWrite() {
            _pending.value = null
            delegate.clearPendingWrite()
        }
    }

    companion object {
        private const val ROOM_ONE_NORTH_ENTRANCE = "ENT_NORTH"
        private const val ROOM_TWO_ID = "13.1.02"
        private const val ROOM_TWO_SOUTH_ENTRANCE = "ENT_SOUTH"
        private const val ROOM_TWO_ALT_ENTRANCE = "ENT_WEST_ALCOVE"
        private val ROOM_TWO_SOUTH_SPAWN = Vec2(430f, 585f)
        private const val RAT_PLACEMENT_ID = "PL_13_1_02_RAT_0"
    }
}
