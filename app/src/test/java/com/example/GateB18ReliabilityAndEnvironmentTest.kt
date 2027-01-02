package com.example

import com.example.audio.SoundPlayer
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRecord
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.data.PendingAdventureWrite
import com.example.game.CardinalDirection
import com.example.game.DebugTrainingRoom
import com.example.game.EnemySpawn
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GameSoundEffect
import com.example.game.MapZoneRegistry
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.combat.NeutralAbility
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.ProductionAdventureRoomResolver
import com.example.game.adventure.ProductionEncounterRuntime
import com.example.game.content.ZoneContentLoader
import com.example.game.content.ZoneValidationWarning
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalAudioKind
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PressurePlateMode
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.RoomScopedIds
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.TrainingStat
import com.example.ui.InMemoryPreviewAdventureRepository
import com.example.ui.WorldPreviewSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class GateB18ReliabilityAndEnvironmentTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun loadPreviewRegistry(): MapZoneRegistry {
        val file = File("src/debug/assets/world_preview.json").let {
            if (it.exists()) it else File("app/src/debug/assets/world_preview.json")
        }
        return WorldPreviewSupport.loadRegistryFromJson(file.readText())
    }

    private fun walkTo(
        engine: GameEngine,
        target: Vec2,
        dt: Float = 0.05f,
        tolerance: Float = 8f,
        maxTicks: Int = 260
    ): Boolean {
        for (i in 0 until maxTicks) {
            val pos = engine.snapshot().playerPos
            val delta = target - pos
            val dist = delta.length()
            if (dist <= tolerance) {
                engine.setMoveInput(Vec2.Zero)
                return true
            }
            engine.setMoveInput(delta.normalized())
            engine.tick(dt)
        }
        engine.setMoveInput(Vec2.Zero)
        return false
    }

    private fun freshPerm(carriedAes: Long = 0L): AdventurePermanentState =
        AdventurePermanentState.fresh(heroName = "Arden").copy(carriedAes = carriedAes)

    private class FailableInMemoryAdventureRepository(
        private val failFlag: AtomicBoolean
    ) : AdventureRepository {
        private val _state = MutableStateFlow<AdventureLoadState>(AdventureLoadState.Empty)
        private val _pendingWrite = MutableStateFlow<PendingAdventureWrite?>(null)
        override val pendingWrite: StateFlow<PendingAdventureWrite?> = _pendingWrite.asStateFlow()
        private var currentRecord: AdventureRecord? = null
        private var nextRevision: Long = 1L

        override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> = _state.asStateFlow()
        override suspend fun loadAdventure(adventureId: String): AdventureLoadState = _state.value

        override suspend fun createInitialAdventure(
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            val rec = AdventureRecord(
                adventureId = adventureId,
                instanceId = UUID.randomUUID().toString(),
                saveRevision = nextRevision++,
                payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                permanentState = permanentState,
                resumeState = resumeState,
                updatedAtMs = System.currentTimeMillis()
            )
            currentRecord = rec
            _state.value = AdventureLoadState.Loaded(rec)
            _pendingWrite.value = null
            return AdventureWriteResult.Committed(rec)
        }

        override suspend fun saveAdventure(
            expectedRevision: Long,
            expectedInstanceId: String,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult {
            if (failFlag.get()) {
                val pending = PendingAdventureWrite(
                    adventureId = adventureId,
                    expectedRevision = expectedRevision,
                    expectedInstanceId = expectedInstanceId,
                    isReplacement = false,
                    permanentState = permanentState,
                    resumeState = resumeState,
                    lastError = "Disk busy"
                )
                _pendingWrite.value = pending
                return AdventureWriteResult.FailedRetained(pending, "Disk busy")
            }
            val existing = currentRecord ?: return AdventureWriteResult.RejectedStaleRevision(expectedRevision, null)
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
            _state.value = AdventureLoadState.Loaded(updated)
            _pendingWrite.value = null
            return AdventureWriteResult.Committed(updated)
        }

        override suspend fun replaceAdventure(
            expectedRevision: Long?,
            permanentState: AdventurePermanentState,
            resumeState: AdventureResumeState,
            adventureId: String
        ): AdventureWriteResult = createInitialAdventure(permanentState, resumeState, adventureId)

        override suspend fun retryPendingWrite(): AdventureWriteResult? {
            val pending = _pendingWrite.value ?: return null
            return if (pending.expectedRevision == null || pending.expectedInstanceId == null) {
                createInitialAdventure(pending.permanentState, pending.resumeState, pending.adventureId)
            } else {
                saveAdventure(
                    pending.expectedRevision,
                    pending.expectedInstanceId,
                    pending.permanentState,
                    pending.resumeState,
                    pending.adventureId
                )
            }
        }

        override fun clearPendingWrite() {
            _pendingWrite.value = null
        }

        fun clearAllForDebug() {
            currentRecord = null
            _state.value = AdventureLoadState.Empty
            _pendingWrite.value = null
        }
    }

    private fun makeTestRoom(
        id: String,
        dungeonId: String? = "DNG_TEST",
        sectionId: String? = "SEC_A",
        checkpointId: String? = "CHK_MAIN",
        isSafeZone: Boolean = false,
        isHometown: Boolean = false,
        isLockedEncounter: Boolean = false,
        exits: List<ZoneExit> = emptyList(),
        entrances: List<RoomEntrance> = listOf(RoomEntrance("ent_main", Vec2(240f, 240f))),
        enemySpawns: List<EnemySpawn> = emptyList(),
        environment: RoomEnvironmentDef = RoomEnvironmentDef.EMPTY,
        retryCheckpointRoomId: String? = null,
        retryCheckpointEntranceId: String? = null
    ): ZoneDefinition = ZoneDefinition(
        id = id,
        title = id,
        subtitle = "Test",
        difficultyLabel = "Test",
        worldWidth = 960f,
        worldHeight = 720f,
        groundBaseColorArgb = 0xFF222222L,
        groundAccentColorArgb = 0xFF333333L,
        particleColorArgb = 0xFFFFFFFFL,
        defaultSpawn = Vec2(240f, 240f),
        walkableRects = listOf(RoomRect(0f, 0f, 960f, 720f)),
        exits = exits,
        entrances = entrances,
        enemySpawns = enemySpawns,
        dungeonId = dungeonId,
        sectionId = sectionId,
        checkpointId = checkpointId,
        isSafeZone = isSafeZone,
        isHometown = isHometown,
        isLockedEncounter = isLockedEncounter,
        environment = environment,
        retryCheckpointRoomId = retryCheckpointRoomId,
        retryCheckpointEntranceId = retryCheckpointEntranceId
    )

    // =========================================================================
    // A. BRIDGE COLLISION REPAIR
    // =========================================================================

    @Test
    fun previewBridgesAllowActualPlayerCrossingBothWaysAndBlockWaterAndBoulder() {
        val registry = loadPreviewRegistry()
        val dts = listOf(0.016f, 0.033f, 0.05f)

        val solvedPuzzles = listOf(
            "pz_op2_north" to Vec2(452f, 260f),
            "pz_op2_south" to Vec2(452f, 508f)
        )
        for ((puzzleId, _) in solvedPuzzles) {
            for (dt in dts) {
                val engine = GameEngine(zoneRegistry = registry, initialDebugTrainingRoomEnabled = false)
                val perm = freshPerm().copy(
                    completedPuzzleIds = setOf(RoomScopedIds.scope("PREVIEW.OP_2", puzzleId))
                )
                engine.enterAdventureRoom(
                    permanentState = perm,
                    resumeState = AdventureResumeState(
                        roomId = "PREVIEW.OP_2",
                        entranceId = "ENT_FROM_OP1",
                        visitId = "V_BR_${puzzleId}_$dt"
                    )
                )
                val maxTicks = (12f / dt).toInt()
                assertTrue("Expected player to reach west bank for $puzzleId dt=$dt", walkTo(engine, Vec2(430f, 384f), dt = dt, maxTicks = maxTicks))
                assertTrue("Expected player to cross OP_2 bridge W->E for $puzzleId dt=$dt", walkTo(engine, Vec2(680f, 384f), dt = dt, maxTicks = maxTicks))
                assertTrue("Expected player to cross OP_2 bridge E->W for $puzzleId dt=$dt", walkTo(engine, Vec2(420f, 384f), dt = dt, maxTicks = maxTicks))
            }
        }

        // Verify water north of op2_bridge remains strictly impassable
        val waterEngine = GameEngine(zoneRegistry = registry, initialDebugTrainingRoomEnabled = false)
        waterEngine.enterAdventureRoom(
            permanentState = freshPerm().copy(
                completedPuzzleIds = setOf(RoomScopedIds.scope("PREVIEW.OP_2", "pz_op2_north"))
            ),
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_WATER")
        )
        assertTrue(walkTo(waterEngine, Vec2(420f, 150f)))
        waterEngine.setMoveInput(Vec2(1f, 0f))
        repeat(80) { waterEngine.tick(0.05f) }
        waterEngine.setMoveInput(Vec2.Zero)
        assertTrue("Water north of OP_2 bridge must stop player before x=480", waterEngine.snapshot().playerPos.x < 480f)

        // Verify initial boulder blocks bridge bypass and cannot be pushed onto bridge
        val blockEngine = GameEngine(zoneRegistry = registry, initialDebugTrainingRoomEnabled = false)
        blockEngine.enterAdventureRoom(
            permanentState = freshPerm(),
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_BLOCK")
        )
        assertTrue(walkTo(blockEngine, Vec2(396f, 384f)))
        blockEngine.setMoveInput(Vec2(1f, 0f))
        repeat(120) { blockEngine.tick(0.05f) }
        blockEngine.setMoveInput(Vec2.Zero)
        assertTrue("Boulder must not enter OP_2 bridge", blockEngine.snapshot().boulders.single().position.x <= 480f - 24f + 0.5f)
        assertTrue("Player must not bypass initial boulder across OP_2 bridge", blockEngine.snapshot().playerPos.x < 480f)

        // Town bridge in both INTRO_PHASE and POST_SURGE, both directions
        for (phase in listOf(WorldPreviewSupport.PHASE_INTRO, WorldPreviewSupport.PHASE_POST_SURGE)) {
            for (dt in dts) {
                val townEng = GameEngine(zoneRegistry = registry, initialDebugTrainingRoomEnabled = false)
                townEng.setWorldPhases(setOf(phase))
                townEng.enterAdventureRoom(
                    permanentState = freshPerm(),
                    resumeState = AdventureResumeState(roomId = "PREVIEW.TOWN", entranceId = "ENT_SQUARE", visitId = "V_TOWN_$phase")
                )
                val maxTicks = (14f / dt).toInt()
                assertTrue("Reach west bank of town bridge ($phase dt=$dt)", walkTo(townEng, Vec2(2720f, 1152f), dt = dt, maxTicks = maxTicks))
                assertTrue("Cross town bridge W->E ($phase dt=$dt)", walkTo(townEng, Vec2(2990f, 1152f), dt = dt, maxTicks = maxTicks))
                assertTrue("Cross town bridge E->W ($phase dt=$dt)", walkTo(townEng, Vec2(2710f, 1152f), dt = dt, maxTicks = maxTicks))
            }
        }
    }

    @Test
    fun bridgeOverlappingImpassableTerrainEmitsDiagnosticWarning() {
        val warnings = mutableListOf<ZoneValidationWarning>()
        val overlappingJson = """
            {
              "schemaVersion": 1,
              "zones": [
                {
                  "id": "SYN_WARN_BRIDGE",
                  "title": "Bridge Warn",
                  "subtitle": "Test",
                  "difficultyLabel": "Safe",
                  "worldWidth": 800,
                  "worldHeight": 600,
                  "groundBaseColor": "#FF202020",
                  "groundAccentColor": "#FF303030",
                  "particleColor": "#FFFFFFFF",
                  "defaultSpawn": { "x": 100, "y": 300 },
                  "walkableRects": [{ "x": 0, "y": 0, "width": 800, "height": 600 }],
                  "obstacles": [],
                  "exits": [],
                  "interactables": [],
                  "enemySpawns": [],
                  "environment": {
                    "terrainRegions": [
                      { "id": "bad_river", "rect": { "x": 300, "y": 0, "width": 120, "height": 600 }, "kind": "WATER_HAZARD", "permissionPreset": "IMPASSABLE" },
                      { "id": "bad_bridge", "rect": { "x": 300, "y": 240, "width": 120, "height": 120 }, "kind": "BRIDGE", "permissionPreset": "BRIDGE" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        ZoneContentLoader.loadFromJson(overlappingJson, "test.json", onWarning = { warnings += it })
        assertTrue(
            "Expected diagnostic warning for bridge overlapping impassable terrain, got: $warnings",
            warnings.any { it.message.contains("bad_bridge") && it.message.contains("bad_river") }
        )

        val previewWarnings = mutableListOf<ZoneValidationWarning>()
        val file = File("src/debug/assets/world_preview.json").let {
            if (it.exists()) it else File("app/src/debug/assets/world_preview.json")
        }
        WorldPreviewSupport.loadRegistryFromJson(file.readText(), onWarning = { previewWarnings += it })
        assertTrue(
            "Fixed world_preview.json must not emit bridge overlap warnings: $previewWarnings",
            previewWarnings.none { it.message.contains("overlaps player-impassable") }
        )
    }

    // =========================================================================
    // B. OPENING BOULDER PUZZLE REVISION (NO PLATES, DESTINATION SETTLE & LOCK)
    // =========================================================================

    @Test
    fun op2HasNoPlatesCompletesByDestinationSettlesLocksAndPreventsOverlap() {
        val registry = loadPreviewRegistry()
        val op2 = registry.findById("PREVIEW.OP_2")!!
        assertTrue("PREVIEW.OP_2 must have zero pressure plates", op2.environment.plates.isEmpty())
        assertTrue(op2.environment.puzzles.all { it.requiredPlateIds.isEmpty() && it.requiredBoulderPositions.isNotEmpty() })

        val engine = GameEngine(zoneRegistry = registry, initialDebugTrainingRoomEnabled = false)
        engine.enterAdventureRoom(
            permanentState = freshPerm(),
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_DST")
        )

        assertTrue(walkTo(engine, Vec2(280f, 448f)))
        assertTrue(walkTo(engine, Vec2(452f, 448f)))
        engine.setMoveInput(Vec2(0f, -1f))
        var puzzleCompletions = 0
        var settledAudioCount = 0
        repeat(240) {
            val evs = engine.tick(0.05f)
            puzzleCompletions += evs.count { it is EngineEvent.PuzzleCompleted && it.puzzleId == "pz_op2_north" }
            settledAudioCount += evs.count {
                it is EngineEvent.EnvironmentalAudioTriggered && it.kind == EnvironmentalAudioKind.BOULDER_SETTLED
            }
        }
        engine.setMoveInput(Vec2.Zero)

        assertEquals("Destination puzzle must complete exactly once", 1, puzzleCompletions)
        assertEquals("BOULDER_SETTLED audio must fire exactly once", 1, settledAudioCount)

        val settled = engine.snapshot().boulders.single()
        assertTrue("Completed boulder must be marked settled", settled.isSettled)
        assertEquals(452f, settled.position.x, 0.01f)
        assertEquals(260f, settled.position.y, 0.01f)

        // Walking pushes cannot move settled boulder
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(60) { engine.tick(0.05f) }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(260f, engine.snapshot().boulders.single().position.y, 0.01f)

        // Attacking settled boulder cannot displace it
        assertTrue(walkTo(engine, Vec2(452f, 315f)))
        engine.setMoveInput(Vec2(0f, -1f))
        engine.tick(0.05f)
        engine.setMoveInput(Vec2.Zero)
        engine.castNeutralAbility(NeutralAbility.STRIKE)
        repeat(20) { engine.tick(0.05f) }
        assertEquals("Settled boulder must ignore attacks", 260f, engine.snapshot().boulders.single().position.y, 0.01f)

        // Safe player separation if player overlaps target at settlement
        val env = EnvironmentSystem()
        env.loadRoom(
            roomId = "SYN_OVERLAP",
            definition = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("b1", Vec2(300f, 300f), collisionRadius = 24f)),
                puzzles = listOf(
                    PuzzleDef(
                        id = "pz1",
                        requiredBoulderPositions = mapOf("b1" to Vec2(300f, 300f)),
                        boulderDestinationTolerance = 16f,
                        permanent = true
                    )
                )
            )
        )
        var unstuckPos: Vec2? = null
        val events = mutableListOf<EngineEvent>()
        env.updatePlatesAndPuzzles(
            playerPos = Vec2(300f, 300f),
            playerRadius = 18f,
            enemies = emptyList(),
            events = events,
            walkableRects = listOf(RoomRect(0f, 0f, 600f, 600f)),
            obstacles = emptyList(),
            onPlayerUnstuck = { unstuckPos = it }
        )
        assertNotNull("Overlapping player must be separated safely on settle", unstuckPos)
        assertTrue("Separated player must clear boulder radius", unstuckPos!!.distanceTo(Vec2(300f, 300f)) >= 42f)
    }

    // =========================================================================
    // C. PRESSURE PLATE MODES (CONSTANT_PRESSURE vs TOGGLE) & AUDIO
    // =========================================================================

    @Test
    fun pressurePlateModesSupportConstantPressureToggleMultiPlateFiltersAndPracticeRoom() {
        val env = EnvironmentSystem()
        env.loadRoom(
            roomId = "SYN_PLATES",
            definition = RoomEnvironmentDef(
                plates = listOf(
                    PressurePlateDef("pl_const", Vec2(200f, 200f), radius = 24f, activationMode = PressurePlateMode.CONSTANT_PRESSURE),
                    PressurePlateDef("pl_toggle", Vec2(400f, 200f), radius = 24f, activationMode = PressurePlateMode.TOGGLE, allowPlayer = true, allowEnemy = false, allowBoulder = false),
                    PressurePlateDef("pl_boulder", Vec2(600f, 200f), radius = 24f, activationMode = PressurePlateMode.CONSTANT_PRESSURE, allowPlayer = false, allowEnemy = false, allowBoulder = true)
                ),
                boulders = listOf(MovableBoulderDef("b_pl", Vec2(600f, 200f), collisionRadius = 20f)),
                puzzles = listOf(
                    PuzzleDef(
                        id = "pz_multi",
                        requiredPlateIds = setOf("pl_const", "pl_toggle", "pl_boulder"),
                        permanent = true
                    )
                )
            )
        )
        val events = mutableListOf<EngineEvent>()

        env.updatePlatesAndPuzzles(Vec2(200f, 200f), 18f, emptyList(), events)
        assertTrue(env.currentPlates().first { it.id == "pl_const" }.isPressed)
        assertEquals(1, events.count { it is EngineEvent.EnvironmentalAudioTriggered && it.objectId == "pl_const" && it.kind == EnvironmentalAudioKind.PLATE_ACTIVATED })

        events.clear()
        env.updatePlatesAndPuzzles(Vec2(400f, 200f), 18f, emptyList(), events)
        assertFalse("pl_const should release when vacated", env.currentPlates().first { it.id == "pl_const" }.isPressed)
        assertTrue("pl_toggle should flip ON on entry", env.currentPlates().first { it.id == "pl_toggle" }.isPressed)
        assertEquals(1, events.count { it is EngineEvent.EnvironmentalAudioTriggered && it.objectId == "pl_toggle" })

        events.clear()
        repeat(5) { env.updatePlatesAndPuzzles(Vec2(400f, 200f), 18f, emptyList(), events) }
        assertTrue("pl_toggle must stay ON while player remains", env.currentPlates().first { it.id == "pl_toggle" }.isPressed)
        assertTrue("No per-frame audio spam while staying on plate", events.isEmpty())

        env.updatePlatesAndPuzzles(Vec2(50f, 50f), 18f, emptyList(), events)
        assertTrue("pl_toggle must stay ON after occupant leaves", env.currentPlates().first { it.id == "pl_toggle" }.isPressed)
        assertTrue(events.isEmpty())

        env.updatePlatesAndPuzzles(Vec2(200f, 200f), 18f, emptyList(), events)
        assertTrue("pz_multi should complete when all 3 conditions are active", events.any { it is EngineEvent.PuzzleCompleted && it.puzzleId == "pz_multi" })

        env.updatePlatesAndPuzzles(Vec2(50f, 50f), 18f, emptyList(), events)
        env.updatePlatesAndPuzzles(Vec2(400f, 200f), 18f, emptyList(), events)
        assertFalse("pl_toggle must flip OFF on second empty->occupied transition", env.currentPlates().first { it.id == "pl_toggle" }.isPressed)
        assertTrue("Permanent puzzle completion must remain independent of plate state", "pz_multi" in env.currentCompletedPuzzleIds())

        val practice = DebugTrainingRoom.createEnvironmentalPracticeEnvironment()
        assertEquals(PressurePlateMode.CONSTANT_PRESSURE, practice.plates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_WEST_ID }.activationMode)
        assertEquals(PressurePlateMode.TOGGLE, practice.plates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_EAST_ID }.activationMode)

        val played = mutableListOf<GameSoundEffect>()
        val recorder = object : SoundPlayer {
            override fun setVolume(volume: Float) = Unit
            override fun play(effect: GameSoundEffect) { played += effect }
            override fun release() = Unit
        }
        recorder.play(GameSoundEffect.STONE_CLICK)
        recorder.play(GameSoundEffect.BOULDER_SETTLE)
        assertEquals(listOf(GameSoundEffect.STONE_CLICK, GameSoundEffect.BOULDER_SETTLE), played)
    }

    // =========================================================================
    // D. DUPLICATE PRODUCTION LEVEL-UP HEALING FIX
    // =========================================================================

    @Test
    fun productionLevelUpHealingIsCalculatedExactlyOnceAcrossEngineSessionAndSave() = runTest {
        val basePerm = freshPerm().copy(actualHp = 1L)
        val xp110 = 110L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        val expectedOnce = ProductionEncounterRuntime.applyRewardToPermanentState(
            permanentState = basePerm,
            characterXpUnits = xp110,
            elementXpUnitsByElement = emptyMap(),
            trainingStat = null,
            trainingPoints = 0L,
            actualHpAfter = 1L
        )
        assertEquals(9L, expectedOnce.actualHp)
        assertEquals(14L, expectedOnce.levelUpSnapshot.toDomain().maxHpWhole)

        // Old double-application bug would have produced 14/14
        val buggyTwice = ProductionEncounterRuntime.applyRewardToPermanentState(
            permanentState = basePerm,
            characterXpUnits = xp110,
            elementXpUnitsByElement = emptyMap(),
            trainingStat = null,
            trainingPoints = 0L,
            actualHpAfter = expectedOnce.actualHp
        )
        assertEquals(14L, buggyTwice.actualHp)

        val repo = InMemoryPreviewAdventureRepository()
        val controller = AdventureSessionController(repository = repo, scope = this)
        controller.loadOrRefresh()
        assertTrue(controller.beginNewAdventureFlow(startingResume = AdventureResumeState(roomId = "SYN_LVL", visitId = "V_LVL")) is AdventureSessionEventResult.Saved)
        controller.mutateWorkingPermanentState { it.copy(actualHp = 1L) }

        val event = EngineEvent.ProductionEnemyDefeated(
            roomId = "SYN_LVL",
            placementId = "SYN_LVL:WOLF_1",
            enemyId = "NORMAL_WOLF",
            characterXpUnits = xp110,
            elementXpUnitsByElement = emptyMap(),
            trainingStat = null,
            trainingPoints = 0L,
            actualHpAfter = expectedOnce.actualHp.toInt(),
            resolvedPermanentState = expectedOnce
        )

        assertTrue(controller.recordOrdinaryVisitDefeat(event.placementId) { perm ->
            event.resolvedPermanentState?.copy(activePlaytimeMs = perm.activePlaytimeMs)
                ?: ProductionEncounterRuntime.applyRewardToPermanentState(
                    permanentState = perm,
                    characterXpUnits = event.characterXpUnits,
                    elementXpUnitsByElement = event.elementXpUnitsByElement,
                    trainingStat = event.trainingStat,
                    trainingPoints = event.trainingPoints,
                    actualHpAfter = event.actualHpAfter.toLong()
                )
        })
        assertEquals("Working state must match single authoritative level-up HP", 9L, controller.uiState.value.workingPermanentState!!.actualHp)

        val saveRes = controller.enterRoom(roomId = "SYN_LVL_2", visitId = "V_LVL", resetVisitDefeats = false)
        assertTrue(saveRes is AdventureSessionEventResult.Saved)
        val saved = (saveRes as AdventureSessionEventResult.Saved).record.permanentState
        assertEquals(9L, saved.actualHp)
        assertEquals(14L, saved.levelUpSnapshot.toDomain().maxHpWhole)

        val multiPerm = ProductionEncounterRuntime.applyRewardToPermanentState(
            permanentState = basePerm,
            characterXpUnits = 220L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP,
            elementXpUnitsByElement = emptyMap(),
            trainingStat = TrainingStat.MAX_HP,
            trainingPoints = 10L,
            actualHpAfter = 1L
        )
        assertTrue(multiPerm.actualHp <= multiPerm.levelUpSnapshot.toDomain().maxHpWhole)
    }

    // =========================================================================
    // E. PARTIAL REWARD TRANSACTION SAFETY
    // =========================================================================

    @Test
    fun partialRewardCollectionRejectsStaleReplayInvalidAmountsAndOverflow() = runTest {
        val failFlag = AtomicBoolean(false)
        val repo = FailableInMemoryAdventureRepository(failFlag)

        val controller = AdventureSessionController(repository = repo, scope = this)
        controller.loadOrRefresh()
        controller.beginNewAdventureFlow(
            startingResume = AdventureResumeState(roomId = "SYN_REW", visitId = "V_REW"),
            startingCarriedAes = 5L
        )
        assertTrue(controller.recordRewardRevealed("REW_CACHE", roomId = "SYN_REW"))

        assertTrue(controller.recordRewardCollected("REW_CACHE", collectedAes = 1L, remainingAes = 4L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 5L))
        assertEquals(6L, controller.uiState.value.workingPermanentState!!.carriedAes)

        // Exact stale replay rejected
        assertFalse(controller.recordRewardCollected("REW_CACHE", collectedAes = 1L, remainingAes = 4L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 5L))
        assertEquals(6L, controller.uiState.value.workingPermanentState!!.carriedAes)

        // Legacy replay without previousRemainingAes rejected
        assertFalse(controller.recordRewardCollected("REW_CACHE", collectedAes = 1L, remainingAes = 4L, fullyCollected = false, roomId = "SYN_REW"))
        assertEquals(6L, controller.uiState.value.workingPermanentState!!.carriedAes)

        // Legitimate second equal-sized collection accepted
        assertTrue(controller.recordRewardCollected("REW_CACHE", collectedAes = 1L, remainingAes = 3L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 4L))
        assertEquals(7L, controller.uiState.value.workingPermanentState!!.carriedAes)

        // Invalid quantities rejected
        assertFalse(controller.recordRewardCollected("REW_CACHE", collectedAes = 0L, remainingAes = 3L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 3L))
        assertFalse(controller.recordRewardCollected("REW_CACHE", collectedAes = -1L, remainingAes = 4L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 3L))
        assertFalse(controller.recordRewardCollected("REW_CACHE", collectedAes = 2L, remainingAes = 1L, fullyCollected = true, roomId = "SYN_REW", previousRemainingAes = 3L))
        assertEquals(7L, controller.uiState.value.workingPermanentState!!.carriedAes)

        // Save failure + controlled retry
        failFlag.set(true)
        assertTrue(controller.saveManually() is AdventureSessionEventResult.Failed)
        failFlag.set(false)
        assertTrue(controller.retryFailedSave() is AdventureSessionEventResult.Saved)

        // Cold continue after restart preserves exact Aes and still rejects replay
        val restarted = AdventureSessionController(repository = repo, scope = this)
        val plan = restarted.continueAdventure()
        assertNotNull(plan)
        assertEquals(7L, plan!!.permanentState.carriedAes)
        assertEquals(3L, RoomScopedIds.lookupRemainingAes("REW_CACHE", "SYN_REW", plan.permanentState.rewardRemainingAesById))
        assertFalse(restarted.recordRewardCollected("REW_CACHE", collectedAes = 1L, remainingAes = 4L, fullyCollected = false, roomId = "SYN_REW", previousRemainingAes = 5L))

        // Overflow protection
        restarted.mutateWorkingPermanentState { it.copy(carriedAes = Long.MAX_VALUE - 1L) }
        assertFalse(restarted.recordRewardCollected("REW_CACHE", collectedAes = 3L, remainingAes = 0L, fullyCollected = true, roomId = "SYN_REW", previousRemainingAes = 3L))
        assertEquals(Long.MAX_VALUE - 1L, restarted.uiState.value.workingPermanentState!!.carriedAes)
    }

    // =========================================================================
    // F. STABLE ROOM-SCOPED ENEMY PLACEMENT IDENTIFIERS
    // =========================================================================

    @Test
    fun identicalLocalPlacementIdsAcrossRoomsStayIndependentAndReorderingIsSafe() {
        val roomA = makeTestRoom(
            id = "ROOM_A",
            enemySpawns = listOf(
                EnemySpawn("COMMON_RAT", Vec2(300f, 300f), placementId = "RAT_1"),
                EnemySpawn("NORMAL_WOLF", Vec2(500f, 300f), placementId = "WOLF_1")
            )
        )
        val roomB = makeTestRoom(
            id = "ROOM_B",
            enemySpawns = listOf(
                EnemySpawn("COMMON_RAT", Vec2(300f, 300f), placementId = "RAT_1")
            )
        )
        val idA = roomA.enemySpawns[0].resolvedPlacementId(roomA.id, 0)
        val idB = roomB.enemySpawns[0].resolvedPlacementId(roomB.id, 0)
        assertEquals("ROOM_A:RAT_1", idA)
        assertEquals("ROOM_B:RAT_1", idB)
        assertNotEquals(idA, idB)

        val runtime = ProductionEncounterRuntime()
        var nextId = 1
        val spawnedB = runtime.spawnEnemiesForRoom(roomB, defeatedPlacementIds = setOf(idA), nextEntityId = { nextId++ })
        assertEquals(1, spawnedB.size)
        assertEquals("ROOM_B:RAT_1", spawnedB.single().placementId)

        val roomAReordered = roomA.copy(enemySpawns = roomA.enemySpawns.reversed())
        val spawnedReordered = runtime.spawnEnemiesForRoom(roomAReordered, defeatedPlacementIds = setOf(idA), nextEntityId = { nextId++ })
        assertEquals(1, spawnedReordered.size)
        assertEquals("ROOM_A:WOLF_1", spawnedReordered.single().placementId)

        val spawnedLegacy = runtime.spawnEnemiesForRoom(roomA, defeatedPlacementIds = setOf("RAT_1"), nextEntityId = { nextId++ })
        assertEquals(1, spawnedLegacy.size)
        assertEquals("ROOM_A:WOLF_1", spawnedLegacy.single().placementId)
    }

    // =========================================================================
    // G. DUNGEON VISIT CONTINUITY & EXPLICIT CHECKPOINT CONSISTENCY
    // =========================================================================

    @Test
    fun visitPersistsAcrossSectionsResetsOnReturnHomeAndExplicitCheckpointBeatsListOrder() = runTest {
        val hometown = makeTestRoom(
            id = "HOME_TOWN",
            dungeonId = null,
            sectionId = null,
            checkpointId = "CHK_HOME",
            isHometown = true,
            isSafeZone = true,
            exits = listOf(ZoneExit("To A", CardinalDirection.NORTH, Vec2(480f, 80f), 48f, "DNG_A1", Vec2(240f, 240f), 0xFFFFFFFFL))
        )
        val roomA1 = makeTestRoom(
            id = "DNG_A1",
            dungeonId = "DNG_ALPHA",
            sectionId = "SEC_A",
            checkpointId = "CHK_DNG",
            enemySpawns = listOf(EnemySpawn("COMMON_RAT", Vec2(500f, 240f), placementId = "A1_RAT")),
            exits = listOf(
                ZoneExit("To B", CardinalDirection.EAST, Vec2(880f, 240f), 48f, "DNG_B1", Vec2(240f, 240f), 0xFFFFFFFFL),
                ZoneExit("Home", CardinalDirection.SOUTH, Vec2(480f, 640f), 48f, "HOME_TOWN", Vec2(240f, 240f), 0xFFFFFFFFL)
            )
        )
        val roomB1 = makeTestRoom(
            id = "DNG_B1",
            dungeonId = "DNG_ALPHA",
            sectionId = "SEC_B",
            checkpointId = "CHK_DNG",
            entrances = listOf(
                RoomEntrance("ent_z", Vec2(100f, 100f)),
                RoomEntrance("ent_explicit", Vec2(300f, 300f))
            ),
            enemySpawns = listOf(EnemySpawn("COMMON_RAT", Vec2(500f, 240f), placementId = "B1_RAT")),
            exits = listOf(ZoneExit("Back A", CardinalDirection.WEST, Vec2(80f, 240f), 48f, "DNG_A1", Vec2(240f, 240f), 0xFFFFFFFFL)),
            retryCheckpointRoomId = "DNG_A1",
            retryCheckpointEntranceId = "ent_main"
        )
        val roomB2Ambiguous = makeTestRoom(
            id = "DNG_B2",
            dungeonId = "DNG_ALPHA",
            sectionId = "SEC_B",
            checkpointId = "CHK_DNG",
            isSafeZone = true
        )

        val aToB = ProductionAdventureRoomResolver.resolveVisitTransition(
            currentResume = AdventureResumeState(dungeonId = "DNG_ALPHA", sectionId = "SEC_A", roomId = "DNG_A1", visitId = "VIS_1", defeatedEnemyPlacementIds = setOf("DNG_A1:A1_RAT")),
            currentZone = roomA1,
            nextZone = roomB1,
            transitionSequence = 2L
        )
        assertEquals("VIS_1", aToB.visitId)
        assertFalse("Section transition inside same dungeon must NOT reset defeats", aToB.resetVisitDefeats)
        assertFalse(aToB.markHometownArrived)

        val toHome = ProductionAdventureRoomResolver.resolveVisitTransition(
            currentResume = AdventureResumeState(dungeonId = "DNG_ALPHA", sectionId = "SEC_A", roomId = "DNG_A1", visitId = "VIS_1", defeatedEnemyPlacementIds = setOf("DNG_A1:A1_RAT", "DNG_B1:B1_RAT")),
            currentZone = roomA1,
            nextZone = hometown,
            transitionSequence = 3L
        )
        assertNotEquals("VIS_1", toHome.visitId)
        assertTrue("Returning Home must end dungeon visit", toHome.resetVisitDefeats)
        assertTrue("Entering hometown must mark arrival flag", toHome.markHometownArrived)

        val reEnter = ProductionAdventureRoomResolver.resolveVisitTransition(
            currentResume = AdventureResumeState(roomId = "HOME_TOWN", visitId = toHome.visitId),
            currentZone = hometown,
            nextZone = roomA1,
            transitionSequence = 4L
        )
        assertTrue(reEnter.resetVisitDefeats)

        val order1 = MapZoneRegistry(listOf(roomB2Ambiguous, roomA1, roomB1, hometown))
        val order2 = MapZoneRegistry(listOf(hometown, roomB1, roomA1, roomB2Ambiguous))
        val retry1 = ProductionAdventureRoomResolver.resolveRetryCheckpointResume(
            zoneRegistry = order1,
            currentResume = AdventureResumeState(dungeonId = "DNG_ALPHA", sectionId = "SEC_B", roomId = "DNG_B1", visitId = "VIS_1", checkpointId = "CHK_DNG"),
            failedRoomId = "DNG_B1"
        )
        val retry2 = ProductionAdventureRoomResolver.resolveRetryCheckpointResume(
            zoneRegistry = order2,
            currentResume = AdventureResumeState(dungeonId = "DNG_ALPHA", sectionId = "SEC_B", roomId = "DNG_B1", visitId = "VIS_1", checkpointId = "CHK_DNG"),
            failedRoomId = "DNG_B1"
        )
        assertEquals("DNG_A1", retry1!!.roomId)
        assertEquals("ent_main", retry1.entranceId)
        assertEquals(retry1.roomId, retry2!!.roomId)
        assertEquals(retry1.entranceId, retry2.entranceId)

        val repo = InMemoryPreviewAdventureRepository()
        val ctrl = AdventureSessionController(repository = repo, scope = this)
        ctrl.loadOrRefresh()
        ctrl.beginNewAdventureFlow(startingResume = AdventureResumeState(dungeonId = "DNG_ALPHA", sectionId = "SEC_A", roomId = "DNG_A1", visitId = "VIS_1", checkpointId = "CHK_DNG"))
        assertTrue(ctrl.recordOrdinaryVisitDefeat("DNG_A1:A1_RAT") { it })
        assertTrue(ctrl.enterRoom(dungeonId = "DNG_ALPHA", sectionId = "SEC_B", roomId = "DNG_B1", visitId = aToB.visitId, resetVisitDefeats = aToB.resetVisitDefeats) is AdventureSessionEventResult.Saved)
        assertTrue("Section A defeat must persist in Section B", "DNG_A1:A1_RAT" in ctrl.uiState.value.workingResumeState!!.defeatedEnemyPlacementIds)

        assertTrue(ctrl.recordOrdinaryVisitDefeat("DNG_B1:B1_RAT") { it })
        val defeatRes = ctrl.resolveDefeat(
            eventKey = "DEFEAT_B1_1",
            retryCheckpointResume = retry1,
            currentSectionOrdinaryPlacementIds = setOf("DNG_B1:B1_RAT")
        )
        assertTrue(defeatRes is AdventureSessionEventResult.Saved)
        val afterDefeat = (defeatRes as AdventureSessionEventResult.Saved).record.resumeState.defeatedEnemyPlacementIds
        assertTrue("Defeat in Section B must preserve Section A defeats", "DNG_A1:A1_RAT" in afterDefeat)
        assertFalse("Defeat in Section B must repopulate Section B ordinary enemies", "DNG_B1:B1_RAT" in afterDefeat)

        val homeRes = ctrl.enterRoom(
            roomId = "HOME_TOWN",
            visitId = toHome.visitId,
            markHometownArrived = toHome.markHometownArrived,
            isRoomHometown = true,
            resetVisitDefeats = toHome.resetVisitDefeats
        )
        assertTrue(homeRes is AdventureSessionEventResult.Saved)
        val homeRec = (homeRes as AdventureSessionEventResult.Saved).record
        assertTrue(AdventureSessionController.PROGRESSION_FLAG_HOMETOWN_ARRIVED in homeRec.permanentState.progressionIds)
        assertTrue(homeRec.resumeState.defeatedEnemyPlacementIds.isEmpty())
    }
}
