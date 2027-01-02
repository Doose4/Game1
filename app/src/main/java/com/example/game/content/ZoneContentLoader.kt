package com.example.game.content

import com.example.game.CardinalDirection
import com.example.game.DialogueInteractableRef
import com.example.game.EnemyCatalog
import com.example.game.EnemyRegistry
import com.example.game.EnemySpawn
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.MapDialogueRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.RoomRegistry
import com.example.game.Vec2
import com.example.game.ZoneCatalogSource
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.ZoneIdRules
import com.example.game.movement.CollisionSystem
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.io.InputStream

/**
 * Moshi DTO for the root `zones.json` document.
 */
data class ZonesFileDto(
    val schemaVersion: Int? = null,
    val zones: List<ZoneJsonDto?>? = null
)

data class Vec2JsonDto(
    val x: Float? = null,
    val y: Float? = null
)

data class RoomRectJsonDto(
    val x: Float? = null,
    val y: Float? = null,
    val width: Float? = null,
    val height: Float? = null
)

data class ObstacleRectJsonDto(
    val x: Float? = null,
    val y: Float? = null,
    val width: Float? = null,
    val height: Float? = null,
    val kind: String? = null,
    val visualKey: String? = null,
    val phaseCondition: String? = null
)

data class RoomEntranceJsonDto(
    val id: String? = null,
    val spawnPos: Vec2JsonDto? = null,
    val facing: Vec2JsonDto? = null
)

data class ZoneExitJsonDto(
    val label: String? = null,
    val direction: String? = null,
    val position: Vec2JsonDto? = null,
    val radius: Float? = null,
    val targetZone: String? = null,
    val spawnPos: Vec2JsonDto? = null,
    val accentColor: String? = null,
    val targetEntranceId: String? = null
)

data class InteractableNodeJsonDto(
    val id: String? = null,
    val label: String? = null,
    val type: String? = null,
    val position: Vec2JsonDto? = null,
    val radius: Float? = null,
    val accentColor: String? = null,
    val interactionVerb: String? = null,
    val phaseCondition: String? = null,
    val visualKey: String? = null
)

data class EnemySpawnJsonDto(
    val enemyId: String? = null,
    val id: String? = null,
    val archetype: String? = null,
    val position: Vec2JsonDto? = null,
    val placementId: String? = null
)

data class ZoneJsonDto(
    val id: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val virtueTheme: String? = null,
    val difficultyLabel: String? = null,
    val worldWidth: Float? = null,
    val worldHeight: Float? = null,
    val groundBaseColor: String? = null,
    val groundAccentColor: String? = null,
    val particleColor: String? = null,
    val defaultSpawn: Vec2JsonDto? = null,
    val isSafeZone: Boolean? = null,
    val isLairCorruptionActive: Boolean? = null,
    val walkableRects: List<RoomRectJsonDto?>? = null,
    val obstacles: List<ObstacleRectJsonDto?>? = null,
    val exits: List<ZoneExitJsonDto?>? = null,
    val interactables: List<InteractableNodeJsonDto?>? = null,
    val enemySpawns: List<EnemySpawnJsonDto?>? = null,
    val compassOrder: Int? = null,
    val compassDescription: String? = null,
    val compassRegion: String? = null,
    val floorVisualKey: String? = null,
    val dungeonId: String? = null,
    val sectionId: String? = null,
    val checkpointId: String? = null,
    val entrances: List<RoomEntranceJsonDto?>? = null,
    val isLockedEncounter: Boolean? = null,
    val isHometown: Boolean? = null,
    val allowLiveCombat: Boolean? = null,
    val isOpeningDefeatExempt: Boolean? = null,
    val environment: EnvironmentJsonDto? = null,
    val retryCheckpointRoomId: String? = null,
    val retryCheckpointEntranceId: String? = null
)

data class ZoneValidationError(
    val file: String,
    val zoneId: String,
    val field: String,
    val message: String
) {
    override fun toString(): String = "[$file -> $zoneId.$field] $message"
}

class ZoneValidationException(
    val errors: List<ZoneValidationError>
) : IllegalArgumentException(
    "Zone content validation failed with ${errors.size} error(s):\n" +
        errors.joinToString(separator = "\n") { " - $it" }
)

/**
 * Pure-Kotlin Moshi loader and validator for `zones.json`.
 */
object ZoneContentLoader {

    const val SUPPORTED_SCHEMA_VERSION: Int = 1
    const val DEFAULT_ZONES_FILE: String = "zones.json"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val fileAdapter = moshi.adapter(ZonesFileDto::class.java)

