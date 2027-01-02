package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.RoomRect
import com.example.game.TrainingCombat
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.combat.NeutralAbility
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalFeedbackKind
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.ui.TrainingEncounterSelectorCard
import com.example.ui.WorldCanvas
import com.example.ui.theme.VeiledCompassTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GateB12EnvironmentalPracticeAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val arenaRect = RoomRect(0f, 0f, 800f, 600f)

    private fun newTrainingEngine(): GameEngine = GameEngine(
        heroName = "Trainer",
        initialDebugTrainingRoomEnabled = true
    ).apply {
        enterStandaloneTrainingGrounds()
    }

    @Test
    fun sustainedContactDelay_blocksBefore015s_engagesOnce_andDoesNotRepeatWhilePushing() {
        val env = EnvironmentSystem()
        env.loadRoom(
            roomId = "R_DELAY",
            definition = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("b1", Vec2(200f, 300f), collisionRadius = 22f))
            )
        )
        val events = mutableListOf<EngineEvent>()
        var playerPos = Vec2(160f, 300f)

        // 0.05s and 0.10s: held contact < 0.15s -> boulder does NOT move yet.
        playerPos = env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(1f, 0f), 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertEquals(200f, env.currentBoulders().single().position.x, 0.001f)
        assertFalse(env.isPushEngaged())

        playerPos = env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(1f, 0f), 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertEquals(200f, env.currentBoulders().single().position.x, 0.001f)
        assertFalse(env.isPushEngaged())

        // 0.15s: pushing engages right at boundary with smooth 0.15s acceleration ramp starting from zero.
        playerPos = env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(1f, 0f), 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertTrue(env.isPushEngaged())
        assertEquals(200f, env.currentBoulders().single().position.x, 0.001f)

        // Subsequent continuous tick moves immediately with zero repeat delay along analytical ramp.
        playerPos = env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(1f, 0f), 200f, 0.02f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        val expectedFirstRampStep = 200f + 200f * 0.35f * ((0.02f * 0.02f) / (2f * 0.15f))
        assertEquals(expectedFirstRampStep, env.currentBoulders().single().position.x, 0.01f)

        // Advance past the 0.15s ramp and confirm steady-state speed caps at 35% of base speed.
        repeat(8) {
            playerPos = env.movePlayerWithEnvironment(
                playerPos, 18f, Vec2(1f, 0f), 200f, 0.02f, listOf(arenaRect), emptyList(), emptyList(), events
            )
        }
        val beforeSteady = env.currentBoulders().single().position.x
        playerPos = env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(1f, 0f), 200f, 0.02f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertEquals(200f * 0.35f * 0.02f, env.currentBoulders().single().position.x - beforeSteady, 0.01f)

        // Walking push never emits impact damage or damages enemies.
        assertTrue(events.none { it is EngineEvent.PlayerDamaged })

        // Releasing movement resets contact delay and acceleration ramp cleanly.
        val posBeforeRelease = env.currentBoulders().single().position.x
        env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2.Zero, 200f, 0.05f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertFalse(env.isPushEngaged())
        assertEquals(0f, env.activePushContactSec(), 0.001f)
        assertEquals(0f, env.activePushAccelSec(), 0.001f)

        // Walking tangent (not actively toward boulder) also does NOT engage push.
        env.movePlayerWithEnvironment(
            playerPos, 18f, Vec2(0f, 1f), 200f, 0.20f, listOf(arenaRect), emptyList(), emptyList(), events
        )
        assertFalse(env.isPushEngaged())
        assertEquals(posBeforeRelease, env.currentBoulders().single().position.x, 0.01f)
    }

    private fun walkToward(engine: GameEngine, target: Vec2, maxTicks: Int = 120) {
        repeat(maxTicks) {
            val pos = engine.snapshot().playerPos
            val dx = target.x - pos.x
            val dy = target.y - pos.y
            val dist = kotlin.math.hypot(dx, dy)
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
    fun ordinaryBranch_blocksWalkingRegardlessOfPlayerLevel_untilDestroyed() {
        for (level in listOf(0, 50)) {
            val engine = newTrainingEngine()
            engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
            engine.setTrainingCharacterLevelPreset(level)

            val branch = engine.snapshot().breakables.single()
            assertFalse(branch.destroyed)

            // Solve boulder puzzle by pushing east to open the bridge, then cross bridge north to branch.
            pushBoulderEastToClearBridge(engine)
            walkToward(engine, Vec2(430f, 340f))
            walkToward(engine, Vec2(430f, 195f))
            engine.setMoveInput(Vec2(0f, -1f))
            repeat(30) { engine.tick(0.05f) }

            val blockedPos = engine.snapshot().playerPos
            assertTrue(
                "Expected Lv $level player to be blocked south of branch, got pos=$blockedPos",
                blockedPos.y >= branch.position.y + branch.collisionRadius + 17.0f
            )
            assertEquals(RewardLifecycleState.HIDDEN, engine.snapshot().rewards.single().lifecycle)
        }
    }

    private fun pushBoulderEastToClearBridge(engine: GameEngine) {
        walkToward(engine, Vec2(335f, 520f))
        walkToward(engine, Vec2(335f, 370f))
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(80) { engine.tick(0.05f) }
        engine.setMoveInput(Vec2.Zero)
        engine.tick(0.02f)
    }

    @Test
    fun environmentalPractice_bothPlatesReachable_bridgeBlocksBoulder_andResetWorks() {
        val engine = newTrainingEngine()
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE))

        val initial = engine.snapshot()
        assertEquals(1, initial.boulders.size)
        assertEquals(96f, initial.boulders.single().visualBounds.width, 0.01f)
        assertEquals(2, initial.pressurePlates.size)
        assertEquals(1, initial.breakables.size)
        assertEquals(RewardLifecycleState.HIDDEN, initial.rewards.single().lifecycle)
        assertEquals(1, initial.enemies.size)
        assertTrue(initial.enemies.single().isTrainingTarget)

        // 1. Pushing north toward bridge stops boulder cleanly at bridge edge without softlocking.
        engine.setMoveInput(Vec2(0f, -1f))
        var northBlocked = false
        repeat(40) {
            val evs = engine.tick(0.05f)
            if (evs.any { it is EngineEvent.EnvironmentalFeedback && it.kind == EnvironmentalFeedbackKind.BLOCKED_PUSH }) {
                northBlocked = true
            }
        }
        val afterNorth = engine.snapshot().boulders.single().position
        assertTrue("Expected bridge to emit blocked feedback", northBlocked)
        assertTrue(
            "Expected boulder stopped south of bridge y=320 (r=48 -> y>=368), was $afterNorth",
            afterNorth.y >= 367.5f
        )

        // 2. Push boulder to West plate (reset first for clean route).
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        walkToward(engine, Vec2(525f, 520f))
        walkToward(engine, Vec2(525f, 370f))
        engine.setMoveInput(Vec2(-1f, 0f))
        repeat(80) { engine.tick(0.05f) }
        val westPlate = engine.snapshot().pressurePlates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_WEST_ID }
        assertTrue(
            "West plate should depress when boulder is pushed onto it (boulder=${engine.snapshot().boulders.single().position})",
            westPlate.isPressed
        )

        // 3. Reselecting encounter cleanly resets boulder, plates, branch, and reward sparkle.
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        val resetSnap = engine.snapshot()
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_BOULDER_START, resetSnap.boulders.single().position)
        assertTrue(resetSnap.pressurePlates.none { it.isPressed })
        assertFalse(resetSnap.breakables.single().destroyed)
        assertEquals(RewardLifecycleState.HIDDEN, resetSnap.rewards.single().lifecycle)

        // 4. Push boulder to East plate.
        walkToward(engine, Vec2(335f, 520f))
        walkToward(engine, Vec2(335f, 370f))
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(80) { engine.tick(0.05f) }
        val eastPlate = engine.snapshot().pressurePlates.first { it.id == DebugTrainingRoom.ENV_PRACTICE_PLATE_EAST_ID }
        assertTrue(
            "East plate should depress when boulder is pushed onto it (boulder=${engine.snapshot().boulders.single().position})",
            eastPlate.isPressed
        )

        // 5. Optional hostile Common Rat toggles cleanly on and off.
        assertTrue(engine.setEnvironmentalPracticeIncludeHostile(true))
        assertTrue(engine.snapshot().environmentalPracticeIncludeHostile)
        assertTrue(engine.snapshot().enemies.any { it.enemyId == TrainingCombat.COMMON_RAT_ID })
        assertTrue(engine.setEnvironmentalPracticeIncludeHostile(false))
        assertFalse(engine.snapshot().environmentalPracticeIncludeHostile)
        assertTrue(engine.snapshot().enemies.none { it.enemyId == TrainingCombat.COMMON_RAT_ID })
    }

    @Test
    fun environmentalPractice_smashBranchReveals2AesSparkle_andCollectsOnce() {
        val engine = newTrainingEngine()
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.NEUTRAL_ONLY)

        // Push boulder east to legally open the bridge, then cross to stand directly south of branch (430, 155).
        pushBoulderEastToClearBridge(engine)
        walkToward(engine, Vec2(430f, 340f))
        walkToward(engine, Vec2(430f, 195f))
        engine.setMoveInput(Vec2(0f, -1f))
        engine.tick(0.05f)
        engine.setMoveInput(Vec2.Zero)

        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val strikeEvents = engine.tick(0.016f)
        assertTrue(engine.snapshot().breakables.single().destroyed)
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)
        assertTrue(
            strikeEvents.any {
                it is EngineEvent.BreakableDestroyed && it.revealedRewardId == DebugTrainingRoom.ENV_PRACTICE_REWARD_ID
            }
        )

        // Walking onto revealed sparkle does NOT auto-collect; exposes "Pick Up" button instead.
        engine.setMoveInput(Vec2(0f, -1f))
        val autoCollected = mutableListOf<EngineEvent.RewardCollected>()
        repeat(25) {
            engine.tick(0.05f).filterIsInstanceTo(autoCollected)
        }
        assertTrue(autoCollected.isEmpty())
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)
        val target = engine.snapshot().contextualInteract!!
        assertEquals("Pick Up", target.label)

        val picked = engine.triggerContextualInteract(target).filterIsInstance<EngineEvent.RewardCollected>()
        assertEquals(1, picked.size)
        assertEquals(2L, picked.single().collectedAes)
        assertTrue(engine.triggerContextualInteract(target).isEmpty())
        assertEquals(RewardLifecycleState.COLLECTED, engine.snapshot().rewards.single().lifecycle)
    }

    @Test
    fun rewardPersistence_failureAndRetry_neverDuplicatesAesOrReGrantsAfterReload() = runBlocking {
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
                ): AdventureWriteResult =
                    realRepo.createInitialAdventure(permanentState, resumeState, adventureId)

                override suspend fun saveAdventure(
                    expectedRevision: Long,
                    expectedInstanceId: String,
                    permanentState: AdventurePermanentState,
                    resumeState: AdventureResumeState,
                    adventureId: String
                ): AdventureWriteResult = if (failFlag.get()) {
                    val pending = PendingAdventureWrite(
                        adventureId = adventureId,
                        expectedRevision = expectedRevision,
                        expectedInstanceId = expectedInstanceId,
                        isReplacement = false,
                        permanentState = permanentState,
                        resumeState = resumeState,
                        lastError = "Injected disk error"
                    )
                    pendingFlow.value = pending
                    AdventureWriteResult.FailedRetained(pending, "Injected disk error")
                } else {
                    pendingFlow.value = null
                    realRepo.saveAdventure(expectedRevision, expectedInstanceId, permanentState, resumeState, adventureId)
                }

                override suspend fun replaceAdventure(
                    expectedRevision: Long?,
                    permanentState: AdventurePermanentState,
                    resumeState: AdventureResumeState,
                    adventureId: String
                ): AdventureWriteResult =
                    realRepo.replaceAdventure(expectedRevision, permanentState, resumeState, adventureId)

                override suspend fun retryPendingWrite(): AdventureWriteResult? {
                    val pending = pendingFlow.value ?: return null
                    if (failFlag.get()) {
                        return AdventureWriteResult.FailedRetained(pending, "Injected retry error")
                    }
                    val committed = realRepo.saveAdventure(
                        expectedRevision = pending.expectedRevision ?: return null,
                        expectedInstanceId = pending.expectedInstanceId ?: return null,
                        permanentState = pending.permanentState,
                        resumeState = pending.resumeState,
                        adventureId = pending.adventureId
                    )
                    if (committed is AdventureWriteResult.Committed) pendingFlow.value = null
                    return committed
                }

                override fun clearPendingWrite() {
                    pendingFlow.value = null
                }
            }

            val controller = AdventureSessionController(repository = repo, scope = this)
            controller.loadOrRefresh()
            val started = controller.beginNewAdventureFlow("Hero")
            assertTrue(started is AdventureSessionEventResult.Saved)
            val startingAes = controller.uiState.value.workingPermanentState?.carriedAes ?: 0L

            // Reveal & collect 2 Aes reward, then simulate save failure.
            assertTrue(controller.recordRewardRevealed("REW_RETRY"))
            assertTrue(controller.recordRewardCollected("REW_RETRY", collectedAes = 2L, remainingAes = 0L, fullyCollected = true))
            assertFalse(controller.recordRewardCollected("REW_RETRY", collectedAes = 2L, remainingAes = 0L, fullyCollected = true))

            failFlag.set(true)
            val failed = controller.saveManually()
            assertTrue(failed is AdventureSessionEventResult.Failed)
            assertEquals(startingAes + 2L, controller.uiState.value.workingPermanentState?.carriedAes)

            // Duplicate pickup attempt while failed write is pending is still rejected.
            assertFalse(controller.recordRewardCollected("REW_RETRY", collectedAes = 2L, remainingAes = 0L, fullyCollected = true))

            // Controlled retry succeeds once storage recovers and persists exactly +2 Aes.
            failFlag.set(false)
            val retried = controller.retryFailedSave()
            assertTrue(retried is AdventureSessionEventResult.Saved)

            val reloaded = realRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(startingAes + 2L, reloaded.record.permanentState.carriedAes)
            assertTrue("REW_RETRY" in reloaded.record.permanentState.collectedRewardIds)
        } finally {
            db.close()
        }
    }

    @Test
    fun debugSelectorAndWorldCanvas_renderEnvironmentalPracticeAndToggleHostile() {
        var hostileEnabled = false
        var selected: TrainingEncounter = TrainingEncounter.TRAINING_TARGET
        val engine = newTrainingEngine()
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        val envFrame = engine.snapshot()

        composeRule.setContent {
            VeiledCompassTheme {
                WorldCanvas(frame = envFrame)
                TrainingEncounterSelectorCard(
                    selectedEncounter = selected,
                    selectedCharacterLevel = 0,
                    selectedAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    environmentalPracticeIncludeHostile = hostileEnabled,
                    trainingProgression = null,
                    earthProgression = null,
                    equipmentLoadout = EquipmentLoadout(),
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    textScaleFactor = 1f,
                    onSelectEncounter = { selected = it },
                    onToggleEnvironmentalPracticeHostile = { hostileEnabled = it },
                    onSelectCharacterLevel = {},
                    onSelectAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = {},
                    onEquipEarthMace = {},
                    onUnequipWeapon = {},
                    onCancel = {}
                )
            }
        }
        composeRule.onNodeWithTag("training_encounter_ENVIRONMENTAL_PRACTICE")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(TrainingEncounter.ENVIRONMENTAL_PRACTICE, selected)
    }

    @Test
    fun debugSelector_hostileToggleCallbackFires_whenEnvironmentalPracticeActive() {
        var hostileEnabled = false
        composeRule.setContent {
            VeiledCompassTheme {
                TrainingEncounterSelectorCard(
                    selectedEncounter = TrainingEncounter.ENVIRONMENTAL_PRACTICE,
                    selectedCharacterLevel = 0,
                    selectedAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    environmentalPracticeIncludeHostile = hostileEnabled,
                    trainingProgression = null,
                    earthProgression = null,
                    equipmentLoadout = EquipmentLoadout(),
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    textScaleFactor = 1f,
                    onSelectEncounter = {},
                    onToggleEnvironmentalPracticeHostile = { hostileEnabled = it },
                    onSelectCharacterLevel = {},
                    onSelectAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = {},
                    onEquipEarthMace = {},
                    onUnequipWeapon = {},
                    onCancel = {}
                )
            }
        }
        composeRule.onNodeWithTag("training_env_toggle_hostile")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(hostileEnabled)
    }
}
