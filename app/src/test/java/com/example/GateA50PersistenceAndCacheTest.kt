package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.game.GameEngine
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.ui.WorldCanvas
import com.example.ui.rendering.CachedVisualAsset
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualAssetRegistry
import com.example.ui.rendering.VisualAssetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA50PersistenceAndCacheTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var appContext: Application

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun userSettingsStore_characterizesDefaultsRoundTripClampingAndLegacyEdgeCases() {
        val prefs = appContext.getSharedPreferences("veiled_compass_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = UserSettingsStore(appContext)
        val defaults = store.load()
        assertEquals(0.75f, defaults.sfxVolume, 0.0001f)
        assertEquals(HudTextScale.STANDARD, defaults.textScale)
        assertTrue(defaults.kitingAutoAim)
        assertTrue(defaults.vibrationEnabled)
        assertFalse(defaults.supporterPassOwned)
        assertEquals(0, defaults.tipsCount)

        // Round trip
        val custom = UserSettings(
            sfxVolume = 0.42f,
            textScale = HudTextScale.LARGE,
            kitingAutoAim = false,
            vibrationEnabled = false,
            supporterPassOwned = true,
            tipsCount = 3
        )
        store.save(custom)
        assertEquals(custom, store.load())

        // Out-of-range clamping & unknown enum fallback
        prefs.edit()
            .putFloat("sfx_volume", 2.5f)
            .putString("text_scale", "UNKNOWN_SCALE")
            .putInt("tips_count", -7)
            .commit()
        val clamped = store.load()
        assertEquals(1f, clamped.sfxVolume, 0.0001f)
        assertEquals(HudTextScale.STANDARD, clamped.textScale)
        assertEquals(0, clamped.tipsCount)

        // Characterize NaN passthrough quirk in current coerceIn (do not change semantics here)
        prefs.edit().putFloat("sfx_volume", Float.NaN).commit()
        assertTrue(store.load().sfxVolume.isNaN())
    }

    @Test
    fun visualCacheEvictionEpoch_incrementsOnlyWhenEntriesAreRemoved() {
        val decodeCalls = AtomicInteger(0)
        val cache = VisualAssetCache(
            context = appContext,
            maxBytes = 1024,
            decoder = { _, spec ->
                decodeCalls.incrementAndGet()
                val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                CachedVisualAsset(
                    spec = spec,
                    bitmap = bmp,
                    imageBitmap = null,
                    floorShaderBrush = null,
                    byteCount = 400
                )
            }
        )
        assertEquals(0L, cache.evictionEpoch.value)

        // Trimming empty cache must not bump evictionEpoch
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        cache.clear()
        assertEquals(0L, cache.evictionEpoch.value)

        val floor = VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC
        val boulder = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC
        assertNotNull(cache.loadSync(floor))
        assertNotNull(cache.loadSync(boulder))
        assertEquals(800, cache.sizeBytes)

        // Background trim drops size to <= maxBytes/2 (512), evicting at least one item
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(1L, cache.evictionEpoch.value)
        assertTrue(cache.sizeBytes <= 512)

        // Critical trim evicts remaining entries
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(2L, cache.evictionEpoch.value)
        assertEquals(0, cache.entryCount)

        // Re-clear when already empty does not bump again
        cache.clear()
        assertEquals(2L, cache.evictionEpoch.value)
    }

    @Test
    fun worldCanvas_recoversEvictedFloorAssetWhileStayingInSameZone() {
        val decodeCalls = AtomicInteger(0)
        val cache = VisualAssetCache(
            context = appContext,
            decoder = { _, spec: VisualAssetSpec ->
                decodeCalls.incrementAndGet()
                val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                CachedVisualAsset(
                    spec = spec,
                    bitmap = bmp,
                    imageBitmap = null,
                    floorShaderBrush = null
                )
            }
        )
        val south2Zone = ZoneDefinition(
            id = "SOUTH_2",
            title = "South 2 Fixture",
            subtitle = "Cache recovery test",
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
        val south2Frame = GameEngine().snapshot().copy(zone = south2Zone)

        composeRule.setContent {
            WorldCanvas(
                frame = south2Frame,
                visualCache = cache
            )
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            cache.getIfCached(VisualAssetRegistry.KEY_TEMP_EARTH_FLOOR) != null &&
                cache.getIfCached(VisualAssetRegistry.KEY_TEMP_EARTH_BOULDER) != null
        }
        val initialDecodes = decodeCalls.get()
        assertTrue(initialDecodes >= 2)

        // Evict all cached assets while WorldCanvas stays in SOUTH_2
        cache.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        assertEquals(0, cache.entryCount)

        // WorldCanvas must automatically re-load active zone assets without changing zone
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            cache.getIfCached(VisualAssetRegistry.KEY_TEMP_EARTH_FLOOR) != null &&
                cache.getIfCached(VisualAssetRegistry.KEY_TEMP_EARTH_BOULDER) != null
        }
        assertTrue("Expected re-decode after eviction", decodeCalls.get() >= initialDecodes + 2)
    }
}
