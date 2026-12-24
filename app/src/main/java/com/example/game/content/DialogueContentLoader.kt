package com.example.game.content

import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.DialogueEntry
import com.example.game.DialogueInteractableRef
import com.example.game.InteractableType
import com.example.game.MapDialogueRegistry
import com.example.game.WorldZones
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.io.InputStream

/**
 * Moshi DTO for the root `dialogue.json` document.
 */
data class DialogueFileDto(
    val schemaVersion: Int? = null,
    val entries: List<DialogueEntryJsonDto?>? = null
)

/**
 * Moshi DTO for a single NPC dialogue or lore tablet entry in `dialogue.json`.
 */
data class DialogueEntryJsonDto(
    val id: String? = null,
    val interactableId: String? = null,
    val zoneId: String? = null,
    val category: String? = null,
    val title: String? = null,
    val body: String? = null,
    val loreFlagId: String? = null
)

data class DialogueValidationError(
    val file: String,
    val entryId: String,
    val field: String,
    val message: String
) {
    override fun toString(): String = "[$file -> $entryId.$field] $message"
}

class DialogueValidationException(
    val errors: List<DialogueValidationError>
) : IllegalArgumentException(
    "Dialogue content validation failed with ${errors.size} error(s):\n" +
        errors.joinToString(separator = "\n") { " - $it" }
)

/**
 * Pure-Kotlin Moshi loader and validator for `dialogue.json`.
 */
object DialogueContentLoader {

    const val SUPPORTED_SCHEMA_VERSION: Int = 1
    const val DEFAULT_DIALOGUE_FILE: String = "dialogue.json"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val fileAdapter = moshi.adapter(DialogueFileDto::class.java)

    fun loadRefsFromStream(
        inputStream: InputStream,
        fileName: String = DEFAULT_DIALOGUE_FILE
    ): List<DialogueInteractableRef> =
        loadFromStream(
            inputStream = inputStream,
            fileName = fileName,
            expectedRefs = null
        ).map { entry ->
            DialogueInteractableRef(
                zoneId = entry.zoneId,
                interactableId = entry.interactableId,
                category = entry.category
            )
        }

    fun loadRefsFromJson(
        json: String,
        fileName: String = DEFAULT_DIALOGUE_FILE
    ): List<DialogueInteractableRef> =
        loadFromJson(
            json = json,
            fileName = fileName,
            expectedRefs = null
        ).map { entry ->
            DialogueInteractableRef(
                zoneId = entry.zoneId,
                interactableId = entry.interactableId,
                category = entry.category
            )
        }

    fun loadFromStream(
        inputStream: InputStream,
        fileName: String = DEFAULT_DIALOGUE_FILE,
        expectedRefs: List<DialogueInteractableRef>? = WorldZones.dialogueInteractableRefs()
    ): List<DialogueEntry> {
        val json = try {
            inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: IOException) {
            throw DialogueValidationException(
                listOf(
                    DialogueValidationError(
                        file = fileName,
                        entryId = "<file>",
                        field = "io",
                        message = "Failed to read JSON stream: ${e.message ?: "unknown I/O error"}"
                    )
                )
            )
        }
        return loadFromJson(json, fileName, expectedRefs)
    }

    fun loadFromJson(
        json: String,
        fileName: String = DEFAULT_DIALOGUE_FILE,
        expectedRefs: List<DialogueInteractableRef>? = WorldZones.dialogueInteractableRefs()
    ): List<DialogueEntry> {
        if (json.isBlank()) {
            throw DialogueValidationException(
                listOf(
                    DialogueValidationError(
                        file = fileName,
                        entryId = "<file>",
                        field = "root",
                        message = "JSON content is empty."
                    )
                )
            )
        }

        val parsed = try {
            fileAdapter.fromJson(json)
        } catch (e: JsonDataException) {
            throw DialogueValidationException(
                listOf(
                    DialogueValidationError(
                        file = fileName,
                        entryId = "<file>",
                        field = "json",
                        message = "Invalid dialogue JSON structure or field type: ${e.message ?: "malformed data"}"
                    )
                )
            )
        } catch (e: IOException) {
            throw DialogueValidationException(
                listOf(
                    DialogueValidationError(
                        file = fileName,
                        entryId = "<file>",
                        field = "json",
                        message = "Malformed JSON syntax: ${e.message ?: "syntax error"}"
                    )
                )
            )
        }

        if (parsed == null) {
            throw DialogueValidationException(
                listOf(
                    DialogueValidationError(
                        file = fileName,
                        entryId = "<file>",
                        field = "root",
                        message = "Top-level JSON object was null."
                    )
                )
            )
        }

        return DialogueContentValidator.validateAndConvert(parsed, fileName, expectedRefs)
    }
}

