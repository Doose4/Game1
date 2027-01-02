package com.example.game.content

import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.environment.BreakableObjectDef
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PhaseAvailability
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PressurePlateMode
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.TerrainKind
import com.example.game.environment.TerrainPermission
import com.example.game.environment.TerrainRegion
import com.example.game.environment.VisualBounds
import com.example.game.environment.WildlifeCritterDef
import com.example.game.movement.CollisionSystem

/**
 * Non-fatal validation warning (for example, an optional visual asset key missing from the
 * active registry, where rendering safely falls back to geometry).
 */
data class ZoneValidationWarning(
    val file: String,
    val zoneId: String,
    val field: String,
    val message: String
) {
    override fun toString(): String = "WARN [$file -> $zoneId.$field] $message"
}

data class VisualBoundsJsonDto(
    val width: Float? = null,
    val height: Float? = null,
    val spriteKey: String? = null
)

data class TerrainPermissionJsonDto(
    val allowPlayer: Boolean? = null,
    val allowEnemy: Boolean? = null,
    val allowBoulder: Boolean? = null
)

data class TerrainRegionJsonDto(
    val id: String? = null,
    val rect: RoomRectJsonDto? = null,
    val kind: String? = null,
    val permissionPreset: String? = null,
    val permission: TerrainPermissionJsonDto? = null,
    val visualKey: String? = null,
    val phaseCondition: String? = null
)

data class MovableBoulderJsonDto(
    val id: String? = null,
    val initialPos: Vec2JsonDto? = null,
    val collisionRadius: Float? = null,
    val sizeCategory: String? = null,
    val visualBounds: VisualBoundsJsonDto? = null,
    val puzzleId: String? = null,
    val completedPos: Vec2JsonDto? = null,
    val completedPositions: List<Vec2JsonDto?>? = null,
    val phaseCondition: String? = null
)

data class BreakableObjectJsonDto(
    val id: String? = null,
    val kind: String? = null,
    val position: Vec2JsonDto? = null,
    val collisionRadius: Float? = null,
    val sizeCategory: String? = null,
    val visualBounds: VisualBoundsJsonDto? = null,
    val revealedRewardId: String? = null,
    val puzzleId: String? = null,
    val phaseCondition: String? = null
)

data class PressurePlateJsonDto(
    val id: String? = null,
    val position: Vec2JsonDto? = null,
    val radius: Float? = null,
    val visualBounds: VisualBoundsJsonDto? = null,
    val puzzleId: String? = null,
    val allowPlayer: Boolean? = null,
    val allowEnemy: Boolean? = null,
    val allowBoulder: Boolean? = null,
    val phaseCondition: String? = null,
    val activationMode: String? = null
)

data class RewardJsonDto(
    val id: String? = null,
    val position: Vec2JsonDto? = null,
    val radius: Float? = null,
    val visualBounds: VisualBoundsJsonDto? = null,
    val aesAmount: Long? = null,
    val startsHidden: Boolean? = null,
    val revealedByBreakableId: String? = null,
    val revealedByPuzzleId: String? = null,
    val phaseCondition: String? = null
)

data class PuzzleJsonDto(
    val id: String? = null,
    val requiredPlateIds: List<String?>? = null,
    val continuousOccupancy: Boolean? = null,
    val permanent: Boolean? = null,
    val completedBoulderPositions: Map<String, Vec2JsonDto?>? = null,
    val revealedRewardId: String? = null,
    val prerequisitePuzzleIds: List<String?>? = null,
    val phaseCondition: String? = null,
    val requiredBoulderPositions: Map<String, Vec2JsonDto?>? = null,
    val boulderDestinationTolerance: Float? = null,
    val boulderSettleDurationSec: Float? = null
)

data class WildlifeCritterJsonDto(
    val id: String? = null,
    val kind: String? = null,
    val initialPos: Vec2JsonDto? = null,
    val triggerRadius: Float? = null,
    val fleeSpeed: Float? = null,
    val escapeWaypoints: List<Vec2JsonDto?>? = null,
    val revealedRewardId: String? = null,
    val phaseCondition: String? = null
)

data class EnvironmentJsonDto(
    val terrainRegions: List<TerrainRegionJsonDto?>? = null,
    val boulders: List<MovableBoulderJsonDto?>? = null,
    val breakables: List<BreakableObjectJsonDto?>? = null,
    val plates: List<PressurePlateJsonDto?>? = null,
    val puzzles: List<PuzzleJsonDto?>? = null,
    val rewards: List<RewardJsonDto?>? = null,
    val wildlife: List<WildlifeCritterJsonDto?>? = null
)

/**
 * Pure-Kotlin validator/converter for optional room-level environmental JSON blocks loaded
 * through [ZoneContentLoader] using the existing Moshi pipeline.
 */
object EnvironmentContentValidator {

