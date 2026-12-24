package com.example

import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.MapSpellRegistry
import com.example.game.SpellCatalog
import com.example.game.SpellCatalogSource
import com.example.game.SpellTier
import com.example.game.content.ContentValidationException
import com.example.game.content.SpellCatalogLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class SpellRuntimeFallbackTest {

    @After
    fun tearDown() {
        SpellCatalog.resetToFallback()
    }

    private fun locateSpellsJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/spells.json"),
            File("src/main/assets/content/spells.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/spells.json")
    }

    @Test
    fun loadIntoCatalogOrFallback_installsSpellsAndMatchesBuiltinDefinitions() {
        SpellCatalog.resetToFallback()
        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, SpellCatalog.activeSource)

        var fallbackError: Exception? = null
        val source = SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateSpellsJson()) },
            fileName = "content/spells.json",
            onFallback = { fallbackError = it }
        )

        assertEquals(null, fallbackError)
        assertEquals(SpellCatalogSource.ASSET_JSON, source)
        assertEquals(SpellCatalogSource.ASSET_JSON, SpellCatalog.activeSource)
        assertEquals(15, SpellCatalog.allSpells.size)
        assertEquals(SpellCatalog.builtinSpells, SpellCatalog.allSpells)

        for (element in ElementType.entries) {
            assertEquals(3, SpellCatalog.spellsForElement(element).size)
            for (tier in SpellTier.entries) {
                val expected = SpellCatalog.builtinSpells.first { it.element == element && it.tier == tier }
                assertEquals(expected, SpellCatalog.get(element, tier))
            }
        }
    }

    @Test
    fun loadIntoCatalogOrFallback_fallsBackWhenStreamThrowsIOException() {
        SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateSpellsJson()) },
            fileName = "content/spells.json"
        )
        assertEquals(SpellCatalogSource.ASSET_JSON, SpellCatalog.activeSource)

        var captured: Exception? = null
        val source = SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Simulated missing asset") },
            fileName = "content/missing.json",
            onFallback = { captured = it }
        )

        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, source)
        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, SpellCatalog.activeSource)
        assertTrue(captured is IOException)
        assertEquals(15, SpellCatalog.allSpells.size)
        assertEquals(SpellCatalog.builtinSpells, SpellCatalog.allSpells)
    }

    @Test
    fun loadIntoCatalogOrFallback_fallsBackOnMalformedAndInvalidJson() {
        SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateSpellsJson()) },
            fileName = "content/spells.json"
        )
        assertEquals(SpellCatalogSource.ASSET_JSON, SpellCatalog.activeSource)

        var malformedError: Exception? = null
        val malformedSource = SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream("{ invalid json".toByteArray(Charsets.UTF_8)) },
            fileName = "content/malformed.json",
            onFallback = { malformedError = it }
        )

        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, malformedSource)
        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, SpellCatalog.activeSource)
        assertTrue(malformedError is ContentValidationException)
        assertEquals(SpellCatalog.builtinSpells, SpellCatalog.allSpells)

        // Incomplete / invalid spells payload also triggers safe fallback
        var validationError: Exception? = null
        val incompleteJson = """{"schemaVersion": 1, "spells": []}"""
        val invalidSource = SpellCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(incompleteJson.toByteArray(Charsets.UTF_8)) },
            fileName = "content/empty.json",
            onFallback = { validationError = it }
        )

        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, invalidSource)
        assertTrue(validationError is ContentValidationException)
        assertNotNull(SpellCatalog.get(ElementType.NEUTRAL, SpellTier.STRONG))
    }

    @Test
    fun gameEngine_resolvesCastParametersFromInjectedSpellRegistry() {
        val modifiedSpells = SpellCatalog.builtinSpells.map { spec ->
            if (spec.element == ElementType.AIR && spec.tier == SpellTier.FAST) {
                spec.copy(cooldownSec = 3.25f, castLockSec = 0.44f)
            } else {
                spec
            }
        }
        val customRegistry = MapSpellRegistry(modifiedSpells)
        val engine = GameEngine(CampaignSave(), customRegistry)

        assertTrue(engine.castSpell(ElementType.AIR, SpellTier.FAST))
        val frame = engine.snapshot()
        assertEquals(3.25f, frame.elementCooldownMax[ElementType.AIR] ?: -1f, 0.0001f)
        assertEquals(0.44f, frame.globalCastLockMaxSec, 0.0001f)
    }
}
