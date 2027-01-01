package com.example.data

import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentSlot
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.CharacterTrainingPolicy
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.PermanentCharacterStats
import com.example.game.progression.ProgressionTrack
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.util.Collections
import java.util.Locale

/**
 * Persisted permanent level-up stat baseline in exact integer hundredths.
 * Derived fields (`growthPercent`, `maxHpWhole`) are recalculated via [CharacterStatsCalculator]
 * rather than duplicated on disk.
 */
data class SavedLevelUpSnapshot(
    val characterLevel: Int,
    val maxHpHundredths: Long,
    val defenseHundredths: Long,
    val closeAttackHundredths: Long,
    val farAttackHundredths: Long
) {
    init {
        require(characterLevel in ExperienceCurve.MIN_LEVEL..ExperienceCurve.MAX_LEVEL) {
            "characterLevel must be in ${ExperienceCurve.MIN_LEVEL}..${ExperienceCurve.MAX_LEVEL} (was $characterLevel)."
        }
        require(maxHpHundredths >= 0L) { "maxHpHundredths must be non-negative (was $maxHpHundredths)." }
        require(defenseHundredths >= 0L) { "defenseHundredths must be non-negative (was $defenseHundredths)." }
        require(closeAttackHundredths >= 0L) {
            "closeAttackHundredths must be non-negative (was $closeAttackHundredths)."
        }
        require(farAttackHundredths >= 0L) { "farAttackHundredths must be non-negative (was $farAttackHundredths)." }
    }

    fun toDomain(): CharacterLevelUpSnapshot = CharacterLevelUpSnapshot.fromStats(
        PermanentCharacterStats(
            characterLevel = characterLevel,
            growthPercent = CharacterStatsCalculator.growthPercentForLevel(characterLevel),
            maxHpHundredths = maxHpHundredths,
            defenseHundredths = defenseHundredths,
            closeAttackHundredths = closeAttackHundredths,
            farAttackHundredths = farAttackHundredths
        )
    )

    companion object {
        fun fromDomain(snapshot: CharacterLevelUpSnapshot): SavedLevelUpSnapshot = SavedLevelUpSnapshot(
            characterLevel = snapshot.characterLevel,
            maxHpHundredths = snapshot.maxHpHundredths,
            defenseHundredths = snapshot.defenseHundredths,
            closeAttackHundredths = snapshot.closeAttackHundredths,
            farAttackHundredths = snapshot.farAttackHundredths
        )

        fun initial(): SavedLevelUpSnapshot = fromDomain(
            CharacterLevelUpSnapshot.fromStats(
                CharacterStatsCalculator.calculate(characterLevel = ExperienceCurve.CHARACTER_START_LEVEL)
            )
        )
    }
}

/**
 * Exact monster-earned raw training point counters.
 * Completed ranks and partial progress are always derived by [CharacterTraining].
 */
data class SavedTrainingCounters(
    val maxHpPoints: Long = 0L,
    val defensePoints: Long = 0L,
    val closeAttackPoints: Long = 0L,
    val farAttackPoints: Long = 0L
) {
    fun toDomain(policy: CharacterTrainingPolicy = CharacterTrainingPolicy.DEFAULT): CharacterTraining =
        CharacterTraining.restore(
            maxHpPoints = maxHpPoints,
            defensePoints = defensePoints,
            closeAttackPoints = closeAttackPoints,
            farAttackPoints = farAttackPoints,
            policy = policy
        )

    companion object {
        val EMPTY = SavedTrainingCounters()

        fun fromDomain(training: CharacterTraining): SavedTrainingCounters = SavedTrainingCounters(
            maxHpPoints = training.maxHpPoints,
            defensePoints = training.defensePoints,
            closeAttackPoints = training.closeAttackPoints,
            farAttackPoints = training.farAttackPoints
        )
    }
}

/**
 * Persistent progression for one element identity.
 * Derived level/mastery values are recomputed from [xpUnits] via [ProgressionTrack].
 */
