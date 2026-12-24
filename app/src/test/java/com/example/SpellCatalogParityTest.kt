package com.example

import com.example.game.ElementType
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.game.content.SpellContentLoader
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.io.FileInputStream

class SpellCatalogParityTest {

    private fun locateSpellsJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/spells.json"),
            File("src/main/assets/content/spells.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/spells.json from CWD=${File(".").absolutePath}")
    }

    @Test
    fun spellsJson_matchesHardcodedSpellCatalogFieldForField() {
        val loaded = FileInputStream(locateSpellsJson()).use { stream ->
            SpellContentLoader.loadFromStream(stream, "spells.json")
        }

        val expected = SpellCatalog.allSpells
        assertEquals(expected.size, loaded.size)
        assertEquals(15, loaded.size)

        expected.zip(loaded).forEach { (builtin, fromJson) ->
            assertEquals("Order/ID mismatch", builtin.id, fromJson.id)
            assertEquals("${builtin.id}.name", builtin.name, fromJson.name)
            assertEquals("${builtin.id}.element", builtin.element, fromJson.element)
            assertEquals("${builtin.id}.tier", builtin.tier, fromJson.tier)
            assertEquals("${builtin.id}.delivery", builtin.delivery, fromJson.delivery)
            assertEquals("${builtin.id}.cooldownSec", builtin.cooldownSec, fromJson.cooldownSec, 0.0f)
            assertEquals("${builtin.id}.castLockSec", builtin.castLockSec, fromJson.castLockSec, 0.0f)
            assertEquals("${builtin.id}.rangeUnits", builtin.rangeUnits, fromJson.rangeUnits, 0.0f)
            assertEquals("${builtin.id}.radiusUnits", builtin.radiusUnits, fromJson.radiusUnits, 0.0f)
            assertEquals("${builtin.id}.projectileSpeed", builtin.projectileSpeed, fromJson.projectileSpeed, 0.0f)
            assertEquals("${builtin.id}.baseDamage", builtin.baseDamage, fromJson.baseDamage)
            assertEquals("${builtin.id}.piercing", builtin.piercing, fromJson.piercing)
            assertEquals("${builtin.id}.statusEffect", builtin.statusEffect, fromJson.statusEffect)
            assertEquals("${builtin.id}.projectileVisual", builtin.projectileVisual, fromJson.projectileVisual)
            assertEquals("${builtin.id}.aoeOnHitRadius", builtin.aoeOnHitRadius, fromJson.aoeOnHitRadius, 0.0f)
            assertEquals("${builtin.id}.description", builtin.description, fromJson.description)
            assertEquals(builtin, fromJson)
        }

        val bySlot = loaded.associateBy { it.element to it.tier }
        for (element in ElementType.entries) {
            for (tier in SpellTier.entries) {
                assertEquals(SpellCatalog.get(element, tier), bySlot.getValue(element to tier))
            }
        }
    }
}
