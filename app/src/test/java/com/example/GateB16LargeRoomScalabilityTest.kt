package com.example

import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.game.EnemyEntity
import com.example.game.GameEngine
import com.example.game.GamePalette
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.environment.BreakableObjectDef
import com.example.game.environment.ContextualInteractionResolver
import com.example.game.environment.InteractionVerb
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.TerrainKind
import com.example.game.environment.TerrainRegion
import com.example.game.environment.VisualBounds
import com.example.game.movement.CollisionSystem
import com.example.ui.rendering.EnvironmentRenderer
import com.example.ui.rendering.ViewportBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GateB16LargeRoomScalabilityTest {

    private companion object {
        const val CELL = 48f
        const val OUTDOOR_COLS = 75
        const val OUTDOOR_ROWS = 49
        const val OUTDOOR_W = OUTDOOR_COLS * CELL // 3,600
        const val OUTDOOR_H = OUTDOOR_ROWS * CELL // 2,352
        const val VIEWPORT_W = 412f
        const val VIEWPORT_H = 915f
        const val OBLIQUE_Y = 0.78f
    }

    private fun buildSyntheticDungeonRoom(id: String, cols: Int, rows: Int): ZoneDefinition {
        val w = cols * CELL
        val h = rows * CELL
        val obstacles = mutableListOf<ObstacleRect>()
        // Representative interior pillars/walls.
        for (gx in 4 until cols - 3 step 6) {
            for (gy in 4 until rows - 3 step 5) {
                obstacles += ObstacleRect(gx * CELL, gy * CELL, CELL, CELL, ObstacleKind.STONE_PILLAR)
            }
        }
        val spawn = Vec2(2f * CELL, (rows / 2f) * CELL)
        return ZoneDefinition(
            id = id,
            title = id,
            subtitle = "Scalability",
            virtueTheme = "Scale",
            difficultyLabel = "Safe",
            worldWidth = w,
            worldHeight = h,
            groundBaseColorArgb = 0xFF1D2230L,
            groundAccentColorArgb = 0xFF313B52L,
            particleColorArgb = GamePalette.NEUTRAL_GRAY,
            defaultSpawn = spawn,
            isSafeZone = true,
            walkableRects = listOf(RoomRect(0f, 0f, w, h)),
            obstacles = obstacles,
            entrances = listOf(RoomEntrance("ent_main", spawn, Vec2(1f, 0f))),
            interactables = listOf(
                InteractableNode("SIGN_1", "Sign", InteractableType.INTERACTION_SIGN, Vec2(spawn.x + 80f, spawn.y), 24f, GamePalette.BURNISHED_GOLD, interactionVerb = InteractionVerb.READ)
            ),
            environment = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("BLD_1", Vec2(spawn.x + 140f, spawn.y + 80f), 22f)),
                plates = listOf(PressurePlateDef("PLT_1", Vec2(spawn.x + 240f, spawn.y + 80f), 24f, puzzleId = "PZ_1")),
                puzzles = listOf(PuzzleDef("PZ_1", setOf("PLT_1")))
            )
        )
    }

    private fun buildLargeOutdoorZone(): ZoneDefinition {
        val obstacles = mutableListOf<ObstacleRect>()
        // Buildings with smaller collision footprints (tall overhangs simulated in visual checks).
        val buildingSpots = listOf(
            3 to 3, 12 to 4, 24 to 3, 38 to 4, 52 to 3, 64 to 4,
            6 to 16, 18 to 18, 44 to 16, 60 to 18,
            8 to 32, 22 to 34, 48 to 32, 62 to 35
        )
        buildingSpots.forEach { (cx, cy) ->
            obstacles += ObstacleRect(cx * CELL, cy * CELL, 5f * CELL, 3f * CELL, ObstacleKind.STONE_PILLAR)
        }
        // Narrow passage gap (60 units wide -> clear for radius 18 player, tight for large props).
        obstacles += ObstacleRect(32f * CELL, 10f * CELL, 2f * CELL, 5f * CELL, ObstacleKind.CASTLE_WALL)
        obstacles += ObstacleRect(32f * CELL, 16.25f * CELL, 2f * CELL, 5f * CELL, ObstacleKind.CASTLE_WALL)

        // Trees/decor obstacles scattered across the 75x49 outdoor zone.
        var decorCount = 0
        for (gx in 2 until OUTDOOR_COLS - 2 step 7) {
            for (gy in 2 until OUTDOOR_ROWS - 2 step 7) {
                val rect = ObstacleRect(gx * CELL, gy * CELL, CELL, CELL, ObstacleKind.STONE_PILLAR)
                if (obstacles.none {
                        rect.x < it.x + it.width + CELL && rect.x + rect.width + CELL > it.x &&
                            rect.y < it.y + it.height + CELL && rect.y + rect.height + CELL > it.y
                    }
                ) {
                    obstacles += rect
                    decorCount++
                }
            }
        }

        // River split by a 96-unit (2-cell) player-only bridge at y = 24..26 cells.
        val riverX = 36f * CELL
        val bridgeY = 24f * CELL
        val terrain = listOf(
            TerrainRegion("RIVER_N", RoomRect(riverX, 0f, 2f * CELL, bridgeY), TerrainKind.WATER_HAZARD, com.example.game.environment.TerrainPermission.IMPASSABLE),
            TerrainRegion.bridge("BRIDGE_96", RoomRect(riverX, bridgeY, 2f * CELL, 96f)),
            TerrainRegion("RIVER_S", RoomRect(riverX, bridgeY + 96f, 2f * CELL, OUTDOOR_H - (bridgeY + 96f)), TerrainKind.WATER_HAZARD, com.example.game.environment.TerrainPermission.IMPASSABLE)
        )

        val interactables = (0 until 18).map { i ->
            InteractableNode(
                id = "SIGN_$i",
                label = "Marker $i",
                type = if (i % 3 == 0) InteractableType.INTERACTION_NPC else InteractableType.INTERACTION_SIGN,
                position = Vec2((5f + (i % 6) * 11f) * CELL, (11f + (i / 6) * 13f) * CELL),
                radius = 24f,
                accentColorArgb = GamePalette.BURNISHED_GOLD,
                interactionVerb = if (i % 3 == 0) InteractionVerb.TALK else InteractionVerb.READ
            )
        }

        val boulders = (0 until 12).map { i ->
            MovableBoulderDef(
                id = "BLD_$i",
                initialPos = Vec2((8f + (i % 4) * 7f) * CELL, (13f + (i / 4) * 10f) * CELL),
                collisionRadius = 22f,
                sizeCategory = if (i % 2 == 0) SizeCategory.MEDIUM else SizeCategory.LARGE,
                visualBounds = VisualBounds(width = 56f, height = 78f)
            )
        }

        val breakables = (0 until 16).map { i ->
            BreakableObjectDef(
                id = "BRK_$i",
                position = Vec2((10f + (i % 4) * 14f) * CELL, (8f + (i / 4) * 10f) * CELL),
                collisionRadius = 20f,
                visualBounds = VisualBounds(44f, 64f)
            )
        }

        val plates = (0 until 6).map { i ->
            PressurePlateDef(
                id = "PLT_$i",
                position = Vec2((14f + i * 9f) * CELL, 28f * CELL),
                radius = 24f,
                puzzleId = if (i < 2) "PZ_OUT_1" else null
            )
        }

        val rewards = (0 until 6).map { i ->
            RewardDef(
                id = "REW_$i",
                position = Vec2((15f + i * 9f) * CELL, 29.5f * CELL),
                radius = 24f,
                aesAmount = 5L
            )
        }

        val spawn = Vec2(riverX - 3f * CELL, bridgeY + 48f)
        return ZoneDefinition(
            id = "SYN_OUTDOOR_75X49",
            title = "Large Outdoor Zone",
            subtitle = "75x49 Synthetic Scale Test",
            virtueTheme = "Scale",
            difficultyLabel = "Safe",
            worldWidth = OUTDOOR_W,
            worldHeight = OUTDOOR_H,
            groundBaseColorArgb = 0xFF223026L,
            groundAccentColorArgb = 0xFF354A3BL,
            particleColorArgb = GamePalette.NEUTRAL_GRAY,
            defaultSpawn = spawn,
            isSafeZone = true,
            walkableRects = listOf(RoomRect(0f, 0f, OUTDOOR_W, OUTDOOR_H)),
            obstacles = obstacles,
            entrances = listOf(RoomEntrance("ent_main", spawn, Vec2(1f, 0f))),
            interactables = interactables,
            environment = RoomEnvironmentDef(
                terrainRegions = terrain,
                boulders = boulders,
                breakables = breakables,
                plates = plates,
                puzzles = listOf(PuzzleDef("PZ_OUT_1", setOf("PLT_0", "PLT_1"))),
                rewards = rewards
            )
        )
    }

    private fun measureAvgMicros(warmup: Int = 20, iterations: Int = 120, block: () -> Unit): Double {
        repeat(warmup) { block() }
        val start = System.nanoTime()
        repeat(iterations) { block() }
        val elapsedNs = System.nanoTime() - start
        return elapsedNs / 1_000.0 / iterations.toDouble()
    }

    @Test
    fun largeOutdoorZone_geometryBridgePassageTallBoundsAndDtConsistency() {
        val outdoor = buildLargeOutdoorZone()
        assertEquals(3600f, outdoor.worldWidth, 0.01f)
        assertEquals(2352f, outdoor.worldHeight, 0.01f)

        // 1. Player crosses the 96-unit bridge cleanly with no obstacle/tunneling.
        val bridgeY = 24f * CELL + 48f
        val startX = 36f * CELL - 40f
        var pos = Vec2(startX, bridgeY)
        repeat(40) {
            pos = CollisionSystem.moveWithCollision(pos, 18f, Vec2(5f, 0f), outdoor.walkableRects, outdoor.obstacles)
        }
        assertTrue("Player should cross east side of 96u bridge, got x=${pos.x}", pos.x > 38f * CELL + 20f)

        // 2. Boundary clamping keeps player inside 3600x2352 world.
        val edgePos = CollisionSystem.moveWithCollision(Vec2(OUTDOOR_W - 20f, 100f), 18f, Vec2(100f, 0f), outdoor.walkableRects, outdoor.obstacles)
        assertTrue("Player must not tunnel past world border", edgePos.x <= OUTDOOR_W - 18f)

        // 3. Narrow 60-unit passage (15*CELL..16.25*CELL) fits player radius 18 comfortably.
        val passageY = 15.625f * CELL
        val passStart = Vec2(31f * CELL, passageY)
        var passPos = passStart
        repeat(40) {
            passPos = CollisionSystem.moveWithCollision(passPos, 18f, Vec2(5f, 0f), outdoor.walkableRects, outdoor.obstacles)
        }
        assertTrue("Player should traverse narrow passage cleanly, got x=${passPos.x}", passPos.x > 34.5f * CELL)

        // 4. Consistency across supported dt intervals (0.016, 0.033, 0.05) over 1.0s simulated travel.
        val distances = listOf(0.016f, 0.033f, 0.05f).map { dt ->
            val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(outdoor)))
            engine.enterAdventureRoom(
                AdventurePermanentState.fresh("DtHero"),
                AdventureResumeState(roomId = outdoor.id, entranceId = "ent_main", visitId = "V1")
            )
            val s0 = engine.snapshot().playerPos
            engine.setMoveInput(Vec2(-1f, 0f))
            var elapsed = 0f
            while (elapsed < 0.99f) {
                val step = minOf(dt, 1.0f - elapsed)
                engine.tick(step)
                elapsed += step
            }
            s0.distanceTo(engine.snapshot().playerPos)
        }
        val spread = (distances.maxOrNull() ?: 0f) - (distances.minOrNull() ?: 0f)
        assertTrue("Expected consistent travel across dt values, got $distances (spread=$spread)", spread < 4.5f)
    }

    @Test
    fun benchmarkSmallMediumAndLargeOutdoorWorkloads_andPrintSummary() {
        val small = buildSyntheticDungeonRoom("SYN_SMALL_16X12", 16, 12)
        val medium = buildSyntheticDungeonRoom("SYN_MED_32X24", 32, 24)
        val outdoor = buildLargeOutdoorZone()

        val zones = listOf(small, medium, outdoor)
        zones.forEach { zone ->
            val engine = GameEngine(zoneRegistry = MapZoneRegistry(listOf(zone)))
            engine.enterAdventureRoom(
                AdventurePermanentState.fresh("BenchHero"),
                AdventureResumeState(roomId = zone.id, entranceId = "ent_main", visitId = "V1")
            )
            engine.setMoveInput(Vec2(1f, 0f))

            val tickUs = measureAvgMicros { engine.tick(0.016f) }
            val snapUs = measureAvgMicros { engine.snapshot() }
            val colUs = measureAvgMicros {
                CollisionSystem.isPointBlocked(zone.defaultSpawn, 18f, zone.walkableRects, zone.obstacles)
            }
            val resolver = ContextualInteractionResolver()
            val interactUs = measureAvgMicros {
                resolver.findNearbyInteractable(zone.interactables, zone.defaultSpawn, zone.obstacles)
            }

            // Viewport culling measurement centered on player spawn.
            val frame = engine.snapshot()
            val halfW = VIEWPORT_W * 0.65f
            val halfH = VIEWPORT_H * 0.65f
            val center = frame.playerPos
            val viewport = ViewportBounds(
                worldRect = com.example.ui.rendering.WorldBounds(
                    left = center.x - halfW,
                    top = center.y - halfH,
                    right = center.x + halfW,
                    bottom = center.y + halfH
                ),
                obliqueMinY = center.y * OBLIQUE_Y - halfH,
                obliqueMaxY = center.y * OBLIQUE_Y + halfH
            )
            val visObs = zone.obstacles.count { obs ->
                obs.x + obs.width >= viewport.worldRect.left && obs.x <= viewport.worldRect.right &&
                    obs.y + obs.height >= viewport.worldRect.top && obs.y <= viewport.worldRect.bottom
            }
            val visBoulders = frame.boulders.count { EnvironmentRenderer.isBoulderVisible(it, viewport, OBLIQUE_Y) }
            val visBreakables = frame.breakables.count { EnvironmentRenderer.isBreakableVisible(it, viewport, OBLIQUE_Y) }
            val visPlates = frame.pressurePlates.count { EnvironmentRenderer.isPlateVisible(it, viewport) }
            val visRegions = zone.environment.terrainRegions.count { EnvironmentRenderer.isTerrainRegionVisible(it, viewport) }
            val sortUs = measureAvgMicros {
                val ys = ArrayList<Float>(visObs + visBoulders + visBreakables + 1)
                zone.obstacles.forEach { obs ->
                    if (obs.x + obs.width >= viewport.worldRect.left && obs.x <= viewport.worldRect.right &&
                        obs.y + obs.height >= viewport.worldRect.top && obs.y <= viewport.worldRect.bottom
                    ) {
                        ys.add((obs.y + obs.height) * OBLIQUE_Y)
                    }
                }
                ys.sort()
            }

            println(
                "B16_SCALE zone=${zone.id} world=${zone.worldWidth.toInt()}x${zone.worldHeight.toInt()} " +
                    "obs=${visObs}/${zone.obstacles.size} boulders=${visBoulders}/${frame.boulders.size} " +
                    "breakables=${visBreakables}/${frame.breakables.size} plates=${visPlates}/${frame.pressurePlates.size} " +
                    "regions=${visRegions}/${zone.environment.terrainRegions.size} " +
                    "tickUs=${"%.2f".format(tickUs)} snapUs=${"%.2f".format(snapUs)} " +
                    "colUs=${"%.2f".format(colUs)} interactUs=${"%.2f".format(interactUs)} sortUs=${"%.2f".format(sortUs)}"
            )
            assertTrue("Viewport culling should hide some distant obstacles in large outdoor zone", zone.id != outdoor.id || visObs < zone.obstacles.size)
        }
        assertFalse(outdoor.environment.isEmpty)
    }
}