object DialogueContentValidator {

    fun validateAndConvert(
        fileDto: DialogueFileDto,
        fileName: String = DialogueContentLoader.DEFAULT_DIALOGUE_FILE,
        expectedRefs: List<DialogueInteractableRef>? = WorldZones.dialogueInteractableRefs()
    ): List<DialogueEntry> {
        val errors = mutableListOf<DialogueValidationError>()

        when (val version = fileDto.schemaVersion) {
            null -> errors += DialogueValidationError(
                file = fileName,
                entryId = "<file>",
                field = "schemaVersion",
                message = "Missing required field 'schemaVersion'."
            )
            !in DialogueContentLoader.SUPPORTED_SCHEMA_VERSION..DialogueContentLoader.SUPPORTED_SCHEMA_VERSION -> {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = "<file>",
                    field = "schemaVersion",
                    message = "Unsupported schemaVersion '$version' (expected ${DialogueContentLoader.SUPPORTED_SCHEMA_VERSION})."
                )
            }
        }

        val rawEntries = fileDto.entries
        if (rawEntries == null) {
            errors += DialogueValidationError(
                file = fileName,
                entryId = "<file>",
                field = "entries",
                message = "Missing required 'entries' array."
            )
            throw DialogueValidationException(errors)
        }
        if (rawEntries.isEmpty()) {
            errors += DialogueValidationError(
                file = fileName,
                entryId = "<file>",
                field = "entries",
                message = "'entries' array must not be empty."
            )
            throw DialogueValidationException(errors)
        }

        val seenIds = mutableSetOf<String>()
        val seenInteractableIds = mutableSetOf<String>()
        val seenLoreFlags = mutableSetOf<String>()
        val refsByInteractableId = expectedRefs?.associateBy { it.interactableId }
        val result = ArrayList<DialogueEntry>(rawEntries.size)

