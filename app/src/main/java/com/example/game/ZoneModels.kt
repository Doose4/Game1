package com.example.game

import com.example.game.environment.RoomEnvironmentDef

/**
 * Reusable room/zone schema and registry definitions shared across production rooms,
 * Training Grounds, JSON content loaders, and rendering.
 */
data class RoomEntrance(
    val id: String,
    val spawnPos: Vec2,
    val facing: Vec2 = Vec2(0f, -1f)
)

data class EnemySpawn(
    val enemyId: String,
    val position: Vec2,
    val placementId: String? = null
) {
    fun resolvedPlacementId(zoneId: String, index: Int): String {
        val explicit = placementId?.trim()?.takeIf { it.isNotEmpty() }
        return if (explicit != null) {
            com.example.game.environment.RoomScopedIds.scope(zoneId, explicit)
        } else {
            "PL_${zoneId.replace('.', '_')}_$index"
        }
    }
}

data class ZoneDefinition(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val virtueTheme: String = "",
    val difficultyLabel: String = "",
    val worldWidth: Float,
    val worldHeight: Float,
    val groundBaseColorArgb: Long,
    val groundAccentColorArgb: Long,
    val particleColorArgb: Long,
    val defaultSpawn: Vec2,
    val isSafeZone: Boolean = false,
    val isLairCorruptionActive: Boolean = false,
    val walkableRects: List<RoomRect>,
    val obstacles: List<ObstacleRect> = emptyList(),
    val exits: List<ZoneExit> = emptyList(),
    val interactables: List<InteractableNode> = emptyList(),
    val enemySpawns: List<EnemySpawn> = emptyList(),
    val compassOrder: Int? = null,
    val compassDescription: String? = null,
    val compassRegion: String? = null,
    val floorVisualKey: String? = null,
    val dungeonId: String? = null,
    val sectionId: String? = null,
    val checkpointId: String? = null,
    val entrances: List<RoomEntrance> = emptyList(),
    val isLockedEncounter: Boolean = false,
    val isHometown: Boolean = false,
    val allowLiveCombat: Boolean = true,
    val isOpeningDefeatExempt: Boolean = false,
    val environment: RoomEnvironmentDef = RoomEnvironmentDef.EMPTY,
    val retryCheckpointRoomId: String? = null,
    val retryCheckpointEntranceId: String? = null
)

enum class ZoneCatalogSource {
    BUILTIN_FALLBACK,
    ASSET_JSON
}

object ZoneIdRules {
    val ZONE_ID_PATTERN: Regex = Regex("^[A-Za-z0-9_.]+$")

    fun isValidZoneIdFormat(id: String): Boolean = ZONE_ID_PATTERN.matches(id)
}

interface ZoneRegistry {
    val allZones: List<ZoneDefinition>
    fun findById(id: String): ZoneDefinition?
    fun get(id: String): ZoneDefinition
}

class MapZoneRegistry(
    zones: List<ZoneDefinition>
) : ZoneRegistry {
    override val allZones: List<ZoneDefinition> = zones.toList()
    private val byId: Map<String, ZoneDefinition>

    init {
        val map = LinkedHashMap<String, ZoneDefinition>(allZones.size)
        for (zone in allZones) {
            require(ZoneIdRules.isValidZoneIdFormat(zone.id)) {
                "Zone id '${zone.id}' must match ${ZoneIdRules.ZONE_ID_PATTERN.pattern}."
            }
            require(map.put(zone.id, zone) == null) {
                "Duplicate zone id '${zone.id}'."
            }
        }
        byId = map
    }

    override fun findById(id: String): ZoneDefinition? = byId[id]

    override fun get(id: String): ZoneDefinition =
        byId[id] ?: throw NoSuchElementException("Unknown zone id '$id'.")
}

/**
 * Minimal runtime registry containing the active production rooms (currently 13.1.01).
 * Additional rooms can be installed from validated JSON via [ZoneCatalogLoader].
 */
object RoomRegistry : ZoneRegistry {
    val builtinRooms: List<ZoneDefinition> = listOf(OpeningAdventureRoom.createDefinition())
    private val builtinRegistry: MapZoneRegistry = MapZoneRegistry(builtinRooms)

    @Volatile
    private var activeRegistry: MapZoneRegistry = builtinRegistry

    @Volatile
    var activeSource: ZoneCatalogSource = ZoneCatalogSource.BUILTIN_FALLBACK
        private set

    override val allZones: List<ZoneDefinition>
        get() = activeRegistry.allZones

    override fun findById(id: String): ZoneDefinition? = activeRegistry.findById(id)

    override fun get(id: String): ZoneDefinition = activeRegistry.get(id)

    @Synchronized
    fun installLoadedZones(zones: List<ZoneDefinition>) {
        require(zones.isNotEmpty()) { "Loaded zone catalog must not be empty." }
        activeRegistry = MapZoneRegistry(zones)
        activeSource = ZoneCatalogSource.ASSET_JSON
    }

    @Synchronized
    fun resetToFallback() {
        activeRegistry = builtinRegistry
        activeSource = ZoneCatalogSource.BUILTIN_FALLBACK
    }
}