    fun loadFromStream(
        inputStream: InputStream,
        fileName: String = DEFAULT_ZONES_FILE,
        enemyRegistry: EnemyRegistry = EnemyCatalog,
        expectedDialogueRefs: List<DialogueInteractableRef> = emptyList(),
        knownVisualKeys: Set<String>? = null,
        onWarning: ((ZoneValidationWarning) -> Unit)? = null
    ): List<ZoneDefinition> {
        val json = try {
            inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: IOException) {
            throw ZoneValidationException(
                listOf(
                    ZoneValidationError(
                        file = fileName,
                        zoneId = "<file>",
                        field = "io",
                        message = "Failed to read JSON stream: ${e.message ?: "unknown I/O error"}"
                    )
                )
            )
        }
        return loadFromJson(json, fileName, enemyRegistry, expectedDialogueRefs, knownVisualKeys, onWarning)
    }

    fun loadFromJson(
        json: String,
        fileName: String = DEFAULT_ZONES_FILE,
        enemyRegistry: EnemyRegistry = EnemyCatalog,
        expectedDialogueRefs: List<DialogueInteractableRef> = emptyList(),
        knownVisualKeys: Set<String>? = null,
        onWarning: ((ZoneValidationWarning) -> Unit)? = null
    ): List<ZoneDefinition> {
        if (json.isBlank()) {
            throw ZoneValidationException(
                listOf(
                    ZoneValidationError(
                        file = fileName,
                        zoneId = "<file>",
                        field = "root",
                        message = "JSON content is empty."
                    )
                )
            )
        }

        val parsed = try {
            fileAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            throw ZoneValidationException(
                listOf(
                    ZoneValidationError(
                        file = fileName,
                        zoneId = "<file>",
                        field = "json",
                        message = "Invalid zone JSON structure or field type: ${e.message ?: "malformed data"}"
                    )
                )
            )
        } catch (e: IOException) {
            throw ZoneValidationException(
                listOf(
                    ZoneValidationError(
                        file = fileName,
                        zoneId = "<file>",
                        field = "json",
                        message = "Malformed JSON syntax: ${e.message ?: "syntax error"}"
                    )
                )
            )
        }

        if (parsed == null) {
            throw ZoneValidationException(
                listOf(
                    ZoneValidationError(
                        file = fileName,
                        zoneId = "<file>",
                        field = "root",
                        message = "Top-level JSON object was null."
                    )
                )
            )
        }

        return ZoneContentValidator.validateAndConvert(
            fileDto = parsed,
            fileName = fileName,
            enemyRegistry = enemyRegistry,
            expectedDialogueRefs = expectedDialogueRefs,
            knownVisualKeys = knownVisualKeys,
            onWarning = onWarning
        )
    }
}

object ZoneContentValidator {

    const val PLAYER_COLLISION_RADIUS: Float = 18f
    private val HEX_ARGB_REGEX = Regex("^#[0-9A-Fa-f]{8}$")

