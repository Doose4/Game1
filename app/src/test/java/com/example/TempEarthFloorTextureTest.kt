package com.example

import android.graphics.BitmapFactory
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.ui.TEMP_EARTH_FLOOR_TILE_WORLD_SIZE
import com.example.ui.WorldFloorTextureTransform
import com.example.ui.createTempEarthFloorBrush
import com.example.ui.shouldUseTempEarthFloorTexture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TempEarthFloorTextureTest {

    @Test
    fun experimentalTexture_targetsOnlySouth2InDebugBuilds() {
        assertTrue(shouldUseTempEarthFloorTexture(ZoneId.SOUTH_2.name, isDebugBuild = true, experimentEnabled = true))

        val otherZones = listOf(
            ZoneId.TOWN_HAVEN.name,
            ZoneId.NORTH_1.name,
            ZoneId.EAST_1.name,
            ZoneId.WEST_1.name,
            ZoneId.SOUTH_1.name,
            ZoneId.SOUTH_3.name,
            ZoneId.SOUTH_4.name,
            ZoneId.FINAL_SANCTUM.name,
            "CUSTOM_JSON_ZONE"
        )
        for (zoneId in otherZones) {
            assertFalse(
                "Expected fallback floor for $zoneId",
                shouldUseTempEarthFloorTexture(zoneId, isDebugBuild = true, experimentEnabled = true)
            )
        }

        // Disabled in release builds and when override switch is false
        assertFalse(shouldUseTempEarthFloorTexture(ZoneId.SOUTH_2.name, isDebugBuild = false, experimentEnabled = true))
        assertFalse(shouldUseTempEarthFloorTexture(ZoneId.SOUTH_2.name, isDebugBuild = true, experimentEnabled = false))
    }

    @Test
    fun worldFloorTransform_maps256BitmapAcross140WorldUnitsWithoutDoubleForeshortening() {
        val transform = WorldFloorTextureTransform(
            bitmapWidthPx = 256,
            bitmapHeightPx = 256,
            tileWorldWidth = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
            tileWorldHeight = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE
        )
        val matrix = transform.toShaderMatrix()
        val pts = floatArrayOf(
            0f, 0f,
            128f, 128f,
            256f, 256f
        )
        matrix.mapPoints(pts)

        assertEquals(0f, pts[0], 0.001f)
        assertEquals(0f, pts[1], 0.001f)
        assertEquals(70f, pts[2], 0.001f)
        assertEquals(70f, pts[3], 0.001f)
        assertEquals(140f, pts[4], 0.001f)
        assertEquals(140f, pts[5], 0.001f)
        // X and Y scaling match identically because Layer 1 applies OBLIQUE_Y_SCALE = 0.78f once.
        assertEquals(transform.matrixScaleX, transform.matrixScaleY, 0.00001f)
    }

    @Test
    fun worldFloorTransform_preservesPhaseAcrossAdjacentSouth2RectsAndRepeatsDeterministically() {
        val south2 = WorldZones.get(ZoneId.SOUTH_2)
        val transform = WorldFloorTextureTransform(bitmapWidthPx = 256, bitmapHeightPx = 256)

        // Shared points across SOUTH_2's overlapping walkableRects
        val upperToHall = Vec2(430f, 320f)
        val hallToArena = Vec2(430f, 520f)
        assertTrue(south2.walkableRects[0].contains(upperToHall))
        assertTrue(south2.walkableRects[1].contains(upperToHall))
        assertTrue(south2.walkableRects[1].contains(hallToArena))
        assertTrue(south2.walkableRects[2].contains(hallToArena))

        // Repeat period equals tileWorldWidth/Height (140 world units) in both positive and negative directions
        val baseUv = transform.sampleNormalizedUv(upperToHall.x, upperToHall.y)
        val plusTileUv = transform.sampleNormalizedUv(upperToHall.x + 140f, upperToHall.y + 140f)
        val minusTileUv = transform.sampleNormalizedUv(upperToHall.x - 140f, upperToHall.y - 280f)

        assertEquals(baseUv.first, plusTileUv.first, 0.0001f)
        assertEquals(baseUv.second, plusTileUv.second, 0.0001f)
        assertEquals(baseUv.first, minusTileUv.first, 0.0001f)
        assertEquals(baseUv.second, minusTileUv.second, 0.0001f)

        // Different world origins shift phase predictably while keeping [0, 1) range
        assertTrue(baseUv.first in 0f..<1f && baseUv.second in 0f..<1f)
        val hallUv = transform.sampleNormalizedUv(hallToArena.x, hallToArena.y)
        assertTrue(hallUv.first in 0f..<1f && hallUv.second in 0f..<1f)
    }

    @Test
    fun importedDrawable_decodesAtNative256x256AndBuildsBrush() {
        val context = RuntimeEnvironment.getApplication()
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bitmap = BitmapFactory.decodeResource(
            context.resources,
            R.drawable.tmp_earth_floor_flagstone_01,
            opts
        )
        assertNotNull("Expected tmp_earth_floor_flagstone_01 drawable to decode", bitmap)
        assertEquals(256, bitmap.width)
        assertEquals(256, bitmap.height)

        val brush = createTempEarthFloorBrush(context)
        assertNotNull("Expected ShaderBrush to be constructed from imported drawable", brush)
    }

    @Test
    fun south2CollisionGeometry_remainsUnchanged() {
        val south2 = WorldZones.get(ZoneId.SOUTH_2)
        assertEquals(
            listOf(
                RoomRect(200f, 70f, 460f, 270f),
                RoomRect(330f, 300f, 200f, 240f),
                RoomRect(140f, 500f, 580f, 370f)
            ),
            south2.walkableRects
        )
        assertEquals(
            listOf(
                ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR),
                ObstacleRect(550f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
            ),
            south2.obstacles
        )
        assertTrue(south2.walkableRects.any { it.contains(Vec2(430f, 130f)) })
        assertFalse(south2.walkableRects.any { it.contains(Vec2(50f, 50f)) })
        assertFalse(south2.walkableRects.any { it.contains(Vec2(150f, 200f)) })
    }
}
