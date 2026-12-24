package com.example.game.content

import com.example.game.ElementType
import com.example.game.EnemyArchetype
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.EnemySpec
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.io.InputStream

/**
 * Moshi DTO for the root `enemies.json` document.
 */
data class EnemiesFileDto(
    val schemaVersion: Int? = null,
    val enemies: List<EnemyJsonDto?>? = null
)

/**
 * Moshi DTO for a single enemy, mini-boss, or boss definition in `enemies.json`.
 */
data class EnemyJsonDto(
    val id: String? = null,
    val archetype: String? = null,
    val displayName: String? = null,
    val element: String? = null,
    val baseHp: Int? = null,
    val moveSpeed: Float? = null,
    val radius: Float? = null,
    val attackDamage: Int? = null,
    val attackRange: Float? = null,
    val windUpSec: Float? = null,
    val cooldownSec: Float? = null,
    val shardReward: Int? = null,
    val isMiniBoss: Boolean? = null,
    val isBoss: Boolean? = null,
    val bossId: String? = null,
    val rewardSigil: String? = null,
    val unlocksStrongElement: String? = null
)

data class EnemyValidationError(
    val file: String,
    val enemyId: String,
    val field: String,
    val message: String
) {
    override fun toString(): String = "[$file -> $enemyId.$field] $message"
}

class EnemyValidationException(
    val errors: List<EnemyValidationError>
) : IllegalArgumentException(
    "Enemy content validation failed with ${errors.size} error(s):\n" +
        errors.joinToString(separator = "\n") { " - $it" }
)

/**
 * Pure-Kotlin Moshi loader and validator for `enemies.json`.
 */
object EnemyContentLoader {

    const val SUPPORTED_SCHEMA_VERSION: Int = 1
    const val DEFAULT_ENEMIES_FILE: String = "enemies.json"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val fileAdapter = moshi.adapter(EnemiesFileDto::class.java)

    fun loadFromStream(
        inputStream: InputStream,
        fileName: String = DEFAULT_ENEMIES_FILE
    ): List<EnemySpec> {
        val json = try {
            inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: IOException) {
            throw EnemyValidationException(
                listOf(
                    EnemyValidationError(
                        file = fileName,
                        enemyId = "<file>",
                        field = "io",
                        message = "Failed to read JSON stream: ${e.message ?: "unknown I/O error"}"
                    )
                )
            )
        }
        return loadFromJson(json, fileName)
    }

    fun loadFromJson(
        json: String,
        fileName: String = DEFAULT_ENEMIES_FILE
    ): List<EnemySpec> {
        if (json.isBlank()) {
            throw EnemyValidationException(
                listOf(
                    EnemyValidationError(
                        file = fileName,
                        enemyId = "<file>",
                        field = "root",
                        message = "JSON content is empty."
                    )
                )
            )
        }

        val parsed = try {
            fileAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            throw EnemyValidationException(
                listOf(
                    EnemyValidationError(
                        file = fileName,
                        enemyId = "<file>",
                        field = "json",
                        message = "Invalid enemy JSON structure or field type: ${e.message ?: "malformed data"}"
                    )
                )
            )
        } catch (e: IOException) {
            throw EnemyValidationException(
                listOf(
                    EnemyValidationError(
                        file = fileName,
                        enemyId = "<file>",
                        field = "json",
                        message = "Malformed JSON syntax: ${e.message ?: "syntax error"}"
                    )
                )
            )
        }

        if (parsed == null) {
            throw EnemyValidationException(
                listOf(
                    EnemyValidationError(
                        file = fileName,
                        enemyId = "<file>",
                        field = "root",
                        message = "Top-level JSON object was null."
                    )
                )
            )
        }

        return EnemyContentValidator.validateAndConvert(parsed, fileName)
    }
}

object EnemyContentValidator {