data class SavedElementProgress(
    val element: ElementType,
    val acquired: Boolean,
    val xpUnits: Long,
    val unlockedAbilityIds: Set<String> = emptySet()
) {
    init {
        require(xpUnits in 0L..ExperienceCurve.MAX_XP_UNITS) {
            "xpUnits for ${element.name} must be in 0..${ExperienceCurve.MAX_XP_UNITS} (was $xpUnits)."
        }
        if (!acquired) {
            require(xpUnits == 0L) {
                "Unacquired element ${element.name} cannot store non-zero xpUnits ($xpUnits)."
            }
            require(unlockedAbilityIds.isEmpty()) {
                "Unacquired element ${element.name} cannot store unlocked abilities."
            }
        }
        unlockedAbilityIds.forEach { abilityId ->
            AdventureValidation.requireSafeId(abilityId, "unlockedAbilityId")
        }
    }
}

/**
 * Persistent collected charm identity with optional enhancement identity.
 */
data class SavedCharmRecord(
    val charmId: String,
    val enhancementId: String? = null
) {
    init {
        AdventureValidation.requireSafeId(charmId, "charmId")
        if (enhancementId != null) {
            AdventureValidation.requireSafeId(enhancementId, "enhancementId")
        }
    }
}

/**
 * Permanent state for one independent local adventure.
 * Excludes derived combat statistics, transient combat state, affinity, and cosmetic hood state.
 */
data class AdventurePermanentState(
    val heroName: String = DEFAULT_HERO_NAME,
    val activePlaytimeMs: Long = 0L,
    val characterXpUnits: Long = 0L,
    val actualHp: Long,
    val levelUpSnapshot: SavedLevelUpSnapshot = SavedLevelUpSnapshot.initial(),
    val training: SavedTrainingCounters = SavedTrainingCounters.EMPTY,
    val elements: List<SavedElementProgress> = listOf(
        SavedElementProgress(
            element = ElementType.NEUTRAL,
            acquired = true,
            xpUnits = ExperienceCurve.thresholdUnits(ExperienceCurve.ELEMENT_START_LEVEL)
        )
    ),
    val combatLoadout: CombatLoadout = CombatLoadout.initial(),
    val equipmentLoadout: EquipmentLoadout = EquipmentLoadout(),
    val collectedCharms: List<SavedCharmRecord> = emptyList(),
    val permanentVictoryIds: Set<String> = emptySet(),
    val progressionIds: Set<String> = emptySet(),
    val carriedAes: Long = STARTING_CARRIED_AES,
    val storedAes: Long = 0L,
    val naniDefeatSupplyEligible: Boolean = false,
    val resolvedDefeatEventIds: Set<String> = emptySet(),
    val completedPuzzleIds: Set<String> = emptySet(),
    val revealedRewardIds: Set<String> = emptySet(),
    val collectedRewardIds: Set<String> = emptySet(),
    val rewardRemainingAesById: Map<String, Long> = emptyMap()
) {
    fun characterTrack(): ProgressionTrack = ProgressionTrack.restore(characterXpUnits)

    companion object {
        const val DEFAULT_HERO_NAME: String = "Wanderer"
        const val MAX_HERO_NAME_LENGTH: Int = 30
        const val STARTING_CARRIED_AES: Long = 5L

        fun fresh(heroName: String = DEFAULT_HERO_NAME): AdventurePermanentState {
            val snapshot = SavedLevelUpSnapshot.initial()
            val cleanName = AdventureValidation.normalizeHeroName(heroName)
            return AdventurePermanentState(
                heroName = cleanName,
                activePlaytimeMs = 0L,
                characterXpUnits = ExperienceCurve.thresholdUnits(ExperienceCurve.CHARACTER_START_LEVEL),
                actualHp = snapshot.toDomain().maxHpWhole,
                levelUpSnapshot = snapshot,
                training = SavedTrainingCounters.EMPTY,
                elements = listOf(
                    SavedElementProgress(
                        element = ElementType.NEUTRAL,
                        acquired = true,
                        xpUnits = ExperienceCurve.thresholdUnits(ExperienceCurve.ELEMENT_START_LEVEL)
                    )
                ),
                combatLoadout = CombatLoadout.initial(),
                equipmentLoadout = EquipmentLoadout(),
                collectedCharms = emptyList(),
                permanentVictoryIds = emptySet(),
                progressionIds = emptySet(),
                carriedAes = STARTING_CARRIED_AES,
                storedAes = 0L,
                naniDefeatSupplyEligible = false,
                resolvedDefeatEventIds = emptySet()
            )
        }
    }
}

/**
 * Compact room/visit resume state stored independently from exact resume policies.
 * Excludes projectile trajectories, animation frames, temporary combat simulation, and puzzle physics.
 */