    private val PERMISSION_PRESETS: Map<String, TerrainPermission> = mapOf(
        "ALL_ALLOWED" to TerrainPermission.ALL_ALLOWED,
        "BRIDGE" to TerrainPermission.BRIDGE,
        "IMPASSABLE" to TerrainPermission.IMPASSABLE
    )

    private val BREAKABLE_KINDS: Set<EnvironmentalObjectKind> = setOf(
        EnvironmentalObjectKind.BREAKABLE_BRANCH,
        EnvironmentalObjectKind.BREAKABLE_BRAMBLE
    )

    fun validateAndConvert(
        dto: EnvironmentJsonDto?,
        fileName: String,
        zoneId: String,
        walkableRects: List<RoomRect>?,
        obstacles: List<com.example.game.ObstacleRect>?,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): RoomEnvironmentDef {
        if (dto == null) return RoomEnvironmentDef.EMPTY

        val terrainRegions = parseTerrainRegions(dto.terrainRegions, fileName, zoneId, knownVisualKeys, errors, warnings)
        val boulders = parseBoulders(dto.boulders, fileName, zoneId, knownVisualKeys, errors, warnings)
        val breakables = parseBreakables(dto.breakables, fileName, zoneId, knownVisualKeys, errors, warnings)
        val plates = parsePlates(dto.plates, fileName, zoneId, knownVisualKeys, errors, warnings)
        val rewards = parseRewards(dto.rewards, fileName, zoneId, knownVisualKeys, errors, warnings)
        val puzzles = parsePuzzles(dto.puzzles, fileName, zoneId, errors)
        val wildlife = parseWildlife(dto.wildlife, fileName, zoneId, errors)

        val boulderById = boulders.associateBy { it.id }
        val breakableById = breakables.associateBy { it.id }
        val plateById = plates.associateBy { it.id }
        val rewardById = rewards.associateBy { it.id }
        val puzzleById = puzzles.associateBy { it.id }

        // Cross-reference validation within the room.
        boulders.forEachIndexed { idx, b ->
            val field = "environment.boulders[$idx]"
            if (b.puzzleId != null && b.puzzleId !in puzzleById) {
                errors += err(fileName, zoneId, "$field.puzzleId", "Boulder '${b.id}' references missing puzzleId '${b.puzzleId}'.")
            }
            val allCompleted = b.resolvedCompletedPositions()
            allCompleted.forEachIndexed { posIdx, pos ->
                validateCompletedBoulderPosition(
                    pos = pos,
                    boulder = b,
                    terrainRegions = terrainRegions,
                    walkableRects = walkableRects,
                    obstacles = obstacles,
                    fileName = fileName,
                    zoneId = zoneId,
                    field = "$field.completedPositions[$posIdx]",
                    errors = errors
                )
            }
        }

        breakables.forEachIndexed { idx, br ->
            val field = "environment.breakables[$idx]"
            if (br.puzzleId != null && br.puzzleId !in puzzleById) {
                errors += err(fileName, zoneId, "$field.puzzleId", "Breakable '${br.id}' references missing puzzleId '${br.puzzleId}'.")
            }
            if (br.revealedRewardId != null && br.revealedRewardId !in rewardById) {
                errors += err(fileName, zoneId, "$field.revealedRewardId", "Breakable '${br.id}' references missing revealedRewardId '${br.revealedRewardId}'.")
            }
        }

        plates.forEachIndexed { idx, pl ->
            val field = "environment.plates[$idx]"
            if (pl.puzzleId != null && pl.puzzleId !in puzzleById) {
                errors += err(fileName, zoneId, "$field.puzzleId", "Pressure plate '${pl.id}' references missing puzzleId '${pl.puzzleId}'.")
            }
        }

        rewards.forEachIndexed { idx, rw ->
            val field = "environment.rewards[$idx]"
            if (rw.revealedByBreakableId != null && rw.revealedByBreakableId !in breakableById) {
                errors += err(fileName, zoneId, "$field.revealedByBreakableId", "Reward '${rw.id}' references missing revealedByBreakableId '${rw.revealedByBreakableId}'.")
            }
            if (rw.revealedByPuzzleId != null && rw.revealedByPuzzleId !in puzzleById) {
                errors += err(fileName, zoneId, "$field.revealedByPuzzleId", "Reward '${rw.id}' references missing revealedByPuzzleId '${rw.revealedByPuzzleId}'.")
            }
        }

        puzzles.forEachIndexed { idx, pz ->
            val field = "environment.puzzles[$idx]"
            pz.requiredPlateIds.forEach { plateId ->
                if (plateId !in plateById) {
                    errors += err(fileName, zoneId, "$field.requiredPlateIds", "Puzzle '${pz.id}' references missing plateId '$plateId'.")
                }
            }
            if (pz.revealedRewardId != null && pz.revealedRewardId !in rewardById) {
                errors += err(fileName, zoneId, "$field.revealedRewardId", "Puzzle '${pz.id}' references missing revealedRewardId '${pz.revealedRewardId}'.")
            }
            pz.prerequisitePuzzleIds.forEach { prereqId ->
                if (prereqId == pz.id) {
                    errors += err(fileName, zoneId, "$field.prerequisitePuzzleIds", "Puzzle '${pz.id}' cannot depend on itself.")
                } else if (prereqId !in puzzleById) {
                    errors += err(fileName, zoneId, "$field.prerequisitePuzzleIds", "Puzzle '${pz.id}' references missing prerequisitePuzzleId '$prereqId'.")
                }
            }
            pz.completedBoulderPositions.forEach { (boulderId, pos) ->
                val boulder = boulderById[boulderId]
                if (boulder == null) {
                    errors += err(
                        fileName,
                        zoneId,
                        "$field.completedBoulderPositions.$boulderId",
                        "Puzzle '${pz.id}' references missing boulder '$boulderId'."
                    )
                } else {
                    validateCompletedBoulderPosition(
                        pos = pos,
                        boulder = boulder,
                        terrainRegions = terrainRegions,
                        walkableRects = walkableRects,
                        obstacles = obstacles,
                        fileName = fileName,
                        zoneId = zoneId,
                        field = "$field.completedBoulderPositions.$boulderId",
                        errors = errors
                    )
                }
            }
            pz.requiredBoulderPositions.forEach { (boulderId, pos) ->
                val boulder = boulderById[boulderId]
                if (boulder == null) {
                    errors += err(
                        fileName,
                        zoneId,
                        "$field.requiredBoulderPositions.$boulderId",
                        "Puzzle '${pz.id}' references missing boulder '$boulderId'."
                    )
                } else {
                    validateCompletedBoulderPosition(
                        pos = pos,
                        boulder = boulder,
                        terrainRegions = terrainRegions,
                        walkableRects = walkableRects,
                        obstacles = obstacles,
                        fileName = fileName,
                        zoneId = zoneId,
                        field = "$field.requiredBoulderPositions.$boulderId",
                        errors = errors
                    )
                }
            }
        }
        warnIfBridgeOverlapsImpassableTerrain(terrainRegions, fileName, zoneId, warnings)

        wildlife.forEachIndexed { idx, critter ->
            val field = "environment.wildlife[$idx]"
            if (critter.revealedRewardId != null && critter.revealedRewardId !in rewardById) {
                errors += err(
                    fileName,
                    zoneId,
                    "$field.revealedRewardId",
                    "Wildlife '${critter.id}' references missing revealedRewardId '${critter.revealedRewardId}'."
                )
            }
        }

        detectCircularPuzzleDependencies(puzzles, puzzleById, fileName, zoneId, errors)

        return RoomEnvironmentDef(
            terrainRegions = terrainRegions,
            boulders = boulders,
            breakables = breakables,
            plates = plates,
            puzzles = puzzles,
            rewards = rewards,
            wildlife = wildlife
        )
    }

