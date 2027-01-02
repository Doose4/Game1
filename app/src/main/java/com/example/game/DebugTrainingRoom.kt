package com.example.game

import com.example.game.combat.NeutralAbilitySpecs
import com.example.game.environment.InteractionVerb

/**
 * Isolated developer-only Training Grounds room definition.
 *
 * Kept entirely in memory outside [RoomRegistry], [ZoneRegistry], and adventure saves.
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

    // Environmental Practice arena fixtures (inside WALKABLE_RECT 80..780 x 80..680).
    const val ENV_PRACTICE_BOULDER_ID: String = "DEBUG_ENV_BOULDER"
    val ENV_PRACTICE_BOULDER_START: Vec2 = Vec2(430f, 370f)
    const val ENV_PRACTICE_BOULDER_RADIUS: Float = 48f
    val ENV_PRACTICE_WATER_LEFT: RoomRect = RoomRect(80f, 220f, 302f, 100f)
    val ENV_PRACTICE_BRIDGE_RECT: RoomRect = RoomRect(382f, 220f, 96f, 100f)
    val ENV_PRACTICE_WATER_RIGHT: RoomRect = RoomRect(478f, 220f, 302f, 100f)
    const val ENV_PRACTICE_PLATE_WEST_ID: String = "DEBUG_ENV_PLATE_W"
    val ENV_PRACTICE_PLATE_WEST_POS: Vec2 = Vec2(210f, 370f)
    const val ENV_PRACTICE_PLATE_EAST_ID: String = "DEBUG_ENV_PLATE_E"
    val ENV_PRACTICE_PLATE_EAST_POS: Vec2 = Vec2(650f, 370f)
    const val ENV_PRACTICE_BRANCH_ID: String = "DEBUG_ENV_BRANCH"
    val ENV_PRACTICE_BRANCH_POS: Vec2 = Vec2(430f, 155f)
    const val ENV_PRACTICE_REWARD_ID: String = "DEBUG_ENV_REWARD"
    val ENV_PRACTICE_REWARD_POS: Vec2 = Vec2(430f, 155f)
    const val ENV_PRACTICE_REWARD_AES: Long = 2L
    val ENV_PRACTICE_TARGET_POS: Vec2 = Vec2(650f, 200f)
    val ENV_PRACTICE_HOSTILE_RAT_POS: Vec2 = Vec2(200f, 190f)

    // Temporary Gate B1.3 synthetic contextual interaction fixtures (ENVIRONMENTAL_PRACTICE only).
    const val ENV_PRACTICE_SIGN_ID: String = "DEBUG_ENV_SIGN"
    val ENV_PRACTICE_SIGN_POS: Vec2 = Vec2(540f, 520f)
    const val ENV_PRACTICE_BELL_ID: String = "DEBUG_ENV_BELL"
    val ENV_PRACTICE_BELL_POS: Vec2 = Vec2(598f, 520f)
    const val ENV_PRACTICE_OBSERVER_ID: String = "DEBUG_ENV_OBSERVER"
    val ENV_PRACTICE_OBSERVER_POS: Vec2 = Vec2(569f, 578f)
    const val ENV_PRACTICE_INTERACT_RADIUS: Float = 44f

    fun createEnvironmentalPracticeInteractables(): List<InteractableNode> = listOf(
        createTrainingControllerNode(),
        InteractableNode(
            id = ENV_PRACTICE_SIGN_ID,
            label = InteractionVerb.READ.defaultLabel,
            type = InteractableType.INTERACTION_SIGN,
            position = ENV_PRACTICE_SIGN_POS,
            radius = ENV_PRACTICE_INTERACT_RADIUS,
            accentColorArgb = GamePalette.BURNISHED_GOLD,
            dialogueTitle = "Practice Sign",
            dialogueBody = "Synthetic read interaction fixture.",
            interactionVerb = InteractionVerb.READ
        ),
        InteractableNode(
            id = ENV_PRACTICE_BELL_ID,
            label = InteractionVerb.RING.defaultLabel,
            type = InteractableType.INTERACTION_BELL,
            position = ENV_PRACTICE_BELL_POS,
            radius = ENV_PRACTICE_INTERACT_RADIUS,
            accentColorArgb = GamePalette.BURNISHED_GOLD,
            dialogueTitle = "Practice Bell",
            dialogueBody = "Synthetic ring interaction fixture.",
            interactionVerb = InteractionVerb.RING
        ),
        InteractableNode(
            id = ENV_PRACTICE_OBSERVER_ID,
            label = InteractionVerb.TALK.defaultLabel,
            type = InteractableType.INTERACTION_NPC,
            position = ENV_PRACTICE_OBSERVER_POS,
            radius = ENV_PRACTICE_INTERACT_RADIUS,
            accentColorArgb = GamePalette.NEUTRAL_GRAY,
            dialogueTitle = "Practice Observer",
            dialogueBody = "Synthetic talk interaction fixture.",
            interactionVerb = InteractionVerb.TALK
        )
    )

    fun createEnvironmentalPracticeTarget(entityId: Int): EnemyEntity =
        createTrainingTarget(entityId).copy(
            position = ENV_PRACTICE_TARGET_POS,
            homePosition = ENV_PRACTICE_TARGET_POS
        )

    fun createEnvironmentalPracticeEnvironment(): com.example.game.environment.RoomEnvironmentDef =
        com.example.game.environment.RoomEnvironmentDef(
            terrainRegions = listOf(
                com.example.game.environment.TerrainRegion(
                    id = "DEBUG_ENV_WATER_LEFT",
                    rect = ENV_PRACTICE_WATER_LEFT,
                    kind = com.example.game.environment.TerrainKind.WATER_HAZARD,
                    permission = com.example.game.environment.TerrainPermission.IMPASSABLE
                ),
                com.example.game.environment.TerrainRegion.bridge(
                    id = "DEBUG_ENV_BRIDGE",
                    rect = ENV_PRACTICE_BRIDGE_RECT
                ),
                com.example.game.environment.TerrainRegion(
                    id = "DEBUG_ENV_WATER_RIGHT",
                    rect = ENV_PRACTICE_WATER_RIGHT,
                    kind = com.example.game.environment.TerrainKind.WATER_HAZARD,
                    permission = com.example.game.environment.TerrainPermission.IMPASSABLE
                )
            ),
            boulders = listOf(
                com.example.game.environment.MovableBoulderDef(
                    id = ENV_PRACTICE_BOULDER_ID,
                    initialPos = ENV_PRACTICE_BOULDER_START,
                    collisionRadius = ENV_PRACTICE_BOULDER_RADIUS,
                    sizeCategory = com.example.game.environment.SizeCategory.MEDIUM,
                    visualBounds = com.example.game.environment.VisualBounds(width = 96f, height = 96f)
                )
            ),
            breakables = listOf(
                com.example.game.environment.BreakableObjectDef(
                    id = ENV_PRACTICE_BRANCH_ID,
                    kind = com.example.game.environment.EnvironmentalObjectKind.BREAKABLE_BRANCH,
                    position = ENV_PRACTICE_BRANCH_POS,
                    collisionRadius = 22f,
                    sizeCategory = com.example.game.environment.SizeCategory.SMALL,
                    visualBounds = com.example.game.environment.VisualBounds(width = 56f, height = 44f),
                    revealedRewardId = ENV_PRACTICE_REWARD_ID
                )
            ),
            plates = listOf(
                com.example.game.environment.PressurePlateDef(
                    id = ENV_PRACTICE_PLATE_WEST_ID,
                    position = ENV_PRACTICE_PLATE_WEST_POS,
                    radius = 28f,
                    visualBounds = com.example.game.environment.VisualBounds(width = 62f, height = 62f),
                    activationMode = com.example.game.environment.PressurePlateMode.CONSTANT_PRESSURE
                ),
                com.example.game.environment.PressurePlateDef(
                    id = ENV_PRACTICE_PLATE_EAST_ID,
                    position = ENV_PRACTICE_PLATE_EAST_POS,
                    radius = 28f,
                    visualBounds = com.example.game.environment.VisualBounds(width = 62f, height = 62f),
                    activationMode = com.example.game.environment.PressurePlateMode.TOGGLE
                )
            ),
            rewards = listOf(
                com.example.game.environment.RewardDef(
                    id = ENV_PRACTICE_REWARD_ID,
                    position = ENV_PRACTICE_REWARD_POS,
                    radius = 20f,
                    visualBounds = com.example.game.environment.VisualBounds(width = 32f, height = 32f),
                    aesAmount = ENV_PRACTICE_REWARD_AES,
                    startsHidden = true,
                    revealedByBreakableId = ENV_PRACTICE_BRANCH_ID
                )
            )
        )

    fun createEnvironmentalPracticeDefinition(): ZoneDefinition =
        createDefinition(environment = createEnvironmentalPracticeEnvironment()).copy(
            interactables = createEnvironmentalPracticeInteractables()
        )

    fun createDefinition(
        obstacles: List<ObstacleRect> = emptyList(),
        environment: com.example.game.environment.RoomEnvironmentDef = com.example.game.environment.RoomEnvironmentDef.EMPTY
    ): ZoneDefinition = ZoneDefinition(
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
        exits = emptyList(),
        interactables = listOf(createTrainingControllerNode()),
        enemySpawns = emptyList(),
        compassOrder = null,
        compassDescription = null,
        compassRegion = null,
        environment = environment
    )
}
