package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureDao
import com.example.data.AdventureEntity
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureTransactionRunner
import com.example.data.AdventureWriteResult
import com.example.data.HudTextScale
import com.example.data.RoomAdventureRepository
import com.example.data.SavedCharmRecord
import com.example.data.SavedElementProgress
import com.example.data.SavedLevelUpSnapshot
import com.example.data.SavedTrainingCounters
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.data.VeiledCompassDatabase
import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentSlot
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.TrainingStat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA51AdventurePersistenceTest {

    private lateinit var appContext: Application
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
            File("${file.path}-journal").delete()
        }
        tempDbFiles.clear()
    }

    private fun newTempDbFile(label: String): File {
        val dir = appContext.cacheDir
        val file = File(dir, "vc_a51_${label}_${UUID.randomUUID()}.db")
        tempDbFiles += file
        return file
    }

    private fun openDiskV2Database(file: File): VeiledCompassDatabase =
        Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, file.absolutePath)
            .addMigrations(VeiledCompassDatabase.MIGRATION_1_2, VeiledCompassDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

    private fun createPopulatedV2Database(
        file: File,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        instanceId: String = "v2_instance_1"
    ) {
        val permanentJson = AdventureJsonCodec.encodePermanent(permanentState, instanceId)
        val resumeJson = AdventureJsonCodec.encodeResume(resumeState)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(appContext)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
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
                        db.execSQL(
                            """
                            INSERT INTO `campaigns` (
                                `id`, `heroName`, `currentZoneId`, `aetherShards`,
                                `vitalRank`, `hasteRank`, `powerRank`,
                                `unlockedSigils`, `defeatedBosses`, `discoveredZones`, `discoveredLore`,
                                `campaignCompleted`, `defeatsCount`, `updatedAtMs`
                            ) VALUES (
                                'primary', 'OldHero', 'SOUTH_2', 999,
                                3, 2, 1,
                                'AIR|WATER', 'MINI_NORTH_AIR',
                                'TOWN_HAVEN|SOUTH_2', 'LORE_1',
                                0, 1, 1700000001234
                            )
                            """.trimIndent()
                        )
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
                        db.execSQL(
                            """
                            INSERT INTO `adventures` (
                                `adventureId`, `saveRevision`, `payloadFormatVersion`,
                                `permanentStateJson`, `resumeStateJson`, `updatedAtMs`
                            ) VALUES (?, ?, ?, ?, ?, ?)
                            """.trimIndent(),
                            arrayOf<Any>(
                                AdventureRepository.PRIMARY_ADVENTURE_ID,
                                7L,
                                AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                                permanentJson,
                                resumeJson,
                                1700005555000L
                            )
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.query("PRAGMA user_version").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }
        helper.close()
    }

    private fun createPopulatedV1Database(file: File) {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(appContext)
                .name(file.absolutePath)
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
                        db.execSQL(
                            """
                            INSERT INTO `campaigns` (
                                `id`, `heroName`, `currentZoneId`, `aetherShards`,
                                `vitalRank`, `hasteRank`, `powerRank`,
                                `unlockedSigils`, `defeatedBosses`, `discoveredZones`, `discoveredLore`,
                                `campaignCompleted`, `defeatsCount`, `updatedAtMs`
                            ) VALUES (
                                'primary', 'Archivist', 'SOUTH_2', 420,
                                3, 2, 1,
                                'AIR|WATER', 'MINI_NORTH_AIR|NORTH_GUARDIAN',
                                'TOWN_HAVEN|NORTH_1|SOUTH_2', 'LORE_NORTH_1|LORE_SOUTH_1',
                                0, 2, 1700000001234
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.query("PRAGMA user_version").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        helper.close()
    }

    private fun richPermanentState(): AdventurePermanentState {
        val training = CharacterTraining.empty()
            .grant(TrainingStat.MAX_HP, 5L).updatedTraining
            .grant(TrainingStat.DEFENSE, 7L).updatedTraining
            .grant(TrainingStat.CLOSE_ATTACK, 3L).updatedTraining
            .grant(TrainingStat.FAR_ATTACK, 9L).updatedTraining
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = 7,
            trainingRanks = training.toCharacterTrainingRanks(),
            charmBonuses = CharacterCharmBonuses(
                maxHpBonus = 1L,
                defenseBonus = 2L,
                closeAttackBonus = 1L,
                farAttackBonus = 1L
            )
        )
        val loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .swapSlots(CombatSlot.CENTER, CombatSlot.LEFT)

        return AdventurePermanentState(
            heroName = "Lyra",
            activePlaytimeMs = 5_432_109L,
            characterXpUnits = ExperienceCurve.thresholdUnits(7) + 123_456L,
            actualHp = 19L, // intentionally damaged — must never auto-heal on load
            levelUpSnapshot = SavedLevelUpSnapshot.fromDomain(CharacterLevelUpSnapshot.fromStats(stats)),
            training = SavedTrainingCounters.fromDomain(training),
            elements = listOf(
                SavedElementProgress(
                    element = ElementType.NEUTRAL,
                    acquired = true,
                    xpUnits = ExperienceCurve.thresholdUnits(2) + 777L,
                    unlockedAbilityIds = setOf("NEUTRAL_STRIKE", "NEUTRAL_SLINGSHOT", "NEUTRAL_COMPOSURE")
                ),
                SavedElementProgress(
                    element = ElementType.EARTH,
                    acquired = true,
                    xpUnits = ExperienceCurve.thresholdUnits(3) + 4_321L,
                    unlockedAbilityIds = setOf("EARTH_STONEBREAKER", "EARTH_BOULDER_TOSS")
                ),
                SavedElementProgress(
                    element = ElementType.WATER,
                    acquired = true,
                    xpUnits = ExperienceCurve.thresholdUnits(1),
                    unlockedAbilityIds = setOf("WATER_JAB")
                ),
                SavedElementProgress(
                    element = ElementType.FIRE,
                    acquired = false,
                    xpUnits = 0L,
                    unlockedAbilityIds = emptySet()
                )
            ),
            combatLoadout = loadout,
            equipmentLoadout = EquipmentLoadout(
                ownedIds = setOf("IRON_MACE", "QUARRY_BOOTS", "OLD_SHIELD"),
                equippedBySlot = mapOf(
                    EquipmentSlot.WEAPON to "IRON_MACE",
                    EquipmentSlot.BOOTS to "QUARRY_BOOTS"
                )
            ),
            collectedCharms = listOf(
                SavedCharmRecord(charmId = "CHARM_EARTH_HEART", enhancementId = "ENH_TEMPERED_1"),
                SavedCharmRecord(charmId = "CHARM_WIND_THREAD", enhancementId = null)
            ),
            permanentVictoryIds = setOf("BOSS_QUARRY_PEON", "ENC_PIPED|ID_OK"),
            progressionIds = setOf("FLAG_OPENING_COMPLETE", "AREA_QUARRY_GATE")
        )
    }

    private fun sampleResumeState(): AdventureResumeState = AdventureResumeState(
        dungeonId = "DUNG_SHATTERED_QUARRY",
        sectionId = "SEC_UPPER_LEDGES",
        roomId = "ROOM_QUARRY_03",
        entranceId = "ENT_WEST_ARCH",
        visitId = "VISIT_00042",
        defeatedEnemyPlacementIds = setOf("SPAWN_WOLF_A", "SPAWN_SLIME_B"),
        checkpointId = "CHK_QUARRY_HEARTH"
    )

    @Test
    fun migration1To2To3_onDisk_dropsLegacyCampaignsAndPreservesSettings() = runBlocking {
        // Seed settings before migration
        val settingsStore = UserSettingsStore(appContext)
        val expectedSettings = UserSettings(
            sfxVolume = 0.35f,
            textScale = HudTextScale.LARGE,
            kitingAutoAim = false,
            vibrationEnabled = false,
            supporterPassOwned = true,
            tipsCount = 4
        )
        settingsStore.save(expectedSettings)

        val dbFile = newTempDbFile("mig_1_2_3")
        createPopulatedV1Database(dbFile)

        val v3Db = openDiskV2Database(dbFile)
        try {
            val sqlDb = v3Db.openHelper.writableDatabase
            sqlDb.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(3, cursor.getInt(0))
            }

            // Legacy campaigns table dropped by MIGRATION_2_3
            sqlDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='campaigns'").use { cursor ->
                assertFalse("Legacy campaigns table must be dropped in v3", cursor.moveToFirst())
            }

            // Adventures table exists and stays empty (no automatic conversion)
            val advRepo = RoomAdventureRepository(v3Db)
            assertEquals(AdventureLoadState.Empty, advRepo.loadAdventure())

            // Settings prefs untouched
            assertEquals(expectedSettings, settingsStore.load())
        } finally {
            v3Db.close()
        }
    }

    @Test
    fun migration2To3_onDisk_dropsCampaignsAndPreservesExistingAdventuresRowIntact() = runBlocking {
        val dbFile = newTempDbFile("mig_2_3")
        val permanent = richPermanentState()
        val resume = sampleResumeState()
        createPopulatedV2Database(dbFile, permanent, resume)

        val v3Db = openDiskV2Database(dbFile)
        try {
            val sqlDb = v3Db.openHelper.writableDatabase
            sqlDb.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(3, cursor.getInt(0))
            }
            sqlDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='campaigns'").use { cursor ->
                assertFalse("Legacy campaigns table must be dropped by MIGRATION_2_3", cursor.moveToFirst())
            }

            val loaded = RoomAdventureRepository(v3Db).loadAdventure()
            assertTrue("Expected populated adventure to survive MIGRATION_2_3", loaded is AdventureLoadState.Loaded)
            val record = (loaded as AdventureLoadState.Loaded).record
            assertEquals(7L, record.saveRevision)
            assertEquals(1700005555000L, record.updatedAtMs)
            assertEquals(permanent, record.permanentState)
            assertEquals(resume, record.resumeState)
        } finally {
            v3Db.close()
        }
    }

    @Test
    fun freshV3Database_createsOnlyAdventuresTableWithExpectedColumns() {
        val dbFile = newTempDbFile("fresh_v3")
        val db = openDiskV2Database(dbFile)
        try {
            val sqlDb = db.openHelper.writableDatabase
            sqlDb.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(3, cursor.getInt(0))
            }

            val tables = mutableSetOf<String>()
            sqlDb.query(
                "SELECT name FROM sqlite_master WHERE type = 'table' " +
                    "AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'"
            ).use { cursor ->
                while (cursor.moveToNext()) tables += cursor.getString(0)
            }
            assertEquals(setOf("adventures"), tables)

            val cols = mutableListOf<Triple<String, String, Int>>()
            sqlDb.query("PRAGMA table_info('adventures')").use { cursor ->
                while (cursor.moveToNext()) {
                    cols += Triple(
                        cursor.getString(cursor.getColumnIndexOrThrow("name")),
                        cursor.getString(cursor.getColumnIndexOrThrow("type")),
                        cursor.getInt(cursor.getColumnIndexOrThrow("notnull"))
                    )
                }
            }
            assertEquals(
                listOf(
                    Triple("adventureId", "TEXT", 1),
                    Triple("saveRevision", "INTEGER", 1),
                    Triple("payloadFormatVersion", "INTEGER", 1),
                    Triple("permanentStateJson", "TEXT", 1),
                    Triple("resumeStateJson", "TEXT", 1),
                    Triple("updatedAtMs", "INTEGER", 1)
                ),
                cols
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun saveCloseAndReopen_onDisk_roundTripsExactProgressionAndResumeState() = runBlocking {
        val dbFile = newTempDbFile("roundtrip")
        val permanent = richPermanentState()
        val resume = sampleResumeState()

        val db1 = openDiskV2Database(dbFile)
        val repo1 = RoomAdventureRepository(db1, clockMs = { 1700001000000L })
        val created = repo1.createInitialAdventure(permanent, resume)
        assertTrue(created is AdventureWriteResult.Committed)
        val firstRecord = (created as AdventureWriteResult.Committed).record
        assertEquals(1L, firstRecord.saveRevision)
        assertEquals(AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION, firstRecord.payloadFormatVersion)

        // Inspect serialized JSON sizes and ensure derived fields are excluded
        val rawEntity = db1.adventureDao().getAdventure(AdventureRepository.PRIMARY_ADVENTURE_ID)!!
        assertFalse(rawEntity.permanentStateJson.contains("growthPercent"))
        assertFalse(rawEntity.permanentStateJson.contains("maxHpWhole"))
        val permBytes = rawEntity.permanentStateJson.toByteArray(Charsets.UTF_8).size
        val resumeBytes = rawEntity.resumeStateJson.toByteArray(Charsets.UTF_8).size
        println(
            "ADVENTURE_JSON_SIZE_SUMMARY permanentBytes=$permBytes resumeBytes=$resumeBytes totalBytes=${permBytes + resumeBytes}"
        )
        db1.close()

        // Reopen fresh Room instance on same disk file
        val db2 = openDiskV2Database(dbFile)
        try {
            val repo2 = RoomAdventureRepository(db2)
            val loaded = repo2.loadAdventure()
            assertTrue(loaded is AdventureLoadState.Loaded)
            val record = (loaded as AdventureLoadState.Loaded).record

            assertEquals(1L, record.saveRevision)
            assertEquals(firstRecord.instanceId, record.instanceId)
            assertEquals(1700001000000L, record.updatedAtMs)
            assertEquals(permanent, record.permanentState)
            assertEquals(resume, record.resumeState)
            // Exact XP units, partial training points, damaged actualHp, and pipe-containing ID preserved
            assertEquals(ExperienceCurve.thresholdUnits(7) + 123_456L, record.permanentState.characterXpUnits)
            assertEquals(19L, record.permanentState.actualHp)
            assertEquals(7L, record.permanentState.training.defensePoints)
            assertEquals(3L, record.permanentState.training.toDomain().partialPointsOf(TrainingStat.DEFENSE))
            assertTrue("ENC_PIPED|ID_OK" in record.permanentState.permanentVictoryIds)
            assertEquals(permanent.combatLoadout, record.permanentState.combatLoadout)
            assertEquals(permanent.equipmentLoadout, record.permanentState.equipmentLoadout)
        } finally {
            db2.close()
        }
    }

    @Test
    fun staleWriteAndResetReplacementRace_areRejectedWithoutResurrection() = runBlocking {
        val dbFile = newTempDbFile("races")
        val db = openDiskV2Database(dbFile)
        try {
            val repo = RoomAdventureRepository(db)
            val initial = (repo.createInitialAdventure(
                AdventurePermanentState.fresh("Hero"),
                sampleResumeState()
            ) as AdventureWriteResult.Committed).record

            // Advance from rev 1 -> rev 2
            val rev2 = (repo.saveAdventure(
                expectedRevision = initial.saveRevision,
                expectedInstanceId = initial.instanceId,
                permanentState = initial.permanentState.copy(actualHp = 11L),
                resumeState = sampleResumeState().copy(visitId = "VISIT_2")
            ) as AdventureWriteResult.Committed).record
            assertEquals(2L, rev2.saveRevision)

            // Delayed stale write from rev 1 must be rejected
            val staleResult = repo.saveAdventure(
                expectedRevision = initial.saveRevision,
                expectedInstanceId = initial.instanceId,
                permanentState = initial.permanentState.copy(actualHp = 1L),
                resumeState = sampleResumeState().copy(visitId = "VISIT_STALE")
            )
            assertTrue(staleResult is AdventureWriteResult.RejectedStaleRevision)

            // Reset/replace bumps monotonic revision (2 -> 3) and rotates instanceId
            val freshReplace = AdventurePermanentState.fresh("NewHero")
            val replaced = (repo.replaceAdventure(
                expectedRevision = rev2.saveRevision,
                permanentState = freshReplace,
                resumeState = AdventureResumeState(roomId = "ROOM_START", visitId = "VISIT_RESET_1")
            ) as AdventureWriteResult.Committed).record
            assertEquals(3L, replaced.saveRevision)
            assertNotEquals(rev2.instanceId, replaced.instanceId)

            // Delayed write from pre-reset adventure fails both on old revision and on old instanceId
            val oldRevWrite = repo.saveAdventure(
                expectedRevision = rev2.saveRevision,
                expectedInstanceId = rev2.instanceId,
                permanentState = rev2.permanentState,
                resumeState = rev2.resumeState
            )
            assertTrue(oldRevWrite is AdventureWriteResult.RejectedStaleRevision)

            val wrongInstanceWrite = repo.saveAdventure(
                expectedRevision = replaced.saveRevision,
                expectedInstanceId = rev2.instanceId,
                permanentState = rev2.permanentState,
                resumeState = rev2.resumeState
            )
            assertTrue(wrongInstanceWrite is AdventureWriteResult.RejectedInstanceMismatch)

            // Final stored row remains the replaced adventure
            val loaded = (repo.loadAdventure() as AdventureLoadState.Loaded).record
            assertEquals("NewHero", loaded.permanentState.heroName)
            assertEquals("ROOM_START", loaded.resumeState.roomId)
            assertEquals(3L, loaded.saveRevision)
        } finally {
            db.close()
        }
    }

    @Test
    fun failedReplacementAndTransientFailure_preservePreviousSaveAndAllowSingleControlledRetry() = runBlocking {
        val dbFile = newTempDbFile("fail_preserve")
        val db = openDiskV2Database(dbFile)
        try {
            val shouldFail = AtomicBoolean(false)
            val txCount = AtomicInteger(0)
            val runner = AdventureTransactionRunner { block ->
                txCount.incrementAndGet()
                if (shouldFail.get()) {
                    throw IllegalStateException("Simulated disk full")
                }
                block()
            }
            val repo = RoomAdventureRepository(
                dao = db.adventureDao(),
                transactionRunner = runner,
                ioDispatcher = Dispatchers.Unconfined
            )

            val saved = (repo.createInitialAdventure(
                AdventurePermanentState.fresh("Keeper"),
                sampleResumeState()
            ) as AdventureWriteResult.Committed).record

            // Validation failure before DB touch preserves prior save and does not open transaction
            val beforeInvalidTx = txCount.get()
            val invalidReplace = repo.replaceAdventure(
                expectedRevision = saved.saveRevision,
                permanentState = saved.permanentState.copy(actualHp = -5L),
                resumeState = sampleResumeState()
            )
            assertTrue(invalidReplace is AdventureWriteResult.RejectedInvalidData)
            assertEquals(beforeInvalidTx, txCount.get())
            assertNull(repo.pendingWrite.value)

            // Transient DB failure preserves previous valid record and retains pending write
            shouldFail.set(true)
            val failed = repo.replaceAdventure(
                expectedRevision = saved.saveRevision,
                permanentState = AdventurePermanentState.fresh("Replacement"),
                resumeState = AdventureResumeState(roomId = "ROOM_NEW", visitId = "VISIT_NEW")
            )
            assertTrue(failed is AdventureWriteResult.FailedRetained)
            assertNotNull(repo.pendingWrite.value)
            val stillOriginal = (repo.loadAdventure() as AdventureLoadState.Loaded).record
            assertEquals("Keeper", stillOriginal.permanentState.heroName)
            assertEquals(1L, stillOriginal.saveRevision)

            // No continuous background retry happened; one explicit retry succeeds once failure clears
            val txAfterFailure = txCount.get()
            shouldFail.set(false)
            val retried = repo.retryPendingWrite()
            assertTrue(retried is AdventureWriteResult.Committed)
            assertEquals(txAfterFailure + 1, txCount.get())
            assertNull(repo.pendingWrite.value)
            val afterRetry = (repo.loadAdventure() as AdventureLoadState.Loaded).record
            assertEquals("Replacement", afterRetry.permanentState.heroName)
            assertEquals(2L, afterRetry.saveRevision)
        } finally {
            db.close()
        }
    }

    @Test
    fun unsupportedVersionAndCorruptPayload_areRejectedWithoutOverwriting() = runBlocking {
        val dbFile = newTempDbFile("unsupported")
        val db = openDiskV2Database(dbFile)
        try {
            val futureJson = """{"formatVersion":99,"futureField":"keep_me"}"""
            db.adventureDao().insertAdventure(
                AdventureEntity(
                    adventureId = AdventureRepository.PRIMARY_ADVENTURE_ID,
                    saveRevision = 7L,
                    payloadFormatVersion = 99,
                    permanentStateJson = futureJson,
                    resumeStateJson = futureJson,
                    updatedAtMs = 1700002000000L
                )
            )
            val repo = RoomAdventureRepository(db)
            val state = repo.loadAdventure()
            assertTrue(state is AdventureLoadState.UnsupportedVersion)
            assertEquals(99, (state as AdventureLoadState.UnsupportedVersion).payloadFormatVersion)

            // Create/replace must NOT overwrite unsupported version row
            val createAttempt = repo.createInitialAdventure(
                AdventurePermanentState.fresh("Overwrite"),
                sampleResumeState()
            )
            assertTrue(createAttempt is AdventureWriteResult.RejectedUnsupportedVersion)

            val replaceAttempt = repo.replaceAdventure(
                expectedRevision = 7L,
                permanentState = AdventurePermanentState.fresh("Overwrite"),
                resumeState = sampleResumeState()
            )
            assertTrue(replaceAttempt is AdventureWriteResult.RejectedUnsupportedVersion)
            assertEquals(futureJson, db.adventureDao().getAdventure(AdventureRepository.PRIMARY_ADVENTURE_ID)?.permanentStateJson)

            // Corrupt payload at current version is preserved as Corrupt without overwrite
            val corruptId = "corrupt_adventure"
            val corruptJson = "{not valid json"
            db.adventureDao().insertAdventure(
                AdventureEntity(
                    adventureId = corruptId,
                    saveRevision = 4L,
                    payloadFormatVersion = 1,
                    permanentStateJson = corruptJson,
                    resumeStateJson = corruptJson,
                    updatedAtMs = 1700003000000L
                )
            )
            val corruptState = repo.loadAdventure(corruptId)
            assertTrue(corruptState is AdventureLoadState.Corrupt)
            val saveOnCorrupt = repo.saveAdventure(
                expectedRevision = 4L,
                expectedInstanceId = "any_instance",
                permanentState = AdventurePermanentState.fresh("Fix"),
                resumeState = sampleResumeState(),
                adventureId = corruptId
            )
            assertTrue(saveOnCorrupt is AdventureWriteResult.RejectedInvalidData)
            assertEquals(corruptJson, db.adventureDao().getAdventure(corruptId)?.permanentStateJson)
        } finally {
            db.close()
        }
    }

    @Test
    fun debugIdentifiers_areRejectedAtRepositoryBoundary() = runBlocking {
        val dbFile = newTempDbFile("debug_iso")
        val db = openDiskV2Database(dbFile)
        try {
            val repo = RoomAdventureRepository(db)
            val validPerm = AdventurePermanentState.fresh("Lyra")
            val validResume = sampleResumeState()

            val debugCases = listOf(
                Triple(validPerm, validResume, DebugTrainingRoom.ZONE_ID),
                Triple(
                    validPerm.copy(
                        equipmentLoadout = EquipmentLoadout(
                            ownedIds = setOf(DebugEquipmentCatalog.EARTH_MACE_ID),
                            equippedBySlot = mapOf(EquipmentSlot.WEAPON to DebugEquipmentCatalog.EARTH_MACE_ID)
                        )
                    ),
                    validResume,
                    AdventureRepository.PRIMARY_ADVENTURE_ID
                ),
                Triple(
                    validPerm,
                    validResume.copy(roomId = DebugTrainingRoom.ZONE_ID),
                    AdventureRepository.PRIMARY_ADVENTURE_ID
                ),
                Triple(
                    validPerm,
                    validResume.copy(defeatedEnemyPlacementIds = setOf(DebugTrainingRoom.TRAINING_TARGET_ID)),
                    AdventureRepository.PRIMARY_ADVENTURE_ID
                ),
                Triple(
                    validPerm.copy(permanentVictoryIds = setOf("DEBUG_EARTH_TRAINER")),
                    validResume,
                    AdventureRepository.PRIMARY_ADVENTURE_ID
                ),
                Triple(
                    validPerm.copy(progressionIds = setOf("SYNTHETIC_GATE_FLAG")),
                    validResume,
                    AdventureRepository.PRIMARY_ADVENTURE_ID
                )
            )
            debugCases.forEach { (perm, res, id) ->
                val result = repo.createInitialAdventure(perm, res, adventureId = id)
                assertTrue("Expected rejection for id=$id", result is AdventureWriteResult.RejectedInvalidData)
            }
            assertEquals(AdventureLoadState.Empty, repo.loadAdventure())
        } finally {
            db.close()
        }
    }

}
