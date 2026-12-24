package com.example.game

data class EnemySpawn(
    val archetype: EnemyArchetype,
    val position: Vec2
)

data class ZoneDefinition(
    val id: ZoneId,
    val title: String,
    val subtitle: String,
    val virtueTheme: String,
    val difficultyLabel: String,
    val worldWidth: Float,
    val worldHeight: Float,
    val groundBaseColorArgb: Long,
    val groundAccentColorArgb: Long,
    val particleColorArgb: Long,
    val defaultSpawn: Vec2,
    val isSafeZone: Boolean = false,
    val isLairCorruptionActive: Boolean = false,
    val walkableRects: List<RoomRect>,
    val obstacles: List<ObstacleRect>,
    val exits: List<ZoneExit>,
    val interactables: List<InteractableNode>,
    val enemySpawns: List<EnemySpawn>
)

enum class ZoneCatalogSource {
    BUILTIN_FALLBACK,
    ASSET_JSON
}

interface ZoneRegistry {
    val allZones: List<ZoneDefinition>
    fun get(id: ZoneId): ZoneDefinition
    fun parseOrDefault(raw: String): ZoneId
}

class MapZoneRegistry(
    zones: List<ZoneDefinition>
) : ZoneRegistry {
    override val allZones: List<ZoneDefinition> = zones.toList()
    private val byId: Map<ZoneId, ZoneDefinition>

    init {
        require(allZones.isNotEmpty()) {
            "ZoneRegistry must not be empty."
        }
        val map = LinkedHashMap<ZoneId, ZoneDefinition>(allZones.size)
        val seenInteractableIds = HashSet<String>()
        for (zone in allZones) {
            require(zone.title.isNotBlank()) { "Zone '${zone.id.name}' title must not be blank." }
            require(zone.subtitle.isNotBlank()) { "Zone '${zone.id.name}' subtitle must not be blank." }
            require(zone.virtueTheme.isNotBlank()) { "Zone '${zone.id.name}' virtueTheme must not be blank." }
            require(zone.difficultyLabel.isNotBlank()) { "Zone '${zone.id.name}' difficultyLabel must not be blank." }
            require(zone.worldWidth.isFinite() && zone.worldWidth > 0f) {
                "Zone '${zone.id.name}' worldWidth must be > 0."
            }
            require(zone.worldHeight.isFinite() && zone.worldHeight > 0f) {
                "Zone '${zone.id.name}' worldHeight must be > 0."
            }
            require(zone.walkableRects.isNotEmpty()) {
                "Zone '${zone.id.name}' walkableRects must not be empty."
            }
            zone.walkableRects.forEach { rect ->
                require(rect.width.isFinite() && rect.width > 0f && rect.height.isFinite() && rect.height > 0f) {
                    "Zone '${zone.id.name}' contains non-positive RoomRect dimensions."
                }
            }
            zone.obstacles.forEach { obs ->
                require(obs.width.isFinite() && obs.width > 0f && obs.height.isFinite() && obs.height > 0f) {
                    "Zone '${zone.id.name}' contains non-positive ObstacleRect dimensions."
                }
            }
            zone.exits.forEach { exit ->
                require(exit.label.isNotBlank()) { "Zone '${zone.id.name}' exit label must not be blank." }
                require(exit.radius.isFinite() && exit.radius > 0f) {
                    "Zone '${zone.id.name}' exit '${exit.label}' radius must be > 0."
                }
            }
            zone.interactables.forEach { node ->
                require(node.id.isNotBlank()) { "Zone '${zone.id.name}' interactable id must not be blank." }
                require(seenInteractableIds.add(node.id)) {
                    "Duplicate interactable id '${node.id}' in ZoneRegistry."
                }
                require(node.label.isNotBlank()) { "Interactable '${node.id}' label must not be blank." }
                require(node.radius.isFinite() && node.radius > 0f) {
                    "Interactable '${node.id}' radius must be > 0."
                }
            }
            require(map.put(zone.id, zone) == null) {
                "Duplicate zone id '${zone.id.name}' in ZoneRegistry."
            }
        }
        for (required in ZoneId.entries) {
            require(required in map) {
                "Missing required zone definition '${required.name}' in ZoneRegistry."
            }
        }
        byId = map
    }

    override fun get(id: ZoneId): ZoneDefinition = byId.getValue(id)

    override fun parseOrDefault(raw: String): ZoneId = WorldZones.parseOrDefault(raw)
}

