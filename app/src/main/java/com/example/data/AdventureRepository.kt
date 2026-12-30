package com.example.data

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface AdventureLoadState {
    data object Empty : AdventureLoadState
    data class Loaded(val record: AdventureRecord) : AdventureLoadState
    data class UnsupportedVersion(
        val adventureId: String,
        val storedRevision: Long,
        val payloadFormatVersion: Int
    ) : AdventureLoadState
    data class Corrupt(
        val adventureId: String,
        val storedRevision: Long,
        val reason: String
    ) : AdventureLoadState
    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : AdventureLoadState
}

/**
 * Snapshot of an unsaved mutation retained for controlled, caller-triggered retry
 * after a transient persistence failure.
 */
data class PendingAdventureWrite(
    val adventureId: String,
    val expectedRevision: Long?,
    val expectedInstanceId: String?,
    val isReplacement: Boolean,
    val permanentState: AdventurePermanentState,
    val resumeState: AdventureResumeState,
    val lastError: String
)

sealed interface AdventureWriteResult {
    data class Committed(val record: AdventureRecord) : AdventureWriteResult
    data class RejectedStaleRevision(
        val expectedRevision: Long,
        val actualRevision: Long?
    ) : AdventureWriteResult
    data class RejectedInstanceMismatch(
        val expectedInstanceId: String,
        val actualInstanceId: String?
    ) : AdventureWriteResult
    data class RejectedUnsupportedVersion(val payloadFormatVersion: Int) : AdventureWriteResult
    data class RejectedInvalidData(val reason: String) : AdventureWriteResult
    data class FailedRetained(
        val pending: PendingAdventureWrite,
        val reason: String,
        val cause: Throwable? = null
    ) : AdventureWriteResult
}

interface AdventureRepository {
    val pendingWrite: StateFlow<PendingAdventureWrite?>

    fun observeAdventure(adventureId: String = PRIMARY_ADVENTURE_ID): Flow<AdventureLoadState>
    suspend fun loadAdventure(adventureId: String = PRIMARY_ADVENTURE_ID): AdventureLoadState

    /**
     * Inserts a new local adventure only when no record exists for [adventureId].
     * Never overwrites existing, corrupt, or unsupported-version records.
     */
    suspend fun createInitialAdventure(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String = PRIMARY_ADVENTURE_ID
    ): AdventureWriteResult

    /**
     * Atomically updates an existing adventure if and only if both [expectedRevision]
     * and [expectedInstanceId] match the current persisted record.
     */
    suspend fun saveAdventure(
        expectedRevision: Long,
        expectedInstanceId: String,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String = PRIMARY_ADVENTURE_ID
    ): AdventureWriteResult

    /**
     * Atomically replaces an adventure with a fresh instance identity and strictly
     * higher monotonic revision so delayed pre-reset writes cannot resurrect old state.
     * Refuses to overwrite unsupported future payload versions.
     */
    suspend fun replaceAdventure(
        expectedRevision: Long?,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String = PRIMARY_ADVENTURE_ID
    ): AdventureWriteResult

    /**
     * Attempts one controlled retry of the retained unsaved mutation, if present.
     * Never loops continuously.
     */
    suspend fun retryPendingWrite(): AdventureWriteResult?

    fun clearPendingWrite()

    companion object {
        const val PRIMARY_ADVENTURE_ID: String = "primary_adventure"
    }
}

fun interface AdventureTransactionRunner {
    suspend fun run(block: suspend () -> AdventureWriteResult): AdventureWriteResult
}

/**
 * Single serialized Room repository for the independent local adventure record.
 *
 * Guarantees:
 * - All DB work runs off the main/rendering thread on [ioDispatcher].
 * - Writes serialize through one [Mutex] and commit atomically via [transactionRunner].
 * - Compare-and-swap on monotonic `saveRevision` + instance ID rejects stale or pre-reset writes.
 * - Encoding and validation run before opening the write transaction, preserving prior valid data.
 * - Unsupported payload versions are never overwritten automatically.
 * - Transient failures retain the single latest pending write for explicit retry.
 */
