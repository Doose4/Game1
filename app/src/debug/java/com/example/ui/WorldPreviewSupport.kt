package com.example.ui

import android.content.Context
import com.example.data.AdventureLoadState
import com.example.data.AdventurePermanentState
import com.example.data.AdventureRecord
import com.example.data.AdventureRepository
import com.example.data.AdventureResumeState
import com.example.data.AdventureJsonCodec
import com.example.data.AdventureWriteResult
import com.example.data.PendingAdventureWrite
import com.example.game.ElementType
import com.example.game.EnemySpec
import com.example.game.MapEnemyRegistry
import com.example.game.MapZoneRegistry
import com.example.game.TrainingCombat
import com.example.game.adventure.DefaultProductionEnemyProfileResolver
import com.example.game.content.ZoneContentLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Debug-only loader and ephemeral session support for Gate B1.7 World Preview.
 *
 * Strictly isolated inside `src/debug` so release builds carry zero preview assets,
 * placeholder residents, or preview repositories.
 */
object WorldPreviewSupport {
    const val ASSET_FILE_NAME: String = "world_preview.json"
    const val OPENING_START_ROOM_ID: String = "PREVIEW.OP_1"
    const val OPENING_START_ENTRANCE_ID: String = "ENT_START"
    const val TOWN_ROOM_ID: String = "PREVIEW.TOWN"
    const val TOWN_ENTRANCE_ID: String = "ENT_SQUARE"
    const val PHASE_INTRO: String = "INTRO_PHASE"
    const val PHASE_POST_SURGE: String = "POST_SURGE"

    val SPRITE_SIZE_BASELINE: Pair<Float, Float> = 40f to 60f
    val SPRITE_SIZE_TALL: Pair<Float, Float> = 48f to 96f

    private val previewEnemyRegistry = MapEnemyRegistry(
        listOf(
            EnemySpec(
                id = DefaultProductionEnemyProfileResolver.COMMON_RAT_ID,
                displayName = "Common Rat",
                element = ElementType.NEUTRAL,
                baseHp = TrainingCombat.COMMON_RAT_SPEC.maxHp,
                moveSpeed = TrainingCombat.COMMON_RAT_SPEC.moveSpeed,
                radius = TrainingCombat.COMMON_RAT_SPEC.radius,
                attackDamage = 1,
                attackRange = TrainingCombat.COMMON_RAT_SPEC.attackRange,
                windUpSec = TrainingCombat.COMMON_RAT_SPEC.windUpSec,
                cooldownSec = TrainingCombat.COMMON_RAT_SPEC.attackIntervalSec
            ),
            EnemySpec(
                id = DefaultProductionEnemyProfileResolver.NORMAL_WOLF_ID,
                displayName = "Normal Wolf",
                element = ElementType.NEUTRAL,
                baseHp = TrainingCombat.NORMAL_WOLF_SPEC.maxHp,
                moveSpeed = TrainingCombat.NORMAL_WOLF_SPEC.moveSpeed,
                radius = TrainingCombat.NORMAL_WOLF_SPEC.radius,
                attackDamage = 2,
                attackRange = TrainingCombat.NORMAL_WOLF_SPEC.attackRange,
                windUpSec = TrainingCombat.NORMAL_WOLF_SPEC.windUpSec,
                cooldownSec = TrainingCombat.NORMAL_WOLF_SPEC.attackIntervalSec
            )
        )
    )

    val residentPlaceholderResponses: Map<String, String> = mapOf(
        "res_01" to "Placeholder resident 1: Square looks calm today.",
        "res_02" to "Placeholder resident 2: Fountain marks the town center.",
        "res_03" to "Placeholder resident 3: South gate leads back to Room 5.",
        "res_04" to "Placeholder resident 4: East bridge crosses the river.",
        "res_05" to "Placeholder resident 5: Quiet lane by the hall.",
        "res_06" to "Placeholder resident 6: Testing geometric scale here.",
        "res_07" to "Placeholder resident 7: West edge stays closed for preview.",
        "res_08" to "Placeholder resident 8: North approach has phase blockers.",
        "res_09" to "Placeholder resident 9: Bridge walkway is ready.",
        "res_10" to "Placeholder resident 10: Open grass space ahead.",
        "res_11" to "Placeholder resident 11: Across the river district.",
        "sign_intro_notice" to "INTRO_PHASE active: Wagon, boxes, and removable fence block test paths.",
        "sign_post_surge" to "POST_SURGE active: Intro blockers cleared and this marker appeared."
    )