object WorldZones : ZoneRegistry {
    private val builtinMap: Map<ZoneId, ZoneDefinition> = (
        listOf(
            // CENTER — HAVENREACH VILLAGE (Cross-shaped plaza + Veiled Mirror Portal)
            ZoneDefinition(
                id = ZoneId.TOWN_HAVEN,
                title = "Havenreach Square",
                subtitle = "Sanctuary at the Crossroads",
                virtueTheme = "Balance & Refuge",
                difficultyLabel = "Safe Haven",
                worldWidth = 860f,
                worldHeight = 860f,
                groundBaseColorArgb = 0xFF151926L,
                groundAccentColorArgb = 0xFF242D42L,
                particleColorArgb = GamePalette.BURNISHED_GOLD,
                defaultSpawn = Vec2(430f, 515f),
                isSafeZone = true,
                walkableRects = listOf(
                    RoomRect(290f, 60f, 280f, 740f),
                    RoomRect(60f, 290f, 740f, 280f),
                    RoomRect(180f, 180f, 500f, 500f)
                ),
                obstacles = listOf(
                    ObstacleRect(215f, 215f, 84f, 68f, ObstacleKind.TOWN_HOUSE),
                    ObstacleRect(560f, 215f, 84f, 68f, ObstacleKind.TOWN_HOUSE),
                    ObstacleRect(215f, 575f, 84f, 68f, ObstacleKind.TOWN_HOUSE),
                    ObstacleRect(560f, 575f, 84f, 68f, ObstacleKind.TOWN_HOUSE)
                ),
                exits = listOf(
                    ZoneExit("N: Zephyr Outskirts", CardinalDirection.NORTH, Vec2(430f, 95f), targetZone = ZoneId.NORTH_1, spawnPos = Vec2(430f, 840f), accentColorArgb = GamePalette.AIR_YELLOW),
                    ZoneExit("E: Tideglass Shallows", CardinalDirection.EAST, Vec2(765f, 430f), targetZone = ZoneId.EAST_1, spawnPos = Vec2(125f, 620f), accentColorArgb = GamePalette.WATER_BLUE),
                    ZoneExit("W: Embercrag Foothills", CardinalDirection.WEST, Vec2(95f, 430f), targetZone = ZoneId.WEST_1, spawnPos = Vec2(800f, 410f), accentColorArgb = GamePalette.FIRE_RED),
                    ZoneExit("S: Ironwaste Border", CardinalDirection.SOUTH, Vec2(430f, 765f), targetZone = ZoneId.SOUTH_1, spawnPos = Vec2(430f, 130f), accentColorArgb = GamePalette.EARTH_GREEN)
                ),
                interactables = listOf(
                    InteractableNode(
                        id = "npc_elder",
                        label = "Elder Maren",
                        type = InteractableType.ELDER_DIALOGUE,
                        position = Vec2(430f, 285f),
                        accentColorArgb = GamePalette.BURNISHED_GOLD,
                        dialogueTitle = "Elder Maren — Keeper of the Compass",
                        dialogueBody = "Four virtues anchor our realm: Tranquility North, Fluidity East, Passion West, and Stubbornness South.\n\nEach path stretches across four zones. Defeat the Stage-2 guardian to awaken that element's Strong spell, then claim the Stage-4 Sigil. Once all four Sigils shine, the Mirror Portal in our square will open to Malakor's Sanctum."
                    ),
                    InteractableNode(
                        id = "altar_spellwright",
                        label = "Spellwright Altar",
                        type = InteractableType.SPELLWRIGHT_ALTAR,
                        position = Vec2(280f, 430f),
                        accentColorArgb = GamePalette.NEUTRAL_GRAY
                    ),
                    InteractableNode(
                        id = "hearth_fountain",
                        label = "Hearth Fountain",
                        type = InteractableType.HEARTH_FOUNTAIN,
                        position = Vec2(580f, 430f),
                        accentColorArgb = GamePalette.EMERALD_VITAL
                    ),
                    InteractableNode(
                        id = "portal_obsidian",
                        label = "Mirror Portal",
                        type = InteractableType.MIRROR_PORTAL,
                        position = Vec2(430f, 430f),
                        accentColorArgb = GamePalette.BURNISHED_GOLD
                    )
                ),
                enemySpawns = emptyList()
            ),

            // FINAL PORTAL SANCTUM — Unlocked from Havenreach Square at 4/4 Sigils
            ZoneDefinition(
                id = ZoneId.FINAL_SANCTUM,
                title = "The Obsidian Sanctum",
                subtitle = "Mirror Beyond the Village",
                virtueTheme = "Misuse of All Four",
                difficultyLabel = "Final Reckoning",
                worldWidth = 920f,
                worldHeight = 960f,
                groundBaseColorArgb = 0xFF0D0B14L,
                groundAccentColorArgb = 0xFF1D172BL,
                particleColorArgb = GamePalette.NEUTRAL_GRAY,
                defaultSpawn = Vec2(460f, 145f),
                isLairCorruptionActive = true,
                walkableRects = listOf(
                    RoomRect(330f, 70f, 260f, 240f),
                    RoomRect(120f, 260f, 680f, 520f),
                    RoomRect(240f, 190f, 440f, 680f)
                ),
                obstacles = listOf(
                    ObstacleRect(250f, 360f, 60f, 60f, ObstacleKind.OBSIDIAN_SPIRE),
                    ObstacleRect(610f, 360f, 60f, 60f, ObstacleKind.OBSIDIAN_SPIRE),
                    ObstacleRect(250f, 630f, 60f, 60f, ObstacleKind.OBSIDIAN_SPIRE),
                    ObstacleRect(610f, 630f, 60f, 60f, ObstacleKind.OBSIDIAN_SPIRE)
                ),
                exits = listOf(
                    ZoneExit("Return: Havenreach", CardinalDirection.NORTH, Vec2(460f, 105f), targetZone = ZoneId.TOWN_HAVEN, spawnPos = Vec2(430f, 515f), accentColorArgb = GamePalette.BURNISHED_GOLD)
                ),
                interactables = listOf(
                    InteractableNode(
                        id = "lore_lair_mirror",
                        label = "Cracked Mirror",
                        type = InteractableType.LORE_TABLET,
                        position = Vec2(215f, 520f),
                        accentColorArgb = GamePalette.NEUTRAL_GRAY,
                        dialogueTitle = "A Whisper in the Glass",
                        dialogueBody = "Here, stillness freezes breath, currents pull the trusting underfoot, fervor turns to blind ruin, and stone refuses mercy.",
                        loreFlagId = "LORE_LAIR_MIRROR"
                    )
                ),
                enemySpawns = listOf(
                    EnemySpawn(EnemyArchetype.HOLLOW_ACOLYTE, Vec2(330f, 440f)),
                    EnemySpawn(EnemyArchetype.HOLLOW_ACOLYTE, Vec2(590f, 440f)),
                    EnemySpawn(EnemyArchetype.BOSS_HOLLOW_SOVEREIGN, Vec2(460f, 660f))
                )
            )
        ) + northAndEastZones() + westAndSouthZones()
    ).associateBy { it.id }

