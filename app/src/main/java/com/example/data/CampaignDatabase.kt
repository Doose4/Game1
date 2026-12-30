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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
            unlockedSigils = save.unlockedSigils.distinct(),
            defeatedBosses = save.defeatedBosses.distinct(),
            discoveredZones = save.discoveredZones.distinct(),
            discoveredLore = save.discoveredLore.distinct(),
            campaignCompleted = save.campaignCompleted,
            defeatsCount = save.defeatsCount.coerceIn(0L, 10_000L),
            updatedAtMs = System.currentTimeMillis()
        )
    }
}

@Entity(tableName = "adventures")
data class AdventureEntity(
    @PrimaryKey val adventureId: String = AdventureRepository.PRIMARY_ADVENTURE_ID,
    val saveRevision: Long,
    val payloadFormatVersion: Int,
    val permanentStateJson: String,
    val resumeStateJson: String,
    val updatedAtMs: Long
)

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

@Dao
interface AdventureDao {
    @Query("SELECT * FROM adventures WHERE adventureId = :adventureId LIMIT 1")
    fun observeAdventure(adventureId: String): Flow<AdventureEntity?>

    @Query("SELECT * FROM adventures WHERE adventureId = :adventureId LIMIT 1")
    suspend fun getAdventure(adventureId: String): AdventureEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAdventure(entity: AdventureEntity): Long

    @Query(
        """
        UPDATE adventures
        SET saveRevision = :newRevision,
            payloadFormatVersion = :payloadFormatVersion,
            permanentStateJson = :permanentStateJson,
            resumeStateJson = :resumeStateJson,
            updatedAtMs = :updatedAtMs
        WHERE adventureId = :adventureId AND saveRevision = :expectedRevision
        """
    )
    suspend fun compareAndSwapAdventure(
        adventureId: String,
        expectedRevision: Long,
        newRevision: Long,
        payloadFormatVersion: Int,
        permanentStateJson: String,
        resumeStateJson: String,
        updatedAtMs: Long
    ): Int
}

@Database(
    entities = [CampaignEntity::class, AdventureEntity::class],
    version = 2,
    exportSchema = true
)
@TypeConverters(CampaignTypeConverters::class)
abstract class VeiledCompassDatabase : RoomDatabase() {
    abstract fun campaignDao(): CampaignDao
    abstract fun adventureDao(): AdventureDao

    companion object {
        const val DATABASE_NAME: String = "veiled_compass.db"

        /**
         * Non-destructive v1 -> v2 migration adding the independent `adventures` table.
         * Leaves the legacy `campaigns` table, its records, and SharedPreferences untouched.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `adventures` (
                        `adventureId` TEXT NOT NULL,
                        `saveRevision` INTEGER NOT NULL,
                        `payloadFormatVersion` INTEGER NOT NULL,
                        `permanentStateJson` TEXT NOT NULL,
                        `resumeStateJson` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`adventureId`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: VeiledCompassDatabase? = null

        fun getInstance(context: Context): VeiledCompassDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VeiledCompassDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