    fun validateAndConvert(
        fileDto: ZonesFileDto,
        fileName: String = ZoneContentLoader.DEFAULT_ZONES_FILE,
        enemyRegistry: EnemyRegistry = EnemyCatalog,
        expectedDialogueRefs: List<DialogueInteractableRef> = emptyList(),
        knownVisualKeys: Set<String>? = null,
        onWarning: ((ZoneValidationWarning) -> Unit)? = null
    ): List<ZoneDefinition> {
        val errors = mutableListOf<ZoneValidationError>()
        val warnings = mutableListOf<ZoneValidationWarning>()

        when (val version = fileDto.schemaVersion) {
            null -> errors += ZoneValidationError(
                file = fileName,
                zoneId = "<file>",
                field = "schemaVersion",
                message = "Missing required field 'schemaVersion'."
            )
            !in ZoneContentLoader.SUPPORTED_SCHEMA_VERSION..ZoneContentLoader.SUPPORTED_SCHEMA_VERSION -> {
                errors += ZoneValidationError(
                    file = fileName,
                    zoneId = "<file>",
                    field = "schemaVersion",
                    message = "Unsupported schemaVersion '$version' (expected ${ZoneContentLoader.SUPPORTED_SCHEMA_VERSION})."
                )
            }
        }

        val rawZones = fileDto.zones
        if (rawZones == null) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = "<file>",
                field = "zones",
                message = "Missing required 'zones' array."
            )
            throw ZoneValidationException(errors)
        }
        if (rawZones.isEmpty()) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = "<file>",
                field = "zones",
                message = "'zones' array must not be empty."
            )
            throw ZoneValidationException(errors)
        }

        val seenZoneIds = mutableSetOf<String>()
        val seenDialogueInteractables = mutableSetOf<String>()
        val expectedRefByInteractable = expectedDialogueRefs.associateBy { it.interactableId }
        val result = ArrayList<ZoneDefinition>(rawZones.size)

        rawZones.forEachIndexed { index, dto ->
            val fallbackLabel = "#$index"
            if (dto == null) {
                errors += ZoneValidationError(
                    file = fileName,
                    zoneId = fallbackLabel,
                    field = "<entry>",
                    message = "Zone entry at index $index must not be null."
                )
                return@forEachIndexed
            }

            val zoneLabel = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel

            val zoneId = parseZoneIdString(
                raw = dto.id,
                fileName = fileName,
                zoneLabel = zoneLabel,
                field = "id",
                errors = errors
            )
            if (zoneId != null && !seenZoneIds.add(zoneId)) {
                errors += ZoneValidationError(
                    file = fileName,
                    zoneId = zoneLabel,
                    field = "id",
                    message = "Duplicate zone id '$zoneId'."
                )
            }

            val title = requireNonBlankString(dto.title, fileName, zoneLabel, "title", errors)
            val subtitle = requireNonBlankString(dto.subtitle, fileName, zoneLabel, "subtitle", errors)
            val virtueTheme = dto.virtueTheme?.trim().orEmpty()
            val difficultyLabel = requireNonBlankString(dto.difficultyLabel, fileName, zoneLabel, "difficultyLabel", errors)

            val worldWidth = requirePositiveFloat(dto.worldWidth, fileName, zoneLabel, "worldWidth", errors)
            val worldHeight = requirePositiveFloat(dto.worldHeight, fileName, zoneLabel, "worldHeight", errors)

            val groundBaseColorArgb = parseArgbHex(dto.groundBaseColor, fileName, zoneLabel, "groundBaseColor", errors)
            val groundAccentColorArgb = parseArgbHex(dto.groundAccentColor, fileName, zoneLabel, "groundAccentColor", errors)
            val particleColorArgb = parseArgbHex(dto.particleColor, fileName, zoneLabel, "particleColor", errors)

            val defaultSpawn = parseVec2(dto.defaultSpawn, fileName, zoneLabel, "defaultSpawn", errors)
            val isSafeZone = dto.isSafeZone ?: false
            val isLairCorruptionActive = dto.isLairCorruptionActive ?: false

            val walkableRects = parseWalkableRects(dto.walkableRects, fileName, zoneLabel, errors)
            val obstacles = parseObstacles(dto.obstacles, fileName, zoneLabel, errors)
            val exits = parseExits(dto.exits, fileName, zoneLabel, errors)
            val entrances = parseEntrances(dto.entrances, fileName, zoneLabel, walkableRects, obstacles, errors)
            val floorVisualKey = dto.floorVisualKey?.trim()?.takeIf { it.isNotEmpty() }
            EnvironmentContentValidator.warnIfUnknownVisualKey(
                floorVisualKey, knownVisualKeys, fileName, zoneLabel, "floorVisualKey", zoneLabel, warnings
            )
            val interactables = parseInteractables(
                rawList = dto.interactables,
                fileName = fileName,
                zoneLabel = zoneLabel,
                zoneId = zoneId,
                seenDialogueInteractables = seenDialogueInteractables,
                expectedRefByInteractable = expectedRefByInteractable,
                knownVisualKeys = knownVisualKeys,
                errors = errors,
                warnings = warnings
            )
            val enemySpawns = parseEnemySpawns(dto.enemySpawns, fileName, zoneLabel, zoneId ?: zoneLabel, enemyRegistry, errors, warnings)
            val roomEnvironment = EnvironmentContentValidator.validateAndConvert(
                dto = dto.environment,
                fileName = fileName,
                zoneId = zoneLabel,
                walkableRects = walkableRects,
                obstacles = obstacles,
                knownVisualKeys = knownVisualKeys,
                errors = errors,
                warnings = warnings
            )

            if (defaultSpawn != null && walkableRects != null && walkableRects.isNotEmpty() && obstacles != null) {
                if (CollisionSystem.isPointBlocked(defaultSpawn, PLAYER_COLLISION_RADIUS, walkableRects, obstacles)) {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = "defaultSpawn",
                        message = "defaultSpawn (${defaultSpawn.x}, ${defaultSpawn.y}) is blocked by void or obstacle for player radius $PLAYER_COLLISION_RADIUS."
                    )
                }
            }

            if (
                zoneId != null &&
                title != null &&
                subtitle != null &&
                difficultyLabel != null &&
                worldWidth != null &&
                worldHeight != null &&
                groundBaseColorArgb != null &&
                groundAccentColorArgb != null &&
                particleColorArgb != null &&
                defaultSpawn != null &&
                walkableRects != null &&
                obstacles != null &&
                exits != null &&
                entrances != null &&
                interactables != null &&
                enemySpawns != null
            ) {
                result += ZoneDefinition(
                    id = zoneId,
                    title = title,
                    subtitle = subtitle,
                    virtueTheme = virtueTheme,
                    difficultyLabel = difficultyLabel,
                    worldWidth = worldWidth,
                    worldHeight = worldHeight,
                    groundBaseColorArgb = groundBaseColorArgb,
                    groundAccentColorArgb = groundAccentColorArgb,
                    particleColorArgb = particleColorArgb,
                    defaultSpawn = defaultSpawn,
                    isSafeZone = isSafeZone,
                    isLairCorruptionActive = isLairCorruptionActive,
                    walkableRects = walkableRects,
                    obstacles = obstacles,
                    exits = exits,
                    interactables = interactables,
                    enemySpawns = enemySpawns,
                    compassOrder = dto.compassOrder,
                    compassDescription = dto.compassDescription?.trim()?.takeIf { it.isNotEmpty() },
                    compassRegion = dto.compassRegion?.trim()?.takeIf { it.isNotEmpty() },
                    floorVisualKey = floorVisualKey,
                    dungeonId = dto.dungeonId?.trim()?.takeIf { it.isNotEmpty() },
                    sectionId = dto.sectionId?.trim()?.takeIf { it.isNotEmpty() },
                    checkpointId = dto.checkpointId?.trim()?.takeIf { it.isNotEmpty() },
                    entrances = entrances,
                    isLockedEncounter = dto.isLockedEncounter ?: false,
                    isHometown = dto.isHometown ?: false,
                    allowLiveCombat = dto.allowLiveCombat ?: true,
                    isOpeningDefeatExempt = dto.isOpeningDefeatExempt ?: false,
                    environment = roomEnvironment,
                    retryCheckpointRoomId = dto.retryCheckpointRoomId?.trim()?.takeIf { it.isNotEmpty() },
                    retryCheckpointEntranceId = dto.retryCheckpointEntranceId?.trim()?.takeIf { it.isNotEmpty() }
                )
            }
        }

        for (ref in expectedDialogueRefs) {
            if (ref.interactableId !in seenDialogueInteractables) {
                errors += ZoneValidationError(
                    file = fileName,
                    zoneId = ref.zoneId,
                    field = "interactables",
                    message = "Missing required dialogue/lore interactable '${ref.interactableId}' (${ref.category.name}) in zone '${ref.zoneId}'."
                )
            }
        }

        val zoneById = result.associateBy { it.id }
        for (zone in result) {
            zone.exits.forEachIndexed { exitIndex, exit ->
                val target = zoneById[exit.targetZone]
                if (target == null) {
                    if (exit.targetZone !in seenZoneIds) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zone.id,
                            field = "exits[$exitIndex].targetZone",
                            message = "Exit '${exit.label}' references unknown targetZone '${exit.targetZone}'."
                        )
                    }
                    return@forEachIndexed
                }
                if (CollisionSystem.isPointBlocked(exit.spawnPos, PLAYER_COLLISION_RADIUS, target.walkableRects, target.obstacles)) {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zone.id,
                        field = "exits[$exitIndex].spawnPos",
                        message = "Exit '${exit.label}' spawnPos (${exit.spawnPos.x}, ${exit.spawnPos.y}) in target zone '${target.id}' is blocked by void or obstacle for player radius $PLAYER_COLLISION_RADIUS."
                    )
                }
                val targetEntId = exit.targetEntranceId
                if (targetEntId != null && target.entrances.isNotEmpty() && target.entrances.none { it.id == targetEntId }) {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zone.id,
                        field = "exits[$exitIndex].targetEntranceId",
                        message = "Exit '${exit.label}' references unknown targetEntranceId '$targetEntId' in zone '${target.id}'."
                    )
                }
            }
            val retryRoomId = zone.retryCheckpointRoomId
            if (retryRoomId != null) {
                val retryTarget = zoneById[retryRoomId]
                if (retryTarget == null) {
                    if (retryRoomId !in seenZoneIds) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zone.id,
                            field = "retryCheckpointRoomId",
                            message = "retryCheckpointRoomId '$retryRoomId' does not exist in zone catalog."
                        )
                    }
                } else {
                    if (retryTarget.walkableRects.isEmpty()) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zone.id,
                            field = "retryCheckpointRoomId",
                            message = "retryCheckpointRoomId '$retryRoomId' has no walkable geometry."
                        )
                    }
                    val retryEntId = zone.retryCheckpointEntranceId
                    if (retryEntId != null && retryTarget.entrances.isNotEmpty() &&
                        retryTarget.entrances.none { it.id == retryEntId }
                    ) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zone.id,
                            field = "retryCheckpointEntranceId",
                            message = "retryCheckpointEntranceId '$retryEntId' was not found in retry room '${retryTarget.id}'."
                        )
                    }
                }
            } else if (zone.retryCheckpointEntranceId != null) {
                errors += ZoneValidationError(
                    file = fileName,
                    zoneId = zone.id,
                    field = "retryCheckpointEntranceId",
                    message = "retryCheckpointEntranceId requires retryCheckpointRoomId to be set."
                )
            }
        }

        if (errors.isNotEmpty()) {
            throw ZoneValidationException(errors)
        }
        if (onWarning != null) {
            warnings.forEach(onWarning)
        }
        return result
    }

    private fun parseWalkableRects(
        rawList: List<RoomRectJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        errors: MutableList<ZoneValidationError>
    ): List<RoomRect>? {
        if (rawList == null) {
            errors += ZoneValidationError(fileName, zoneLabel, "walkableRects", "Missing required 'walkableRects' array.")
            return null
        }
        if (rawList.isEmpty()) {
            errors += ZoneValidationError(fileName, zoneLabel, "walkableRects", "'walkableRects' array must not be empty.")
            return null
        }
        val list = ArrayList<RoomRect>(rawList.size)
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "walkableRects[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Walkable rect entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val x = requireFiniteFloat(dto.x, fileName, zoneLabel, "$prefix.x", errors)
            val y = requireFiniteFloat(dto.y, fileName, zoneLabel, "$prefix.y", errors)
            val width = requirePositiveFloat(dto.width, fileName, zoneLabel, "$prefix.width", errors)
            val height = requirePositiveFloat(dto.height, fileName, zoneLabel, "$prefix.height", errors)
            if (x != null && y != null && width != null && height != null) {
                list += RoomRect(x = x, y = y, width = width, height = height)
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseObstacles(
        rawList: List<ObstacleRectJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        errors: MutableList<ZoneValidationError>
    ): List<ObstacleRect>? {
        if (rawList == null) {
            errors += ZoneValidationError(fileName, zoneLabel, "obstacles", "Missing required 'obstacles' array.")
            return null
        }
        val list = ArrayList<ObstacleRect>(rawList.size)
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "obstacles[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Obstacle entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val x = requireFiniteFloat(dto.x, fileName, zoneLabel, "$prefix.x", errors)
            val y = requireFiniteFloat(dto.y, fileName, zoneLabel, "$prefix.y", errors)
            val width = requirePositiveFloat(dto.width, fileName, zoneLabel, "$prefix.width", errors)
            val height = requirePositiveFloat(dto.height, fileName, zoneLabel, "$prefix.height", errors)
            val kind = parseEnum<ObstacleKind>(dto.kind, fileName, zoneLabel, "$prefix.kind", errors)
            if (x != null && y != null && width != null && height != null && kind != null) {
                list += ObstacleRect(
                    x = x,
                    y = y,
                    width = width,
                    height = height,
                    kind = kind,
                    visualKey = dto.visualKey?.trim()?.takeIf { it.isNotEmpty() },
                    phaseCondition = dto.phaseCondition?.trim()?.takeIf { it.isNotEmpty() }
                )
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseExits(
        rawList: List<ZoneExitJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        errors: MutableList<ZoneValidationError>
    ): List<ZoneExit>? {
        if (rawList == null) {
            errors += ZoneValidationError(fileName, zoneLabel, "exits", "Missing required 'exits' array.")
            return null
        }
        val list = ArrayList<ZoneExit>(rawList.size)
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "exits[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Exit entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val label = requireNonBlankString(dto.label, fileName, zoneLabel, "$prefix.label", errors)
            val direction = parseEnum<CardinalDirection>(dto.direction, fileName, zoneLabel, "$prefix.direction", errors)
            val position = parseVec2(dto.position, fileName, zoneLabel, "$prefix.position", errors)
            val radius = requirePositiveFloat(dto.radius, fileName, zoneLabel, "$prefix.radius", errors)
            val targetZone = parseZoneIdString(dto.targetZone, fileName, zoneLabel, "$prefix.targetZone", errors)
            val spawnPos = parseVec2(dto.spawnPos, fileName, zoneLabel, "$prefix.spawnPos", errors)
            val accentColor = parseArgbHex(dto.accentColor, fileName, zoneLabel, "$prefix.accentColor", errors)
            val targetEntranceId = dto.targetEntranceId?.trim()?.takeIf { it.isNotEmpty() }
            if (
                label != null &&
                direction != null &&
                position != null &&
                radius != null &&
                targetZone != null &&
                spawnPos != null &&
                accentColor != null
            ) {
                list += ZoneExit(
                    label = label,
                    direction = direction,
                    position = position,
                    radius = radius,
                    targetZone = targetZone,
                    spawnPos = spawnPos,
                    accentColorArgb = accentColor,
                    targetEntranceId = targetEntranceId
                )
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseEntrances(
        rawList: List<RoomEntranceJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        walkableRects: List<RoomRect>?,
        obstacles: List<ObstacleRect>?,
        errors: MutableList<ZoneValidationError>
    ): List<RoomEntrance>? {
        if (rawList == null) return emptyList()
        val list = ArrayList<RoomEntrance>(rawList.size)
        val seenIds = mutableSetOf<String>()
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "entrances[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Entrance entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val rawId = dto.id?.trim()
            val id = when {
                rawId.isNullOrEmpty() -> {
                    errors += ZoneValidationError(fileName, zoneLabel, "$prefix.id", "Missing or blank required field 'id'.")
                    null
                }
                !seenIds.add(rawId) -> {
                    errors += ZoneValidationError(fileName, zoneLabel, "$prefix.id", "Duplicate entrance id '$rawId' in zone '$zoneLabel'.")
                    null
                }
                else -> rawId
            }
            val spawnPos = parseVec2(dto.spawnPos, fileName, zoneLabel, "$prefix.spawnPos", errors)
            val facing = if (dto.facing != null) {
                parseVec2(dto.facing, fileName, zoneLabel, "$prefix.facing", errors)
            } else {
                Vec2(0f, -1f)
            }
            if (spawnPos != null && walkableRects != null && walkableRects.isNotEmpty() && obstacles != null) {
                if (CollisionSystem.isPointBlocked(spawnPos, PLAYER_COLLISION_RADIUS, walkableRects, obstacles)) {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = "$prefix.spawnPos",
                        message = "Entrance '$id' spawnPos (${spawnPos.x}, ${spawnPos.y}) is blocked by void or obstacle for player radius $PLAYER_COLLISION_RADIUS."
                    )
                }
            }
            if (id != null && spawnPos != null && facing != null) {
                list += RoomEntrance(id = id, spawnPos = spawnPos, facing = facing)
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseInteractables(
        rawList: List<InteractableNodeJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        zoneId: String?,
        seenDialogueInteractables: MutableSet<String>,
        expectedRefByInteractable: Map<String, DialogueInteractableRef>,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<InteractableNode>? {
        if (rawList == null) {
            errors += ZoneValidationError(fileName, zoneLabel, "interactables", "Missing required 'interactables' array.")
            return null
        }
        val list = ArrayList<InteractableNode>(rawList.size)
        val seenLocalIds = mutableSetOf<String>()
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "interactables[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Interactable entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val label = requireNonBlankString(dto.label, fileName, zoneLabel, "$prefix.label", errors)
            val type = parseEnum<InteractableType>(dto.type, fileName, zoneLabel, "$prefix.type", errors)
            val position = parseVec2(dto.position, fileName, zoneLabel, "$prefix.position", errors)
            val radius = requirePositiveFloat(dto.radius, fileName, zoneLabel, "$prefix.radius", errors)
            val accentColor = parseArgbHex(dto.accentColor, fileName, zoneLabel, "$prefix.accentColor", errors)
            val interactionVerb = if (dto.interactionVerb != null) {
                parseEnum<com.example.game.environment.InteractionVerb>(
                    dto.interactionVerb, fileName, zoneLabel, "$prefix.interactionVerb", errors
                )
            } else {
                null
            }
            val rawId = dto.id?.trim()
            val isDialogue = type != null && type in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES
            val id = when {
                rawId.isNullOrEmpty() -> {
                    errors += ZoneValidationError(fileName, zoneLabel, "$prefix.id", "Missing or blank required field 'id'.")
                    null
                }
                !seenLocalIds.add(rawId) -> {
                    errors += ZoneValidationError(fileName, zoneLabel, "$prefix.id", "Duplicate interactable id '$rawId' in zone '$zoneLabel'.")
                    null
                }
                isDialogue && rawId in seenDialogueInteractables -> {
                    errors += ZoneValidationError(fileName, zoneLabel, "$prefix.id", "Duplicate interactable id '$rawId' across zones (dialogue/lore must be globally unique).")
                    null
                }
                else -> rawId
            }

            var dialogueRefValid = true
            if (id != null && type != null && isDialogue) {
                val expectedRef = expectedRefByInteractable[id]
                if (expectedRef == null) {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = "$prefix.id",
                        message = "Unknown dialogue/lore interactable reference '$id' (${type.name})."
                    )
                    dialogueRefValid = false
                } else {
                    if (zoneId != null && expectedRef.zoneId != zoneId) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zoneLabel,
                            field = "$prefix.id",
                            message = "Dialogue interactable '$id' belongs to zone '${expectedRef.zoneId}', not '$zoneId'."
                        )
                        dialogueRefValid = false
                    }
                    if (expectedRef.category != type) {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zoneLabel,
                            field = "$prefix.type",
                            message = "Dialogue interactable '$id' must have type '${expectedRef.category.name}', not '${type.name}'."
                        )
                        dialogueRefValid = false
                    }
                    if (dialogueRefValid) {
                        seenDialogueInteractables.add(id)
                    }
                }
            }

            val visualKey = dto.visualKey?.trim()?.takeIf { it.isNotEmpty() }
            EnvironmentContentValidator.warnIfUnknownVisualKey(
                visualKey, knownVisualKeys, fileName, zoneLabel, "$prefix.visualKey", id ?: prefix, warnings
            )
            val phaseCondition = dto.phaseCondition?.trim()?.takeIf { it.isNotEmpty() }

            if (
                id != null &&
                label != null &&
                type != null &&
                position != null &&
                radius != null &&
                accentColor != null &&
                (dto.interactionVerb == null || interactionVerb != null) &&
                dialogueRefValid
            ) {
                list += InteractableNode(
                    id = id,
                    label = label,
                    type = type,
                    position = position,
                    radius = radius,
                    accentColorArgb = accentColor,
                    interactionVerb = interactionVerb,
                    phaseCondition = phaseCondition,
                    visualKey = visualKey
                )
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseEnemySpawns(
        rawList: List<EnemySpawnJsonDto?>?,
        fileName: String,
        zoneLabel: String,
        zoneId: String,
        enemyRegistry: EnemyRegistry,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<EnemySpawn>? {
        if (rawList == null) {
            errors += ZoneValidationError(fileName, zoneLabel, "enemySpawns", "Missing required 'enemySpawns' array.")
            return null
        }
        val list = ArrayList<EnemySpawn>(rawList.size)
        val seenPlacements = mutableSetOf<String>()
        var allValid = true
        rawList.forEachIndexed { idx, dto ->
            val prefix = "enemySpawns[$idx]"
            if (dto == null) {
                errors += ZoneValidationError(fileName, zoneLabel, prefix, "Enemy spawn entry must not be null.")
                allValid = false
                return@forEachIndexed
            }
            val rawEnemyId = dto.enemyId ?: dto.id ?: dto.archetype
            val enemyIdField = when {
                dto.enemyId != null -> "$prefix.enemyId"
                dto.id != null -> "$prefix.id"
                else -> "$prefix.archetype"
            }
            val trimmedEnemyId = rawEnemyId?.trim()
            val enemyIdValid = when {
                trimmedEnemyId.isNullOrEmpty() -> {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = enemyIdField,
                        message = "Missing or blank required enemy id in '$enemyIdField'."
                    )
                    false
                }
                !EnemyCatalog.isValidEnemyIdFormat(trimmedEnemyId) -> {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = enemyIdField,
                        message = "Invalid enemy id '$trimmedEnemyId' (must match ${EnemyCatalog.ENEMY_ID_PATTERN.pattern})."
                    )
                    false
                }
                enemyRegistry.findById(trimmedEnemyId) == null -> {
                    errors += ZoneValidationError(
                        file = fileName,
                        zoneId = zoneLabel,
                        field = enemyIdField,
                        message = "Enemy id '$trimmedEnemyId' is missing from active EnemyRegistry."
                    )
                    false
                }
                else -> true
            }
            val rawPlacementId = dto.placementId?.trim()
            val placementIdValid = if (rawPlacementId != null) {
                val scoped = com.example.game.environment.RoomScopedIds.scope(zoneId, rawPlacementId)
                when {
                    rawPlacementId.isEmpty() -> {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zoneLabel,
                            field = "$prefix.placementId",
                            message = "Field 'placementId' must be null or non-blank."
                        )
                        false
                    }
                    com.example.data.AdventureValidation.isForbiddenDebugId(rawPlacementId) -> {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zoneLabel,
                            field = "$prefix.placementId",
                            message = "Debug/synthetic identifier '$rawPlacementId' is not allowed in production placementId."
                        )
                        false
                    }
                    !seenPlacements.add(scoped) -> {
                        errors += ZoneValidationError(
                            file = fileName,
                            zoneId = zoneLabel,
                            field = "$prefix.placementId",
                            message = "Duplicate placementId '$rawPlacementId' in zone '$zoneLabel'."
                        )
                        false
                    }
                    else -> true
                }
            } else {
                val fallbackId = "PL_${zoneId.replace('.', '_')}_$idx"
                seenPlacements.add(fallbackId)
                warnings += ZoneValidationWarning(
                    file = fileName,
                    zoneId = zoneLabel,
                    field = "$prefix.placementId",
                    message = "Enemy spawn omits explicit placementId; falling back to order-dependent '$fallbackId'."
                )
                true
            }
            val position = parseVec2(dto.position, fileName, zoneLabel, "$prefix.position", errors)
            if (trimmedEnemyId != null && enemyIdValid && placementIdValid && position != null) {
                list += EnemySpawn(
                    enemyId = trimmedEnemyId,
                    position = position,
                    placementId = rawPlacementId
                )
            } else {
                allValid = false
            }
        }
        return if (allValid) list else null
    }

    private fun parseVec2(
        dto: Vec2JsonDto?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Vec2? {
        if (dto == null) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Missing required coordinate object '$field'.")
            return null
        }
        val x = requireFiniteFloat(dto.x, fileName, zoneLabel, "$field.x", errors)
        val y = requireFiniteFloat(dto.y, fileName, zoneLabel, "$field.y", errors)
        return if (x != null && y != null) Vec2(x, y) else null
    }

    private fun parseArgbHex(
        raw: String?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Long? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Missing or blank required ARGB hex color '$field'.")
            return null
        }
        if (!HEX_ARGB_REGEX.matches(trimmed)) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = zoneLabel,
                field = field,
                message = "Invalid 32-bit ARGB hex color '$trimmed' for '$field' (expected '#AARRGGBB')."
            )
            return null
        }
        return trimmed.substring(1).toLong(16)
    }

    private fun parseZoneIdString(
        raw: String?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): String? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = zoneLabel,
                field = field,
                message = "Missing or blank required zone id '$field'."
            )
            return null
        }
        if (!ZoneIdRules.isValidZoneIdFormat(trimmed)) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = zoneLabel,
                field = field,
                message = "Invalid zone id '$trimmed' for '$field' (allowed pattern: ${ZoneIdRules.ZONE_ID_PATTERN.pattern})."
            )
            return null
        }
        return trimmed
    }

    private fun requireNonBlankString(
        raw: String?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): String? {
        if (raw == null || raw.isBlank()) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Missing or blank required field '$field'.")
            return null
        }
        return raw
    }

    private fun requireFiniteFloat(
        value: Float?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Float? {
        if (value == null) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Missing required numeric field '$field'.")
            return null
        }
        if (!value.isFinite()) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Field '$field' must be finite (got $value).")
            return null
        }
        return value
    }

    private fun requirePositiveFloat(
        value: Float?,
        fileName: String,
        zoneLabel: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Float? {
        if (value == null) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Missing required numeric field '$field'.")
            return null
        }
        if (!value.isFinite() || value <= 0f) {
            errors += ZoneValidationError(fileName, zoneLabel, field, "Field '$field' must be > 0 (got $value).")
            return null
        }
        return value
    }

    private inline fun <reified E : Enum<E>> parseEnum(
        raw: String?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): E? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = zoneId,
                field = field,
                message = "Missing or blank required enum field '$field'."
            )
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += ZoneValidationError(
                file = fileName,
                zoneId = zoneId,
                field = field,
                message = "Unknown enum value '$trimmed' for '$field' (allowed: ${values.joinToString { it.name }})."
            )
        }
        return match
    }
}