    val builtinZones: List<ZoneDefinition> = ZoneId.entries.map { builtinMap.getValue(it) }

    @Volatile
    private var baseZonesById: Map<ZoneId, ZoneDefinition> = builtinMap

    @Volatile
    private var baseZonesOrdered: List<ZoneDefinition> = builtinZones

    @Volatile
    private var resolvedZonesById: Map<ZoneId, ZoneDefinition> = builtinMap

    @Volatile
    private var resolvedZonesOrdered: List<ZoneDefinition> = builtinZones

    @Volatile
    var activeSource: ZoneCatalogSource = ZoneCatalogSource.BUILTIN_FALLBACK
        private set

    override val allZones: List<ZoneDefinition>
        get() = resolvedZonesOrdered

    override fun get(id: ZoneId): ZoneDefinition = resolvedZonesById.getValue(id)

    @Synchronized
    fun installLoadedZones(zones: List<ZoneDefinition>) {
        val validated = MapZoneRegistry(zones)
        val ordered = validated.allZones
        val byId = ordered.associateBy { it.id }
        val (resolvedMap, resolvedList) = buildResolvedZones(
            source = ZoneCatalogSource.ASSET_JSON,
            baseOrdered = ordered,
            baseById = byId
        )
        baseZonesOrdered = ordered
        baseZonesById = byId
        resolvedZonesOrdered = resolvedList
        resolvedZonesById = resolvedMap
        activeSource = ZoneCatalogSource.ASSET_JSON
    }

