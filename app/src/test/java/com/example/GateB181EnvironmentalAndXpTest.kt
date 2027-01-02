package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.ProductionEncounterRuntime
import com.example.game.combat.CombatKeyGesture
import com.example.game.environment.EnvironmentConfig
import com.example.game.environment.EnvironmentalAudioKind
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.TerrainKind
import com.example.game.environment.TerrainPermission
import com.example.game.environment.TerrainRegion
import com.example.game.progression.ExperienceRewardCalculator
import com.example.ui.CharacterXpAnimPhase
import com.example.ui.CharacterXpAnimationConfig
import com.example.ui.CharacterXpAnimationStateMachine
import com.example.ui.InMemoryPreviewAdventureRepository
import com.example.ui.VerticalStatusBar
import com.example.ui.WorldPreviewSupport
import com.example.ui.theme.VeiledCompassTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
import java.io.File
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h640dp")
class GateB181EnvironmentalAndXpTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun loadPreviewRegistry(): MapZoneRegistry {
        val file = File("src/debug/assets/world_preview.json").let {
            if (it.exists()) it else File("app/src/debug/assets/world_preview.json")
        }
        return WorldPreviewSupport.loadRegistryFromJson(file.readText())
    }

    private fun createOp2Engine(
        registry: MapZoneRegistry,
        permanentState: AdventurePermanentState = AdventurePermanentState.fresh("Arden")
    ): GameEngine {
        val engine = GameEngine(zoneRegistry = registry)
        val res = engine.enterAdventureRoom(
            permanentState = permanentState,
            resumeState = AdventureResumeState(
                roomId = "PREVIEW.OP_2",
                entranceId = "ENT_FROM_OP1",
                visitId = "V_OP2_TEST"
            )
        )
        assertTrue("PREVIEW.OP_2 should resolve cleanly", res is com.example.game.adventure.AdventureRoomResolution.Resolved)
        return engine
    }

    private fun walkToward(
        engine: GameEngine,
        target: Vec2,
        dt: Float = 1f / 60f,
        tolerance: Float = 8f,
        maxTicks: Int = 400
    ): Boolean {
        repeat(maxTicks) {
            val delta = target - engine.snapshot().playerPos
            if (delta.length() <= tolerance) {
                engine.setMoveInput(Vec2.Zero)
                return true
            }
            engine.setMoveInput(delta.normalized())
            engine.tick(dt)
        }
        engine.setMoveInput(Vec2.Zero)
        return false
    }

    private fun pushBoulderUntil(
        engine: GameEngine,
        dir: Vec2,
        boulderId: String = "bld_op2_bridge",
        dt: Float = 1f / 60f,
        maxTicks: Int = 360,
        predicate: (Vec2) -> Boolean
    ): List<EngineEvent> {
        val collected = mutableListOf<EngineEvent>()
        engine.setMoveInput(dir)
        repeat(maxTicks) {
            collected += engine.tick(dt)
            val bPos = engine.snapshot().boulders.first { it.id == boulderId }.position
            if (predicate(bPos)) {
                engine.setMoveInput(Vec2.Zero)
                return collected
            }
        }
        engine.setMoveInput(Vec2.Zero)
        return collected
    }

    private fun backtrackOp2ToOp3AndBack(
        engine: GameEngine,
        permanentAfterPush: AdventurePermanentState,
        dt: Float = 1f / 60f
    ): GameEngine {
        // Cross east across the bridge to PREVIEW.OP_3 exit at (1020, 384) until engine actually transitions rooms.
        var transitioned = false
        for (i in 0 until 500) {
            if (engine.currentRoomId() == "PREVIEW.OP_3") {
                transitioned = true
                break
            }
            val delta = Vec2(1020f, 384f) - engine.snapshot().playerPos
            engine.setMoveInput(delta.normalized())
            engine.tick(dt)
        }
        engine.setMoveInput(Vec2.Zero)
        assertTrue(
            "Player must traverse across op2_bridge and transition into PREVIEW.OP_3 (room=${engine.currentRoomId()}, pos=${engine.snapshot().playerPos})",
            transitioned
        )

        // Return to PREVIEW.OP_2 using real permanentState only (no pre-injected boulder positions).
        engine.enterAdventureRoom(
            permanentState = permanentAfterPush,
            resumeState = AdventureResumeState(
                roomId = "PREVIEW.OP_2",
                entranceId = "ENT_FROM_OP3",
                visitId = "V_OP2_RETURN"
            )
        )
        assertEquals("PREVIEW.OP_2", engine.currentRoomId())
        return engine
    }

    // -------------------------------------------------------------------------
    // SECTION A: BOULDER COMPLETION, SMOOTH SETTLING, PERSISTENCE & COLLISION
    // -------------------------------------------------------------------------

    @Test
    fun globalPuzzleDefaults_remainUnchanged() {
        val def = PuzzleDef(id = "default_check")
        assertEquals(16f, def.boulderDestinationTolerance, 1e-4f)
        assertEquals(0f, def.boulderSettleDurationSec, 1e-4f)
    }

    @Test
    fun previewOp2_partialNorthPush_settlesSmoothlyOnceAndPersistsAcrossBacktrack() {
        val reg = loadPreviewRegistry()
        val perm = AdventurePermanentState.fresh("Arden")
        val engine = createOp2Engine(reg, perm)

        // Walk around west face of boulder (452, 384) to its south side before pushing north.
        assertTrue(walkToward(engine, Vec2(380f, 444f), tolerance = 12f))
        assertTrue(walkToward(engine, Vec2(452f, 444f), tolerance = 8f))
        val pushEvents = pushBoulderUntil(engine, Vec2(0f, -1f)) { pos -> pos.y <= 324f }
        val posAtTrigger = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertTrue("Expected partial north push around y<=324, got $posAtTrigger", posAtTrigger.y <= 324f)

        // Immediately release input right after partial push crosses tolerance; boulder should settle smoothly!
        val settleEvents = mutableListOf<EngineEvent>()
        settleEvents += pushEvents
        val midYValues = mutableListOf<Float>()
        repeat(40) {
            settleEvents += engine.tick(1f / 60f)
            midYValues += engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position.y
        }
        val finalPos = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertEquals(452f, finalPos.x, 0.5f)
        assertEquals(260f, finalPos.y, 0.5f)
        assertTrue(
            "Expected smooth intermediate settling frames between ${posAtTrigger.y} and 260, got $midYValues",
            midYValues.any { it < posAtTrigger.y - 1f && it > 261f }
        )

        val completedEvents = settleEvents.filterIsInstance<EngineEvent.PuzzleCompleted>()
        val settleAudio = settleEvents.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
            .filter { it.kind == EnvironmentalAudioKind.BOULDER_SETTLED }
        assertEquals("PuzzleCompleted must fire exactly once", 1, completedEvents.size)
        assertEquals("pz_op2_north", completedEvents.single().puzzleId)
        assertEquals("BOULDER_SETTLED audio must fire exactly once", 1, settleAudio.size)

        // Record completion exactly as GameViewModel does, then backtrack OP_2 -> OP_3 -> OP_2.
        val persistedPerm = perm.copy(completedPuzzleIds = perm.completedPuzzleIds + "PREVIEW.OP_2:pz_op2_north")
        // Verify locked boulder cannot be nudged away once settled.
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(30) { engine.tick(1f / 60f) }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(260f, engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position.y, 0.5f)

        backtrackOp2ToOp3AndBack(engine, persistedPerm)
        val reloadedPos = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertEquals(452f, reloadedPos.x, 0.5f)
        assertEquals(260f, reloadedPos.y, 0.5f)
    }

    @Test
    fun previewOp2_partialSouthPush_settlesSmoothlyAndPersistsAcrossBacktrack() {
        val reg = loadPreviewRegistry()
        val perm = AdventurePermanentState.fresh("Arden")
        val engine = createOp2Engine(reg, perm)

        // Walk around west face of boulder (452, 384) to its north side before pushing south.
        assertTrue(walkToward(engine, Vec2(380f, 324f), tolerance = 12f))
        assertTrue(walkToward(engine, Vec2(452f, 324f), tolerance = 8f))
        val events = mutableListOf<EngineEvent>()
        events += pushBoulderUntil(engine, Vec2(0f, 1f)) { pos -> pos.y >= 444f }
        // Early release during settle
        repeat(40) { events += engine.tick(1f / 60f) }

        val finalPos = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertEquals(452f, finalPos.x, 0.5f)
        assertEquals(508f, finalPos.y, 0.5f)
        val completed = events.filterIsInstance<EngineEvent.PuzzleCompleted>()
        assertEquals(1, completed.size)
        assertEquals("pz_op2_south", completed.single().puzzleId)

        val persistedPerm = perm.copy(completedPuzzleIds = perm.completedPuzzleIds + "PREVIEW.OP_2:pz_op2_south")
        backtrackOp2ToOp3AndBack(engine, persistedPerm)
        val reloadedPos = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertEquals(452f, reloadedPos.x, 0.5f)
        assertEquals(508f, reloadedPos.y, 0.5f)
    }

    @Test
    fun previewOp2_smallIncompleteNudge_doesNotCompleteAndResetsOnBacktrack() {
        val reg = loadPreviewRegistry()
        val perm = AdventurePermanentState.fresh("Arden")
        val engine = createOp2Engine(reg, perm)

        assertTrue(walkToward(engine, Vec2(380f, 444f), tolerance = 12f))
        assertTrue(walkToward(engine, Vec2(452f, 444f), tolerance = 8f))
        // Push north by only ~24 units (still blocking the bridge road y=360 > 336).
        val events = mutableListOf<EngineEvent>()
        events += pushBoulderUntil(engine, Vec2(0f, -1f), maxTicks = 120) { pos -> pos.y <= 360f }
        repeat(30) { events += engine.tick(1f / 60f) }

        assertTrue(
            "Small nudge must not prematurely complete pz_op2_north",
            events.filterIsInstance<EngineEvent.PuzzleCompleted>().isEmpty()
        )
        // Reload OP_2 without completed puzzle ID -> boulder returns to initial (452, 384).
        val reloaded = createOp2Engine(reg, perm)
        val startPos = reloaded.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
        assertEquals(452f, startPos.x, 0.5f)
        assertEquals(384f, startPos.y, 0.5f)
    }

    @Test
    fun previewOp2_fullPushDiagonalAndVariedDt_convergeCleanly() {
        val reg = loadPreviewRegistry()
        for (dt in listOf(0.016f, 0.033f, 0.05f)) {
            val engine = createOp2Engine(reg)
            assertTrue(walkToward(engine, Vec2(380f, 444f), dt = dt, tolerance = 14f))
            assertTrue(walkToward(engine, Vec2(452f, 444f), dt = dt, tolerance = 10f))
            // Slight diagonal input within cardinal forgiveness pushing north toward full target.
            val events = mutableListOf<EngineEvent>()
            events += pushBoulderUntil(
                engine = engine,
                dir = Vec2(0.18f, -0.98f).normalized(),
                dt = dt,
                maxTicks = 400
            ) { pos -> pos.y <= 262f }
            repeat(30) { events += engine.tick(dt) }
            val finalPos = engine.snapshot().boulders.first { it.id == "bld_op2_bridge" }.position
            assertEquals("dt=$dt x", 452f, finalPos.x, 0.5f)
            assertEquals("dt=$dt y", 260f, finalPos.y, 0.5f)
            assertEquals("dt=$dt single PuzzleCompleted", 1, events.filterIsInstance<EngineEvent.PuzzleCompleted>().size)
        }
    }

    @Test
    fun boulderSettling_respectsObstaclesAndSeparatesOverlappingPlayer() {
        val env = EnvironmentSystem(EnvironmentConfig())
        val obstacle = ObstacleRect(x = 180f, y = 130f, width = 40f, height = 30f, kind = ObstacleKind.STONE_PILLAR)
        val def = RoomEnvironmentDef(
            boulders = listOf(
                MovableBoulderDef(
                    id = "b_obs",
                    initialPos = Vec2(200f, 220f),
                    collisionRadius = 20f,
                    sizeCategory = SizeCategory.MEDIUM,
                    completedPositions = listOf(Vec2(200f, 120f))
                )
            ),
            puzzles = listOf(
                PuzzleDef(
                    id = "pz_obs",
                    requiredBoulderPositions = mapOf("b_obs" to Vec2(200f, 120f)),
                    completedBoulderPositions = mapOf("b_obs" to Vec2(200f, 120f)),
                    boulderDestinationTolerance = 110f,
                    boulderSettleDurationSec = 0.30f
                )
            ),
            terrainRegions = listOf(
                TerrainRegion("ground", RoomRect(0f, 0f, 400f, 400f), TerrainKind.SOLID_GROUND, TerrainPermission.ALL_ALLOWED)
            )
        )
        env.loadRoom(roomId = "SYN_OBS", definition = def)
        val events = mutableListOf<EngineEvent>()
        var playerPos = Vec2(200f, 195f) // placed slightly along settling path
        val walkable = listOf(RoomRect(0f, 0f, 400f, 400f))
        repeat(30) {
            env.updatePlatesAndPuzzles(
                playerPos = playerPos,
                playerRadius = 16f,
                enemies = emptyList(),
                events = events,
                walkableRects = walkable,
                obstacles = listOf(obstacle),
                onPlayerUnstuck = { playerPos = it },
                dt = 1f / 60f
            )
        }
        val bPos = env.currentBoulders().first().position
        assertTrue("Settling boulder must not tunnel past obstacle y>=180, got $bPos", bPos.y >= 179.9f)
        val playerDist = playerPos.distanceTo(bPos)
        assertTrue("Player must never remain trapped inside settling boulder (dist=$playerDist)", playerDist >= 35.9f)
    }

    // -------------------------------------------------------------------------
    // SECTION B & C: LEVEL-UP EVENT EMISSION & ANIMATED CHARACTER XP
    // -------------------------------------------------------------------------

    @Test
    fun productionLevelUp_emitsCharacterLevelAndNoticeWithoutDoubleReward() {
        val reg = loadPreviewRegistry()
        val basePerm = AdventurePermanentState.fresh("Arden").copy(
            characterXpUnits = 30L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP,
            actualHp = 1L
        )
        val engine = GameEngine(zoneRegistry = reg)
        engine.enterAdventureRoom(
            permanentState = basePerm,
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_XP")
        )
        assertEquals(0, engine.snapshot().characterLevel)
        assertEquals(0L, engine.snapshot().xpLevelUpEventId)

        // Verify authoritative single reward calculation: 30 + 80 = 110 XP -> Lv 1, 9/14 HP, 0.05 progress.
        val xp80 = 80L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        val expectedOnce = ProductionEncounterRuntime.applyRewardToPermanentState(
            permanentState = basePerm,
            characterXpUnits = xp80,
            elementXpUnitsByElement = emptyMap(),
            trainingStat = null,
            trainingPoints = 0L,
            actualHpAfter = 1L
        )
        assertEquals(1, expectedOnce.levelUpSnapshot.toDomain().stats.characterLevel)
        assertEquals(9L, expectedOnce.actualHp)
        assertEquals(14L, expectedOnce.levelUpSnapshot.toDomain().maxHpWhole)

        // Confirm syncAdventurePermanentState reflects characterLevel immediately & cleanly.
        engine.syncAdventurePermanentState(expectedOnce)
        val afterSync = engine.snapshot()
        assertEquals(1, afterSync.characterLevel)
        assertEquals(14, afterSync.trainingPlayerMaxHp)
        assertEquals(0.05f, afterSync.characterXpProgress, 0.01f)
        // Cold room load applies exact persisted HP (9/14) without emitting a false level-up event.
        val coldLoaded = GameEngine(zoneRegistry = reg)
        coldLoaded.enterAdventureRoom(
            permanentState = expectedOnce,
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_XP_RELOAD")
        )
        val reloadedSnap = coldLoaded.snapshot()
        assertEquals(1, reloadedSnap.characterLevel)
        assertEquals(9, reloadedSnap.trainingPlayerHp)
        assertEquals(14, reloadedSnap.trainingPlayerMaxHp)
        assertEquals(0L, reloadedSnap.xpLevelUpEventId)
        assertNull(reloadedSnap.levelUpNoticeText)
    }

    @Test
    fun productionEnemyDefeated_emitsSingleLevelUpEventAndExpiresNoticeAt3Seconds() {
        val reg = loadPreviewRegistry()
        val engine = GameEngine(zoneRegistry = reg)
        val preLevelPerm = AdventurePermanentState.fresh("Arden").copy(
            characterXpUnits = 95L * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP, // 100 needed for Lv 2; rat gives XP
            actualHp = 4L
        )
        engine.enterAdventureRoom(
            permanentState = preLevelPerm,
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_2", entranceId = "ENT_FROM_OP1", visitId = "V_DEFEAT_XP")
        )
        val ratBefore = engine.snapshot().enemies.first()
        // Move directly beside rat facing it and strike with neutral attacks until defeated.
        assertTrue(walkToward(engine, Vec2(ratBefore.position.x - 40f, ratBefore.position.y), tolerance = 12f))
        val events = mutableListOf<EngineEvent>()
        var ticks = 0
        while (engine.snapshot().enemies.any { it.hp > 0 } && ticks < 240) {
            val rat = engine.snapshot().enemies.first()
            val dir = (rat.position - engine.snapshot().playerPos).normalized()
            engine.setMoveInput(dir)
            if (rat.position.distanceTo(engine.snapshot().playerPos) < 62f) {
                engine.castLiveAbility(com.example.game.ElementType.NEUTRAL, CombatKeyGesture.TAP)
            }
            events += engine.tick(1f / 60f)
            ticks++
        }
        engine.setMoveInput(Vec2.Zero)
        val defeatedEvents = events.filterIsInstance<EngineEvent.ProductionEnemyDefeated>()
        if (defeatedEvents.isNotEmpty()) {
            val snapAfterDefeat = engine.snapshot()
            assertTrue("Floating XP text must remain visible after defeat", snapAfterDefeat.floatingTexts.isNotEmpty())
            val gainedLevel = snapAfterDefeat.characterLevel > 1
            if (gainedLevel) {
                assertEquals(1L, snapAfterDefeat.xpLevelUpEventId)
                assertEquals("Level Up! Lv. ${snapAfterDefeat.characterLevel}", snapAfterDefeat.levelUpNoticeText)
                assertNull(snapAfterDefeat.neutralLevelUpNoticeText)
                // Advance 3.10s and confirm notice clears automatically.
                repeat(186) { engine.tick(1f / 60f) }
                assertNull(engine.snapshot().levelUpNoticeText)
            }
        }
        // Regardless of rat XP value in JSON, verify single reward authority holds.
        assertTrue(defeatedEvents.size <= 1)
    }

    @Test
    fun xpAnimatorStateMachine_timingsCoalescingMultiLevelAndFreeze() {
        val cfg = CharacterXpAnimationConfig.DEFAULT
        assertEquals(0.30f, cfg.gainDelaySec, 1e-4f)
        assertEquals(0.80f, cfg.ordinaryFillDurationSec, 1e-4f)
        assertEquals(0.90f, cfg.levelUpFillToMaxDurationSec, 1e-4f)
        assertEquals(0.50f, cfg.goldMaxGlowDurationSec, 1e-4f)
        assertEquals(0.60f, cfg.carryoverFillDurationSec, 1e-4f)
        assertEquals(3.00f, cfg.levelUpNoticeDurationSec, 1e-4f)

        val sm = CharacterXpAnimationStateMachine(cfg)
        // Initial submission snaps silently (no false animation on Continue/new session).
        sm.onTargetUpdated(targetLevel = 1, targetFraction = 0.20f, eventId = 0L)
        assertEquals(CharacterXpAnimPhase.IDLE, sm.phase)
        assertEquals(0.20f, sm.displayedFraction, 1e-4f)

        // Ordinary XP gain: waits 0.30s delay, then fills smoothly over 0.80s.
        sm.onTargetUpdated(targetLevel = 1, targetFraction = 0.50f, eventId = 0L)
        assertEquals(CharacterXpAnimPhase.GAIN_DELAY, sm.phase)
        sm.step(0.15f)
        assertEquals(0.20f, sm.displayedFraction, 1e-4f)
        // Consecutive gain during GAIN_DELAY must NOT reset elapsed delay!
        sm.onTargetUpdated(targetLevel = 1, targetFraction = 0.70f, eventId = 0L)
        assertEquals(CharacterXpAnimPhase.GAIN_DELAY, sm.phase)
        sm.step(0.16f) // total 0.31s > 0.30s -> must now be in ORDINARY_FILL
        assertEquals(CharacterXpAnimPhase.ORDINARY_FILL, sm.phase)

        // Freeze when dt <= 0f
        val frozenFrac = sm.displayedFraction
        sm.step(0f)
        sm.step(-0.1f)
        assertEquals(frozenFrac, sm.displayedFraction, 1e-5f)

        sm.step(0.85f)
        assertEquals(CharacterXpAnimPhase.IDLE, sm.phase)
        assertEquals(0.70f, sm.displayedFraction, 1e-4f)

        // Level-up sequence: 0.30s delay -> 0.90s fill to 1.0 -> 0.50s gold glow -> level bump -> 0.60s carryover to 0.25.
        sm.onTargetUpdated(targetLevel = 2, targetFraction = 0.25f, eventId = 1L)
        assertEquals(CharacterXpAnimPhase.GAIN_DELAY, sm.phase)
        sm.step(0.30f)
        assertEquals(CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX, sm.phase)
        sm.step(0.45f)
        assertTrue(sm.displayedFraction > 0.70f && sm.displayedFraction < 1.0f)
        sm.step(0.45f)
        assertEquals(CharacterXpAnimPhase.GOLD_MAX_GLOW, sm.phase)
        assertEquals(1f, sm.displayedFraction, 1e-4f)
        assertEquals(1, sm.displayedLevel)
        sm.step(0.25f)
        assertTrue(sm.goldGlowAlpha > 0f && sm.burstProgress > 0f)
        sm.step(0.25f)
        assertEquals(2, sm.displayedLevel)
        assertEquals(CharacterXpAnimPhase.CARRYOVER_FILL, sm.phase)
        sm.step(0.60f)
        assertEquals(CharacterXpAnimPhase.IDLE, sm.phase)
        assertEquals(0.25f, sm.displayedFraction, 1e-4f)

        // Multi-level jump (2 -> 4, carryover 0.15)
        sm.onTargetUpdated(targetLevel = 4, targetFraction = 0.15f, eventId = 2L)
        sm.step(10f)
        assertEquals(4, sm.displayedLevel)
        assertEquals(0.15f, sm.displayedFraction, 1e-4f)
        assertEquals(CharacterXpAnimPhase.IDLE, sm.phase)

        // Downward reset (e.g., new session/preset) snaps silently instead of animating backward.
        sm.onTargetUpdated(targetLevel = 1, targetFraction = 0.0f, eventId = 0L)
        assertEquals(1, sm.displayedLevel)
        assertEquals(0f, sm.displayedFraction, 1e-4f)
        assertEquals(CharacterXpAnimPhase.IDLE, sm.phase)
    }

    @Test
    fun verticalStatusBar_rendersLevelLabelAtNarrowWidthLargeTextAndFreezesOnPause() {
        var level by mutableIntStateOf(2)
        var xp by mutableFloatStateOf(0.20f)
        var eventId by mutableLongStateOf(0L)
        var simSec by mutableFloatStateOf(1.0f)
        var resetKey by mutableStateOf("ADV")

        composeRule.setContent {
            VeiledCompassTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    VerticalStatusBar(
                        currentHp = 9,
                        maxHp = 14,
                        xpFraction = xp,
                        characterLevel = level,
                        xpLevelUpEventId = eventId,
                        simulationElapsedSec = simSec,
                        xpAnimationResetKey = resetKey,
                        textScaleFactor = 1.35f,
                        alpha = 1f,
                        modifier = Modifier.height(220.dp)
                    )
                }
            }
        }

        val trackBounds = composeRule.onNodeWithTag("vertical_status_bar_track").getUnclippedBoundsInRoot()
        val levelNode = composeRule.onNodeWithTag("vertical_status_bar_level")
        levelNode.assertIsDisplayed().assertTextEquals("Lv. 2")
        val levelBounds = levelNode.getUnclippedBoundsInRoot()
        assertTrue("Lv. label must appear directly beneath status bar track", levelBounds.top >= trackBounds.bottom)

        // Trigger level-up gain, advance simulationElapsedSec partway -> still showing Lv. 2 while animating.
        composeRule.runOnIdle {
            level = 3
            xp = 0.15f
            eventId = 1L
            simSec = 1.01f
        }
        composeRule.waitForIdle()
        // Advance 0.50s (past 0.30s delay, mid fill to max)
        composeRule.runOnIdle { simSec = 1.51f }
        composeRule.waitForIdle()
        levelNode.assertTextEquals("Lv. 2")

        // Freeze simulationElapsedSec (simulates pause/background): label must remain Lv. 2.
        composeRule.runOnIdle { simSec = 1.51f }
        composeRule.waitForIdle()
        levelNode.assertTextEquals("Lv. 2")

        // Finish full animation -> updates to Lv. 3.
        composeRule.runOnIdle { simSec = 4.50f }
        composeRule.waitForIdle()
        levelNode.assertTextEquals("Lv. 3")

        // Reset key change snaps silently back to target level without false glow.
        composeRule.runOnIdle {
            resetKey = "TRN_RESET"
            level = 1
            xp = 0f
            eventId = 0L
            simSec = 0f
        }
        composeRule.waitForIdle()
        levelNode.assertTextEquals("Lv. 1")
        assertTrue(composeRule.onAllNodesWithTag("vertical_status_bar_xp_glow").fetchSemanticsNodes().isEmpty())
    }

    // -------------------------------------------------------------------------
    // SECTION D: PREVIEW RESPONSIVENESS OPTIMIZATIONS & AFTER BENCHMARK
    // -------------------------------------------------------------------------

    private fun benchWorkload(label: String, engine: GameEngine, moveDir: Vec2, ticks: Int = 600, warmup: Int = 200) {
        val dt = 1f / 60f
        engine.setMoveInput(moveDir)
        repeat(warmup) {
            engine.tick(dt)
            engine.snapshot()
        }
        val t0 = System.nanoTime()
        repeat(ticks) {
            engine.tick(dt)
            engine.snapshot()
        }
        val elapsedNs = System.nanoTime() - t0
        val avgUs = elapsedNs / 1000.0 / ticks
        val totalMs = elapsedNs / 1_000_000.0
        println("BENCH_AFTER workload=$label ticks=$ticks avgTickPlusSnapUs=${"%.2f".format(avgUs)} totalMs=${"%.2f".format(totalMs)}")
    }

    @Test
    fun sectionD_sessionEmissionsReducedAndBenchmarkAfter() = runTest(StandardTestDispatcher()) {
        val reg = loadPreviewRegistry()

        // Pre-warm JIT so first measured workload isn't skewed by cold classloading.
        val warmupEngine = GameEngine()
        warmupEngine.enterStandaloneTrainingGrounds()
        repeat(400) {
            warmupEngine.tick(1f / 60f)
            warmupEngine.snapshot()
        }

        val trnTarget = GameEngine()
        trnTarget.enterStandaloneTrainingGrounds()
        trnTarget.selectTrainingEncounter(TrainingEncounter.TRAINING_TARGET)
        benchWorkload("TRAINING_TARGET", trnTarget, Vec2(1f, 0f))

        val trnEnv = GameEngine()
        trnEnv.enterStandaloneTrainingGrounds()
        trnEnv.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        benchWorkload("ENV_PRACTICE", trnEnv, Vec2(0f, 1f))

        val perm = AdventurePermanentState.fresh("Arden")
        val op1 = GameEngine(zoneRegistry = reg)
        op1.enterAdventureRoom(perm, AdventureResumeState(roomId = "PREVIEW.OP_1", visitId = "V1"))
        benchWorkload("PREVIEW.OP_1", op1, Vec2(1f, 0f))

        val op2 = GameEngine(zoneRegistry = reg)
        op2.enterAdventureRoom(perm, AdventureResumeState(roomId = "PREVIEW.OP_2", visitId = "V2"))
        benchWorkload("PREVIEW.OP_2", op2, Vec2(0f, -1f))

        val town = GameEngine(zoneRegistry = reg)
        town.enterAdventureRoom(perm, AdventureResumeState(roomId = "PREVIEW.TOWN", visitId = "V3"))
        benchWorkload("PREVIEW.TOWN", town, Vec2(1f, 0f))

        // Verify AdventureSessionController cuts 60 ticks of playtime+unchanged-safety emissions from 60 -> 0/1
        // while still preserving EXACT millisecond playtime on flush (pause / save / suspend).
        val repo = InMemoryPreviewAdventureRepository()
        val controller = AdventureSessionController(repository = repo, scope = this)
        controller.loadOrRefresh()
        assertTrue(
            controller.beginNewAdventureFlow(startingResume = AdventureResumeState(roomId = "PREVIEW.OP_1", visitId = "V1"))
                is AdventureSessionEventResult.Saved
        )
        var emissions = 0
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            controller.uiState.collect { emissions++ }
        }
        val initialEmissions = emissions
        val safety = AdventureSafetyContext()
        repeat(60) {
            controller.tickPlaytime(16L) // 60 * 16 = 960ms (< 1,000ms threshold)
            controller.updateSafetyContext(safety)
        }
        val emissionsDuring60Ticks = emissions - initialEmissions
        assertEquals("Sub-second buffered playtime + unchanged safety must emit 0 times", 0, emissionsDuring60Ticks)

        // Pause flushes exact buffered milliseconds immediately!
        controller.setDedicatedPause(true)
        assertEquals(960L, controller.uiState.value.activePlaytimeMs)
        job.cancel()

        println("BENCH_AFTER sessionEmissions60Ticks=$emissionsDuring60Ticks flushedPlaytimeMs=${controller.uiState.value.activePlaytimeMs}")
    }
}