object ZoneCatalogLoader {

    fun loadIntoCatalogOrFallback(
        openStream: () -> InputStream,
        fileName: String = ZoneContentLoader.DEFAULT_ZONES_FILE,
        enemyRegistry: EnemyRegistry = EnemyCatalog,
        expectedDialogueRefs: List<DialogueInteractableRef> = emptyList(),
        onFallback: ((Exception) -> Unit)? = null
    ): ZoneCatalogSource = loadIntoCatalogOrFallback(
        openStream = openStream,
        fileName = fileName,
        enemyRegistry = enemyRegistry,
        loadExpectedDialogueRefs = { expectedDialogueRefs },
        onFallback = onFallback
    )

    fun loadIntoCatalogOrFallback(
        openStream: () -> InputStream,
        fileName: String = ZoneContentLoader.DEFAULT_ZONES_FILE,
        enemyRegistry: EnemyRegistry = EnemyCatalog,
        loadExpectedDialogueRefs: () -> List<DialogueInteractableRef>,
        onFallback: ((Exception) -> Unit)? = null
    ): ZoneCatalogSource {
        return try {
            val expectedDialogueRefs = loadExpectedDialogueRefs()
            val loaded = openStream().use { stream ->
                ZoneContentLoader.loadFromStream(stream, fileName, enemyRegistry, expectedDialogueRefs)
            }
            RoomRegistry.installLoadedZones(loaded)
            RoomRegistry.activeSource
        } catch (e: Exception) {
            RoomRegistry.resetToFallback()
            onFallback?.invoke(e)
            RoomRegistry.activeSource
        }
    }
}
