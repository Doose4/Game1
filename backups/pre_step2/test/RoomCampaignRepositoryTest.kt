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
}
