package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AndroidEnemyCatalogLoader
import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.EnemyArchetype
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapEnemyRegistry
import com.example.game.MapSpellRegistry
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnemyRuntimeIntegrationTest {

    @After
    fun tearDown() {
        EnemyCatalog.resetToFallback()
    }

    @Test
    fun androidAssetLoader_loadsAll19EnemiesAndMatchesBuiltinDefinitions() {
        EnemyCatalog.resetToFallback()
        val context = ApplicationProvider.getApplicationContext<Context>()

        val source = AndroidEnemyCatalogLoader.initialize(context)

        assertEquals(EnemyCatalogSource.ASSET_JSON, source)
        assertEquals(EnemyCatalogSource.ASSET_JSON, EnemyCatalog.activeSource)
        assertEquals(19, EnemyCatalog.allEnemies.size)
        assertEquals(EnemyCatalog.builtinEnemies, EnemyCatalog.allEnemies)

        for (archetype in EnemyArchetype.entries) {
            val expected = EnemyCatalog.builtinEnemies.first { it.archetype == archetype }
            assertEquals(expected, EnemyCatalog.get(archetype))
        }
    }

    @Test
    fun androidAssetLoader_fallsBackSafelyWhenAssetIsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(EnemyCatalogSource.ASSET_JSON, AndroidEnemyCatalogLoader.initialize(context))

        val fallbackSource = AndroidEnemyCatalogLoader.initialize(
            context = context,
            assetPath = "content/missing_enemies.json"
        )

        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, fallbackSource)
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)
        assertEquals(19, EnemyCatalog.allEnemies.size)
        assertEquals(EnemyCatalog.builtinEnemies, EnemyCatalog.allEnemies)
    }

    @Test
    fun runtimeLoadedEnemyCatalog_drivesGameEngineCombatSpawnsAndBossProgressionIdentically() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(EnemyCatalogSource.ASSET_JSON, AndroidEnemyCatalogLoader.initialize(context))

        // Compare zone spawns, combat AI ticks, and mini-boss defeat progression against baseline registry
        val startSave = CampaignSave(
            currentZoneId = ZoneId.NORTH_2.name,
            discoveredZones = listOf(ZoneId.TOWN_HAVEN.name, ZoneId.NORTH_1.name, ZoneId.NORTH_2.name),
            powerRank = 10L
        )
        val runtimeEngine = GameEngine(startSave)
        val baselineEngine = GameEngine(
            initialSave = startSave,
            spellRegistry = MapSpellRegistry(SpellCatalog.builtinSpells),
            enemyRegistry = MapEnemyRegistry(EnemyCatalog.builtinEnemies)
        )

        assertEquals(baselineEngine.snapshot().enemies, runtimeEngine.snapshot().enemies)

        // Advance both engines in NORTH_2 to close distance and engage Vesper, Gale Herald (MINIBOSS_GALE_HERALD)
        fun simulateToBossVictory(engine: GameEngine): List<EngineEvent> {
            val collected = mutableListOf<EngineEvent>()
            val boss = engine.snapshot().enemies.first { it.enemyId == EnemyArchetype.MINIBOSS_GALE_HERALD.name }
            engine.setMoveInput((boss.position - engine.snapshot().playerPos).normalized())
            repeat(60) {
                val snap = engine.snapshot()
                val liveBoss = snap.enemies.firstOrNull { it.enemyId == EnemyArchetype.MINIBOSS_GALE_HERALD.name }
                if (liveBoss == null) return collected
                val dist = liveBoss.position.distanceTo(snap.playerPos)
                if (dist > 80f) {
                    engine.setMoveInput((liveBoss.position - snap.playerPos).normalized())
                } else {
                    engine.setMoveInput(Vec2.Zero)
                    if (engine.castSpell(ElementType.FIRE, SpellTier.MEDIUM)) {
                        // FIRE MEDIUM deals burn + AoE; follow up with FAST when off cooldown
                    } else {
                        engine.castSpell(ElementType.FIRE, SpellTier.FAST)
                    }
                }
                collected += engine.tick(0.15f)
            }
            return collected
        }

        val runtimeEvents = simulateToBossVictory(runtimeEngine)
        val baselineEvents = simulateToBossVictory(baselineEngine)

        val runtimeBossEvent = runtimeEvents.filterIsInstance<EngineEvent.BossDefeated>().single()
        val baselineBossEvent = baselineEvents.filterIsInstance<EngineEvent.BossDefeated>().single()
        assertEquals(baselineBossEvent, runtimeBossEvent)
        assertEquals("MINI_NORTH_AIR", runtimeBossEvent.bossId)
        assertEquals(ElementType.AIR, runtimeBossEvent.unlockedStrongElement)
        assertTrue(runtimeBossEvent.isMiniBoss)
        assertTrue(runtimeEngine.isStrongUnlocked(ElementType.AIR))
        assertEquals(baselineEngine.snapshot().enemies, runtimeEngine.snapshot().enemies)
        assertEquals(baselineEngine.snapshot().activeBanner, runtimeEngine.snapshot().activeBanner)

        // Existing defeatedBosses save compatibility: defeated mini-boss is skipped in NORTH_2,
        // while FINAL_SANCTUM keeps Hollow Sovereign rematchable and cycles sovereignPhaseIndex
        val defeatedNorthSave = CampaignSave(
            currentZoneId = ZoneId.NORTH_2.name,
            defeatedBosses = listOf("MINI_NORTH_AIR", "NORTH_GUARDIAN", "FINAL_SOVEREIGN")
        )
        val northAfterDefeat = GameEngine(defeatedNorthSave)
        assertTrue(northAfterDefeat.snapshot().enemies.none { it.enemyId == EnemyArchetype.MINIBOSS_GALE_HERALD.name })
        assertTrue(northAfterDefeat.isStrongUnlocked(ElementType.AIR))

        val sanctumEngine = GameEngine(
            defeatedNorthSave.copy(
                currentZoneId = ZoneId.FINAL_SANCTUM.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH"),
                powerRank = 10L
            )
        )
        val sovereign = sanctumEngine.snapshot().enemies.first { it.enemyId == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name }
        assertEquals(0, sovereign.sovereignPhaseIndex)
        var cycled = false
        repeat(60) {
            val snap = sanctumEngine.snapshot()
            val currentSovereign = snap.enemies.first { it.enemyId == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name }
            if (currentSovereign.sovereignPhaseIndex > 0) {
                cycled = true
                return@repeat
            }
            val dist = currentSovereign.position.distanceTo(snap.playerPos)
            if (dist > 140f) {
                sanctumEngine.setMoveInput((currentSovereign.position - snap.playerPos).normalized())
            } else {
                sanctumEngine.setMoveInput(Vec2.Zero)
            }
            sanctumEngine.tick(0.15f)
        }
        assertTrue("Expected Hollow Sovereign to cycle phases", cycled)
    }
}
