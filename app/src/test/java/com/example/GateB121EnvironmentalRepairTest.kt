package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.CardinalDirection
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.NeutralAbility
import com.example.game.environment.BreakableObjectDef
import com.example.game.environment.ContextualInteractKind
import com.example.game.environment.ContextualInteractTarget
import com.example.game.environment.EnvironmentConfig
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomEnvironmentDef
import com.example.ui.GameHud
import com.example.ui.theme.VeiledCompassTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-mdpi")
class GateB121EnvironmentalRepairTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val arenaRect = RoomRect(0f, 0f, 800f, 600f)

    private fun newTrainingEngine(): GameEngine = GameEngine(
        heroName = "Trainer",
        initialDebugTrainingRoomEnabled = true
    ).apply {
        enterStandaloneTrainingGrounds()
        selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
    }

    private fun walkToward(engine: GameEngine, target: Vec2, maxTicks: Int = 140) {
        repeat(maxTicks) {
            val pos = engine.snapshot().playerPos
            val dx = target.x - pos.x
            val dy = target.y - pos.y
            val dist = hypot(dx, dy)
            if (dist <= 6f) {
                engine.setMoveInput(Vec2.Zero)
                return
            }
            engine.setMoveInput(Vec2(dx / dist, dy / dist))
            engine.tick(0.05f)
        }
        engine.setMoveInput(Vec2.Zero)
    }

    @Test
    fun analogPush_scalesWithMagnitude_capsAt035_andRampsFrameRateIndependently() {
        assertEquals(0.35f, EnvironmentConfig.DEFAULT_PUSH_SPEED_FACTOR, 0.0001f)
        assertEquals(0.15f, EnvironmentConfig.DEFAULT_PUSH_ACCEL_DURATION_SEC, 0.0001f)

        // Frame-rate independence across 0.008s, 0.016s, 0.033s, 0.050s over total elapsed 0.40s.
        val dtValues = listOf(0.008f, 0.016f, 0.033f, 0.050f)
        val positionsAt040 = mutableListOf<Float>()
        for (dt in dtValues) {
            val env = EnvironmentSystem()
            env.loadRoom(
                "R_FPS_PUSH",
                RoomEnvironmentDef(boulders = listOf(MovableBoulderDef("b1", Vec2(200f, 300f), collisionRadius = 22f)))
            )
            var p = Vec2(160f, 300f)
            var elapsed = 0f
            val events = mutableListOf<EngineEvent>()
            while (elapsed < 0.40f - 1e-5f) {
                val step = minOf(dt, 0.40f - elapsed)
                p = env.movePlayerWithEnvironment(
                    playerPos = p,
                    playerRadius = 18f,
                    moveInput = Vec2(1f, 0f),
                    baseSpeed = 200f,
                    dt = step,
                    walkableRects = listOf(arenaRect),
                    obstacles = emptyList(),
                    enemies = emptyList(),
                    events = events
                )
                elapsed += step
            }
            positionsAt040 += env.currentBoulders().single().position.x
        }
        // Analytical total for 0.15s delay + 0.15s ramp (0.075s eff) + 0.10s steady = 0.175s * 200 * 0.35 = 12.25u
        val expected = 200f + 200f * 0.35f * (0.075f + 0.10f)
        positionsAt040.forEach { x ->
            assertTrue("Expected ~$expected, got $x", abs(x - expected) < 0.05f)
        }

        // Half analog magnitude pushes at exactly half speed of full analog magnitude.
        fun steadyDisplacement(mag: Float): Float {
            val env = EnvironmentSystem()
            env.loadRoom(
                "R_MAG",
                RoomEnvironmentDef(boulders = listOf(MovableBoulderDef("b1", Vec2(200f, 300f), collisionRadius = 22f)))
            )
            var p = Vec2(160f, 300f)
            val events = mutableListOf<EngineEvent>()
            repeat(10) {
                p = env.movePlayerWithEnvironment(
                    p, 18f, Vec2(mag, 0f), 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
                )
            }
            val startX = env.currentBoulders().single().position.x
            env.movePlayerWithEnvironment(
                p, 18f, Vec2(mag, 0f), 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
            )
            return env.currentBoulders().single().position.x - startX
        }
        val halfStep = steadyDisplacement(0.5f)
        val fullStep = steadyDisplacement(1.0f)
        assertEquals(200f * 0.35f * 0.05f, fullStep, 0.01f)
        assertEquals(fullStep * 0.5f, halfStep, 0.01f)
    }

    @Test
    fun engineRelease_clearsSustainedContactAndAccelerationRampImmediately() {
        val engine = newTrainingEngine()
        walkToward(engine, Vec2(335f, 520f))
        walkToward(engine, Vec2(335f, 370f))
        val before = engine.snapshot().boulders.single().position.x

        // Push east long enough to engage and accelerate past initial boulder X.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(15) { engine.tick(0.05f) }
        val pushed = engine.snapshot().boulders.single().position.x
        assertTrue("Expected boulder pushed east from $before, got $pushed", pushed > before + 10f)

        // Release joystick -> boulder must stop immediately and contact delay must reset.
        engine.setMoveInput(Vec2.Zero)
        repeat(3) { engine.tick(0.05f) }
        assertEquals(pushed, engine.snapshot().boulders.single().position.x, 0.001f)

        // Re-pressing east for 0.10s (< 0.15s delay) must NOT move boulder yet.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(2) { engine.tick(0.05f) }
        assertEquals(pushed, engine.snapshot().boulders.single().position.x, 0.001f)
    }

    @Test
    fun bridgeBypass_isImpossibleFromAnyApproachBeforePushingBoulder() {
        val attempts = listOf(
            // Direct north into boulder.
            listOf(Vec2(430f, 460f) to Vec2(0f, -1f)),
            // Sweep along west arena edge trying to slip around water.
            listOf(Vec2(100f, 520f) to Vec2(0f, -1f)),
            // Sweep along east arena edge trying to slip around water.
            listOf(Vec2(760f, 520f) to Vec2(0f, -1f)),
            // Diagonal NE slip toward bridge SW corner (382, 320).
            listOf(Vec2(320f, 440f) to Vec2(0.707f, -0.707f)),
            // Diagonal NW slip toward bridge SE corner (478, 320).
            listOf(Vec2(540f, 440f) to Vec2(-0.707f, -0.707f)),
            // Slide right along south water bank into boulder/corner.
            listOf(Vec2(280f, 355f) to Vec2(1f, -0.15f)),
            // Slide left along south water bank into boulder/corner.
            listOf(Vec2(580f, 355f) to Vec2(-1f, -0.15f))
        )

        for ((idx, route) in attempts.withIndex()) {
            val engine = newTrainingEngine()
            // Ensure boulder stays undisturbed while probing bypass paths.
            val startBoulder = engine.snapshot().boulders.single().position
            for ((startTarget, dir) in route) {
                walkToward(engine, startTarget)
                engine.setMoveInput(dir)
                repeat(40) { engine.tick(0.05f) }
                val pos = engine.snapshot().playerPos
                val boulderMoved = engine.snapshot().boulders.single().position.distanceTo(startBoulder) > 0.5f
                if (!boulderMoved) {
                    assertTrue(
                        "Attempt $idx bypassed boulder/water to pos=$pos without moving boulder",
                        pos.y >= 320f
                    )
                }
            }
        }

        // Pure geometric check: no legal player center crossing the south bank / bridge entrance line (y=320..338)
        // clears both water edges and the initial boulder circle simultaneously.
        val engine = newTrainingEngine()
        val boulder = engine.snapshot().boulders.single()
        val env = EnvironmentSystem().apply {
            loadRoom("CHECK", DebugTrainingRoom.createEnvironmentalPracticeEnvironment())
        }
        for (xi in 80..780 step 2) {
            for (yi in 320..338 step 2) {
                val pt = Vec2(xi.toFloat(), yi.toFloat())
                val permitted = env.isTerrainPermitted(pt, 18f, isPlayer = true)
                val clearBoulder = pt.distanceTo(boulder.position) >= 18f + boulder.collisionRadius - 0.01f
                assertFalse(
                    "Found illegal bypass point $pt clearing both water and boulder!",
                    permitted && clearBoulder
                )
            }
        }
    }

    @Test
    fun bothEastAndWestPushes_openBridgeRouteAndReachBothPressurePlates() {
        // Push WEST onto west plate -> bridge opens!
        val westEngine = newTrainingEngine()
        walkToward(westEngine, Vec2(525f, 520f))
        walkToward(westEngine, Vec2(525f, 370f))
        westEngine.setMoveInput(Vec2(-1f, 0f))
        repeat(80) { westEngine.tick(0.05f) }
        westEngine.setMoveInput(Vec2.Zero)
        assertTrue(westEngine.snapshot().pressurePlates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_WEST_ID }.isPressed)
        walkToward(westEngine, Vec2(430f, 360f))
        walkToward(westEngine, Vec2(430f, 200f))
        assertTrue("Expected player to cross bridge north after west push, got ${westEngine.snapshot().playerPos}", westEngine.snapshot().playerPos.y < 220f)

        // Push EAST onto east plate -> bridge opens!
        val eastEngine = newTrainingEngine()
        walkToward(eastEngine, Vec2(335f, 520f))
        walkToward(eastEngine, Vec2(335f, 370f))
        eastEngine.setMoveInput(Vec2(1f, 0f))
        repeat(80) { eastEngine.tick(0.05f) }
        eastEngine.setMoveInput(Vec2.Zero)
        assertTrue(eastEngine.snapshot().pressurePlates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_EAST_ID }.isPressed)
        walkToward(eastEngine, Vec2(430f, 360f))
        walkToward(eastEngine, Vec2(430f, 200f))
        assertTrue("Expected player to cross bridge north after east push, got ${eastEngine.snapshot().playerPos}", eastEngine.snapshot().playerPos.y < 220f)
    }

    @Test
    fun contextualReward_preservesWhenWalkingAway_blocksThroughWalls_andRejectsStaleOrDuplicateTaps() {
        val wallBetween = ObstacleRect(215f, 200f, 20f, 200f, ObstacleKind.CASTLE_WALL)
        val room = ZoneDefinition(
            id = "13.1.91",
            title = "Wall Reward Room",
            worldWidth = 500f,
            worldHeight = 500f,
            groundBaseColorArgb = 0xFF222222,
            groundAccentColorArgb = 0xFF333333,
            particleColorArgb = 0xFFFFFFFF,
            defaultSpawn = Vec2(195f, 300f),
            walkableRects = listOf(RoomRect(0f, 0f, 500f, 500f)),
            obstacles = listOf(wallBetween),
            entrances = listOf(RoomEntrance("ent_main", Vec2(195f, 300f))),
            environment = RoomEnvironmentDef(
                rewards = listOf(
                    RewardDef(id = "SECRET_AES_REWARD", position = Vec2(248f, 300f), radius = 24f, aesAmount = 99L)
                )
            )
        )
        val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(room)))
        engine.enterAdventureRoom(
            AdventurePermanentState.fresh("Hero"),
            AdventureResumeState(roomId = room.id, entranceId = "ent_main", visitId = "V1")
        )

        // Wall blocks both contextual button visibility and direct stale activation.
        assertNull(engine.snapshot().contextualInteract)
        val staleTarget = ContextualInteractTarget(
            kind = ContextualInteractKind.REWARD_PICKUP,
            id = "SECRET_AES_REWARD",
            label = "Pick Up",
            accentColorArgb = 0xFFFFD54FL
        )
        assertTrue(engine.triggerContextualInteract(staleTarget).isEmpty())
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)

        // Walk around the wall to unobstructed side (280, 300).
        walkToward(engine, Vec2(195f, 170f))
        walkToward(engine, Vec2(280f, 170f))
        walkToward(engine, Vec2(280f, 300f))
        val visible = engine.snapshot().contextualInteract
        assertNotNull(visible)
        assertEquals("Pick Up", visible!!.label)
        assertFalse(visible.label.contains("99"))
        assertFalse(visible.label.contains("SECRET", ignoreCase = true))

        // Walking away hides button while preserving revealed reward.
        walkToward(engine, Vec2(380f, 300f))
        assertNull(engine.snapshot().contextualInteract)
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)
        assertTrue(engine.triggerContextualInteract(visible).isEmpty())

        // Wrong target ID rejected even when standing near the reward.
        walkToward(engine, Vec2(280f, 300f))
        assertTrue(engine.triggerContextualInteract(visible.copy(id = "OTHER_REWARD")).isEmpty())

        // Rapid taps collect exactly once.
        val first = engine.triggerContextualInteract(visible).filterIsInstance<EngineEvent.RewardCollected>()
        val second = engine.triggerContextualInteract(visible).filterIsInstance<EngineEvent.RewardCollected>()
        val third = engine.triggerContextualInteract(visible).filterIsInstance<EngineEvent.RewardCollected>()
        assertEquals(1, first.size)
        assertEquals(99L, first.single().collectedAes)
        assertTrue(second.isEmpty())
        assertTrue(third.isEmpty())
        assertEquals(RewardLifecycleState.COLLECTED, engine.snapshot().rewards.single().lifecycle)
    }

    @Test
    fun contextualInteractHud_layoutExact_noPyramidShift_flickDownSafe_narrowAndLargeText() {
        val engine = newTrainingEngine()
        val hiddenFrame = engine.snapshot().copy(contextualInteract = null)
        val pickupFrame = engine.snapshot().copy(
            contextualInteract = ContextualInteractTarget(
                kind = ContextualInteractKind.REWARD_PICKUP,
                id = "REW_UI",
                label = "Pick Up",
                accentColorArgb = 0xFFFFD54FL
            )
        )
        var clickCount = 0
        var lastFlicked: Pair<ElementType, CombatKeyGesture>? = null
        val frameState = androidx.compose.runtime.mutableStateOf(hiddenFrame)
        val textScaleState = androidx.compose.runtime.mutableStateOf(1.0f)
        val boxWidthState = androidx.compose.runtime.mutableStateOf(412.dp)

        composeRule.setContent {
            VeiledCompassTheme {
                Box(modifier = Modifier.size(boxWidthState.value, 800.dp)) {
                    GameHud(
                        frame = frameState.value,
                        textScaleFactor = textScaleState.value,
                        onMoveInput = {},
                        onSelectElement = {},
                        onInteract = { clickCount++ },
                        onOpenMenu = {},
                        onContextualInteract = { clickCount++ },
                        onLiveAbilityActivate = { element, gesture ->
                            lastFlicked = element to gesture
                            true
                        }
                    )
                }
            }
        }

        // Hidden when unavailable.
        composeRule.onNodeWithTag("interact_button").assertDoesNotExist()
        val pyramidBefore = composeRule.onNodeWithTag("pyramid_spell_pad").getUnclippedBoundsInRoot()

        // Appear -> exact 178dp wide x 48dp tall, 6dp below pyramid, zero pyramid shift.
        frameState.value = pickupFrame
        composeRule.waitForIdle()
        val btn = composeRule.onNodeWithTag("interact_button").assertIsDisplayed()
        composeRule.onNodeWithText("Pick Up").assertIsDisplayed()
        val pyramidAfter = composeRule.onNodeWithTag("pyramid_spell_pad").getUnclippedBoundsInRoot()
        val btnBounds = btn.getUnclippedBoundsInRoot()

        assertEquals(pyramidBefore.top.value, pyramidAfter.top.value, 0.5f)
        assertEquals(pyramidBefore.bottom.value, pyramidAfter.bottom.value, 0.5f)
        assertEquals(178f, (btnBounds.right - btnBounds.left).value, 1.0f)
        assertEquals(48f, (btnBounds.bottom - btnBounds.top).value, 1.0f)
        assertEquals(6f, (btnBounds.top - pyramidAfter.bottom).value, 1.0f)

        // Flick-down starting on pyramid NEUTRAL key triggers flick without activating interact button.
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(0, clickCount)
        assertEquals(ElementType.NEUTRAL to CombatKeyGesture.FLICK_DOWN, lastFlicked)

        // Explicit button tap triggers callback.
        btn.performClick()
        assertEquals(1, clickCount)

        // Narrow display + large text stays visible and fits inside viewport.
        boxWidthState.value = 320.dp
        textScaleState.value = 1.3f
        composeRule.waitForIdle()
        val narrowBounds = composeRule.onNodeWithTag("interact_button").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Expected button right <= 320dp, got ${narrowBounds.right}", narrowBounds.right <= 320.dp)
        assertEquals(48f, (narrowBounds.bottom - narrowBounds.top).value, 1.0f)

        // Hidden during defeat overlay.
        frameState.value = pickupFrame.copy(isDefeatOverlayActive = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("interact_button").assertDoesNotExist()
    }

    @Test
    fun backtracking_syncsPermanentStateAcrossRooms_andRetryNeverDuplicatesAes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val failFlag = AtomicBoolean(false)
            val realRepo = RoomAdventureRepository(db)
            val pendingFlow = MutableStateFlow<PendingAdventureWrite?>(null)
            val repo = object : AdventureRepository {
                override val pendingWrite: StateFlow<PendingAdventureWrite?> = pendingFlow
                override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> =
                    realRepo.observeAdventure(adventureId)
                override suspend fun loadAdventure(adventureId: String): AdventureLoadState =
                    realRepo.loadAdventure(adventureId)
                override suspend fun createInitialAdventure(
                    permanentState: AdventurePermanentState,
                    resumeState: AdventureResumeState,
                    adventureId: String
                ): AdventureWriteResult = realRepo.createInitialAdventure(permanentState, resumeState, adventureId)
                override suspend fun saveAdventure(
                    expectedRevision: Long,
                    expectedInstanceId: String,
                    permanentState: AdventurePermanentState,
                    resumeState: AdventureResumeState,
                    adventureId: String
                ): AdventureWriteResult = if (failFlag.get()) {
                    val p = PendingAdventureWrite(
                        adventureId, expectedRevision, expectedInstanceId, false, permanentState, resumeState, "disk fail"
                    )
                    pendingFlow.value = p
                    AdventureWriteResult.FailedRetained(p, "disk fail")
                } else {
                    pendingFlow.value = null
                    realRepo.saveAdventure(expectedRevision, expectedInstanceId, permanentState, resumeState, adventureId)
                }
                override suspend fun replaceAdventure(
                    expectedRevision: Long?,
                    permanentState: AdventurePermanentState,
                    resumeState: AdventureResumeState,
                    adventureId: String
                ): AdventureWriteResult = realRepo.replaceAdventure(expectedRevision, permanentState, resumeState, adventureId)
                override suspend fun retryPendingWrite(): AdventureWriteResult? {
                    val p = pendingFlow.value ?: return null
                    if (failFlag.get()) return AdventureWriteResult.FailedRetained(p, "still failing")
                    val res = realRepo.saveAdventure(
                        p.expectedRevision ?: return null,
                        p.expectedInstanceId ?: return null,
                        p.permanentState,
                        p.resumeState,
                        p.adventureId
                    )
                    if (res is AdventureWriteResult.Committed) pendingFlow.value = null
                    return res
                }
                override fun clearPendingWrite() { pendingFlow.value = null }
            }

            val roomA = ZoneDefinition(
                id = "13.1.92",
                title = "Puzzle Room",
                worldWidth = 600f,
                worldHeight = 500f,
                groundBaseColorArgb = 0xFF222222,
                groundAccentColorArgb = 0xFF333333,
                particleColorArgb = 0xFFFFFFFF,
                defaultSpawn = Vec2(160f, 250f),
                walkableRects = listOf(RoomRect(0f, 0f, 600f, 500f)),
                entrances = listOf(
                    RoomEntrance("ent_start", Vec2(160f, 250f)),
                    RoomEntrance("ent_from_b", Vec2(500f, 250f))
                ),
                exits = listOf(
                    ZoneExit(
                        label = "Room B",
                        direction = CardinalDirection.EAST,
                        position = Vec2(560f, 250f),
                        radius = 36f,
                        targetZone = "13.1.93",
                        spawnPos = Vec2(100f, 250f),
                        accentColorArgb = 0xFFFFD54FL,
                        targetEntranceId = "ent_from_a"
                    )
                ),
                environment = RoomEnvironmentDef(
                    boulders = listOf(MovableBoulderDef("b_sync", Vec2(200f, 250f), completedPos = Vec2(320f, 250f), puzzleId = "PUZ_SYNC")),
                    plates = listOf(PressurePlateDef("P_SYNC", Vec2(160f, 250f), puzzleId = "PUZ_SYNC")),
                    puzzles = listOf(
                        PuzzleDef(
                            id = "PUZ_SYNC",
                            requiredPlateIds = setOf("P_SYNC"),
                            permanent = true,
                            completedBoulderPositions = mapOf("b_sync" to Vec2(320f, 250f)),
                            revealedRewardId = "REW_PUZ_SYNC"
                        )
                    ),
                    breakables = listOf(
                        BreakableObjectDef(
                            id = "BR_SYNC",
                            kind = EnvironmentalObjectKind.BREAKABLE_BRANCH,
                            position = Vec2(210f, 250f),
                            revealedRewardId = "REW_PARTIAL"
                        )
                    ),
                    rewards = listOf(
                        RewardDef(id = "REW_PUZ_SYNC", position = Vec2(160f, 250f), aesAmount = 10L, startsHidden = true, revealedByPuzzleId = "PUZ_SYNC"),
                        RewardDef(id = "REW_PARTIAL", position = Vec2(210f, 250f), aesAmount = 20L, startsHidden = true, revealedByBreakableId = "BR_SYNC")
                    )
                )
            )
            val roomB = ZoneDefinition(
                id = "13.1.93",
                title = "Adjacent Room",
                worldWidth = 500f,
                worldHeight = 500f,
                groundBaseColorArgb = 0xFF222222,
                groundAccentColorArgb = 0xFF333333,
                particleColorArgb = 0xFFFFFFFF,
                defaultSpawn = Vec2(100f, 250f),
                walkableRects = listOf(RoomRect(0f, 0f, 500f, 500f)),
                entrances = listOf(RoomEntrance("ent_from_a", Vec2(100f, 250f))),
                exits = listOf(
                    ZoneExit(
                        label = "Puzzle Room",
                        direction = CardinalDirection.WEST,
                        position = Vec2(40f, 250f),
                        radius = 36f,
                        targetZone = "13.1.92",
                        spawnPos = Vec2(500f, 250f),
                        accentColorArgb = 0xFFFFD54FL,
                        targetEntranceId = "ent_from_b"
                    )
                )
            )
            val registry = MapZoneRegistry(listOf(roomA, roomB))
            val controller = AdventureSessionController(repository = repo, scope = this)
            controller.loadOrRefresh()
            controller.beginNewAdventureFlow(
                "Hero",
                AdventureResumeState(roomId = roomA.id, entranceId = "ent_start", visitId = "V1")
            )
            val startingAes = controller.uiState.value.workingPermanentState!!.carriedAes

            val engine = GameEngine(zoneRegistry = registry)
            engine.enterAdventureRoom(
                controller.uiState.value.workingPermanentState!!,
                controller.uiState.value.workingResumeState!!
            )
            // First tick completes PUZ_SYNC (player spawned on P_SYNC) and reveals REW_PUZ_SYNC.
            val tickEvents = engine.tick(0.05f)
            assertTrue(tickEvents.any { it is EngineEvent.PuzzleCompleted && it.puzzleId == "PUZ_SYNC" })
            assertTrue(controller.recordPuzzleCompleted("PUZ_SYNC", "REW_PUZ_SYNC"))
            // Record a partial reward on REW_PARTIAL and collect REW_PUZ_SYNC explicitly.
            assertTrue(controller.recordRewardRevealed("REW_PARTIAL"))
            assertTrue(controller.recordRewardCollected("REW_PARTIAL", collectedAes = 7L, remainingAes = 13L, fullyCollected = false))
            val pickupEvents = engine.triggerContextualInteract(engine.snapshot().contextualInteract)
            val col = pickupEvents.filterIsInstance<EngineEvent.RewardCollected>().single()
            assertTrue(controller.recordRewardCollected(col.rewardId, col.collectedAes, col.remainingAes, true))

            // Synchronize permanent state into engine just like GameViewModel does.
            engine.syncAdventurePermanentState(controller.uiState.value.workingPermanentState!!)

            // Backtrack out to Room B and back into Room A without restarting the engine.
            engine.enterAdventureRoom(
                controller.uiState.value.workingPermanentState!!,
                AdventureResumeState(roomId = roomB.id, entranceId = "ent_from_a", visitId = "V2")
            )
            engine.enterAdventureRoom(
                controller.uiState.value.workingPermanentState!!,
                AdventureResumeState(roomId = roomA.id, entranceId = "ent_from_b", visitId = "V3")
            )
            val backtracked = engine.snapshot()
            assertEquals(Vec2(320f, 250f), backtracked.boulders.single().position)
            assertTrue(backtracked.pressurePlates.single().isPressed)
            assertEquals(RewardLifecycleState.COLLECTED, backtracked.rewards.first { it.id == "REW_PUZ_SYNC" }.lifecycle)
            val partialAfter = backtracked.rewards.first { it.id == "REW_PARTIAL" }
            assertEquals(RewardLifecycleState.PARTIALLY_COLLECTED, partialAfter.lifecycle)
            assertEquals(13L, partialAfter.remainingAes)

            // Failed save + controlled retry persists exact Aes with zero duplication.
            failFlag.set(true)
            assertTrue(controller.saveManually() is AdventureSessionEventResult.Failed)
            failFlag.set(false)
            assertTrue(controller.retryFailedSave() is AdventureSessionEventResult.Saved)

            val loaded = realRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(startingAes + 17L, loaded.record.permanentState.carriedAes)
            assertTrue("PUZ_SYNC" in loaded.record.permanentState.completedPuzzleIds)
            assertTrue("REW_PUZ_SYNC" in loaded.record.permanentState.collectedRewardIds)
            assertEquals(13L, loaded.record.permanentState.rewardRemainingAesById["REW_PARTIAL"])
        } finally {
            db.close()
        }
    }

    @Test
    fun trainingGrounds_environmentalPractice_neverMutatesProductionSave() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val realRepo = RoomAdventureRepository(db)
            val engine = newTrainingEngine()
            walkToward(engine, Vec2(335f, 520f))
            walkToward(engine, Vec2(335f, 370f))
            engine.setMoveInput(Vec2(1f, 0f))
            repeat(80) { engine.tick(0.05f) }
            engine.setMoveInput(Vec2.Zero)
            walkToward(engine, Vec2(430f, 340f))
            walkToward(engine, Vec2(430f, 195f))
            engine.setMoveInput(Vec2(0f, -1f))
            engine.tick(0.05f)
            engine.setMoveInput(Vec2.Zero)
            assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
            engine.tick(0.016f)
            walkToward(engine, Vec2(430f, 165f))
            val picked = engine.triggerContextualInteract(engine.snapshot().contextualInteract)
                .filterIsInstance<EngineEvent.RewardCollected>()
            assertEquals(1, picked.size)
            assertTrue(realRepo.loadAdventure() is AdventureLoadState.Empty)
        } finally {
            db.close()
        }
    }
}
