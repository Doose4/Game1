package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.RoomAdventureRepository
import com.example.data.VeiledCompassDatabase
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapZoneRegistry
import com.example.game.Vec2
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.content.ZoneContentLoader
import com.example.game.content.ZoneValidationException
import com.example.game.content.ZoneValidationWarning
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomScopedIds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GateB14EnvironmentalContentTest {

    private fun twoRoomSyntheticJson(
        boulderVisualKey: String = "missing_boulder_art",
        includeExtraPhaseBoulder: Boolean = true
    ): String {
        val extraBoulder = if (includeExtraPhaseBoulder) {
            """
            ,{
              "id": "BLD_PHASE",
              "initialPos": { "x": 200, "y": 420 },
              "collisionRadius": 22,
              "sizeCategory": "LARGE",
              "visualBounds": { "width": 52, "height": 72 },
              "phaseCondition": "POST_SURGE"
            }
            """.trimIndent()
        } else ""

        return """
        {
          "schemaVersion": 1,
          "zones": [
            {
              "id": "SYN_ROOM_A",
              "title": "Synthetic Atrium",
              "subtitle": "Multi-Entrance Test",
              "virtueTheme": "Order",
              "difficultyLabel": "Safe",
              "worldWidth": 960,
              "worldHeight": 576,
              "groundBaseColor": "#FF202633",
              "groundAccentColor": "#FF39465E",
              "particleColor": "#FF9EB2D6",
              "defaultSpawn": { "x": 144, "y": 288 },
              "isSafeZone": true,
              "walkableRects": [{ "x": 0, "y": 0, "width": 960, "height": 576 }],
              "obstacles": [],
              "entrances": [
                { "id": "ent_west", "spawnPos": { "x": 144, "y": 288 }, "facing": { "x": 1, "y": 0 } },
                { "id": "ent_east", "spawnPos": { "x": 816, "y": 288 }, "facing": { "x": -1, "y": 0 } }
              ],
              "exits": [
                {
                  "label": "To Hall B",
                  "direction": "EAST",
                  "position": { "x": 910, "y": 288 },
                  "radius": 36,
                  "targetZone": "SYN_ROOM_B",
                  "targetEntranceId": "ent_west",
                  "spawnPos": { "x": 144, "y": 288 },
                  "accentColor": "#FFD4B26A"
                }
              ],
              "interactables": [
                {
                  "id": "SIGN_01",
                  "label": "Trial Notice",
                  "type": "INTERACTION_SIGN",
                  "position": { "x": 160, "y": 200 },
                  "radius": 28,
                  "accentColor": "#FFD4B26A",
                  "interactionVerb": "READ",
                  "phaseCondition": "ALL"
                },
                {
                  "id": "BELL_01",
                  "label": "Bronze Bell",
                  "type": "INTERACTION_BELL",
                  "position": { "x": 260, "y": 200 },
                  "radius": 28,
                  "accentColor": "#FFD4B26A",
                  "interactionVerb": "RING",
                  "phaseCondition": "INTRO_PHASE"
                }
              ],
              "enemySpawns": [],
              "environment": {
                "terrainRegions": [
                  {
                    "id": "WATER_TOP",
                    "rect": { "x": 432, "y": 0, "width": 96, "height": 240 },
                    "kind": "WATER_HAZARD",
                    "permissionPreset": "IMPASSABLE"
                  },
                  {
                    "id": "BRIDGE_MID",
                    "rect": { "x": 432, "y": 240, "width": 96, "height": 96 },
                    "kind": "BRIDGE",
                    "permissionPreset": "BRIDGE"
                  },
                  {
                    "id": "WATER_BOT",
                    "rect": { "x": 432, "y": 336, "width": 96, "height": 240 },
                    "kind": "WATER_HAZARD",
                    "permissionPreset": "IMPASSABLE"
                  }
                ],
                "boulders": [
                  {
                    "id": "BLD_01",
                    "initialPos": { "x": 360, "y": 288 },
                    "collisionRadius": 22,
                    "sizeCategory": "MEDIUM",
                    "visualBounds": { "width": 48, "height": 58, "spriteKey": "$boulderVisualKey" },
                    "puzzleId": "PUZ_01",
                    "completedPositions": [
                      { "x": 640, "y": 200 },
                      { "x": 640, "y": 360 }
                    ]
                  }
                  $extraBoulder
                ],
                "breakables": [
                  {
                    "id": "BRK_01",
                    "kind": "BREAKABLE_BRANCH",
                    "position": { "x": 200, "y": 288 },
                    "collisionRadius": 20,
                    "sizeCategory": "SMALL",
                    "visualBounds": { "width": 44, "height": 50 },
                    "revealedRewardId": "REW_01"
                  }
                ],
                "plates": [
                  { "id": "PLT_01", "position": { "x": 640, "y": 200 }, "radius": 24, "puzzleId": "PUZ_01" },
                  { "id": "PLT_02", "position": { "x": 640, "y": 360 }, "radius": 24, "puzzleId": "PUZ_01" }
                ],
                "rewards": [
                  {
                    "id": "REW_01",
                    "position": { "x": 200, "y": 288 },
                    "radius": 24,
                    "aesAmount": 11,
                    "startsHidden": true,
                    "revealedByBreakableId": "BRK_01"
                  },
                  {
                    "id": "REW_02",
                    "position": { "x": 740, "y": 288 },
                    "radius": 24,
                    "aesAmount": 15,
                    "startsHidden": true,
                    "revealedByPuzzleId": "PUZ_01"
                  }
                ],
                "puzzles": [
                  {
                    "id": "PUZ_01",
                    "requiredPlateIds": ["PLT_01", "PLT_02"],
                    "continuousOccupancy": true,
                    "permanent": true,
                    "completedBoulderPositions": { "BLD_01": { "x": 640, "y": 200 } },
                    "revealedRewardId": "REW_02"
                  }
                ]
              }
            },
            {
              "id": "SYN_ROOM_B",
              "title": "Synthetic Annex",
              "subtitle": "Reused Local IDs",
              "virtueTheme": "Resolve",
              "difficultyLabel": "Safe",
              "worldWidth": 768,
              "worldHeight": 576,
              "groundBaseColor": "#FF202633",
              "groundAccentColor": "#FF39465E",
              "particleColor": "#FF9EB2D6",
              "defaultSpawn": { "x": 144, "y": 288 },
              "isSafeZone": true,
              "walkableRects": [{ "x": 0, "y": 0, "width": 768, "height": 576 }],
              "obstacles": [],
              "entrances": [
                { "id": "ent_west", "spawnPos": { "x": 144, "y": 288 }, "facing": { "x": 1, "y": 0 } }
              ],
              "exits": [
                {
                  "label": "Back to Atrium",
                  "direction": "WEST",
                  "position": { "x": 50, "y": 288 },
                  "radius": 36,
                  "targetZone": "SYN_ROOM_A",
                  "targetEntranceId": "ent_east",
                  "spawnPos": { "x": 816, "y": 288 },
                  "accentColor": "#FFD4B26A"
                }
              ],
              "interactables": [
                {
                  "id": "SIGN_01",
                  "label": "Annex Sign",
                  "type": "INTERACTION_SIGN",
                  "position": { "x": 200, "y": 220 },
                  "radius": 28,
                  "accentColor": "#FFD4B26A",
                  "interactionVerb": "READ"
                }
              ],
              "enemySpawns": [],
              "environment": {
                "plates": [
                  { "id": "PLT_01", "position": { "x": 384, "y": 288 }, "radius": 24, "puzzleId": "PUZ_01" }
                ],
                "rewards": [
                  {
                    "id": "REW_01",
                    "position": { "x": 480, "y": 288 },
                    "radius": 24,
                    "aesAmount": 9,
                    "startsHidden": true,
                    "revealedByPuzzleId": "PUZ_01"
                  }
                ],
                "puzzles": [
                  {
                    "id": "PUZ_01",
                    "requiredPlateIds": ["PLT_01"],
                    "continuousOccupancy": true,
                    "permanent": true,
                    "revealedRewardId": "REW_01"
                  }
                ]
              }
            }
          ]
        }
        """.trimIndent()
    }

    private fun minimalBadZone(
        envJson: String,
        extraExitJson: String = "",
        extraInteractableJson: String = ""
    ): String = """
    {
      "schemaVersion": 1,
      "zones": [
        {
          "id": "BAD_ROOM",
          "title": "Bad Room",
          "subtitle": "Validation Test",
          "difficultyLabel": "Safe",
          "worldWidth": 640,
          "worldHeight": 480,
          "groundBaseColor": "#FF202633",
          "groundAccentColor": "#FF39465E",
          "particleColor": "#FF9EB2D6",
          "defaultSpawn": { "x": 120, "y": 120 },
          "walkableRects": [{ "x": 0, "y": 0, "width": 640, "height": 480 }],
          "obstacles": [],
          "entrances": [{ "id": "ent_a", "spawnPos": { "x": 120, "y": 120 } }],
          "exits": [$extraExitJson],
          "interactables": [$extraInteractableJson],
          "enemySpawns": [],
          "environment": $envJson
        }
      ]
    }
    """.trimIndent()

    @Test
    fun loadsValidTwoRoomJson_reusesLocalIds_andWarnsOnMissingVisualFallback() {
        val warnings = mutableListOf<ZoneValidationWarning>()
        val zones = ZoneContentLoader.loadFromJson(
            json = twoRoomSyntheticJson(),
            fileName = "synthetic_b14.json",
            knownVisualKeys = setOf("tmp_earth_prop_boulder_01"),
            onWarning = warnings::add
        )
        assertEquals(2, zones.size)
        val roomA = zones[0]
        val roomB = zones[1]

        // Missing optional visual key warns without failing load.
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().message.contains("missing_boulder_art"))

        // Reused local IDs across two rooms succeed.
        assertEquals("SIGN_01", roomA.interactables.first().id)
        assertEquals("SIGN_01", roomB.interactables.first().id)
        assertEquals("PUZ_01", roomA.environment.puzzles.single().id)
        assertEquals("PUZ_01", roomB.environment.puzzles.single().id)
        assertEquals("REW_01", roomA.environment.rewards.first().id)
        assertEquals("REW_01", roomB.environment.rewards.first().id)

        // Independent visual bounds, collision footprint, size category, and multiple completed positions.
        val bld = roomA.environment.boulders.first()
        assertEquals(22f, bld.collisionRadius, 0.001f)
        assertEquals(48f, bld.visualBounds.width, 0.001f)
        assertEquals(58f, bld.visualBounds.height, 0.001f)
        assertEquals(2, bld.resolvedCompletedPositions().size)
        assertEquals(2, roomA.environment.puzzles.single().requiredPlateIds.size)
    }

    @Test
    fun runtimePhaseFiltering_gatesInteractablesAndEnvironmentalObjects() {
        val zones = ZoneContentLoader.loadFromJson(twoRoomSyntheticJson(), fileName = "phase_test.json")
        val registry = MapZoneRegistry(zones)
        val engine = GameEngine(zoneRegistry = registry)
        engine.enterAdventureRoom(
            permanentState = AdventurePermanentState.fresh("PhaseTester"),
            resumeState = AdventureResumeState(roomId = "SYN_ROOM_A", entranceId = "ent_west", visitId = "V1")
        )

        // No custom phase flags: ALL-phase sign exists, INTRO_PHASE bell & POST_SURGE boulder hidden.
        engine.setWorldPhases(emptySet())
        var frame = engine.snapshot()
        assertFalse(frame.boulders.any { it.id == "BLD_PHASE" })
        // Walk close to BELL_01 (260, 200) from defaultSpawn (144, 288).
        repeat(60) {
            val pos = engine.snapshot().playerPos
            val dir = Vec2(260f - pos.x, 224f - pos.y)
            if (dir.length() <= 6f) return@repeat
            engine.setMoveInput(dir.normalized())
            engine.tick(0.05f)
        }
        engine.setMoveInput(Vec2.Zero)
        assertNull(engine.snapshot().contextualInteract)

        // Enable INTRO_PHASE -> bell becomes interactable; POST_SURGE boulder stays hidden.
        engine.setWorldPhases(setOf("INTRO_PHASE"))
        frame = engine.snapshot()
        assertFalse(frame.boulders.any { it.id == "BLD_PHASE" })
        assertEquals("BELL_01", frame.contextualInteract?.id)

        // Enable POST_SURGE -> phase-dependent boulder appears.
        engine.setWorldPhases(setOf("POST_SURGE"))
        frame = engine.snapshot()
        assertTrue(frame.boulders.any { it.id == "BLD_PHASE" })
        assertNull(engine.snapshot().contextualInteract)
    }

    @Test
    fun scopedPersistence_backtracking_suspensionResume_coldRestore_andRewardDedup() = runBlocking {
        val zones = ZoneContentLoader.loadFromJson(twoRoomSyntheticJson(), fileName = "persist_test.json")
        val registry = MapZoneRegistry(zones)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomAdventureRepository(db)
            val controller = AdventureSessionController(repository = repo, scope = this)
            controller.loadOrRefresh()
            val created = controller.beginNewAdventureFlow(
                defaultHeroName = "ScopedHero",
                startingResume = AdventureResumeState(roomId = "SYN_ROOM_A", entranceId = "ent_west", visitId = "V1")
            ) as AdventureSessionEventResult.Saved
            val startingAes = created.record.permanentState.carriedAes

            val engine = GameEngine(zoneRegistry = registry)
            engine.enterAdventureRoom(created.record.permanentState, created.record.resumeState)
            engine.setWorldPhases(setOf("INTRO_PHASE"))

            // Room A: record scoped completion & reward collection for local IDs PUZ_01 / REW_01.
            assertTrue(controller.recordPuzzleCompleted("PUZ_01", revealedRewardId = "REW_02", roomId = "SYN_ROOM_A"))
            assertTrue(controller.recordRewardRevealed("REW_01", roomId = "SYN_ROOM_A"))
            assertTrue(
                controller.recordRewardCollected(
                    rewardId = "REW_01",
                    collectedAes = 11L,
                    remainingAes = 0L,
                    fullyCollected = true,
                    roomId = "SYN_ROOM_A"
                )
            )
            // Duplicate collection in Room A must be rejected.
            assertFalse(
                controller.recordRewardCollected(
                    rewardId = "REW_01",
                    collectedAes = 11L,
                    remainingAes = 0L,
                    fullyCollected = true,
                    roomId = "SYN_ROOM_A"
                )
            )
            // Legacy unscoped match check also succeeds.
            assertTrue(
                RoomScopedIds.matches(
                    "REW_01",
                    "SYN_ROOM_A",
                    controller.uiState.value.workingPermanentState!!.collectedRewardIds
                )
            )

            // Move to Room B where the SAME local IDs PUZ_01 and REW_01 are independent.
            val permAfterA = controller.uiState.value.workingPermanentState!!
            engine.enterAdventureRoom(
                permAfterA,
                AdventureResumeState(roomId = "SYN_ROOM_B", entranceId = "ent_west", visitId = "V2")
            )
            val frameB = engine.snapshot()
            assertEquals(RewardLifecycleState.HIDDEN, frameB.rewards.single { it.id == "REW_01" }.lifecycle)

            // Suspend & resume snapshot inside Room B preserves active room state.
            val suspendedSnap = engine.captureEnvironmentSnapshot()
            assertEquals("SYN_ROOM_B", suspendedSnap.roomId)
            assertTrue(controller.recordRewardCollected("REW_01", 9L, 0L, true, roomId = "SYN_ROOM_B"))
            assertTrue(controller.saveManually() is AdventureSessionEventResult.Saved)

            // Cold restore from fresh Room repository + controller + engine.
            val loaded = repo.loadAdventure() as AdventureLoadState.Loaded
            assertEquals(startingAes + 20L, loaded.record.permanentState.carriedAes)
            assertTrue("SYN_ROOM_A:PUZ_01" in loaded.record.permanentState.completedPuzzleIds)
            assertFalse("SYN_ROOM_B:PUZ_01" in loaded.record.permanentState.completedPuzzleIds)
            assertTrue("SYN_ROOM_A:REW_01" in loaded.record.permanentState.collectedRewardIds)
            assertTrue("SYN_ROOM_B:REW_01" in loaded.record.permanentState.collectedRewardIds)

            val freshEngine = GameEngine(zoneRegistry = registry)
            freshEngine.enterAdventureRoom(
                loaded.record.permanentState,
                AdventureResumeState(roomId = "SYN_ROOM_A", entranceId = "ent_east", visitId = "V3")
            )
            val restoredA = freshEngine.snapshot()
            assertEquals(Vec2(640f, 200f), restoredA.boulders.first { it.id == "BLD_01" }.position)
            assertEquals(RewardLifecycleState.COLLECTED, restoredA.rewards.first { it.id == "REW_01" }.lifecycle)
            assertEquals(RewardLifecycleState.REVEALED, restoredA.rewards.first { it.id == "REW_02" }.lifecycle)
        } finally {
            db.close()
        }
    }

    @Test
    fun validatorRejects_duplicatesMissingRefsCyclesBadCoordsDimsEnumsRewardsAndBoulderPositions() {
        val cases = listOf(
            "duplicate boulder id" to minimalBadZone(
                """{ "boulders": [
                    { "id": "B1", "initialPos": { "x": 100, "y": 100 } },
                    { "id": "B1", "initialPos": { "x": 200, "y": 200 } }
                ] }"""
            ),
            "missing puzzle plate ref" to minimalBadZone(
                """{ "puzzles": [
                    { "id": "P1", "requiredPlateIds": ["NO_SUCH_PLATE"] }
                ] }"""
            ),
            "missing puzzle prerequisite" to minimalBadZone(
                """{ "plates": [{ "id": "PL1", "position": { "x": 100, "y": 100 } }],
                     "puzzles": [{ "id": "P1", "requiredPlateIds": ["PL1"], "prerequisitePuzzleIds": ["MISSING_P"] }] }"""
            ),
            "circular puzzle dependencies" to minimalBadZone(
                """{ "plates": [{ "id": "PL1", "position": { "x": 100, "y": 100 } }],
                     "puzzles": [
                       { "id": "P1", "requiredPlateIds": ["PL1"], "prerequisitePuzzleIds": ["P2"] },
                       { "id": "P2", "requiredPlateIds": ["PL1"], "prerequisitePuzzleIds": ["P1"] }
                     ] }"""
            ),
            "invalid entrance destination" to minimalBadZone(
                envJson = "{}",
                extraExitJson = """{
                  "label": "Door", "direction": "NORTH", "position": { "x": 300, "y": 40 },
                  "radius": 24, "targetZone": "BAD_ROOM", "targetEntranceId": "missing_ent",
                  "spawnPos": { "x": 120, "y": 120 }, "accentColor": "#FFFFFFFF"
                }"""
            ),
            "invalid collision radius" to minimalBadZone(
                """{ "boulders": [{ "id": "B1", "initialPos": { "x": 100, "y": 100 }, "collisionRadius": -5 }] }"""
            ),
            "unknown terrain permissionPreset" to minimalBadZone(
                """{ "terrainRegions": [{ "id": "T1", "rect": { "x": 0, "y": 0, "width": 50, "height": 50 }, "permissionPreset": "FLYING_ONLY" }] }"""
            ),
            "unknown interaction verb" to minimalBadZone(
                envJson = "{}",
                extraInteractableJson = """{
                  "id": "N1", "label": "Thing", "type": "INTERACTION_SIGN",
                  "position": { "x": 150, "y": 150 }, "radius": 24,
                  "accentColor": "#FFFFFFFF", "interactionVerb": "DANCE"
                }"""
            ),
            "negative aes reward" to minimalBadZone(
                """{ "rewards": [{ "id": "R1", "position": { "x": 150, "y": 150 }, "aesAmount": -10 }] }"""
            ),
            "completed boulder on bridge" to minimalBadZone(
                """{
                  "terrainRegions": [{ "id": "BR", "rect": { "x": 200, "y": 200, "width": 100, "height": 100 }, "kind": "BRIDGE" }],
                  "boulders": [{ "id": "B1", "initialPos": { "x": 100, "y": 100 }, "completedPositions": [{ "x": 250, "y": 250 }] }]
                }"""
            ),
            "non-finite coordinate via Float.NaN" to minimalBadZone(
                """{ "boulders": [{ "id": "B1", "initialPos": { "x": 1e309, "y": 100 } }] }"""
            )
        )

        for ((label, json) in cases) {
            try {
                ZoneContentLoader.loadFromJson(json, fileName = "bad_b14.json")
                fail("Expected ZoneValidationException for case: $label")
            } catch (ex: ZoneValidationException) {
                assertTrue("Expected non-empty errors for '$label'", ex.errors.isNotEmpty())
                val formatted = ex.errors.joinToString("\n")
                assertTrue("Error for '$label' should reference file/zone: $formatted", formatted.contains("bad_b14.json"))
            }
        }
    }

    @Test
    fun validatorRejects_nonFiniteFloatInDirectDto() {
        val dto = com.example.game.content.ZonesFileDto(
            schemaVersion = 1,
            zones = listOf(
                com.example.game.content.ZoneJsonDto(
                    id = "NAN_ROOM",
                    title = "NaN",
                    subtitle = "Test",
                    difficultyLabel = "Safe",
                    worldWidth = 400f,
                    worldHeight = 400f,
                    groundBaseColor = "#FF202633",
                    groundAccentColor = "#FF39465E",
                    particleColor = "#FF9EB2D6",
                    defaultSpawn = com.example.game.content.Vec2JsonDto(100f, 100f),
                    walkableRects = listOf(com.example.game.content.RoomRectJsonDto(0f, 0f, 400f, 400f)),
                    obstacles = emptyList(),
                    exits = emptyList(),
                    interactables = emptyList(),
                    enemySpawns = emptyList(),
                    environment = com.example.game.content.EnvironmentJsonDto(
                        boulders = listOf(
                            com.example.game.content.MovableBoulderJsonDto(
                                id = "B_NAN",
                                initialPos = com.example.game.content.Vec2JsonDto(Float.NaN, 100f)
                            )
                        )
                    )
                )
            )
        )
        try {
            com.example.game.content.ZoneContentValidator.validateAndConvert(dto, fileName = "nan.json")
            fail("Expected ZoneValidationException for NaN coordinate")
        } catch (ex: ZoneValidationException) {
            assertTrue(ex.errors.any { it.zoneId == "NAN_ROOM" && it.field.contains("boulders[0].initialPos.x") })
        }
    }
}