data class AdventureResumeState(
    val dungeonId: String? = null,
    val sectionId: String? = null,
    val roomId: String,
    val entranceId: String? = null,
    val visitId: String,
    val defeatedEnemyPlacementIds: Set<String> = emptySet(),
    val checkpointId: String? = null
)

/**
 * Validated, revisioned local adventure record.
 */
data class AdventureRecord(
    val adventureId: String,
    val saveRevision: Long,
    val payloadFormatVersion: Int,
    val instanceId: String,
    val permanentState: AdventurePermanentState,
    val resumeState: AdventureResumeState,
    val updatedAtMs: Long
)

/**
 * Explicit validation and debug-boundary isolation rules for adventure persistence.
 */
object AdventureValidation {
    private val FORBIDDEN_DEBUG_PREFIXES = listOf("DEBUG_", "SYNTHETIC_")

    fun isForbiddenDebugId(id: String): Boolean {
        val normalized = id.trim().uppercase(Locale.ROOT)
        return FORBIDDEN_DEBUG_PREFIXES.any { normalized.startsWith(it) }
    }

    fun normalizeHeroName(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "heroName must not be blank." }
        require(trimmed.length <= AdventurePermanentState.MAX_HERO_NAME_LENGTH) {
            "heroName exceeds ${AdventurePermanentState.MAX_HERO_NAME_LENGTH} characters."
        }
        require(!isForbiddenDebugId(trimmed)) { "heroName cannot use debug/synthetic identifier '$trimmed'." }
        return trimmed
    }

    fun requireSafeId(value: String, fieldName: String): String {
        require(value.isNotBlank()) { "$fieldName must not be blank." }
        require(value == value.trim()) { "$fieldName must not have leading/trailing whitespace: '$value'." }
        require(!isForbiddenDebugId(value)) {
            "Debug or synthetic identifier '$value' is rejected in $fieldName."
        }
        return value
    }

    fun requireOptionalSafeId(value: String?, fieldName: String): String? =
        if (value == null) null else requireSafeId(value, fieldName)

    fun validatePermanent(state: AdventurePermanentState) {
        normalizeHeroName(state.heroName)
        require(state.activePlaytimeMs >= 0L) {
            "activePlaytimeMs must be non-negative (was ${state.activePlaytimeMs})."
        }
        require(state.characterXpUnits in 0L..ExperienceCurve.MAX_XP_UNITS) {
            "characterXpUnits must be in 0..${ExperienceCurve.MAX_XP_UNITS} (was ${state.characterXpUnits})."
        }
        require(state.actualHp >= 0L) {
            "actualHp must be non-negative (was ${state.actualHp})."
        }
        // Validates snapshot bounds and training policy invariants without clamping/mutating.
        state.levelUpSnapshot.toDomain()
        state.training.toDomain()

        val seenElements = mutableSetOf<ElementType>()
        state.elements.forEach { entry ->
            require(seenElements.add(entry.element)) {
                "Duplicate element entry for ${entry.element.name}."
            }
        }
        val acquiredByElement = state.elements.associateBy { it.element }
        state.combatLoadout.learnedElements.forEach { learned ->
            val progress = acquiredByElement[learned]
            require(progress?.acquired == true) {
                "CombatLoadout learned element ${learned.name} must be marked acquired in elements."
            }
        }

        state.equipmentLoadout.ownedIds.forEach { itemId ->
            requireSafeId(itemId, "equipment.ownedId")
        }
        state.equipmentLoadout.equippedBySlot.forEach { (slot, itemId) ->
            requireSafeId(itemId, "equipment.equipped[$slot]")
            require(itemId in state.equipmentLoadout.ownedIds) {
                "Equipped item '$itemId' in slot $slot must be owned."
            }
        }

        val seenCharms = mutableSetOf<String>()
        state.collectedCharms.forEach { charm ->
            require(seenCharms.add(charm.charmId)) {
                "Duplicate charmId '${charm.charmId}'."
            }
        }

        state.permanentVictoryIds.forEach { requireSafeId(it, "permanentVictoryId") }
        state.progressionIds.forEach { requireSafeId(it, "progressionId") }
        require(state.carriedAes >= 0L) { "carriedAes must be non-negative (was ${state.carriedAes})." }
        require(state.storedAes >= 0L) { "storedAes must be non-negative (was ${state.storedAes})." }
        state.resolvedDefeatEventIds.forEach { requireSafeId(it, "resolvedDefeatEventId") }
        state.completedPuzzleIds.forEach { requireSafeId(it, "completedPuzzleId") }
        state.revealedRewardIds.forEach { requireSafeId(it, "revealedRewardId") }
        state.collectedRewardIds.forEach { requireSafeId(it, "collectedRewardId") }
        state.rewardRemainingAesById.forEach { (rewardId, remaining) ->
            requireSafeId(rewardId, "rewardRemainingAesById.key")
            require(remaining >= 0L) {
                "rewardRemainingAesById['$rewardId'] must be non-negative (was $remaining)."
            }
        }
    }

    fun validateResume(state: AdventureResumeState) {
        requireOptionalSafeId(state.dungeonId, "resume.dungeonId")
        requireOptionalSafeId(state.sectionId, "resume.sectionId")
        requireSafeId(state.roomId, "resume.roomId")
        requireOptionalSafeId(state.entranceId, "resume.entranceId")
        requireSafeId(state.visitId, "resume.visitId")
        requireOptionalSafeId(state.checkpointId, "resume.checkpointId")
        state.defeatedEnemyPlacementIds.forEach {
            requireSafeId(it, "resume.defeatedEnemyPlacementId")
        }
    }
}