    fun validateAndConvert(
        fileDto: EnemiesFileDto,
        fileName: String = EnemyContentLoader.DEFAULT_ENEMIES_FILE
    ): List<EnemySpec> {
        val errors = mutableListOf<EnemyValidationError>()

        when (val version = fileDto.schemaVersion) {
            null -> errors += EnemyValidationError(
                file = fileName,
                enemyId = "<file>",
                field = "schemaVersion",
                message = "Missing required field 'schemaVersion'."
            )
            !in EnemyContentLoader.SUPPORTED_SCHEMA_VERSION..EnemyContentLoader.SUPPORTED_SCHEMA_VERSION -> {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = "<file>",
                    field = "schemaVersion",
                    message = "Unsupported schemaVersion '$version' (expected ${EnemyContentLoader.SUPPORTED_SCHEMA_VERSION})."
                )
            }
        }

        val rawEnemies = fileDto.enemies
        if (rawEnemies == null) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = "<file>",
                field = "enemies",
                message = "Missing required 'enemies' array."
            )
            throw EnemyValidationException(errors)
        }
        if (rawEnemies.isEmpty()) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = "<file>",
                field = "enemies",
                message = "'enemies' array must not be empty."
            )
            throw EnemyValidationException(errors)
        }

        val seenIds = mutableSetOf<String>()
        val seenArchetypes = mutableSetOf<EnemyArchetype>()
        val seenBossIds = mutableSetOf<String>()
        val seenUnlockedElements = mutableSetOf<ElementType>()
        val result = ArrayList<EnemySpec>(rawEnemies.size)

        rawEnemies.forEachIndexed { index, dto ->
            val fallbackLabel = "#$index"
            if (dto == null) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = fallbackLabel,
                    field = "<entry>",
                    message = "Enemy entry at index $index must not be null."
                )
                return@forEachIndexed
            }

            val enemyLabel = dto.id?.trim()?.takeIf { it.isNotEmpty() }
                ?: dto.archetype?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackLabel

            val rawId = dto.id?.trim()
            val idValid: Boolean
            if (rawId.isNullOrEmpty()) {
                errors += EnemyValidationError(fileName, enemyLabel, "id", "Missing or blank required field 'id'.")
                idValid = false
            } else if (!EnemyCatalog.isValidEnemyIdFormat(rawId)) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = rawId,
                    field = "id",
                    message = "Invalid enemy id '$rawId' (must match ${EnemyCatalog.ENEMY_ID_PATTERN.pattern})."
                )
                idValid = false
            } else if (!seenIds.add(rawId)) {
                errors += EnemyValidationError(fileName, rawId, "id", "Duplicate enemy id '$rawId'.")
                idValid = false
            } else {
                idValid = true
            }
            val id = if (idValid) rawId else null

            val archetype = parseOptionalEnum<EnemyArchetype>(
                raw = dto.archetype,
                fileName = fileName,
                enemyId = enemyLabel,
                field = "archetype",
                errors = errors
            )
            val archetypeValid = if (dto.archetype != null && archetype == null) {
                false
            } else if (archetype != null && !seenArchetypes.add(archetype)) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = enemyLabel,
                    field = "archetype",
                    message = "Duplicate enemy archetype '${archetype.name}'."
                )
                false
            } else {
                true
            }

            val displayName = dto.displayName
            if (displayName == null || displayName.isBlank()) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = enemyLabel,
                    field = "displayName",
                    message = "Missing or blank required field 'displayName'."
                )
            }

            val element = parseEnum<ElementType>(
                raw = dto.element,
                fileName = fileName,
                enemyId = enemyLabel,
                field = "element",
                errors = errors
            )

            val baseHp = requirePositiveInt(dto.baseHp, fileName, enemyLabel, "baseHp", errors)
            val moveSpeed = requirePositiveFloat(dto.moveSpeed, fileName, enemyLabel, "moveSpeed", errors)
            val radius = requirePositiveFloat(dto.radius, fileName, enemyLabel, "radius", errors)
            val attackDamage = requirePositiveInt(dto.attackDamage, fileName, enemyLabel, "attackDamage", errors)
            val attackRange = requirePositiveFloat(dto.attackRange, fileName, enemyLabel, "attackRange", errors)
            val windUpSec = requirePositiveFloat(dto.windUpSec, fileName, enemyLabel, "windUpSec", errors)
            val cooldownSec = requirePositiveFloat(dto.cooldownSec, fileName, enemyLabel, "cooldownSec", errors)
            val shardReward = requireNonNegativeInt(dto.shardReward, fileName, enemyLabel, "shardReward", errors)

            val isMiniBoss = dto.isMiniBoss ?: false
            val isBoss = dto.isBoss ?: false
            if (isMiniBoss && isBoss) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = enemyLabel,
                    field = "isBoss",
                    message = "Enemy cannot set both 'isMiniBoss' and 'isBoss' to true."
                )
            }

            val rawBossId = dto.bossId
            val bossIdValid: Boolean
            val normalizedBossId: String?
            if (isMiniBoss || isBoss) {
                if (rawBossId == null || rawBossId.isBlank()) {
                    errors += EnemyValidationError(
                        file = fileName,
                        enemyId = enemyLabel,
                        field = "bossId",
                        message = "Boss or mini-boss enemy must define a non-blank 'bossId'."
                    )
                    bossIdValid = false
                    normalizedBossId = null
                } else {
                    val trimmed = rawBossId.trim()
                    if (trimmed.contains("|")) {
                        errors += EnemyValidationError(
                            file = fileName,
                            enemyId = enemyLabel,
                            field = "bossId",
                            message = "Field 'bossId' must not contain '|'."
                        )
                        bossIdValid = false
                    } else if (!seenBossIds.add(trimmed)) {
                        errors += EnemyValidationError(
                            file = fileName,
                            enemyId = enemyLabel,
                            field = "bossId",
                            message = "Duplicate bossId '$trimmed'."
                        )
                        bossIdValid = false
                    } else {
                        bossIdValid = true
                    }
                    normalizedBossId = trimmed
                }
            } else {
                if (rawBossId != null) {
                    errors += EnemyValidationError(
                        file = fileName,
                        enemyId = enemyLabel,
                        field = "bossId",
                        message = "Standard enemy must have null 'bossId' when isBoss and isMiniBoss are false."
                    )
                    bossIdValid = false
                } else {
                    bossIdValid = true
                }
                normalizedBossId = null
            }

            val rewardSigil = parseOptionalEnum<ElementType>(
                raw = dto.rewardSigil,
                fileName = fileName,
                enemyId = enemyLabel,
                field = "rewardSigil",
                errors = errors
            )
            if (dto.rewardSigil != null && !isBoss) {
                errors += EnemyValidationError(
                    file = fileName,
                    enemyId = enemyLabel,
                    field = "rewardSigil",
                    message = "'rewardSigil' may only be set when 'isBoss' is true."
                )
            }

            val unlocksStrongElement = parseOptionalEnum<ElementType>(
                raw = dto.unlocksStrongElement,
                fileName = fileName,
                enemyId = enemyLabel,
                field = "unlocksStrongElement",
                errors = errors
            )
            var unlockValid = true
            if (dto.unlocksStrongElement != null) {
                if (!isMiniBoss) {
                    errors += EnemyValidationError(
                        file = fileName,
                        enemyId = enemyLabel,
                        field = "unlocksStrongElement",
                        message = "'unlocksStrongElement' may only be set when 'isMiniBoss' is true."
                    )
                    unlockValid = false
                }
                if (unlocksStrongElement == ElementType.NEUTRAL) {
                    errors += EnemyValidationError(
                        file = fileName,
                        enemyId = enemyLabel,
                        field = "unlocksStrongElement",
                        message = "'unlocksStrongElement' cannot be 'NEUTRAL'."
                    )
                    unlockValid = false
                } else if (unlocksStrongElement != null && !seenUnlockedElements.add(unlocksStrongElement)) {
                    errors += EnemyValidationError(
                        file = fileName,
                        enemyId = enemyLabel,
                        field = "unlocksStrongElement",
                        message = "Duplicate unlocksStrongElement '${unlocksStrongElement.name}'."
                    )
                    unlockValid = false
                }
            }

            if (
                id != null &&
                archetypeValid &&
                displayName != null && displayName.isNotBlank() &&
                element != null &&
                baseHp != null &&
                moveSpeed != null &&
                radius != null &&
                attackDamage != null &&
                attackRange != null &&
                windUpSec != null &&
                cooldownSec != null &&
                shardReward != null &&
                !(isMiniBoss && isBoss) &&
                bossIdValid &&
                (dto.rewardSigil == null || (rewardSigil != null && isBoss)) &&
                (dto.unlocksStrongElement == null || (unlocksStrongElement != null && unlockValid))
            ) {
                result += EnemySpec(
                    id = id,
                    archetype = archetype,
                    displayName = displayName,
                    element = element,
                    baseHp = baseHp,
                    moveSpeed = moveSpeed,
                    radius = radius,
                    attackDamage = attackDamage,
                    attackRange = attackRange,
                    windUpSec = windUpSec,
                    cooldownSec = cooldownSec,
                    shardReward = shardReward,
                    isMiniBoss = isMiniBoss,
                    isBoss = isBoss,
                    bossId = normalizedBossId,
                    rewardSigil = rewardSigil,
                    unlocksStrongElement = unlocksStrongElement
                )
            }
        }

        if (errors.isNotEmpty()) {
            throw EnemyValidationException(errors)
        }
        return result
    }

    private inline fun <reified E : Enum<E>> parseEnum(
        raw: String?,
        fileName: String,
        enemyId: String,
        field: String,
        errors: MutableList<EnemyValidationError>
    ): E? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = enemyId,
                field = field,
                message = "Missing or blank required enum field '$field'."
            )
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = enemyId,
                field = field,
                message = "Unknown enum value '$trimmed' for '$field' (allowed: ${values.joinToString { it.name }})."
            )
        }
        return match
    }

    private inline fun <reified E : Enum<E>> parseOptionalEnum(
        raw: String?,
        fileName: String,
        enemyId: String,
        field: String,
        errors: MutableList<EnemyValidationError>
    ): E? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = enemyId,
                field = field,
                message = "Optional enum field '$field' must be null or a valid enum value."
            )
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += EnemyValidationError(
                file = fileName,
                enemyId = enemyId,
                field = field,
                message = "Unknown enum value '$trimmed' for '$field' (allowed: ${values.joinToString { it.name }})."
            )
        }
        return match
    }

    private fun requirePositiveFloat(
        value: Float?,
        fileName: String,
        enemyId: String,
        field: String,
        errors: MutableList<EnemyValidationError>
    ): Float? {
        if (value == null) {
            errors += EnemyValidationError(fileName, enemyId, field, "Missing required numeric field '$field'.")
            return null
        }
        if (!value.isFinite() || value <= 0f) {
            errors += EnemyValidationError(fileName, enemyId, field, "Field '$field' must be > 0 (got $value).")
            return null
        }
        return value
    }

    private fun requirePositiveInt(
        value: Int?,
        fileName: String,
        enemyId: String,
        field: String,
        errors: MutableList<EnemyValidationError>
    ): Int? {
        if (value == null) {
            errors += EnemyValidationError(fileName, enemyId, field, "Missing required integer field '$field'.")
            return null
        }
        if (value <= 0) {
            errors += EnemyValidationError(fileName, enemyId, field, "Field '$field' must be > 0 (got $value).")
            return null
        }
        return value
    }

    private fun requireNonNegativeInt(
        value: Int?,
        fileName: String,
        enemyId: String,
        field: String,
        errors: MutableList<EnemyValidationError>
    ): Int? {
        if (value == null) {
            errors += EnemyValidationError(fileName, enemyId, field, "Missing required integer field '$field'.")
            return null
        }
        if (value < 0) {
            errors += EnemyValidationError(fileName, enemyId, field, "Field '$field' must be >= 0 (got $value).")
            return null
        }
        return value
    }
}

object EnemyCatalogLoader {

    fun loadIntoCatalogOrFallback(
        openStream: () -> InputStream,
        fileName: String = EnemyContentLoader.DEFAULT_ENEMIES_FILE,
        onFallback: ((Exception) -> Unit)? = null
    ): EnemyCatalogSource {
        return try {
            val loaded = openStream().use { stream ->
                EnemyContentLoader.loadFromStream(stream, fileName)
            }
            EnemyCatalog.installLoadedEnemies(loaded)
            EnemyCatalog.activeSource
        } catch (e: Exception) {
            EnemyCatalog.resetToFallback()
            onFallback?.invoke(e)
            EnemyCatalog.activeSource
        }
    }
}