    private fun parseWildlife(
        rawList: List<WildlifeCritterJsonDto?>?,
        fileName: String,
        zoneId: String,
        errors: MutableList<ZoneValidationError>
    ): List<WildlifeCritterDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<WildlifeCritterDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.wildlife[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Wildlife entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "wildlife", errors)
            val kind = dto.kind?.trim()?.takeIf { it.isNotEmpty() } ?: "ARMADILLO"
            val initialPos = parseVec2(dto.initialPos, fileName, zoneId, "$field.initialPos", errors)
            val triggerRadius = if (dto.triggerRadius != null) {
                requirePositiveFloat(dto.triggerRadius, fileName, zoneId, "$field.triggerRadius", errors)
            } else {
                100f
            }
            val fleeSpeed = if (dto.fleeSpeed != null) {
                requirePositiveFloat(dto.fleeSpeed, fileName, zoneId, "$field.fleeSpeed", errors)
            } else {
                165f
            }
            val waypoints = if (dto.escapeWaypoints != null) {
                dto.escapeWaypoints.mapIndexedNotNull { wpIdx, wpDto ->
                    parseVec2(wpDto, fileName, zoneId, "$field.escapeWaypoints[$wpIdx]", errors)
                }
            } else {
                emptyList()
            }
            val revealedRewardId = dto.revealedRewardId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && initialPos != null && triggerRadius != null && fleeSpeed != null) {
                result += WildlifeCritterDef(
                    id = id,
                    kind = kind,
                    initialPos = initialPos,
                    triggerRadius = triggerRadius,
                    fleeSpeed = fleeSpeed,
                    escapeWaypoints = waypoints,
                    revealedRewardId = revealedRewardId,
                    phaseCondition = phaseCondition
                )
            }
        }
        return result
    }

    private fun parseTerrainRegions(
        rawList: List<TerrainRegionJsonDto?>?,
        fileName: String,
        zoneId: String,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<TerrainRegion> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<TerrainRegion>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.terrainRegions[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Terrain region entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "terrainRegion", errors)
            val rect = parseRect(dto.rect, fileName, zoneId, "$field.rect", errors)
            val kind = if (dto.kind != null) {
                parseEnum<TerrainKind>(dto.kind, fileName, zoneId, "$field.kind", errors)
            } else {
                TerrainKind.SOLID_GROUND
            }
            val permission = parseTerrainPermission(dto.permissionPreset, dto.permission, kind, fileName, zoneId, field, errors)
            val visualKey = dto.visualKey?.trim()?.takeIf { it.isNotEmpty() }
            warnIfUnknownVisualKey(visualKey, knownVisualKeys, fileName, zoneId, "$field.visualKey", id ?: field, warnings)
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && rect != null && kind != null && permission != null) {
                result += TerrainRegion(
                    id = id,
                    rect = rect,
                    kind = kind,
                    permission = permission,
                    visualKey = visualKey,
                    phaseCondition = phaseCondition
                )
            }
        }
        return result
    }

    private fun parseBoulders(
        rawList: List<MovableBoulderJsonDto?>?,
        fileName: String,
        zoneId: String,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<MovableBoulderDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<MovableBoulderDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.boulders[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Boulder entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "boulder", errors)
            val initialPos = parseVec2(dto.initialPos, fileName, zoneId, "$field.initialPos", errors)
            val radius = if (dto.collisionRadius != null) {
                requirePositiveFloat(dto.collisionRadius, fileName, zoneId, "$field.collisionRadius", errors)
            } else {
                22f
            }
            val sizeCategory = if (dto.sizeCategory != null) {
                parseEnum<SizeCategory>(dto.sizeCategory, fileName, zoneId, "$field.sizeCategory", errors)
            } else {
                SizeCategory.MEDIUM
            }
            val visualBounds = parseVisualBounds(
                dto.visualBounds,
                defaultWidth = 48f,
                defaultHeight = 48f,
                knownVisualKeys = knownVisualKeys,
                objectLabel = id ?: field,
                fileName = fileName,
                zoneId = zoneId,
                field = "$field.visualBounds",
                errors = errors,
                warnings = warnings
            )
            val completedPos = if (dto.completedPos != null) {
                parseVec2(dto.completedPos, fileName, zoneId, "$field.completedPos", errors)
            } else {
                null
            }
            val completedPositions = mutableListOf<Vec2>()
            dto.completedPositions?.forEachIndexed { pIdx, pDto ->
                if (pDto == null) {
                    errors += err(fileName, zoneId, "$field.completedPositions[$pIdx]", "Completed position entry must not be null.")
                } else {
                    parseVec2(pDto, fileName, zoneId, "$field.completedPositions[$pIdx]", errors)?.let(completedPositions::add)
                }
            }
            if (completedPositions.isEmpty() && completedPos != null) {
                completedPositions += completedPos
            }
            val puzzleId = dto.puzzleId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && initialPos != null && radius != null && sizeCategory != null && visualBounds != null) {
                result += MovableBoulderDef(
                    id = id,
                    initialPos = initialPos,
                    collisionRadius = radius,
                    sizeCategory = sizeCategory,
                    visualBounds = visualBounds,
                    puzzleId = puzzleId,
                    completedPos = completedPos ?: completedPositions.firstOrNull(),
                    completedPositions = completedPositions,
                    phaseCondition = phaseCondition
                )
            }
        }
        return result
    }

    private fun parseBreakables(
        rawList: List<BreakableObjectJsonDto?>?,
        fileName: String,
        zoneId: String,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<BreakableObjectDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<BreakableObjectDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.breakables[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Breakable entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "breakable", errors)
            val kind = if (dto.kind != null) {
                val parsed = parseEnum<EnvironmentalObjectKind>(dto.kind, fileName, zoneId, "$field.kind", errors)
                if (parsed != null && parsed !in BREAKABLE_KINDS) {
                    errors += err(
                        fileName,
                        zoneId,
                        "$field.kind",
                        "Breakable '$id' kind must be BREAKABLE_BRANCH or BREAKABLE_BRAMBLE (got '${parsed.name}')."
                    )
                    null
                } else {
                    parsed
                }
            } else {
                EnvironmentalObjectKind.BREAKABLE_BRANCH
            }
            val position = parseVec2(dto.position, fileName, zoneId, "$field.position", errors)
            val radius = if (dto.collisionRadius != null) {
                requirePositiveFloat(dto.collisionRadius, fileName, zoneId, "$field.collisionRadius", errors)
            } else {
                20f
            }
            val sizeCategory = if (dto.sizeCategory != null) {
                parseEnum<SizeCategory>(dto.sizeCategory, fileName, zoneId, "$field.sizeCategory", errors)
            } else {
                SizeCategory.SMALL
            }
            val visualBounds = parseVisualBounds(
                dto.visualBounds,
                defaultWidth = 44f,
                defaultHeight = 44f,
                knownVisualKeys = knownVisualKeys,
                objectLabel = id ?: field,
                fileName = fileName,
                zoneId = zoneId,
                field = "$field.visualBounds",
                errors = errors,
                warnings = warnings
            )
            val revealedRewardId = dto.revealedRewardId?.trim()?.takeIf { it.isNotEmpty() }
            val puzzleId = dto.puzzleId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && kind != null && position != null && radius != null && sizeCategory != null && visualBounds != null) {
                result += BreakableObjectDef(
                    id = id,
                    kind = kind,
                    position = position,
                    collisionRadius = radius,
                    sizeCategory = sizeCategory,
                    visualBounds = visualBounds,
                    revealedRewardId = revealedRewardId,
                    puzzleId = puzzleId,
                    phaseCondition = phaseCondition
                )
            }
        }
        return result
    }

    private fun parsePlates(
        rawList: List<PressurePlateJsonDto?>?,
        fileName: String,
        zoneId: String,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<PressurePlateDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<PressurePlateDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.plates[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Pressure plate entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "plate", errors)
            val position = parseVec2(dto.position, fileName, zoneId, "$field.position", errors)
            val radius = if (dto.radius != null) {
                requirePositiveFloat(dto.radius, fileName, zoneId, "$field.radius", errors)
            } else {
                24f
            }
            val visualBounds = parseVisualBounds(
                dto.visualBounds,
                defaultWidth = 50f,
                defaultHeight = 50f,
                knownVisualKeys = knownVisualKeys,
                objectLabel = id ?: field,
                fileName = fileName,
                zoneId = zoneId,
                field = "$field.visualBounds",
                errors = errors,
                warnings = warnings
            )
            val puzzleId = dto.puzzleId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            val activationMode = if (dto.activationMode != null) {
                parseEnum<PressurePlateMode>(dto.activationMode, fileName, zoneId, "$field.activationMode", errors)
            } else {
                PressurePlateMode.CONSTANT_PRESSURE
            }
            if (id != null && position != null && radius != null && visualBounds != null && activationMode != null) {
                result += PressurePlateDef(
                    id = id,
                    position = position,
                    radius = radius,
                    visualBounds = visualBounds,
                    puzzleId = puzzleId,
                    allowPlayer = dto.allowPlayer ?: true,
                    allowEnemy = dto.allowEnemy ?: true,
                    allowBoulder = dto.allowBoulder ?: true,
                    phaseCondition = phaseCondition,
                    activationMode = activationMode
                )
            }
        }
        return result
    }

    private fun parseRewards(
        rawList: List<RewardJsonDto?>?,
        fileName: String,
        zoneId: String,
        knownVisualKeys: Set<String>?,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): List<RewardDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<RewardDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.rewards[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Reward entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "reward", errors)
            val position = parseVec2(dto.position, fileName, zoneId, "$field.position", errors)
            val radius = if (dto.radius != null) {
                requirePositiveFloat(dto.radius, fileName, zoneId, "$field.radius", errors)
            } else {
                24f
            }
            val visualBounds = parseVisualBounds(
                dto.visualBounds,
                defaultWidth = 32f,
                defaultHeight = 32f,
                knownVisualKeys = knownVisualKeys,
                objectLabel = id ?: field,
                fileName = fileName,
                zoneId = zoneId,
                field = "$field.visualBounds",
                errors = errors,
                warnings = warnings
            )
            val aesAmount = dto.aesAmount ?: 0L
            val aesValid = aesAmount >= 0L
            if (!aesValid) {
                errors += err(
                    fileName,
                    zoneId,
                    "$field.aesAmount",
                    "Reward '${id ?: field}' aesAmount must be >= 0 (got $aesAmount)."
                )
            }
            val revealedByBreakableId = dto.revealedByBreakableId?.trim()?.takeIf { it.isNotEmpty() }
            val revealedByPuzzleId = dto.revealedByPuzzleId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && position != null && radius != null && visualBounds != null && aesValid) {
                result += RewardDef(
                    id = id,
                    position = position,
                    radius = radius,
                    visualBounds = visualBounds,
                    aesAmount = aesAmount,
                    startsHidden = dto.startsHidden ?: (revealedByBreakableId != null || revealedByPuzzleId != null),
                    revealedByBreakableId = revealedByBreakableId,
                    revealedByPuzzleId = revealedByPuzzleId,
                    phaseCondition = phaseCondition
                )
            }
        }
        return result
    }

    private fun parsePuzzles(
        rawList: List<PuzzleJsonDto?>?,
        fileName: String,
        zoneId: String,
        errors: MutableList<ZoneValidationError>
    ): List<PuzzleDef> {
        if (rawList.isNullOrEmpty()) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<PuzzleDef>(rawList.size)
        rawList.forEachIndexed { idx, dto ->
            val field = "environment.puzzles[$idx]"
            if (dto == null) {
                errors += err(fileName, zoneId, field, "Puzzle entry must not be null.")
                return@forEachIndexed
            }
            val id = requireUniqueId(dto.id, seenIds, fileName, zoneId, "$field.id", "puzzle", errors)
            val requiredPlateIds = LinkedHashSet<String>()
            dto.requiredPlateIds?.forEachIndexed { pIdx, plateId ->
                val trimmed = plateId?.trim()
                if (trimmed.isNullOrEmpty()) {
                    errors += err(fileName, zoneId, "$field.requiredPlateIds[$pIdx]", "Required plate id must not be blank or null.")
                } else if (!requiredPlateIds.add(trimmed)) {
                    errors += err(fileName, zoneId, "$field.requiredPlateIds[$pIdx]", "Duplicate plate id '$trimmed' in puzzle '${id ?: field}'.")
                }
            }
            val requiredBoulderPositions = LinkedHashMap<String, Vec2>()
            dto.requiredBoulderPositions?.forEach { (boulderId, posDto) ->
                val key = boulderId.trim()
                if (key.isEmpty()) {
                    errors += err(fileName, zoneId, "$field.requiredBoulderPositions", "Boulder id key must not be blank.")
                } else {
                    parseVec2(posDto, fileName, zoneId, "$field.requiredBoulderPositions.$key", errors)?.let {
                        requiredBoulderPositions[key] = it
                    }
                }
            }
            val tolerance = if (dto.boulderDestinationTolerance != null) {
                requirePositiveFloat(dto.boulderDestinationTolerance, fileName, zoneId, "$field.boulderDestinationTolerance", errors)
            } else {
                PuzzleDef.DEFAULT_BOULDER_DESTINATION_TOLERANCE
            }
            if (requiredPlateIds.isEmpty() && requiredBoulderPositions.isEmpty()) {
                errors += err(
                    fileName,
                    zoneId,
                    "$field.requiredPlateIds",
                    "Puzzle '${id ?: field}' must declare at least one requiredPlateId or requiredBoulderPositions entry."
                )
            }
            val prereqIds = LinkedHashSet<String>()
            dto.prerequisitePuzzleIds?.forEachIndexed { pIdx, prereq ->
                val trimmed = prereq?.trim()
                if (trimmed.isNullOrEmpty()) {
                    errors += err(fileName, zoneId, "$field.prerequisitePuzzleIds[$pIdx]", "Prerequisite puzzle id must not be blank or null.")
                } else {
                    prereqIds.add(trimmed)
                }
            }
            val completedBoulderPositions = LinkedHashMap<String, Vec2>()
            dto.completedBoulderPositions?.forEach { (boulderId, posDto) ->
                val key = boulderId.trim()
                if (key.isEmpty()) {
                    errors += err(fileName, zoneId, "$field.completedBoulderPositions", "Boulder id key must not be blank.")
                } else {
                    parseVec2(posDto, fileName, zoneId, "$field.completedBoulderPositions.$key", errors)?.let {
                        completedBoulderPositions[key] = it
                    }
                }
            }
            val settleDurationSec = if (dto.boulderSettleDurationSec != null) {
                val raw = dto.boulderSettleDurationSec
                if (!raw.isFinite() || raw < 0f) {
                    errors += err(fileName, zoneId, "$field.boulderSettleDurationSec", "boulderSettleDurationSec must be a finite non-negative number (got $raw).")
                    null
                } else {
                    raw
                }
            } else {
                PuzzleDef.DEFAULT_BOULDER_SETTLE_DURATION_SEC
            }
            val revealedRewardId = dto.revealedRewardId?.trim()?.takeIf { it.isNotEmpty() }
            val phaseCondition = normalizePhase(dto.phaseCondition)
            if (id != null && tolerance != null && settleDurationSec != null && (requiredPlateIds.isNotEmpty() || requiredBoulderPositions.isNotEmpty())) {
                result += PuzzleDef(
                    id = id,
                    requiredPlateIds = requiredPlateIds,
                    continuousOccupancy = dto.continuousOccupancy ?: true,
                    permanent = dto.permanent ?: true,
                    completedBoulderPositions = completedBoulderPositions,
                    revealedRewardId = revealedRewardId,
                    prerequisitePuzzleIds = prereqIds,
                    phaseCondition = phaseCondition,
                    requiredBoulderPositions = requiredBoulderPositions,
                    boulderDestinationTolerance = tolerance,
                    boulderSettleDurationSec = settleDurationSec
                )
            }
        }
        return result
    }

    private fun warnIfBridgeOverlapsImpassableTerrain(
        terrainRegions: List<TerrainRegion>,
        fileName: String,
        zoneId: String,
        warnings: MutableList<ZoneValidationWarning>
    ) {
        for (bridge in terrainRegions) {
            if (bridge.kind != TerrainKind.BRIDGE || !bridge.permission.allowPlayer) continue
            for (other in terrainRegions) {
                if (other.id == bridge.id || other.permission.allowPlayer) continue
                val overlapX = bridge.rect.x < other.rect.x + other.rect.width &&
                    bridge.rect.x + bridge.rect.width > other.rect.x
                val overlapY = bridge.rect.y < other.rect.y + other.rect.height &&
                    bridge.rect.y + bridge.rect.height > other.rect.y
                if (!overlapX || !overlapY) continue
                val sameOrGlobalPhase = bridge.phaseCondition == null ||
                    other.phaseCondition == null ||
                    bridge.phaseCondition == other.phaseCondition
                if (sameOrGlobalPhase) {
                    warnings += ZoneValidationWarning(
                        file = fileName,
                        zoneId = zoneId,
                        field = "environment.terrainRegions.${bridge.id}",
                        message = "Player-permitted bridge '${bridge.id}' overlaps player-impassable region '${other.id}'; overlapping area will block player travel."
                    )
                }
            }
        }
    }

    private fun validateCompletedBoulderPosition(
        pos: Vec2,
        boulder: MovableBoulderDef,
        terrainRegions: List<TerrainRegion>,
        walkableRects: List<RoomRect>?,
        obstacles: List<com.example.game.ObstacleRect>?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ) {
        if (!pos.x.isFinite() || !pos.y.isFinite()) {
            errors += err(fileName, zoneId, field, "Boulder '${boulder.id}' completed position must be finite.")
            return
        }
        if (walkableRects != null && walkableRects.isNotEmpty() && obstacles != null) {
            if (CollisionSystem.isPointBlocked(pos, boulder.collisionRadius, walkableRects, obstacles)) {
                errors += err(
                    fileName,
                    zoneId,
                    field,
                    "Boulder '${boulder.id}' completed position (${pos.x}, ${pos.y}) is blocked by void or obstacle for radius ${boulder.collisionRadius}."
                )
            }
        }
        for (region in terrainRegions) {
            if (!region.permission.allowBoulder && CollisionSystem.circleIntersectsRect(pos, boulder.collisionRadius, region.rect)) {
                errors += err(
                    fileName,
                    zoneId,
                    field,
                    "Boulder '${boulder.id}' completed position (${pos.x}, ${pos.y}) overlaps boulder-restricted terrain '${region.id}'."
                )
            }
        }
    }

    private fun detectCircularPuzzleDependencies(
        puzzles: List<PuzzleDef>,
        puzzleById: Map<String, PuzzleDef>,
        fileName: String,
        zoneId: String,
        errors: MutableList<ZoneValidationError>
    ) {
        val visiting = HashSet<String>()
        val visited = HashSet<String>()
        val reported = HashSet<String>()

        fun dfs(id: String, trail: List<String>) {
            if (id in visited) return
            if (!visiting.add(id)) {
                val cycleStart = trail.indexOf(id).coerceAtLeast(0)
                val cycle = (trail.subList(cycleStart, trail.size) + id).joinToString(" -> ")
                if (reported.add(cycle)) {
                    errors += err(
                        fileName,
                        zoneId,
                        "environment.puzzles.$id.prerequisitePuzzleIds",
                        "Circular puzzle dependency detected: $cycle."
                    )
                }
                return
            }
            val puzzle = puzzleById[id] ?: return
            for (prereq in puzzle.prerequisitePuzzleIds) {
                if (prereq != id && prereq in puzzleById) {
                    dfs(prereq, trail + id)
                }
            }
            visiting.remove(id)
            visited.add(id)
        }

        for (puzzle in puzzles) {
            if (puzzle.id !in visited) dfs(puzzle.id, emptyList())
        }
    }

    private fun parseTerrainPermission(
        preset: String?,
        explicit: TerrainPermissionJsonDto?,
        kind: TerrainKind?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): TerrainPermission? {
        if (explicit != null) {
            return TerrainPermission(
                allowPlayer = explicit.allowPlayer ?: true,
                allowEnemy = explicit.allowEnemy ?: true,
                allowBoulder = explicit.allowBoulder ?: true
            )
        }
        val trimmedPreset = preset?.trim()
        if (!trimmedPreset.isNullOrEmpty()) {
            val match = PERMISSION_PRESETS[trimmedPreset]
            if (match == null) {
                errors += err(
                    fileName,
                    zoneId,
                    "$field.permissionPreset",
                    "Unknown terrain permissionPreset '$trimmedPreset' (allowed: ${PERMISSION_PRESETS.keys.joinToString()})."
                )
                return null
            }
            return match
        }
        return when (kind) {
            TerrainKind.BRIDGE -> TerrainPermission.BRIDGE
            TerrainKind.WATER_HAZARD, TerrainKind.RESTRICTED -> TerrainPermission.IMPASSABLE
            TerrainKind.SOLID_GROUND, null -> TerrainPermission.ALL_ALLOWED
        }
    }

    private fun parseVisualBounds(
        dto: VisualBoundsJsonDto?,
        defaultWidth: Float,
        defaultHeight: Float,
        knownVisualKeys: Set<String>?,
        objectLabel: String,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>,
        warnings: MutableList<ZoneValidationWarning>
    ): VisualBounds? {
        if (dto == null) return VisualBounds(width = defaultWidth, height = defaultHeight)
        val width = if (dto.width != null) requirePositiveFloat(dto.width, fileName, zoneId, "$field.width", errors) else defaultWidth
        val height = if (dto.height != null) requirePositiveFloat(dto.height, fileName, zoneId, "$field.height", errors) else defaultHeight
        val spriteKey = dto.spriteKey?.trim()?.takeIf { it.isNotEmpty() }
        warnIfUnknownVisualKey(spriteKey, knownVisualKeys, fileName, zoneId, "$field.spriteKey", objectLabel, warnings)
        return if (width != null && height != null) VisualBounds(width = width, height = height, spriteKey = spriteKey) else null
    }

    internal fun warnIfUnknownVisualKey(
        visualKey: String?,
        knownVisualKeys: Set<String>?,
        fileName: String,
        zoneId: String,
        field: String,
        objectLabel: String,
        warnings: MutableList<ZoneValidationWarning>
    ) {
        if (visualKey != null && knownVisualKeys != null && visualKey !in knownVisualKeys) {
            warnings += ZoneValidationWarning(
                file = fileName,
                zoneId = zoneId,
                field = field,
                message = "Object '$objectLabel' references unknown visual key '$visualKey'; falling back to geometric rendering."
            )
        }
    }

    private fun normalizePhase(raw: String?): String? {
        val trimmed = raw?.trim()
        return when {
            trimmed.isNullOrEmpty() -> null
            trimmed == PhaseAvailability.PHASE_ALL -> PhaseAvailability.PHASE_ALL
            else -> trimmed
        }
    }

    private fun requireUniqueId(
        raw: String?,
        seenIds: MutableSet<String>,
        fileName: String,
        zoneId: String,
        field: String,
        kindLabel: String,
        errors: MutableList<ZoneValidationError>
    ): String? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += err(fileName, zoneId, field, "Missing or blank required $kindLabel id.")
            return null
        }
        if (!seenIds.add(trimmed)) {
            errors += err(fileName, zoneId, field, "Duplicate $kindLabel id '$trimmed' in room '$zoneId'.")
            return null
        }
        return trimmed
    }

    private fun parseRect(
        dto: RoomRectJsonDto?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): RoomRect? {
        if (dto == null) {
            errors += err(fileName, zoneId, field, "Missing required rectangle object.")
            return null
        }
        val x = requireFiniteFloat(dto.x, fileName, zoneId, "$field.x", errors)
        val y = requireFiniteFloat(dto.y, fileName, zoneId, "$field.y", errors)
        val width = requirePositiveFloat(dto.width, fileName, zoneId, "$field.width", errors)
        val height = requirePositiveFloat(dto.height, fileName, zoneId, "$field.height", errors)
        return if (x != null && y != null && width != null && height != null) RoomRect(x, y, width, height) else null
    }

    private fun parseVec2(
        dto: Vec2JsonDto?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Vec2? {
        if (dto == null) {
            errors += err(fileName, zoneId, field, "Missing required coordinate object.")
            return null
        }
        val x = requireFiniteFloat(dto.x, fileName, zoneId, "$field.x", errors)
        val y = requireFiniteFloat(dto.y, fileName, zoneId, "$field.y", errors)
        return if (x != null && y != null) Vec2(x, y) else null
    }

    private fun requireFiniteFloat(
        value: Float?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Float? {
        if (value == null) {
            errors += err(fileName, zoneId, field, "Missing required numeric field.")
            return null
        }
        if (!value.isFinite()) {
            errors += err(fileName, zoneId, field, "Numeric field must be finite (got $value).")
            return null
        }
        return value
    }

    private fun requirePositiveFloat(
        value: Float?,
        fileName: String,
        zoneId: String,
        field: String,
        errors: MutableList<ZoneValidationError>
    ): Float? {
        if (value == null) {
            errors += err(fileName, zoneId, field, "Missing required numeric field.")
            return null
        }
        if (!value.isFinite() || value <= 0f) {
            errors += err(fileName, zoneId, field, "Numeric field must be finite and > 0 (got $value).")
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
            errors += err(fileName, zoneId, field, "Missing or blank enum field.")
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += err(fileName, zoneId, field, "Unknown value '$trimmed' (allowed: ${values.joinToString { it.name }}).")
        }
        return match
    }

    private fun err(file: String, zoneId: String, field: String, message: String) =
        ZoneValidationError(file = file, zoneId = zoneId, field = field, message = message)
}
