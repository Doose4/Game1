package com.example.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.room.withTransaction
import com.example.data.AdventureDao
import com.example.data.AdventureEntity
import com.example.data.AdventureResumeState
import com.example.data.AdventureTransactionRunner
import com.example.data.RoomAdventureRepository
import com.example.data.SavedCharmRecord
import com.example.data.VeiledCompassDatabase
import com.example.game.EnemyEntity
import com.example.game.Vec2
import com.example.game.adventure.AdventureOverwriteSummary
import com.example.game.adventure.AdventureSafetyContext
import com.example.game.adventure.AdventureSessionController
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.adventure.SaveIndicatorState
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug-only fault-injecting persistence proof isolated in `src/debug`.
 * Uses a dedicated database (`veiled_compass_debug_proof.db`) through [RoomAdventureRepository]
 * so write-failure injection, retry, and locked-encounter recovery can be tested safely.
 */
internal class FaultInjectingAdventureDao(
    private val delegate: AdventureDao,
    private val failNextWrite: AtomicBoolean = AtomicBoolean(false)
) : AdventureDao {
    override fun observeAdventure(adventureId: String): Flow<AdventureEntity?> =
        delegate.observeAdventure(adventureId)

    override suspend fun getAdventure(adventureId: String): AdventureEntity? =
        delegate.getAdventure(adventureId)

    override suspend fun insertAdventure(entity: AdventureEntity): Long {
        if (failNextWrite.get()) throw IllegalStateException("Injected debug save failure.")
        return delegate.insertAdventure(entity)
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
        return delegate.compareAndSwapAdventure(
            adventureId = adventureId,
            expectedRevision = expectedRevision,
            newRevision = newRevision,
            payloadFormatVersion = payloadFormatVersion,
            permanentStateJson = permanentStateJson,
            resumeStateJson = resumeStateJson,
            updatedAtMs = updatedAtMs
        )
    }
}

internal class DebugAdventureProofHolder private constructor(
    private val database: VeiledCompassDatabase,
    private val ownsDatabase: Boolean,
    val databaseName: String,
    val failWritesFlag: AtomicBoolean = AtomicBoolean(false)
) {
    val repository = RoomAdventureRepository(
        dao = FaultInjectingAdventureDao(database.adventureDao(), failWritesFlag),
        transactionRunner = AdventureTransactionRunner { block ->
            database.withTransaction { block() }
        }
    )
    val roomLabels: Map<String, String> = mapOf(
        "13.1.01" to "Opening Clearing (13.1.01)",
        "ROOM_OUTSKIRTS_01" to "Outskirts Path",
        "ROOM_QUARRY_WEST" to "West Quarry Steps",
        "ROOM_HAVEN_GATE" to "Hometown Gate"
    )

    fun closeIfOwned() {
        if (ownsDatabase && database.isOpen) {
            database.close()
        }
    }

    companion object {
        const val DEBUG_PROOF_DATABASE_NAME: String = "veiled_compass_debug_proof.db"
        private const val DEBUG_PROOF_HOSTILE_ID: String = "PROOF_HOSTILE_STUB"

        @Volatile
        private var sharedProofDb: VeiledCompassDatabase? = null

        fun openShared(context: Context): DebugAdventureProofHolder {
            check(DEBUG_PROOF_DATABASE_NAME != VeiledCompassDatabase.DATABASE_NAME) {
                "Debug proof database name must never match production database name."
            }
            val db = sharedProofDb ?: synchronized(this) {
                sharedProofDb ?: Room.databaseBuilder(
                    context.applicationContext,
                    VeiledCompassDatabase::class.java,
                    DEBUG_PROOF_DATABASE_NAME
                )
                    .addMigrations(
                        VeiledCompassDatabase.MIGRATION_1_2,
                        VeiledCompassDatabase.MIGRATION_2_3
                    )
                    .build()
                    .also { sharedProofDb = it }
            }
            return DebugAdventureProofHolder(
                database = db,
                ownsDatabase = false,
                databaseName = DEBUG_PROOF_DATABASE_NAME
            )
        }

        internal fun openOwnedForTest(
            context: Context,
            databasePathOrName: String,
            allowMainThreadQueries: Boolean = true,
            failWritesFlag: AtomicBoolean = AtomicBoolean(false)
        ): DebugAdventureProofHolder {
            check(databasePathOrName != VeiledCompassDatabase.DATABASE_NAME) {
                "Isolated proof DB must never use production database name."
            }
            val builder = Room.databaseBuilder(
                context.applicationContext,
                VeiledCompassDatabase::class.java,
                databasePathOrName
            ).addMigrations(
                VeiledCompassDatabase.MIGRATION_1_2,
                VeiledCompassDatabase.MIGRATION_2_3
            )
            if (allowMainThreadQueries) builder.allowMainThreadQueries()
            return DebugAdventureProofHolder(
                database = builder.build(),
                ownsDatabase = true,
                databaseName = databasePathOrName,
                failWritesFlag = failWritesFlag
            )
        }
    }
}

