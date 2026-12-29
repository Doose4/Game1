package com.example.game

import com.example.game.combat.NeutralAbilitySpecs

/**
 * Temporary debug-only training room definition and Havenreach Square north-exit
 * override for Gate A2.3b.1.
 *
 * Kept entirely in memory outside [WorldZones], [ZoneRegistry], and campaign saves
 * so the room can be removed cleanly after vertical-slice development.
 */
object DebugTrainingRoom {
    const val ZONE_ID: String = "DEBUG_TRAINING"
    const val TITLE: String = "Training Grounds"
    const val RETURN_EXIT_LABEL: String = "Havenreach Square"

    const val WORLD_WIDTH: Float = 860f
    const val WORLD_HEIGHT: Float = 760f
    val WALKABLE_RECT: RoomRect = RoomRect(x = 80f, y = 80f, width = 700f, height = 600f)

    // Spawn in the southern portion, 100f north of the southern return exit (radius 44f + 14f reentry = 58f).
    val DEFAULT_SPAWN: Vec2 = Vec2(430f, 520f)
    val INITIAL_FACING: Vec2 = Vec2(0f, -1f)

    val SOUTH_EXIT_POSITION: Vec2 = Vec2(430f, 620f)
    const val EXIT_RADIUS: Float = 44f

    // 70f south of TOWN_HAVEN's north exit (430f, 95f), clear of both 44f trigger and 58f reentry zones.
    val TOWN_RETURN_SPAWN: Vec2 = Vec2(430f, 165f)
    val TOWN_RETURN_FACING: Vec2 = Vec2(0f, 1f)

    // Temporary stationary training target (never added to EnemyCatalog or enemies.json).
    const val TRAINING_TARGET_ID: String = "DEBUG_TRAINING_TARGET"
    val TRAINING_TARGET_POSITION: Vec2 = Vec2(430f, 320f)
    const val TRAINING_TARGET_MAX_HP: Int = 6
    const val TRAINING_TARGET_DEFENSE_HUNDREDTHS: Long = 470L
    const val TRAINING_TARGET_RADIUS: Float = 20f
    const val TRAINING_TARGET_RESPAWN_SEC: Float = 1.50f

    // Temporary opening player combat stats baseline (delegated to NeutralAbilitySpecs).
    const val NEUTRAL_PLAYER_CHAR_LEVEL: Int = NeutralAbilitySpecs.BASELINE_CHAR_LEVEL
    const val NEUTRAL_PLAYER_ELEMENT_LEVEL: Int = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
    const val NEUTRAL_EFFECTIVENESS: Double = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS
    const val TRAINING_PLAYER_MAX_HP: Int = 10
    const val TRAINING_DEFEAT_RESET_SEC: Float = 2.0f

    // Training encounter selector console (clear of spawn 430,520, exit 430,620, and target 430,320).
    const val TRAINING_CONTROLLER_ID: String = "DEBUG_TRAINING_CONTROLLER"
    const val TRAINING_CONTROLLER_LABEL: String = "Encounters"
    val TRAINING_CONTROLLER_POSITION: Vec2 = Vec2(270f, 540f)
    const val TRAINING_CONTROLLER_RADIUS: Float = 42f

    // Strike (TAP) — delegated to shared NeutralAbilitySpecs.
    const val STRIKE_POWER: Double = NeutralAbilitySpecs.STRIKE_POWER
    const val STRIKE_COOLDOWN_SEC: Float = NeutralAbilitySpecs.STRIKE_COOLDOWN_SEC
    const val STRIKE_CAST_LOCK_SEC: Float = NeutralAbilitySpecs.STRIKE_CAST_LOCK_SEC
    const val STRIKE_REACH_UNITS: Float = NeutralAbilitySpecs.STRIKE_REACH_UNITS
    const val STRIKE_WIDTH_UNITS: Float = NeutralAbilitySpecs.STRIKE_WIDTH_UNITS
    const val STRIKE_HALF_WIDTH_UNITS: Float = NeutralAbilitySpecs.STRIKE_HALF_WIDTH_UNITS
    const val STRIKE_VISUAL_DURATION_SEC: Float = NeutralAbilitySpecs.STRIKE_VISUAL_DURATION_SEC

    // Slingshot (FLICK_UP) — delegated to shared NeutralAbilitySpecs.
    const val SLINGSHOT_POWER: Double = NeutralAbilitySpecs.SLINGSHOT_POWER
    const val SLINGSHOT_COOLDOWN_SEC: Float = NeutralAbilitySpecs.SLINGSHOT_COOLDOWN_SEC
    const val SLINGSHOT_CAST_LOCK_SEC: Float = NeutralAbilitySpecs.SLINGSHOT_CAST_LOCK_SEC
    const val SLINGSHOT_SPEED_UNITS_PER_SEC: Float = NeutralAbilitySpecs.SLINGSHOT_SPEED_UNITS_PER_SEC
    const val SLINGSHOT_MAX_RANGE_UNITS: Float = NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS
    const val SLINGSHOT_PROJECTILE_RADIUS: Float = NeutralAbilitySpecs.SLINGSHOT_PROJECTILE_RADIUS