    fun loadRegistryFromAssets(context: Context): MapZoneRegistry {
        val zones = context.assets.open(ASSET_FILE_NAME).use { stream ->
            ZoneContentLoader.loadFromStream(
                inputStream = stream,
                fileName = ASSET_FILE_NAME,
                enemyRegistry = previewEnemyRegistry
            )
        }
        return MapZoneRegistry(zones)
    }

    fun loadRegistryFromJson(
        json: String,
        onWarning: (com.example.game.content.ZoneValidationWarning) -> Unit = {}
    ): MapZoneRegistry {
        val zones = ZoneContentLoader.loadFromJson(
            json = json,
            fileName = ASSET_FILE_NAME,
            enemyRegistry = previewEnemyRegistry,
            onWarning = onWarning
        )
        return MapZoneRegistry(zones)
    }

    fun createLaunchConfig(context: Context): WorldPreviewLaunchConfig =
        WorldPreviewLaunchConfig(
            zoneRegistry = loadRegistryFromAssets(context),
            repositoryFactory = { InMemoryPreviewAdventureRepository() },
            openingRoomId = OPENING_START_ROOM_ID,
            openingEntranceId = OPENING_START_ENTRANCE_ID,
            townRoomId = TOWN_ROOM_ID,
            townEntranceId = TOWN_ENTRANCE_ID,
            defaultPhase = PHASE_INTRO,
            startingCurrencyAes = 5L,
            heroName = "Jusu",
            residentPlaceholderResponses = residentPlaceholderResponses
        )
}

/**
 * Strictly ephemeral in-memory [AdventureRepository] for debug World Preview sessions.
 * Never touches Room, disk storage, production adventure data, or Save Diagnostics.
 */
class InMemoryPreviewAdventureRepository : AdventureRepository {
    private val _state = MutableStateFlow<AdventureLoadState>(AdventureLoadState.Empty)
    private val _pendingWrite = MutableStateFlow<PendingAdventureWrite?>(null)
    override val pendingWrite: StateFlow<PendingAdventureWrite?> = _pendingWrite.asStateFlow()
    private var currentRecord: AdventureRecord? = null
    private var nextRevision: Long = 1L

    override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> = _state.asStateFlow()

    override suspend fun loadAdventure(adventureId: String): AdventureLoadState = _state.value

    override suspend fun createInitialAdventure(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult {
        val existing = currentRecord
        if (existing != null) {
            return AdventureWriteResult.RejectedStaleRevision(expectedRevision = 0L, actualRevision = existing.saveRevision)
        }
        val record = AdventureRecord(
            adventureId = adventureId,
            saveRevision = nextRevision++,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = UUID.randomUUID().toString(),
            permanentState = permanentState,
            resumeState = resumeState,
            updatedAtMs = System.currentTimeMillis()
        )
        currentRecord = record
        _state.value = AdventureLoadState.Loaded(record)
        return AdventureWriteResult.Committed(record)
    }

    override suspend fun saveAdventure(
        expectedRevision: Long,
        expectedInstanceId: String,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult {
        val existing = currentRecord
            ?: return AdventureWriteResult.RejectedStaleRevision(expectedRevision, null)
        if (existing.saveRevision != expectedRevision) {
            return AdventureWriteResult.RejectedStaleRevision(expectedRevision, existing.saveRevision)
        }
        if (existing.instanceId != expectedInstanceId) {
            return AdventureWriteResult.RejectedInstanceMismatch(expectedInstanceId, existing.instanceId)
        }
        val updated = existing.copy(
            saveRevision = nextRevision++,
            permanentState = permanentState,
            resumeState = resumeState,
            updatedAtMs = System.currentTimeMillis()
        )
        currentRecord = updated
        _state.value = AdventureLoadState.Loaded(updated)
        return AdventureWriteResult.Committed(updated)
    }

    override suspend fun replaceAdventure(
        expectedRevision: Long?,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult {
        val record = AdventureRecord(
            adventureId = adventureId,
            saveRevision = nextRevision++,
            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
            instanceId = UUID.randomUUID().toString(),
            permanentState = permanentState,
            resumeState = resumeState,
            updatedAtMs = System.currentTimeMillis()
        )
        currentRecord = record
        _state.value = AdventureLoadState.Loaded(record)
        return AdventureWriteResult.Committed(record)
    }

    override suspend fun retryPendingWrite(): AdventureWriteResult? = null

    override fun clearPendingWrite() {
        _pendingWrite.value = null
    }
}
