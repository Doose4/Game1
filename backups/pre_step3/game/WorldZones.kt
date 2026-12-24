package com.example.game

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.EmeraldVital
import com.example.ui.theme.FireRed
import com.example.ui.theme.NeutralGray
import com.example.ui.theme.WaterBlue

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
    val groundBaseColor: Color,
    val groundAccentColor: Color,
    val particleColor: Color,
    val defaultSpawn: Vec2,
    val isSafeZone: Boolean = false,
    val isLairCorruptionActive: Boolean = false,
    val walkableRects: List<RoomRect>,
    val obstacles: List<ObstacleRect>,
    val exits: List<ZoneExit>,
    val interactables: List<InteractableNode>,
    val enemySpawns: List<EnemySpawn>
)

object WorldZones {
    private val map: Map<ZoneId, ZoneDefinition> = (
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
                groundBaseColor = Color(0xFF151926),
                groundAccentColor = Color(0xFF242D42),
                particleColor = BurnishedGold,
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
                    ZoneExit("N: Zephyr Outskirts", CardinalDirection.NORTH, Vec2(430f, 95f), targetZone = ZoneId.NORTH_1, spawnPos = Vec2(430f, 840f), accentColor = AirYellow),
                    ZoneExit("E: Tideglass Shallows", CardinalDirection.EAST, Vec2(765f, 430f), targetZone = ZoneId.EAST_1, spawnPos = Vec2(125f, 620f), accentColor = WaterBlue),
                    ZoneExit("W: Embercrag Foothills", CardinalDirection.WEST, Vec2(95f, 430f), targetZone = ZoneId.WEST_1, spawnPos = Vec2(800f, 410f), accentColor = FireRed),
                    ZoneExit("S: Ironwaste Border", CardinalDirection.SOUTH, Vec2(430f, 765f), targetZone = ZoneId.SOUTH_1, spawnPos = Vec2(430f, 130f), accentColor = EarthGreen)
                ),
                interactables = listOf(
                    InteractableNode(
                        id = "npc_elder",
                        label = "Elder Maren",
                        type = InteractableType.ELDER_DIALOGUE,
                        position = Vec2(430f, 285f),
                        accentColor = BurnishedGold,
                        dialogueTitle = "Elder Maren — Keeper of the Compass",
                        dialogueBody = "Four virtues anchor our realm: Tranquility North, Fluidity East, Passion West, and Stubbornness South.\n\nEach path stretches across four zones. Defeat the Stage-2 guardian to awaken that element's Strong spell, then claim the Stage-4 Sigil. Once all four Sigils shine, the Mirror Portal in our square will open to Malakor's Sanctum."
                    ),
                    InteractableNode(
                        id = "altar_spellwright",
                        label = "Spellwright Altar",
                        type = InteractableType.SPELLWRIGHT_ALTAR,
                        position = Vec2(280f, 430f),
                        accentColor = NeutralGray
                    ),
                    InteractableNode(
                        id = "hearth_fountain",
                        label = "Hearth Fountain",
                        type = InteractableType.HEARTH_FOUNTAIN,
                        position = Vec2(580f, 430f),
                        accentColor = EmeraldVital
                    ),
                    InteractableNode(
                        id = "portal_obsidian",
                        label = "Mirror Portal",
                        type = InteractableType.MIRROR_PORTAL,
                        position = Vec2(430f, 430f),
                        accentColor = BurnishedGold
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
                groundBaseColor = Color(0xFF0D0B14),
                groundAccentColor = Color(0xFF1D172B),
                particleColor = NeutralGray,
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
                    ZoneExit("Return: Havenreach", CardinalDirection.NORTH, Vec2(460f, 105f), targetZone = ZoneId.TOWN_HAVEN, spawnPos = Vec2(430f, 515f), accentColor = BurnishedGold)
                ),
                interactables = listOf(
                    InteractableNode(
                        id = "lore_lair_mirror",
                        label = "Cracked Mirror",
                        type = InteractableType.LORE_TABLET,
                        position = Vec2(215f, 520f),
                        accentColor = NeutralGray,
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

    fun get(id: ZoneId): ZoneDefinition = map.getValue(id)

    fun parseOrDefault(raw: String): ZoneId {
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
