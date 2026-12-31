package com.example

import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.DialogueEntry
import com.example.game.DialogueInteractableRef
import com.example.game.InteractableType
import com.example.game.MapDialogueRegistry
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
import java.io.IOException

class DialogueContentLoaderTest {

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
    }

    private val fixtureEntries: List<DialogueEntry> = listOf(
        DialogueEntry(
            id = "npc_elder",
            interactableId = "npc_elder",
            zoneId = "ROOM_HUB",
            category = InteractableType.ELDER_DIALOGUE,
            title = "Elder Maren \u2014 Keeper of the Compass",
            body = "First line.\n\nSecond line.",
            loreFlagId = null
        ),
        DialogueEntry(
            id = "npc_hermit",
            interactableId = "npc_hermit",
            zoneId = "ROOM_CAVE",
            category = InteractableType.PYRE_HERMIT,
            title = "Hermit of the Ember",
            body = "Keep the flame steady.",
            loreFlagId = "LORE_HERMIT_COUNSEL"
        ),
        DialogueEntry(
            id = "lore_tablet_1",
            interactableId = "lore_tablet_1",
            zoneId = "ROOM_SHRINE",
            category = InteractableType.LORE_TABLET,
            title = "Inscription of Quiet Breath",
            body = "Breathe before you strike.",
            loreFlagId = "LORE_TABLET_1"
        )
    )

    private val fixtureRefs: List<DialogueInteractableRef> = fixtureEntries.map {
        DialogueInteractableRef(
            zoneId = it.zoneId,
            interactableId = it.interactableId,
            category = it.category
        )
    }

    private fun validEntriesJson(): MutableList<String> =
        fixtureEntries.map { entry ->
            val loreJson = entry.loreFlagId?.let { "\"${escapeJson(it)}\"" } ?: "null"
            """
            {
              "id": "${escapeJson(entry.id)}",
              "interactableId": "${escapeJson(entry.interactableId)}",
              "zoneId": "${escapeJson(entry.zoneId)}",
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
        expectedRefs: List<DialogueInteractableRef>? = fixtureRefs,
        block: (DialogueValidationException) -> Unit
    ) {
        try {
            DialogueContentLoader.loadFromJson(json, fileName, expectedRefs)
            fail("Expected DialogueValidationException to be thrown")
        } catch (ex: DialogueValidationException) {
            block(ex)
        }
    }

    @Test
    fun loadFromJson_parsesValidEntriesRoundTrip() {
        val loaded = DialogueContentLoader.loadFromJson(
            json = wrapDocument(validEntriesJson()),
            fileName = "content/dialogue.json",
            expectedRefs = fixtureRefs
        )
        assertEquals(fixtureEntries, loaded)
        val elder = loaded.first { it.id == "npc_elder" }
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
                    "\"title\": \"${escapeJson(fixtureEntries.first().title)}\"",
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
        duplicateEntries[1] = duplicateEntries[0]
        expectValidationFailure(wrapDocument(duplicateEntries)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "id" })
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "interactableId" })
            assertTrue(ex.errors.any { it.entryId == "npc_hermit" && it.field == "interactableId" })
        }

        val duplicateLoreFlags = validEntriesJson()
        duplicateLoreFlags[2] = duplicateLoreFlags[2].replace("LORE_TABLET_1", "LORE_HERMIT_COUNSEL")
        expectValidationFailure(wrapDocument(duplicateLoreFlags)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "lore_tablet_1" && it.field == "loreFlagId" })
        }
    }

    @Test
    fun loadFromJson_rejectsUnknownInteractableAndMismatchedZoneOrCategoryAndBlankFields() {
        val invalidRefEntries = validEntriesJson()
        invalidRefEntries[0] = invalidRefEntries[0]
            .replace("\"interactableId\": \"npc_elder\"", "\"interactableId\": \"hearth_fountain\"")
        expectValidationFailure(wrapDocument(invalidRefEntries)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "npc_elder" && it.field == "interactableId" })
        }

        val wrongZoneAndCategory = validEntriesJson()
        wrongZoneAndCategory[0] = wrongZoneAndCategory[0]
            .replace("\"zoneId\": \"ROOM_HUB\"", "\"zoneId\": \"ROOM_OTHER\"")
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
            .replace("\"body\": \"Breathe before you strike.\"", "\"body\": \"\"")
        expectValidationFailure(wrapDocument(blankTitleAndBody)) { ex ->
            assertTrue(ex.errors.any { it.entryId == "lore_tablet_1" && it.field == "title" })
            assertTrue(ex.errors.any { it.entryId == "lore_tablet_1" && it.field == "body" })
        }

        val missingEntry = validEntriesJson().dropLast(1)
        expectValidationFailure(wrapDocument(missingEntry)) { ex ->
            val err = ex.errors.single()
            assertEquals("lore_tablet_1", err.entryId)
            assertEquals("interactableId", err.field)
        }
    }

    @Test
    fun loadIntoCatalogOrFallback_installsJsonEntriesAndFallsBackOnFailures() {
        DialogueCatalog.resetToFallback()
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)
        assertTrue(DialogueCatalog.allEntries.isEmpty())

        val customJson = wrapDocument(
            validEntriesJson().apply {
                this[0] = this[0].replace(
                    "Elder Maren \u2014 Keeper of the Compass",
                    "Elder Maren — JSON Loaded"
                )
            }
        )
        var capturedError: Exception? = null
        val loadedSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(customJson.toByteArray(Charsets.UTF_8)) },
            fileName = "content/dialogue.json",
            expectedRefs = fixtureRefs,
            onFallback = { capturedError = it }
        )
        assertNull(capturedError)
        assertEquals(DialogueCatalogSource.ASSET_JSON, loadedSource)
        assertEquals(DialogueCatalogSource.ASSET_JSON, DialogueCatalog.activeSource)
        assertEquals("Elder Maren — JSON Loaded", DialogueCatalog.getByInteractableId("npc_elder").title)

        // IOException triggers safe fallback and clears active entries
        val ioSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Missing dialogue asset") },
            fileName = "content/missing.json",
            expectedRefs = fixtureRefs,
            onFallback = { capturedError = it }
        )
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, ioSource)
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)
        assertTrue(capturedError is IOException)
        assertTrue(DialogueCatalog.allEntries.isEmpty())
    }

    @Test
    fun mapDialogueRegistry_validatesConstructedEntriesAndLookupApis() {
        val registry = MapDialogueRegistry(fixtureEntries, fixtureRefs)
        assertEquals(3, registry.allEntries.size)
        assertEquals("LORE_HERMIT_COUNSEL", registry.getByInteractableId("npc_hermit").loreFlagId)
        assertEquals("ROOM_CAVE", registry.findById("npc_hermit")?.zoneId)
        assertNull(registry.findByInteractableId("nonexistent"))

        try {
            MapDialogueRegistry(fixtureEntries.dropLast(1), fixtureRefs)
            fail("Expected IllegalArgumentException for missing interactable entry")
        } catch (ex: IllegalArgumentException) {
            assertTrue(ex.message!!.contains("lore_tablet_1"))
        }
    }
}
