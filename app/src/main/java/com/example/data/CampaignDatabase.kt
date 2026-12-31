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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "adventures")
data class AdventureEntity(
    @PrimaryKey val adventureId: String = AdventureRepository.PRIMARY_ADVENTURE_ID,
    val saveRevision: Long,
    val payloadFormatVersion: Int,
    val permanentStateJson: String,
    val resumeStateJson: String,
    val updatedAtMs: Long
)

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
    entities = [AdventureEntity::class],
    version = 3,
    exportSchema = true
)
abstract class VeiledCompassDatabase : RoomDatabase() {
    abstract fun adventureDao(): AdventureDao

    companion object {
        const val DATABASE_NAME: String = "veiled_compass.db"

        /**
         * Non-destructive v1 -> v2 migration adding the independent `adventures` table.
         * Preserves existing installs upgrading through v1 -> v2 -> v3.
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

        /**
         * Explicit v2 -> v3 migration retiring the obsolete legacy `campaigns` table.
         * All existing `adventures` rows remain completely untouched.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `campaigns`")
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