sealed interface AdventureDecodeResult<out T> {
    data class Success<T>(val value: T) : AdventureDecodeResult<T>
    data class UnsupportedVersion(val foundVersion: Int) : AdventureDecodeResult<Nothing>
    data class Invalid(val reason: String, val cause: Throwable? = null) : AdventureDecodeResult<Nothing>
}

data class DecodedPermanentPayload(
    val formatVersion: Int,
    val instanceId: String,
    val state: AdventurePermanentState
)

/**
 * Pure-Kotlin Moshi DTOs with explicit format versioning and additive extension room
 * for future inventory, economy, remaining reward quantities, and defeat resolution.
 */
internal data class PermanentStatePayloadDto(
    val formatVersion: Int? = null,
    val instanceId: String? = null,
    val heroName: String? = null,
    val activePlaytimeMs: Long? = null,
    val characterXpUnits: Long? = null,
    val actualHp: Long? = null,
    val levelUpSnapshot: LevelUpSnapshotDto? = null,
    val training: TrainingCountersDto? = null,
    val elements: List<ElementProgressDto>? = null,
    val combatLoadout: CombatLoadoutDto? = null,
    val equipmentLoadout: EquipmentLoadoutDto? = null,
    val collectedCharms: List<CharmRecordDto>? = null,
    val permanentVictoryIds: List<String>? = null,
    val progressionIds: List<String>? = null,
    val carriedAes: Long? = null,
    val storedAes: Long? = null,
    val naniDefeatSupplyEligible: Boolean? = null,
    val resolvedDefeatEventIds: List<String>? = null,
    val completedPuzzleIds: List<String>? = null,
    val revealedRewardIds: List<String>? = null,
    val collectedRewardIds: List<String>? = null,
    val rewardRemainingAesById: Map<String, Long>? = null
)

internal data class LevelUpSnapshotDto(
    val characterLevel: Int? = null,
    val maxHpHundredths: Long? = null,
    val defenseHundredths: Long? = null,
    val closeAttackHundredths: Long? = null,
    val farAttackHundredths: Long? = null
)

internal data class TrainingCountersDto(
    val maxHpPoints: Long? = null,
    val defensePoints: Long? = null,
    val closeAttackPoints: Long? = null,
    val farAttackPoints: Long? = null
)

internal data class ElementProgressDto(
    val element: String? = null,
    val acquired: Boolean? = null,
    val xpUnits: Long? = null,
    val unlockedAbilityIds: List<String>? = null
)

internal data class CombatLoadoutDto(
    val learnedElements: List<String>? = null,
    val unlockedSlots: List<String>? = null,
    val equippedBySlot: Map<String, String>? = null
)

internal data class EquipmentLoadoutDto(
    val ownedIds: List<String>? = null,
    val equippedBySlot: Map<String, String>? = null
)

internal data class CharmRecordDto(
    val charmId: String? = null,
    val enhancementId: String? = null
)

internal data class ResumeStatePayloadDto(
    val formatVersion: Int? = null,
    val dungeonId: String? = null,
    val sectionId: String? = null,
    val roomId: String? = null,
    val entranceId: String? = null,
    val visitId: String? = null,
    val defeatedEnemyPlacementIds: List<String>? = null,
    val checkpointId: String? = null
)

