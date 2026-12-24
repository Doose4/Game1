package com.example

import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.EnemyArchetype
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.EnemySpec
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapEnemyRegistry
import com.example.game.MapZoneRegistry
import com.example.game.RoomRect
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.EnemySpawn
import com.example.game.content.EnemyCatalogLoader
import com.example.game.content.EnemyContentLoader
import com.example.game.content.EnemyValidationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class EnemyContentLoaderTest {

    @After
    fun tearDown() {
        EnemyCatalog.resetToFallback()
    }

    private fun locateEnemiesJson(): File {
        val candidates = listOf(
            File("app/src/main/assets/content/enemies.json"),
            File("src/main/assets/content/enemies.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate app/src/main/assets/content/enemies.json")
    }

    private fun validEnemiesJson(): MutableList<String> =
        EnemyCatalog.builtinEnemies.map { spec ->
            val bossIdJson = spec.bossId?.let { "\"${escapeJson(it)}\"" } ?: "null"
            val rewardSigilJson = spec.rewardSigil?.let { "\"${it.name}\"" } ?: "null"
            val unlockJson = spec.unlocksStrongElement?.let { "\"${it.name}\"" } ?: "null"
            val archetypeJson = spec.archetype?.let { "\"${it.name}\"" } ?: "null"
            """
            {
              "id": "${escapeJson(spec.id)}",
              "archetype": $archetypeJson,
              "displayName": "${escapeJson(spec.displayName)}",
              "element": "${spec.element.name}",
              "baseHp": ${spec.baseHp},
              "moveSpeed": ${spec.moveSpeed},
              "radius": ${spec.radius},
              "attackDamage": ${spec.attackDamage},
              "attackRange": ${spec.attackRange},
              "windUpSec": ${spec.windUpSec},
              "cooldownSec": ${spec.cooldownSec},
              "shardReward": ${spec.shardReward},
              "isMiniBoss": ${spec.isMiniBoss},
              "isBoss": ${spec.isBoss},
              "bossId": $bossIdJson,
              "rewardSigil": $rewardSigilJson,
              "unlocksStrongElement": $unlockJson
            }
            """.trimIndent()
        }.toMutableList()

    private fun wrapDocument(entries: List<String>, schemaVersion: Int = 1): String =
        """
        {
          "schemaVersion": $schemaVersion,
          "enemies": [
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
        fileName: String = "enemies.json",
        block: (EnemyValidationException) -> Unit
    ) {
        try {
            EnemyContentLoader.loadFromJson(json, fileName)
            fail("Expected EnemyValidationException to be thrown")
        } catch (ex: EnemyValidationException) {
            block(ex)
        }
    }

    @Test
    fun assetEnemiesJson_matchesAll19BuiltinArchetypesFieldForField() {
        val loaded = FileInputStream(locateEnemiesJson()).use { stream ->
            EnemyContentLoader.loadFromStream(stream, "content/enemies.json")
        }
        val builtin = EnemyCatalog.builtinEnemies

        assertEquals(19, EnemyArchetype.entries.size)
        assertEquals(19, builtin.size)
        assertEquals(builtin.size, loaded.size)
        assertEquals(builtin, loaded)

        val registry = MapEnemyRegistry(loaded)
        for (archetype in EnemyArchetype.entries) {
            val fromJson = registry.get(archetype)
            assertEquals("${archetype.name}.id", archetype.name, fromJson.id)
            assertEquals("${archetype.name}.archetype", archetype, fromJson.archetype)
            assertEquals("${archetype.name}.displayName", archetype.displayName, fromJson.displayName)
            assertEquals("${archetype.name}.element", archetype.element, fromJson.element)
            assertEquals("${archetype.name}.baseHp", archetype.baseHp, fromJson.baseHp)
            assertEquals("${archetype.name}.moveSpeed", archetype.moveSpeed, fromJson.moveSpeed, 0.0f)
            assertEquals("${archetype.name}.radius", archetype.radius, fromJson.radius, 0.0f)
            assertEquals("${archetype.name}.attackDamage", archetype.attackDamage, fromJson.attackDamage)
            assertEquals("${archetype.name}.attackRange", archetype.attackRange, fromJson.attackRange, 0.0f)
            assertEquals("${archetype.name}.windUpSec", archetype.windUpSec, fromJson.windUpSec, 0.0f)
            assertEquals("${archetype.name}.cooldownSec", archetype.cooldownSec, fromJson.cooldownSec, 0.0f)
            assertEquals("${archetype.name}.shardReward", archetype.shardReward, fromJson.shardReward)
            assertEquals("${archetype.name}.isMiniBoss", archetype.isMiniBoss, fromJson.isMiniBoss)
            assertEquals("${archetype.name}.isBoss", archetype.isBoss, fromJson.isBoss)
            assertEquals("${archetype.name}.bossId", archetype.bossId, fromJson.bossId)
            assertEquals("${archetype.name}.rewardSigil", archetype.rewardSigil, fromJson.rewardSigil)
            assertEquals("${archetype.name}.unlocksStrongElement", archetype.unlocksStrongElement, fromJson.unlocksStrongElement)
        }

        // Verify all zone enemy spawns reference valid loaded enemy IDs
        for (zoneId in ZoneId.entries) {
            for (spawn in WorldZones.get(zoneId).enemySpawns) {
                assertEquals(spawn.enemyId, registry.get(spawn.enemyId).id)
            }
        }
    }

    @Test
    fun loadFromJson_rejectsMalformedEmptyAndTypeMismatchedJson() {
        expectValidationFailure("", "custom_enemies.json") { ex ->
            assertEquals("custom_enemies.json", ex.errors.single().file)
            assertTrue(ex.message!!.contains("custom_enemies.json"))
        }

        expectValidationFailure("{ \"schemaVersion\": 1, \"enemies\": [ ", "enemies.json") { ex ->
            assertEquals("enemies.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }

        val badType = wrapDocument(
            validEnemiesJson().apply {
                this[0] = this[0].replace("\"baseHp\": 50", "\"baseHp\": \"fifty\"")
            }
        )
        expectValidationFailure(badType) { ex ->
            assertEquals("enemies.json", ex.errors.single().file)
            assertEquals("json", ex.errors.single().field)
        }
    }

    @Test
    fun loadFromJson_rejectsUnsupportedSchemaVersionAndMissingOrEmptyEnemies() {
        expectValidationFailure(wrapDocument(validEnemiesJson(), schemaVersion = 2)) { ex ->
            assertTrue(ex.errors.any { it.field == "schemaVersion" })
        }

        expectValidationFailure("""{"schemaVersion": 1}""") { ex ->
            assertTrue(ex.errors.any { it.field == "enemies" })
        }

        expectValidationFailure("""{"schemaVersion": 1, "enemies": []}""") { ex ->
            assertTrue(ex.errors.any { it.field == "enemies" })
        }
    }

    @Test
    fun loadFromJson_rejectsInvalidEnumsAndInvalidBossProgressionReferences() {
        val badEnums = validEnemiesJson()
        badEnums[4] = badEnums[4]
            .replace("\"archetype\": \"BOSS_CASTLE_STEWARD\"", "\"archetype\": \"SKY_DRAGON\"")
            .replace("\"element\": \"AIR\"", "\"element\": \"LIGHTNING\"")
            .replace("\"rewardSigil\": \"AIR\"", "\"rewardSigil\": \"ARCANA\"")

        expectValidationFailure(wrapDocument(badEnums)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "archetype" })
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "element" })
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "rewardSigil" })
        }

        // Standard enemy illegally setting bossId / rewardSigil / unlocksStrongElement
        val invalidNonBoss = validEnemiesJson()
        invalidNonBoss[0] = invalidNonBoss[0]
            .replace("\"bossId\": null", "\"bossId\": \"FAKE_BOSS\"")
            .replace("\"rewardSigil\": null", "\"rewardSigil\": \"AIR\"")
            .replace("\"unlocksStrongElement\": null", "\"unlocksStrongElement\": \"NEUTRAL\"")
        expectValidationFailure(wrapDocument(invalidNonBoss)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "bossId" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "rewardSigil" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "unlocksStrongElement" })
        }

        // Boss missing bossId and setting both isBoss & isMiniBoss
        val invalidBoss = validEnemiesJson()
        invalidBoss[4] = invalidBoss[4]
            .replace("\"isMiniBoss\": false", "\"isMiniBoss\": true")
            .replace("\"bossId\": \"NORTH_GUARDIAN\"", "\"bossId\": \"   \"")
        expectValidationFailure(wrapDocument(invalidBoss)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "isBoss" })
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "bossId" })
        }
    }

    @Test
    fun loadFromJson_rejectsDuplicateIdsArchetypesBossIdsAndMissingOrOutOfRangeFields() {
        val dupEntries = validEnemiesJson()
        dupEntries[1] = dupEntries[0] // duplicate BREEZE_WISP id & archetype
        expectValidationFailure(wrapDocument(dupEntries)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "id" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "archetype" })
        }

        val dupBossId = validEnemiesJson()
        dupBossId[7] = dupBossId[7]
            .replace("\"bossId\": \"MINI_EAST_WATER\"", "\"bossId\": \"MINI_NORTH_AIR\"")
            .replace("\"unlocksStrongElement\": \"WATER\"", "\"unlocksStrongElement\": \"AIR\"")
        expectValidationFailure(wrapDocument(dupBossId)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "MINIBOSS_REEF_STALKER" && it.field == "bossId" })
            assertTrue(ex.errors.any { it.enemyId == "MINIBOSS_REEF_STALKER" && it.field == "unlocksStrongElement" })
        }

        val outOfRange = validEnemiesJson()
        outOfRange[0] = outOfRange[0]
            .replace("\"displayName\": \"Breeze Wisp\"", "\"displayName\": \"   \"")
            .replace("\"baseHp\": 50", "\"baseHp\": 0")
            .replace("\"moveSpeed\": 74.0", "\"moveSpeed\": -10.0")
            .replace("\"radius\": 18.0", "\"radius\": 0.0")
            .replace("\"attackDamage\": 9", "\"attackDamage\": 0")
            .replace("\"attackRange\": 175.0", "\"attackRange\": -5.0")
            .replace("\"windUpSec\": 1.15", "\"windUpSec\": 0.0")
            .replace("\"cooldownSec\": 2.6", "\"cooldownSec\": -1.0")
            .replace("\"shardReward\": 8", "\"shardReward\": -1")
        expectValidationFailure(wrapDocument(outOfRange)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "displayName" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "baseHp" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "moveSpeed" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "radius" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "attackDamage" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "attackRange" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "windUpSec" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "cooldownSec" })
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "shardReward" })
        }

        // Invalid enemy IDs (blank, spaces, or pipe delimiter) are rejected
        val invalidCharId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"BAD|ENEMY\"")
            .replace("\"archetype\": \"BREEZE_WISP\"", "\"archetype\": null")
        expectValidationFailure(wrapDocument(invalidCharId)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BAD|ENEMY" && it.field == "id" && it.message.contains("Invalid enemy id") })
        }

        val spacedId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"ASH WRAITH\"")
            .replace("\"archetype\": \"BREEZE_WISP\"", "\"archetype\": null")
        expectValidationFailure(wrapDocument(spacedId)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "ASH WRAITH" && it.field == "id" && it.message.contains("Invalid enemy id") })
        }

        val blankId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"   \"")
            .replace("\"archetype\": \"BREEZE_WISP\"", "\"archetype\": null")
        expectValidationFailure(wrapDocument(blankId)) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("blank") })
        }
    }

    @Test
    fun loadIntoCatalogOrFallback_installsLoadedEnemiesAndFallsBackOnErrors() {
        EnemyCatalog.resetToFallback()
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)

        var fallbackError: Exception? = null
        val loadedSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateEnemiesJson()) },
            fileName = "content/enemies.json",
            onFallback = { fallbackError = it }
        )
        assertNull(fallbackError)
        assertEquals(EnemyCatalogSource.ASSET_JSON, loadedSource)
        assertEquals(EnemyCatalogSource.ASSET_JSON, EnemyCatalog.activeSource)
        assertEquals(EnemyCatalog.builtinEnemies, EnemyCatalog.allEnemies)

        // IOException falls back safely
        val ioSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Simulated missing asset") },
            fileName = "content/missing.json",
            onFallback = { fallbackError = it }
        )
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, ioSource)
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)
        assertTrue(fallbackError is IOException)
        assertEquals(EnemyCatalog.builtinEnemies, EnemyCatalog.allEnemies)

        // Malformed JSON falls back safely
        EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { FileInputStream(locateEnemiesJson()) },
            fileName = "content/enemies.json"
        )
        assertEquals(EnemyCatalogSource.ASSET_JSON, EnemyCatalog.activeSource)

        var malformedError: Exception? = null
        val malformedSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream("{ bad json".toByteArray(Charsets.UTF_8)) },
            fileName = "content/malformed.json",
            onFallback = { malformedError = it }
        )
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, malformedSource)
        assertTrue(malformedError is EnemyValidationException)
        assertEquals(EnemyCatalog.builtinEnemies, EnemyCatalog.allEnemies)
    }

    @Test
    fun gameEngine_readsEnemyStatsAndRewardsFromInjectedEnemyRegistry() {
        val customEnemies: List<EnemySpec> = EnemyCatalog.builtinEnemies.map { spec ->
            if (spec.archetype == EnemyArchetype.BREEZE_WISP) {
                spec.copy(
                    baseHp = 12,
                    shardReward = 77,
                    radius = 29f,
                    element = ElementType.WATER
                )
            } else {
                spec
            }
        }
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.NORTH_1.name),
            enemyRegistry = MapEnemyRegistry(customEnemies)
        )

        val wisp = engine.snapshot().enemies.first { it.enemyId == "BREEZE_WISP" }
        assertEquals(12, wisp.hp)
        assertEquals(12, wisp.maxHp)
        assertEquals(29f, wisp.radius, 0.0f)
        assertEquals(ElementType.WATER, wisp.element)
        assertFalse(wisp.isBoss)

        // Walk toward the wisp at (430f, 520f) from defaultSpawn (430f, 840f) and strike with Air Close (15 dmg > 12 HP)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(45) {
            val currentWisp = engine.snapshot().enemies.first { it.enemyId == "BREEZE_WISP" }
            if (currentWisp.position.distanceTo(engine.snapshot().playerPos) <= 80f) return@repeat
            engine.tick(0.05f)
        }
        engine.setMoveInput(Vec2.Zero)
        assertTrue(engine.castSpell(ElementType.AIR, SpellTier.FAST))
        val events = engine.tick(0.02f)

        assertTrue(engine.snapshot().enemies.none { it.enemyId == "BREEZE_WISP" })
        val shardEvents = events.filterIsInstance<EngineEvent.ShardsEarned>()
        assertTrue(shardEvents.any { it.amount == 77 })
    }

    @Test
    fun loadFromJson_acceptsAdditionalJsonDefinedEnemiesAndSpawnsThemInCombat() {
        val ashWraithJson = """
            {
              "id": "ASH_WRAITH",
              "displayName": "Ash Wraith",
              "element": "FIRE",
              "baseHp": 24,
              "moveSpeed": 82.0,
              "radius": 21.0,
              "attackDamage": 12,
              "attackRange": 115.0,
              "windUpSec": 0.45,
              "cooldownSec": 1.2,
              "shardReward": 19,
              "isMiniBoss": false,
              "isBoss": false
            }
        """.trimIndent()

        val vaultWardenJson = """
            {
              "id": "VAULT_WARDEN",
              "displayName": "Vespera, Vault Warden",
              "element": "EARTH",
              "baseHp": 32,
              "moveSpeed": 70.0,
              "radius": 27.0,
              "attackDamage": 18,
              "attackRange": 135.0,
              "windUpSec": 0.7,
              "cooldownSec": 1.6,
              "shardReward": 45,
              "isMiniBoss": false,
              "isBoss": true,
              "bossId": "DUNGEON_VAULT_WARDEN"
            }
        """.trimIndent()

        // Both expanded (19 + 2) and compact (only the 2 new JSON enemies) catalogs load cleanly
        val expandedLoaded = EnemyContentLoader.loadFromJson(
            wrapDocument(validEnemiesJson() + ashWraithJson + vaultWardenJson)
        )
        assertEquals(21, expandedLoaded.size)
        val ashSpec = expandedLoaded.first { it.id == "ASH_WRAITH" }
        val wardenSpec = expandedLoaded.first { it.id == "VAULT_WARDEN" }
        assertNull(ashSpec.archetype)
        assertNull(wardenSpec.archetype)
        assertTrue(wardenSpec.isBoss)
        assertEquals("DUNGEON_VAULT_WARDEN", wardenSpec.bossId)

        val compactLoaded = EnemyContentLoader.loadFromJson(
            wrapDocument(listOf(ashWraithJson, vaultWardenJson))
        )
        assertEquals(listOf("ASH_WRAITH", "VAULT_WARDEN"), compactLoaded.map { it.id })

        // Spawn both new enemies inside a custom dungeon zone and verify AI attack + spell kill + boss reward
        val haven = WorldZones.builtinZones.first { it.id == ZoneId.TOWN_HAVEN.name }.copy(exits = emptyList())
        val dungeonZone = ZoneDefinition(
            id = "ASH_VAULT",
            title = "Ash Vault",
            subtitle = "Custom Dungeon",
            virtueTheme = "Trial by Ash",
            difficultyLabel = "Dungeon · 1",
            worldWidth = 800f,
            worldHeight = 800f,
            groundBaseColorArgb = 0xFF151926L,
            groundAccentColorArgb = 0xFF242D42L,
            particleColorArgb = 0xFFE5B85BL,
            defaultSpawn = Vec2(400f, 500f),
            walkableRects = listOf(RoomRect(100f, 100f, 600f, 600f)),
            obstacles = emptyList(),
            exits = emptyList(),
            interactables = emptyList(),
            enemySpawns = listOf(
                EnemySpawn(enemyId = "ASH_WRAITH", position = Vec2(400f, 430f)),
                EnemySpawn(enemyId = "VAULT_WARDEN", position = Vec2(400f, 260f))
            )
        )
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = "ASH_VAULT", powerRank = 6L),
            enemyRegistry = MapEnemyRegistry(expandedLoaded),
            zoneRegistry = MapZoneRegistry(listOf(haven, dungeonZone))
        )

        val spawnedIds = engine.snapshot().enemies.map { it.enemyId }
        assertEquals(listOf("ASH_WRAITH", "VAULT_WARDEN"), spawnedIds)
        val ash = engine.snapshot().enemies.first { it.enemyId == "ASH_WRAITH" }
        assertNull(ash.archetype)
        assertEquals(ElementType.FIRE, ash.element)

        // Let Ash Wraith wind up and strike the player (distance = 70 <= attackRange 115)
        var playerTookDamage = false
        repeat(50) {
            engine.tick(0.05f)
            if (engine.snapshot().playerHp < engine.snapshot().playerMaxHp) {
                playerTookDamage = true
                return@repeat
            }
        }
        assertTrue("Expected JSON-defined enemy to attack player", playerTookDamage)

        // Defeat Ash Wraith with Water Fast (1.5x advantage vs FIRE)
        assertTrue(engine.castSpell(ElementType.WATER, SpellTier.FAST))
        val ashDeathEvents = engine.tick(0.05f)
        assertTrue(engine.snapshot().enemies.none { it.enemyId == "ASH_WRAITH" })
        assertTrue(ashDeathEvents.filterIsInstance<EngineEvent.ShardsEarned>().any { it.amount == 19 })

        // Close in on Vault Warden and defeat it, verifying boss defeat event
        repeat(35) {
            val warden = engine.snapshot().enemies.firstOrNull { it.enemyId == "VAULT_WARDEN" } ?: return@repeat
            if (warden.position.distanceTo(engine.snapshot().playerPos) <= 85f) return@repeat
            engine.setMoveInput((warden.position - engine.snapshot().playerPos).normalized())
            engine.tick(0.05f)
        }
        engine.setMoveInput(Vec2.Zero)
        val wardenDeathEvents = mutableListOf<EngineEvent>()
        repeat(15) {
            if (engine.snapshot().enemies.none { it.enemyId == "VAULT_WARDEN" }) return@repeat
            engine.castSpell(ElementType.AIR, SpellTier.FAST)
            wardenDeathEvents += engine.tick(0.15f)
        }
        assertTrue(engine.snapshot().enemies.none { it.enemyId == "VAULT_WARDEN" })
        val bossEvent = wardenDeathEvents.filterIsInstance<EngineEvent.BossDefeated>().single()
        assertEquals("DUNGEON_VAULT_WARDEN", bossEvent.bossId)

        // Reloading with DUNGEON_VAULT_WARDEN in defeatedBosses skips spawning Vault Warden
        val reloaded = GameEngine(
            initialSave = CampaignSave(
                currentZoneId = "ASH_VAULT",
                defeatedBosses = listOf("DUNGEON_VAULT_WARDEN")
            ),
            enemyRegistry = MapEnemyRegistry(expandedLoaded),
            zoneRegistry = MapZoneRegistry(listOf(haven, dungeonZone))
        )
        assertEquals(listOf("ASH_WRAITH"), reloaded.snapshot().enemies.map { it.enemyId })
    }
}
