package com.example

import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.example.data.CampaignRepository
import com.example.data.CampaignSave
import com.example.game.CardinalDirection
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.InteractableType
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.ui.CampaignLoadState
import com.example.ui.CombatPadPreset
import com.example.ui.GameViewModel
import com.example.ui.isDebugTrainingRoomEnabled
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DebugTrainingRoomTest {

    @Test
    fun debugNeutralPreview_redirectsTownNorthExitToTrainingGrounds() {
        val originalTown = WorldZones.get(ZoneId.TOWN_HAVEN)
        val originalNorth = originalTown.exits.first { it.direction == CardinalDirection.NORTH }
        val enabled = isDebugTrainingRoomEnabled(
            preset = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW,
            isDebug = true
        )
        assertTrue(enabled)

        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = enabled
        )
        val northExit = engine.snapshot().zone.exits.first { it.direction == CardinalDirection.NORTH }

        assertEquals(DebugTrainingRoom.TITLE, northExit.label)
        assertEquals(DebugTrainingRoom.ZONE_ID, northExit.targetZone)
        assertEquals(originalNorth.position, northExit.position)
        assertEquals(originalNorth.radius, northExit.radius, 0.001f)
        assertEquals(originalNorth.accentColorArgb, northExit.accentColorArgb)
        assertEquals(DebugTrainingRoom.DEFAULT_SPAWN, northExit.spawnPos)
    }

    @Test
    fun releaseBuild_alwaysDisablesTrainingRoomAndRetainsNorth1() {
        CombatPadPreset.entries.forEach { preset ->
            val enabled = isDebugTrainingRoomEnabled(preset = preset, isDebug = false)
            assertFalse("Release mode must disable training room for $preset", enabled)

            val engine = GameEngine(
                initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
                initialDebugTrainingRoomEnabled = enabled
            )
            val northExit = engine.snapshot().zone.exits.first { it.direction == CardinalDirection.NORTH }
            assertEquals(ZoneId.NORTH_1.name, northExit.targetZone)
            assertEquals("N: Zephyr Outskirts", northExit.label)
        }
    }

    @Test
    fun allOtherDebugPresets_retainNorth1Routing() {
        val nonPreviewPresets = CombatPadPreset.entries.filterNot { it.isNeutralGesturePreview }
        assertEquals(7, nonPreviewPresets.size)

        nonPreviewPresets.forEach { preset ->
            val enabled = isDebugTrainingRoomEnabled(preset = preset, isDebug = true)
            assertFalse("Preset $preset must not enable training room", enabled)

            val engine = GameEngine(
                initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
                initialDebugTrainingRoomEnabled = enabled
            )
            val northExit = engine.snapshot().zone.exits.first { it.direction == CardinalDirection.NORTH }
            assertEquals(ZoneId.NORTH_1.name, northExit.targetZone)
            assertEquals("N: Zephyr Outskirts", northExit.label)
        }
    }

    @Test
    fun townEastWestSouthExits_remainUnchangedWhenTrainingRoomEnabled() {
        val originalExits = WorldZones.get(ZoneId.TOWN_HAVEN).exits
            .filterNot { it.direction == CardinalDirection.NORTH }
            .associateBy { it.direction }

        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        val activeExits = engine.snapshot().zone.exits
            .filterNot { it.direction == CardinalDirection.NORTH }
            .associateBy { it.direction }

        assertEquals(originalExits, activeExits)
    }

    @Test
    fun walkingThroughNorthExit_entersEmptyTrainingRoomWithoutBouncingOrEvents() {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )

        val enterEvents = walkNorthUntilZoneChanges(engine)
        assertTrue("Expected no ZoneChanged event entering training room", enterEvents.none { it is EngineEvent.ZoneChanged })
        assertTrue("Expected no rewards or progression events", enterEvents.isEmpty())

        val frame = engine.snapshot()
        assertEquals(DebugTrainingRoom.ZONE_ID, frame.zone.id)
        assertEquals(DebugTrainingRoom.TITLE, frame.zone.title)
        assertTrue(frame.zone.isSafeZone)
        assertFalse(frame.zone.isLairCorruptionActive)
        assertEquals(1, frame.enemies.size)
        val target = frame.enemies.first()
        assertTrue(target.isTrainingTarget)
        assertEquals(DebugTrainingRoom.TRAINING_TARGET_POSITION, target.position)
        assertEquals(DebugTrainingRoom.TRAINING_TARGET_MAX_HP, target.hp)
        assertEquals(DebugTrainingRoom.TRAINING_TARGET_MAX_HP, target.maxHp)
        assertTrue(frame.zone.enemySpawns.isEmpty())
        assertTrue(frame.zone.obstacles.isEmpty())
        assertEquals(1, frame.zone.interactables.size)
        val controller = frame.zone.interactables.first()
        assertEquals(InteractableType.TRAINING_CONTROLLER, controller.type)
        assertEquals(DebugTrainingRoom.TRAINING_CONTROLLER_POSITION, controller.position)
        assertNull(frame.zone.compassOrder)
        assertNull(frame.zone.compassDescription)
        assertNull(frame.zone.compassRegion)
        assertEquals(1, frame.zone.exits.size)
        assertEquals(CardinalDirection.SOUTH, frame.zone.exits.first().direction)
        assertEquals(DebugTrainingRoom.RETURN_EXIT_LABEL, frame.zone.exits.first().label)
        assertEquals(ZoneId.TOWN_HAVEN.name, frame.zone.exits.first().targetZone)
        assertEquals(DebugTrainingRoom.DEFAULT_SPAWN, frame.playerPos)
        assertEquals(DebugTrainingRoom.INITIAL_FACING, frame.playerFacing)

        // Idle ticks must not immediately bounce back out.
        repeat(20) {
            val idleEvents = engine.tick(0.05f)
            assertTrue(idleEvents.isEmpty())
            assertEquals(DebugTrainingRoom.ZONE_ID, engine.snapshot().zone.id)
        }
    }

    @Test
    fun southernExit_returnsToHavenreachWithoutBouncingAndSupportsRepeatedRoundTrips() {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )

        repeat(3) { cycle ->
            val enterEvents = walkNorthUntilZoneChanges(engine)
            assertEquals("Cycle $cycle enter zone", DebugTrainingRoom.ZONE_ID, engine.snapshot().zone.id)
            assertTrue(enterEvents.none { it is EngineEvent.ZoneChanged })
            // Hold north briefly after entry to confirm no accidental bounce.
            repeat(10) {
                assertTrue(engine.tick(0.04f).isEmpty())
                assertEquals(DebugTrainingRoom.ZONE_ID, engine.snapshot().zone.id)
            }
            engine.setMoveInput(Vec2.Zero)

            val returnEvents = walkSouthUntilZoneChanges(engine)
            val returned = engine.snapshot()
            assertEquals("Cycle $cycle return zone", ZoneId.TOWN_HAVEN.name, returned.zone.id)
            assertEquals(DebugTrainingRoom.TOWN_RETURN_SPAWN, returned.playerPos)
            assertTrue(returnEvents.none { it is EngineEvent.ZoneChanged })

            // Verify spawn is outside the north exit's 44f trigger and 58f reentry band.
            val townNorth = returned.zone.exits.first { it.direction == CardinalDirection.NORTH }
            assertTrue(returned.playerPos.distanceTo(townNorth.position) > townNorth.radius + 14f)

            // Idle ticks in Havenreach must not immediately re-enter the training room.
            repeat(20) {
                assertTrue(engine.tick(0.05f).isEmpty())
                assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
            }
        }
    }

    @Test
    fun switchingOffPreviewWhileInsideTrainingRoom_returnsSafelyToHavenreachWithoutResettingState() {
        val engine = GameEngine(
            initialSave = CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                defeatedBosses = listOf("MINI_NORTH_AIR"),
                unlockedSigils = listOf("AIR")
            ),
            initialDebugTrainingRoomEnabled = true
        )
        engine.selectElement(ElementType.WATER)
        assertTrue(engine.castSpell(ElementType.WATER, SpellTier.FAST))
        val cdBefore = engine.snapshot().elementCooldowns[ElementType.WATER] ?: 0f
        assertTrue(cdBefore > 0f)

        walkNorthUntilZoneChanges(engine)
        assertEquals(DebugTrainingRoom.ZONE_ID, engine.snapshot().zone.id)
        val hpBefore = engine.snapshot().playerHp
        val maxHpBefore = engine.snapshot().playerMaxHp
        val elementBefore = engine.snapshot().selectedElement
        val sigilsBefore = engine.snapshot().unlockedSigilElements

        assertTrue(engine.setDebugTrainingRoomEnabled(false))

        val after = engine.snapshot()
        assertEquals(ZoneId.TOWN_HAVEN.name, after.zone.id)
        assertEquals(WorldZones.get(ZoneId.TOWN_HAVEN).defaultSpawn, after.playerPos)
        val restoredNorth = after.zone.exits.first { it.direction == CardinalDirection.NORTH }
        assertEquals(ZoneId.NORTH_1.name, restoredNorth.targetZone)
        assertEquals("N: Zephyr Outskirts", restoredNorth.label)
        assertEquals(hpBefore, after.playerHp)
        assertEquals(maxHpBefore, after.playerMaxHp)
        assertEquals(elementBefore, after.selectedElement)
        assertEquals(sigilsBefore, after.unlockedSigilElements)
        assertTrue((after.elementCooldowns[ElementType.WATER] ?: 0f) > 0f)
    }

    @Test
    fun viewModel_isolatesTrainingRoomFromSavesDiscoveryAndFastTravel() {
        val repo = InMemoryCampaignRepository(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                discoveredZones = listOf(ZoneId.TOWN_HAVEN.name),
                aetherShards = 42
            )
        )
        val store = ViewModelStore()
        val vm = GameViewModel(repository = repo, defaultHeroName = "Tester")
        store.put("vm", vm)
        try {
            // Exercise enabling training room BEFORE bootstrap finishes creating GameEngine.
            vm.setDebugTrainingRoomEnabled(true)
            shadowOf(Looper.getMainLooper()).idle()

            val ready = vm.loadState.value as CampaignLoadState.Ready
            assertEquals(ZoneId.TOWN_HAVEN.name, ready.save.currentZoneId)
            assertEquals(listOf(ZoneId.TOWN_HAVEN.name), ready.save.discoveredZones)
            assertEquals(42, ready.save.aetherShards)

            // Engine initialized with the cached flag immediately routes north exit to Training Grounds.
            val frame = vm.worldFrame.value!!
            assertEquals(
                DebugTrainingRoom.ZONE_ID,
                frame.zone.exits.first { it.direction == CardinalDirection.NORTH }.targetZone
            )

            // Training Grounds never appears in campaign fast travel and cannot be warped to.
            assertTrue(vm.availableZones.none { it.id == DebugTrainingRoom.ZONE_ID })
            assertTrue(vm.availableZones.none { it.title == DebugTrainingRoom.TITLE })
            vm.fastTravelTo(DebugTrainingRoom.ZONE_ID)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(ZoneId.TOWN_HAVEN.name, repo.lastSaved.currentZoneId)
            assertFalse(DebugTrainingRoom.ZONE_ID in repo.lastSaved.discoveredZones)
            assertEquals(ZoneId.TOWN_HAVEN.name, vm.worldFrame.value!!.zone.id)

            // Switching off restores normal NORTH_1 exit immediately.
            vm.setDebugTrainingRoomEnabled(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(
                ZoneId.NORTH_1.name,
                vm.worldFrame.value!!.zone.exits.first { it.direction == CardinalDirection.NORTH }.targetZone
            )
        } finally {
            store.clear()
        }
    }

    @Test
    fun savedOrFallbackInitWithTrainingZoneId_resumesSafelyAtHavenreachSquare() {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = DebugTrainingRoom.ZONE_ID),
            initialDebugTrainingRoomEnabled = true
        )
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)

        engine.warpToZone(DebugTrainingRoom.ZONE_ID)
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
    }

    @Test
    fun campaignZoneDefinitions_remainUnchangedAfterEnablingAndDisablingOverride() {
        val snapshotBefore = WorldZones.allZones
        val townBefore = WorldZones.get(ZoneId.TOWN_HAVEN)

        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        assertEquals(
            DebugTrainingRoom.ZONE_ID,
            engine.snapshot().zone.exits.first { it.direction == CardinalDirection.NORTH }.targetZone
        )
        engine.setDebugTrainingRoomEnabled(false)
        assertEquals(
            ZoneId.NORTH_1.name,
            engine.snapshot().zone.exits.first { it.direction == CardinalDirection.NORTH }.targetZone
        )

        assertEquals(snapshotBefore, WorldZones.allZones)
        assertEquals(townBefore, WorldZones.get(ZoneId.TOWN_HAVEN))
        assertNull(WorldZones.findById(DebugTrainingRoom.ZONE_ID))
    }

    private fun walkNorthUntilZoneChanges(engine: GameEngine): List<EngineEvent> {
        val startZone = engine.snapshot().zone.id
        engine.setMoveInput(Vec2(0f, -1f))
        val events = mutableListOf<EngineEvent>()
        repeat(120) {
            events += engine.tick(0.04f)
            if (engine.snapshot().zone.id != startZone) {
                engine.setMoveInput(Vec2.Zero)
                return events
            }
        }
        engine.setMoveInput(Vec2.Zero)
        throw AssertionError("Player never left $startZone walking north.")
    }

    private fun walkSouthUntilZoneChanges(engine: GameEngine): List<EngineEvent> {
        val startZone = engine.snapshot().zone.id
        engine.setMoveInput(Vec2(0f, 1f))
        val events = mutableListOf<EngineEvent>()
        repeat(120) {
            events += engine.tick(0.04f)
            if (engine.snapshot().zone.id != startZone) {
                engine.setMoveInput(Vec2.Zero)
                return events
            }
        }
        engine.setMoveInput(Vec2.Zero)
        throw AssertionError("Player never left $startZone walking south.")
    }

    private class InMemoryCampaignRepository(initial: CampaignSave) : CampaignRepository {
        private val flow = MutableStateFlow<CampaignSave?>(initial)
        var lastSaved: CampaignSave = initial
            private set

        override fun observePrimarySave(): Flow<CampaignSave?> = flow

        override suspend fun ensurePrimarySave(defaultHeroName: String): Result<CampaignSave> =
            Result.success(flow.value!!)

        override suspend fun saveProgress(save: CampaignSave): Result<Unit> {
            lastSaved = save
            flow.value = save
            return Result.success(Unit)
        }

        override suspend fun saveUpgrades(save: CampaignSave): Result<Unit> = saveProgress(save)

        override suspend fun resetCampaign(heroName: String): Result<Unit> = Result.success(Unit)
    }
}
