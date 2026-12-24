package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "campaigns")
data class CampaignEntity(
    @PrimaryKey val id: String = CampaignRepository.PRIMARY_CAMPAIGN_ID,
    val heroName: String = "Wanderer",
    val currentZoneId: String = "TOWN_HAVEN",
    val aetherShards: Long = 0L,
    val vitalRank: Long = 0L,
    val hasteRank: Long = 0L,
    val powerRank: Long = 0L,
    val unlockedSigils: List<String> = emptyList(),
    val defeatedBosses: List<String> = emptyList(),
    val discoveredZones: List<String> = listOf("TOWN_HAVEN"),
    val discoveredLore: List<String> = emptyList(),
    val campaignCompleted: Boolean = false,
    val defeatsCount: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toDomain(): CampaignSave = CampaignSave(
        id = id,
        heroName = heroName,
        currentZoneId = currentZoneId,
        aetherShards = aetherShards,
        vitalRank = vitalRank,
        hasteRank = hasteRank,
        powerRank = powerRank,
        unlockedSigils = unlockedSigils,
        defeatedBosses = defeatedBosses,
        discoveredZones = discoveredZones,
        discoveredLore = discoveredLore,
        campaignCompleted = campaignCompleted,
        defeatsCount = defeatsCount
    )

    companion object {
        fun fromDomain(save: CampaignSave): CampaignEntity = CampaignEntity(
            id = save.id.ifBlank { CampaignRepository.PRIMARY_CAMPAIGN_ID },
            heroName = save.heroName.trim().ifEmpty { "Wanderer" }.take(30),
            currentZoneId = save.currentZoneId,
            aetherShards = save.aetherShards.coerceIn(0L, 1_000_000L),
            vitalRank = save.vitalRank.coerceIn(0L, 10L),
            hasteRank = save.hasteRank.coerceIn(0L, 10L),
            powerRank = save.powerRank.coerceIn(0L, 10L),
            unlockedSigils = save.unlockedSigils.distinct().take(4),
            defeatedBosses = save.defeatedBosses.distinct().take(16),
            discoveredZones = save.discoveredZones.distinct().take(20),
            discoveredLore = save.discoveredLore.distinct().take(24),
            campaignCompleted = save.campaignCompleted,
            defeatsCount = save.defeatsCount.coerceIn(0L, 10_000L),
            updatedAtMs = System.currentTimeMillis()
        )
    }
}

class CampaignTypeConverters {
    @TypeConverter
    fun fromStringList(list: List<String>): String =
        list.filter { it.isNotBlank() }.joinToString(separator = "|")

    @TypeConverter
    fun toStringList(raw: String): List<String> =
        if (raw.isBlank()) emptyList() else raw.split("|").filter { it.isNotBlank() }
}

@Dao
interface CampaignDao {
    @Query("SELECT * FROM campaigns WHERE id = :id LIMIT 1")
    fun observeCampaign(id: String): Flow<CampaignEntity?>

    @Query("SELECT * FROM campaigns WHERE id = :id LIMIT 1")
    suspend fun getCampaign(id: String): CampaignEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCampaign(entity: CampaignEntity)
}

@Database(
    entities = [CampaignEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(CampaignTypeConverters::class)
abstract class VeiledCompassDatabase : RoomDatabase() {
    abstract fun campaignDao(): CampaignDao

    companion object {
        @Volatile
        private var instance: VeiledCompassDatabase? = null

        fun getInstance(context: Context): VeiledCompassDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VeiledCompassDatabase::class.java,
                    "veiled_compass.db"
                ).build().also { instance = it }
            }
        }
    }
}