class RoomAdventureRepository(
    private val dao: AdventureDao,
    private val transactionRunner: AdventureTransactionRunner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val instanceIdGenerator: () -> String = { UUID.randomUUID().toString() }
) : AdventureRepository {

    constructor(
        database: VeiledCompassDatabase,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clockMs: () -> Long = { System.currentTimeMillis() },
        instanceIdGenerator: () -> String = { UUID.randomUUID().toString() }
    ) : this(
        dao = database.adventureDao(),
        transactionRunner = AdventureTransactionRunner { block -> database.withTransaction { block() } },
        ioDispatcher = ioDispatcher,
        clockMs = clockMs,
        instanceIdGenerator = instanceIdGenerator
    )

    private val writeMutex = Mutex()
    private val highestCommittedRevisionById = mutableMapOf<String, Long>()
    private val revisionLock = Any()

    private val _pendingWrite = MutableStateFlow<PendingAdventureWrite?>(null)
    override val pendingWrite: StateFlow<PendingAdventureWrite?> = _pendingWrite.asStateFlow()

    override fun observeAdventure(adventureId: String): Flow<AdventureLoadState> {
        val safeId = try {
            AdventureValidation.requireSafeId(adventureId, "adventureId")
        } catch (e: IllegalArgumentException) {
            return MutableStateFlow<AdventureLoadState>(
                AdventureLoadState.Error(e.message ?: "Invalid adventureId.", e)
            )
        }
        return dao.observeAdventure(safeId)
            .map { entity -> decodeEntity(entity) }
            .filter { state -> !isStaleObservation(safeId, state) }
            .flowOn(ioDispatcher)
    }

    override suspend fun loadAdventure(adventureId: String): AdventureLoadState =
        withContext(ioDispatcher) {
            val safeId = try {
                AdventureValidation.requireSafeId(adventureId, "adventureId")
            } catch (e: IllegalArgumentException) {
                return@withContext AdventureLoadState.Error(e.message ?: "Invalid adventureId.", e)
            }
            try {
                val state = decodeEntity(dao.getAdventure(safeId))
                recordObservedRevision(safeId, state)
                state
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AdventureLoadState.Error(e.localizedMessage ?: "Failed to load local adventure.", e)
            }
        }

    override suspend fun createInitialAdventure(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult = withContext(ioDispatcher) {
        writeMutex.withLock {
            val safeId = validateAdventureId(adventureId)
                ?: return@withLock AdventureWriteResult.RejectedInvalidData(
                    "Invalid or debug adventureId '$adventureId'."
                )
            val newInstanceId = instanceIdGenerator()
            val encoded = encodePayload(permanentState, resumeState, newInstanceId).getOrElse { error ->
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    error.message ?: "Adventure payload validation failed."
                )
            }

            executePending(
                safeId = safeId,
                expectedRevision = null,
                expectedInstanceId = null,
                isReplacement = false,
                permanentState = permanentState,
                resumeState = resumeState,
                encoded = encoded,
                newInstanceId = newInstanceId,
                requireAbsent = true
            )
        }
    }

    override suspend fun saveAdventure(
        expectedRevision: Long,
        expectedInstanceId: String,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult = withContext(ioDispatcher) {
        writeMutex.withLock {
            val safeId = validateAdventureId(adventureId)
                ?: return@withLock AdventureWriteResult.RejectedInvalidData(
                    "Invalid or debug adventureId '$adventureId'."
                )
            if (expectedRevision < 1L) {
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    "expectedRevision must be >= 1 (was $expectedRevision)."
                )
            }
            val safeInstanceId = try {
                AdventureValidation.requireSafeId(expectedInstanceId, "expectedInstanceId")
            } catch (e: IllegalArgumentException) {
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    e.message ?: "Invalid expectedInstanceId."
                )
            }
            val encoded = encodePayload(permanentState, resumeState, safeInstanceId).getOrElse { error ->
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    error.message ?: "Adventure payload validation failed."
                )
            }

            executePending(
                safeId = safeId,
                expectedRevision = expectedRevision,
                expectedInstanceId = safeInstanceId,
                isReplacement = false,
                permanentState = permanentState,
                resumeState = resumeState,
                encoded = encoded,
                newInstanceId = safeInstanceId,
                requireAbsent = false
            )
        }
    }

    override suspend fun replaceAdventure(
        expectedRevision: Long?,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        adventureId: String
    ): AdventureWriteResult = withContext(ioDispatcher) {
        writeMutex.withLock {
            val safeId = validateAdventureId(adventureId)
                ?: return@withLock AdventureWriteResult.RejectedInvalidData(
                    "Invalid or debug adventureId '$adventureId'."
                )
            if (expectedRevision != null && expectedRevision < 1L) {
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    "expectedRevision must be null or >= 1 (was $expectedRevision)."
                )
            }
            val newInstanceId = instanceIdGenerator()
            val encoded = encodePayload(permanentState, resumeState, newInstanceId).getOrElse { error ->
                return@withLock AdventureWriteResult.RejectedInvalidData(
                    error.message ?: "Adventure payload validation failed."
                )
            }

            executePending(
                safeId = safeId,
                expectedRevision = expectedRevision,
                expectedInstanceId = null,
                isReplacement = true,
                permanentState = permanentState,
                resumeState = resumeState,
                encoded = encoded,
                newInstanceId = newInstanceId,
                requireAbsent = false
            )
        }
    }

    override suspend fun retryPendingWrite(): AdventureWriteResult? {
        val pending = _pendingWrite.value ?: return null
        val result = when {
            pending.isReplacement -> replaceAdventure(
                expectedRevision = pending.expectedRevision,
                permanentState = pending.permanentState,
                resumeState = pending.resumeState,
                adventureId = pending.adventureId
            )
            pending.expectedRevision == null -> createInitialAdventure(
                permanentState = pending.permanentState,
                resumeState = pending.resumeState,
                adventureId = pending.adventureId
            )
            pending.expectedInstanceId != null -> saveAdventure(
                expectedRevision = pending.expectedRevision,
                expectedInstanceId = pending.expectedInstanceId,
                permanentState = pending.permanentState,
                resumeState = pending.resumeState,
                adventureId = pending.adventureId
            )
            else -> null
        }
        if (result is AdventureWriteResult.RejectedStaleRevision ||
            result is AdventureWriteResult.RejectedInstanceMismatch
        ) {
            if (_pendingWrite.value === pending) {
                _pendingWrite.value = null
            }
        }
        return result
    }

    override fun clearPendingWrite() {
        _pendingWrite.value = null
    }

    private suspend fun executePending(
        safeId: String,
        expectedRevision: Long?,
        expectedInstanceId: String?,
        isReplacement: Boolean,
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        encoded: EncodedPayload,
        newInstanceId: String,
        requireAbsent: Boolean
    ): AdventureWriteResult {
        val nowMs = clockMs()
        return try {
            val result = transactionRunner.run {
                val existing = dao.getAdventure(safeId)

                if (existing != null && !AdventureJsonCodec.isSupportedFormatVersion(existing.payloadFormatVersion)) {
                    return@run AdventureWriteResult.RejectedUnsupportedVersion(existing.payloadFormatVersion)
                }

                if (requireAbsent) {
                    if (existing != null) {
                        return@run AdventureWriteResult.RejectedStaleRevision(
                            expectedRevision = 0L,
                            actualRevision = existing.saveRevision
                        )
                    }
                    val entity = AdventureEntity(
                        adventureId = safeId,
                        saveRevision = 1L,
                        payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                        permanentStateJson = encoded.permanentJson,
                        resumeStateJson = encoded.resumeJson,
                        updatedAtMs = nowMs
                    )
                    dao.insertAdventure(entity)
                    return@run AdventureWriteResult.Committed(
                        AdventureRecord(
                            adventureId = safeId,
                            saveRevision = 1L,
                            payloadFormatVersion = entity.payloadFormatVersion,
                            instanceId = newInstanceId,
                            permanentState = permanentState,
                            resumeState = resumeState,
                            updatedAtMs = nowMs
                        )
                    )
                }

                if (isReplacement) {
                    if (existing == null) {
                        if (expectedRevision != null) {
                            return@run AdventureWriteResult.RejectedStaleRevision(
                                expectedRevision = expectedRevision,
                                actualRevision = null
                            )
                        }
                        val entity = AdventureEntity(
                            adventureId = safeId,
                            saveRevision = 1L,
                            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                            permanentStateJson = encoded.permanentJson,
                            resumeStateJson = encoded.resumeJson,
                            updatedAtMs = nowMs
                        )
                        dao.insertAdventure(entity)
                        return@run AdventureWriteResult.Committed(
                            AdventureRecord(
                                adventureId = safeId,
                                saveRevision = 1L,
                                payloadFormatVersion = entity.payloadFormatVersion,
                                instanceId = newInstanceId,
                                permanentState = permanentState,
                                resumeState = resumeState,
                                updatedAtMs = nowMs
                            )
                        )
                    }
                    val targetExpected = expectedRevision ?: return@run AdventureWriteResult.RejectedStaleRevision(
                        expectedRevision = 0L,
                        actualRevision = existing.saveRevision
                    )
                    if (existing.saveRevision != targetExpected) {
                        return@run AdventureWriteResult.RejectedStaleRevision(
                            expectedRevision = targetExpected,
                            actualRevision = existing.saveRevision
                        )
                    }
                    val nextRevision = existing.saveRevision + 1L
                    val updated = dao.compareAndSwapAdventure(
                        adventureId = safeId,
                        expectedRevision = existing.saveRevision,
                        newRevision = nextRevision,
                        payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                        permanentStateJson = encoded.permanentJson,
                        resumeStateJson = encoded.resumeJson,
                        updatedAtMs = nowMs
                    )
                    if (updated != 1) {
                        return@run AdventureWriteResult.RejectedStaleRevision(
                            expectedRevision = existing.saveRevision,
                            actualRevision = dao.getAdventure(safeId)?.saveRevision
                        )
                    }
                    return@run AdventureWriteResult.Committed(
                        AdventureRecord(
                            adventureId = safeId,
                            saveRevision = nextRevision,
                            payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                            instanceId = newInstanceId,
                            permanentState = permanentState,
                            resumeState = resumeState,
                            updatedAtMs = nowMs
                        )
                    )
                }

                // Normal save update: must match both revision and instanceId, and never resurrect missing rows.
                val requiredRevision = expectedRevision ?: return@run AdventureWriteResult.RejectedInvalidData(
                    "expectedRevision is required for saveAdventure."
                )
                if (existing == null) {
                    return@run AdventureWriteResult.RejectedStaleRevision(
                        expectedRevision = requiredRevision,
                        actualRevision = null
                    )
                }
                if (existing.saveRevision != requiredRevision) {
                    return@run AdventureWriteResult.RejectedStaleRevision(
                        expectedRevision = requiredRevision,
                        actualRevision = existing.saveRevision
                    )
                }
                when (val existingPerm = AdventureJsonCodec.decodePermanent(
                    existing.permanentStateJson,
                    existing.payloadFormatVersion
                )) {
                    is AdventureDecodeResult.UnsupportedVersion ->
                        return@run AdventureWriteResult.RejectedUnsupportedVersion(existingPerm.foundVersion)
                    is AdventureDecodeResult.Invalid ->
                        return@run AdventureWriteResult.RejectedInvalidData(
                            "Existing stored payload is invalid and preserved: ${existingPerm.reason}"
                        )
                    is AdventureDecodeResult.Success -> {
                        if (existingPerm.value.instanceId != expectedInstanceId) {
                            return@run AdventureWriteResult.RejectedInstanceMismatch(
                                expectedInstanceId = expectedInstanceId.orEmpty(),
                                actualInstanceId = existingPerm.value.instanceId
                            )
                        }
                    }
                }
                val nextRevision = existing.saveRevision + 1L
                val updated = dao.compareAndSwapAdventure(
                    adventureId = safeId,
                    expectedRevision = existing.saveRevision,
                    newRevision = nextRevision,
                    payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                    permanentStateJson = encoded.permanentJson,
                    resumeStateJson = encoded.resumeJson,
                    updatedAtMs = nowMs
                )
                if (updated != 1) {
                    return@run AdventureWriteResult.RejectedStaleRevision(
                        expectedRevision = existing.saveRevision,
                        actualRevision = dao.getAdventure(safeId)?.saveRevision
                    )
                }
                AdventureWriteResult.Committed(
                    AdventureRecord(
                        adventureId = safeId,
                        saveRevision = nextRevision,
                        payloadFormatVersion = AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION,
                        instanceId = newInstanceId,
                        permanentState = permanentState,
                        resumeState = resumeState,
                        updatedAtMs = nowMs
                    )
                )
            }

            if (result is AdventureWriteResult.Committed) {
                synchronized(revisionLock) {
                    val prev = highestCommittedRevisionById[safeId] ?: 0L
                    if (result.record.saveRevision > prev) {
                        highestCommittedRevisionById[safeId] = result.record.saveRevision
                    }
                }
                _pendingWrite.value = null
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = e.localizedMessage ?: "Local adventure save failed."
            val pending = PendingAdventureWrite(
                adventureId = safeId,
                expectedRevision = expectedRevision,
                expectedInstanceId = expectedInstanceId,
                isReplacement = isReplacement,
                permanentState = permanentState,
                resumeState = resumeState,
                lastError = reason
            )
            _pendingWrite.value = pending
            AdventureWriteResult.FailedRetained(pending = pending, reason = reason, cause = e)
        }
    }

    private fun decodeEntity(entity: AdventureEntity?): AdventureLoadState {
        if (entity == null) return AdventureLoadState.Empty
        if (!AdventureJsonCodec.isSupportedFormatVersion(entity.payloadFormatVersion)) {
            return AdventureLoadState.UnsupportedVersion(
                adventureId = entity.adventureId,
                storedRevision = entity.saveRevision,
                payloadFormatVersion = entity.payloadFormatVersion
            )
        }
        val permanent = when (val decoded = AdventureJsonCodec.decodePermanent(
            entity.permanentStateJson,
            entity.payloadFormatVersion
        )) {
            is AdventureDecodeResult.UnsupportedVersion ->
                return AdventureLoadState.UnsupportedVersion(
                    adventureId = entity.adventureId,
                    storedRevision = entity.saveRevision,
                    payloadFormatVersion = decoded.foundVersion
                )
            is AdventureDecodeResult.Invalid ->
                return AdventureLoadState.Corrupt(
                    adventureId = entity.adventureId,
                    storedRevision = entity.saveRevision,
                    reason = decoded.reason
                )
            is AdventureDecodeResult.Success -> decoded.value
        }
        val resume = when (val decoded = AdventureJsonCodec.decodeResume(
            entity.resumeStateJson,
            entity.payloadFormatVersion
        )) {
            is AdventureDecodeResult.UnsupportedVersion ->
                return AdventureLoadState.UnsupportedVersion(
                    adventureId = entity.adventureId,
                    storedRevision = entity.saveRevision,
                    payloadFormatVersion = decoded.foundVersion
                )
            is AdventureDecodeResult.Invalid ->
                return AdventureLoadState.Corrupt(
                    adventureId = entity.adventureId,
                    storedRevision = entity.saveRevision,
                    reason = decoded.reason
                )
            is AdventureDecodeResult.Success -> decoded.value
        }
        return AdventureLoadState.Loaded(
            AdventureRecord(
                adventureId = entity.adventureId,
                saveRevision = entity.saveRevision,
                payloadFormatVersion = entity.payloadFormatVersion,
                instanceId = permanent.instanceId,
                permanentState = permanent.state,
                resumeState = resume,
                updatedAtMs = entity.updatedAtMs
            )
        )
    }

    private fun isStaleObservation(adventureId: String, state: AdventureLoadState): Boolean {
        val observedRevision = when (state) {
            is AdventureLoadState.Loaded -> state.record.saveRevision
            is AdventureLoadState.UnsupportedVersion -> state.storedRevision
            is AdventureLoadState.Corrupt -> state.storedRevision
            AdventureLoadState.Empty -> 0L
            is AdventureLoadState.Error -> return false
        }
        synchronized(revisionLock) {
            val highest = highestCommittedRevisionById[adventureId] ?: 0L
            if (observedRevision < highest) return true
            if (observedRevision > highest) {
                highestCommittedRevisionById[adventureId] = observedRevision
            }
        }
        return false
    }

    private fun recordObservedRevision(adventureId: String, state: AdventureLoadState) {
        val observedRevision = when (state) {
            is AdventureLoadState.Loaded -> state.record.saveRevision
            is AdventureLoadState.UnsupportedVersion -> state.storedRevision
            is AdventureLoadState.Corrupt -> state.storedRevision
            else -> return
        }
        synchronized(revisionLock) {
            val highest = highestCommittedRevisionById[adventureId] ?: 0L
            if (observedRevision > highest) {
                highestCommittedRevisionById[adventureId] = observedRevision
            }
        }
    }

    private fun validateAdventureId(adventureId: String): String? = try {
        AdventureValidation.requireSafeId(adventureId, "adventureId")
    } catch (_: IllegalArgumentException) {
        null
    }

    private data class EncodedPayload(val permanentJson: String, val resumeJson: String)

    private fun encodePayload(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState,
        instanceId: String
    ): Result<EncodedPayload> = try {
        Result.success(
            EncodedPayload(
                permanentJson = AdventureJsonCodec.encodePermanent(permanentState, instanceId),
                resumeJson = AdventureJsonCodec.encodeResume(resumeState)
            )
        )
    } catch (e: Exception) {
        Result.failure(e)
    }
}
