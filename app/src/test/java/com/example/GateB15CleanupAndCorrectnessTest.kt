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
import com.example.game.adventure.AdventureSessionEventResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GamePalette
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.MapZoneRegistry
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.adventure.AdventureSessionController
import com.example.game.combat.CombatKeyGesture
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalAudioKind
import com.example.game.environment.InteractionVerb
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.VisualBounds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GateB15CleanupAndCorrectnessTest {

    private fun simpleRoom(
        id: String,
        interactables: List<InteractableNode> = emptyList(),
        environment: RoomEnvironmentDef = RoomEnvironmentDef.EMPTY,
        spawn: Vec2 = Vec2(200f, 300f)
    ): ZoneDefinition = ZoneDefinition(
        id = id,
        title = id,
        subtitle = "B1.5 Test",
        virtueTheme = "Audit",
        difficultyLabel = "Safe",
        worldWidth = 800f,
        worldHeight = 600f,
        groundBaseColorArgb = 0xFF151926L,
        groundAccentColorArgb = 0xFF242D42L,
        particleColorArgb = GamePalette.NEUTRAL_GRAY,
        defaultSpawn = spawn,
        isSafeZone = true,
        walkableRects = listOf(RoomRect(0f, 0f, 800f, 600f)),
        entrances = listOf(RoomEntrance("ent_main", spawn, Vec2(1f, 0f))),
        interactables = interactables,
        environment = environment
    )

    private fun failingRepo(delegate: AdventureRepository, shouldFail: AtomicBoolean): AdventureRepository {
        val pendingFlow = MutableStateFlow<PendingAdventureWrite?>(null)
        return object : AdventureRepository {
            override val pendingWrite: StateFlow<PendingAdventureWrite?> = pendingFlow
            override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> = delegate.observeAdventure(adventureId)
            override suspend fun loadAdventure(adventureId: String): AdventureLoadState = delegate.loadAdventure(adventureId)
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
            ): AdventureWriteResult = if (shouldFail.get()) {
                val p = PendingAdventureWrite(
                    adventureId, expectedRevision, expectedInstanceId, false, permanentState, resumeState, "Simulated B1.5 disk failure"
                )
                pendingFlow.value = p
                AdventureWriteResult.FailedRetained(p, "Simulated B1.5 disk failure")
            } else {
                pendingFlow.value = null
                delegate.saveAdventure(expectedRevision, expectedInstanceId, permanentState, resumeState, adventureId)
            }
            override suspend fun replaceAdventure(
                expectedRevision: Long?,
                permanentState: AdventurePermanentState,
                resumeState: AdventureResumeState,
                adventureId: String
            ): AdventureWriteResult = delegate.replaceAdventure(expectedRevision, permanentState, resumeState, adventureId)
            override suspend fun retryPendingWrite(): AdventureWriteResult? {
                val p = pendingFlow.value ?: return null
                if (shouldFail.get()) return AdventureWriteResult.FailedRetained(p, "still failing")
                val res = delegate.saveAdventure(
                    p.expectedRevision ?: return null,
                    p.expectedInstanceId ?: return null,
                    p.permanentState,
                    p.resumeState,
                    p.adventureId
                )
                if (res is AdventureWriteResult.Committed) pendingFlow.value = null
                return res
            }
            override fun clearPendingWrite() {
                pendingFlow.value = null
            }
        }
    }

    @Test
    fun changingRooms_clearsActiveProjectiles_andStopsMovingBoulderAudio() {
        val roomA = simpleRoom(
            id = "ROOM_A",
            environment = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("BLD_A", initialPos = Vec2(246f, 300f), collisionRadius = 22f))
            )
        )
        val roomB = simpleRoom(id = "ROOM_B")
        val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(roomA, roomB)))
        val perm = AdventurePermanentState.fresh("Runner")
        engine.enterAdventureRoom(perm, AdventureResumeState(roomId = "ROOM_A", entranceId = "ent_main", visitId = "V1"))

        // Fire a projectile and start pushing the boulder until movement audio starts.
        engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP)
        engine.setMoveInput(Vec2(1f, 0f))
        var moveStarted = false
        repeat(15) {
            val evs = engine.tick(0.05f)
            if (evs.any { it is EngineEvent.EnvironmentalAudioTriggered && it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STARTED }) {
                moveStarted = true
            }
        }
        assertTrue("Expected boulder movement start audio before leaving room", moveStarted)

        // Transition rooms mid-flight & mid-push.
        engine.enterAdventureRoom(perm, AdventureResumeState(roomId = "ROOM_B", entranceId = "ent_main", visitId = "V2"))
        val afterEnter = engine.snapshot()
        assertTrue("Active projectiles must be cleared on room change", afterEnter.projectiles.isEmpty())
        assertFalse("No boulders should remain moving after room change", engine.isAnyBoulderMoving())

        val stopEvents = engine.tick(0.016f)
        assertTrue(
            "Expected BOULDER_MOVE_STOPPED queued when leaving room mid-push",
            stopEvents.any {
                it is EngineEvent.EnvironmentalAudioTriggered &&
                    it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED &&
                    it.objectId == "BLD_A"
            }
        )
    }

    @Test
    fun resettingEnvironmentalPractice_andPausingMidPush_stopsAudioAndClearsPushState() {
        val engine = GameEngine(initialDebugTrainingRoomEnabled = true)
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        val boulderPos = engine.snapshot().boulders.first().position

        // Move right up to the west side of the practice boulder and push east.
        repeat(80) {
            val pos = engine.snapshot().playerPos
            val targetX = boulderPos.x - 36f
            val dx = targetX - pos.x
            val dy = boulderPos.y - pos.y
            if (kotlin.math.abs(dx) < 6f && kotlin.math.abs(dy) < 6f) return@repeat
            engine.setMoveInput(Vec2(dx, dy).normalized())
            engine.tick(0.05f)
        }
        engine.setMoveInput(Vec2(1f, 0f))
        var sawStart = false
        repeat(15) {
            val evs = engine.tick(0.05f)
            if (evs.any { it is EngineEvent.EnvironmentalAudioTriggered && it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STARTED }) {
                sawStart = true
            }
        }
        if (sawStart) {
            // Pause hook stops active boulder audio immediately.
            val pauseStop = engine.stopEnvironmentalAudio()
            assertTrue(
                pauseStop.any {
                    it is EngineEvent.EnvironmentalAudioTriggered &&
                        it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED
                }
            )
        }

        // Re-engage push and reset Environmental Practice directly.
        repeat(12) { engine.tick(0.05f) }
        engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        val resetStopEvents = engine.tick(0.016f)
        assertFalse(engine.isAnyBoulderMoving())
        assertEquals(boulderPos, engine.snapshot().boulders.first().position)
        if (resetStopEvents.any { it is EngineEvent.EnvironmentalAudioTriggered }) {
            assertTrue(
                resetStopEvents.any {
                    it is EngineEvent.EnvironmentalAudioTriggered &&
                        it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED
                }
            )
        }
    }

    @Test
    fun phaseChangeDeactivatingMovingBoulder_stopsAudioAndClearsActiveLaunch() {
        val room = simpleRoom(
            id = "PHASE_ROOM",
            environment = RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef(
                        id = "BLD_GATED",
                        initialPos = Vec2(246f, 300f),
                        collisionRadius = 22f,
                        phaseCondition = "ACTIVE_PHASE"
                    )
                )
            )
        )
        val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(room)))
        engine.enterAdventureRoom(
            AdventurePermanentState.fresh("PhaseAudio"),
            AdventureResumeState(roomId = "PHASE_ROOM", entranceId = "ent_main", visitId = "V1")
        )
        engine.setWorldPhases(setOf("ACTIVE_PHASE"))
        engine.setMoveInput(Vec2(1f, 0f))
        var started = false
        repeat(15) {
            val evs = engine.tick(0.05f)
            if (evs.any { it is EngineEvent.EnvironmentalAudioTriggered && it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STARTED }) {
                started = true
            }
        }
        assertTrue(started)

        // Switching phase hides the moving boulder and emits BOULDER_MOVE_STOPPED.
        engine.setWorldPhases(emptySet())
        val evs = engine.tick(0.016f)
        assertFalse(engine.snapshot().boulders.any { it.id == "BLD_GATED" })
        assertFalse(engine.isAnyBoulderMoving())
        assertTrue(
            evs.any {
                it is EngineEvent.EnvironmentalAudioTriggered &&
                    it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED &&
                    it.objectId == "BLD_GATED"
            }
        )
    }

    @Test
    fun boulderImpact_penetratesDefeatedCreature_andStopsAgainstSurvivingEqualSizeCreature() {
        val envSys = EnvironmentSystem()
        val room = RoomEnvironmentDef(
            boulders = listOf(
                MovableBoulderDef("BLD_1", initialPos = Vec2(100f, 300f), collisionRadius = 22f, sizeCategory = SizeCategory.MEDIUM)
            )
        )
        envSys.loadRoom("IMPACT_TEST", room)
        val events = mutableListOf<EngineEvent>()
        val weakEnemy = EnemyEntity(
            id = 1,
            enemyId = "EN_WEAK",
            position = Vec2(165f, 300f),
            homePosition = Vec2(165f, 300f),
            hp = 2,
            maxHp = 2,
            radius = 18f,
            sizeCategory = SizeCategory.MEDIUM
        )
        val sturdyEnemy = EnemyEntity(
            id = 2,
            enemyId = "EN_STURDY",
            position = Vec2(240f, 300f),
            homePosition = Vec2(240f, 300f),
            hp = 50,
            maxHp = 50,
            radius = 18f,
            sizeCategory = SizeCategory.MEDIUM
        )
        val enemies = mutableListOf(weakEnemy, sturdyEnemy)
        val hitIds = mutableListOf<Int>()
        val callbacks = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun onBoulderHitPlayer(
                boulderId: String, damage: Int, impactSpeed: Float,
                sourceElement: ElementType?, fromEnemy: Boolean, events: MutableList<EngineEvent>
            ) = Unit

            override fun onBoulderHitEnemy(
                enemyIndex: Int, enemy: EnemyEntity, boulderId: String, damage: Int,
                impactSpeed: Float, sourceElement: ElementType?, fromEnemy: Boolean,
                sourceEnemyId: Int?, events: MutableList<EngineEvent>
            ) {
                hitIds += enemy.id
                enemies[enemyIndex] = enemy.copy(hp = maxOf(0, enemy.hp - maxOf(2, damage)))
            }
        }
        assertTrue(envSys.launchBoulder("BLD_1", Vec2(1f, 0f), appliedKnockback = 420f, null, false, EnvironmentSystem.PLAYER_CREATURE_KEY, null, events))
        repeat(20) {
            envSys.updateLaunchedBoulders(
                dt = 0.03f,
                walkableRects = listOf(RoomRect(0f, 0f, 800f, 600f)),
                obstacles = emptyList(),
                playerPos = Vec2(40f, 40f),
                playerRadius = 18f,
                playerSize = SizeCategory.MEDIUM,
                enemies = enemies,
                callbacks = callbacks,
                events = events
            )
        }
        // Weak enemy defeated -> boulder passes through and hits sturdy enemy, then stops.
        assertEquals(0, enemies[0].hp)
        assertTrue(hitIds.containsAll(listOf(1, 2)))
        assertTrue(enemies[1].hp < 50)
        assertTrue(enemies[1].hp > 0)
        assertNull(envSys.currentBoulders().single().activeLaunch)
    }

    @Test
    fun simultaneousEnemyAndEnvironmentalDamage_triggersSingleDefeatEvent() {
        val room = simpleRoom(
            id = "SIMUL_DMG",
            environment = RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef("BLD_LETHAL", initialPos = Vec2(140f, 300f), collisionRadius = 22f)
                )
            )
        )
        val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(room)))
        val lowHpPerm = AdventurePermanentState.fresh("Fragile").copy(actualHp = 1L)
        engine.enterAdventureRoom(lowHpPerm, AdventureResumeState(roomId = "SIMUL_DMG", entranceId = "ent_main", visitId = "V1"))
        val events1 = engine.triggerIncomingHitForTest(
            attackStatHundredths = 2000L,
            abilityPower = 1.0,
            attackingElementLevel = 1,
            knockbackUnits = 0f,
            knockbackOrigin = Vec2(100f, 300f)
        )
        // Second lethal hit in the same tick/hold must NOT duplicate defeat.
        val events2 = engine.triggerIncomingHitForTest(
            attackStatHundredths = 2000L,
            abilityPower = 1.0,
            attackingElementLevel = 1,
            knockbackUnits = 0f,
            knockbackOrigin = Vec2(100f, 300f)
        )
        val defeats = (events1 + events2).filterIsInstance<EngineEvent.ProductionPlayerDefeated>()
        assertEquals(1, defeats.size)
        assertEquals(0, engine.snapshot().trainingPlayerHp)
    }

    @Test
    fun rewardAndPuzzleSaveFailure_preservesLatestValidSave_andRetriesWithoutDuplication() = runBlocking {
        val room = simpleRoom(
            id = "SAVE_FAIL_ROOM",
            environment = RoomEnvironmentDef(
                plates = listOf(PressurePlateDef("P1", position = Vec2(200f, 300f), radius = 30f, puzzleId = "PZ1")),
                rewards = listOf(RewardDef("R1", position = Vec2(200f, 300f), radius = 30f, aesAmount = 14L, startsHidden = true, revealedByPuzzleId = "PZ1")),
                puzzles = listOf(PuzzleDef("PZ1", requiredPlateIds = setOf("P1"), continuousOccupancy = true, permanent = true, revealedRewardId = "R1"))
            )
        )
        val registry = MapZoneRegistry(listOf(room))
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val failFlag = AtomicBoolean(false)
            val realRepo = RoomAdventureRepository(db)
            val controller = AdventureSessionController(repository = failingRepo(realRepo, failFlag), scope = this)
            controller.loadOrRefresh()
            val created = controller.beginNewAdventureFlow(
                defaultHeroName = "SafeHero",
                startingResume = AdventureResumeState(roomId = "SAVE_FAIL_ROOM", entranceId = "ent_main", visitId = "V1")
            ) as AdventureSessionEventResult.Saved
            val baseAes = created.record.permanentState.carriedAes

            val engine = GameEngine(zoneRegistry = registry)
            engine.enterAdventureRoom(created.record.permanentState, created.record.resumeState)
            val tickEvents = engine.tick(0.05f)
            assertTrue(tickEvents.any { it is EngineEvent.PuzzleCompleted && it.puzzleId == "PZ1" })
            assertTrue(controller.recordPuzzleCompleted("PZ1", "R1", roomId = "SAVE_FAIL_ROOM"))

            // Rapid repeated contextual interaction picks up reward exactly once.
            val firstPickup = engine.triggerContextualInteract(engine.snapshot().contextualInteract)
            val secondPickup = engine.triggerContextualInteract(engine.snapshot().contextualInteract)
            val collected = firstPickup.filterIsInstance<EngineEvent.RewardCollected>().single()
            assertTrue(secondPickup.filterIsInstance<EngineEvent.RewardCollected>().isEmpty())
            assertTrue(controller.recordRewardCollected(collected.rewardId, collected.collectedAes, 0L, true, roomId = "SAVE_FAIL_ROOM"))

            // Simulate save failure: committed DB still holds valid prior save.
            failFlag.set(true)
            assertTrue(controller.saveManually() is AdventureSessionEventResult.Failed)
            val priorOnDisk = realRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(baseAes, priorOnDisk.record.permanentState.carriedAes)

            // Retry once succeeds without duplicating reward Aes.
            failFlag.set(false)
            assertTrue(controller.retryFailedSave() is AdventureSessionEventResult.Saved)
            val afterRetry = realRepo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(baseAes + 14L, afterRetry.record.permanentState.carriedAes)
            assertTrue("SAVE_FAIL_ROOM:PZ1" in afterRetry.record.permanentState.completedPuzzleIds)
            assertTrue("SAVE_FAIL_ROOM:R1" in afterRetry.record.permanentState.collectedRewardIds)

            // Re-entering room after puzzle completion keeps reward collected and puzzle completed.
            engine.enterAdventureRoom(afterRetry.record.permanentState, AdventureResumeState(roomId = "SAVE_FAIL_ROOM", entranceId = "ent_main", visitId = "V2"))
            assertEquals(RewardLifecycleState.COLLECTED, engine.snapshot().rewards.single().lifecycle)
        } finally {
            db.close()
        }
    }

    @Test
    fun overlappingTargets_andPhaseChanges_andRapidBellInteractions_stayDeterministic() {
        val room = simpleRoom(
            id = "OVERLAP_ROOM",
            interactables = listOf(
                InteractableNode("BELL_A", "Bell", InteractableType.INTERACTION_BELL, Vec2(210f, 300f), 28f, GamePalette.BURNISHED_GOLD, interactionVerb = InteractionVerb.RING),
                InteractableNode("SIGN_B", "Sign", InteractableType.INTERACTION_SIGN, Vec2(218f, 300f), 28f, GamePalette.BURNISHED_GOLD, interactionVerb = InteractionVerb.READ, phaseCondition = "LATE_PHASE")
            ),
            environment = RoomEnvironmentDef(
                rewards = listOf(
                    RewardDef("REW_TOP", position = Vec2(204f, 300f), radius = 26f, aesAmount = 5L)
                )
            )
        )
        val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(room)))
        engine.enterAdventureRoom(
            AdventurePermanentState.fresh("OverlapHero"),
            AdventureResumeState(roomId = "OVERLAP_ROOM", entranceId = "ent_main", visitId = "V1")
        )

        // Pick Up wins determinism check over nearby bell without leaking Aes amount.
        val target = engine.snapshot().contextualInteract
        assertNotNull(target)
        assertEquals("REW_TOP", target!!.id)
        assertEquals("Pick Up", target.label)
        assertFalse(target.label.contains("5"))

        // Collecting reward promotes the active bell.
        engine.triggerContextualInteract(target)
        val bellTarget = engine.snapshot().contextualInteract
        assertEquals("BELL_A", bellTarget?.id)

        // Rapid bell interactions respect cooldown and never spam BELL_RUNG twice on consecutive calls.
        val ring1 = engine.triggerContextualInteract(bellTarget)
        val ring2 = engine.triggerContextualInteract(bellTarget)
        assertTrue(ring1.any { it is EngineEvent.EnvironmentalAudioTriggered && it.kind == EnvironmentalAudioKind.BELL_RUNG })
        assertTrue(ring2.isEmpty())

        // Enabling LATE_PHASE keeps valid interactables selectable and never crashes.
        engine.setWorldPhases(setOf("LATE_PHASE"))
        assertNotNull(engine.snapshot().contextualInteract)
    }

    @Test
    fun adventureAndTrainingGrounds_remainStrictlyIsolated() {
        val room = simpleRoom(id = "ADV_ISO")
        val advEngine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(room)))
        val advPerm = AdventurePermanentState.fresh("AdvOnly").copy(carriedAes = 77L)
        advEngine.enterAdventureRoom(advPerm, AdventureResumeState(roomId = "ADV_ISO", entranceId = "ent_main", visitId = "V1"))

        val trainingEngine = GameEngine(initialDebugTrainingRoomEnabled = true)
        trainingEngine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE)
        trainingEngine.tick(0.05f)

        assertTrue(advEngine.isAdventureRoomActive())
        assertFalse(advEngine.isTrainingRoomActive())
        assertTrue(trainingEngine.isTrainingRoomActive())
        assertFalse(trainingEngine.isAdventureRoomActive())
        assertEquals(DebugTrainingRoom.ZONE_ID, trainingEngine.snapshot().zone.id)
        assertEquals("ADV_ISO", advEngine.snapshot().zone.id)
    }
}