/**
 * Validating Moshi codec for local adventure persistence payloads.
 * Uses existing `moshi-kotlin` without introducing new dependencies.
 */
object AdventureJsonCodec {
    const val CURRENT_PAYLOAD_FORMAT_VERSION: Int = 1
    const val MIN_SUPPORTED_FORMAT_VERSION: Int = 1

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val permanentAdapter = moshi.adapter(PermanentStatePayloadDto::class.java)
    private val resumeAdapter = moshi.adapter(ResumeStatePayloadDto::class.java)

    fun isSupportedFormatVersion(version: Int): Boolean =
        version in MIN_SUPPORTED_FORMAT_VERSION..CURRENT_PAYLOAD_FORMAT_VERSION

    fun encodePermanent(
        state: AdventurePermanentState,
        instanceId: String,
        formatVersion: Int = CURRENT_PAYLOAD_FORMAT_VERSION
    ): String {
        require(isSupportedFormatVersion(formatVersion)) {
            "Unsupported payload format version: $formatVersion."
        }
        AdventureValidation.requireSafeId(instanceId, "instanceId")
        AdventureValidation.validatePermanent(state)

        val dto = PermanentStatePayloadDto(
            formatVersion = formatVersion,
            instanceId = instanceId,
            heroName = state.heroName,
            activePlaytimeMs = state.activePlaytimeMs,
            characterXpUnits = state.characterXpUnits,
            actualHp = state.actualHp,
            levelUpSnapshot = LevelUpSnapshotDto(
                characterLevel = state.levelUpSnapshot.characterLevel,
                maxHpHundredths = state.levelUpSnapshot.maxHpHundredths,
                defenseHundredths = state.levelUpSnapshot.defenseHundredths,
                closeAttackHundredths = state.levelUpSnapshot.closeAttackHundredths,
                farAttackHundredths = state.levelUpSnapshot.farAttackHundredths
            ),
            training = TrainingCountersDto(
                maxHpPoints = state.training.maxHpPoints,
                defensePoints = state.training.defensePoints,
                closeAttackPoints = state.training.closeAttackPoints,
                farAttackPoints = state.training.farAttackPoints
            ),
            elements = state.elements.map { element ->
                ElementProgressDto(
                    element = element.element.name,
                    acquired = element.acquired,
                    xpUnits = element.xpUnits,
                    unlockedAbilityIds = element.unlockedAbilityIds.sorted()
                )
            },
            combatLoadout = CombatLoadoutDto(
                learnedElements = state.combatLoadout.learnedElements.map { it.name },
                unlockedSlots = state.combatLoadout.unlockedSlots.map { it.name },
                equippedBySlot = state.combatLoadout.equippedBySlot.entries.associate { (slot, el) ->
                    slot.name to el.name
                }
            ),
            equipmentLoadout = EquipmentLoadoutDto(
                ownedIds = state.equipmentLoadout.ownedIds.sorted(),
                equippedBySlot = state.equipmentLoadout.equippedBySlot.entries.associate { (slot, id) ->
                    slot.name to id
                }
            ),
            collectedCharms = state.collectedCharms.map { charm ->
                CharmRecordDto(charmId = charm.charmId, enhancementId = charm.enhancementId)
            },
            permanentVictoryIds = state.permanentVictoryIds.sorted(),
            progressionIds = state.progressionIds.sorted(),
            carriedAes = state.carriedAes,
            storedAes = state.storedAes,
            naniDefeatSupplyEligible = state.naniDefeatSupplyEligible,
            resolvedDefeatEventIds = state.resolvedDefeatEventIds.toList(),
            completedPuzzleIds = state.completedPuzzleIds.takeIf { it.isNotEmpty() }?.sorted(),
            revealedRewardIds = state.revealedRewardIds.takeIf { it.isNotEmpty() }?.sorted(),
            collectedRewardIds = state.collectedRewardIds.takeIf { it.isNotEmpty() }?.sorted(),
            rewardRemainingAesById = state.rewardRemainingAesById.takeIf { it.isNotEmpty() }
                ?.toSortedMap()
        )
        return permanentAdapter.toJson(dto)
    }

