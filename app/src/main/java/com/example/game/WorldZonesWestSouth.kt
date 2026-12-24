package com.example.game

internal fun westAndSouthZones(): List<ZoneDefinition> = listOf(
    // WEST 1 — Canyon Pass -> Basalt Fork
    ZoneDefinition(
        id = ZoneId.WEST_1.name,
        title = "Embercrag Foothills",
        subtitle = "Western Ridge · I",
        virtueTheme = "Fire & Passion",
        difficultyLabel = "Medium · Stage 1",
        worldWidth = 920f,
        worldHeight = 820f,
        groundBaseColorArgb = 0xFF1F1215L,
        groundAccentColorArgb = 0xFF391C1BL,
        particleColorArgb = GamePalette.FIRE_RED,
        defaultSpawn = Vec2(800f, 410f),
        walkableRects = listOf(
            RoomRect(470f, 290f, 390f, 240f),
            RoomRect(100f, 110f, 420f, 600f)
        ),
        obstacles = listOf(
            ObstacleRect(250f, 355f, 80f, 95f, ObstacleKind.OBSIDIAN_SPIRE)
        ),
        exits = listOf(
            ZoneExit("E: Havenreach", CardinalDirection.EAST, Vec2(825f, 410f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(130f, 430f), accentColorArgb = GamePalette.BURNISHED_GOLD),
            ZoneExit("W: Switchback", CardinalDirection.WEST, Vec2(135f, 210f), targetZone = ZoneId.WEST_2.name, spawnPos = Vec2(800f, 640f), accentColorArgb = GamePalette.FIRE_RED)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_west_1",
                label = "Scorched Cairn",
                type = InteractableType.LORE_TABLET,
                position = Vec2(310f, 590f),
                accentColorArgb = GamePalette.FIRE_RED,
                dialogueTitle = "Cairn of the Hearth-Spark",
                dialogueBody = "Flame burns brightest and hits hardest—yet reckless Fire AoEs scorch the caster too. Water quenches flame swiftly.",
                loreFlagId = "LORE_WEST_1"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.CINDER_IMP, Vec2(460f, 410f)),
            EnemySpawn(EnemyArchetype.MAGMA_HOUND, Vec2(210f, 230f))
        ),
        compassOrder = 9,
        compassDescription = "West I · Embercrag Foothills",
        compassRegion = "West"
    ),

    // WEST 2 — S-Bend Volcanic Switchback (Mini-Boss unlocks Fire Strong)
    ZoneDefinition(
        id = ZoneId.WEST_2.name,
        title = "Cinder Switchback",
        subtitle = "Western Ridge · II",
        virtueTheme = "Fire & Passion",
        difficultyLabel = "Mini-Boss Trial",
        worldWidth = 920f,
        worldHeight = 840f,
        groundBaseColorArgb = 0xFF221114L,
        groundAccentColorArgb = 0xFF431C1AL,
        particleColorArgb = GamePalette.FIRE_RED,
        defaultSpawn = Vec2(800f, 640f),
        walkableRects = listOf(
            RoomRect(460f, 500f, 400f, 250f),
            RoomRect(340f, 130f, 230f, 620f),
            RoomRect(80f, 110f, 490f, 280f)
        ),
        obstacles = listOf(
            ObstacleRect(250f, 210f, 60f, 60f, ObstacleKind.OBSIDIAN_SPIRE)
        ),
        exits = listOf(
            ZoneExit("E: Foothills", CardinalDirection.EAST, Vec2(825f, 640f), targetZone = ZoneId.WEST_1.name, spawnPos = Vec2(195f, 210f), accentColorArgb = GamePalette.FIRE_RED),
            ZoneExit("W: Ashen Caldera", CardinalDirection.WEST, Vec2(120f, 240f), targetZone = ZoneId.WEST_3.name, spawnPos = Vec2(760f, 430f), accentColorArgb = GamePalette.FIRE_RED)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.CINDER_IMP, Vec2(455f, 450f)),
            EnemySpawn(EnemyArchetype.MINIBOSS_PYRE_SENTINEL, Vec2(260f, 300f))
        ),
        compassOrder = 10,
        compassDescription = "West II · Mini-Boss (Fire Far)",
        compassRegion = "West"
    ),

    // WEST 3 — Caldera Ring around Central Magma Pit
    ZoneDefinition(
        id = ZoneId.WEST_3.name,
        title = "Ashen Caldera",
        subtitle = "Western Ridge · III",
        virtueTheme = "Fire & Passion",
        difficultyLabel = "Med-High · Stage 3",
        worldWidth = 880f,
        worldHeight = 860f,
        groundBaseColorArgb = 0xFF241213L,
        groundAccentColorArgb = 0xFF491E19L,
        particleColorArgb = GamePalette.FIRE_RED,
        defaultSpawn = Vec2(760f, 430f),
        walkableRects = listOf(
            RoomRect(90f, 100f, 700f, 200f),
            RoomRect(90f, 560f, 700f, 200f),
            RoomRect(90f, 100f, 200f, 660f),
            RoomRect(590f, 100f, 200f, 660f)
        ),
        obstacles = listOf(
            ObstacleRect(150f, 260f, 60f, 60f, ObstacleKind.STONE_PILLAR),
            ObstacleRect(650f, 560f, 60f, 60f, ObstacleKind.STONE_PILLAR)
        ),
        exits = listOf(
            ZoneExit("E: Switchback", CardinalDirection.EAST, Vec2(755f, 430f), targetZone = ZoneId.WEST_2.name, spawnPos = Vec2(180f, 240f), accentColorArgb = GamePalette.FIRE_RED),
            ZoneExit("W: Hermit Summit", CardinalDirection.WEST, Vec2(125f, 430f), targetZone = ZoneId.WEST_4.name, spawnPos = Vec2(780f, 430f), accentColorArgb = GamePalette.FIRE_RED)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.MAGMA_HOUND, Vec2(440f, 195f)),
            EnemySpawn(EnemyArchetype.CINDER_IMP, Vec2(190f, 320f))
        ),
        compassOrder = 11,
        compassDescription = "West III · Ashen Caldera",
        compassRegion = "West"
    ),

    // WEST 4 — Hermit's Summit (Fire Boss -> Fire Sigil)
    ZoneDefinition(
        id = ZoneId.WEST_4.name,
        title = "Hermit's Summit",
        subtitle = "The Caldera Forge · IV",
        virtueTheme = "Fire & Passion",
        difficultyLabel = "Cardinal Trial",
        worldWidth = 900f,
        worldHeight = 840f,
        groundBaseColorArgb = 0xFF231113L,
        groundAccentColorArgb = 0xFF471C19L,
        particleColorArgb = GamePalette.FIRE_RED,
        defaultSpawn = Vec2(780f, 430f),
        walkableRects = listOf(
            RoomRect(610f, 300f, 230f, 260f),
            RoomRect(90f, 110f, 560f, 620f)
        ),
        obstacles = listOf(
            ObstacleRect(310f, 210f, 64f, 64f, ObstacleKind.OBSIDIAN_SPIRE),
            ObstacleRect(310f, 565f, 64f, 64f, ObstacleKind.OBSIDIAN_SPIRE)
        ),
        exits = listOf(
            ZoneExit("E: Ashen Caldera", CardinalDirection.EAST, Vec2(805f, 430f), targetZone = ZoneId.WEST_3.name, spawnPos = Vec2(190f, 430f), accentColorArgb = GamePalette.FIRE_RED)
        ),
        interactables = listOf(
            InteractableNode(
                id = "npc_hermit",
                label = "Pyre Hermit",
                type = InteractableType.PYRE_HERMIT,
                position = Vec2(180f, 200f),
                accentColorArgb = GamePalette.FIRE_RED,
                dialogueTitle = "Solon, The Pyre Hermit",
                dialogueBody = "Passion is the courage to act—never the excuse to burn wildly. Face my forge trial cleanly and claim the Sigil of Flame.",
                loreFlagId = "LORE_HERMIT_COUNSEL"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.MAGMA_HOUND, Vec2(460f, 430f)),
            EnemySpawn(EnemyArchetype.BOSS_PYRE_HERMIT, Vec2(230f, 430f))
        ),
        compassOrder = 12,
        compassDescription = "West IV · Hermit's Summit (Fire Sigil)",
        compassRegion = "West"
    ),

    // SOUTH 1 — Stepped Desert Canyon
    ZoneDefinition(
        id = ZoneId.SOUTH_1.name,
        title = "Ironwaste Border",
        subtitle = "Southern Sands · I",
        virtueTheme = "Earth & Stubbornness",
        difficultyLabel = "Med-High · Stage 1",
        worldWidth = 860f,
        worldHeight = 940f,
        groundBaseColorArgb = 0xFF1E1912L,
        groundAccentColorArgb = 0xFF332919L,
        particleColorArgb = GamePalette.EARTH_GREEN,
        defaultSpawn = Vec2(430f, 130f),
        walkableRects = listOf(
            RoomRect(180f, 70f, 500f, 280f),
            RoomRect(310f, 310f, 240f, 280f),
            RoomRect(160f, 550f, 540f, 320f)
        ),
        obstacles = listOf(
            ObstacleRect(250f, 650f, 68f, 68f, ObstacleKind.OBSIDIAN_SPIRE),
            ObstacleRect(540f, 650f, 68f, 68f, ObstacleKind.OBSIDIAN_SPIRE)
        ),
        exits = listOf(
            ZoneExit("N: Havenreach", CardinalDirection.NORTH, Vec2(430f, 105f), targetZone = ZoneId.TOWN_HAVEN.name, spawnPos = Vec2(430f, 720f), accentColorArgb = GamePalette.BURNISHED_GOLD),
            ZoneExit("S: Quarry", CardinalDirection.SOUTH, Vec2(430f, 835f), targetZone = ZoneId.SOUTH_2.name, spawnPos = Vec2(430f, 130f), accentColorArgb = GamePalette.EARTH_GREEN)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_south_1",
                label = "Basalt Monolith",
                type = InteractableType.LORE_TABLET,
                position = Vec2(230f, 200f),
                accentColorArgb = GamePalette.EARTH_GREEN,
                dialogueTitle = "Carving in Unyielding Stone",
                dialogueBody = "Earth fortifies your guard and shatters enemy armor (+30% damage taken). Air cuts swiftly through stubborn stone.",
                loreFlagId = "LORE_SOUTH_1"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.DUNE_STALKER, Vec2(430f, 450f)),
            EnemySpawn(EnemyArchetype.DUNE_STALKER, Vec2(430f, 710f))
        ),
        compassOrder = 13,
        compassDescription = "South I · Ironwaste Border",
        compassRegion = "South"
    ),

    // SOUTH 2 — Twin-Chamber Quarry (Mini-Boss unlocks Earth Strong)
    ZoneDefinition(
        id = ZoneId.SOUTH_2.name,
        title = "Shattered Quarry",
        subtitle = "Southern Sands · II",
        virtueTheme = "Earth & Stubbornness",
        difficultyLabel = "Mini-Boss Trial",
        worldWidth = 860f,
        worldHeight = 940f,
        groundBaseColorArgb = 0xFF1C1B13L,
        groundAccentColorArgb = 0xFF2E2D1BL,
        particleColorArgb = GamePalette.EARTH_GREEN,
        defaultSpawn = Vec2(430f, 130f),
        walkableRects = listOf(
            RoomRect(200f, 70f, 460f, 270f),
            RoomRect(330f, 300f, 200f, 240f),
            RoomRect(140f, 500f, 580f, 370f)
        ),
        obstacles = listOf(
            ObstacleRect(250f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR),
            ObstacleRect(550f, 630f, 64f, 64f, ObstacleKind.STONE_PILLAR)
        ),
        exits = listOf(
            ZoneExit("N: Border", CardinalDirection.NORTH, Vec2(430f, 105f), targetZone = ZoneId.SOUTH_1.name, spawnPos = Vec2(430f, 765f), accentColorArgb = GamePalette.EARTH_GREEN),
            ZoneExit("S: Monolith Way", CardinalDirection.SOUTH, Vec2(430f, 835f), targetZone = ZoneId.SOUTH_3.name, spawnPos = Vec2(430f, 125f), accentColorArgb = GamePalette.EARTH_GREEN)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.DUNE_STALKER, Vec2(430f, 390f)),
            EnemySpawn(EnemyArchetype.MINIBOSS_QUARRY_WARDEN, Vec2(430f, 685f))
        ),
        compassOrder = 14,
        compassDescription = "South II · Mini-Boss (Earth Far)",
        compassRegion = "South"
    ),

    // SOUTH 3 — Hourglass Monolith Corridor
    ZoneDefinition(
        id = ZoneId.SOUTH_3.name,
        title = "Monolith Causeway",
        subtitle = "Southern Sands · III",
        virtueTheme = "Earth & Stubbornness",
        difficultyLabel = "High · Stage 3",
        worldWidth = 860f,
        worldHeight = 940f,
        groundBaseColorArgb = 0xFF1A1812L,
        groundAccentColorArgb = 0xFF2F281AL,
        particleColorArgb = GamePalette.EARTH_GREEN,
        defaultSpawn = Vec2(430f, 125f),
        walkableRects = listOf(
            RoomRect(150f, 70f, 560f, 250f),
            RoomRect(330f, 280f, 200f, 380f),
            RoomRect(150f, 620f, 560f, 260f)
        ),
        obstacles = listOf(
            ObstacleRect(240f, 150f, 56f, 56f, ObstacleKind.OBSIDIAN_SPIRE),
            ObstacleRect(560f, 700f, 56f, 56f, ObstacleKind.OBSIDIAN_SPIRE)
        ),
        exits = listOf(
            ZoneExit("N: Quarry", CardinalDirection.NORTH, Vec2(430f, 105f), targetZone = ZoneId.SOUTH_2.name, spawnPos = Vec2(430f, 770f), accentColorArgb = GamePalette.EARTH_GREEN),
            ZoneExit("S: Iron Bastion", CardinalDirection.SOUTH, Vec2(430f, 845f), targetZone = ZoneId.SOUTH_4.name, spawnPos = Vec2(450f, 125f), accentColorArgb = GamePalette.EARTH_GREEN)
        ),
        interactables = emptyList(),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.DUNE_STALKER, Vec2(430f, 440f)),
            EnemySpawn(EnemyArchetype.BASALT_GOLEM, Vec2(430f, 720f))
        ),
        compassOrder = 15,
        compassDescription = "South III · Monolith Causeway",
        compassRegion = "South"
    ),

    // SOUTH 4 — Iron Bastion (Earth Boss -> Earth Sigil)
    ZoneDefinition(
        id = ZoneId.SOUTH_4.name,
        title = "Iron Bastion",
        subtitle = "Citadel of Stone · IV",
        virtueTheme = "Earth & Stubbornness",
        difficultyLabel = "Cardinal Trial",
        worldWidth = 900f,
        worldHeight = 880f,
        groundBaseColorArgb = 0xFF171612L,
        groundAccentColorArgb = 0xFF2B281EL,
        particleColorArgb = GamePalette.EARTH_GREEN,
        defaultSpawn = Vec2(450f, 125f),
        walkableRects = listOf(
            RoomRect(330f, 70f, 240f, 210f),
            RoomRect(120f, 240f, 660f, 540f)
        ),
        obstacles = listOf(
            ObstacleRect(240f, 380f, 68f, 68f, ObstacleKind.STONE_PILLAR),
            ObstacleRect(592f, 380f, 68f, 68f, ObstacleKind.STONE_PILLAR)
        ),
        exits = listOf(
            ZoneExit("N: Monolith Way", CardinalDirection.NORTH, Vec2(450f, 105f), targetZone = ZoneId.SOUTH_3.name, spawnPos = Vec2(430f, 775f), accentColorArgb = GamePalette.EARTH_GREEN)
        ),
        interactables = listOf(
            InteractableNode(
                id = "lore_south_4",
                label = "Bastion Slab",
                type = InteractableType.LORE_TABLET,
                position = Vec2(230f, 300f),
                accentColorArgb = GamePalette.EARTH_GREEN,
                dialogueTitle = "Code of the Shieldwall",
                dialogueBody = "Tauron stands unyielding. Sunder his armor or strike swiftly with wind to claim the Earth Sigil.",
                loreFlagId = "LORE_SOUTH_BASTION"
            )
        ),
        enemySpawns = listOf(
            EnemySpawn(EnemyArchetype.BASALT_GOLEM, Vec2(450f, 400f)),
            EnemySpawn(EnemyArchetype.BOSS_EARTH_BASTION, Vec2(450f, 625f))
        ),
        compassOrder = 16,
        compassDescription = "South IV · Iron Bastion (Earth Sigil)",
        compassRegion = "South"
    )
)
