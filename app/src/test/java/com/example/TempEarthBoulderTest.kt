package com.example

import android.graphics.BitmapFactory
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import javax.imageio.ImageIO
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.ui.computeTempEarthBoulderPlacement
import com.example.ui.loadTempEarthBoulderBitmap
import com.example.ui.shouldUseTempEarthBoulderForObstacle
import com.example.ui.shouldUseTempEarthBoulderInZone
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
class TempEarthBoulderTest {

    private val leftPillar = ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
    private val rightPillar = ObstacleRect(550f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)

    @Test
    fun experimentalBoulder_targetsOnlyLeftPillarInSouth2DebugBuilds() {
        assertTrue(shouldUseTempEarthBoulderInZone(ZoneId.SOUTH_2.name, isDebugBuild = true, experimentEnabled = true))
        assertTrue(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, leftPillar, isDebugBuild = true, experimentEnabled = true))

        // Right pillar must stay unchanged for visual comparison
        assertFalse(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, rightPillar, isDebugBuild = true, experimentEnabled = true))

        // Unrelated obstacle kinds at identical coordinates must not match
        val wrongKind = leftPillar.copy(kind = ObstacleKind.OBSIDIAN_SPIRE)
        assertFalse(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, wrongKind, isDebugBuild = true, experimentEnabled = true))

        // Slightly different coordinates must not match
        val shifted = leftPillar.copy(x = 251f)
        assertFalse(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, shifted, isDebugBuild = true, experimentEnabled = true))

        // Other zones must never use the override
        for (zoneId in listOf(
            ZoneId.TOWN_HAVEN.name,
            ZoneId.SOUTH_1.name,
            ZoneId.SOUTH_3.name,
            ZoneId.SOUTH_4.name,
            ZoneId.NORTH_1.name,
            ZoneId.EAST_1.name,
            ZoneId.WEST_1.name,
            ZoneId.FINAL_SANCTUM.name
        )) {
            assertFalse(shouldUseTempEarthBoulderInZone(zoneId, isDebugBuild = true, experimentEnabled = true))
            assertFalse(shouldUseTempEarthBoulderForObstacle(zoneId, leftPillar, isDebugBuild = true, experimentEnabled = true))
        }

        // Release builds and disabled experiment must fall back to primitive obstacle rendering
        assertFalse(shouldUseTempEarthBoulderInZone(ZoneId.SOUTH_2.name, isDebugBuild = false, experimentEnabled = true))
        assertFalse(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, leftPillar, isDebugBuild = false, experimentEnabled = true))
        assertFalse(shouldUseTempEarthBoulderInZone(ZoneId.SOUTH_2.name, isDebugBuild = true, experimentEnabled = false))
        assertFalse(shouldUseTempEarthBoulderForObstacle(ZoneId.SOUTH_2.name, leftPillar, isDebugBuild = true, experimentEnabled = false))
    }

    @Test
    fun placement_matchesExactFrontContactAnchorAndUniformScale() {
        val placement = computeTempEarthBoulderPlacement(
            obs = leftPillar,
            bitmapWidthPx = 256,
            bitmapHeightPx = 256,
            obliqueYScale = 0.78f
        )

        val expectedAnchorX = 282f
        val expectedAnchorY = (630f + 64f) * 0.78f
        val expectedScale = 64f / 238f

        assertEquals(expectedAnchorX, placement.anchorX, 0.001f)
        assertEquals(expectedAnchorY, placement.anchorY, 0.001f)
        assertEquals(expectedScale, placement.spriteScale, 0.00001f)
        assertEquals(expectedAnchorX - 128f * expectedScale, placement.drawLeft, 0.001f)
        assertEquals(expectedAnchorY - 206f * expectedScale, placement.drawTop, 0.001f)
        // Uniform aspect ratio (no ground foreshortening baked into bitmap dimensions)
        assertEquals(256f * expectedScale, placement.drawWidth, 0.001f)
        assertEquals(256f * expectedScale, placement.drawHeight, 0.001f)
        assertEquals(placement.drawWidth, placement.drawHeight, 0.0001f)
        // Visible boulder width (238px in bitmap space) maps to exactly 64 world units
        assertEquals(64f, 238f * placement.spriteScale, 0.001f)
    }

    @Test
    fun importedBoulder_decodesNative256x256WithTrueTransparencyAndExpectedBounds() {
        val context = RuntimeEnvironment.getApplication()
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bitmap = BitmapFactory.decodeResource(
            context.resources,
            R.drawable.tmp_earth_prop_boulder_01,
            opts
        )
        assertNotNull("Expected tmp_earth_prop_boulder_01 drawable to decode", bitmap)
        assertEquals(256, bitmap.width)
        assertEquals(256, bitmap.height)

        // Verify actual pixel alpha and bounds directly from the bundled Android resource stream
        // (Robolectric's legacy ShadowBitmapFactory does not decode real pixel alpha).
        val decodedImage = context.resources.openRawResource(R.drawable.tmp_earth_prop_boulder_01).use { stream ->
            ImageIO.read(stream)
        }
        assertNotNull("Expected ImageIO to read tmp_earth_prop_boulder_01 PNG bytes", decodedImage)
        assertEquals(256, decodedImage.width)
        assertEquals(256, decodedImage.height)
        assertTrue("Expected true alpha channel in PNG color model", decodedImage.colorModel.hasAlpha())

        fun alphaAt(x: Int, y: Int): Int = (decodedImage.getRGB(x, y) ushr 24) and 0xFF

        // Corner pixels must be fully transparent; center of boulder must be solid
        assertEquals(0, alphaAt(0, 0))
        assertEquals(0, alphaAt(255, 0))
        assertEquals(0, alphaAt(0, 255))
        assertEquals(0, alphaAt(255, 255))
        assertTrue(alphaAt(128, 130) >= 200)

        var minX = decodedImage.width
        var maxX = -1
        var minY = decodedImage.height
        var maxY = -1
        for (y in 0 until decodedImage.height) {
            for (x in 0 until decodedImage.width) {
                if (alphaAt(x, y) >= 128) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        assertEquals(9, minX)
        assertEquals(246, maxX)
        assertEquals(55, minY)
        assertEquals(205, maxY)
        assertEquals(238, maxX - minX + 1)

        val imageBitmap = loadTempEarthBoulderBitmap(context)
        assertNotNull("Expected loadTempEarthBoulderBitmap to return cached ImageBitmap", imageBitmap)
        assertEquals(256, imageBitmap!!.width)
        assertEquals(256, imageBitmap.height)
    }

    @Test
    fun south2CollisionGeometryAndObstacles_remainUnchanged() {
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
            listOf(leftPillar, rightPillar),
            south2.obstacles
        )
    }
}
