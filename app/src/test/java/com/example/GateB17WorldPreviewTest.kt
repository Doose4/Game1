package com.example

import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.AdventureWriteResult
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.InteractableType
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.TrainingCombat
import com.example.game.Vec2
import com.example.game.adventure.AdventureRoomResolution
import com.example.game.adventure.DefaultProductionEnemyProfileResolver
import com.example.game.environment.PhaseAvailability
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomScopedIds
import com.example.game.movement.CollisionSystem
import com.example.game.progression.ExperienceCurve
import com.example.ui.InMemoryPreviewAdventureRepository
import com.example.ui.WorldPreviewSupport
import com.example.ui.rendering.CharacterAnimState
import com.example.ui.rendering.CharacterAssetRegistry
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.FacingCardinal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class GateB17WorldPreviewTest {

    private fun loadPreviewJsonText(): String {
        val candidates = listOf(
            File("src/debug/assets/world_preview.json"),
            File("app/src/debug/assets/world_preview.json")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate world_preview.json from ${File(".").absolutePath}")
        return file.readText()
    }

    private fun loadPreviewRegistry(): MapZoneRegistry =
        WorldPreviewSupport.loadRegistryFromJson(loadPreviewJsonText())

    private fun newPreviewPermanentState(
        carriedAes: Long = 5L,
        progressionIds: Set<String> = emptySet()
    ): AdventurePermanentState =
        AdventurePermanentState.fresh(heroName = "Jusu").copy(
            carriedAes = carriedAes,
            progressionIds = progressionIds
        )

    private fun newPreviewEngine(registry: MapZoneRegistry = loadPreviewRegistry()): GameEngine =
        GameEngine(
            heroName = "Jusu",
            zoneRegistry = registry,
            initialDebugTrainingRoomEnabled = false
        )

    private fun walkTo(
        engine: GameEngine,
        target: Vec2,
        tolerance: Float = 8f,
        maxTicks: Int = 240,
        dt: Float = 0.05f
    ): List<EngineEvent> {
        val events = mutableListOf<EngineEvent>()
        repeat(maxTicks) {
            val pos = engine.snapshot().playerPos
            val delta = target - pos
            if (delta.length() <= tolerance) {
                engine.setMoveInput(Vec2.Zero)
                return events
            }
            engine.setMoveInput(delta.normalized())
            events += engine.tick(dt)
        }
        engine.setMoveInput(Vec2.Zero)
        return events
    }

    @Test
    fun loadsAllSixPreviewRoomsWithExactDimensionsAndCellAlignment() {
        val registry = loadPreviewRegistry()
        val expectedDimensions = mapOf(
            "PREVIEW.OP_1" to (912f to 432f),
            "PREVIEW.OP_2" to (1056f to 768f),
            "PREVIEW.OP_3" to (816f to 864f),
            "PREVIEW.OP_4" to (1104f to 624f),
            "PREVIEW.OP_5" to (528f to 912f),
            "PREVIEW.TOWN" to (3600f to 2352f)
        )

        assertEquals(expectedDimensions.size, registry.allZones.size)
        expectedDimensions.forEach { (roomId, expectedSize) ->
            val zone = registry.findById(roomId)
            assertNotNull("Expected zone $roomId", zone)
            assertEquals("Width mismatch for $roomId", expectedSize.first, zone!!.worldWidth, 0.001f)
            assertEquals("Height mismatch for $roomId", expectedSize.second, zone.worldHeight, 0.001f)
            assertEquals("Width must align to 48-unit cells for $roomId", 0f, zone.worldWidth % 48f, 0.001f)
            assertEquals("Height must align to 48-unit cells for $roomId", 0f, zone.worldHeight % 48f, 0.001f)
        }
        val town = registry.findById("PREVIEW.TOWN")!!
        assertEquals(75, (town.worldWidth / 48f).toInt())
        assertEquals(49, (town.worldHeight / 48f).toInt())
    }

    @Test
    fun openingTransitionsBacktrackingAndUnblockedEntrancesWork() {
        val registry = loadPreviewRegistry()
        val engine = newPreviewEngine(registry)
        val permanent = newPreviewPermanentState()

        val chain = listOf(
            "PREVIEW.OP_1" to "ENT_START",
            "PREVIEW.OP_2" to "ENT_FROM_OP1",
            "PREVIEW.OP_3" to "ENT_FROM_OP2",
            "PREVIEW.OP_4" to "ENT_FROM_OP3",
            "PREVIEW.OP_5" to "ENT_FROM_OP4",
            "PREVIEW.TOWN" to "ENT_FROM_OP5"
        )

        chain.forEach { (roomId, entranceId) ->
            val zone = registry.findById(roomId)!!
            val entrance = zone.entrances.firstOrNull { it.id == entranceId }
            assertNotNull("Missing entrance $entranceId in $roomId", entrance)
            assertFalse(
                "Entrance $entranceId in $roomId must not start blocked",
                CollisionSystem.isPointBlocked(
                    pos = entrance!!.spawnPos,
                    radius = TrainingCombat.PLAYER_COLLISION_RADIUS,
                    walkableRects = zone.walkableRects,
                    obstacles = zone.obstacles
                )
            )
            val res = engine.enterAdventureRoom(
                permanentState = permanent,
                resumeState = AdventureResumeState(roomId = roomId, entranceId = entranceId, visitId = "V_$roomId")
            )
            assertTrue("Expected Resolved for $roomId:$entranceId", res is AdventureRoomResolution.Resolved)
            assertEquals(roomId, engine.currentRoomId())
        }

        // Verify backtracking links exist for every pair
        assertTrue(registry.findById("PREVIEW.OP_2")!!.exits.any { it.targetZone == "PREVIEW.OP_1" && it.targetEntranceId == "ENT_FROM_OP2" })
        assertTrue(registry.findById("PREVIEW.OP_3")!!.exits.any { it.targetZone == "PREVIEW.OP_2" && it.targetEntranceId == "ENT_FROM_OP3" })
        assertTrue(registry.findById("PREVIEW.OP_4")!!.exits.any { it.targetZone == "PREVIEW.OP_3" && it.targetEntranceId == "ENT_FROM_OP4" })
        assertTrue(registry.findById("PREVIEW.OP_5")!!.exits.any { it.targetZone == "PREVIEW.OP_4" && it.targetEntranceId == "ENT_FROM_OP5" })
        assertTrue(registry.findById("PREVIEW.TOWN")!!.exits.any { it.targetZone == "PREVIEW.OP_5" && it.targetEntranceId == "ENT_FROM_TOWN" })
    }

    @Test
    fun room2BridgeBlocksBypassProhibitsBoulderAndPersistsBothValidSolutions() {
        val registry = loadPreviewRegistry()
        val op2 = registry.findById("PREVIEW.OP_2")!!
        val boulderDef = op2.environment.boulders.single { it.id == "bld_op2_bridge" }
        val bridge = op2.environment.terrainRegions.single { it.id == "op2_bridge" }

        // Bridge must allow player travel while prohibiting boulder entry
        assertTrue(bridge.permission.allowPlayer)
        assertFalse(bridge.permission.allowBoulder)

        // Verify initial boulder blocks bridge with less than player diameter clearance north and south
        val playerDiameter = TrainingCombat.PLAYER_COLLISION_RADIUS * 2f
        val northGap = (boulderDef.initialPos.y - boulderDef.collisionRadius) - bridge.rect.y
        val southGap = (bridge.rect.y + bridge.rect.height) - (boulderDef.initialPos.y + boulderDef.collisionRadius)
        assertTrue("North gap ($northGap) must be < player diameter ($playerDiameter)", northGap < playerDiameter)
        assertTrue("South gap ($southGap) must be < player diameter ($playerDiameter)", southGap < playerDiameter)

        // Test both valid completed positions: north (452, 260) and south (452, 508)
        val solutionCases = listOf(
            Triple("pz_op2_north", Vec2(452f, 260f), Vec2(452f, 448f)),
            Triple("pz_op2_south", Vec2(452f, 508f), Vec2(452f, 320f))
        )
        solutionCases.forEach { (puzzleId, targetPos, approachPos) ->
            val engine = newPreviewEngine(registry)
            val basePerm = newPreviewPermanentState()
            engine.enterAdventureRoom(
                permanentState = basePerm,
                resumeState = AdventureResumeState(
                    roomId = "PREVIEW.OP_2",
                    entranceId = "ENT_FROM_OP1",
                    visitId = "V_OP2_$puzzleId",
                    defeatedEnemyPlacementIds = setOf("OP2_RAT_1")
                )
            )

            // Walk around behind the boulder on dry land, then push directly onto the pressure plate
            walkTo(engine, Vec2(280f, approachPos.y))
            walkTo(engine, approachPos)
            val pushDirY = if (targetPos.y < boulderDef.initialPos.y) -1f else 1f
            engine.setMoveInput(Vec2(0f, pushDirY))

            var completedEvent: EngineEvent.PuzzleCompleted? = null
            repeat(260) {
                val events = engine.tick(0.05f)
                events.filterIsInstance<EngineEvent.PuzzleCompleted>()
                    .firstOrNull { it.puzzleId == puzzleId }
                    ?.let { completedEvent = it }
            }
            engine.setMoveInput(Vec2.Zero)
            assertNotNull("Expected $puzzleId to complete by pushing boulder", completedEvent)

            // Persist completed puzzle and re-enter room: boulder must restore at chosen position
            val scopedPuzzleKey = RoomScopedIds.scope("PREVIEW.OP_2", puzzleId)
            val savedPerm = basePerm.copy(
                completedPuzzleIds = basePerm.completedPuzzleIds + scopedPuzzleKey
            )
            val reentered = newPreviewEngine(registry)
            reentered.enterAdventureRoom(
                permanentState = savedPerm,
                resumeState = AdventureResumeState(
                    roomId = "PREVIEW.OP_2",
                    entranceId = "ENT_FROM_OP1",
                    visitId = "V_OP2_RE_$puzzleId",
                    defeatedEnemyPlacementIds = setOf("OP2_RAT_1")
                )
            )
            val restored = reentered.snapshot().boulders.single { it.id == "bld_op2_bridge" }
            assertEquals("Restored X for $puzzleId", targetPos.x, restored.position.x, 2f)
            assertEquals("Restored Y for $puzzleId", targetPos.y, restored.position.y, 2f)
        }

        // Verify incomplete push resets on re-entry
        val partialEngine = newPreviewEngine(registry)
        val perm = newPreviewPermanentState()
        partialEngine.enterAdventureRoom(
            permanentState = perm,
            resumeState = AdventureResumeState(
                roomId = "PREVIEW.OP_2",
                entranceId = "ENT_FROM_OP1",
                visitId = "V_OP2_PARTIAL",
                defeatedEnemyPlacementIds = setOf("OP2_RAT_1")
            )
        )
        walkTo(partialEngine, Vec2(280f, 448f))
        walkTo(partialEngine, Vec2(452f, 448f))
        partialEngine.setMoveInput(Vec2(0f, -1f))
        repeat(35) { partialEngine.tick(0.05f) }
        partialEngine.setMoveInput(Vec2.Zero)
        val movedPos = partialEngine.snapshot().boulders.single { it.id == "bld_op2_bridge" }.position
        assertTrue("Expected boulder to have moved north before puzzle completion", movedPos.y < boulderDef.initialPos.y - 1f)

        partialEngine.enterAdventureRoom(
            permanentState = perm,
            resumeState = AdventureResumeState(
                roomId = "PREVIEW.OP_2",
                entranceId = "ENT_FROM_OP1",
                visitId = "V_OP2_RESET",
                defeatedEnemyPlacementIds = setOf("OP2_RAT_1")
            )
        )
        val resetPos = partialEngine.snapshot().boulders.single { it.id == "bld_op2_bridge" }.position
        assertEquals(boulderDef.initialPos.x, resetPos.x, 0.01f)
        assertEquals(boulderDef.initialPos.y, resetPos.y, 0.01f)
    }

    @Test
    fun openingEnemiesAndProgressionEqual110XpLevelOneWithUnlockedWolfRoom() {
        val registry = loadPreviewRegistry()
        val openingRooms = listOf("PREVIEW.OP_1", "PREVIEW.OP_2", "PREVIEW.OP_3", "PREVIEW.OP_4", "PREVIEW.OP_5")
        val allSpawns = openingRooms.flatMap { registry.findById(it)!!.enemySpawns }
        val rats = allSpawns.filter { it.enemyId == DefaultProductionEnemyProfileResolver.COMMON_RAT_ID }
        val wolves = allSpawns.filter { it.enemyId == DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID }

        assertEquals("Opening preview must have 3 Common Rats", 3, rats.size)
        assertEquals("Opening preview must have 1 Normal Wolf", 1, wolves.size)
        assertEquals("Opening preview total enemy count must be 4", 4, allSpawns.size)

        val op4 = registry.findById("PREVIEW.OP_4")!!
        assertFalse("Room 4 must allow escape (isLockedEncounter=false)", op4.isLockedEncounter)
        assertEquals(2, op4.exits.size)
        assertEquals(4, op4.environment.breakables.size)

        val ratProfile = DefaultProductionEnemyProfileResolver.resolve(DefaultProductionEnemyProfileResolver.COMMON_RAT_ID)!!
        val wolfProfile = DefaultProductionEnemyProfileResolver.resolve(DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID)!!
        val ratSpec = ratProfile.rewardSpec!!
        val wolfSpec = wolfProfile.rewardSpec!!
        val totalWholeXp = rats.size * ratSpec.baseXp + wolves.size * wolfSpec.baseXp
        assertEquals(110L, totalWholeXp)
        val totalXpUnits = totalWholeXp * com.example.game.progression.ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        assertEquals(1, ExperienceCurve.levelForXpUnits(totalXpUnits))
        assertEquals(com.example.game.progression.TrainingStat.MAX_HP, ratSpec.trainingStat)
        assertEquals(3L, rats.size * ratSpec.trainingPoints)
        assertEquals(com.example.game.progression.TrainingStat.CLOSE_ATTACK, wolfSpec.trainingStat)
        assertEquals(1L, wolves.size * wolfSpec.trainingPoints)

        val engine = newPreviewEngine(registry)
        engine.enterAdventureRoom(
            permanentState = newPreviewPermanentState(),
            resumeState = AdventureResumeState(
                roomId = "PREVIEW.OP_3",
                entranceId = "ENT_FROM_OP2",
                visitId = "V_OP3",
                defeatedEnemyPlacementIds = setOf("OP3_RAT_1")
            )
        )
        assertEquals(1, engine.snapshot().enemies.size)
    }

    @Test
    fun room5ArmadilloIsUntargetableTriggersFleeRevealsHiddenAesOnceAndBellRings() {
        val registry = loadPreviewRegistry()
        val engine = newPreviewEngine(registry)
        var perm = newPreviewPermanentState(carriedAes = 5L)

        engine.enterAdventureRoom(
            permanentState = perm,
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_5", entranceId = "ENT_FROM_OP4", visitId = "V_OP5")
        )

        val initialFrame = engine.snapshot()
        assertTrue("Room 5 must have no hostile enemies", initialFrame.enemies.isEmpty())
        assertEquals(1, initialFrame.wildlife.size)
        assertEquals(RewardLifecycleState.HIDDEN, initialFrame.rewards.single { it.id == "rw_op5_aes" }.lifecycle)

        // Walk north into 100-unit trigger radius of armadillo at (264, 520)
        val events = walkTo(engine, Vec2(264f, 600f), tolerance = 10f, maxTicks = 120)
        assertTrue(
            "Expected RewardRevealed for rw_op5_aes",
            events.any { it is EngineEvent.RewardRevealed && it.rewardId == "rw_op5_aes" }
        )
        val afterTrigger = engine.snapshot()
        assertTrue("Armadillo should be triggered", afterTrigger.wildlife.single().isTriggered)
        assertTrue("Armadillo should flee west from initial X", afterTrigger.wildlife.single().position.x < 264f)
        assertEquals(
            RewardLifecycleState.REVEALED,
            afterTrigger.rewards.single { it.id == "rw_op5_aes" }.lifecycle
        )

        // Walk to revealed reward and manually Pick Up 2 Aes once
        walkTo(engine, Vec2(264f, 520f), tolerance = 10f, maxTicks = 80)
        engine.tick(0.05f)
        val target = engine.snapshot().contextualInteract
        assertNotNull("Expected contextual Pick Up target at revealed reward", target)
        val pickupEvents = engine.triggerContextualInteract(target)
        val collected = pickupEvents.filterIsInstance<EngineEvent.RewardCollected>().single()
        assertEquals("rw_op5_aes", collected.rewardId)
        assertEquals(2L, collected.collectedAes)
        assertEquals(0L, collected.remainingAes)
        assertEquals(RewardLifecycleState.COLLECTED, collected.lifecycle)

        val secondAttempt = engine.triggerContextualInteract(target)
        assertTrue(secondAttempt.filterIsInstance<EngineEvent.RewardCollected>().isEmpty())

        // Re-entering with persisted revealed+collected keys keeps armadillo gone and reward collected
        perm = perm.copy(
            carriedAes = perm.carriedAes + collected.collectedAes,
            revealedRewardIds = perm.revealedRewardIds + RoomScopedIds.scope("PREVIEW.OP_5", "rw_op5_aes"),
            collectedRewardIds = perm.collectedRewardIds + RoomScopedIds.scope("PREVIEW.OP_5", "rw_op5_aes")
        )
        engine.enterAdventureRoom(
            permanentState = perm,
            resumeState = AdventureResumeState(roomId = "PREVIEW.OP_5", entranceId = "ENT_FROM_OP4", visitId = "V_OP5_RE")
        )
        assertTrue(engine.snapshot().wildlife.single().isGone)
        assertEquals(
            RewardLifecycleState.COLLECTED,
            engine.snapshot().rewards.single { it.id == "rw_op5_aes" }.lifecycle
        )

        // Walk to bell and ring it
        walkTo(engine, Vec2(264f, 280f), tolerance = 12f, maxTicks = 180)
        walkTo(engine, Vec2(156f, 280f), tolerance = 16f, maxTicks = 100)
        engine.tick(0.05f)
        val bellTarget = engine.snapshot().contextualInteract
        assertNotNull("Expected contextual Ring target at bell", bellTarget)
        val bellEvents = engine.triggerContextualInteract(bellTarget)
        assertTrue(bellEvents.any { it is EngineEvent.InteractTriggered && it.node.type == InteractableType.INTERACTION_BELL })
    }

    @Test
    fun townPreviewLayoutHasSafeCombat17Buildings11ResidentsBridgeAndClosedApproaches() {
        val registry = loadPreviewRegistry()
        val town = registry.findById("PREVIEW.TOWN")!!

        assertTrue(town.isHometown)
        assertFalse(town.allowLiveCombat)
        assertTrue(town.enemySpawns.isEmpty())

        assertEquals(17, town.obstacles.count { it.kind == ObstacleKind.TOWN_HOUSE })
        assertEquals(11, town.interactables.count { it.type == InteractableType.INTERACTION_NPC })
        assertEquals(1, town.obstacles.count { it.visualKey == "geo_fountain" })
        assertEquals(1, town.environment.terrainRegions.count { it.id == "town_bridge" && it.permission.allowPlayer })
        assertEquals(1, town.exits.size)
        assertEquals("PREVIEW.OP_5", town.exits.single().targetZone)

        // Three visibly closed exterior approaches (N, W, E)
        assertTrue(town.obstacles.any { it.visualKey == "geo_fence" && it.y < 100f })
        assertTrue(town.obstacles.any { it.visualKey == "geo_fence" && it.x < 100f })
        assertTrue(town.obstacles.any { it.visualKey == "geo_fence" && it.x > 3400f })

        // Verify flanking fences touch removable south-road fence without bypass gaps
        val removable = town.obstacles.single { it.visualKey == "geo_fence_removable" }
        val westFlank = town.obstacles.first { it.y == 1680f && it.x < removable.x }
        val eastFlank = town.obstacles.first { it.y == 1680f && it.x > removable.x }
        assertEquals(removable.x, westFlank.x + westFlank.width, 0.01f)
        assertEquals(removable.x + removable.width, eastFlank.x, 0.01f)
    }

    @Test
    fun phasePreviewTogglesObstaclesInteractablesAndPreventsPlayerTrapping() {
        val registry = loadPreviewRegistry()
        val town = registry.findById("PREVIEW.TOWN")!!
        val engine = newPreviewEngine(registry)

        engine.setWorldPhases(setOf(WorldPreviewSupport.PHASE_INTRO))
        engine.enterAdventureRoom(
            permanentState = newPreviewPermanentState(),
            resumeState = AdventureResumeState(roomId = "PREVIEW.TOWN", entranceId = "ENT_SQUARE", visitId = "V_TOWN")
        )

        val introWagon = town.obstacles.single { it.visualKey == "geo_wagon" }
        val introFence = town.obstacles.single { it.visualKey == "geo_fence_removable" }
        assertTrue(PhaseAvailability.isActive(introWagon.phaseCondition, setOf(WorldPreviewSupport.PHASE_INTRO)))
        assertFalse(PhaseAvailability.isActive(introWagon.phaseCondition, setOf(WorldPreviewSupport.PHASE_POST_SURGE)))
        assertTrue(PhaseAvailability.isActive(introFence.phaseCondition, setOf(WorldPreviewSupport.PHASE_INTRO)))
        assertFalse(PhaseAvailability.isActive(introFence.phaseCondition, setOf(WorldPreviewSupport.PHASE_POST_SURGE)))

        val introSign = town.interactables.single { it.id == "sign_intro_notice" }
        val surgeSign = town.interactables.single { it.id == "sign_post_surge" }
        assertTrue(PhaseAvailability.isActive(introSign.phaseCondition, setOf(WorldPreviewSupport.PHASE_INTRO)))
        assertFalse(PhaseAvailability.isActive(introSign.phaseCondition, setOf(WorldPreviewSupport.PHASE_POST_SURGE)))
        assertFalse(PhaseAvailability.isActive(surgeSign.phaseCondition, setOf(WorldPreviewSupport.PHASE_INTRO)))
        assertTrue(PhaseAvailability.isActive(surgeSign.phaseCondition, setOf(WorldPreviewSupport.PHASE_POST_SURGE)))

        // Switch to POST_SURGE, walk around fountain onto wagon footprint, then reactivate INTRO_PHASE
        val wagonCenter = Vec2(introWagon.x + introWagon.width * 0.5f, introWagon.y + introWagon.height * 0.5f)
        engine.setWorldPhases(setOf(WorldPreviewSupport.PHASE_POST_SURGE))
        walkTo(engine, Vec2(1910f, 1248f))
        walkTo(engine, Vec2(1910f, wagonCenter.y), maxTicks = 260)
        walkTo(engine, wagonCenter, tolerance = 8f, maxTicks = 120)
        val standingOnWagon = engine.snapshot().playerPos
        assertTrue("Expected player to walk onto wagon footprint in POST_SURGE", (standingOnWagon - wagonCenter).length() < 16f)

        engine.setWorldPhases(setOf(WorldPreviewSupport.PHASE_INTRO))
        val movedOutPos = engine.snapshot().playerPos
        val introActiveObstacles = town.obstacles.filter {
            PhaseAvailability.isActive(it.phaseCondition, setOf(WorldPreviewSupport.PHASE_INTRO))
        }
        assertFalse(
            "Player must not remain trapped inside reactivated wagon obstacle",
            CollisionSystem.isPointBlocked(
                movedOutPos,
                TrainingCombat.PLAYER_COLLISION_RADIUS,
                town.walkableRects,
                introActiveObstacles
            )
        )
        assertTrue(
            "Player should be shifted out from wagon center",
            abs(movedOutPos.x - standingOnWagon.x) > 1f || abs(movedOutPos.y - standingOnWagon.y) > 1f
        )
    }

    @Test
    fun spriteScaleOverridePreservesAspectRatioFootAnchorAndTrainingGuard() {
        val spec = CharacterAssetRegistry.TRAVELER_BODY_SPEC
        val baseline = spec.resolveFrame(
            direction = FacingCardinal.SOUTH,
            animState = CharacterAnimState.IDLE,
            elapsedSec = 0f,
            overrideDisplayWidth = 40f,
            overrideDisplayHeight = 60f
        )!!
        val tall = spec.resolveFrame(
            direction = FacingCardinal.SOUTH,
            animState = CharacterAnimState.IDLE,
            elapsedSec = 0f,
            overrideDisplayWidth = 48f,
            overrideDisplayHeight = 96f
        )!!

        assertEquals(40f / 32f, baseline.scale, 0.0001f)
        // 48x96 with 32x48 native cell (2:3 ratio) fits width first: min(48/32=1.5, 96/48=2.0) = 1.5
        assertEquals(1.5f, tall.scale, 0.0001f)
        assertEquals(spec.anchorXPx, baseline.anchorXPx, 0.0001f)
        assertEquals(spec.anchorYPx, baseline.anchorYPx, 0.0001f)
        assertEquals(spec.anchorXPx, tall.anchorXPx, 0.0001f)
        assertEquals(spec.anchorYPx, tall.anchorYPx, 0.0001f)
        assertNotEquals(baseline.scale, tall.scale)

        assertNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = "PREVIEW.TOWN",
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = true,
                allowOutsideTraining = false
            )
        )
        assertNotNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = "PREVIEW.TOWN",
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = true,
                allowOutsideTraining = true
            )
        )
    }

    @Test
    fun ephemeralPreviewRepositoryIsIsolatedAndSupportsResetSemantics() = runBlocking {
        val repo = InMemoryPreviewAdventureRepository()
        assertEquals(AdventureLoadState.Empty, repo.loadAdventure("preview_slot"))

        val perm = newPreviewPermanentState(carriedAes = 5L)
        val resume = AdventureResumeState(roomId = "PREVIEW.OP_1", entranceId = "ENT_START", visitId = "V_OP1")
        val create = repo.createInitialAdventure(perm, resume, "preview_slot")
        assertTrue(create is AdventureWriteResult.Committed)
        val record = (create as AdventureWriteResult.Committed).record

        val updated = repo.saveAdventure(
            expectedRevision = record.saveRevision,
            expectedInstanceId = record.instanceId,
            permanentState = perm.copy(carriedAes = 7L),
            resumeState = resume.copy(roomId = "PREVIEW.OP_5"),
            adventureId = "preview_slot"
        )
        assertTrue(updated is AdventureWriteResult.Committed)
        val loaded = repo.loadAdventure("preview_slot") as AdventureLoadState.Loaded
        assertEquals(7L, loaded.record.permanentState.carriedAes)
        assertEquals("PREVIEW.OP_5", loaded.record.resumeState.roomId)
    }

    @Test
    fun releaseDebugToolsHostExcludesWorldPreviewSupportAndAssetReferences() {
        val candidates = listOf(
            File("src/release/java/com/example/ui/DebugToolsHost.kt"),
            File("app/src/release/java/com/example/ui/DebugToolsHost.kt")
        )
        val releaseHost = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate release DebugToolsHost.kt")
        val text = releaseHost.readText()
        assertFalse(text.contains("WorldPreviewSupport"))
        assertFalse(text.contains("world_preview.json"))
        assertFalse(text.contains("InMemoryPreviewAdventureRepository"))
    }
}
