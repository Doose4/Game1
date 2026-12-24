package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AndroidSpellCatalogLoader
import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.MapSpellRegistry
import com.example.game.SpellCatalog
import com.example.game.SpellCatalogSource
import com.example.game.SpellTier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpellRuntimeIntegrationTest {

    @After
    fun tearDown() {
        SpellCatalog.resetToFallback()
    }

    @Test
    fun androidAssetLoader_loadsAll15SpellsFromAssetsAndMatchesOriginalDefinitions() {
        SpellCatalog.resetToFallback()
        val context = ApplicationProvider.getApplicationContext<Context>()

        val source = AndroidSpellCatalogLoader.initialize(context)

        assertEquals(SpellCatalogSource.ASSET_JSON, source)
        assertEquals(SpellCatalogSource.ASSET_JSON, SpellCatalog.activeSource)
        assertEquals(15, SpellCatalog.allSpells.size)
        assertEquals(SpellCatalog.builtinSpells, SpellCatalog.allSpells)

        for (element in ElementType.entries) {
            val runtimeElementSpells = SpellCatalog.spellsForElement(element)
            assertEquals(3, runtimeElementSpells.size)
            for (tier in SpellTier.entries) {
                val expected = SpellCatalog.builtinSpells.first { it.element == element && it.tier == tier }
                assertEquals(expected, SpellCatalog.get(element, tier))
            }
        }
    }

    @Test
    fun androidAssetLoader_fallsBackToBuiltinCatalogWhenAssetIsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(SpellCatalogSource.ASSET_JSON, AndroidSpellCatalogLoader.initialize(context))

        val fallbackSource = AndroidSpellCatalogLoader.initialize(
            context = context,
            assetPath = "content/nonexistent_spells.json"
        )

        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, fallbackSource)
        assertEquals(SpellCatalogSource.BUILTIN_FALLBACK, SpellCatalog.activeSource)
        assertEquals(15, SpellCatalog.allSpells.size)
        assertEquals(SpellCatalog.builtinSpells, SpellCatalog.allSpells)

        val engine = GameEngine(CampaignSave())
        assertTrue(engine.castSpell(ElementType.AIR, SpellTier.FAST))
        assertEquals(1.15f, engine.snapshot().elementCooldownMax[ElementType.AIR] ?: -1f, 0.0001f)
    }

    @Test
    fun runtimeLoadedCatalog_drivesGameEngineWithExactOriginalBehavior() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(SpellCatalogSource.ASSET_JSON, AndroidSpellCatalogLoader.initialize(context))

        val fireBossId = checkNotNull(SpellCatalog.requiredMiniBossId(ElementType.FIRE))
        val save = CampaignSave(
            defeatedBosses = listOf(fireBossId),
            unlockedSigils = emptyList()
        )
        val runtimeEngine = GameEngine(save)
        val baselineEngine = GameEngine(save, MapSpellRegistry(SpellCatalog.builtinSpells))

        assertTrue(runtimeEngine.castSpell(ElementType.FIRE, SpellTier.STRONG))
        assertTrue(baselineEngine.castSpell(ElementType.FIRE, SpellTier.STRONG))

        val runtimeFrame = runtimeEngine.snapshot()
        val baselineFrame = baselineEngine.snapshot()

        assertEquals(baselineFrame.elementCooldownMax, runtimeFrame.elementCooldownMax)
        assertEquals(baselineFrame.globalCastLockMaxSec, runtimeFrame.globalCastLockMaxSec, 0.0001f)
        assertEquals(baselineFrame.projectiles.size, runtimeFrame.projectiles.size)
        assertEquals(baselineFrame.projectiles.first(), runtimeFrame.projectiles.first())
    }
}