    fun decodePermanent(
        json: String,
        rowFormatVersion: Int
    ): AdventureDecodeResult<DecodedPermanentPayload> {
        if (!isSupportedFormatVersion(rowFormatVersion)) {
            return AdventureDecodeResult.UnsupportedVersion(rowFormatVersion)
        }
        if (json.isBlank()) {
            return AdventureDecodeResult.Invalid("Permanent state JSON is blank.")
        }
        val dto = try {
            permanentAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            return AdventureDecodeResult.Invalid("Malformed permanent state JSON: ${e.message}", e)
        } catch (e: IOException) {
            return AdventureDecodeResult.Invalid("Unable to parse permanent state JSON: ${e.message}", e)
        } ?: return AdventureDecodeResult.Invalid("Permanent state JSON decoded to null.")

        val payloadVersion = dto.formatVersion
            ?: return AdventureDecodeResult.Invalid("Missing formatVersion in permanent state JSON.")
        if (!isSupportedFormatVersion(payloadVersion)) {
            return AdventureDecodeResult.UnsupportedVersion(payloadVersion)
        }
        if (payloadVersion != rowFormatVersion) {
            return AdventureDecodeResult.Invalid(
                "Permanent payload formatVersion ($payloadVersion) does not match row version ($rowFormatVersion)."
            )
        }

        return try {
            val instanceId = AdventureValidation.requireSafeId(
                dto.instanceId ?: throw IllegalArgumentException("Missing instanceId."),
                "instanceId"
            )
            val snapshotDto = dto.levelUpSnapshot
                ?: throw IllegalArgumentException("Missing levelUpSnapshot.")
            val trainingDto = dto.training
                ?: throw IllegalArgumentException("Missing training.")
            val loadoutDto = dto.combatLoadout
                ?: throw IllegalArgumentException("Missing combatLoadout.")
            val equipmentDto = dto.equipmentLoadout
                ?: throw IllegalArgumentException("Missing equipmentLoadout.")

            val elementsList = (dto.elements ?: throw IllegalArgumentException("Missing elements.")).map { entry ->
                val element = parseEnum<ElementType>(entry.element, "elements.element")
                val acquired = entry.acquired ?: throw IllegalArgumentException("Missing elements.acquired.")
                val xpUnits = entry.xpUnits ?: throw IllegalArgumentException("Missing elements.xpUnits.")
                val abilityList = entry.unlockedAbilityIds ?: emptyList()
                val abilitySet = LinkedHashSet<String>()
                abilityList.forEach { rawId ->
                    val validId = AdventureValidation.requireSafeId(rawId, "elements.unlockedAbilityIds")
                    require(abilitySet.add(validId)) { "Duplicate unlockedAbilityId '$validId'." }
                }
                SavedElementProgress(
                    element = element,
                    acquired = acquired,
                    xpUnits = xpUnits,
                    unlockedAbilityIds = Collections.unmodifiableSet(abilitySet)
                )
            }

            val combatLoadout = CombatLoadout.create(
                learnedElements = requireDistinctEnums<ElementType>(
                    loadoutDto.learnedElements ?: throw IllegalArgumentException("Missing combatLoadout.learnedElements."),
                    "combatLoadout.learnedElements"
                ),
                unlockedSlots = requireDistinctEnums<CombatSlot>(
                    loadoutDto.unlockedSlots ?: throw IllegalArgumentException("Missing combatLoadout.unlockedSlots."),
                    "combatLoadout.unlockedSlots"
                ),
                equippedBySlot = (loadoutDto.equippedBySlot ?: emptyMap()).entries.associate { (k, v) ->
                    parseEnum<CombatSlot>(k, "combatLoadout.equippedBySlot.key") to
                        parseEnum<ElementType>(v, "combatLoadout.equippedBySlot.value")
                }
            )

            val ownedIds = requireDistinctStrings(equipmentDto.ownedIds ?: emptyList(), "equipmentLoadout.ownedIds")
            val equippedEquipment = (equipmentDto.equippedBySlot ?: emptyMap()).entries.associate { (k, v) ->
                parseEnum<EquipmentSlot>(k, "equipmentLoadout.equippedBySlot.key") to
                    AdventureValidation.requireSafeId(v, "equipmentLoadout.equippedBySlot.value")
            }
            val equipmentLoadout = EquipmentLoadout(
                ownedIds = Collections.unmodifiableSet(ownedIds),
                equippedBySlot = Collections.unmodifiableMap(LinkedHashMap(equippedEquipment))
            )

            val charms = (dto.collectedCharms ?: emptyList()).map { charmDto ->
                SavedCharmRecord(
                    charmId = charmDto.charmId ?: throw IllegalArgumentException("Missing charmId."),
                    enhancementId = charmDto.enhancementId
                )
            }

            val victories = requireDistinctStrings(dto.permanentVictoryIds ?: emptyList(), "permanentVictoryIds")
            val progressions = requireDistinctStrings(dto.progressionIds ?: emptyList(), "progressionIds")
            val resolvedDefeats = requireDistinctStrings(
                dto.resolvedDefeatEventIds ?: emptyList(),
                "resolvedDefeatEventIds"
            )
            val completedPuzzles = requireDistinctStrings(
                dto.completedPuzzleIds ?: emptyList(),
                "completedPuzzleIds"
            )
            val revealedRewards = requireDistinctStrings(
                dto.revealedRewardIds ?: emptyList(),
                "revealedRewardIds"
            )
            val collectedRewards = requireDistinctStrings(
                dto.collectedRewardIds ?: emptyList(),
                "collectedRewardIds"
            )
            val rewardRemainingAes = LinkedHashMap<String, Long>()
            (dto.rewardRemainingAesById ?: emptyMap()).forEach { (k, v) ->
                val validId = AdventureValidation.requireSafeId(k, "rewardRemainingAesById.key")
                require(v >= 0L) {
                    "rewardRemainingAesById['$validId'] must be non-negative (was $v)."
                }
                rewardRemainingAes[validId] = v
            }

            val state = AdventurePermanentState(
                heroName = dto.heroName ?: throw IllegalArgumentException("Missing heroName."),
                activePlaytimeMs = dto.activePlaytimeMs ?: throw IllegalArgumentException("Missing activePlaytimeMs."),
                characterXpUnits = dto.characterXpUnits ?: throw IllegalArgumentException("Missing characterXpUnits."),
                actualHp = dto.actualHp ?: throw IllegalArgumentException("Missing actualHp."),
                levelUpSnapshot = SavedLevelUpSnapshot(
                    characterLevel = snapshotDto.characterLevel ?: throw IllegalArgumentException("Missing characterLevel."),
                    maxHpHundredths = snapshotDto.maxHpHundredths ?: throw IllegalArgumentException("Missing maxHpHundredths."),
                    defenseHundredths = snapshotDto.defenseHundredths ?: throw IllegalArgumentException("Missing defenseHundredths."),
                    closeAttackHundredths = snapshotDto.closeAttackHundredths ?: throw IllegalArgumentException("Missing closeAttackHundredths."),
                    farAttackHundredths = snapshotDto.farAttackHundredths ?: throw IllegalArgumentException("Missing farAttackHundredths.")
                ),
                training = SavedTrainingCounters(
                    maxHpPoints = trainingDto.maxHpPoints ?: throw IllegalArgumentException("Missing maxHpPoints."),
                    defensePoints = trainingDto.defensePoints ?: throw IllegalArgumentException("Missing defensePoints."),
                    closeAttackPoints = trainingDto.closeAttackPoints ?: throw IllegalArgumentException("Missing closeAttackPoints."),
                    farAttackPoints = trainingDto.farAttackPoints ?: throw IllegalArgumentException("Missing farAttackPoints.")
                ),
                elements = elementsList,
                combatLoadout = combatLoadout,
                equipmentLoadout = equipmentLoadout,
                collectedCharms = charms,
                permanentVictoryIds = Collections.unmodifiableSet(victories),
                progressionIds = Collections.unmodifiableSet(progressions),
                carriedAes = dto.carriedAes ?: AdventurePermanentState.STARTING_CARRIED_AES,
                storedAes = dto.storedAes ?: 0L,
                naniDefeatSupplyEligible = dto.naniDefeatSupplyEligible ?: false,
                resolvedDefeatEventIds = Collections.unmodifiableSet(resolvedDefeats),
                completedPuzzleIds = Collections.unmodifiableSet(completedPuzzles),
                revealedRewardIds = Collections.unmodifiableSet(revealedRewards),
                collectedRewardIds = Collections.unmodifiableSet(collectedRewards),
                rewardRemainingAesById = Collections.unmodifiableMap(rewardRemainingAes)
            )
            AdventureValidation.validatePermanent(state)
            AdventureDecodeResult.Success(
                DecodedPermanentPayload(
                    formatVersion = payloadVersion,
                    instanceId = instanceId,
                    state = state
                )
            )
        } catch (e: IllegalArgumentException) {
            AdventureDecodeResult.Invalid(e.message ?: "Invalid permanent adventure state.", e)
        }
    }

