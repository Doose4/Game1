package com.example

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.FilterQuality
import com.example.game.AmbientParticle
import com.example.game.CardinalDirection
import com.example.game.EnemyArchetype
import com.example.game.EnemyEntity
import com.example.game.GroundEffectEntity
import com.example.game.GroundEffectKind
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ProjectileEntity
import com.example.game.ProjectileVisual
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneExit
import com.example.game.ZoneId
import com.example.game.content.ZoneContentLoader
import com.example.ui.rendering.CachedVisualAsset
import com.example.ui.rendering.DEFAULT_OBLIQUE_Y_SCALE
import com.example.ui.rendering.DefaultAndroidVisualAssetDecoder
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualAssetDecoder
import com.example.ui.rendering.VisualAssetRegistry
import com.example.ui.rendering.VisualAssetSpec
import com.example.ui.rendering.VisualFilterMode
import com.example.ui.rendering.VisualPresentation
import com.example.ui.rendering.computeCameraZoom
import com.example.ui.rendering.computeSpritePlacement
import com.example.ui.rendering.computeViewportBounds
import com.example.ui.rendering.isEnemyVisible
import com.example.ui.rendering.isExitFloorVisible
import com.example.ui.rendering.isGroundEffectVisible
import com.example.ui.rendering.isInteractableFloorVisible
import com.example.ui.rendering.isInteractableObliqueVisible
import com.example.ui.rendering.isLabelVisible
import com.example.ui.rendering.isObstacleVisible
import com.example.ui.rendering.isParticleVisible
import com.example.ui.rendering.isProjectileVisible
import com.example.ui.rendering.isWalkableRectVisible
import com.example.ui.rendering.visibleGridRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA43RenderingFoundationTest {

    @Test
    fun filteringModes_mapToExpectedComposeFilterQualitiesAndPreserveTempDefaults() {
        assertEquals(FilterQuality.None, VisualFilterMode.NEAREST_NEIGHBOR.toFilterQuality())
        assertEquals(FilterQuality.Low, VisualFilterMode.SMOOTH.toFilterQuality())

        assertEquals(VisualFilterMode.SMOOTH, VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC.filterMode)
        assertEquals(VisualFilterMode.SMOOTH, VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.filterMode)
        assertEquals(VisualPresentation.GROUND_TILE, VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC.presentation)
        assertEquals(VisualPresentation.UPRIGHT_SPRITE, VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.presentation)
        assertEquals(140f, VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC.tileWorldWidth, 0.001f)
        assertEquals(140f, VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC.tileWorldHeight, 0.001f)
    }

    @Test
    fun spritePlacement_supportsVisibleWidthExplicitDimensionsAndTallOverhangs() {
        val boulderObs = ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
        val boulderPlacement = computeSpritePlacement(
            spec = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC,
            obs = boulderObs,
            bitmapWidthPx = 256,
            bitmapHeightPx = 256,
            obliqueYScale = DEFAULT_OBLIQUE_Y_SCALE
        )
        assertTrue(boulderPlacement.isUniformScale)
        assertEquals(64f / 238f, boulderPlacement.scaleX, 0.00001f)
        assertEquals(282f, boulderPlacement.anchorX, 0.001f)
        assertEquals(694f * DEFAULT_OBLIQUE_Y_SCALE, boulderPlacement.anchorY, 0.001f)
        assertEquals(64f, 238f * boulderPlacement.spriteScale, 0.001f)

        val tallHouseSpec = VisualAssetSpec(
            key = "tall_test_house",
            drawableResId = R.drawable.tmp_earth_prop_boulder_01,
            sourceWidthPx = 128,
            sourceHeightPx = 256,
            anchorXPx = 64f,
            anchorYPx = 240f,
            presentation = VisualPresentation.UPRIGHT_SPRITE,
            filterMode = VisualFilterMode.NEAREST_NEIGHBOR,
            explicitWorldWidth = 128f,
            explicitWorldHeight = 256f
        )
        val houseCollision = ObstacleRect(100f, 400f, 96f, 48f, ObstacleKind.TOWN_HOUSE, visualKey = "tall_test_house")
        val housePlacement = computeSpritePlacement(tallHouseSpec, houseCollision)
        assertEquals(148f, housePlacement.anchorX, 0.001f)
        assertEquals(448f * DEFAULT_OBLIQUE_Y_SCALE, housePlacement.anchorY, 0.001f)
        assertEquals(128f, housePlacement.drawWidth, 0.001f)
        assertEquals(256f, housePlacement.drawHeight, 0.001f)
        assertTrue("Roof overhang must extend well above collision footprint", housePlacement.drawTop < houseCollision.y * DEFAULT_OBLIQUE_Y_SCALE - 150f)

        val widthOnlySpec = tallHouseSpec.copy(explicitWorldWidth = 64f, explicitWorldHeight = 0f)
        val widthPlacement = computeSpritePlacement(widthOnlySpec, houseCollision)
        assertTrue(widthPlacement.isUniformScale)
        assertEquals(0.5f, widthPlacement.scaleX, 0.0001f)
        assertEquals(64f, widthPlacement.drawWidth, 0.001f)
        assertEquals(128f, widthPlacement.drawHeight, 0.001f)

        val heightOnlySpec = tallHouseSpec.copy(explicitWorldWidth = 0f, explicitWorldHeight = 128f)
        val heightPlacement = computeSpritePlacement(heightOnlySpec, houseCollision)
        assertTrue(heightPlacement.isUniformScale)
        assertEquals(0.5f, heightPlacement.scaleY, 0.0001f)
        assertEquals(64f, heightPlacement.drawWidth, 0.001f)
        assertEquals(128f, heightPlacement.drawHeight, 0.001f)
    }

    @Test
    fun registry_supportsExplicitVisualKeysWithoutCoordinateCouplingAndIsolatesDebugAssets() {
        val arbitraryObs = ObstacleRect(
            x = 912f,
            y = 1440f,
            width = 80f,
            height = 40f,
            kind = ObstacleKind.TOWN_HOUSE,
            visualKey = VisualAssetRegistry.KEY_TEMP_EARTH_BOULDER
        )
        // Explicit visualKey resolves in ANY zone at ANY coordinate and kind during debug builds.
        val resolved = VisualAssetRegistry.resolveObstacleSpec(
            zoneId = ZoneId.TOWN_HAVEN.name,
            obs = arbitraryObs,
            isDebugBuild = true,
            experimentsEnabled = true
        )
        assertEquals(VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC, resolved)

        // Release builds and disabled experiments block debugOnly assets even with explicit keys.
        assertNull(VisualAssetRegistry.resolveObstacleSpec(ZoneId.TOWN_HAVEN.name, arbitraryObs, isDebugBuild = false))
        assertNull(VisualAssetRegistry.resolveObstacleSpec(ZoneId.TOWN_HAVEN.name, arbitraryObs, isDebugBuild = true, experimentsEnabled = false))
        assertNull(VisualAssetRegistry.resolveZoneFloorSpec(ZoneId.SOUTH_2.name, null, isDebugBuild = false))
        assertNull(VisualAssetRegistry.resolveZoneFloorSpec(ZoneId.SOUTH_2.name, null, isDebugBuild = true, experimentsEnabled = false))

        // Unknown/missing explicit key falls back to null (geometric) instead of hijacking legacy SOUTH_2 overrides.
        val missingObs = ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR, visualKey = "missing_asset_key")
        assertNull(VisualAssetRegistry.resolveObstacleSpec(ZoneId.SOUTH_2.name, missingObs, isDebugBuild = true))
        assertNull(VisualAssetRegistry.resolveZoneFloorSpec(ZoneId.SOUTH_2.name, "missing_floor_key", isDebugBuild = true))
        assertNull(VisualAssetRegistry.resolve("   ", isDebugBuild = true))
        assertNull(VisualAssetRegistry.resolve(null, isDebugBuild = true))

        // Non-debugOnly production specs resolve in release builds.
        val prodSpec = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.copy(key = "prod_stone", debugOnly = false)
        assertEquals(
            prodSpec,
            VisualAssetRegistry.resolve(
                key = "prod_stone",
                isDebugBuild = false,
                experimentsEnabled = false,
                specs = mapOf("prod_stone" to prodSpec)
            )
        )
    }

    @Test
    fun zoneContentLoader_preservesBackwardsCompatibilityAndParsesOptionalVisualKeys() {
        val json = """
            {
              "schemaVersion": 1,
              "zones": [
                {
                  "id": "TOWN_HAVEN",
                  "title": "Compat Haven",
                  "subtitle": "Test",
                  "virtueTheme": "Stillness",
                  "difficultyLabel": "Safe",
                  "worldWidth": 800,
                  "worldHeight": 800,
                  "groundBaseColor": "#FF101420",
                  "groundAccentColor": "#FF202840",
                  "particleColor": "#FFE5B85B",
                  "defaultSpawn": { "x": 400, "y": 400 },
                  "isSafeZone": true,
                  "floorVisualKey": "  tmp_earth_floor_flagstone_01  ",
                  "walkableRects": [
                    { "x": 100, "y": 100, "width": 600, "height": 600 }
                  ],
                  "obstacles": [
                    { "x": 200, "y": 200, "width": 64, "height": 64, "kind": "STONE_PILLAR", "visualKey": "tmp_earth_prop_boulder_01" },
                    { "x": 500, "y": 200, "width": 64, "height": 64, "kind": "STONE_PILLAR" },
                    { "x": 500, "y": 500, "width": 64, "height": 64, "kind": "STONE_PILLAR", "visualKey": "   " }
                  ],
                  "exits": [],
                  "interactables": [],
                  "enemySpawns": []
                }
              ]
            }
        """.trimIndent()

        val zones = ZoneContentLoader.loadFromJson(json = json, expectedDialogueRefs = emptyList())
        assertEquals(1, zones.size)
        val zone = zones.single()
        assertEquals("tmp_earth_floor_flagstone_01", zone.floorVisualKey)
        assertEquals("tmp_earth_prop_boulder_01", zone.obstacles[0].visualKey)
        assertNull(zone.obstacles[1].visualKey)
        assertNull(zone.obstacles[2].visualKey)
        assertEquals(64f, zone.obstacles[0].width, 0.001f)
        assertEquals(64f, zone.obstacles[0].height, 0.001f)
    }

    @Test
    fun cache_reusesAssetsEnforcesBoundsHandlesFailuresTrimsMemoryAndAvoidsActivityLeak() = runBlocking {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val appContext = RuntimeEnvironment.getApplication()
        var decodeCalls = 0
        var shouldFail = false

        val specA = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.copy(key = "cache_a")
        val specB = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.copy(key = "cache_b")
        val specC = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.copy(key = "cache_c")

        val fakeDecoder = VisualAssetDecoder { _, spec ->
            decodeCalls++
            if (shouldFail) return@VisualAssetDecoder null
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            CachedVisualAsset(
                spec = spec,
                bitmap = bmp,
                imageBitmap = null,
                floorShaderBrush = null,
                byteCount = 100
            )
        }

        // Cache holds applicationContext, never the Activity instance.
        val cache = VisualAssetCache(context = activity, maxBytes = 250, decoder = fakeDecoder)
        assertSame(appContext, cache.appContext)
        assertFalse(cache.appContext is Activity)

        // Repeated zone visits reuse cached entry without re-decoding.
        val first = cache.loadAsync(specA, Dispatchers.Unconfined)
        val second = cache.loadSync(specA)
        assertNotNull(first)
        assertSame(first, second)
        assertEquals(1, decodeCalls)
        assertEquals(100, cache.sizeBytes)

        // LRU eviction keeps total size <= maxBytes.
        assertNotNull(cache.loadSync(specB))
        assertEquals(200, cache.sizeBytes)
        assertNotNull(cache.loadSync(specC))
        assertEquals(200, cache.sizeBytes)
        assertNull("Oldest asset should be evicted", cache.getIfCached("cache_a"))
        assertNotNull(cache.getIfCached("cache_b"))
        assertNotNull(cache.getIfCached("cache_c"))

        // Memory trim reduces size; complete trim (80) evicts all.
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue(cache.sizeBytes <= 125)
        cache.onTrimMemory(80)
        assertEquals(0, cache.sizeBytes)
        assertEquals(0, cache.entryCount)

        // Failed loads return null safely and avoid repeated decode spam until cleared.
        shouldFail = true
        decodeCalls = 0
        assertNull(cache.loadSync(specA))
        assertTrue(cache.hasFailed("cache_a"))
        assertNull(cache.loadSync(specA))
        assertEquals(1, decodeCalls)

        cache.clear()
        assertFalse(cache.hasFailed("cache_a"))

        // Real Android decoder handles invalid drawable resource safely and decodes real assets cleanly.
        val invalidSpec = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC.copy(
            key = "bad_res",
            drawableResId = -1
        )
        assertNull(DefaultAndroidVisualAssetDecoder.decode(appContext, invalidSpec))

        val decodedFloor = DefaultAndroidVisualAssetDecoder.decode(appContext, VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC)
        assertNotNull(decodedFloor?.floorShaderBrush)
        val decodedBoulder = DefaultAndroidVisualAssetDecoder.decode(appContext, VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC)
        val boulderImage = decodedBoulder?.imageBitmap
        assertNotNull(boulderImage)
        assertEquals(256, boulderImage!!.width)
        assertEquals(256, boulderImage.height)
    }

    @Test
    fun viewportCulling_handlesEdgesShakeOverhangsAndSynthetic2580x2580Zone() {
        val canvasW = 1080f
        val canvasH = 2400f
        val zoom = computeCameraZoom(minOf(canvasW, canvasH)) // ~2.2268f
        val center = Vec2(1290f, 1290f)
        val viewport = computeViewportBounds(canvasW, canvasH, center, zoom, DEFAULT_OBLIQUE_Y_SCALE, screenShake = 0f)
        val shakenViewport = computeViewportBounds(canvasW, canvasH, center, zoom, DEFAULT_OBLIQUE_Y_SCALE, screenShake = 18f)

        // Screen shake expands bounds conservatively in all directions.
        assertTrue(shakenViewport.worldRect.left < viewport.worldRect.left - 17f)
        assertTrue(shakenViewport.worldRect.right > viewport.worldRect.right + 17f)
        assertTrue(shakenViewport.obliqueMinY < viewport.obliqueMinY - 10f)
        assertTrue(shakenViewport.obliqueMaxY > viewport.obliqueMaxY + 10f)

        // Tall overhanging sprite remains visible even when its collision base sits below viewport bottom.
        val tallSpec = VisualAssetSpec(
            key = "tall_tower",
            drawableResId = R.drawable.tmp_earth_prop_boulder_01,
            sourceWidthPx = 128,
            sourceHeightPx = 300,
            anchorXPx = 64f,
            anchorYPx = 290f,
            presentation = VisualPresentation.UPRIGHT_SPRITE,
            explicitWorldWidth = 80f,
            explicitWorldHeight = 260f
        )
        val baseWorldY = (viewport.obliqueMaxY + 60f) / DEFAULT_OBLIQUE_Y_SCALE - 40f
        val overhangObs = ObstacleRect(center.x - 40f, baseWorldY, 80f, 40f, ObstacleKind.TOWN_HOUSE, visualKey = "tall_tower")
        val overhangPlacement = computeSpritePlacement(tallSpec, overhangObs)
        assertTrue("Collision base should be offscreen below viewport", (overhangObs.y) * DEFAULT_OBLIQUE_Y_SCALE > viewport.obliqueMaxY)
        assertTrue(
            "Overhanging sprite roof must still be considered visible",
            isObstacleVisible(overhangObs, viewport, DEFAULT_OBLIQUE_Y_SCALE, overhangPlacement, tallSpec)
        )

        // Synthetic 2580x2580 zone (test-only geometry, no Hometown content added to app).
        val largeRect = RoomRect(0f, 0f, 2580f, 2580f)
        assertTrue(isWalkableRectVisible(largeRect, viewport))
        val farRoom = RoomRect(2400f, 2400f, 180f, 180f)
        assertFalse(isWalkableRectVisible(farRoom, viewport))

        val xRange = visibleGridRange(0f, 2580f, viewport.worldRect.left, viewport.worldRect.right, 70f)
        assertNotNull(xRange)
        val visibleVerticalLines = ((xRange!!.second - xRange.first) / 70f).toInt() + 1
        val totalVerticalLines = (2580f / 70f).toInt()
        assertTrue("Grid culling should draw far fewer lines than full 2580 span ($visibleVerticalLines vs $totalVerticalLines)", visibleVerticalLines < totalVerticalLines / 2)

        // Negative coordinate grid range remains valid.
        val negRange = visibleGridRange(-210f, 210f, -100f, 100f, 70f)
        assertEquals(-140f to 140f, negRange)

        // Visible vs far-offscreen entities on synthetic 2580x2580 grid.
        val nearEnemy = EnemyEntity(1, EnemyArchetype.DUNE_STALKER.name, center + Vec2(40f, 20f), center, 50, 50)
        val farEnemy = EnemyEntity(2, EnemyArchetype.DUNE_STALKER.name, Vec2(2500f, 2500f), Vec2(2500f, 2500f), 50, 50)
        assertTrue(isEnemyVisible(nearEnemy, viewport))
        assertFalse(isEnemyVisible(farEnemy, viewport))

        val nearProj = ProjectileEntity(1, true, com.example.game.ElementType.EARTH, center, Vec2(100f, 0f), 14f, 5, 100f, visual = ProjectileVisual.BOULDER)
        val farProj = ProjectileEntity(2, true, com.example.game.ElementType.EARTH, Vec2(10f, 10f), Vec2(100f, 0f), 14f, 5, 100f, visual = ProjectileVisual.BEAM)
        assertTrue(isProjectileVisible(nearProj, viewport))
        assertFalse(isProjectileVisible(farProj, viewport))

        val nearEffect = GroundEffectEntity(1, GroundEffectKind.RECT_PREP, com.example.game.ElementType.EARTH, center, Vec2(1f, 0f), 0f, 0.5f, 1f, length = 120f, width = 40f)
        val farEffect = GroundEffectEntity(2, GroundEffectKind.SPELL_TELEGRAPH, com.example.game.ElementType.FIRE, Vec2(2520f, 20f), radius = 60f, remainingSec = 0.5f, totalSec = 1f)
        assertTrue(isGroundEffectVisible(nearEffect, viewport))
        assertFalse(isGroundEffectVisible(farEffect, viewport))

        val nearExit = ZoneExit("N", CardinalDirection.NORTH, center + Vec2(0f, -80f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(0f, 0f), accentColorArgb = 0xFFE5B85BL)
        val farExit = ZoneExit("Far", CardinalDirection.EAST, Vec2(2540f, 1290f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(0f, 0f), accentColorArgb = 0xFFE5B85BL)
        assertTrue(isExitFloorVisible(nearExit, viewport))
        assertFalse(isExitFloorVisible(farExit, viewport))

        val nearNode = InteractableNode("near_n", "Near", InteractableType.LORE_TABLET, center + Vec2(-60f, 0f), accentColorArgb = 0xFFE5B85BL)
        val farNode = InteractableNode("far_n", "Far", InteractableType.MIRROR_PORTAL, Vec2(40f, 2540f), accentColorArgb = 0xFFE5B85BL)
        assertTrue(isInteractableFloorVisible(nearNode, viewport))
        assertTrue(isInteractableObliqueVisible(nearNode, viewport))
        assertFalse(isInteractableFloorVisible(farNode, viewport))
        assertFalse(isInteractableObliqueVisible(farNode, viewport))

        assertTrue(isParticleVisible(AmbientParticle(center, Vec2.Zero, 3f, 0.5f, 0xFFFFFFFFL), viewport))
        assertFalse(isParticleVisible(AmbientParticle(Vec2(2560f, 2560f), Vec2.Zero, 3f, 0.5f, 0xFFFFFFFFL), viewport))

        assertTrue(isLabelVisible(center.x, center.y * DEFAULT_OBLIQUE_Y_SCALE, 100f, 20f, viewport))
        assertFalse(isLabelVisible(2560f, 2560f * DEFAULT_OBLIQUE_Y_SCALE, 100f, 20f, viewport))

        // Just-outside obstacle caught by screen shake padding.
        val edgeObs = ObstacleRect(viewport.worldRect.right + 10f, center.y, 40f, 40f, ObstacleKind.STONE_PILLAR)
        assertFalse(isObstacleVisible(edgeObs, viewport))
        assertTrue(isObstacleVisible(edgeObs, shakenViewport))

        // Representative obstacle array across 2580x2580 world: verify only near items survive and sortY order stays exact.
        val allObstacles = (0..10).flatMap { gx ->
            (0..10).map { gy ->
                ObstacleRect(gx * 240f, gy * 240f, 64f, 64f, ObstacleKind.TOWN_HOUSE)
            }
        }
        val visibleObs = allObstacles.filter { isObstacleVisible(it, viewport) }
        assertTrue("Expected significant culling across 121 obstacles (kept ${visibleObs.size})", visibleObs.size in 1..40)
        val sortedVisible = visibleObs.sortedBy { (it.y + it.height) * DEFAULT_OBLIQUE_Y_SCALE }
        val sortedAllFiltered = allObstacles
            .sortedBy { (it.y + it.height) * DEFAULT_OBLIQUE_Y_SCALE }
            .filter { isObstacleVisible(it, viewport) }
        assertEquals(sortedAllFiltered, sortedVisible)
    }
}
