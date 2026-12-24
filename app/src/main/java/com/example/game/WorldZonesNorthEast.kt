package com.example.game

internal fun northAndEastZones(): List<ZoneDefinition> = listOf(
    // NORTH 1 — Stepped Ridge -> Wide Terrace
    ZoneDefinition(
        id = ZoneId.NORTH_1.name,
        title = "Zephyr Outskirts",
        subtitle = "Northern Wind Steppe · I",
        virtueTheme = "Air & Tranquility",
        difficultyLabel = "Low · Stage 1",
        worldWidth = 860f,
        worldHeight = 960f,
        groundBaseColorArgb = 0xFF101D24L,
        groundAccentColorArgb = 0xFF1A313CL,
        particleColorArgb = GamePalette.AIR_YELLOW,
        defaultSpawn = Vec2(430f, 840f),
        walkableRects = listOf(
            RoomRect(240f, 620f, 380f, 290f),
            RoomRect(330f, 390f, 200f, 270f),
            RoomRect(130f, 70f, 600f, 360f)
        ),
        obstacles = listOf(
            ObstacleRect(230f, 180f, 68f, 68f, ObstacleKind.SHARP_TREE),
            ObstacleRect(560f, 180f, 68f, 68f, ObstacleKind.SHARP_TREE)
        ),
        exits = listOf(
            ZoneExit("S: Havenreach", CardinalDirection.SOUTH, Vec2(430f, 875f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(430f, 130f), accentColorArgb = GamePalette.BURNISHED_GOLD),
            ZoneExit("N: Windmill Ridge", CardinalDirection.NORTH, Vec2(430f, 110f), targetZone = ZoneId.NORTH_2.name, spawnPos = Vec2(450f, 770f), accentColorArgb = GamePalette.AIR_YELLOW)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_north_1",
                label = "Wind Chime Stele",
                type = InteractableType.LORE_TABLET,
                position = Vec2(210f, 310f),
                accentColorArgb = GamePalette.AIR_YELLOW,
                dialogueTitle = "Inscription of Quiet Breath",
                dialogueBody = "Air calms the storm within—every wind spell mends a fragment of vitality. Beware Flame ahead, for uncontrolled passion scorches tranquil air.",
                loreFlagId = "LORE_NORTH_1"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.BREEZE_WISP, Vec2(430f, 520f)),
            EnemySpawn(EnemyArchetype.GALE_SPRITE, Vec2(430f, 230f))
        ),
        compassOrder = 1,
        compassDescription = "North I · Zephyr Outskirts",
        compassRegion = "North"
    ),

    // NORTH 2 — T-Shaped Ridge (Mini-Boss unlocks Air Strong)
    ZoneDefinition(
        id = ZoneId.NORTH_2.name,
        title = "Windmill Ridge",
        subtitle = "Northern Wind Steppe · II",
        virtueTheme = "Air & Tranquility",
        difficultyLabel = "Mini-Boss Trial",
        worldWidth = 900f,
        worldHeight = 860f,
        groundBaseColorArgb = 0xFF12212AL,
        groundAccentColorArgb = 0xFF1E3846L,
        particleColorArgb = GamePalette.AIR_YELLOW,
        defaultSpawn = Vec2(450f, 770f),
        walkableRects = listOf(
            RoomRect(330f, 390f, 240f, 430f),
            RoomRect(100f, 80f, 700f, 350f)
        ),
        obstacles = listOf(
            ObstacleRect(210f, 190f, 64f, 64f, ObstacleKind.STONE_PILLAR),
            ObstacleRect(626f, 190f, 64f, 64f, ObstacleKind.STONE_PILLAR)
        ),
        exits = listOf(
            ZoneExit("S: Outskirts", CardinalDirection.SOUTH, Vec2(450f, 785f), targetZone = ZoneId.NORTH_1.name, spawnPos = Vec2(430f, 165f), accentColorArgb = GamePalette.AIR_YELLOW),
            ZoneExit("N: Cloudbridge", CardinalDirection.NORTH, Vec2(450f, 115f), targetZone = ZoneId.NORTH_3.name, spawnPos = Vec2(430f, 850f), accentColorArgb = GamePalette.AIR_YELLOW)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.BREEZE_WISP, Vec2(240f, 300f)),
            EnemySpawn(EnemyArchetype.MINIBOSS_GALE_HERALD, Vec2(450f, 240f))
        ),
        compassOrder = 2,
        compassDescription = "North II · Mini-Boss (Air Far)",
        compassRegion = "North"
    ),

    // NORTH 3 — Twin Sky Islands + Narrow Skybridge
    ZoneDefinition(
        id = ZoneId.NORTH_3.name,
        title = "Cloudbridge Steps",
        subtitle = "Skyward Approach · III",
        virtueTheme = "Air & Tranquility",
        difficultyLabel = "Low-Mid · Stage 3",
        worldWidth = 860f,
        worldHeight = 960f,
        groundBaseColorArgb = 0xFF13202EL,
        groundAccentColorArgb = 0xFF21364DL,
        particleColorArgb = GamePalette.AIR_YELLOW,
        defaultSpawn = Vec2(430f, 850f),
        walkableRects = listOf(
            RoomRect(150f, 600f, 560f, 310f),
            RoomRect(350f, 310f, 160f, 330f),
            RoomRect(150f, 70f, 560f, 290f)
        ),
        obstacles = listOf(
            ObstacleRect(240f, 700f, 58f, 58f, ObstacleKind.SHARP_TREE),
            ObstacleRect(560f, 140f, 58f, 58f, ObstacleKind.STONE_PILLAR)
        ),
        exits = listOf(
            ZoneExit("S: Windmill Ridge", CardinalDirection.SOUTH, Vec2(430f, 875f), targetZone = ZoneId.NORTH_2.name, spawnPos = Vec2(450f, 175f), accentColorArgb = GamePalette.AIR_YELLOW),
            ZoneExit("N: Skyward Castle", CardinalDirection.NORTH, Vec2(430f, 105f), targetZone = ZoneId.NORTH_4.name, spawnPos = Vec2(460f, 790f), accentColorArgb = GamePalette.AIR_YELLOW)
        ),
        interactables = listOf(
            InteractableNode(
                id = "hearth_north_3",
                label = "Sky Shrine",
                type = InteractableType.HEARTH_FOUNTAIN,
                position = Vec2(620f, 755f),
                accentColorArgb = GamePalette.AIR_YELLOW
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.GALE_SPRITE, Vec2(430f, 470f)),
            EnemySpawn(EnemyArchetype.CASTLE_SENTINEL, Vec2(430f, 210f))
        ),
        compassOrder = 3,
        compassDescription = "North III · Cloudbridge Steps",
        compassRegion = "North"
    ),

    // NORTH 4 — Skyward Castle (Air Boss -> Air Sigil)
    ZoneDefinition(
        id = ZoneId.NORTH_4.name,
        title = "Skyward Castle",
        subtitle = "Bastion of Still Air · IV",
        virtueTheme = "Air & Tranquility",
        difficultyLabel = "Cardinal Trial",
        worldWidth = 920f,
        worldHeight = 880f,
        groundBaseColorArgb = 0xFF131B29L,
        groundAccentColorArgb = 0xFF213148L,
        particleColorArgb = GamePalette.AIR_YELLOW,
        defaultSpawn = Vec2(460f, 790f),
        walkableRects = listOf(
            RoomRect(330f, 590f, 260f, 240f),
            RoomRect(110f, 90f, 700f, 540f)
        ),
        obstacles = listOf(
            ObstacleRect(220f, 200f, 64f, 180f, ObstacleKind.CASTLE_WALL),
            ObstacleRect(636f, 200f, 64f, 180f, ObstacleKind.CASTLE_WALL)
        ),
        exits = listOf(
            ZoneExit("S: Cloudbridge", CardinalDirection.SOUTH, Vec2(460f, 800f), targetZone = ZoneId.NORTH_3.name, spawnPos = Vec2(430f, 165f), accentColorArgb = GamePalette.AIR_YELLOW)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_castle_4",
                label = "Castle Plinth",
                type = InteractableType.LORE_TABLET,
                position = Vec2(370f, 690f),
                accentColorArgb = GamePalette.AIR_YELLOW,
                dialogueTitle = "Steward's Decree",
                dialogueBody = "Aurelia keeps the high battlements calm. Meet her stillness with steady breath—and never mistake apathy for peace.",
                loreFlagId = "LORE_CASTLE_STILLNESS"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.CASTLE_SENTINEL, Vec2(460f, 460f)),
            EnemySpawn(EnemyArchetype.BOSS_CASTLE_STEWARD, Vec2(460f, 220f))
        ),
        compassOrder = 4,
        compassDescription = "North IV · Skyward Castle (Air Sigil)",
        compassRegion = "North"
    ),

    // EAST 1 — L-Shaped Coastal Sandbar
    ZoneDefinition(
        id = ZoneId.EAST_1.name,
        title = "Tideglass Shallows",
        subtitle = "Eastern Reef · I",
        virtueTheme = "Water & Fluidity",
        difficultyLabel = "Med-Low · Stage 1",
        worldWidth = 920f,
        worldHeight = 840f,
        groundBaseColorArgb = 0xFF0E1D2BL,
        groundAccentColorArgb = 0xFF14384FL,
        particleColorArgb = GamePalette.WATER_BLUE,
        defaultSpawn = Vec2(125f, 620f),
        walkableRects = listOf(
            RoomRect(60f, 470f, 440f, 280f),
            RoomRect(280f, 120f, 260f, 630f),
            RoomRect(280f, 120f, 580f, 270f)
        ),
        obstacles = listOf(
            ObstacleRect(370f, 390f, 70f, 70f, ObstacleKind.CORAL_REEF)
        ),
        exits = listOf(
            ZoneExit("W: Havenreach", CardinalDirection.WEST, Vec2(95f, 620f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(720f, 430f), accentColorArgb = GamePalette.BURNISHED_GOLD),
            ZoneExit("E: Sunken Pier", CardinalDirection.EAST, Vec2(815f, 255f), targetZone = ZoneId.EAST_2.name, spawnPos = Vec2(120f, 420f), accentColorArgb = GamePalette.WATER_BLUE)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_east_1",
                label = "Tideglass Shell",
                type = InteractableType.LORE_TABLET,
                position = Vec2(420f, 610f),
                accentColorArgb = GamePalette.WATER_BLUE,
                dialogueTitle = "Hymn of the Ebb",
                dialogueBody = "Water chills fierce beasts and hastens your stride—use that agility to slip behind slower foes. Beware Stone, for earth dams the tide.",
                loreFlagId = "LORE_EAST_1"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.TIDE_SNAPPER, Vec2(410f, 260f)),
            EnemySpawn(EnemyArchetype.DRIFT_PHANTASM, Vec2(650f, 255f))
        ),
        compassOrder = 5,
        compassDescription = "East I · Tideglass Shallows",
        compassRegion = "East"
    ),

    // EAST 2 — Pier Walkway + Sunken Arena (Mini-Boss unlocks Water Strong)
    ZoneDefinition(
        id = ZoneId.EAST_2.name,
        title = "Sunken Pier",
        subtitle = "Eastern Reef · II",
        virtueTheme = "Water & Fluidity",
        difficultyLabel = "Mini-Boss Trial",
        worldWidth = 900f,
        worldHeight = 800f,
        groundBaseColorArgb = 0xFF0C2133L,
        groundAccentColorArgb = 0xFF17405DL,
        particleColorArgb = GamePalette.WATER_BLUE,
        defaultSpawn = Vec2(120f, 420f),
        walkableRects = listOf(
            RoomRect(60f, 320f, 300f, 200f),
            RoomRect(320f, 130f, 520f, 540f)
        ),
        obstacles = listOf(
            ObstacleRect(470f, 210f, 66f, 66f, ObstacleKind.CORAL_REEF),
            ObstacleRect(470f, 520f, 66f, 66f, ObstacleKind.CORAL_REEF)
        ),
        exits = listOf(
            ZoneExit("W: Shallows", CardinalDirection.WEST, Vec2(95f, 420f), targetZone = ZoneId.EAST_1.name, spawnPos = Vec2(755f, 255f), accentColorArgb = GamePalette.WATER_BLUE),
            ZoneExit("E: Riptide Way", CardinalDirection.EAST, Vec2(805f, 400f), targetZone = ZoneId.EAST_3.name, spawnPos = Vec2(125f, 620f), accentColorArgb = GamePalette.WATER_BLUE)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.TIDE_SNAPPER, Vec2(440f, 400f)),
            EnemySpawn(EnemyArchetype.MINIBOSS_REEF_STALKER, Vec2(650f, 400f))
        ),
        compassOrder = 6,
        compassDescription = "East II · Mini-Boss (Water Far)",
        compassRegion = "East"
    ),

    // EAST 3 — Zig-Zag Stepping-Stone Causeway
    ZoneDefinition(
        id = ZoneId.EAST_3.name,
        title = "Riptide Causeway",
        subtitle = "Eastern Reef · III",
        virtueTheme = "Water & Fluidity",
        difficultyLabel = "Medium · Stage 3",
        worldWidth = 1040f,
        worldHeight = 820f,
        groundBaseColorArgb = 0xFF0C1A29L,
        groundAccentColorArgb = 0xFF16354EL,
        particleColorArgb = GamePalette.WATER_BLUE,
        defaultSpawn = Vec2(125f, 620f),
        walkableRects = listOf(
            RoomRect(60f, 460f, 300f, 280f),
            RoomRect(320f, 520f, 180f, 150f),
            RoomRect(460f, 250f, 260f, 420f),
            RoomRect(680f, 280f, 150f, 150f),
            RoomRect(790f, 140f, 210f, 360f)
        ),
        obstacles = listOf(
            ObstacleRect(555f, 420f, 60f, 60f, ObstacleKind.CORAL_REEF)
        ),
        exits = listOf(
            ZoneExit("W: Sunken Pier", CardinalDirection.WEST, Vec2(100f, 620f), targetZone = ZoneId.EAST_2.name, spawnPos = Vec2(745f, 400f), accentColorArgb = GamePalette.WATER_BLUE),
            ZoneExit("E: Abyssal Grotto", CardinalDirection.EAST, Vec2(955f, 320f), targetZone = ZoneId.EAST_4.name, spawnPos = Vec2(140f, 420f), accentColorArgb = GamePalette.WATER_BLUE)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.DRIFT_PHANTASM, Vec2(590f, 330f)),
            EnemySpawn(EnemyArchetype.TIDE_SNAPPER, Vec2(880f, 320f))
        ),
        compassOrder = 7,
        compassDescription = "East III · Riptide Causeway",
        compassRegion = "East"
    ),

    // EAST 4 — Abyssal Grotto (Water Boss -> Water Sigil)
    ZoneDefinition(
        id = ZoneId.EAST_4.name,
        title = "Abyssal Grotto",
        subtitle = "Sanctum of Shifting Tide · IV",
        virtueTheme = "Water & Fluidity",
        difficultyLabel = "Cardinal Trial",
        worldWidth = 900f,
        worldHeight = 840f,
        groundBaseColorArgb = 0xFF0A1626L,
        groundAccentColorArgb = 0xFF143150L,
        particleColorArgb = GamePalette.WATER_BLUE,
        defaultSpawn = Vec2(140f, 420f),
        walkableRects = listOf(
            RoomRect(70f, 290f, 240f, 260f),
            RoomRect(260f, 100f, 560f, 640f)
        ),
        obstacles = listOf(
            ObstacleRect(430f, 210f, 70f, 70f, ObstacleKind.CORAL_REEF),
            ObstacleRect(430f, 560f, 70f, 70f, ObstacleKind.CORAL_REEF)
        ),
        exits = listOf(
            ZoneExit("W: Causeway", CardinalDirection.WEST, Vec2(105f, 420f), targetZone = ZoneId.EAST_3.name, spawnPos = Vec2(890f, 320f), accentColorArgb = GamePalette.WATER_BLUE)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_east_4",
                label = "Siren Altar",
                type = InteractableType.LORE_TABLET,
                position = Vec2(210f, 340f),
                accentColorArgb = GamePalette.WATER_BLUE,
                dialogueTitle = "Oath of the Current",
                dialogueBody = "Nerissa bends every wave to test resolve. Stay mobile—fluidity answers force with graceful motion.",
                loreFlagId = "LORE_EAST_GROTTO"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.DRIFT_PHANTASM, Vec2(460f, 420f)),
            EnemySpawn(EnemyArchetype.BOSS_TIDAL_SIREN, Vec2(690f, 420f))
        ),
        compassOrder = 8,
        compassDescription = "East IV · Abyssal Grotto (Water Sigil)",
        compassRegion = "East"
    )
)