    @Synchronized
    fun resetToFallback() {
        val (resolvedMap, resolvedList) = buildResolvedZones(
            source = ZoneCatalogSource.BUILTIN_FALLBACK,
            baseOrdered = builtinZones,
            baseById = builtinMap
        )
        baseZonesOrdered = builtinZones
        baseZonesById = builtinMap
        resolvedZonesOrdered = resolvedList
        resolvedZonesById = resolvedMap
        activeSource = ZoneCatalogSource.BUILTIN_FALLBACK
    }

    @Synchronized
    fun refreshDialogueOverlays() {
        val (resolvedMap, resolvedList) = buildResolvedZones(
            source = activeSource,
            baseOrdered = baseZonesOrdered,
            baseById = baseZonesById
        )
        resolvedZonesOrdered = resolvedList
        resolvedZonesById = resolvedMap
    }

    private fun buildResolvedZones(
        source: ZoneCatalogSource,
        baseOrdered: List<ZoneDefinition>,
        baseById: Map<ZoneId, ZoneDefinition>
    ): Pair<Map<ZoneId, ZoneDefinition>, List<ZoneDefinition>> {
        if (
            source == ZoneCatalogSource.BUILTIN_FALLBACK &&
            DialogueCatalog.activeSource == DialogueCatalogSource.BUILTIN_FALLBACK
        ) {
            return baseById to baseOrdered
        }
        val resolvedList = baseOrdered.map { zone -> applyDialogueOverlays(zone) }
        return resolvedList.associateBy { it.id } to resolvedList
    }

    private fun applyDialogueOverlays(base: ZoneDefinition): ZoneDefinition {
        var updatedInteractables: MutableList<InteractableNode>? = null
        base.interactables.forEachIndexed { index, node ->
            if (node.type in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES) {
                val entry = DialogueCatalog.findByInteractableId(node.id)
                if (
                    entry != null &&
                    (entry.title != node.dialogueTitle || entry.body != node.dialogueBody || entry.loreFlagId != node.loreFlagId)
                ) {
                    val list = updatedInteractables ?: base.interactables.toMutableList().also {
                        updatedInteractables = it
                    }
                    list[index] = node.copy(
                        dialogueTitle = entry.title,
                        dialogueBody = entry.body,
                        loreFlagId = entry.loreFlagId
                    )
                }
            }
        }
        return updatedInteractables?.let { base.copy(interactables = it) } ?: base
    }

    internal fun builtinDialogueRefs(): List<DialogueInteractableRef> =
        builtinMap.values.flatMap { zone ->
            zone.interactables
                .filter { it.type in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES }
                .map { node ->
                    DialogueInteractableRef(
                        zoneId = zone.id,
                        interactableId = node.id,
                        category = node.type
                    )
                }
        }

    internal fun dialogueInteractableRefs(): List<DialogueInteractableRef> =
        baseZonesOrdered.flatMap { zone ->
            zone.interactables
                .filter { it.type in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES }
                .map { node ->
                    DialogueInteractableRef(
                        zoneId = zone.id,
                        interactableId = node.id,
                        category = node.type
                    )
                }
        }

    internal fun builtinDialogueEntries(): List<DialogueEntry> =
        builtinMap.values.flatMap { zone ->
            zone.interactables
                .filter { it.type in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES }
                .map { node ->
                    DialogueEntry(
                        id = node.id,
                        interactableId = node.id,
                        zoneId = zone.id,
                        category = node.type,
                        title = node.dialogueTitle,
                        body = node.dialogueBody,
                        loreFlagId = node.loreFlagId
                    )
                }
        }

    override fun parseOrDefault(raw: String): ZoneId {
        ZoneId.entries.firstOrNull { it.name == raw }?.let { return it }
        return when (raw) {
            "NORTH_PLAINS" -> ZoneId.NORTH_1
            "NORTH_CASTLE" -> ZoneId.NORTH_4
            "EAST_BEACH" -> ZoneId.EAST_1
            "WEST_MOUNTAIN" -> ZoneId.WEST_1
            "WEST_SUMMIT" -> ZoneId.WEST_4
            "SOUTH_DESERT" -> ZoneId.SOUTH_1
            "SOUTH_LAIR" -> ZoneId.FINAL_SANCTUM
            else -> ZoneId.TOWN_HAVEN
        }
    }
}