    fun encodeResume(
        state: AdventureResumeState,
        formatVersion: Int = CURRENT_PAYLOAD_FORMAT_VERSION
    ): String {
        require(isSupportedFormatVersion(formatVersion)) {
            "Unsupported payload format version: $formatVersion."
        }
        AdventureValidation.validateResume(state)
        val dto = ResumeStatePayloadDto(
            formatVersion = formatVersion,
            dungeonId = state.dungeonId,
            sectionId = state.sectionId,
            roomId = state.roomId,
            entranceId = state.entranceId,
            visitId = state.visitId,
            defeatedEnemyPlacementIds = state.defeatedEnemyPlacementIds.sorted(),
            checkpointId = state.checkpointId
        )
        return resumeAdapter.toJson(dto)
    }

    fun decodeResume(
        json: String,
        rowFormatVersion: Int
    ): AdventureDecodeResult<AdventureResumeState> {
        if (!isSupportedFormatVersion(rowFormatVersion)) {
            return AdventureDecodeResult.UnsupportedVersion(rowFormatVersion)
        }
        if (json.isBlank()) {
            return AdventureDecodeResult.Invalid("Resume state JSON is blank.")
        }
        val dto = try {
            resumeAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            return AdventureDecodeResult.Invalid("Malformed resume state JSON: ${e.message}", e)
        } catch (e: IOException) {
            return AdventureDecodeResult.Invalid("Unable to parse resume state JSON: ${e.message}", e)
        } ?: return AdventureDecodeResult.Invalid("Resume state JSON decoded to null.")

        val payloadVersion = dto.formatVersion
            ?: return AdventureDecodeResult.Invalid("Missing formatVersion in resume state JSON.")
        if (!isSupportedFormatVersion(payloadVersion)) {
            return AdventureDecodeResult.UnsupportedVersion(payloadVersion)
        }
        if (payloadVersion != rowFormatVersion) {
            return AdventureDecodeResult.Invalid(
                "Resume payload formatVersion ($payloadVersion) does not match row version ($rowFormatVersion)."
            )
        }

        return try {
            val defeated = requireDistinctStrings(
                dto.defeatedEnemyPlacementIds ?: emptyList(),
                "resume.defeatedEnemyPlacementIds"
            )
            val state = AdventureResumeState(
                dungeonId = dto.dungeonId,
                sectionId = dto.sectionId,
                roomId = dto.roomId ?: throw IllegalArgumentException("Missing resume.roomId."),
                entranceId = dto.entranceId,
                visitId = dto.visitId ?: throw IllegalArgumentException("Missing resume.visitId."),
                defeatedEnemyPlacementIds = Collections.unmodifiableSet(defeated),
                checkpointId = dto.checkpointId
            )
            AdventureValidation.validateResume(state)
            AdventureDecodeResult.Success(state)
        } catch (e: IllegalArgumentException) {
            AdventureDecodeResult.Invalid(e.message ?: "Invalid resume adventure state.", e)
        }
    }

    private inline fun <reified E : Enum<E>> parseEnum(raw: String?, fieldName: String): E {
        val value = raw ?: throw IllegalArgumentException("Missing $fieldName.")
        return enumValues<E>().firstOrNull { it.name == value }
            ?: throw IllegalArgumentException("Unknown value '$value' for $fieldName.")
    }

    private inline fun <reified E : Enum<E>> requireDistinctEnums(
        rawList: List<String>,
        fieldName: String
    ): Set<E> {
        val result = LinkedHashSet<E>()
        rawList.forEach { raw ->
            val parsed = parseEnum<E>(raw, fieldName)
            require(result.add(parsed)) { "Duplicate value '${parsed.name}' in $fieldName." }
        }
        return Collections.unmodifiableSet(result)
    }

    private fun requireDistinctStrings(rawList: List<String>, fieldName: String): LinkedHashSet<String> {
        val result = LinkedHashSet<String>()
        rawList.forEach { raw ->
            val valid = AdventureValidation.requireSafeId(raw, fieldName)
            require(result.add(valid)) { "Duplicate value '$valid' in $fieldName." }
        }
        return result
    }
}
