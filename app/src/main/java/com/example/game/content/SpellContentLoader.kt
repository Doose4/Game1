package com.example.game.content

import com.example.game.ElementType
import com.example.game.ProjectileVisual
import com.example.game.SpellDelivery
import com.example.game.SpellSpec
import com.example.game.SpellStatusEffect
import com.example.game.SpellTier
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.io.InputStream

/**
 * Moshi DTO for the root `spells.json` document.
 * Properties are nullable so missing fields are reported by [SpellContentValidator]
 * with exact file, spell ID, and field context.
 */
data class SpellsFileDto(
    val schemaVersion: Int? = null,
    val spells: List<SpellJsonDto?>? = null
)

/**
 * Moshi DTO for a single spell entry inside `spells.json`.
 * Enum properties are read as raw [String] values so unknown enum names produce
 * clear, field-level validation errors.
 */
data class SpellJsonDto(
    val id: String? = null,
    val name: String? = null,
    val element: String? = null,
    val tier: String? = null,
    val delivery: String? = null,
    val cooldownSec: Float? = null,
    val castLockSec: Float? = null,
    val rangeUnits: Float? = null,
    val radiusUnits: Float? = null,
    val projectileSpeed: Float? = null,
    val baseDamage: Int? = null,
    val piercing: Boolean? = null,
    val statusEffect: String? = null,
    val projectileVisual: String? = null,
    val aoeOnHitRadius: Float? = null,
    val description: String? = null
)

data class ContentValidationError(
    val file: String,
    val spellId: String,
    val field: String,
    val message: String
) {
    override fun toString(): String = "[$file -> $spellId.$field] $message"
}

class ContentValidationException(
    val errors: List<ContentValidationError>
) : IllegalArgumentException(
    "Content validation failed with ${errors.size} error(s):\n" +
        errors.joinToString(separator = "\n") { " - $it" }
)

/**
 * Pure-Kotlin Moshi loader and validator for `spells.json`.
 * Keeps parsing and validation decoupled from Android UI, GameEngine, and Room.
 */
object SpellContentLoader {

    const val SUPPORTED_SCHEMA_VERSION: Int = 1
    const val DEFAULT_SPELLS_FILE: String = "spells.json"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val fileAdapter = moshi.adapter(SpellsFileDto::class.java)

