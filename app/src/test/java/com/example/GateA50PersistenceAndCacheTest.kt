package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.CampaignEntity
import com.example.data.CampaignRepository
import com.example.data.CampaignSave
import com.example.data.CampaignTypeConverters
import com.example.data.HudTextScale
import com.example.data.RoomCampaignRepository
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.data.VeiledCompassDatabase
import com.example.game.GameEngine
import com.example.game.ZoneId
import com.example.ui.WorldCanvas
import com.example.ui.rendering.CachedVisualAsset
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualAssetRegistry
import com.example.ui.rendering.VisualAssetSpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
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
    private lateinit var database: VeiledCompassDatabase
    private lateinit var repository: RoomCampaignRepository

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(appContext, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomCampaignRepository(database.campaignDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private data class ColumnSpec(
        val name: String,
        val type: String,
        val notNull: Int,
        val pk: Int
    )

    @Test
    fun v1DatabaseSchema_matchesReproducibleColumnContract() {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(appContext)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `campaigns` (
                                `id` TEXT NOT NULL,
                                `heroName` TEXT NOT NULL,
                                `currentZoneId` TEXT NOT NULL,
                                `aetherShards` INTEGER NOT NULL,
                                `vitalRank` INTEGER NOT NULL,
                                `hasteRank` INTEGER NOT NULL,
                                `powerRank` INTEGER NOT NULL,
                                `unlockedSigils` TEXT NOT NULL,
                                `defeatedBosses` TEXT NOT NULL,
                                `discoveredZones` TEXT NOT NULL,
                                `discoveredLore` TEXT NOT NULL,
                                `campaignCompleted` INTEGER NOT NULL,
                                `defeatsCount` INTEGER NOT NULL,
                                `updatedAtMs` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase

            // Verify schema user_version == 1
            db.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }

        // Verify single user table: campaigns
        val tables = mutableListOf<String>()
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                "AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tables += cursor.getString(0)
            }
        }
        assertEquals(listOf("campaigns"), tables)

        // Verify exact v1 column definitions
        val columns = mutableListOf<ColumnSpec>()
        db.query("PRAGMA table_info('campaigns')").use { cursor ->
            while (cursor.moveToNext()) {
                columns += ColumnSpec(
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    type = cursor.getString(cursor.getColumnIndexOrThrow("type")),
                    notNull = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")),
                    pk = cursor.getInt(cursor.getColumnIndexOrThrow("pk"))
                )
            }
        }

        val expectedColumns = listOf(
            ColumnSpec("id", "TEXT", 1, 1),
            ColumnSpec("heroName", "TEXT", 1, 0),
            ColumnSpec("currentZoneId", "TEXT", 1, 0),
            ColumnSpec("aetherShards", "INTEGER", 1, 0),
            ColumnSpec("vitalRank", "INTEGER", 1, 0),
            ColumnSpec("hasteRank", "INTEGER", 1, 0),
            ColumnSpec("powerRank", "INTEGER", 1, 0),
            ColumnSpec("unlockedSigils", "TEXT", 1, 0),
            ColumnSpec("defeatedBosses", "TEXT", 1, 0),
            ColumnSpec("discoveredZones", "TEXT", 1, 0),
            ColumnSpec("discoveredLore", "TEXT", 1, 0),
            ColumnSpec("campaignCompleted", "INTEGER", 1, 0),
            ColumnSpec("defeatsCount", "INTEGER", 1, 0),
            ColumnSpec("updatedAtMs", "INTEGER", 1, 0)
        )
            assertEquals(expectedColumns, columns)
        } finally {
            helper.close()
        }
    }

    @Test
    fun legacyFixtures_roundTripMinimalAndFullCompletedV1Rows() = runBlocking {
        val db = database.openHelper.writableDatabase

        // Fixture 1: minimal empty legacy row
        db.execSQL(
            """
            INSERT INTO campaigns (
                id, heroName, currentZoneId, aetherShards,
                vitalRank, hasteRank, powerRank,
                unlockedSigils, defeatedBosses, discoveredZones, discoveredLore,
                campaignCompleted, defeatsCount, updatedAtMs
            ) VALUES (
                'primary', 'Wanderer', 'TOWN_HAVEN', 0,
                0, 0, 0,
                '', '', 'TOWN_HAVEN', '',
                0, 0, 1700000000000
            )
            """.trimIndent()
        )
        val minimal = repository.ensurePrimarySave("OtherName").getOrThrow()
        assertEquals("Wanderer", minimal.heroName)
        assertEquals("TOWN_HAVEN", minimal.currentZoneId)
        assertEquals(0L, minimal.aetherShards)
        assertTrue(minimal.unlockedSigils.isEmpty())
        assertTrue(minimal.defeatedBosses.isEmpty())
        assertEquals(listOf("TOWN_HAVEN"), minimal.discoveredZones)
        assertTrue(minimal.discoveredLore.isEmpty())
        assertFalse(minimal.campaignCompleted)

        // Calling ensurePrimarySave again must preserve existing row without overwriting
        val secondEnsure = repository.ensurePrimarySave("Different").getOrThrow()
        assertEquals(minimal, secondEnsure)

        // Fixture 2: full completed legacy row with all 4 sigils and max ranks
        db.execSQL(
            """
            INSERT OR REPLACE INTO campaigns (
                id, heroName, currentZoneId, aetherShards,
                vitalRank, hasteRank, powerRank,
                unlockedSigils, defeatedBosses, discoveredZones, discoveredLore,
                campaignCompleted, defeatsCount, updatedAtMs
            ) VALUES (
                'primary', 'Elder', 'FINAL_SANCTUM', 999999,
                10, 10, 10,
                'AIR|WATER|FIRE|EARTH',
                'MINI_NORTH_AIR|NORTH_GUARDIAN|MINI_EAST_WATER|EAST_SIREN|MINI_WEST_FIRE|WEST_HERMIT|MINI_SOUTH_EARTH|SOUTH_BASTION|FINAL_SOVEREIGN',
                'TOWN_HAVEN|NORTH_1|SOUTH_2|FINAL_SANCTUM',
                'LORE_NORTH_1|LORE_SOUTH_1|LORE_LAIR_MIRROR',
                1, 4, 1700000005000
            )
            """.trimIndent()
        )
        val full = repository.observePrimarySave().first()
        assertNotNull(full)
        assertEquals("Elder", full!!.heroName)
        assertEquals("FINAL_SANCTUM", full.currentZoneId)
        assertEquals(999999L, full.aetherShards)
        assertEquals(10L, full.vitalRank)
        assertEquals(375, full.maxHp())
        assertEquals(0.45f, full.cooldownMultiplier(), 0.0001f)
        assertEquals(2.20f, full.potencyMultiplier(), 0.0001f)
        assertEquals(listOf("AIR", "WATER", "FIRE", "EARTH"), full.unlockedSigils)
        assertEquals(9, full.defeatedBosses.size)
        assertTrue(full.campaignCompleted)
        assertEquals(4L, full.defeatsCount)
    }

    @Test
    fun entityFromDomain_andPipeConverter_characterizeClampingAndDelimiterRisk() {
        val extreme = CampaignSave(
            id = "   ",
            heroName = "   " + "A".repeat(45) + "   ",
            currentZoneId = "NORTH_1",
            aetherShards = 5_000_000L,
            vitalRank = -3L,
            hasteRank = 99L,
            powerRank = 11L,
            unlockedSigils = listOf("AIR", "", "AIR", "FIRE"),
            defeatedBosses = listOf("B1|PHASE2", "B2"),
            discoveredZones = listOf("TOWN_HAVEN", "TOWN_HAVEN"),
            discoveredLore = listOf("L1"),
            defeatsCount = 50_000L
        )
        val entity = CampaignEntity.fromDomain(extreme)
        assertEquals(CampaignRepository.PRIMARY_CAMPAIGN_ID, entity.id)
        assertEquals("A".repeat(30), entity.heroName)
        assertEquals(1_000_000L, entity.aetherShards)
        assertEquals(0L, entity.vitalRank)
        assertEquals(10L, entity.hasteRank)
        assertEquals(10L, entity.powerRank)
        assertEquals(10_000L, entity.defeatsCount)

        // Characterize pipe-delimiter limitation (must be replaced in future migration)
        val conv = CampaignTypeConverters()
        val serialized = conv.fromStringList(entity.defeatedBosses)
        val deserialized = conv.toStringList(serialized)
        assertEquals(listOf("B1", "PHASE2", "B2"), deserialized)
    }

    @Test
    fun userSettingsStore_characterizesDefaultsRoundTripClampingAndLegacyEdgeCases() {
        val prefs = appContext.getSharedPreferences("veiled_compass_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = UserSettingsStore(appContext)

        // Defaults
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
    fun legacyGameEngine_startsAtFullMaxHpAndHealsByMaxHpDeltaOnSync() {
        val initial = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name, vitalRank = 0L)
        val engine = GameEngine(initialSave = initial)
        assertEquals(125, engine.snapshot().playerMaxHp)
        assertEquals(125, engine.snapshot().playerHp)

        // Increasing vitalRank grants +25 maxHp AND immediately heals +25 playerHp in legacy behavior
        engine.syncFromSave(initial.copy(vitalRank = 2L))
        assertEquals(175, engine.snapshot().playerMaxHp)
        assertEquals(175, engine.snapshot().playerHp)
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
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.SOUTH_2.name))
        val south2Frame = engine.snapshot()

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
