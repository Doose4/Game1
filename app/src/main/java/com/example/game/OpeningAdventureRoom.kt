package com.example.game

import com.example.data.AdventureResumeState

/**
 * Minimal production opening room (13.1.01) for Gate B0.1.
 *
 * Uses existing geometric rendering, collision, camera, movement, joystick, and
 * live Neutral combat systems without enemies, final artwork, or legacy zone links.
 */
object OpeningAdventureRoom {
    const val DUNGEON_ID: String = "WORLD_START"
    const val SECTION_ID: String = "SEC_13_1"
    const val ROOM_ID: String = "13.1.01"
    const val ENTRANCE_ID: String = "ENT_START"
    const val CHECKPOINT_ID: String = "CHK_13_1_01"
    const val INITIAL_VISIT_ID: String = "VISIT_13_1_01_01"
    const val TITLE: String = "Opening Clearing"

    const val WORLD_WIDTH: Float = 860f
    const val WORLD_HEIGHT: Float = 720f
    val WALKABLE_RECT: RoomRect = RoomRect(x = 80f, y = 80f, width = 700f, height = 560f)
    val DEFAULT_SPAWN: Vec2 = Vec2(430f, 440f)
    val INITIAL_FACING: Vec2 = Vec2(0f, -1f)

    fun createDefinition(): ZoneDefinition = ZoneDefinition(
        id = ROOM_ID,
        title = TITLE,
        subtitle = "Room $ROOM_ID",
        virtueTheme = "Neutral",
        difficultyLabel = "Opening Room",
        worldWidth = WORLD_WIDTH,
        worldHeight = WORLD_HEIGHT,
        groundBaseColorArgb = 0xFF1A1E28L,
        groundAccentColorArgb = 0xFF283044L,
        particleColorArgb = GamePalette.NEUTRAL_GRAY,
        defaultSpawn = DEFAULT_SPAWN,
        isSafeZone = true,
        isLairCorruptionActive = false,
        walkableRects = listOf(WALKABLE_RECT),
        obstacles = listOf(
            ObstacleRect(x = 180f, y = 180f, width = 56f, height = 56f, kind = ObstacleKind.STONE_PILLAR),
            ObstacleRect(x = 624f, y = 180f, width = 56f, height = 56f, kind = ObstacleKind.STONE_PILLAR)
        ),
        exits = emptyList(),
        interactables = emptyList(),
        enemySpawns = emptyList(),
        compassOrder = null,
        compassDescription = null,
        compassRegion = null,
        dungeonId = DUNGEON_ID,
        sectionId = SECTION_ID,
        checkpointId = CHECKPOINT_ID,
        entrances = listOf(
            RoomEntrance(
                id = ENTRANCE_ID,
                spawnPos = DEFAULT_SPAWN,
                facing = INITIAL_FACING
            )
        ),
        allowLiveCombat = true,
        isOpeningDefeatExempt = true
    )

    fun defaultStartingResume(visitId: String = INITIAL_VISIT_ID): AdventureResumeState =
        AdventureResumeState(
            dungeonId = DUNGEON_ID,
            sectionId = SECTION_ID,
            roomId = ROOM_ID,
            entranceId = ENTRANCE_ID,
            visitId = visitId,
            checkpointId = CHECKPOINT_ID
        )

    fun roomLabel(roomId: String): String = when (roomId) {
        ROOM_ID -> "$TITLE ($ROOM_ID)"
        else -> roomId
    }
}