        rawEntries.forEachIndexed { index, dto ->
            val fallbackLabel = "#$index"
            if (dto == null) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = fallbackLabel,
                    field = "<entry>",
                    message = "Dialogue entry at index $index must not be null."
                )
                return@forEachIndexed
            }

            val entryLabel = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel

            val id = dto.id?.trim()
            if (id.isNullOrEmpty()) {
                errors += DialogueValidationError(fileName, entryLabel, "id", "Missing or blank required field 'id'.")
            } else if (!seenIds.add(id)) {
                errors += DialogueValidationError(fileName, id, "id", "Duplicate dialogue id '$id'.")
            }

            val interactableId = dto.interactableId?.trim()
            val expectedRef = when {
                interactableId.isNullOrEmpty() -> {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "interactableId",
                        message = "Missing or blank required field 'interactableId'."
                    )
                    null
                }
                !seenInteractableIds.add(interactableId) -> {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "interactableId",
                        message = "Duplicate interactableId reference '$interactableId'."
                    )
                    refsByInteractableId?.get(interactableId)
                }
                else -> {
                    if (refsByInteractableId != null) {
                        val found = refsByInteractableId[interactableId]
                        if (found == null) {
                            errors += DialogueValidationError(
                                file = fileName,
                                entryId = entryLabel,
                                field = "interactableId",
                                message = "Unknown or non-dialogue interactable reference '$interactableId'."
                            )
                        }
                        found
                    } else {
                        null
                    }
                }
            }

            val trimmedZoneId = dto.zoneId?.trim()
            val zoneId = when {
                trimmedZoneId.isNullOrEmpty() -> {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "zoneId",
                        message = "Missing or blank required field 'zoneId'."
                    )
                    null
                }
                !WorldZones.isValidZoneIdFormat(trimmedZoneId) -> {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "zoneId",
                        message = "Invalid zoneId '$trimmedZoneId' (allowed pattern: ${WorldZones.ZONE_ID_PATTERN.pattern})."
                    )
                    null
                }
                else -> trimmedZoneId
            }
            if (expectedRef != null && zoneId != null && zoneId != expectedRef.zoneId) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = entryLabel,
                    field = "zoneId",
                    message = "Interactable '$interactableId' belongs to zone '${expectedRef.zoneId}', not '$zoneId'."
                )
            }

            val category = parseEnum<InteractableType>(
                raw = dto.category,
                fileName = fileName,
                entryId = entryLabel,
                field = "category",
                errors = errors
            )
            if (category != null && category !in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = entryLabel,
                    field = "category",
                    message = "InteractableType '${category.name}' is not a dialogue or lore category (allowed: ${MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES.joinToString { it.name }})."
                )
            } else if (expectedRef != null && category != null && category != expectedRef.category) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = entryLabel,
                    field = "category",
                    message = "Interactable '$interactableId' has category '${expectedRef.category.name}', not '${category.name}'."
                )
            }

            val title = dto.title
            if (title == null || title.isBlank()) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = entryLabel,
                    field = "title",
                    message = "Missing or blank required field 'title'."
                )
            }

            val body = dto.body
            if (body == null || body.isBlank()) {
                errors += DialogueValidationError(
                    file = fileName,
                    entryId = entryLabel,
                    field = "body",
                    message = "Missing or blank required field 'body'."
                )
            }

            val rawLoreFlag = dto.loreFlagId
            val loreFlagValid = if (rawLoreFlag != null) {
                if (rawLoreFlag.isBlank()) {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "loreFlagId",
                        message = "loreFlagId must be null or non-blank."
                    )
                    false
                } else if (!seenLoreFlags.add(rawLoreFlag)) {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = entryLabel,
                        field = "loreFlagId",
                        message = "Duplicate loreFlagId '$rawLoreFlag'."
                    )
                    false
                } else {
                    true
                }
            } else {
                true
            }

            if (
                id != null &&
                interactableId != null &&
                (expectedRefs == null || expectedRef != null) &&
                zoneId != null &&
                category != null &&
                category in MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES &&
                (expectedRef == null || zoneId == expectedRef.zoneId) &&
                (expectedRef == null || category == expectedRef.category) &&
                title != null && title.isNotBlank() &&
                body != null && body.isNotBlank() &&
                loreFlagValid
            ) {
                result += DialogueEntry(
                    id = id,
                    interactableId = interactableId,
                    zoneId = zoneId,
                    category = category,
                    title = title,
                    body = body,
                    loreFlagId = rawLoreFlag
                )
            }
        }

        if (expectedRefs != null) {
            for (ref in expectedRefs) {
                if (ref.interactableId !in seenInteractableIds) {
                    errors += DialogueValidationError(
                        file = fileName,
                        entryId = ref.interactableId,
                        field = "interactableId",
                        message = "Missing required dialogue entry for interactable '${ref.interactableId}' in zone '${ref.zoneId}'."
                    )
                }
            }
        }

        if (errors.isNotEmpty()) {
            throw DialogueValidationException(errors)
        }
        return result
    }

    private inline fun <reified E : Enum<E>> parseEnum(
        raw: String?,
        fileName: String,
        entryId: String,
        field: String,
        errors: MutableList<DialogueValidationError>
    ): E? {
        val trimmed = raw?.trim()
        if (trimmed.isNullOrEmpty()) {
            errors += DialogueValidationError(
                file = fileName,
                entryId = entryId,
                field = field,
                message = "Missing or blank required enum field '$field'."
            )
            return null
        }
        val values = enumValues<E>()
        val match = values.firstOrNull { it.name == trimmed }
        if (match == null) {
            errors += DialogueValidationError(
                file = fileName,
                entryId = entryId,
                field = field,
                message = "Unknown enum value '$trimmed' for '$field' (allowed: ${values.joinToString { it.name }})."
            )
        }
        return match
    }
}

object DialogueCatalogLoader {

    fun loadIntoCatalogOrFallback(
        openStream: () -> InputStream,
        fileName: String = DialogueContentLoader.DEFAULT_DIALOGUE_FILE,
        expectedRefs: List<DialogueInteractableRef> = WorldZones.dialogueInteractableRefs(),
        onFallback: ((Exception) -> Unit)? = null
    ): DialogueCatalogSource {
        return try {
            val loaded = openStream().use { stream ->
                DialogueContentLoader.loadFromStream(stream, fileName, expectedRefs)
            }
            DialogueCatalog.installLoadedEntries(loaded, expectedRefs)
            DialogueCatalog.activeSource
        } catch (e: Exception) {
            DialogueCatalog.resetToFallback()
            onFallback?.invoke(e)
            DialogueCatalog.activeSource
        }
    }
}
