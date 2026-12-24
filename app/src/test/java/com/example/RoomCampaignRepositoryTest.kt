package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.RoomCampaignRepository
import com.example.data.VeiledCompassDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomCampaignRepositoryTest {

    private lateinit var database: VeiledCompassDatabase
    private lateinit var repository: RoomCampaignRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, VeiledCompassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomCampaignRepository(database.campaignDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun ensureSave_saveProgress_andReset_persistLocally() = runBlocking {
        val initial = repository.ensurePrimarySave("Wanderer").getOrThrow()
        assertEquals("TOWN_HAVEN", initial.currentZoneId)
        assertTrue(initial.unlockedSigils.isEmpty())

        val progressed = initial.copy(
            currentZoneId = "NORTH_2",
            aetherShards = 85L,
            vitalRank = 2L,
            unlockedSigils = listOf("AIR"),
            defeatedBosses = listOf("MINI_NORTH_AIR", "NORTH_GUARDIAN"),
            discoveredZones = listOf("TOWN_HAVEN", "NORTH_1", "NORTH_2"),
            discoveredLore = listOf("LORE_NORTH_1")
        )
        assertTrue(repository.saveProgress(progressed).isSuccess)

        val observed = repository.observePrimarySave().first()
        assertEquals("NORTH_2", observed?.currentZoneId)
        assertEquals(85L, observed?.aetherShards)
        assertEquals(2L, observed?.vitalRank)
        assertEquals(listOf("AIR"), observed?.unlockedSigils)
        assertEquals(listOf("MINI_NORTH_AIR", "NORTH_GUARDIAN"), observed?.defeatedBosses)

        assertTrue(repository.resetCampaign("Wanderer").isSuccess)
        val afterReset = repository.observePrimarySave().first()
        assertEquals("TOWN_HAVEN", afterReset?.currentZoneId)
        assertEquals(0L, afterReset?.aetherShards)
        assertTrue(afterReset?.unlockedSigils.orEmpty().isEmpty())
        assertFalse(afterReset?.campaignCompleted ?: true)
    }

    @Test
    fun saveProgress_preservesLargeExpansionCollectionsWithoutTruncation() = runBlocking {
        val zones = listOf(
            "TOWN_HAVEN",
            "NORTH_1", "NORTH_2", "NORTH_3", "NORTH_4",
            "EAST_1", "EAST_2", "EAST_3", "EAST_4",
            "WEST_1", "WEST_2", "WEST_3", "WEST_4",
            "SOUTH_1", "SOUTH_2", "SOUTH_3", "SOUTH_4",
            "FINAL_SANCTUM"
        ) + (19..35).map { "DUNGEON_ZONE_$it" }

        val lore = listOf(
            "LORE_NORTH_1", "LORE_CASTLE_STILLNESS",
            "LORE_EAST_1", "LORE_EAST_DEEP",
            "LORE_WEST_1", "LORE_SOUTH_1",
            "LORE_SOUTH_BASTION", "LORE_LAIR_MIRROR"
        ) + (9..34).map { "LORE_EXPANDED_$it" }

        val bosses = listOf(
            "MINI_NORTH_AIR", "NORTH_GUARDIAN",
            "MINI_EAST_WATER", "EAST_SIREN",
            "MINI_WEST_FIRE", "WEST_HERMIT",
            "MINI_SOUTH_EARTH", "SOUTH_BASTION",
            "FINAL_SOVEREIGN"
        ) + (10..24).map { "DUNGEON_BOSS_$it" }

        val sigils = listOf("AIR", "WATER", "FIRE", "EARTH", "ASTRAL", "ECLIPSE")

        assertTrue(zones.size >= 30)
        assertTrue(lore.size >= 30)
        assertTrue(bosses.size >= 20)
        assertTrue(sigils.size > 4)

        val expandedSave = com.example.data.CampaignSave(
            heroName = "Wanderer",
            currentZoneId = "DUNGEON_ZONE_35",
            aetherShards = 1250L,
            vitalRank = 4L,
            hasteRank = 3L,
            powerRank = 5L,
            unlockedSigils = sigils,
            defeatedBosses = bosses,
            discoveredZones = zones,
            discoveredLore = lore,
            campaignCompleted = true,
            defeatsCount = 2L
        )

        assertTrue(repository.saveProgress(expandedSave).isSuccess)

        val loadedFromQuery = database.campaignDao().getCampaign(com.example.data.CampaignRepository.PRIMARY_CAMPAIGN_ID)?.toDomain()
        val loadedFromRepo = repository.ensurePrimarySave("Wanderer").getOrThrow()

        assertEquals(sigils, loadedFromQuery?.unlockedSigils)
        assertEquals(bosses, loadedFromQuery?.defeatedBosses)
        assertEquals(zones, loadedFromQuery?.discoveredZones)
        assertEquals(lore, loadedFromQuery?.discoveredLore)

        assertEquals(sigils, loadedFromRepo.unlockedSigils)
        assertEquals(bosses, loadedFromRepo.defeatedBosses)
        assertEquals(zones, loadedFromRepo.discoveredZones)
        assertEquals(lore, loadedFromRepo.discoveredLore)
        assertEquals("DUNGEON_ZONE_35", loadedFromRepo.currentZoneId)
    }

    @Test
    fun fromDomain_andTypeConverters_preserveDistinctAndInsertionOrder() = runBlocking {
        val saveWithDuplicates = com.example.data.CampaignSave(
            unlockedSigils = listOf("WATER", "AIR", "WATER", "EARTH", "FIRE", "AIR", "VOID"),
            defeatedBosses = listOf("B2", "B1", "B2", "B3", "B1"),
            discoveredZones = listOf("NORTH_1", "TOWN_HAVEN", "NORTH_1", "EAST_1"),
            discoveredLore = listOf("LORE_B", "LORE_A", "LORE_B", "LORE_C")
        )

        val entity = com.example.data.CampaignEntity.fromDomain(saveWithDuplicates)
        assertEquals(listOf("WATER", "AIR", "EARTH", "FIRE", "VOID"), entity.unlockedSigils)
        assertEquals(listOf("B2", "B1", "B3"), entity.defeatedBosses)
        assertEquals(listOf("NORTH_1", "TOWN_HAVEN", "EAST_1"), entity.discoveredZones)
        assertEquals(listOf("LORE_B", "LORE_A", "LORE_C"), entity.discoveredLore)

        assertTrue(repository.saveProgress(saveWithDuplicates).isSuccess)
        val roundTripped = repository.observePrimarySave().first()
        assertEquals(listOf("WATER", "AIR", "EARTH", "FIRE", "VOID"), roundTripped?.unlockedSigils)
        assertEquals(listOf("B2", "B1", "B3"), roundTripped?.defeatedBosses)
        assertEquals(listOf("NORTH_1", "TOWN_HAVEN", "EAST_1"), roundTripped?.discoveredZones)
        assertEquals(listOf("LORE_B", "LORE_A", "LORE_C"), roundTripped?.discoveredLore)
    }

    @Test
    fun existingPreChangePipeDelimitedSaveRow_loadsAccurately() = runBlocking {
        val db = database.openHelper.writableDatabase
        db.execSQL(
            """
            INSERT OR REPLACE INTO campaigns (
                id, heroName, currentZoneId, aetherShards,
                vitalRank, hasteRank, powerRank,
                unlockedSigils, defeatedBosses, discoveredZones, discoveredLore,
                campaignCompleted, defeatsCount, updatedAtMs
            ) VALUES (
                'primary', 'Archivist', 'NORTH_CASTLE', 420,
                3, 2, 1,
                'AIR|WATER', 'MINI_NORTH_AIR|NORTH_GUARDIAN',
                'TOWN_HAVEN|NORTH_PLAINS|NORTH_CASTLE', 'LORE_NORTH_1|LORE_CASTLE_STILLNESS',
                0, 1, 1700000000000
            )
            """.trimIndent()
        )

        val loaded = repository.ensurePrimarySave("Wanderer").getOrThrow()
        assertEquals("Archivist", loaded.heroName)
        assertEquals("NORTH_CASTLE", loaded.currentZoneId)
        assertEquals(420L, loaded.aetherShards)
        assertEquals(3L, loaded.vitalRank)
        assertEquals(2L, loaded.hasteRank)
        assertEquals(1L, loaded.powerRank)
        assertEquals(listOf("AIR", "WATER"), loaded.unlockedSigils)
        assertEquals(listOf("MINI_NORTH_AIR", "NORTH_GUARDIAN"), loaded.defeatedBosses)
        assertEquals(listOf("TOWN_HAVEN", "NORTH_PLAINS", "NORTH_CASTLE"), loaded.discoveredZones)
        assertEquals(listOf("LORE_NORTH_1", "LORE_CASTLE_STILLNESS"), loaded.discoveredLore)
        assertFalse(loaded.campaignCompleted)
        assertEquals(1L, loaded.defeatsCount)
    }
}
