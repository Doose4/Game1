package com.example.game

enum class DialogueCatalogSource {
    BUILTIN_FALLBACK,
    ASSET_JSON
}

data class DialogueInteractableRef(
    val zoneId: String,
    val interactableId: String,
    val category: InteractableType
)

data class DialogueEntry(
    val id: String,
    val interactableId: String,
    val zoneId: String,
    val category: InteractableType,
    val title: String,
    val body: String,
    val loreFlagId: String? = null
)

interface DialogueRegistry {
    val allEntries: List<DialogueEntry>
    fun findById(id: String): DialogueEntry?
    fun findByInteractableId(interactableId: String): DialogueEntry?
    fun getByInteractableId(interactableId: String): DialogueEntry
}

class MapDialogueRegistry(
    entries: List<DialogueEntry>,
    expectedRefs: List<DialogueInteractableRef> = WorldZones.dialogueInteractableRefs()
) : DialogueRegistry {
    override val allEntries: List<DialogueEntry> = entries.toList()
    private val byId: Map<String, DialogueEntry>
    private val byInteractableId: Map<String, DialogueEntry>

    init {
        require(allEntries.isNotEmpty()) {
            "DialogueRegistry must not be empty."
        }
        val idMap = LinkedHashMap<String, DialogueEntry>(allEntries.size)
        val interactableMap = LinkedHashMap<String, DialogueEntry>(allEntries.size)
        val seenLoreFlags = HashSet<String>()
        val refByInteractable = expectedRefs.associateBy { it.interactableId }

        for (entry in allEntries) {
            require(entry.id.isNotBlank()) { "Dialogue entry id must not be blank." }
            require(entry.interactableId.isNotBlank()) {
                "Dialogue entry '${entry.id}' interactableId must not be blank."
            }
            require(entry.title.isNotBlank()) {
                "Dialogue entry '${entry.id}' title must not be blank."
            }
            require(entry.body.isNotBlank()) {
                "Dialogue entry '${entry.id}' body must not be blank."
            }
            require(entry.category in DIALOGUE_INTERACTABLE_TYPES) {
                "Dialogue entry '${entry.id}' category '${entry.category.name}' is not a dialogue/lore interactable type."
            }
            require(idMap.put(entry.id, entry) == null) {
                "Duplicate dialogue entry id '${entry.id}'."
            }
            require(interactableMap.put(entry.interactableId, entry) == null) {
                "Duplicate dialogue interactableId '${entry.interactableId}'."
            }
            val expectedRef = refByInteractable[entry.interactableId]
                ?: throw IllegalArgumentException(
                    "Unknown interactable reference '${entry.interactableId}' in dialogue entry '${entry.id}'."
                )
            require(entry.zoneId.isNotBlank()) {
                "Dialogue entry '${entry.id}' zoneId must not be blank."
            }
            require(entry.zoneId == expectedRef.zoneId) {
                "Dialogue entry '${entry.id}' zoneId '${entry.zoneId}' does not match expected '${expectedRef.zoneId}'."
            }
            require(entry.category == expectedRef.category) {
                "Dialogue entry '${entry.id}' category '${entry.category.name}' does not match expected '${expectedRef.category.name}'."
            }
            val loreFlag = entry.loreFlagId
            if (loreFlag != null) {
                require(loreFlag.isNotBlank()) {
                    "Dialogue entry '${entry.id}' loreFlagId must not be blank when present."
                }
                require(seenLoreFlags.add(loreFlag)) {
                    "Duplicate loreFlagId '$loreFlag' in dialogue entry '${entry.id}'."
                }
            }
        }

        for (ref in expectedRefs) {
            require(ref.interactableId in interactableMap) {
                "Missing dialogue entry for interactable '${ref.interactableId}' in zone '${ref.zoneId}'."
            }
        }

        byId = idMap
        byInteractableId = interactableMap
    }

    override fun findById(id: String): DialogueEntry? = byId[id]

    override fun findByInteractableId(interactableId: String): DialogueEntry? =
        byInteractableId[interactableId]

    override fun getByInteractableId(interactableId: String): DialogueEntry =
        byInteractableId.getValue(interactableId)

    companion object {
        val DIALOGUE_INTERACTABLE_TYPES: Set<InteractableType> = setOf(
            InteractableType.ELDER_DIALOGUE,
            InteractableType.PYRE_HERMIT,
            InteractableType.LORE_TABLET
        )
    }
}

object DialogueCatalog : DialogueRegistry {
    val builtinEntries: List<DialogueEntry> = WorldZones.builtinDialogueEntries()

    private val builtinRegistry: MapDialogueRegistry =
        MapDialogueRegistry(builtinEntries, WorldZones.builtinDialogueRefs())

    @Volatile
    private var activeRegistry: MapDialogueRegistry = builtinRegistry

    @Volatile
    var activeSource: DialogueCatalogSource = DialogueCatalogSource.BUILTIN_FALLBACK
        private set

    override val allEntries: List<DialogueEntry>
        get() = activeRegistry.allEntries

    override fun findById(id: String): DialogueEntry? =
        activeRegistry.findById(id)

    override fun findByInteractableId(interactableId: String): DialogueEntry? =
        activeRegistry.findByInteractableId(interactableId)

    override fun getByInteractableId(interactableId: String): DialogueEntry =
        activeRegistry.getByInteractableId(interactableId)

    @Synchronized
    fun installLoadedEntries(
        entries: List<DialogueEntry>,
        expectedRefs: List<DialogueInteractableRef> = WorldZones.dialogueInteractableRefs()
    ) {
        activeRegistry = MapDialogueRegistry(entries, expectedRefs)
        activeSource = DialogueCatalogSource.ASSET_JSON
        WorldZones.refreshDialogueOverlays()
    }

    @Synchronized
    fun resetToFallback() {
        activeRegistry = builtinRegistry
        activeSource = DialogueCatalogSource.BUILTIN_FALLBACK
        WorldZones.refreshDialogueOverlays()
    }
}
