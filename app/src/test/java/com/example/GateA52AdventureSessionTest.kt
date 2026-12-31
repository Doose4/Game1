package com.example

import android.app.Application
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureTransactionRunner
import com.example.data.AdventureWriteResult
import com.example.data.RoomAdventureRepository
import com.example.data.SavedCharmRecord
import com.example.data.VeiledCompassDatabase
import com.example.game.EnemyEntity
import com.example.game.Vec2
import com.example.game.adventure.AdventureOverwriteSummary
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSaveEligibility
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.AdventureSessionEventResult
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.adventure.ReturnHomeEligibility
import com.example.game.adventure.SaveIndicatorState
import com.example.game.progression.ExperienceCurve
import com.example.ui.AdventureTitleActions
import com.example.ui.ExplicitResumeOverlay
import com.example.ui.OverwriteConfirmationDialog
import com.example.ui.SaveFailureRecoveryBanner
import com.example.ui.SaveIndicatorBadge
import com.example.ui.UnsavedQuitWarningDialog
import com.example.data.AdventureDao
import com.example.data.AdventureEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA52AdventureSessionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var appContext: Application
    private lateinit var sessionScope: CoroutineScope
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        sessionScope.cancel()
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
            File("${file.path}-journal").delete()
        }
        tempDbFiles.clear()
    }

    private fun newDiskDb(): Pair<File, VeiledCompassDatabase> {
        val file = File(appContext.cacheDir, "vc_a52_${UUID.randomUUID()}.db")
        tempDbFiles += file
        val db = Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, file.absolutePath)
            .addMigrations(VeiledCompassDatabase.MIGRATION_1_2, VeiledCompassDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        return file to db
    }

    private fun reopenDiskDb(file: File): VeiledCompassDatabase =
        Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, file.absolutePath)
            .addMigrations(VeiledCompassDatabase.MIGRATION_1_2, VeiledCompassDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

    private fun hostileEnemy(hp: Int = 10): EnemyEntity = EnemyEntity(
        id = 1,
        enemyId = "test_hostile",
        position = Vec2.Zero,
        homePosition = Vec2.Zero,
        hp = hp,
        maxHp = 10
    )

    @Test
    fun roomEntryAutosave_manualEligibility_andCheckpointPreservation() = runBlocking {
        val (_, db) = newDiskDb()
        try {
            val repo = RoomAdventureRepository(db, ioDispatcher = Dispatchers.Unconfined)
            val controller = AdventureSessionController(
                repository = repo,
                scope = sessionScope,
                roomLabelResolver = { id -> if (id == "ROOM_QUARRY_WEST") "West Quarry" else id }
            )
            controller.loadOrRefresh()
            assertFalse(controller.uiState.value.hasExistingAdventure)

            // Ordinary initial launch never requires explicit Resume
            assertFalse(controller.uiState.value.isExplicitResumeRequired)

            // Create fresh adventure directly (no overwrite confirmation needed when empty)
            val created = controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
            assertTrue(created is AdventureSessionEventResult.Saved)

            // Room entry autosaves resolved destination room, entrance, visit, and checkpoint
            val entered = controller.enterRoom(
                dungeonId = "DUNG_SHATTERED_QUARRY",
                sectionId = "SEC_WEST",
                roomId = "ROOM_QUARRY_WEST",
                entranceId = "ENT_EAST_ARCH",
                visitId = "VISIT_02",
                checkpointId = "CHK_QUARRY_ENTRY"
            )
            assertTrue(entered is AdventureSessionEventResult.Saved)
            val savedRoom = controller.uiState.value.currentRecord!!.resumeState
            assertEquals("DUNG_SHATTERED_QUARRY", savedRoom.dungeonId)
            assertEquals("ROOM_QUARRY_WEST", savedRoom.roomId)
            assertEquals("ENT_EAST_ARCH", savedRoom.entranceId)
            assertEquals("VISIT_02", savedRoom.visitId)
            assertEquals("CHK_QUARRY_ENTRY", savedRoom.checkpointId)

            // Manual save eligibility rejects every unsafe combat state
            val unsafeCases = listOf(
                AdventureSafetyContext(enemies = listOf(hostileEnemy(hp = 5))),
                AdventureSafetyContext(isEncounterWaveLocked = true),
                AdventureSafetyContext(isAttackCommitted = true),
                AdventureSafetyContext(isDisplacementUnresolved = true),
                AdventureSafetyContext(isEncounterLocked = true),
                AdventureSafetyContext(isDefeated = true),
                AdventureSafetyContext(isDefeatPending = true)
            )
            unsafeCases.forEach { ctx ->
                assertFalse(AdventureSaveEligibility.evaluateManualSave(ctx).allowed)
                controller.updateSafetyContext(ctx)
                val res = controller.saveManually()
                assertTrue(res is AdventureSessionEventResult.RejectedEligibility)
            }

            // Safe manual save succeeds and NEVER changes retry checkpoint
            controller.updateSafetyContext(AdventureSafetyContext(enemies = listOf(hostileEnemy(hp = 0))))
            controller.mutateWorkingPermanentState { it.copy(actualHp = 13L) }
            val manualSave = controller.saveManually()
            assertTrue(manualSave is AdventureSessionEventResult.Saved)
            val afterManual = (manualSave as AdventureSessionEventResult.Saved).record
            assertEquals(13L, afterManual.permanentState.actualHp)
            assertEquals("CHK_QUARRY_ENTRY", afterManual.resumeState.checkpointId)

            // Return Home requires initial Hometown arrival and safe state
            assertFalse(
                ReturnHomeEligibility.evaluate(
                    hasArrivedAtHometown = false,
                    isAlreadyInHometown = false,
                    safetyContext = AdventureSafetyContext()
                ).allowed
            )
            assertFalse(
                ReturnHomeEligibility.evaluate(
                    hasArrivedAtHometown = true,
                    isAlreadyInHometown = true,
                    safetyContext = AdventureSafetyContext()
                ).allowed
            )
            assertFalse(
                ReturnHomeEligibility.evaluate(
                    hasArrivedAtHometown = true,
                    isAlreadyInHometown = false,
                    safetyContext = AdventureSafetyContext(enemies = listOf(hostileEnemy()))
                ).allowed
            )
            assertTrue(
                ReturnHomeEligibility.evaluate(
                    hasArrivedAtHometown = true,
                    isAlreadyInHometown = false,
                    safetyContext = AdventureSafetyContext()
                ).allowed
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun lifecycleSuspension_playtimeExclusions_andUnsafeEncounterEntryProtection() = runBlocking {
        val dao = InMemoryAdventureDao()
        val repo = RoomAdventureRepository(
            dao = dao,
            transactionRunner = AdventureTransactionRunner { it() },
            ioDispatcher = Dispatchers.Unconfined
        )
        val controller = AdventureSessionController(repository = repo, scope = sessionScope)
        controller.loadOrRefresh()

        // Title time is excluded
        controller.tickPlaytime(5_000L)
        assertEquals(0L, controller.uiState.value.activePlaytimeMs)
        assertFalse(controller.uiState.value.isExplicitResumeRequired)

        controller.beginNewAdventureFlow(defaultHeroName = "Lyra")
        assertFalse(controller.uiState.value.isExplicitResumeRequired)

        // Gameplay, dialogue, and ordinary menu management ALL count toward playtime
        controller.tickPlaytime(3_000L)
        controller.setDialogueOrMenuOpen(true)
        controller.tickPlaytime(2_000L)
        controller.setDialogueOrMenuOpen(false)
        assertEquals(5_000L, controller.uiState.value.activePlaytimeMs)

        // Dedicated pause excludes playtime
        controller.setDedicatedPause(true)
        controller.tickPlaytime(4_000L)
        assertEquals(5_000L, controller.uiState.value.activePlaytimeMs)
        controller.setDedicatedPause(false)

        // Enter locked encounter and keep dialogue/menu open during suspension
        controller.enterRoom(
            dungeonId = "DUNG_QUARRY",
            roomId = "ROOM_BOSS_LOCK",
            entranceId = "ENT_SOUTH",
            visitId = "VISIT_LOCK_1",
            checkpointId = "CHK_BOSS_ENTRY",
            isLockedEncounter = true
        )
        val entrySnapshot = controller.uiState.value.activeEncounterEntrySnapshot
        assertNotNull(entrySnapshot)
        controller.setDialogueOrMenuOpen(true)
        controller.mutateWorkingPermanentState { it.copy(actualHp = 7L) }

        // App suspension preserves in-memory state, requires explicit Resume, excludes bg time, preserves modal flag
        controller.onAppSuspended()
        controller.tickPlaytime(10_000L)
        controller.onAppForegrounded()
        controller.tickPlaytime(10_000L)
        assertTrue(controller.uiState.value.isExplicitResumeRequired)
        assertTrue(controller.uiState.value.isDialogueOrMenuOpen)
        assertEquals(5_000L, controller.uiState.value.activePlaytimeMs)
        assertEquals(7L, controller.uiState.value.workingPermanentState?.actualHp)
        // Entry snapshot must NOT be overwritten with partial combat state
        assertEquals(entrySnapshot, controller.uiState.value.activeEncounterEntrySnapshot)

        // Explicit resume unfreezes gameplay and keeps playtime counting again
        controller.confirmExplicitResume()
        assertFalse(controller.uiState.value.isExplicitResumeRequired)
        controller.tickPlaytime(1_500L)
        assertEquals(6_500L, controller.uiState.value.activePlaytimeMs)
    }

    @Test
    fun saveQuitContinue_coldRestoreHp_defeatedPlacements_andDuplicateEventProtection() = runBlocking {
        val (file, db1) = newDiskDb()
        val repo1 = RoomAdventureRepository(db1, ioDispatcher = Dispatchers.Unconfined)
        val controller1 = AdventureSessionController(repository = repo1, scope = sessionScope)
        controller1.loadOrRefresh()
        controller1.beginNewAdventureFlow(defaultHeroName = "Lyra")

        controller1.enterRoom(
            dungeonId = "DUNG_QUARRY",
            sectionId = "SEC_LOWER",
            roomId = "ROOM_ARENA",
            entranceId = "ENT_NORTH",
            visitId = "VISIT_ARENA_1",
            checkpointId = "CHK_ARENA",
            isLockedEncounter = true
        )
        val rewardFirst = controller1.recordMajorReward("REWARD_CHARM_01") { perm ->
            perm.copy(
                collectedCharms = listOf(SavedCharmRecord("CHARM_EARTH_HEART")),
                actualHp = 11L
            )
        }
        assertTrue(rewardFirst is AdventureSessionEventResult.Saved)
        val rewardDup = controller1.recordMajorReward("REWARD_CHARM_01") { perm ->
            perm.copy(actualHp = 999L)
        }
        assertTrue(rewardDup is AdventureSessionEventResult.DuplicateIgnored)

        val encFirst = controller1.recordCompletedEncounter(
            eventKey = "ENC_QUARRY_GUARD",
            defeatedPlacementIds = setOf("PLACE_WOLF_1", "PLACE_WOLF_2")
        )
        assertTrue(encFirst is AdventureSessionEventResult.Saved)
        assertTrue(controller1.recordCompletedEncounter("ENC_QUARRY_GUARD") is AdventureSessionEventResult.DuplicateIgnored)

        // Simulate dirty state -> unsaved quit warning -> discard keeps last saved state
        controller1.mutateWorkingPermanentState { it.copy(actualHp = 4L) }
        controller1.requestQuitToTitle()
        assertTrue(controller1.uiState.value.showUnsavedQuitWarning)
        controller1.confirmQuitWithoutSaving()
        assertFalse(controller1.uiState.value.isInAdventure)
        db1.close()

        // Cold process restart: open fresh DB and session controller -> starts at title, no auto-resume
        val db2 = reopenDiskDb(file)
        try {
            val repo2 = RoomAdventureRepository(db2, ioDispatcher = Dispatchers.Unconfined)
            val controller2 = AdventureSessionController(repository = repo2, scope = sessionScope)
            controller2.loadOrRefresh()
            assertTrue(controller2.uiState.value.hasExistingAdventure)
            assertFalse(controller2.uiState.value.isInAdventure)
            assertFalse(controller2.uiState.value.isExplicitResumeRequired)

            val plan = controller2.continueAdventure()
            assertNotNull(plan)
            assertEquals(11L, plan!!.restoredActualHp) // NO auto-healing; unsaved 4L discarded
            assertEquals("ROOM_ARENA", plan.resumeState.roomId)
            assertEquals("ENT_NORTH", plan.resumeState.entranceId)
            assertEquals(setOf("PLACE_WOLF_1", "PLACE_WOLF_2"), plan.resumeState.defeatedEnemyPlacementIds)
            assertTrue(plan.transientAttacksCleared)
            assertTrue(plan.transientProjectilesCleared)
            assertTrue(plan.transientCooldownsCleared)
            assertTrue(plan.transientEffectsCleared)
            assertTrue(plan.transientDisplacementCleared)
            assertTrue(plan.transientDamageLedgersCleared)

            // Unfinished locked encounter restarts from entry snapshot without defeat penalties
            val entry = AdventureResumeState(roomId = "ROOM_ARENA", entranceId = "ENT_NORTH", visitId = "VISIT_ARENA_RETRY")
            val restartPlan = controller2.continueAdventure(unfinishedLockedEncounterEntry = entry)
            assertTrue(restartPlan!!.restartedFromEncounterEntry)
            assertEquals("VISIT_ARENA_RETRY", restartPlan.resumeState.visitId)
        } finally {
            db2.close()
        }
    }

    @Test
    fun failedSaveRetry_preservesPriorSave_andStaleWriteCannotResurrectReplacedAdventure() = runBlocking {
        val failFlag = AtomicBoolean(false)
        val writeAttempts = AtomicInteger(0)
        val dao = InMemoryAdventureDao(failFlag)
        val repo = RoomAdventureRepository(
            dao = dao,
            transactionRunner = AdventureTransactionRunner { block ->
                writeAttempts.incrementAndGet()
                block()
            },
            ioDispatcher = Dispatchers.Unconfined
        )
        val controller = AdventureSessionController(repository = repo, scope = sessionScope)
        controller.loadOrRefresh()
        val initial = (controller.beginNewAdventureFlow(defaultHeroName = "Lyra") as AdventureSessionEventResult.Saved).record

        // Inject write failure -> persistent FAILED state, prior valid save intact, no retry loop
        failFlag.set(true)
        controller.mutateWorkingPermanentState { it.copy(actualHp = 8L) }
        val attemptsBefore = writeAttempts.get()
        val failed = controller.saveManually()
        assertTrue(failed is AdventureSessionEventResult.Failed)
        assertEquals(SaveIndicatorState.FAILED, controller.uiState.value.saveIndicatorState)
        assertNotNull(controller.uiState.value.lastSaveFailureMessage)
        assertEquals(attemptsBefore + 1, writeAttempts.get())
        assertEquals(initial.permanentState.actualHp, (repo.loadAdventure() as AdventureLoadState.Loaded).record.permanentState.actualHp)

        // Single controlled Retry succeeds after fault clears
        failFlag.set(false)
        val retried = controller.retryFailedSave()
        assertTrue(retried is AdventureSessionEventResult.Saved)
        assertEquals(8L, (retried as AdventureSessionEventResult.Saved).record.permanentState.actualHp)
        assertNull(controller.uiState.value.lastSaveFailureMessage)

        // Cannot bypass step 1 when replacing existing adventure
        val premature = controller.confirmFinalNewAdventureReplacement(heroName = "New")
        assertTrue(premature is AdventureSessionEventResult.Rejected)

        val oldRecord = controller.uiState.value.currentRecord!!
        controller.beginNewAdventureFlow()
        assertEquals(OverwriteConfirmationStep.STEP_1_SUMMARY, controller.uiState.value.overwriteStep)
        controller.advanceOverwriteConfirmation()
        assertEquals(OverwriteConfirmationStep.STEP_2_FINAL, controller.uiState.value.overwriteStep)
        val replaced = (controller.confirmFinalNewAdventureReplacement(heroName = "Aria") as AdventureSessionEventResult.Saved).record
        assertNotEquals(oldRecord.instanceId, replaced.instanceId)
        assertTrue(replaced.saveRevision > oldRecord.saveRevision)

        // Stale delayed write from before replacement is rejected and never resurrects old hero
        val staleWrite = repo.saveAdventure(
            expectedRevision = oldRecord.saveRevision,
            expectedInstanceId = oldRecord.instanceId,
            permanentState = oldRecord.permanentState,
            resumeState = oldRecord.resumeState
        )
        assertTrue(staleWrite is AdventureWriteResult.RejectedStaleRevision)
        assertEquals("Aria", (repo.loadAdventure() as AdventureLoadState.Loaded).record.permanentState.heroName)
    }

    @Test
    fun saveUiOverlays_renderIndicators_requireTwoConfirmations_andBackNeverDeletes() {
        var indicatorState by mutableStateOf(SaveIndicatorState.SAVING)
        var step by mutableStateOf(OverwriteConfirmationStep.NONE)
        var retryClicks = 0
        var finalConfirmClicks = 0
        var cancelClicks = 0
        var backDispatcherOwner: androidx.activity.OnBackPressedDispatcherOwner? = null

        val summary = AdventureOverwriteSummary(
            heroName = "Lyra",
            characterLevel = 5,
            locationLabel = "West Quarry",
            activePlaytimeMs = 3_725_000L, // 1:02:05
            crystalCount = 3
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            backDispatcherOwner = LocalOnBackPressedDispatcherOwner.current
            SaveIndicatorBadge(state = indicatorState)
            SaveFailureRecoveryBanner(message = "Disk full", onRetry = { retryClicks++ })
            OverwriteConfirmationDialog(
                step = step,
                summary = summary,
                onAdvanceToFinal = { step = OverwriteConfirmationStep.STEP_2_FINAL },
                onConfirmFinalReplace = { finalConfirmClicks++ },
                onCancel = {
                    cancelClicks++
                    step = OverwriteConfirmationStep.NONE
                }
            )
        }
        composeRule.mainClock.advanceTimeBy(100L)

        // Gold diamond visible while saving, "Saved" on brief completion
        composeRule.onNodeWithTag("save_indicator_diamond").assertIsDisplayed()
        composeRule.runOnIdle { indicatorState = SaveIndicatorState.SAVED_BRIEF }
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("save_indicator_saved").assertIsDisplayed()

        // Persistent failure banner Retry works when no modal is open
        composeRule.onNodeWithTag("save_failure_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("save_retry_button").performClick()
        assertEquals(1, retryClicks)

        // Step 1 shows all 5 summary fields
        composeRule.runOnIdle { step = OverwriteConfirmationStep.STEP_1_SUMMARY }
        composeRule.onNodeWithTag("overwrite_confirm_step_1").assertIsDisplayed()
        composeRule.onNodeWithText("Lyra").assertIsDisplayed()
        composeRule.onNodeWithText("Lv 5").assertIsDisplayed()
        composeRule.onNodeWithText("West Quarry").assertIsDisplayed()
        composeRule.onNodeWithText("1:02:05").assertIsDisplayed()
        composeRule.onNodeWithText("3").assertIsDisplayed()

        // Android Back on Step 1 cancels without replacing
        composeRule.runOnIdle { backDispatcherOwner?.onBackPressedDispatcher?.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, cancelClicks)
        assertEquals(0, finalConfirmClicks)

        // Advance to Step 2 and press Back -> still never replaces
        composeRule.runOnIdle { step = OverwriteConfirmationStep.STEP_1_SUMMARY }
        composeRule.onNodeWithTag("overwrite_step1_continue_button").performClick()
        composeRule.onNodeWithTag("overwrite_confirm_step_2").assertIsDisplayed()
        composeRule.runOnIdle { backDispatcherOwner?.onBackPressedDispatcher?.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(2, cancelClicks)
        assertEquals(0, finalConfirmClicks)

        // Final confirmation triggers replacement only after Step 2 click
        composeRule.runOnIdle { step = OverwriteConfirmationStep.STEP_2_FINAL }
        composeRule.onNodeWithTag("overwrite_final_confirm_button").performClick()
        assertEquals(1, finalConfirmClicks)

        // Ensure level/xp formatting helper matches exact curve bounds
        assertEquals(ExperienceCurve.levelForXpUnits(ExperienceCurve.thresholdUnits(5)), 5)
    }

    @Test
    fun resumeOverlay_titleActions_andUnsavedQuitDialog_handleBackAndButtonsSafely() {
        var resumeClicks = 0
        var showResume by mutableStateOf(true)
        var showUnsaved by mutableStateOf(false)
        var unsavedCancelClicks = 0
        var discardClicks = 0
        var backDispatcherOwner: androidx.activity.OnBackPressedDispatcherOwner? = null

        composeRule.setContent {
            backDispatcherOwner = LocalOnBackPressedDispatcherOwner.current
            AdventureTitleActions(
                hasExistingAdventure = true,
                onContinue = {},
                onNewAdventure = {}
            )
            if (showResume) {
                ExplicitResumeOverlay(onResume = {
                    resumeClicks++
                    showResume = false
                })
            }
            if (showUnsaved) {
                UnsavedQuitWarningDialog(
                    canSaveAndQuit = true,
                    onSaveAndQuit = {},
                    onQuitWithoutSaving = {
                        discardClicks++
                        showUnsaved = false
                    },
                    onCancel = {
                        unsavedCancelClicks++
                        showUnsaved = false
                    }
                )
            }
        }

        // ExplicitResumeOverlay blocks Back dismissal and resumes only on button press
        composeRule.runOnIdle { backDispatcherOwner?.onBackPressedDispatcher?.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(showResume)
        assertEquals(0, resumeClicks)
        composeRule.onNodeWithTag("explicit_resume_button").performClick()
        assertEquals(1, resumeClicks)
        assertFalse(showResume)
        composeRule.onNodeWithTag("adventure_continue_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adventure_new_button").assertIsDisplayed()

        // UnsavedQuitWarningDialog displays all actions and Back cancels without discarding
        composeRule.runOnIdle { showUnsaved = true }
        composeRule.onNodeWithTag("unsaved_quit_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("unsaved_save_and_quit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("unsaved_quit_discard_button").assertIsDisplayed()
        composeRule.runOnIdle { backDispatcherOwner?.onBackPressedDispatcher?.onBackPressed() }
        composeRule.waitForIdle()
        assertFalse(showUnsaved)
        assertEquals(1, unsavedCancelClicks)
        assertEquals(0, discardClicks)
    }

    private class InMemoryAdventureDao(
        private val failNextWrite: AtomicBoolean = AtomicBoolean(false)
    ) : AdventureDao {
        private val stored = MutableStateFlow<AdventureEntity?>(null)

        override fun observeAdventure(adventureId: String): Flow<AdventureEntity?> =
            stored.map { if (it?.adventureId == adventureId) it else null }

        override suspend fun getAdventure(adventureId: String): AdventureEntity? =
            stored.value?.takeIf { it.adventureId == adventureId }

        override suspend fun insertAdventure(entity: AdventureEntity): Long {
            if (failNextWrite.get()) throw IllegalStateException("Injected debug save failure.")
            check(stored.value?.adventureId != entity.adventureId) { "Duplicate adventureId" }
            stored.value = entity
            return 1L
        }

        override suspend fun compareAndSwapAdventure(
            adventureId: String,
            expectedRevision: Long,
            newRevision: Long,
            payloadFormatVersion: Int,
            permanentStateJson: String,
            resumeStateJson: String,
            updatedAtMs: Long
        ): Int {
            if (failNextWrite.get()) throw IllegalStateException("Injected debug save failure.")
            val current = stored.value ?: return 0
            if (current.adventureId != adventureId || current.saveRevision != expectedRevision) return 0
            stored.value = AdventureEntity(
                adventureId = adventureId,
                saveRevision = newRevision,
                payloadFormatVersion = payloadFormatVersion,
                permanentStateJson = permanentStateJson,
                resumeStateJson = resumeStateJson,
                updatedAtMs = updatedAtMs
            )
            return 1
        }
    }
}
