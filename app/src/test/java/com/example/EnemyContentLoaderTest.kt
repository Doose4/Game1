package com.example

import com.example.game.ElementType
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.EnemySpec
import com.example.game.MapEnemyRegistry
import com.example.game.content.EnemyCatalogLoader
import com.example.game.content.EnemyContentLoader
import com.example.game.content.EnemyValidationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class EnemyContentLoaderTest {

    @After
    fun tearDown() {
        EnemyCatalog.resetToFallback()
    }

    private val fixtureEnemies: List<EnemySpec> = listOf(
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
            id = "MINIBOSS_GALE_WARDEN",
            displayName = "Gale Warden",
            element = ElementType.AIR,
            baseHp = 120,
            moveSpeed = 80f,
            radius = 24f,
            attackDamage = 14,
            attackRange = 160f,
            windUpSec = 0.9f,
            cooldownSec = 2.0f,
            shardReward = 35,
            isMiniBoss = true,
            bossId = "MINI_NORTH_AIR",
            unlocksStrongElement = ElementType.AIR
        ),
        EnemySpec(
            id = "BOSS_CASTLE_STEWARD",
            displayName = "Castle Steward",
            element = ElementType.AIR,
            baseHp = 220,
            moveSpeed = 70f,
            radius = 28f,
            attackDamage = 18,
            attackRange = 190f,
            windUpSec = 0.85f,
            cooldownSec = 1.8f,
            shardReward = 80,
            isBoss = true,
            bossId = "NORTH_GUARDIAN",
            rewardSigil = ElementType.AIR
        )
    )

    private fun validEnemiesJson(): MutableList<String> =
        fixtureEnemies.map { spec ->
            val bossIdJson = spec.bossId?.let { "\"${escapeJson(it)}\"" } ?: "null"
            val rewardSigilJson = spec.rewardSigil?.let { "\"${it.name}\"" } ?: "null"
            val unlockJson = spec.unlocksStrongElement?.let { "\"${it.name}\"" } ?: "null"
            """
            {
              "id": "${escapeJson(spec.id)}",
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
    fun loadFromJson_parsesValidEnemiesRoundTripAndBuildsRegistry() {
        val loaded = EnemyContentLoader.loadFromJson(wrapDocument(validEnemiesJson()), "content/enemies.json")
        assertEquals(fixtureEnemies, loaded)

        val registry = MapEnemyRegistry(loaded)
        assertEquals("MINI_NORTH_AIR", registry.requiredMiniBossId(ElementType.AIR))
        assertNull(registry.requiredMiniBossId(ElementType.NEUTRAL))
        assertEquals("BOSS_CASTLE_STEWARD", registry.findByBossId("NORTH_GUARDIAN")?.id)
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
        badEnums[2] = badEnums[2]
            .replace("\"element\": \"AIR\"", "\"element\": \"LIGHTNING\"")
            .replace("\"rewardSigil\": \"AIR\"", "\"rewardSigil\": \"ARCANA\"")

        expectValidationFailure(wrapDocument(badEnums)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "element" })
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "rewardSigil" })
        }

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

        val invalidBoss = validEnemiesJson()
        invalidBoss[2] = invalidBoss[2]
            .replace("\"isMiniBoss\": false", "\"isMiniBoss\": true")
            .replace("\"bossId\": \"NORTH_GUARDIAN\"", "\"bossId\": \"   \"")
        expectValidationFailure(wrapDocument(invalidBoss)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "isBoss" })
            assertTrue(ex.errors.any { it.enemyId == "BOSS_CASTLE_STEWARD" && it.field == "bossId" })
        }
    }

    @Test
    fun loadFromJson_rejectsDuplicateIdsBossIdsAndMissingOrOutOfRangeFields() {
        val dupEntries = validEnemiesJson()
        dupEntries[1] = dupEntries[0]
        expectValidationFailure(wrapDocument(dupEntries)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BREEZE_WISP" && it.field == "id" })
        }

        val dupBossId = validEnemiesJson() + validEnemiesJson()[1]
            .replace("\"id\": \"MINIBOSS_GALE_WARDEN\"", "\"id\": \"MINIBOSS_REEF_STALKER\"")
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

        val invalidCharId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"BAD|ENEMY\"")
        expectValidationFailure(wrapDocument(invalidCharId)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "BAD|ENEMY" && it.field == "id" && it.message.contains("Invalid enemy id") })
        }

        val spacedId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"ASH WRAITH\"")
        expectValidationFailure(wrapDocument(spacedId)) { ex ->
            assertTrue(ex.errors.any { it.enemyId == "ASH WRAITH" && it.field == "id" && it.message.contains("Invalid enemy id") })
        }

        val blankId = validEnemiesJson() + validEnemiesJson()[0]
            .replace("\"id\": \"BREEZE_WISP\"", "\"id\": \"   \"")
        expectValidationFailure(wrapDocument(blankId)) { ex ->
            assertTrue(ex.errors.any { it.field == "id" && it.message.contains("blank") })
        }
    }

    @Test
    fun loadIntoCatalogOrFallback_installsLoadedEnemiesAndFallsBackOnErrors() {
        EnemyCatalog.resetToFallback()
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)
        assertTrue(EnemyCatalog.allEnemies.isEmpty())

        val validJson = wrapDocument(validEnemiesJson())
        var fallbackError: Exception? = null
        val loadedSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(validJson.toByteArray(Charsets.UTF_8)) },
            fileName = "content/enemies.json",
            onFallback = { fallbackError = it }
        )
        assertNull(fallbackError)
        assertEquals(EnemyCatalogSource.ASSET_JSON, loadedSource)
        assertEquals(EnemyCatalogSource.ASSET_JSON, EnemyCatalog.activeSource)
        assertEquals(fixtureEnemies, EnemyCatalog.allEnemies)

        val ioSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { throw IOException("Simulated missing asset") },
            fileName = "content/missing.json",
            onFallback = { fallbackError = it }
        )
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, ioSource)
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)
        assertTrue(fallbackError is IOException)
        assertTrue(EnemyCatalog.allEnemies.isEmpty())

        EnemyCatalogLoader.loadIntoCatalogOrFallback(
            openStream = { ByteArrayInputStream(validJson.toByteArray(Charsets.UTF_8)) },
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
        assertTrue(EnemyCatalog.allEnemies.isEmpty())
    }

    @Test
    fun elementType_preservesCoreEffectivenessCycle() {
        assertEquals(1.50f, ElementType.WATER.effectivenessAgainst(ElementType.FIRE), 0.0001f)
        assertEquals(1.50f, ElementType.FIRE.effectivenessAgainst(ElementType.AIR), 0.0001f)
        assertEquals(1.50f, ElementType.AIR.effectivenessAgainst(ElementType.EARTH), 0.0001f)
        assertEquals(1.50f, ElementType.EARTH.effectivenessAgainst(ElementType.WATER), 0.0001f)
        assertEquals(0.68f, ElementType.FIRE.effectivenessAgainst(ElementType.WATER), 0.0001f)
        assertEquals(0.68f, ElementType.AIR.effectivenessAgainst(ElementType.FIRE), 0.0001f)
        assertEquals(0.68f, ElementType.EARTH.effectivenessAgainst(ElementType.AIR), 0.0001f)
        assertEquals(0.68f, ElementType.WATER.effectivenessAgainst(ElementType.EARTH), 0.0001f)
        assertEquals(1.0f, ElementType.NEUTRAL.effectivenessAgainst(ElementType.FIRE), 0.0001f)
        assertEquals(1.0f, ElementType.FIRE.effectivenessAgainst(ElementType.NEUTRAL), 0.0001f)
    }
}
