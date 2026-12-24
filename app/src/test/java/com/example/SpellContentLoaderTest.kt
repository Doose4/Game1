package com.example

import com.example.game.ElementType
import com.example.game.ProjectileVisual
import com.example.game.SpellDelivery
import com.example.game.SpellStatusEffect
import com.example.game.SpellTier
import com.example.game.content.ContentValidationException
import com.example.game.content.SpellContentLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpellContentLoaderTest {

    private fun validSpellsEntries(): MutableList<String> {
        val entries = mutableListOf<String>()
        for (element in ElementType.entries) {
            for (tier in SpellTier.entries) {
                val id = "${element.name.lowercase()}_${tier.name.lowercase()}"
                val isStrong = tier == SpellTier.STRONG
                val delivery = if (isStrong) "PROJECTILE" else "MELEE_ARC"
                val speed = if (isStrong) 350.0f else 0.0f
                val visual = if (isStrong) "BEAM" else "SHARD"
                entries += """
                    {
                      "id": "$id",
                      "name": "${element.displayName} ${tier.label}",
                      "element": "${element.name}",
                      "tier": "${tier.name}",
                      "delivery": "$delivery",
                      "cooldownSec": 1.5,
                      "castLockSec": 0.15,
                      "rangeUnits": 120.0,
                      "radiusUnits": 60.0,
                      "projectileSpeed": $speed,
                      "baseDamage": 20,
                      "piercing": false,
                      "statusEffect": "NONE",
                      "projectileVisual": "$visual",
                      "aoeOnHitRadius": 0.0,
                      "description": "Test spell for $id."
                    }
                """.trimIndent()
            }
        }
        return entries
    }

    private fun wrapDocument(entries: List<String>, schemaVersion: Int = 1): String =
        """
        {
          "schemaVersion": $schemaVersion,
          "spells": [
            ${entries.joinToString(",\n")}
          ]
        }
        """.trimIndent()

    private fun expectValidationFailure(
        json: String,
        fileName: String = "spells.json",
        block: (ContentValidationException) -> Unit
    ) {
        try {
            SpellContentLoader.loadFromJson(json, fileName)
            fail("Expected ContentValidationException to be thrown")
        } catch (ex: ContentValidationException) {
            block(ex)
        }
    }

    @Test
    fun loadFromJson_parsesValid15SpellDocumentAndAppliesOptionalDefaults() {
        val entries = validSpellsEntries()
        // Replace first entry omitting optional fields (piercing, statusEffect, projectileVisual, aoeOnHitRadius)
        entries[0] = """
            {
              "id": "air_fast",
              "name": "Air Close",
              "element": "AIR",
              "tier": "FAST",
              "delivery": "MELEE_ARC",
              "cooldownSec": 1.15,
              "castLockSec": 0.12,
              "rangeUnits": 96.0,
              "radiusUnits": 74.0,
              "projectileSpeed": 0.0,
              "baseDamage": 15,
              "description": "Minimal spell entry using defaults."
            }
        """.trimIndent()

        val loaded = SpellContentLoader.loadFromJson(wrapDocument(entries))
        assertEquals(15, loaded.size)

        val first = loaded.first()
        assertEquals("air_fast", first.id)
        assertEquals("Air Close", first.name)
        assertEquals(ElementType.AIR, first.element)
        assertEquals(SpellTier.FAST, first.tier)
        assertEquals(SpellDelivery.MELEE_ARC, first.delivery)
        assertEquals(1.15f, first.cooldownSec, 0.0f)
        assertEquals(0.12f, first.castLockSec, 0.0f)
        assertFalse(first.piercing)
        assertEquals(SpellStatusEffect.NONE, first.statusEffect)
        assertEquals(ProjectileVisual.SHARD, first.projectileVisual)
        assertEquals(0f, first.aoeOnHitRadius, 0.0f)
    }

    @Test
    fun loadFromJson_rejectsMalformedAndEmptyJsonWithFileContext() {
        expectValidationFailure("", "custom_spells.json") { ex ->
            assertEquals("custom_spells.json", ex.errors.single().file)
            assertTrue(ex.message!!.contains("custom_spells.json"))
        }

        expectValidationFailure("{ \"schemaVersion\": 1, \"spells\": [ ", "spells.json") { ex ->
            assertEquals("spells.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }

        // Type mismatch: baseDamage given as non-numeric string
        val badTypeJson = wrapDocument(
            validSpellsEntries().apply {
                this[0] = this[0].replace("\"baseDamage\": 20", "\"baseDamage\": \"twenty\"")
            }
        )
        expectValidationFailure(badTypeJson, "spells.json") { ex ->
            assertEquals("spells.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }
    }

    @Test
    fun loadFromJson_rejectsUnsupportedSchemaVersionAndEmptySpellsArray() {
        expectValidationFailure(wrapDocument(validSpellsEntries(), schemaVersion = 99)) { ex ->
            assertTrue(ex.errors.any { it.file == "spells.json" && it.field == "schemaVersion" })
        }

        expectValidationFailure("""{"schemaVersion": 1, "spells": []}""") { ex ->
            assertTrue(ex.errors.any { it.file == "spells.json" && it.field == "spells" })
        }
    }

    @Test
    fun loadFromJson_reportsInvalidEnumValuesWithFileSpellIdAndField() {
        val entries = validSpellsEntries()
        entries[0] = entries[0]
            .replace("\"element\": \"AIR\"", "\"element\": \"LIGHTNING\"")
            .replace("\"delivery\": \"MELEE_ARC\"", "\"delivery\": \"NOVA\"")
            .replace("\"statusEffect\": \"NONE\"", "\"statusEffect\": \"FREEZE\"")
            .replace("\"projectileVisual\": \"SHARD\"", "\"projectileVisual\": \"METEOR\"")

        expectValidationFailure(wrapDocument(entries)) { ex ->
            assertTrue(ex.errors.any { it.file == "spells.json" && it.spellId == "air_fast" && it.field == "element" })
            assertTrue(ex.errors.any { it.file == "spells.json" && it.spellId == "air_fast" && it.field == "delivery" })
            assertTrue(ex.errors.any { it.file == "spells.json" && it.spellId == "air_fast" && it.field == "statusEffect" })
            assertTrue(ex.errors.any { it.file == "spells.json" && it.spellId == "air_fast" && it.field == "projectileVisual" })
        }
    }

    @Test
    fun loadFromJson_reportsMissingRequiredFieldsAndOutOfRangeValues() {
        val entries = validSpellsEntries()
        entries[0] = """
            {
              "id": "air_fast",
              "element": "AIR",
              "tier": "FAST",
              "delivery": "MELEE_ARC",
              "cooldownSec": -1.0,
              "castLockSec": -0.1,
              "rangeUnits": 0.0,
              "radiusUnits": -5.0,
              "projectileSpeed": -10.0,
              "baseDamage": -3,
              "aoeOnHitRadius": -2.0
            }
        """.trimIndent()
        // Also make a PROJECTILE spell with speed 0
        entries[2] = entries[2].replace("\"projectileSpeed\": 350.0", "\"projectileSpeed\": 0.0")

        expectValidationFailure(wrapDocument(entries)) { ex ->
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "name" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "description" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "cooldownSec" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "castLockSec" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "rangeUnits" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "radiusUnits" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "projectileSpeed" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "baseDamage" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "aoeOnHitRadius" })
            assertTrue(ex.errors.any { it.spellId == "air_strong" && it.field == "projectileSpeed" })
        }
    }

    @Test
    fun loadFromJson_reportsDuplicateIdsDuplicateSlotsAndMissingSlots() {
        // 1. Duplicate ID + Duplicate Slot
        val duplicateEntries = validSpellsEntries()
        duplicateEntries[1] = duplicateEntries[0] // air_fast + (AIR, FAST) repeated; (AIR, MEDIUM) missing
        expectValidationFailure(wrapDocument(duplicateEntries)) { ex ->
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "id" })
            assertTrue(ex.errors.any { it.spellId == "air_fast" && it.field == "element/tier" })
            assertTrue(ex.errors.any { it.spellId == "air_medium" && it.field == "element/tier" })
        }

        // 2. Missing 15th slot (remove neutral_strong)
        val incompleteEntries = validSpellsEntries().dropLast(1)
        expectValidationFailure(wrapDocument(incompleteEntries)) { ex ->
            val err = ex.errors.single()
            assertEquals("spells.json", err.file)
            assertEquals("neutral_strong", err.spellId)
            assertEquals("element/tier", err.field)
        }
    }
}
