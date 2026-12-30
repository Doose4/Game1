package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdventureLoadState
import com.example.data.CampaignEntity
import com.example.data.CampaignSave
import com.example.data.RoomAdventureRepository
import com.example.data.RoomCampaignRepository
import com.example.data.VeiledCompassDatabase
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.OpeningAdventureRoom
import com.example.game.TrainingEncounter
import com.example.game.ZoneId
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.combat.CombatKeyGesture
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.progression.ExperienceCurve
import com.example.ui.AppScreenMode
import com.example.ui.DeveloperToolsDialog
import com.example.ui.GameViewModel
import com.example.ui.TitleScreen
import com.example.ui.theme.VeiledCompassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateB01TransitionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var appContext: Application
    private val tempDbFiles = mutableListOf<File>()
    private val openDbs = mutableListOf<VeiledCompassDatabase>()

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        openDbs.forEach { db ->
            runCatching { db.close() }
        }
        openDbs.clear()
        tempDbFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
            File("${file.path}-journal").delete()
        }
        tempDbFiles.clear()
        Dispatchers.resetMain()
    }

    private fun newDbFile(label: String): File {
        val file = File(appContext.cacheDir, "vc_b01_${label}_${UUID.randomUUID()}.db")
        tempDbFiles.add(file)
        return file
    }

    private fun openDiskDb(file: File): VeiledCompassDatabase =
        Room.databaseBuilder(appContext, VeiledCompassDatabase::class.java, file.absolutePath)
            .addMigrations(VeiledCompassDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

    private fun awaitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(10L)
        }
        assertTrue("Timed out after ${timeoutMs}ms waiting for condition.", predicate())
    }

    private fun createViewModel(db: VeiledCompassDatabase): GameViewModel {
        val legacyRepo = RoomCampaignRepository(db.campaignDao())
        val adventureRepo = RoomAdventureRepository(
            database = db,
            ioDispatcher = Dispatchers.Unconfined
        )
        return GameViewModel(
            repository = legacyRepo,
            defaultHeroName = "Wanderer",
            adventureRepository = adventureRepo
        ).also { vm ->
            awaitUntil { vm.loadState.value is com.example.ui.CampaignLoadState.Ready }
        }
    }

    @Test
    fun newAdventureStartsInRoom13101WithApprovedStatsAndLeavesLegacyCampaignsUntouched() = runBlocking {
        val file = newDbFile("new_adventure")
        val db = openDiskDb(file)

        // Pre-seed a legacy v1 campaign record to verify B0.1 preserves it without conversion or deletion.
        val legacyEntity = CampaignEntity(
            id = "primary_campaign",
            heroName = "LegacyHero",
            currentZoneId = ZoneId.TOWN_HAVEN.name,
            aetherShards = 777L,
            vitalRank = 2L,
            hasteRank = 1L,
            powerRank = 3L,
            unlockedSigils = listOf("FIRE", "WATER"),
            defeatedBosses = emptyList(),
            discoveredZones = listOf("TOWN_HAVEN", "NORTH_1"),
            discoveredLore = emptyList(),
            campaignCompleted = true,
            defeatsCount = 1L,
            updatedAtMs = 123456L
        )
        db.campaignDao().upsertCampaign(legacyEntity)

        val vm = createViewModel(db)
        assertEquals(AppScreenMode.TITLE, vm.appScreenMode.value)
        assertFalse(vm.adventureUiState.value.hasExistingAdventure)

        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }

        assertEquals(AppScreenMode.ADVENTURE, vm.appScreenMode.value)
        val state = vm.adventureUiState.value
        assertTrue(state.hasExistingAdventure)
        assertEquals(OverwriteConfirmationStep.NONE, state.overwriteStep)

        val record = state.currentRecord
        assertNotNull(record)
        assertEquals(OpeningAdventureRoom.ROOM_ID, record!!.resumeState.roomId)
        assertEquals(0, ExperienceCurve.levelForXpUnits(record.permanentState.characterXpUnits))
        val neutral = record.permanentState.elements.firstOrNull { it.element == ElementType.NEUTRAL }
        assertNotNull(neutral)
        assertTrue(neutral!!.acquired)
        assertEquals(1, ExperienceCurve.levelForXpUnits(neutral.xpUnits))
        assertEquals(10L, record.permanentState.actualHp)
        assertEquals(5L, record.permanentState.carriedAes)
        assertNull(record.permanentState.equipmentLoadout.equippedWeapon())

        val frame = vm.worldFrame.value
        assertNotNull(frame)
        assertEquals(OpeningAdventureRoom.ROOM_ID, frame!!.zone.id)
        assertEquals(10, frame.trainingPlayerHp)
        assertEquals(10, frame.trainingPlayerMaxHp)
        assertTrue(frame.isLiveNeutralCombatActive)

        // Legacy table row must remain completely identical.
        val legacyAfter = db.campaignDao().getCampaign("primary_campaign")
        assertEquals(legacyEntity, legacyAfter)
    }

    @Test
    fun freshInstallNeverCreatesLegacyCampaignRowWhenStartingAdventure() = runBlocking {
        val file = newDbFile("fresh_no_legacy")
        val db = openDiskDb(file)

        val vm = createViewModel(db)
        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }

        assertNull(db.campaignDao().getCampaign("primary_campaign"))
        assertNotNull(db.adventureDao().getAdventure("primary_adventure"))
    }

    @Test
    fun overwriteConfirmationPreservesPriorSaveOnCancelAndReplacesOnFinalConfirm() = runBlocking {
        val file = newDbFile("overwrite")
        val db = openDiskDb(file)

        val vm = createViewModel(db)
        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }
        val originalId = vm.adventureUiState.value.currentRecord!!.instanceId
        val revBefore = vm.adventureUiState.value.currentRecord!!.saveRevision

        vm.adventureController!!.mutateWorkingPermanentState { it.copy(carriedAes = 42L) }
        vm.saveAdventureManually()
        awaitUntil { (vm.adventureUiState.value.currentRecord?.saveRevision ?: 0L) > revBefore }
        vm.requestQuitAdventureToTitle()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.TITLE }
        assertEquals(AppScreenMode.TITLE, vm.appScreenMode.value)

        // Trigger New Adventure -> Step 1 overwrite warning -> cancel preserves save.
        vm.startNewAdventure()
        awaitUntil { vm.adventureUiState.value.overwriteStep == OverwriteConfirmationStep.STEP_1_SUMMARY }
        assertEquals(OverwriteConfirmationStep.STEP_1_SUMMARY, vm.adventureUiState.value.overwriteStep)
        vm.cancelAdventureOverwrite()
        assertEquals(OverwriteConfirmationStep.NONE, vm.adventureUiState.value.overwriteStep)
        assertEquals(originalId, vm.adventureUiState.value.currentRecord!!.instanceId)
        assertEquals(42L, vm.adventureUiState.value.currentRecord!!.permanentState.carriedAes)

        // Step 1 -> Step 2 -> cancel still preserves prior save.
        vm.startNewAdventure()
        awaitUntil { vm.adventureUiState.value.overwriteStep == OverwriteConfirmationStep.STEP_1_SUMMARY }
        assertEquals(OverwriteConfirmationStep.STEP_1_SUMMARY, vm.adventureUiState.value.overwriteStep)
        vm.advanceAdventureOverwriteStep()
        assertEquals(OverwriteConfirmationStep.STEP_2_FINAL, vm.adventureUiState.value.overwriteStep)
        vm.cancelAdventureOverwrite()
        assertEquals(OverwriteConfirmationStep.NONE, vm.adventureUiState.value.overwriteStep)
        assertEquals(originalId, vm.adventureUiState.value.currentRecord!!.instanceId)

        // Final confirmation atomically replaces adventure with fresh Lv0 / 5 Aes / HP 10 save.
        vm.startNewAdventure()
        awaitUntil { vm.adventureUiState.value.overwriteStep == OverwriteConfirmationStep.STEP_1_SUMMARY }
        vm.advanceAdventureOverwriteStep()
        vm.confirmFinalNewAdventureReplacement()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }

        assertEquals(AppScreenMode.ADVENTURE, vm.appScreenMode.value)
        val replaced = vm.adventureUiState.value.currentRecord!!
        assertNotEquals(originalId, replaced.instanceId)
        assertEquals(5L, replaced.permanentState.carriedAes)
        assertEquals(10L, replaced.permanentState.actualHp)
        assertEquals(OpeningAdventureRoom.ROOM_ID, replaced.resumeState.roomId)
    }

    @Test
    fun realDiskRestartColdContinueRestoresExactSavedHpWithoutAutoHealing() = runBlocking {
        val file = newDbFile("disk_restart")
        val db1 = openDiskDb(file)

        val vm1 = createViewModel(db1)
        vm1.startNewAdventure()
        awaitUntil { vm1.appScreenMode.value == AppScreenMode.ADVENTURE }
        val revBefore = vm1.adventureUiState.value.currentRecord!!.saveRevision
        vm1.adventureController!!.mutateWorkingPermanentState { it.copy(actualHp = 6L, carriedAes = 12L) }
        vm1.saveAdventureManually()
        awaitUntil { (vm1.adventureUiState.value.currentRecord?.saveRevision ?: 0L) > revBefore }
        assertEquals(6L, vm1.adventureUiState.value.currentRecord!!.permanentState.actualHp)

        // Simulate full process death and relaunch with a brand new DB instance + ViewModel.
        db1.close()
        openDbs.remove(db1)

        val db2 = openDiskDb(file)
        val vm2 = createViewModel(db2)

        assertEquals(AppScreenMode.TITLE, vm2.appScreenMode.value)
        assertTrue(vm2.adventureUiState.value.hasExistingAdventure)
        assertFalse(vm2.adventureUiState.value.isExplicitResumeRequired)

        vm2.continueAdventure()
        awaitUntil { vm2.appScreenMode.value == AppScreenMode.ADVENTURE }

        assertEquals(AppScreenMode.ADVENTURE, vm2.appScreenMode.value)
        val frame = vm2.worldFrame.value!!
        assertEquals(OpeningAdventureRoom.ROOM_ID, frame.zone.id)
        assertEquals(6, frame.trainingPlayerHp)
        assertEquals(10, frame.trainingPlayerMaxHp)
        assertEquals(12L, vm2.adventureUiState.value.currentRecord!!.permanentState.carriedAes)
    }

    @Test
    fun backgroundAndForegroundInAdventureRequiresExplicitResume() = runBlocking {
        val file = newDbFile("explicit_resume")
        val db = openDiskDb(file)

        val vm = createViewModel(db)
        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }
        assertFalse(vm.adventureUiState.value.isExplicitResumeRequired)
        assertFalse(vm.adventureUiState.value.isSimulationFrozen)

        vm.setGameplayForegrounded(false)
        vm.setGameplayForegrounded(true)

        assertTrue(vm.adventureUiState.value.isExplicitResumeRequired)
        assertTrue(vm.adventureUiState.value.isSimulationFrozen)

        vm.confirmExplicitAdventureResume()

        assertFalse(vm.adventureUiState.value.isExplicitResumeRequired)
        assertFalse(vm.adventureUiState.value.isSimulationFrozen)
    }

    @Test
    fun trainingGroundsIsCompletelyIsolatedFromProductionAdventure() = runBlocking {
        val file = newDbFile("training_isolation")
        val db = openDiskDb(file)

        val vm = createViewModel(db)
        // 1. Launch Training Grounds with NO adventure created.
        vm.launchStandaloneTrainingGrounds()
        assertEquals(AppScreenMode.TRAINING, vm.appScreenMode.value)
        val tFrame = vm.worldFrame.value!!
        assertEquals("DEBUG_TRAINING", tFrame.zone.id)
        assertTrue(tFrame.isLiveNeutralCombatActive)

        vm.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION)
        vm.setSyntheticEarthMaceOwned(true)
        vm.equipEarthMace()
        vm.selectTrainingCharacterLevel(10)

        // No adventure or legacy save may be created.
        assertEquals(AdventureLoadState.Empty, RoomAdventureRepository(db, ioDispatcher = Dispatchers.Unconfined).loadAdventure())
        assertNull(db.campaignDao().getCampaign("primary_campaign"))

        vm.returnToTitleFromTraining()
        assertEquals(AppScreenMode.TITLE, vm.appScreenMode.value)
        assertFalse(vm.adventureUiState.value.hasExistingAdventure)

        // 2. Now create a production adventure, quit to title, enter Training Grounds, mutate, return.
        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }
        val beforeRecord = vm.adventureUiState.value.currentRecord!!
        vm.requestQuitAdventureToTitle()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.TITLE }

        vm.launchStandaloneTrainingGrounds()
        vm.setSyntheticEarthMaceOwned(true)
        vm.equipEarthMace()
        vm.selectTrainingCharacterLevel(20)
        vm.returnToTitleFromTraining()

        val afterLoad = RoomAdventureRepository(db, ioDispatcher = Dispatchers.Unconfined).loadAdventure() as AdventureLoadState.Loaded
        assertEquals(beforeRecord.instanceId, afterLoad.record.instanceId)
        assertEquals(beforeRecord.saveRevision, afterLoad.record.saveRevision)
        assertEquals(beforeRecord.permanentState.actualHp, afterLoad.record.permanentState.actualHp)
        assertEquals(beforeRecord.permanentState.carriedAes, afterLoad.record.permanentState.carriedAes)
        assertNull(afterLoad.record.permanentState.equipmentLoadout.equippedWeapon())
    }

    @Test
    fun neutralCombatWorksOutsideDebugTrainingAndBlocksTrainingOnlyMutations() = runBlocking {
        val file = newDbFile("neutral_outside_training")
        val db = openDiskDb(file)
        val repo = RoomAdventureRepository(db, ioDispatcher = Dispatchers.Unconfined)
        val vm = createViewModel(db)
        vm.startNewAdventure()
        awaitUntil { vm.appScreenMode.value == AppScreenMode.ADVENTURE }
        val record = (repo.loadAdventure() as AdventureLoadState.Loaded).record

        val engine = GameEngine(
            initialSave = CampaignSave(
                id = "TEST_ADV",
                heroName = record.permanentState.heroName,
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                discoveredZones = listOf(OpeningAdventureRoom.ROOM_ID)
            ),
            initialDebugTrainingRoomEnabled = false
        )
        engine.enterAdventureRoom(record.permanentState, record.resumeState)

        assertTrue(engine.isAdventureRoomActive())
        assertFalse(engine.isTrainingRoomActive())
        assertTrue(engine.isLiveNeutralCombatActive())

        // Neutral Strike (TAP), Slingshot (FLICK_UP), and Composure (FLICK_DOWN) all activate outside DEBUG_TRAINING.
        assertTrue("Neutral Strike should cast in room 13.1.01", engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        repeat(80) { engine.tick(0.04f) }
        assertTrue("Neutral Slingshot should cast in room 13.1.01", engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP))
        repeat(80) { engine.tick(0.04f) }
        assertTrue("Neutral Composure should cast in room 13.1.01", engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN))

        // Training-only synthetic gear & encounter selection are strictly rejected in adventure mode.
        assertFalse(engine.setSyntheticEquipmentOwned(DebugEquipmentCatalog.EARTH_MACE, true).allowed)
        assertFalse(engine.selectTrainingEncounter(TrainingEncounter.EARTH_PROGRESSION))
    }

    @Test
    fun titleScreenShowsExpectedActionsForEmptyAdventure() {
        var devToolsClicked = 0

        composeRule.setContent {
            VeiledCompassTheme {
                TitleScreen(
                    hasExistingAdventure = false,
                    onContinue = {},
                    onNewAdventure = {},
                    onOpenSettings = {},
                    onOpenDeveloperTools = { devToolsClicked += 1 }
                )
            }
        }

        // Empty save: Continue hidden, New Adventure / Settings / Developer Tools (DEBUG) visible.
        composeRule.onNodeWithTag("adventure_continue_button").assertDoesNotExist()
        composeRule.onNodeWithTag("adventure_new_button").assertIsDisplayed()
        composeRule.onNodeWithTag("title_settings_button").assertIsDisplayed()
        if (BuildConfig.DEBUG) {
            composeRule.onNodeWithTag("title_developer_tools_button").assertIsDisplayed().performClick()
            assertEquals(1, devToolsClicked)
        } else {
            composeRule.onNodeWithTag("title_developer_tools_button").assertDoesNotExist()
        }
    }

    @Test
    fun developerToolsDialogExposesTrainingGroundsAndSaveDiagnosticsInDebugOnly() {
        var launchTrainingClicked = 0
        var openDiagnosticsClicked = 0

        composeRule.setContent {
            VeiledCompassTheme {
                DeveloperToolsDialog(
                    textScaleFactor = 1f,
                    onLaunchTrainingGrounds = { launchTrainingClicked += 1 },
                    onOpenSaveDiagnostics = { openDiagnosticsClicked += 1 },
                    onDismiss = {}
                )
            }
        }
        if (BuildConfig.DEBUG) {
            composeRule.onNodeWithTag("dev_launch_training_button").assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("dev_open_save_diagnostics_button").assertIsDisplayed().performClick()
            assertEquals(1, launchTrainingClicked)
            assertEquals(1, openDiagnosticsClicked)
        } else {
            composeRule.onNodeWithTag("developer_tools_dialog").assertDoesNotExist()
        }
    }

    @Test
    fun titleScreenShowsContinueWhenValidAdventureExists() {
        composeRule.setContent {
            VeiledCompassTheme {
                TitleScreen(
                    hasExistingAdventure = true,
                    onContinue = {},
                    onNewAdventure = {},
                    onOpenSettings = {},
                    onOpenDeveloperTools = {}
                )
            }
        }
        composeRule.onNodeWithTag("adventure_continue_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adventure_new_button").assertIsDisplayed()
        composeRule.onNodeWithTag("title_settings_button").assertIsDisplayed()
    }
}