    fun loadFromStream(
        inputStream: InputStream,
        fileName: String = DEFAULT_SPELLS_FILE
    ): List<SpellSpec> {
        val json = try {
            inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: IOException) {
            throw ContentValidationException(
                listOf(
                    ContentValidationError(
                        file = fileName,
                        spellId = "<file>",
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
        fileName: String = DEFAULT_SPELLS_FILE
    ): List<SpellSpec> {
        if (json.isBlank()) {
            throw ContentValidationException(
                listOf(
                    ContentValidationError(
                        file = fileName,
                        spellId = "<file>",
                        field = "root",
                        message = "JSON content is empty."
                    )
                )
            )
        }

        val parsed = try {
            fileAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            throw ContentValidationException(
                listOf(
                    ContentValidationError(
                        file = fileName,
                        spellId = "<file>",
                        field = "json",
                        message = "Invalid spell JSON structure or field type: ${e.message ?: "malformed data"}"
                    )
                )
            )
        } catch (e: IOException) {
            throw ContentValidationException(
                listOf(
                    ContentValidationError(
                        file = fileName,
                        spellId = "<file>",
                        field = "json",
                        message = "Malformed JSON syntax: ${e.message ?: "syntax error"}"
                    )
                )
            )
        }

        if (parsed == null) {
            throw ContentValidationException(
                listOf(
                    ContentValidationError(
                        file = fileName,
                        spellId = "<file>",
                        field = "root",
                        message = "Top-level JSON object was null."
                    )
                )
            )
        }

        return SpellContentValidator.validateAndConvert(parsed, fileName)
    }
}

object SpellContentValidator {

    fun validateAndConvert(
        fileDto: SpellsFileDto,
        fileName: String = SpellContentLoader.DEFAULT_SPELLS_FILE
    ): List<SpellSpec> {
        val errors = mutableListOf<ContentValidationError>()

        when (val version = fileDto.schemaVersion) {
            null -> errors += ContentValidationError(
                file = fileName,
                spellId = "<file>",
                field = "schemaVersion",
                message = "Missing required field 'schemaVersion'."
            )
            !in SpellContentLoader.SUPPORTED_SCHEMA_VERSION..SpellContentLoader.SUPPORTED_SCHEMA_VERSION -> {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = "<file>",
                    field = "schemaVersion",
                    message = "Unsupported schemaVersion '$version' (expected ${SpellContentLoader.SUPPORTED_SCHEMA_VERSION})."
                )
            }
        }

        val rawSpells = fileDto.spells
        if (rawSpells == null) {
            errors += ContentValidationError(
                file = fileName,
                spellId = "<file>",
                field = "spells",
                message = "Missing required 'spells' array."
            )
            throw ContentValidationException(errors)
        }
        if (rawSpells.isEmpty()) {
            errors += ContentValidationError(
                file = fileName,
                spellId = "<file>",
                field = "spells",
                message = "'spells' array must not be empty."
            )
            throw ContentValidationException(errors)
        }

        val seenIds = mutableSetOf<String>()
        val seenSlots = mutableSetOf<Pair<ElementType, SpellTier>>()
        val result = ArrayList<SpellSpec>(rawSpells.size)

        rawSpells.forEachIndexed { index, dto ->
            val fallbackLabel = "#$index"
            if (dto == null) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = fallbackLabel,
                    field = "<entry>",
                    message = "Spell entry at index $index must not be null."
                )
                return@forEachIndexed
            }

            val spellLabel = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel

            val id = dto.id?.trim()
            if (id.isNullOrEmpty()) {
                errors += ContentValidationError(fileName, spellLabel, "id", "Missing or blank required field 'id'.")
            } else if (!seenIds.add(id)) {
                errors += ContentValidationError(fileName, id, "id", "Duplicate spell id '$id'.")
            }

            val name = dto.name?.trim()
            if (name.isNullOrEmpty()) {
                errors += ContentValidationError(fileName, spellLabel, "name", "Missing or blank required field 'name'.")
            }

            val element = parseEnum<ElementType>(
                raw = dto.element,
                fileName = fileName,
                spellId = spellLabel,
                field = "element",
                required = true,
                errors = errors
            )
            val tier = parseEnum<SpellTier>(
                raw = dto.tier,
                fileName = fileName,
                spellId = spellLabel,
                field = "tier",
                required = true,
                errors = errors
            )
            if (element != null && tier != null && !seenSlots.add(element to tier)) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = spellLabel,
                    field = "element/tier",
                    message = "Duplicate spell definition for slot (${element.name}, ${tier.name})."
                )
            }

            val delivery = parseEnum<SpellDelivery>(
                raw = dto.delivery,
                fileName = fileName,
                spellId = spellLabel,
                field = "delivery",
                required = true,
                errors = errors
            )

            val cooldownSec = requirePositiveFloat(dto.cooldownSec, fileName, spellLabel, "cooldownSec", errors)
            val castLockSec = requireNonNegativeFloat(dto.castLockSec, fileName, spellLabel, "castLockSec", errors)
            val rangeUnits = requirePositiveFloat(dto.rangeUnits, fileName, spellLabel, "rangeUnits", errors)
            val radiusUnits = requirePositiveFloat(dto.radiusUnits, fileName, spellLabel, "radiusUnits", errors)
            val projectileSpeed = requireNonNegativeFloat(dto.projectileSpeed, fileName, spellLabel, "projectileSpeed", errors)
            if (delivery == SpellDelivery.PROJECTILE && projectileSpeed != null && projectileSpeed <= 0f) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = spellLabel,
                    field = "projectileSpeed",
                    message = "PROJECTILE spells require projectileSpeed > 0 (was $projectileSpeed)."
                )
            }

            val baseDamage = dto.baseDamage
            if (baseDamage == null) {
                errors += ContentValidationError(fileName, spellLabel, "baseDamage", "Missing required field 'baseDamage'.")
            } else if (baseDamage < 0) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = spellLabel,
                    field = "baseDamage",
                    message = "baseDamage must be >= 0 (was $baseDamage)."
                )
            }

            val statusEffect = if (dto.statusEffect == null) {
                SpellStatusEffect.NONE
            } else {
                parseEnum<SpellStatusEffect>(
                    raw = dto.statusEffect,
                    fileName = fileName,
                    spellId = spellLabel,
                    field = "statusEffect",
                    required = true,
                    errors = errors
                )
            }

            val projectileVisual = if (dto.projectileVisual == null) {
                ProjectileVisual.SHARD
            } else {
                parseEnum<ProjectileVisual>(
                    raw = dto.projectileVisual,
                    fileName = fileName,
                    spellId = spellLabel,
                    field = "projectileVisual",
                    required = true,
                    errors = errors
                )
            }

            val aoeOnHitRadius = if (dto.aoeOnHitRadius == null) {
                0f
            } else {
                requireNonNegativeFloat(dto.aoeOnHitRadius, fileName, spellLabel, "aoeOnHitRadius", errors)
            }

            val description = dto.description?.trim()
            if (description.isNullOrEmpty()) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = spellLabel,
                    field = "description",
                    message = "Missing or blank required field 'description'."
                )
            }

            if (
                id != null &&
                name != null &&
                element != null &&
                tier != null &&
                delivery != null &&
                cooldownSec != null &&
                castLockSec != null &&
                rangeUnits != null &&
                radiusUnits != null &&
                projectileSpeed != null &&
                baseDamage != null &&
                statusEffect != null &&
                projectileVisual != null &&
                aoeOnHitRadius != null &&
                description != null
            ) {
                result += SpellSpec(
                    id = id,
                    name = name,
                    element = element,
                    tier = tier,
                    delivery = delivery,
                    cooldownSec = cooldownSec,
                    castLockSec = castLockSec,
                    rangeUnits = rangeUnits,
                    radiusUnits = radiusUnits,
                    projectileSpeed = projectileSpeed,
                    baseDamage = baseDamage,
                    piercing = dto.piercing ?: false,
                    statusEffect = statusEffect,
                    projectileVisual = projectileVisual,
                    aoeOnHitRadius = aoeOnHitRadius,
                    description = description
                )
            }
        }

        for (element in ElementType.entries) {
            for (tier in SpellTier.entries) {
                if ((element to tier) !in seenSlots) {
                    errors += ContentValidationError(
                        file = fileName,
                        spellId = "${element.name.lowercase()}_${tier.name.lowercase()}",
                        field = "element/tier",
                        message = "Missing required spell definition for slot (${element.name}, ${tier.name})."
                    )
                }
            }
        }

        if (errors.isNotEmpty()) {
            throw ContentValidationException(errors)
        }
        return result
    }

    private inline fun <reified E : Enum<E>> parseEnum(
        raw: String?,
        fileName: String,
        spellId: String,
        field: String,
        required: Boolean,
        errors: MutableList<ContentValidationError>
    ): E? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            if (required) {
                errors += ContentValidationError(
                    file = fileName,
                    spellId = spellId,
                    field = field,
                    message = "Missing or blank required enum field '$field'."
                )
            }
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += ContentValidationError(
                file = fileName,
                spellId = spellId,
                field = field,
                message = "Unknown enum value '$trimmed' for '$field' (allowed: ${values.joinToString { it.name }})."
            )
        }
        return match
    }

    private fun requirePositiveFloat(
        value: Float?,
        fileName: String,
        spellId: String,
        field: String,
        errors: MutableList<ContentValidationError>
    ): Float? {
        if (value == null) {
            errors += ContentValidationError(fileName, spellId, field, "Missing required field '$field'.")
            return null
        }
        if (!value.isFinite() || value <= 0f) {
            errors += ContentValidationError(fileName, spellId, field, "$field must be finite and > 0 (was $value).")
            return null
        }
        return value
    }

    private fun requireNonNegativeFloat(
        value: Float?,
        fileName: String,
        spellId: String,
        field: String,
        errors: MutableList<ContentValidationError>
    ): Float? {
        if (value == null) {
            errors += ContentValidationError(fileName, spellId, field, "Missing required field '$field'.")
            return null
        }
        if (!value.isFinite() || value < 0f) {
            errors += ContentValidationError(fileName, spellId, field, "$field must be finite and >= 0 (was $value).")
            return null
        }
        return value
    }
}
