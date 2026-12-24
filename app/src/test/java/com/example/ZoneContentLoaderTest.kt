package com.example

import com.example.data.CampaignSave
import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.DialogueInteractableRef
import com.example.game.ElementType
import com.example.game.EnemyArchetype
import com.example.game.EnemyCatalog
import com.example.game.EnemySpec
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.MapDialogueRegistry
import com.example.game.MapEnemyRegistry
import com.example.game.MapZoneRegistry
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneCatalogSource
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.content.DialogueCatalogLoader
import com.example.game.content.DialogueContentLoader
import com.example.game.content.DialogueValidationException
import com.example.game.content.ZoneCatalogLoader
import com.example.game.content.ZoneContentLoader
import com.example.game.content.ZoneContentValidator
import com.example.game.content.ZoneValidationException
import com.example.game.movement.CollisionSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.lang.Float.floatToRawIntBits

class ZoneContentLoaderTest {

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
        WorldZones.resetToFallback()
    }

    private fun locateZonesJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/zones.json"),
            File("src/main/assets/content/zones.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/zones.json")
    }

    private fun argbToHex(argb: Long): String =
        "#%08X".format(argb and 0xFFFFFFFFL)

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
            """
            {
              "archetype": "${s.enemyId}",
              "position": { "x": ${s.position.x}, "y": ${s.position.y} }
            }
            """.trimIndent()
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

    private fun validZonesJson(): MutableList<String> =
        WorldZones.builtinZones.map { zoneToJson(it) }.toMutableList()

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
        block: (ZoneValidationException) -> Unit
    ) {
        try {
            ZoneContentLoader.loadFromJson(json, fileName)
            fail("Expected ZoneValidationException to be thrown")
        } catch (ex: ZoneValidationException) {
            block(ex)
        }
    }

    private fun assertExactFloatBits(label: String, expected: Float, actual: Float) {
        assertEquals(
            "$label Float bit pattern mismatch (expected=$expected actual=$actual)",
            floatToRawIntBits(expected),
            floatToRawIntBits(actual)
        )
    }

    private fun assertZoneParityBitForBit(expected: ZoneDefinition, actual: ZoneDefinition, expectOverlayDialogue: Boolean) {
        assertEquals(expected.id, actual.id)
        assertEquals(expected.title, actual.title)
        assertEquals(expected.subtitle, actual.subtitle)
        assertEquals(expected.virtueTheme, actual.virtueTheme)
        assertEquals(expected.difficultyLabel, actual.difficultyLabel)
        assertExactFloatBits("${expected.id}.worldWidth", expected.worldWidth, actual.worldWidth)
        assertExactFloatBits("${expected.id}.worldHeight", expected.worldHeight, actual.worldHeight)
        assertEquals("${expected.id}.groundBaseColorArgb", expected.groundBaseColorArgb, actual.groundBaseColorArgb)
        assertEquals("${expected.id}.groundAccentColorArgb", expected.groundAccentColorArgb, actual.groundAccentColorArgb)
        assertEquals("${expected.id}.particleColorArgb", expected.particleColorArgb, actual.particleColorArgb)
        assertExactFloatBits("${expected.id}.defaultSpawn.x", expected.defaultSpawn.x, actual.defaultSpawn.x)
        assertExactFloatBits("${expected.id}.defaultSpawn.y", expected.defaultSpawn.y, actual.defaultSpawn.y)
        assertEquals("${expected.id}.isSafeZone", expected.isSafeZone, actual.isSafeZone)
        assertEquals("${expected.id}.isLairCorruptionActive", expected.isLairCorruptionActive, actual.isLairCorruptionActive)

        assertEquals("${expected.id}.walkableRects.size", expected.walkableRects.size, actual.walkableRects.size)
        expected.walkableRects.zip(actual.walkableRects).forEachIndexed { idx, (expR, actR) ->
            assertExactFloatBits("${expected.id}.walkableRects[$idx].x", expR.x, actR.x)
            assertExactFloatBits("${expected.id}.walkableRects[$idx].y", expR.y, actR.y)
            assertExactFloatBits("${expected.id}.walkableRects[$idx].width", expR.width, actR.width)
            assertExactFloatBits("${expected.id}.walkableRects[$idx].height", expR.height, actR.height)
        }

        assertEquals("${expected.id}.obstacles.size", expected.obstacles.size, actual.obstacles.size)
        expected.obstacles.zip(actual.obstacles).forEachIndexed { idx, (expO, actO) ->
            assertExactFloatBits("${expected.id}.obstacles[$idx].x", expO.x, actO.x)
            assertExactFloatBits("${expected.id}.obstacles[$idx].y", expO.y, actO.y)
            assertExactFloatBits("${expected.id}.obstacles[$idx].width", expO.width, actO.width)
            assertExactFloatBits("${expected.id}.obstacles[$idx].height", expO.height, actO.height)
            assertEquals("${expected.id}.obstacles[$idx].kind", expO.kind, actO.kind)
        }

        assertEquals("${expected.id}.exits.size", expected.exits.size, actual.exits.size)
        expected.exits.zip(actual.exits).forEachIndexed { idx, (expE, actE) ->
            assertEquals("${expected.id}.exits[$idx].label", expE.label, actE.label)
            assertEquals("${expected.id}.exits[$idx].direction", expE.direction, actE.direction)
            assertExactFloatBits("${expected.id}.exits[$idx].position.x", expE.position.x, actE.position.x)
            assertExactFloatBits("${expected.id}.exits[$idx].position.y", expE.position.y, actE.position.y)
            assertExactFloatBits("${expected.id}.exits[$idx].radius", expE.radius, actE.radius)
            assertEquals("${expected.id}.exits[$idx].targetZone", expE.targetZone, actE.targetZone)
            assertExactFloatBits("${expected.id}.exits[$idx].spawnPos.x", expE.spawnPos.x, actE.spawnPos.x)
            assertExactFloatBits("${expected.id}.exits[$idx].spawnPos.y", expE.spawnPos.y, actE.spawnPos.y)
            assertEquals("${expected.id}.exits[$idx].accentColorArgb", expE.accentColorArgb, actE.accentColorArgb)
        }

        assertEquals("${expected.id}.interactables.size", expected.interactables.size, actual.interactables.size)
        expected.interactables.zip(actual.interactables).forEachIndexed { idx, (expN, actN) ->
            assertEquals("${expected.id}.interactables[$idx].id", expN.id, actN.id)
            assertEquals("${expected.id}.interactables[$idx].label", expN.label, actN.label)
            assertEquals("${expected.id}.interactables[$idx].type", expN.type, actN.type)
            assertExactFloatBits("${expected.id}.interactables[$idx].position.x", expN.position.x, actN.position.x)
            assertExactFloatBits("${expected.id}.interactables[$idx].position.y", expN.position.y, actN.position.y)
            assertExactFloatBits("${expected.id}.interactables[$idx].radius", expN.radius, actN.radius)
            assertEquals("${expected.id}.interactables[$idx].accentColorArgb", expN.accentColorArgb, actN.accentColorArgb)
            if (expectOverlayDialogue || expN.type !in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES) {
                assertEquals("${expected.id}.interactables[$idx].dialogueTitle", expN.dialogueTitle, actN.dialogueTitle)
                assertEquals("${expected.id}.interactables[$idx].dialogueBody", expN.dialogueBody, actN.dialogueBody)
                assertEquals("${expected.id}.interactables[$idx].loreFlagId", expN.loreFlagId, actN.loreFlagId)
            } else {
                // Raw zones.json omits duplicated dialogue strings before WorldZones applies DialogueCatalog overlays
                assertEquals("", actN.dialogueTitle)
                assertEquals("", actN.dialogueBody)
                assertEquals(null, actN.loreFlagId)
            }
        }

        assertEquals("${expected.id}.enemySpawns.size", expected.enemySpawns.size, actual.enemySpawns.size)
        expected.enemySpawns.zip(actual.enemySpawns).forEachIndexed { idx, (expS, actS) ->
            assertEquals("${expected.id}.enemySpawns[$idx].enemyId", expS.enemyId, actS.enemyId)
            assertExactFloatBits("${expected.id}.enemySpawns[$idx].position.x", expS.position.x, actS.position.x)
            assertExactFloatBits("${expected.id}.enemySpawns[$idx].position.y", expS.position.y, actS.position.y)
        }
        assertEquals("${expected.id}.compassOrder", expected.compassOrder, actual.compassOrder)
        assertEquals("${expected.id}.compassDescription", expected.compassDescription, actual.compassDescription)
        assertEquals("${expected.id}.compassRegion", expected.compassRegion, actual.compassRegion)
    }

    @Test
    fun assetZonesJson_matchesAll18BuiltinZonesBitForBitAndGeometry() {
        val loaded = FileInputStream(locateZonesJson()).use { stream ->
            ZoneContentLoader.loadFromStream(stream, "content/zones.json")
        }
        val builtin = WorldZones.builtinZones

        assertEquals(18, ZoneId.entries.size)
        assertEquals(18, builtin.size)
        assertEquals(18, loaded.size)
        assertEquals(ZoneId.entries.map { it.name }, loaded.map { it.id })

        loaded.zip(builtin).forEach { (actual, expected) ->
            assertZoneParityBitForBit(expected, actual, expectOverlayDialogue = false)
        }

        // Verify all defaultSpawns and cross-zone exit.spawnPos are unobstructed
        val byId = loaded.associateBy { it.id }
        loaded.forEach { zone ->
            assertFalse(
                "${zone.id}.defaultSpawn should not be blocked",
                CollisionSystem.isPointBlocked(
                    zone.defaultSpawn,
                    ZoneContentValidator.PLAYER_COLLISION_RADIUS,
                    zone.walkableRects,
                    zone.obstacles
                )
            )
            zone.exits.forEach { exit ->
                val target = byId.getValue(exit.targetZone)
                assertFalse(
                    "${zone.id} exit '${exit.label}' spawnPos should not be blocked in ${target.id}",
                    CollisionSystem.isPointBlocked(
                        exit.spawnPos,
                        ZoneContentValidator.PLAYER_COLLISION_RADIUS,
                        target.walkableRects,
                        target.obstacles
                    )
                )
            }
        }

        // Installing into WorldZones applies DialogueCatalog overlays for complete equality
        WorldZones.installLoadedZones(loaded)
        assertEquals(ZoneCatalogSource.ASSET_JSON, WorldZones.activeSource)
        assertEquals(builtin, WorldZones.allZones)
        builtin.forEach { expected ->
            assertZoneParityBitForBit(expected, WorldZones.get(expected.id), expectOverlayDialogue = true)
        }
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
            """{ "schemaVersion": 1, "zones": [ { "id": "TOWN_HAVEN", "worldWidth": "not_a_float" } ] }"""
        ) { ex ->
            assertTrue(ex.errors.any { it.field == "json" })
        }

        expectValidationFailure(
            """{ "schemaVersion": 1, "zones": [ { "id": "TOWN_HAVEN", "title": { "nested": true } } ] }"""
        ) { ex ->
            assertTrue(ex.errors.any { it.field == "json" })
        }
    }

    @Test
    fun loadFromJson_rejectsUnsupportedSchemaMissingOrDuplicateZonesAndInvalidColors() {
        val valid = validZonesJson()
        expectValidationFailure(wrapDocument(valid, schemaVersion = 99)) { ex ->
            assertTrue(ex.errors.any { it.field == "schemaVersion" })
        }

        // Missing required safe haven zone (drop TOWN_HAVEN at index 0)
        val missingSafeHaven = validZonesJson().drop(1)
        expectValidationFailure(wrapDocument(missingSafeHaven)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field == "id" })
        }

        // Dangling exit targetZone (drop NORTH_1 at index 1 referenced by TOWN_HAVEN exit)
        val danglingTarget = validZonesJson().filterIndexed { idx, _ -> idx != 1 }
        expectValidationFailure(wrapDocument(danglingTarget)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field.endsWith(".targetZone") })
        }

        // Duplicate zone (replace NORTH_1 with TOWN_HAVEN)
        val duplicateZone = validZonesJson()
        duplicateZone[1] = duplicateZone[0]
        expectValidationFailure(wrapDocument(duplicateZone)) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("Duplicate") })
        }

        // Invalid 6-hex RGB instead of #AARRGGBB
        val badColor = validZonesJson()
        badColor[0] = badColor[0].replace("#FF151926", "#151926")
        expectValidationFailure(wrapDocument(badColor)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field == "groundBaseColor" })
        }
    }

    @Test
    fun loadFromJson_rejectsInvalidGeometryEnumsAndSpawns() {
        // Non-positive dimensions & empty walkableRects
        val badDims = validZonesJson()
        badDims[0] = badDims[0].replace("\"worldWidth\": 860.0", "\"worldWidth\": 0.0")
        expectValidationFailure(wrapDocument(badDims)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field == "worldWidth" })
        }

        // Blocked defaultSpawn (inside top-left town house [215..299, 215..283])
        val blockedSpawn = validZonesJson()
        blockedSpawn[0] = blockedSpawn[0].replace(
            "\"defaultSpawn\": { \"x\": 430.0, \"y\": 515.0 }",
            "\"defaultSpawn\": { \"x\": 240.0, \"y\": 240.0 }"
        )
        expectValidationFailure(wrapDocument(blockedSpawn)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field == "defaultSpawn" })
        }

        // Blocked cross-zone exit spawnPos (NORTH_1 S exit pointing to void (10,10) in TOWN_HAVEN)
        val blockedExitSpawn = validZonesJson()
        blockedExitSpawn[1] = blockedExitSpawn[1].replace(
            "\"spawnPos\": { \"x\": 430.0, \"y\": 130.0 }",
            "\"spawnPos\": { \"x\": 10.0, \"y\": 10.0 }"
        )
        expectValidationFailure(wrapDocument(blockedExitSpawn)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "NORTH_1" && it.field == "exits[0].spawnPos" })
        }

        // Unknown obstacle kind and enemy archetype
        val badEnums = validZonesJson()
        badEnums[0] = badEnums[0].replace("\"kind\": \"TOWN_HOUSE\"", "\"kind\": \"VOID_BOX\"")
        badEnums[1] = badEnums[1].replace("\"archetype\": \"BREEZE_WISP\"", "\"archetype\": \"UNKNOWN_BEAST\"")
        expectValidationFailure(wrapDocument(badEnums)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "TOWN_HAVEN" && it.field.endsWith(".kind") })
            assertTrue(ex.errors.any { it.zoneId == "NORTH_1" && it.field.endsWith(".archetype") })
        }

        // Missing enemy id from injected EnemyRegistry
        val reducedEnemies = EnemyCatalog.builtinEnemies.filterNot { it.id == EnemyArchetype.BREEZE_WISP.name }
        val customEnemyRegistry = object : com.example.game.EnemyRegistry {
            private val delegate = MapEnemyRegistry(EnemyCatalog.builtinEnemies)
            override val allEnemies: List<EnemySpec> = reducedEnemies
            override fun findById(id: String): EnemySpec? =
                if (id == EnemyArchetype.BREEZE_WISP.name) null else delegate.findById(id)
            override fun get(id: String): EnemySpec =
                findById(id) ?: throw NoSuchElementException("Unknown enemy id '$id'.")
            override fun findByBossId(bossId: String): EnemySpec? = delegate.findByBossId(bossId)
            override fun requiredMiniBossId(element: ElementType): String? = delegate.requiredMiniBossId(element)
        }
        try {
            ZoneContentLoader.loadFromJson(
                json = wrapDocument(validZonesJson()),
                enemyRegistry = customEnemyRegistry
            )
            fail("Expected ZoneValidationException for unknown enemy archetype")
        } catch (ex: ZoneValidationException) {
            assertTrue(ex.errors.any { it.zoneId == "NORTH_1" && it.field.contains("archetype") })
        }
    }

    @Test
    fun loadFromJson_rejectsDuplicateInteractableIdsAndMismatchedDialogueReferences() {
        // Duplicate interactable id across TOWN_HAVEN and NORTH_1
        val dupInteractable = validZonesJson()
        dupInteractable[1] = dupInteractable[1].replace("\"id\": \"lore_north_1\"", "\"id\": \"npc_elder\"")
        expectValidationFailure(wrapDocument(dupInteractable)) { ex ->
            assertTrue(ex.errors.any { it.message.contains("Duplicate interactable id 'npc_elder'") })
        }

        // Missing expected dialogue ref
        val customRefs = WorldZones.builtinDialogueRefs() + DialogueInteractableRef(
            zoneId = ZoneId.NORTH_2.name,
            interactableId = "lore_missing_node",
            category = InteractableType.LORE_TABLET
        )
        try {
            ZoneContentLoader.loadFromJson(
                json = wrapDocument(validZonesJson()),
                expectedDialogueRefs = customRefs
            )
            fail("Expected ZoneValidationException for missing dialogue interactable")
        } catch (ex: ZoneValidationException) {
            assertTrue(ex.errors.any { it.message.contains("lore_missing_node") })
        }
    }

    @Test
    fun catalogLoader_resetsToBuiltinFallbackOnIoOrValidationError() {
        val validDoc = wrapDocument(validZonesJson())
        val okSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(validDoc.toByteArray(Charsets.UTF_8)) }
        )
        assertEquals(ZoneCatalogSource.ASSET_JSON, okSource)
        assertEquals(ZoneCatalogSource.ASSET_JSON, WorldZones.activeSource)

        var fallbackError: Exception? = null
        val ioFallback = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Simulated missing asset") },
            onFallback = { fallbackError = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, ioFallback)
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, WorldZones.activeSource)
        assertTrue(fallbackError is IOException)
        assertEquals(WorldZones.builtinZones, WorldZones.allZones)
    }

    @Test
    fun worldZonesAndDialogueCatalog_stayConsistentAcrossInstallOrderAndOverlays() {
        // 1. Load zones JSON while DialogueCatalog stays in BUILTIN_FALLBACK
        val loadedZones = FileInputStream(locateZonesJson()).use { ZoneContentLoader.loadFromStream(it) }
        WorldZones.installLoadedZones(loadedZones)
        assertEquals(ZoneCatalogSource.ASSET_JSON, WorldZones.activeSource)
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)
        val townWithFallbackDialogue = WorldZones.get(ZoneId.TOWN_HAVEN)
        val elderFallback = townWithFallbackDialogue.interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren — Keeper of the Compass", elderFallback.dialogueTitle)
        assertTrue(elderFallback.dialogueBody.contains("Four virtues anchor our realm"))

        // 2. Install custom DialogueCatalog entries -> WorldZones.resolvedZonesById updates automatically
        val customEntries = DialogueCatalog.builtinEntries.map { entry ->
            if (entry.interactableId == "npc_elder") {
                entry.copy(title = "Elder Maren (Custom)", body = "Custom dialogue body.")
            } else {
                entry
            }
        }
        DialogueCatalog.installLoadedEntries(customEntries)
        val elderUpdated = WorldZones.get(ZoneId.TOWN_HAVEN).interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren (Custom)", elderUpdated.dialogueTitle)
        assertEquals("Custom dialogue body.", elderUpdated.dialogueBody)

        // 3. Reset DialogueCatalog -> WorldZones restores fallback dialogue on ASSET_JSON zones
        DialogueCatalog.resetToFallback()
        val elderRestored = WorldZones.get(ZoneId.TOWN_HAVEN).interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren — Keeper of the Compass", elderRestored.dialogueTitle)
    }

    @Test
    fun injectedMapZoneRegistry_drivesGameEngineWithoutGlobalMutation() {
        val customZones = WorldZones.builtinZones.map { zone ->
            if (zone.id == ZoneId.TOWN_HAVEN.name) {
                zone.copy(
                    title = "Custom Sanctuary",
                    defaultSpawn = Vec2(430f, 360f)
                )
            } else {
                zone
            }
        }
        val customRegistry = MapZoneRegistry(customZones)
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.NORTH_1.name),
            zoneRegistry = customRegistry
        )
        assertEquals("Zephyr Outskirts", engine.snapshot().zone.title)

        engine.warpToZone(ZoneId.TOWN_HAVEN)
        val snap = engine.snapshot()
        assertEquals(ZoneId.TOWN_HAVEN.name, snap.zone.id)
        assertEquals("Custom Sanctuary", snap.zone.title)
        assertEquals(Vec2(430f, 360f), snap.playerPos)
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, WorldZones.activeSource)
        assertEquals("Havenreach Square", WorldZones.get(ZoneId.TOWN_HAVEN).title)

        // Verify triggerNearbyInteract / mirror portal also respect injected zoneRegistry
        val portalEngine = GameEngine(
            initialSave = CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            ),
            zoneRegistry = customRegistry
        )
        assertTrue(portalEngine.tryEnterMirrorPortal())
        val events = portalEngine.tick(0.016f)
        assertTrue(events.any { it is EngineEvent.ZoneChanged && it.newZone == ZoneId.FINAL_SANCTUM.name })
    }

    @Test
    fun loadFromJson_acceptsAdditionalJsonDefinedZonesAndCompactSetsWithoutEnumChanges() {
        val dungeon1Json = """
            {
              "id": "DUNGEON_1",
              "title": "Sunken Vault",
              "subtitle": "Forgotten Crypt · I",
              "virtueTheme": "Echoes of Dust",
              "difficultyLabel": "Dungeon · Depth 1",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF121820",
              "groundAccentColor": "#FF202A38",
              "particleColor": "#FFE5B85B",
              "defaultSpawn": { "x": 400.0, "y": 400.0 },
              "isSafeZone": false,
              "isLairCorruptionActive": false,
              "walkableRects": [ { "x": 120.0, "y": 120.0, "width": 560.0, "height": 560.0 } ],
              "obstacles": [ { "x": 220.0, "y": 220.0, "width": 60.0, "height": 60.0, "kind": "STONE_PILLAR" } ],
              "exits": [
                {
                  "label": "N: Havenreach",
                  "direction": "NORTH",
                  "position": { "x": 400.0, "y": 150.0 },
                  "radius": 44.0,
                  "targetZone": "TOWN_HAVEN",
                  "spawnPos": { "x": 430.0, "y": 515.0 },
                  "accentColor": "#FFE5B85B"
                },
                {
                  "label": "S: Abyss Vault",
                  "direction": "SOUTH",
                  "position": { "x": 400.0, "y": 640.0 },
                  "radius": 44.0,
                  "targetZone": "DUNGEON_2",
                  "spawnPos": { "x": 400.0, "y": 220.0 },
                  "accentColor": "#FF5BA8E5"
                }
              ],
              "interactables": [],
              "enemySpawns": [
                { "archetype": "BREEZE_WISP", "position": { "x": 520.0, "y": 400.0 } }
              ]
            }
        """.trimIndent()

        val dungeon2Json = """
            {
              "id": "DUNGEON_2",
              "title": "Abyssal Archive",
              "subtitle": "Forgotten Crypt · II",
              "virtueTheme": "Echoes of Dust",
              "difficultyLabel": "Dungeon · Depth 2",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF10141E",
              "groundAccentColor": "#FF1D2436",
              "particleColor": "#FF5BA8E5",
              "defaultSpawn": { "x": 400.0, "y": 220.0 },
              "isSafeZone": false,
              "isLairCorruptionActive": false,
              "walkableRects": [ { "x": 140.0, "y": 140.0, "width": 520.0, "height": 520.0 } ],
              "obstacles": [],
              "exits": [
                {
                  "label": "N: Sunken Vault",
                  "direction": "NORTH",
                  "position": { "x": 400.0, "y": 170.0 },
                  "radius": 44.0,
                  "targetZone": "DUNGEON_1",
                  "spawnPos": { "x": 400.0, "y": 540.0 },
                  "accentColor": "#FFE5B85B"
                }
              ],
              "interactables": [],
              "enemySpawns": [
                { "archetype": "TIDE_SNAPPER", "position": { "x": 400.0, "y": 480.0 } }
              ]
            }
        """.trimIndent()

        // 1. All 18 zones + 2 additional JSON zones load and validate cleanly
        val expandedList = validZonesJson() + dungeon1Json + dungeon2Json
        val expandedZones = ZoneContentLoader.loadFromJson(wrapDocument(expandedList))
        assertEquals(20, expandedZones.size)
        assertTrue(expandedZones.any { it.id == "DUNGEON_1" && it.title == "Sunken Vault" })
        assertTrue(expandedZones.any { it.id == "DUNGEON_2" && it.title == "Abyssal Archive" })

        WorldZones.installLoadedZones(expandedZones)
        assertEquals(20, WorldZones.allZones.size)
        assertEquals("Sunken Vault", WorldZones.get("DUNGEON_1").title)
        assertEquals("DUNGEON_2", WorldZones.parseOrDefault("DUNGEON_2"))

        // 2. A compact custom zone set (< 18 zones, containing TOWN_HAVEN + DUNGEON_1 + DUNGEON_2) is also accepted
        val compactTown = WorldZones.builtinZones.first { it.id == ZoneId.TOWN_HAVEN.name }.copy(
            exits = listOf(
                com.example.game.ZoneExit(
                    label = "S: Sunken Vault",
                    direction = com.example.game.CardinalDirection.SOUTH,
                    position = Vec2(430f, 765f),
                    targetZone = "DUNGEON_1",
                    spawnPos = Vec2(400f, 400f),
                    accentColorArgb = 0xFFE5B85BL
                )
            ),
            interactables = emptyList()
        )
        val compactLoaded = ZoneContentLoader.loadFromJson(
            json = wrapDocument(listOf(zoneToJson(compactTown), dungeon1Json, dungeon2Json)),
            expectedDialogueRefs = emptyList()
        )
        assertEquals(listOf("TOWN_HAVEN", "DUNGEON_1", "DUNGEON_2"), compactLoaded.map { it.id })
    }

    @Test
    fun loadFromJson_rejectsInvalidZoneIdsDanglingExitTargetsAndBlockedAdditionalSpawns() {
        val base = validZonesJson()
        // Invalid characters in zone ID (pipe delimiter or space)
        val badIdDoc = wrapDocument(base + base[1].replace("\"id\": \"NORTH_1\"", "\"id\": \"BAD|ZONE\""))
        expectValidationFailure(badIdDoc) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("Invalid zone id") })
        }

        // Blank zone ID
        val blankIdDoc = wrapDocument(base + base[1].replace("\"id\": \"NORTH_1\"", "\"id\": \"   \""))
        expectValidationFailure(blankIdDoc) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("blank") })
        }

        // Additional zone with dangling targetZone
        val danglingExtra = """
            {
              "id": "DUNGEON_X",
              "title": "Broken Crypt",
              "subtitle": "Sub",
              "virtueTheme": "Echo",
              "difficultyLabel": "Stage 1",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF10141E",
              "groundAccentColor": "#FF1D2436",
              "particleColor": "#FF5BA8E5",
              "defaultSpawn": { "x": 400.0, "y": 400.0 },
              "walkableRects": [ { "x": 100.0, "y": 100.0, "width": 600.0, "height": 600.0 } ],
              "obstacles": [],
              "exits": [
                {
                  "label": "N: Missing",
                  "direction": "NORTH",
                  "position": { "x": 400.0, "y": 150.0 },
                  "radius": 44.0,
                  "targetZone": "NONEXISTENT_ZONE",
                  "spawnPos": { "x": 400.0, "y": 400.0 },
                  "accentColor": "#FFE5B85B"
                }
              ],
              "interactables": [],
              "enemySpawns": []
            }
        """.trimIndent()
        expectValidationFailure(wrapDocument(base + danglingExtra)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "DUNGEON_X" && it.field == "exits[0].targetZone" })
        }

        // Additional zone with blocked defaultSpawn (outside walkableRects)
        val blockedExtra = danglingExtra
            .replace("\"targetZone\": \"NONEXISTENT_ZONE\"", "\"targetZone\": \"TOWN_HAVEN\"")
            .replace("\"defaultSpawn\": { \"x\": 400.0, \"y\": 400.0 }", "\"defaultSpawn\": { \"x\": 20.0, \"y\": 20.0 }")
        expectValidationFailure(wrapDocument(base + blockedExtra)) { ex ->
            assertTrue(ex.errors.any { it.zoneId == "DUNGEON_X" && it.field == "defaultSpawn" })
        }
    }

    @Test
    fun loadFromJson_acceptsAdditionalJsonDefinedEnemySpawnsAndRejectsUnresolvedOrInvalidSpawnIds() {
        val frostWisp = EnemySpec(
            id = "FROST_WISP",
            displayName = "Frost Wisp",
            element = ElementType.WATER,
            baseHp = 45,
            moveSpeed = 80f,
            radius = 18f,
            attackDamage = 8,
            attackRange = 130f,
            windUpSec = 0.8f,
            cooldownSec = 1.6f,
            shardReward = 14
        )
        val expandedRegistry = MapEnemyRegistry(EnemyCatalog.builtinEnemies + frostWisp)

        val dungeonWithCustomEnemy = """
            {
              "id": "FROST_DUNGEON",
              "title": "Frost Vault",
              "subtitle": "Frozen Hall",
              "virtueTheme": "Still Waters",
              "difficultyLabel": "Dungeon",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF101824",
              "groundAccentColor": "#FF1C2A3A",
              "particleColor": "#FF5BA8E5",
              "defaultSpawn": { "x": 400.0, "y": 400.0 },
              "walkableRects": [ { "x": 100.0, "y": 100.0, "width": 600.0, "height": 600.0 } ],
              "obstacles": [],
              "exits": [],
              "interactables": [],
              "enemySpawns": [
                { "enemyId": "FROST_WISP", "position": { "x": 400.0, "y": 260.0 } }
              ]
            }
        """.trimIndent()

        val loaded = ZoneContentLoader.loadFromJson(
            json = wrapDocument(validZonesJson() + dungeonWithCustomEnemy),
            enemyRegistry = expandedRegistry
        )
        val dungeon = loaded.first { it.id == "FROST_DUNGEON" }
        assertEquals("FROST_WISP", dungeon.enemySpawns.single().enemyId)

        // Unresolved spawn reference fails when using default EnemyCatalog (which lacks FROST_WISP)
        expectValidationFailure(wrapDocument(validZonesJson() + dungeonWithCustomEnemy)) { ex ->
            assertTrue(
                ex.errors.any {
                    it.zoneId == "FROST_DUNGEON" &&
                        it.field == "enemySpawns[0].enemyId" &&
                        it.message.contains("missing from active EnemyRegistry")
                }
            )
        }

        // Invalid spawn ID format is rejected even against expanded registry
        val invalidCharSpawn = dungeonWithCustomEnemy.replace("\"FROST_WISP\"", "\"BAD|SPAWN\"")
        try {
            ZoneContentLoader.loadFromJson(
                json = wrapDocument(validZonesJson() + invalidCharSpawn),
                enemyRegistry = expandedRegistry
            )
            fail("Expected ZoneValidationException for invalid enemy spawn id")
        } catch (ex: ZoneValidationException) {
            assertTrue(
                ex.errors.any {
                    it.zoneId == "FROST_DUNGEON" &&
                        it.field == "enemySpawns[0].enemyId" &&
                        it.message.contains("Invalid enemy id")
                }
            )
        }
    }

    @Test
    fun loadFromJson_parsesOptionalCompassMetadataAndNormalizesMissingOrBlankFields() {
        val withCompassMeta = """
            {
              "id": "CRYPT_WING",
              "title": "Crypt Wing",
              "subtitle": "Subterranean Hall",
              "virtueTheme": "Quiet Resolve",
              "difficultyLabel": "Depth 1",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF101824",
              "groundAccentColor": "#FF1C2A3A",
              "particleColor": "#FF5BA8E5",
              "defaultSpawn": { "x": 400.0, "y": 400.0 },
              "walkableRects": [ { "x": 100.0, "y": 100.0, "width": 600.0, "height": 600.0 } ],
              "obstacles": [],
              "exits": [],
              "interactables": [],
              "enemySpawns": [],
              "compassOrder": 18,
              "compassDescription": "Relic Chamber",
              "compassRegion": "Sunken Crypt"
            }
        """.trimIndent()

        val withoutCompassMeta = """
            {
              "id": "UNLABELED_HALL",
              "title": "Unlabeled Hall",
              "subtitle": "Side Room",
              "virtueTheme": "Echoing Calm",
              "difficultyLabel": "Optional",
              "worldWidth": 800.0,
              "worldHeight": 800.0,
              "groundBaseColor": "#FF101824",
              "groundAccentColor": "#FF1C2A3A",
              "particleColor": "#FF5BA8E5",
              "defaultSpawn": { "x": 400.0, "y": 400.0 },
              "walkableRects": [ { "x": 100.0, "y": 100.0, "width": 600.0, "height": 600.0 } ],
              "obstacles": [],
              "exits": [],
              "interactables": [],
              "enemySpawns": [],
              "compassDescription": "   ",
              "compassRegion": ""
            }
        """.trimIndent()

        val loaded = ZoneContentLoader.loadFromJson(
            wrapDocument(validZonesJson() + withCompassMeta + withoutCompassMeta)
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

    private fun locateDialogueJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/dialogue.json"),
            File("src/main/assets/content/dialogue.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/dialogue.json")
    }

    private fun builtinDialogueEntriesJson(): MutableList<String> =
        DialogueCatalog.builtinEntries.map { entry ->
            val loreFlagJson = entry.loreFlagId?.let { "\"${escapeJson(it)}\"" } ?: "null"
            """
            {
              "id": "${escapeJson(entry.id)}",
              "interactableId": "${escapeJson(entry.interactableId)}",
              "zoneId": "${escapeJson(entry.zoneId)}",
              "category": "${entry.category.name}",
              "title": "${escapeJson(entry.title)}",
              "body": "${escapeJson(entry.body)}",
              "loreFlagId": $loreFlagJson
            }
            """.trimIndent()
        }.toMutableList()

    private fun wrapDialogueDocument(entries: List<String>, schemaVersion: Int = 1): String =
        """
        {
          "schemaVersion": $schemaVersion,
          "entries": [
            ${entries.joinToString(",\n")}
          ]
        }
        """.trimIndent()

    private fun customSanctumZoneJson(
        interactablesJson: String
    ): String = """
        {
          "id": "CUSTOM_SANCTUM",
          "title": "Custom Sanctum",
          "subtitle": "Archive Wing",
          "virtueTheme": "Memory",
          "difficultyLabel": "Optional",
          "worldWidth": 800.0,
          "worldHeight": 800.0,
          "groundBaseColor": "#FF101824",
          "groundAccentColor": "#FF1C2A3A",
          "particleColor": "#FFE5B85B",
          "defaultSpawn": { "x": 400.0, "y": 400.0 },
          "isSafeZone": true,
          "isLairCorruptionActive": false,
          "walkableRects": [ { "x": 100.0, "y": 100.0, "width": 600.0, "height": 600.0 } ],
          "obstacles": [],
          "exits": [],
          "interactables": [ $interactablesJson ],
          "enemySpawns": []
        }
    """.trimIndent()

    @Test
    fun candidateDialogueValidation_allowsNewZoneWithNewNpcAndLoreEntries() {
        val customInteractables = """
            {
              "id": "npc_archivist",
              "label": "Archivist",
              "type": "ELDER_DIALOGUE",
              "position": { "x": 320.0, "y": 300.0 },
              "radius": 44.0,
              "accentColor": "#FFE5B85B"
            },
            {
              "id": "lore_custom_stele",
              "label": "Stele",
              "type": "LORE_TABLET",
              "position": { "x": 480.0, "y": 300.0 },
              "radius": 40.0,
              "accentColor": "#FF7DD3FC"
            }
        """.trimIndent()
        val zonesJson = wrapDocument(validZonesJson() + customSanctumZoneJson(customInteractables))

        val extraDialogueEntries = listOf(
            """
            {
              "id": "npc_archivist",
              "interactableId": "npc_archivist",
              "zoneId": "CUSTOM_SANCTUM",
              "category": "ELDER_DIALOGUE",
              "title": "Archivist Lyra",
              "body": "These vaults hold records older than the Compass itself.",
              "loreFlagId": null
            }
            """.trimIndent(),
            """
            {
              "id": "lore_custom_stele",
              "interactableId": "lore_custom_stele",
              "zoneId": "CUSTOM_SANCTUM",
              "category": "LORE_TABLET",
              "title": "Stele of First Ink",
              "body": "Before stone was carved, names traveled from voice to voice.",
              "loreFlagId": "LORE_CUSTOM_STELE"
            }
            """.trimIndent()
        )
        val dialogueJson = wrapDialogueDocument(builtinDialogueEntriesJson() + extraDialogueEntries)

        val zoneSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(zonesJson.toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                ByteArrayInputStream(dialogueJson.toByteArray(Charsets.UTF_8)).use {
                    DialogueContentLoader.loadRefsFromStream(it, "dialogue.json")
                }
            },
            fileName = "zones.json"
        )
        assertEquals(ZoneCatalogSource.ASSET_JSON, zoneSource)
        assertEquals(19, WorldZones.allZones.size)

        val dialogueSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(dialogueJson.toByteArray(Charsets.UTF_8)) },
            fileName = "dialogue.json"
        )
        assertEquals(DialogueCatalogSource.ASSET_JSON, dialogueSource)
        assertEquals(12, DialogueCatalog.allEntries.size)

        val customZone = WorldZones.get("CUSTOM_SANCTUM")
        val npc = customZone.interactables.first { it.id == "npc_archivist" }
        assertEquals(InteractableType.ELDER_DIALOGUE, npc.type)
        assertEquals("Archivist Lyra", npc.dialogueTitle)
        assertEquals("These vaults hold records older than the Compass itself.", npc.dialogueBody)
        assertEquals(null, npc.loreFlagId)

        val lore = customZone.interactables.first { it.id == "lore_custom_stele" }
        assertEquals(InteractableType.LORE_TABLET, lore.type)
        assertEquals("Stele of First Ink", lore.dialogueTitle)
        assertEquals("Before stone was carved, names traveled from voice to voice.", lore.dialogueBody)
        assertEquals("LORE_CUSTOM_STELE", lore.loreFlagId)

        // Single-file dialogue validation remains strict even when expectedRefs is null
        val blankTitleDialogue = wrapDialogueDocument(
            builtinDialogueEntriesJson() + """
            {
              "id": "lore_blank",
              "interactableId": "lore_blank",
              "zoneId": "CUSTOM_SANCTUM",
              "category": "LORE_TABLET",
              "title": "   ",
              "body": "Valid body.",
              "loreFlagId": "LORE_BLANK"
            }
            """.trimIndent()
        )
        try {
            DialogueContentLoader.loadRefsFromJson(blankTitleDialogue, "dialogue.json")
            fail("Expected DialogueValidationException for blank title")
        } catch (ex: DialogueValidationException) {
            assertTrue(ex.errors.any { it.field == "title" })
        }

        val duplicateIdDialogue = wrapDialogueDocument(
            builtinDialogueEntriesJson() + builtinDialogueEntriesJson().first()
        )
        try {
            DialogueContentLoader.loadRefsFromJson(duplicateIdDialogue, "dialogue.json")
            fail("Expected DialogueValidationException for duplicate id")
        } catch (ex: DialogueValidationException) {
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("Duplicate") })
        }
    }

    @Test
    fun candidateDialogueValidation_rejectsMissingMismatchedOrInvalidRefsAndFallsBackSafely() {
        val baseDialogueJson = wrapDialogueDocument(builtinDialogueEntriesJson())

        // Case A: Zone references an NPC omitted from candidate dialogue.json
        val missingNpcZoneJson = wrapDocument(
            validZonesJson() + customSanctumZoneJson(
                """
                {
                  "id": "npc_missing_dialogue",
                  "label": "Missing NPC",
                  "type": "ELDER_DIALOGUE",
                  "position": { "x": 320.0, "y": 300.0 },
                  "radius": 44.0,
                  "accentColor": "#FFE5B85B"
                }
                """.trimIndent()
            )
        )
        var capturedA: Throwable? = null
        val sourceA = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(missingNpcZoneJson.toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                DialogueContentLoader.loadRefsFromJson(baseDialogueJson, "dialogue.json")
            },
            onFallback = { capturedA = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, sourceA)
        assertEquals(18, WorldZones.allZones.size)
        assertTrue(capturedA is ZoneValidationException)
        assertTrue(capturedA!!.message!!.contains("npc_missing_dialogue"))

        // Case B: Candidate dialogue.json declares an orphan lore entry missing from zones.json
        val orphanDialogueJson = wrapDialogueDocument(
            builtinDialogueEntriesJson() + """
            {
              "id": "lore_orphan_entry",
              "interactableId": "lore_orphan_entry",
              "zoneId": "TOWN_HAVEN",
              "category": "LORE_TABLET",
              "title": "Orphan Tablet",
              "body": "No zone places this tablet.",
              "loreFlagId": "LORE_ORPHAN"
            }
            """.trimIndent()
        )
        var capturedB: Throwable? = null
        val sourceB = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(wrapDocument(validZonesJson()).toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                DialogueContentLoader.loadRefsFromJson(orphanDialogueJson, "dialogue.json")
            },
            onFallback = { capturedB = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, sourceB)
        assertEquals(18, WorldZones.allZones.size)
        assertTrue(capturedB is ZoneValidationException)
        assertTrue(capturedB!!.message!!.contains("lore_orphan_entry"))

        // Case C: Category mismatch between zone interactable and candidate dialogue entry
        val categoryMismatchZoneJson = wrapDocument(
            validZonesJson() + customSanctumZoneJson(
                """
                {
                  "id": "node_mismatch",
                  "label": "Hermit",
                  "type": "PYRE_HERMIT",
                  "position": { "x": 320.0, "y": 300.0 },
                  "radius": 44.0,
                  "accentColor": "#FFE5B85B"
                }
                """.trimIndent()
            )
        )
        val categoryMismatchDialogueJson = wrapDialogueDocument(
            builtinDialogueEntriesJson() + """
            {
              "id": "node_mismatch",
              "interactableId": "node_mismatch",
              "zoneId": "CUSTOM_SANCTUM",
              "category": "LORE_TABLET",
              "title": "Wrong Category",
              "body": "Declared as a lore tablet instead of PYRE_HERMIT.",
              "loreFlagId": "LORE_MISMATCH"
            }
            """.trimIndent()
        )
        var capturedC: Throwable? = null
        val sourceC = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(categoryMismatchZoneJson.toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                DialogueContentLoader.loadRefsFromJson(categoryMismatchDialogueJson, "dialogue.json")
            },
            onFallback = { capturedC = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, sourceC)
        assertTrue(capturedC is ZoneValidationException)

        // Case D: Zone ID mismatch between zone interactable and candidate dialogue entry
        val zoneMismatchDialogueJson = wrapDialogueDocument(
            builtinDialogueEntriesJson() + """
            {
              "id": "node_mismatch",
              "interactableId": "node_mismatch",
              "zoneId": "TOWN_HAVEN",
              "category": "PYRE_HERMIT",
              "title": "Wrong Zone",
              "body": "Declared in TOWN_HAVEN instead of CUSTOM_SANCTUM.",
              "loreFlagId": null
            }
            """.trimIndent()
        )
        var capturedD: Throwable? = null
        val sourceD = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(categoryMismatchZoneJson.toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                DialogueContentLoader.loadRefsFromJson(zoneMismatchDialogueJson, "dialogue.json")
            },
            onFallback = { capturedD = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, sourceD)
        assertTrue(capturedD is ZoneValidationException)

        // Case E: Invalid candidate dialogue.json triggers safe fallback
        var capturedE: Throwable? = null
        val sourceE = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(wrapDocument(validZonesJson()).toByteArray(Charsets.UTF_8)) },
            loadExpectedDialogueRefs = {
                DialogueContentLoader.loadRefsFromJson("{ \"schemaVersion\": 1, \"entries\": [] }", "dialogue.json")
            },
            onFallback = { capturedE = it }
        )
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, sourceE)
        assertTrue(capturedE is DialogueValidationException)

        // Case F: Existing built-in zones.json + dialogue.json assets load together cleanly
        val zonesAsset = locateZonesJson()
        val dialogueAsset = locateDialogueJson()
        val assetZoneSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(zonesAsset) },
            loadExpectedDialogueRefs = {
                FileInputStream(dialogueAsset).use {
                    DialogueContentLoader.loadRefsFromStream(it, "dialogue.json")
                }
            },
            fileName = "zones.json"
        )
        assertEquals(ZoneCatalogSource.ASSET_JSON, assetZoneSource)
        assertEquals(18, WorldZones.allZones.size)
        val assetDialogueSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(dialogueAsset) },
            fileName = "dialogue.json"
        )
        assertEquals(DialogueCatalogSource.ASSET_JSON, assetDialogueSource)
        assertEquals(10, DialogueCatalog.allEntries.size)
    }
}