    // Composure (FLICK_DOWN) — delegated to shared NeutralAbilitySpecs.
    const val COMPOSURE_BONUS_PERCENT: Long = NeutralAbilitySpecs.COMPOSURE_BONUS_PERCENT
    const val COMPOSURE_DURATION_SEC: Float = NeutralAbilitySpecs.COMPOSURE_DURATION_SEC
    const val COMPOSURE_COOLDOWN_SEC: Float = NeutralAbilitySpecs.COMPOSURE_COOLDOWN_SEC
    const val COMPOSURE_CAST_LOCK_SEC: Float = NeutralAbilitySpecs.COMPOSURE_CAST_LOCK_SEC

    fun applyComposureBonusHundredths(baseHundredths: Long): Long =
        NeutralAbilitySpecs.applyComposureBonusHundredths(baseHundredths)

    fun createTrainingTarget(entityId: Int): EnemyEntity = EnemyEntity(
        id = entityId,
        enemyId = TRAINING_TARGET_ID,
        position = TRAINING_TARGET_POSITION,
        homePosition = TRAINING_TARGET_POSITION,
        hp = TRAINING_TARGET_MAX_HP,
        maxHp = TRAINING_TARGET_MAX_HP,
        facing = Vec2(0f, 1f),
        archetype = null,
        element = ElementType.NEUTRAL,
        radius = TRAINING_TARGET_RADIUS,
        isMiniBoss = false,
        isBoss = false,
        isTrainingTarget = true
    )

    fun createTrainingControllerNode(): InteractableNode = InteractableNode(
        id = TRAINING_CONTROLLER_ID,
        label = TRAINING_CONTROLLER_LABEL,
        type = InteractableType.TRAINING_CONTROLLER,
        position = TRAINING_CONTROLLER_POSITION,
        radius = TRAINING_CONTROLLER_RADIUS,
        accentColorArgb = GamePalette.BURNISHED_GOLD,
        dialogueTitle = "Training Encounters",
        dialogueBody = "Select an encounter to practice Neutral combat."
    )

    /**
     * Solid collision pillars used exclusively in [TrainingEncounter.KNOCKBACK_PRACTICE]
     * to test wall impacts, directional tangent recovery, and Stoneguard interactions.
     */
    fun createKnockbackPracticeObstacles(): List<ObstacleRect> = listOf(
        ObstacleRect(
            x = 170f,
            y = 260f,
            width = 48f,
            height = 220f,
            kind = ObstacleKind.CASTLE_WALL
        ),
        ObstacleRect(
            x = 642f,
            y = 260f,
            width = 48f,
            height = 220f,
            kind = ObstacleKind.CASTLE_WALL
        )
    )

    fun createDefinition(obstacles: List<ObstacleRect> = emptyList()): ZoneDefinition = ZoneDefinition(
        id = ZONE_ID,
        title = TITLE,
        subtitle = "Debug Sandbox",
        virtueTheme = "Neutral Practice",
        difficultyLabel = "Safe Room",
        worldWidth = WORLD_WIDTH,
        worldHeight = WORLD_HEIGHT,
        groundBaseColorArgb = 0xFF151926L,
        groundAccentColorArgb = 0xFF242D42L,
        particleColorArgb = GamePalette.NEUTRAL_GRAY,
        defaultSpawn = DEFAULT_SPAWN,
        isSafeZone = true,
        isLairCorruptionActive = false,
        walkableRects = listOf(WALKABLE_RECT),
        obstacles = obstacles,
        exits = listOf(
            ZoneExit(
                label = RETURN_EXIT_LABEL,
                direction = CardinalDirection.SOUTH,
                position = SOUTH_EXIT_POSITION,
                radius = EXIT_RADIUS,
                targetZone = ZoneId.TOWN_HAVEN.name,
                spawnPos = TOWN_RETURN_SPAWN,
                accentColorArgb = GamePalette.BURNISHED_GOLD
            )
        ),
        interactables = listOf(createTrainingControllerNode()),
        enemySpawns = emptyList(),
        compassOrder = null,
        compassDescription = null,
        compassRegion = null
    )

    /**
     * Returns a shallow copy of [townZone] with only its existing north exit to [ZoneId.NORTH_1]
     * temporarily redirected to [ZONE_ID], leaving position, radius, accent, and all other
     * exits intact.
     */
    fun applyTownNorthExitOverride(townZone: ZoneDefinition): ZoneDefinition {
        if (townZone.id != ZoneId.TOWN_HAVEN.name) return townZone
        val updatedExits = townZone.exits.map { exit ->
            if (exit.direction == CardinalDirection.NORTH && exit.targetZone == ZoneId.NORTH_1.name) {
                exit.copy(
                    label = TITLE,
                    targetZone = ZONE_ID,
                    spawnPos = DEFAULT_SPAWN
                )
            } else {
                exit
            }
        }
        return townZone.copy(exits = updatedExits)
    }
}