@Composable
internal fun DebugAdventureProofOverlay(
    controller: AdventureSessionController,
    failWritesFlag: AtomicBoolean,
    roomLabelResolver: (String) -> String,
    textScaleFactor: Float,
    onClose: () -> Unit
) {
    val uiState by controller.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var hostileActive by remember { mutableStateOf(false) }
    var failWritesEnabled by remember { mutableStateOf(failWritesFlag.get()) }

    BackHandler(
        enabled = uiState.overwriteStep == OverwriteConfirmationStep.NONE &&
            !uiState.showUnsavedQuitWarning &&
            !uiState.isExplicitResumeRequired
    ) { onClose() }

    LaunchedEffect(controller, uiState.isInAdventure) {
        while (uiState.isInAdventure) {
            delay(250L)
            controller.tickPlaytime(250L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.88f))
            .padding(16.dp)
            .testTag("debug_adventure_proof_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DEV: Adventure Save Diagnostics",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = (17f * textScaleFactor).sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = BurnishedGold
                        )
                        Text(
                            text = "Isolated Room v3 DB · Fault-injection test harness",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSteel
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_debug_adventure_proof_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close save proof", tint = ParchmentInk)
                    }
                }

                val failMsg = uiState.lastSaveFailureMessage
                if (uiState.saveIndicatorState == SaveIndicatorState.FAILED && failMsg != null) {
                    SaveFailureRecoveryBanner(
                        message = failMsg,
                        onRetry = {
                            scope.launch {
                                failWritesFlag.set(false)
                                failWritesEnabled = false
                                controller.retryFailedSave()
                            }
                        },
                        textScaleFactor = textScaleFactor
                    )
                }

                if (!uiState.isInAdventure) {
                    AdventureTitleActions(
                        hasExistingAdventure = uiState.hasExistingAdventure,
                        onContinue = { scope.launch { controller.continueAdventure() } },
                        onNewAdventure = {
                            scope.launch {
                                controller.beginNewAdventureFlow(
                                    defaultHeroName = "Lyra",
                                    startingResume = AdventureSessionController.defaultStartingResume()
                                )
                            }
                        },
                        textScaleFactor = textScaleFactor
                    )
                } else {
                    val roomName = uiState.workingResumeState?.roomId?.let(roomLabelResolver) ?: "Unknown"
                    val hp = uiState.workingPermanentState?.actualHp ?: 0L
                    val rev = uiState.currentRecord?.saveRevision ?: 0L
                    val crystals = uiState.workingPermanentState?.collectedCharms?.size ?: 0
                    val carriedAes = uiState.workingPermanentState?.carriedAes ?: 0L
                    val nani = uiState.workingPermanentState?.naniDefeatSupplyEligible == true

                    Surface(
                        shape = CutCornerShape(8.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Room: $roomName (Rev $rev)", color = BurnishedGold, style = MaterialTheme.typography.labelLarge)
                            Text("HP: $hp · Crystals: $crystals · Aes: $carriedAes · Nani: ${if (nani) "Ready" else "No"}", color = ParchmentInk, style = MaterialTheme.typography.bodySmall)
                            Text("Playtime: ${AdventureOverwriteSummary.formatPlaytime(uiState.activePlaytimeMs)}", color = ParchmentInk, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "Unsaved: ${uiState.hasUnsavedChanges} · Return Home: ${if (uiState.canReturnHome.allowed) "Ready" else "Locked"}",
                                color = if (uiState.hasUnsavedChanges) FireRed else EarthGreen,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Simulate Hostile Present", color = ParchmentInk, style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = hostileActive,
                            onCheckedChange = { active ->
                                hostileActive = active
                                val enemies = if (active) {
                                    listOf(
                                        EnemyEntity(
                                            id = 1,
                                            enemyId = "PROOF_HOSTILE_STUB",
                                            position = Vec2.Zero,
                                            homePosition = Vec2.Zero,
                                            hp = 10,
                                            maxHp = 10
                                        )
                                    )
                                } else {
                                    emptyList()
                                }
                                controller.updateSafetyContext(AdventureSafetyContext(enemies = enemies))
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = FireRed),
                            modifier = Modifier.testTag("proof_hostile_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Inject Next Write Failure", color = ParchmentInk, style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = failWritesEnabled,
                            onCheckedChange = { fail ->
                                failWritesEnabled = fail
                                failWritesFlag.set(fail)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = FireRed),
                            modifier = Modifier.testTag("proof_fail_write_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    controller.enterRoom(
                                        dungeonId = "DUNG_SHATTERED_QUARRY",
                                        sectionId = "SEC_UPPER",
                                        roomId = "ROOM_QUARRY_WEST",
                                        entranceId = "ENT_EAST_STEP",
                                        visitId = "VISIT_PROOF_${System.currentTimeMillis()}"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Enter Room", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    controller.recordMajorReward("CHARM_QUARRY_PROOF") { perm ->
                                        perm.copy(
                                            collectedCharms = (perm.collectedCharms + SavedCharmRecord("CHARM_EARTH_HEART"))
                                                .distinctBy { it.charmId },
                                            actualHp = (perm.actualHp - 3L).coerceAtLeast(1L)
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Grant Charm", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { scope.launch { controller.saveManually() } },
                            colors = ButtonDefaults.buttonColors(containerColor = BurnishedGold, contentColor = ObsidianVoid),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("proof_manual_save_button")
                        ) { Text("Save") }
                        OutlinedButton(
                            onClick = { controller.onAppSuspended(); controller.onAppForegrounded() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Test Suspend") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    controller.enterRoom(
                                        dungeonId = "DUNG_SHATTERED_QUARRY",
                                        sectionId = "SEC_BOSS",
                                        roomId = "ROOM_QUARRY_WEST",
                                        entranceId = "ENT_GATE_LOCKED",
                                        visitId = "VISIT_LOCK_${System.currentTimeMillis()}",
                                        checkpointId = "CHK_QUARRY_GATE",
                                        isLockedEncounter = true
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Locked Entry", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    controller.resolveDefeat(eventKey = "DEFEAT_PROOF_${System.currentTimeMillis()}")
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Test Defeat", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }

                    HorizontalDivider(color = SlateBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { controller.setDedicatedPause(!uiState.isDedicatedPauseActive) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(if (uiState.isDedicatedPauseActive) "Unpause" else "Pause") }
                        OutlinedButton(
                            onClick = { controller.requestQuitToTitle() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("proof_quit_button")
                        ) { Text("Quit to Title") }
                    }
                }

                uiState.lastNotice?.let { notice ->
                    Text(text = notice, style = MaterialTheme.typography.bodySmall, color = BurnishedGold)
                }
            }
        }

        SaveIndicatorBadge(
            state = uiState.saveIndicatorState,
            modifier = Modifier.align(Alignment.TopEnd)
        )

        if (uiState.isExplicitResumeRequired) {
            ExplicitResumeOverlay(onResume = controller::confirmExplicitResume, textScaleFactor = textScaleFactor)
        }

        if (uiState.showUnsavedQuitWarning) {
            UnsavedQuitWarningDialog(
                canSaveAndQuit = uiState.canManualSave.allowed,
                onSaveAndQuit = { scope.launch { controller.saveAndQuitToTitle() } },
                onQuitWithoutSaving = controller::confirmQuitWithoutSaving,
                onCancel = controller::cancelQuitWarning,
                textScaleFactor = textScaleFactor
            )
        }

        OverwriteConfirmationDialog(
            step = uiState.overwriteStep,
            summary = uiState.overwriteSummary,
            onAdvanceToFinal = controller::advanceOverwriteConfirmation,
            onConfirmFinalReplace = {
                scope.launch {
                    controller.confirmFinalNewAdventureReplacement(
                        heroName = "Lyra",
                        startingResume = AdventureResumeState(
                            dungeonId = "WORLD_START",
                            sectionId = "SEC_INTRO",
                            roomId = "ROOM_OUTSKIRTS_01",
                            entranceId = "ENT_START",
                            visitId = "VISIT_NEW_${System.currentTimeMillis()}",
                            checkpointId = "CHK_OUTSKIRTS_START"
                        )
                    )
                }
            },
            onCancel = controller::cancelOverwriteConfirmation,
            textScaleFactor = textScaleFactor
        )
    }
}
