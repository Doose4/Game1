package com.example

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.game.CardinalDirection
import com.example.game.DebugTrainingRoom
import com.example.game.FrameTimingTracker
import com.example.game.GameEngine
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.ui.rendering.CachedVisualAsset
import com.example.ui.rendering.CharacterAssetRegistry
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualAssetRegistry
import com.example.ui.rendering.VisualAssetSpec
import com.example.ui.rendering.VisualPresentation
import com.example.ui.resolveZoneFloorFillColorArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class GateA45PerformanceAndTransitionTest {

    private fun appContext(): Application = ApplicationProvider.getApplicationContext()

    private fun fakeAsset(spec: VisualAssetSpec, width: Int = 16, height: Int = 16): CachedVisualAsset {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return CachedVisualAsset(
            spec = spec,
            bitmap = bitmap,
            imageBitmap = null,
            floorShaderBrush = null
        )
    }

    @Test
    fun concurrentLoadAsync_deduplicatesIntoSingleDecode() = runBlocking {
        val decodeCalls = AtomicInteger(0)
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val cache = VisualAssetCache(
            context = appContext(),
            decoder = { _, spec ->
                decodeCalls.incrementAndGet()
                startedLatch.countDown()
                releaseLatch.await()
                fakeAsset(spec)
            }
        )
        val spec = VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC

        val first = async(Dispatchers.IO) { cache.loadAsync(spec, Dispatchers.IO) }
        startedLatch.await()
        val waiters = (1..3).map {
            async(Dispatchers.IO) { cache.loadAsync(spec, Dispatchers.IO) }
        }
        // Give waiters a moment to register on the in-flight deferred.
        Thread.sleep(25L)
        releaseLatch.countDown()

        val results = listOf(first) + waiters
        val resolved = results.awaitAll()
        assertTrue(resolved.all { it != null })
        assertEquals(1, decodeCalls.get())
        val stats = cache.stats()
        assertEquals(1L, stats.decodeCount)
        assertEquals(1L, stats.misses)
        assertTrue("Expected deduped waits > 0, got ${stats.dedupedWaitCount}", stats.dedupedWaitCount > 0L)
        assertEquals(0L, stats.failureCount)
    }

    @Test
    fun repeatedZoneTransitions_reuseCacheWithoutRedecodingAndResetStatsPreservesBitmaps() = runBlocking {
        val decodeCalls = AtomicInteger(0)
        val cache = VisualAssetCache(
            context = appContext(),
            decoder = { _, spec ->
                decodeCalls.incrementAndGet()
                fakeAsset(spec)
            }
        )

        val south2 = ZoneDefinition(
            id = "SOUTH_2",
            title = "South 2",
            subtitle = "Fixture",
            virtueTheme = "Test",
            difficultyLabel = "Test",
            worldWidth = 860f,
            worldHeight = 960f,
            groundBaseColorArgb = 0xFF2B241CL,
            groundAccentColorArgb = 0xFF3E3427L,
            particleColorArgb = 0xFFE5B85BL,
            defaultSpawn = Vec2(430f, 130f),
            walkableRects = listOf(RoomRect(140f, 70f, 580f, 800f)),
            obstacles = listOf(
                ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR),
                ObstacleRect(550f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
            )
        )
        val south1 = south2.copy(
            id = "SOUTH_1",
            obstacles = emptyList(),
            exits = listOf(
                ZoneExit("South", CardinalDirection.SOUTH, Vec2(430f, 800f), targetZone = "SOUTH_2", spawnPos = Vec2(430f, 130f), accentColorArgb = 0xFFE5B85BL)
            )
        )
        val south3 = south2.copy(
            id = "SOUTH_3",
            obstacles = emptyList(),
            exits = listOf(
                ZoneExit("North", CardinalDirection.NORTH, Vec2(430f, 100f), targetZone = "SOUTH_2", spawnPos = Vec2(430f, 750f), accentColorArgb = 0xFFE5B85BL)
            )
        )
        val fixtures = mapOf(south1.id to south1, south2.id to south2, south3.id to south3)

        // Preload SOUTH_2 assets from SOUTH_1 before entering.
        val preloadFromSouth1 = VisualAssetRegistry.resolveAdjacentZoneSpecs(
            zone = south1,
            resolveZoneById = fixtures::get,
            isDebugBuild = true
        )
        assertEquals(2, preloadFromSouth1.size)
        for (spec in preloadFromSouth1) {
            assertNotNull(cache.loadAsync(spec, Dispatchers.Unconfined))
        }
        assertEquals(2, decodeCalls.get())

        // Visit SOUTH_2 -> SOUTH_3 -> SOUTH_2 -> SOUTH_1 -> SOUTH_2.
        val transitionSequence = listOf(south2, south3, south2, south1, south2)
        for (zone in transitionSequence) {
            val floor = VisualAssetRegistry.resolveZoneFloorSpec(zone.id, zone.floorVisualKey, isDebugBuild = true)
            if (floor != null) {
                assertNotNull(cache.loadAsync(floor, Dispatchers.Unconfined))
            }
            for (obs in zone.obstacles) {
                val obsSpec = VisualAssetRegistry.resolveObstacleSpec(zone.id, obs, isDebugBuild = true)
                if (obsSpec != null) {
                    assertNotNull(cache.loadAsync(obsSpec, Dispatchers.Unconfined))
                }
            }
        }
        assertEquals("Assets should decode once and stay cached across transitions", 2, decodeCalls.get())
        val statsBeforeReset = cache.stats()
        assertEquals(6L, statsBeforeReset.hits) // 3 visits to SOUTH_2 * (floor + boulder)
        assertEquals(2L, statsBeforeReset.misses)
        assertEquals(2, statsBeforeReset.entryCount)

        // Resetting diagnostics counters must NOT evict cached bitmaps.
        cache.resetStats()
        val statsAfterReset = cache.stats()
        assertEquals(0L, statsAfterReset.hits)
        assertEquals(0L, statsAfterReset.misses)
        assertEquals(0L, statsAfterReset.decodeCount)
        assertEquals(2, statsAfterReset.entryCount)
        assertNotNull(cache.getIfCached(VisualAssetRegistry.KEY_TEMP_EARTH_FLOOR))
    }

    @Test
    fun adjacentZoneResolution_preloadsSouth2OnlyInDebugWithExperimentsEnabled() {
        val south2 = ZoneDefinition(
            id = "SOUTH_2",
            title = "South 2",
            subtitle = "Fixture",
            virtueTheme = "Test",
            difficultyLabel = "Test",
            worldWidth = 860f,
            worldHeight = 960f,
            groundBaseColorArgb = 0xFF2B241CL,
            groundAccentColorArgb = 0xFF3E3427L,
            particleColorArgb = 0xFFE5B85BL,
            defaultSpawn = Vec2(430f, 130f),
            walkableRects = listOf(RoomRect(140f, 70f, 580f, 800f)),
            obstacles = listOf(
                ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR),
                ObstacleRect(550f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
            )
        )
        val south1 = south2.copy(
            id = "SOUTH_1",
            obstacles = emptyList(),
            exits = listOf(
                ZoneExit("South", CardinalDirection.SOUTH, Vec2(430f, 800f), targetZone = "SOUTH_2", spawnPos = Vec2(430f, 130f), accentColorArgb = 0xFFE5B85BL)
            )
        )
        val south3 = south2.copy(
            id = "SOUTH_3",
            obstacles = emptyList(),
            exits = listOf(
                ZoneExit("North", CardinalDirection.NORTH, Vec2(430f, 100f), targetZone = "SOUTH_2", spawnPos = Vec2(430f, 750f), accentColorArgb = 0xFFE5B85BL)
            )
        )
        val haven = south2.copy(id = "TOWN_HAVEN", obstacles = emptyList(), exits = emptyList())
        val fixtures = mapOf(south1.id to south1, south2.id to south2, south3.id to south3, haven.id to haven)

        val fromSouth1Debug = VisualAssetRegistry.resolveAdjacentZoneSpecs(
            zone = south1,
            resolveZoneById = fixtures::get,
            isDebugBuild = true
        )
        val fromSouth3Debug = VisualAssetRegistry.resolveAdjacentZoneSpecs(
            zone = south3,
            resolveZoneById = fixtures::get,
            isDebugBuild = true
        )
        val expectedKeys = setOf(
            VisualAssetRegistry.KEY_TEMP_EARTH_FLOOR,
            VisualAssetRegistry.KEY_TEMP_EARTH_BOULDER
        )
        assertEquals(expectedKeys, fromSouth1Debug.map { it.key }.toSet())
        assertEquals(expectedKeys, fromSouth3Debug.map { it.key }.toSet())

        // Release builds and disabled experiments never preload debug-only assets.
        assertTrue(
            VisualAssetRegistry.resolveAdjacentZoneSpecs(
                zone = south1,
                resolveZoneById = fixtures::get,
                isDebugBuild = false
            ).isEmpty()
        )
        assertTrue(
            VisualAssetRegistry.resolveAdjacentZoneSpecs(
                zone = south1,
                resolveZoneById = fixtures::get,
                isDebugBuild = true,
                floorExperimentsEnabled = false,
                boulderExperimentsEnabled = false
            ).isEmpty()
        )
        // Havenreach is not directly adjacent to SOUTH_2.
        assertTrue(
            VisualAssetRegistry.resolveAdjacentZoneSpecs(
                zone = haven,
                resolveZoneById = fixtures::get,
                isDebugBuild = true
            ).isEmpty()
        )
    }

    @Test
    fun failedLoad_cachesFailureWithoutRetryChurnAndRevertsToZoneBaseFallbackColor() = runBlocking {
        val decodeCalls = AtomicInteger(0)
        val cache = VisualAssetCache(
            context = appContext(),
            decoder = { _, _ ->
                decodeCalls.incrementAndGet()
                null
            }
        )
        val spec = VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC
        val south2Base = 0xFF2B241CL

        // While loading (not cached, not failed), use compatible warm stone fallback color.
        val loadingColor = resolveZoneFloorFillColorArgb(
            zoneBaseColorArgb = south2Base,
            floorSpec = spec,
            hasFloorBrush = false,
            hasFloorFailed = false
        )
        assertEquals(spec.loadingFallbackColorArgb, loadingColor)
        assertFalse(loadingColor == south2Base)

        assertNull(cache.loadAsync(spec, Dispatchers.Unconfined))
        assertTrue(cache.hasFailed(spec.key))
        // Repeated request does NOT invoke decoder again.
        assertNull(cache.loadAsync(spec, Dispatchers.Unconfined))
        assertEquals(1, decodeCalls.get())
        assertEquals(1L, cache.stats().failureCount)

        // Once failed, revert immediately to exact geometric zone base color.
        val failedFallbackColor = resolveZoneFloorFillColorArgb(
            zoneBaseColorArgb = south2Base,
            floorSpec = spec,
            hasFloorBrush = false,
            hasFloorFailed = true
        )
        assertEquals(south2Base, failedFallbackColor)
    }

    @Test
    fun frameTimingTracker_tracksIntervalsWorkFrequencyAndResetAccurately() {
        val tracker = FrameTimingTracker(slowFrameThresholdMs = 20f)

        // Disabled by default: ignores everything.
        tracker.recordFrameDurationMs(25f)
        tracker.recordActiveIntervalMs(60f, 0.05f)
        assertEquals(0L, tracker.snapshot().frameCount)
        assertEquals(0L, tracker.snapshot().intervalCount)

        tracker.setEnabled(true)
        tracker.recordFrameDurationMs(10f)
        tracker.recordFrameDurationMs(22f)
        tracker.recordFrameDurationMs(4f)
        tracker.recordActiveIntervalMs(20f, 0.02f)
        tracker.recordActiveIntervalMs(80f, 0.05f) // clamped interval > 50ms
        tracker.recordActiveIntervalMs(25f, 0.025f)

        val snap = tracker.snapshot()
        assertEquals(3L, snap.frameCount)
        assertEquals(1L, snap.slowFrameCount)
        assertEquals(12f, snap.avgWorkMs, 0.001f)
        assertEquals(22f, snap.worstFrameMs, 0.001f)
        assertEquals(4f, snap.lastFrameMs, 0.001f)
        assertEquals(3L, snap.intervalCount)
        assertEquals(1L, snap.intervalsOver50msCount)
        assertEquals(80f, snap.worstIntervalMs, 0.001f)
        assertEquals(0.125f, snap.realActiveElapsedSec, 0.0001f)
        assertEquals(0.095f, snap.simulatedElapsedSec, 0.0001f)
        assertEquals(24f, snap.simUpdatesPerSec, 0.1f)
        assertEquals(0.76f, snap.simTimeRatio, 0.005f)

        tracker.reset()
        val cleared = tracker.snapshot()
        assertEquals(0L, cleared.frameCount)
        assertEquals(0L, cleared.intervalCount)
        assertEquals(0L, cleared.intervalsOver50msCount)
        assertEquals(0f, cleared.realActiveElapsedSec, 0.0001f)
        assertEquals(0f, cleared.simulatedElapsedSec, 0.0001f)
    }

    @Test
    fun dtClampAbove50ms_causesDeterministicSimulationTimeLoss() {
        val tracker = FrameTimingTracker()
        tracker.setEnabled(true)
        val engine = GameEngine(heroName = "Wanderer")
        val startElapsed = engine.snapshot().simulationElapsedSec

        // Simulate 5 emulator-stalled loop iterations of 80ms each (0.40s real active time).
        val rawIntervalSec = 0.080f
        repeat(5) {
            val clampedDt = rawIntervalSec.coerceIn(0.001f, 0.05f)
            engine.tick(clampedDt)
            tracker.recordActiveIntervalMs(rawIntervalSec * 1000f, clampedDt)
        }

        val simulatedDelta = engine.snapshot().simulationElapsedSec - startElapsed
        val snap = tracker.snapshot()
        assertEquals(5L, snap.intervalsOver50msCount)
        assertEquals(0.40f, snap.realActiveElapsedSec, 0.0001f)
        assertEquals(0.25f, simulatedDelta, 0.0001f)
        assertEquals(0.625f, snap.simTimeRatio, 0.001f)
    }

    @Test
    fun geometricPresentationMode_skipsCharacterSpriteLayerResolution() {
        assertNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.GEOMETRIC,
                isDebugBuild = true
            )
        )
        assertNotNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = true
            )
        )
        // Unused spec check ensures custom non-fallback specs leave base floor unchanged.
        val customNoFallback = VisualAssetSpec(
            key = "custom_floor",
            drawableResId = R.drawable.tmp_earth_floor_flagstone_01,
            sourceWidthPx = 256,
            sourceHeightPx = 256,
            presentation = VisualPresentation.GROUND_TILE,
            tileWorldWidth = 100f,
            tileWorldHeight = 100f
        )
        assertEquals(
            0xFF1C1B13L,
            resolveZoneFloorFillColorArgb(
                zoneBaseColorArgb = 0xFF1C1B13L,
                floorSpec = customNoFallback,
                hasFloorBrush = false,
                hasFloorFailed = false
            )
        )
    }
}
