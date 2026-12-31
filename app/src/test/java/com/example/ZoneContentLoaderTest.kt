package com.example

import com.example.game.CardinalDirection
import com.example.game.DialogueCatalog
import com.example.game.DialogueInteractableRef
import com.example.game.ElementType
import com.example.game.EnemySpec
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.MapEnemyRegistry
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.RoomRegistry
import com.example.game.Vec2
import com.example.game.ZoneCatalogSource
import com.example.game.ZoneDefinition
import com.example.game.ZoneExit
import com.example.game.content.DialogueContentLoader
import com.example.game.content.DialogueValidationException
import com.example.game.content.ZoneCatalogLoader
import com.example.game.content.ZoneContentLoader
import com.example.game.content.ZoneValidationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class ZoneContentLoaderTest {

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
        RoomRegistry.resetToFallback()
    }

    private val fixtureEnemyRegistry = MapEnemyRegistry(
        listOf(
            EnemySpec(
                id = "BREEZE_WISP",
                displayName = "Breeze Wisp",
                element = ElementType.AIR,
                baseHp = 50,
                moveSpeed = 74f,
                radius = 18f,
                attackDamage = 9,
                attackRange = 175f,
                windUpSec = 1.15f,
                cooldownSec = 2.6f,
                shardReward = 8
            ),
            EnemySpec(
                id = "TIDE_SNAPPER",
                displayName = "Tide Snapper",
                element = ElementType.WATER,
                baseHp = 60,
                moveSpeed = 70f,
                radius = 20f,
                attackDamage = 10,
                attackRange = 140f,
                windUpSec = 0.9f,
                cooldownSec = 2.0f,
                shardReward = 10
            )
        )
    )

    private val hubZone = ZoneDefinition(
        id = "ROOM_HUB",
        title = "Hub Courtyard",
        subtitle = "Safe Room",
        virtueTheme = "Balance",
        difficultyLabel = "Safe",
        worldWidth = 860f,
        worldHeight = 860f,
        groundBaseColorArgb = 0xFF151926L,
        groundAccentColorArgb = 0xFF242D42L,
        particleColorArgb = 0xFFE5B85BL,
        defaultSpawn = Vec2(430f, 515f),
        isSafeZone = true,
        isLairCorruptionActive = false,
        walkableRects = listOf(RoomRect(100f, 100f, 660f, 660f)),
        obstacles = listOf(ObstacleRect(215f, 215f, 84f, 68f, ObstacleKind.TOWN_HOUSE)),
        exits = listOf(
            ZoneExit(
                label = "N: Wing",
                direction = CardinalDirection.NORTH,
                position = Vec2(430f, 140f),
                targetZone = "ROOM_WING",
                spawnPos = Vec2(400f, 560f),
                accentColorArgb = 0xFFE5B85BL
            )
        ),
        interactables = listOf(
            InteractableNode(
                id = "npc_elder",
                label = "Elder",
                type = InteractableType.ELDER_DIALOGUE,
                position = Vec2(430f, 360f),
                radius = 44f,
                accentColorArgb = 0xFFE5B85BL
            )
        ),
        enemySpawns = emptyList()
    )

    private val wingZone = ZoneDefinition(
        id = "ROOM_WING",
        title = "North Wing",
        subtitle = "Trial",
        virtueTheme = "Resolve",
        difficultyLabel = "Room 1",
        worldWidth = 800f,
        worldHeight = 800f,
        groundBaseColorArgb = 0xFF121820L,
        groundAccentColorArgb = 0xFF202A38L,
        particleColorArgb = 0xFF5BA8E5L,
        defaultSpawn = Vec2(400f, 400f),
        isSafeZone = false,
        isLairCorruptionActive = false,
        walkableRects = listOf(RoomRect(100f, 100f, 600f, 600f)),
        obstacles = emptyList(),
        exits = listOf(
            ZoneExit(
                label = "S: Hub",
                direction = CardinalDirection.SOUTH,
                position = Vec2(400f, 640f),
                targetZone = "ROOM_HUB",
                spawnPos = Vec2(430f, 160f),
                accentColorArgb = 0xFFE5B85BL
            )
        ),
        interactables = emptyList(),
        enemySpawns = listOf(com.example.game.EnemySpawn("BREEZE_WISP", Vec2(400f, 260f)))
    )

    private val fixtureDialogueRefs = listOf(
        DialogueInteractableRef(
            zoneId = "ROOM_HUB",
            interactableId = "npc_elder",
            category = InteractableType.ELDER_DIALOGUE
        )
    )

    private fun argbToHex(argb: Long): String = "#%08X".format(argb and 0xFFFFFFFFL)

    private fun escapeJson(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")

    private fun zoneToJson(zone: ZoneDefinition): String {
        val rectsJson = zone.walkableRects.joinToString(",\n") { r ->
            """{ "x": ${r.x}, "y": ${r.y}, "width": ${r.width}, "height": ${r.height} }"""
        }
        val obsJson = zone.obstacles.joinToString(",\n") { o ->
            """{ "x": ${o.x}, "y": ${o.y}, "width": ${o.width}, "height": ${o.height}, "kind": "${o.kind.name}" }"""
        }
        val exitsJson = zone.exits.joinToString(",\n") { e ->
            """
            {
              "label": "${escapeJson(e.label)}",
              "direction": "${e.direction.name}",
              "position": { "x": ${e.position.x}, "y": ${e.position.y} },
              "radius": ${e.radius},
              "targetZone": "${e.targetZone}",
              "spawnPos": { "x": ${e.spawnPos.x}, "y": ${e.spawnPos.y} },
              "accentColor": "${argbToHex(e.accentColorArgb)}"
            }
            """.trimIndent()
        }
        val interactablesJson = zone.interactables.joinToString(",\n") { n ->
            """
            {
              "id": "${escapeJson(n.id)}",
              "label": "${escapeJson(n.label)}",
              "type": "${n.type.name}",
              "position": { "x": ${n.position.x}, "y": ${n.position.y} },
              "radius": ${n.radius},
              "accentColor": "${argbToHex(n.accentColorArgb)}"
            }
            """.trimIndent()
        }
        val spawnsJson = zone.enemySpawns.joinToString(",\n") { s ->
            """{ "enemyId": "${s.enemyId}", "position": { "x": ${s.position.x}, "y": ${s.position.y} } }"""
        }
        val compassOrderJson = zone.compassOrder?.toString() ?: "null"
        val compassDescriptionJson = zone.compassDescription?.let { "\"${escapeJson(it)}\"" } ?: "null"
        val compassRegionJson = zone.compassRegion?.let { "\"${escapeJson(it)}\"" } ?: "null"
        return """
        {
          "id": "${zone.id}",
          "title": "${escapeJson(zone.title)}",
          "subtitle": "${escapeJson(zone.subtitle)}",
          "virtueTheme": "${escapeJson(zone.virtueTheme)}",
          "difficultyLabel": "${escapeJson(zone.difficultyLabel)}",
          "worldWidth": ${zone.worldWidth},
          "worldHeight": ${zone.worldHeight},
          "groundBaseColor": "${argbToHex(zone.groundBaseColorArgb)}",
          "groundAccentColor": "${argbToHex(zone.groundAccentColorArgb)}",
          "particleColor": "${argbToHex(zone.particleColorArgb)}",
          "defaultSpawn": { "x": ${zone.defaultSpawn.x}, "y": ${zone.defaultSpawn.y} },
          "isSafeZone": ${zone.isSafeZone},
          "isLairCorruptionActive": ${zone.isLairCorruptionActive},
          "walkableRects": [ $rectsJson ],
          "obstacles": [ $obsJson ],
          "exits": [ $exitsJson ],
          "interactables": [ $interactablesJson ],
          "enemySpawns": [ $spawnsJson ],
          "compassOrder": $compassOrderJson,
          "compassDescription": $compassDescriptionJson,
          "compassRegion": $compassRegionJson
        }
        """.trimIndent()
    }

    private fun validZonesJson(): MutableList<String> = mutableListOf(zoneToJson(hubZone), zoneToJson(wingZone))

    private fun wrapDocument(entries: List<String>, schemaVersion: Int = 1): String =
        """
        {
          "schemaVersion": $schemaVersion,
          "zones": [
            ${entries.joinToString(",\n")}
          ]
        }
        """.trimIndent()

    private fun expectValidationFailure(
        json: String,
        fileName: String = "zones.json",
        enemyRegistry: com.example.game.EnemyRegistry = fixtureEnemyRegistry,
        expectedDialogueRefs: List<DialogueInteractableRef> = fixtureDialogueRefs,
        block: (ZoneValidationException) -> Unit
    ) {
        try {
            ZoneContentLoader.loadFromJson(json, fileName, enemyRegistry, expectedDialogueRefs)
            fail("Expected ZoneValidationException to be thrown")
        } catch (ex: ZoneValidationException) {
            block(ex)
        }
    }

    @Test
    fun loadFromJson_parsesValidZonesAndSupportsDottedRoomIds() {
        val loaded = ZoneContentLoader.loadFromJson(
            json = wrapDocument(validZonesJson()),
            enemyRegistry = fixtureEnemyRegistry,
            expectedDialogueRefs = fixtureDialogueRefs
        )
        assertEquals(listOf("ROOM_HUB", "ROOM_WING"), loaded.map { it.id })
        val registry = MapZoneRegistry(loaded)
        assertEquals("Hub Courtyard", registry.get("ROOM_HUB").title)
        assertEquals("BREEZE_WISP", registry.get("ROOM_WING").enemySpawns.single().enemyId)

        val dottedRoomJson = zoneToJson(
            hubZone.copy(
                id = "13.1.01",
                exits = emptyList(),
                interactables = emptyList()
            )
        )
        val dottedLoaded = ZoneContentLoader.loadFromJson(
            json = wrapDocument(listOf(dottedRoomJson)),
            enemyRegistry = fixtureEnemyRegistry,
            expectedDialogueRefs = emptyList()
        )
        assertEquals(listOf("13.1.01"), dottedLoaded.map { it.id })
    }

    @Test
    fun loadFromJson_rejectsEmptyMalformedAndTypeMismatchedJson() {
        expectValidationFailure("") { ex ->
            assertTrue(ex.errors.any { it.field == "root" })
        }

        expectValidationFailure("{ \"schemaVersion\": 1, \"zones\": [ ") { ex ->
            assertTrue(ex.errors.any { it.field == "json" })
        }

        expectValidationFailure(
            """{ "schemaVersion": 1, "zones": [ { "id": "ROOM_HUB", "worldWidth": "not_a_float" } ] }"""
        ) { ex ->
            assertTrue(ex.errors.any { it.field == "json" })
        }

        expectValidationFailure(
            """{ "schemaVersion": 1, "zones": [ { "id": "ROOM_HUB", "title": { "nested": true } } ] }"""
        ) { ex ->
            assertTrue(ex.errors.any { it.field == "json" })
        }
    }

    @Test
    fun loadFromJson_rejectsUnsupportedSchemaDanglingExitsDuplicatesAndInvalidColors() {
        expectValidationFailure(wrapDocument(validZonesJson(), schemaVersion = 99)) { ex ->
            assertTrue(ex.errors.any { it.field == "schemaVersion" })
        }

        val danglingTarget = listOf(validZonesJson()[0])
        expectValidationFailure(wrapDocument(danglingTarget)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_HUB" && it.field.endsWith(".targetZone") })
        }

        val duplicateZone = validZonesJson()
        duplicateZone[1] = duplicateZone[0]
        expectValidationFailure(wrapDocument(duplicateZone)) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("Duplicate") })
        }

        val badColor = validZonesJson()
        badColor[0] = badColor[0].replace("#FF151926", "#151926")
        expectValidationFailure(wrapDocument(badColor)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_HUB" && it.field == "groundBaseColor" })
        }
    }

    @Test
    fun loadFromJson_rejectsInvalidGeometryEnumsAndSpawns() {
        val badDims = validZonesJson()
        badDims[0] = badDims[0].replace("\"worldWidth\": 860.0", "\"worldWidth\": 0.0")
        expectValidationFailure(wrapDocument(badDims)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_HUB" && it.field == "worldWidth" })
        }

        val blockedSpawn = validZonesJson()
        blockedSpawn[0] = blockedSpawn[0].replace(
            "\"defaultSpawn\": { \"x\": 430.0, \"y\": 515.0 }",
            "\"defaultSpawn\": { \"x\": 240.0, \"y\": 240.0 }"
        )
        expectValidationFailure(wrapDocument(blockedSpawn)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_HUB" && it.field == "defaultSpawn" })
        }

        val blockedExitSpawn = validZonesJson()
        blockedExitSpawn[1] = blockedExitSpawn[1].replace(
            "\"spawnPos\": { \"x\": 430.0, \"y\": 160.0 }",
            "\"spawnPos\": { \"x\": 10.0, \"y\": 10.0 }"
        )
        expectValidationFailure(wrapDocument(blockedExitSpawn)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_WING" && it.field == "exits[0].spawnPos" })
        }

        val badEnums = validZonesJson()
        badEnums[0] = badEnums[0].replace("\"kind\": \"TOWN_HOUSE\"", "\"kind\": \"VOID_BOX\"")
        badEnums[1] = badEnums[1].replace("\"enemyId\": \"BREEZE_WISP\"", "\"enemyId\": \"UNKNOWN_BEAST\"")
        expectValidationFailure(wrapDocument(badEnums)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_HUB" && it.field.endsWith(".kind") })
            assertTrue(ex.errors.any { it.zoneId == "ROOM_WING" && it.field.endsWith(".enemyId") })
        }
    }

    @Test
    fun loadFromJson_rejectsDuplicateInteractableIdsAndMismatchedDialogueReferences() {
        val wingWithDuplicate = zoneToJson(
            wingZone.copy(
                interactables = listOf(
                    InteractableNode(
                        id = "npc_elder",
                        label = "Duplicate Elder",
                        type = InteractableType.ELDER_DIALOGUE,
                        position = Vec2(400f, 360f),
                        radius = 40f,
                        accentColorArgb = 0xFFE5B85BL
                    )
                )
            )
        )
        expectValidationFailure(wrapDocument(listOf(validZonesJson()[0], wingWithDuplicate))) { ex ->
            assertTrue(ex.errors.any { it.message.contains("Duplicate interactable id 'npc_elder'") })
        }

        val customRefs = fixtureDialogueRefs + DialogueInteractableRef(
            zoneId = "ROOM_WING",
            interactableId = "lore_missing_node",
            category = InteractableType.LORE_TABLET
        )
        expectValidationFailure(wrapDocument(validZonesJson()), expectedDialogueRefs = customRefs) { ex ->
            assertTrue(ex.errors.any { it.message.contains("lore_missing_node") })
        }
    }

    @Test
    fun loadFromJson_rejectsInvalidZoneIdsAndUnresolvedOrInvalidSpawnIds() {
        val badIdDoc = wrapDocument(
            validZonesJson() + zoneToJson(wingZone.copy(id = "BAD|ZONE", exits = emptyList(), enemySpawns = emptyList()))
        )
        expectValidationFailure(badIdDoc) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("Invalid zone id") })
        }

        val invalidSpawnDoc = wrapDocument(
            validZonesJson().apply {
                this[1] = this[1].replace("\"BREEZE_WISP\"", "\"BAD|SPAWN\"")
            }
        )
        expectValidationFailure(invalidSpawnDoc) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "ROOM_WING" && it.field == "enemySpawns[0].enemyId" && it.message.contains("Invalid enemy id") })
        }
    }

    @Test
    fun loadFromJson_parsesOptionalCompassMetadataAndNormalizesBlankFields() {
        val withMeta = zoneToJson(
            wingZone.copy(
                id = "CRYPT_WING",
                exits = emptyList(),
                enemySpawns = emptyList(),
                compassOrder = 18,
                compassDescription = "Relic Chamber",
                compassRegion = "Sunken Crypt"
            )
        )
        val withBlankMeta = zoneToJson(
            wingZone.copy(
                id = "UNLABELED_HALL",
                exits = emptyList(),
                enemySpawns = emptyList(),
                compassOrder = null,
                compassDescription = "   ",
                compassRegion = ""
            )
        )
        val loaded = ZoneContentLoader.loadFromJson(
            json = wrapDocument(listOf(withMeta, withBlankMeta)),
            enemyRegistry = fixtureEnemyRegistry,
            expectedDialogueRefs = emptyList()
        )
        val crypt = loaded.first { it.id == "CRYPT_WING" }
        assertEquals(18, crypt.compassOrder)
        assertEquals("Relic Chamber", crypt.compassDescription)
        assertEquals("Sunken Crypt", crypt.compassRegion)

        val unlabeled = loaded.first { it.id == "UNLABELED_HALL" }
        assertEquals(null, unlabeled.compassOrder)
        assertEquals(null, unlabeled.compassDescription)
        assertEquals(null, unlabeled.compassRegion)
    }

    @Test
    fun catalogLoader_installsIntoRoomRegistryAndResetsToFallbackOnError() {
        val validDoc = wrapDocument(validZonesJson())
        val okSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(validDoc.toByteArray(Charsets.UTF_8)) },
            enemyRegistry = fixtureEnemyRegistry,
            expectedDialogueRefs = fixtureDialogueRefs
        )
        assertEquals(ZoneCatalogSource.ASSET_JSON, okSource)
        assertEquals(ZoneCatalogSource.ASSET_JSON, RoomRegistry.activeSource)
        assertEquals(listOf("ROOM_HUB", "ROOM_WING"), RoomRegistry.allZones.map { it.id })

        var fallbackError: Exception? = null
        val ioFallback = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Simulated missing asset") },
            enemyRegistry = fixtureEnemyRegistry,
            expectedDialogueRefs = fixtureDialogueRefs,
            onFallback = { fallbackError = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, ioFallback)
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, RoomRegistry.activeSource)
        assertTrue(fallbackError is IOException)
        assertEquals(RoomRegistry.builtinRooms, RoomRegistry.allZones)
    }

    @Test
    fun dialogueRefsValidation_remainsStrictForBlankTitles() {
        val blankTitleDialogue = """
            {
              "schemaVersion": 1,
              "entries": [
                {
                  "id": "lore_blank",
                  "interactableId": "lore_blank",
                  "zoneId": "ROOM_HUB",
                  "category": "LORE_TABLET",
                  "title": "   ",
                  "body": "Valid body.",
                  "loreFlagId": "LORE_BLANK"
                }
              ]
            }
        """.trimIndent()
        try {
            DialogueContentLoader.loadRefsFromJson(blankTitleDialogue, "dialogue.json")
            fail("Expected DialogueValidationException for blank title")
        } catch (ex: DialogueValidationException) {
            assertTrue(ex.errors.any { it.field == "title" })
        }
    }
}
