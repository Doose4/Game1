package com.example

import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.DialogueEntry
import com.example.game.InteractableType
import com.example.game.MapDialogueRegistry
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.game.content.DialogueCatalogLoader
import com.example.game.content.DialogueContentLoader
import com.example.game.content.DialogueValidationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class DialogueContentLoaderTest {

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
    }

    private fun locateDialogueJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/dialogue.json"),
            File("src/main/assets/content/dialogue.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/dialogue.json")
    }

    private fun validEntriesJson(): MutableList<String> =
        DialogueCatalog.builtinEntries.map { entry ->
            val loreJson = entry.loreFlagId?.let { "\"${escapeJson(it)}\"" } ?: "null"
            """
            {
              "id": "${escapeJson(entry.id)}",
              "interactableId": "${escapeJson(entry.interactableId)}",
              "zoneId": "${entry.zoneId}",
              "category": "${entry.category.name}",
              "title": "${escapeJson(entry.title)}",
              "body": "${escapeJson(entry.body)}",
              "loreFlagId": $loreJson
            }
            """.trimIndent()
        }.toMutableList()

    private fun wrapDocument(entries: List<String>, schemaVersion: Int = 1): String =
        """
        {
          "schemaVersion": $schemaVersion,
          "entries": [
            ${entries.joinToString(",\n")}
          ]
        }
        """.trimIndent()

    private fun escapeJson(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")

    private fun expectValidationFailure(
        json: String,
        fileName: String = "dialogue.json",
        block: (DialogueValidationException) -> Unit
    ) {
        try {
            DialogueContentLoader.loadFromJson(json, fileName)
            fail("Expected DialogueValidationException to be thrown")
        } catch (ex: DialogueValidationException) {
            block(ex)
        }
    }

    @Test
    fun assetDialogueJson_matchesAll10BuiltinEntriesFieldForField() {
        val loaded = FileInputStream(locateDialogueJson()).use { stream ->
            DialogueContentLoader.loadFromStream(stream, "content/dialogue.json")
        }
        val builtin = DialogueCatalog.builtinEntries

        assertEquals(10, builtin.size)
        assertEquals(builtin.size, loaded.size)
        assertEquals(builtin, loaded)

        // Verify NPC dialogue and lore tablet counts and exact IDs
        val expectedIds = listOf(
            "npc_elder",
            "lore_lair_mirror",
            "lore_north_1",
            "lore_castle_4",
            "lore_east_1",
            "lore_east_4",
            "lore_west_1",
            "npc_hermit",
            "lore_south_1",
            "lore_south_4"
        )
        assertEquals(expectedIds, loaded.map { it.id })

        val elder = loaded.first { it.id == "npc_elder" }
        assertEquals("Elder Maren \u2014 Keeper of the Compass", elder.title)
        assertTrue(elder.body.contains("\n\n"))
        assertNull(elder.loreFlagId)

        val hermit = loaded.first { it.id == "npc_hermit" }
        assertEquals(InteractableType.PYRE_HERMIT, hermit.category)
        assertEquals("LORE_HERMIT_COUNSEL", hermit.loreFlagId)
    }

    @Test
    fun loadFromJson_rejectsMalformedEmptyAndTypeMismatchedJson() {
        expectValidationFailure("", "custom_dialogue.json") { ex ->
            assertEquals("custom_dialogue.json", ex.errors.single().file)
            assertTrue(ex.message!!.contains("custom_dialogue.json"))
        }

        expectValidationFailure("{ \"schemaVersion\": 1, \"entries\": [ ", "dialogue.json") { ex ->
            assertEquals("dialogue.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }

        val badType = wrapDocument(
            validEntriesJson().apply {
                this[0] = this[0].replace(
                    "\"title\": \"${escapeJson(DialogueCatalog.builtinEntries.first().title)}\"",
                    "\"title\": {\"unexpected\": true}"
                )
            }
        )
        expectValidationFailure(badType) { ex ->
            assertEquals("dialogue.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }
    }

    @Test
    fun loadFromJson_rejectsUnsupportedSchemaVersionAndMissingOrEmptyEntries() {
        expectValidationFailure(wrapDocument(validEntriesJson(), schemaVersion = 2)) { ex ->
            assertTrue(ex.errors.any { it.field == "schemaVersion" })
        }

        expectValidationFailure("""{"schemaVersion": 1}""") { ex ->
            assertTrue(ex.errors.any { it.field == "entries" })
        }

        expectValidationFailure("""{"schemaVersion": 1, "entries": []}""") { ex ->
            assertTrue(ex.errors.any { it.field == "entries" })
        }
    }

    @Test
    fun loadFromJson_rejectsDuplicateIdsInteractableIdsAndLoreFlags() {
        val duplicateEntries = validEntriesJson()
        // Duplicate the whole elder entry at slot 1 (losing lore_lair_mirror)
        duplicateEntries[1] = duplicateEntries[0]
        expectValidationFailure(wrapDocument(duplicateEntries)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "id" })
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "interactableId" })
            assertTrue(ex.errors.any { it.entryId == "lore_lair_mirror" && it.field == "interactableId" })
        }

        val duplicateLoreFlags = validEntriesJson()
        duplicateLoreFlags[2] = duplicateLoreFlags[2].replace("LORE_NORTH_1", "LORE_LAIR_MIRROR")
        expectValidationFailure(wrapDocument(duplicateLoreFlags)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "lore_north_1" && it.field == "loreFlagId" })
        }
    }

    @Test
    fun loadFromJson_rejectsUnknownInteractableAndMismatchedZoneOrCategoryAndBlankFields() {
        val invalidRefEntries = validEntriesJson()
        invalidRefEntries[0] = invalidRefEntries[0]
            .replace("\"interactableId\": \"npc_elder\"", "\"interactableId\": \"hearth_fountain\"")
        expectValidationFailure(wrapDocument(invalidRefEntries)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "interactableId" })
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "interactableId" })
        }

        val wrongZoneAndCategory = validEntriesJson()
        wrongZoneAndCategory[0] = wrongZoneAndCategory[0]
            .replace("\"zoneId\": \"TOWN_HAVEN\"", "\"zoneId\": \"NORTH_1\"")
            .replace("\"category\": \"ELDER_DIALOGUE\"", "\"category\": \"LORE_TABLET\"")
            .replace("\"loreFlagId\": null", "\"loreFlagId\": \"   \"")
        expectValidationFailure(wrapDocument(wrongZoneAndCategory)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "zoneId" })
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "category" })
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "loreFlagId" })
        }

        val blankTitleAndBody = validEntriesJson()
        blankTitleAndBody[2] = blankTitleAndBody[2]
            .replace("Inscription of Quiet Breath", "   ")
            .replace("\"body\": \"", "\"body\": \"\", \"unusedBody\": \"")
        expectValidationFailure(wrapDocument(blankTitleAndBody)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "lore_north_1" && it.field == "title" })
            assertTrue(ex.errors.any { it.entryId == "lore_north_1" && it.field == "body" })
        }

        val missingEntry = validEntriesJson().dropLast(1)
        expectValidationFailure(wrapDocument(missingEntry)) { ex ->
            val err = ex.errors.single()
            assertEquals("lore_south_4", err.entryId)
            assertEquals("interactableId", err.field)
        }
    }

    @Test
    fun loadIntoCatalogOrFallback_overlaysWorldZonesAndFallsBackOnFailures() {
        DialogueCatalog.resetToFallback()
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)

        val customJson = wrapDocument(
            validEntriesJson().apply {
                this[0] = this[0].replace(
                    "Elder Maren \\u2014 Keeper of the Compass".replace("\\u2014", "\u2014"),
                    "Elder Maren — JSON Loaded"
                )
            }
        )
        var capturedError: Exception? = null
        val loadedSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(customJson.toByteArray(Charsets.UTF_8)) },
            fileName = "content/dialogue.json",
            onFallback = { capturedError = it }
        )
        assertNull(capturedError)
        assertEquals(DialogueCatalogSource.ASSET_JSON, loadedSource)
        assertEquals(DialogueCatalogSource.ASSET_JSON, DialogueCatalog.activeSource)
        val elderNode = WorldZones.get(ZoneId.TOWN_HAVEN).interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren — JSON Loaded", elderNode.dialogueTitle)

        // IOException triggers safe fallback and restores original WorldZones title
        val ioSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Missing dialogue asset") },
            fileName = "content/missing.json",
            onFallback = { capturedError = it }
        )
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, ioSource)
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)
        assertTrue(capturedError is IOException)
        val restoredNode = WorldZones.get(ZoneId.TOWN_HAVEN).interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren \u2014 Keeper of the Compass", restoredNode.dialogueTitle)

        // Real asset file loads cleanly with parity
        val realSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateDialogueJson()) },
            fileName = "content/dialogue.json"
        )
        assertEquals(DialogueCatalogSource.ASSET_JSON, realSource)
        assertEquals(DialogueCatalog.builtinEntries, DialogueCatalog.allEntries)
    }

    @Test
    fun mapDialogueRegistry_validatesConstructedEntriesAndLookupApis() {
        val registry = MapDialogueRegistry(DialogueCatalog.builtinEntries)
        assertEquals(10, registry.allEntries.size)
        assertEquals("LORE_HERMIT_COUNSEL", registry.getByInteractableId("npc_hermit").loreFlagId)
        assertEquals(ZoneId.WEST_4.name, registry.findById("npc_hermit")?.zoneId)
        assertNull(registry.findByInteractableId("nonexistent"))

        val swapped: List<DialogueEntry> = DialogueCatalog.builtinEntries.dropLast(1)
        try {
            MapDialogueRegistry(swapped)
            fail("Expected IllegalArgumentException for missing interactable entry")
        } catch (ex: IllegalArgumentException) {
            assertTrue(ex.message!!.contains("lore_south_4"))
        }
    }
}
