package com.example.game

import java.util.Collections

/**
 * Physical combat button positions in the four-slot pyramid layout.
 */
enum class CombatSlot {
    CENTER,
    LEFT,
    RIGHT,
    TOP;

    companion object {
        /**
         * Explicit slot unlock progression order.
         * Never rely on enum ordinal values.
         */
        val UNLOCK_ORDER: List<CombatSlot> = Collections.unmodifiableList(
            listOf(
                CENTER,
                LEFT,
                RIGHT,
                TOP
            )
        )
    }
}

/**
 * Immutable pure-Kotlin model tracking learned elements, unlocked physical
 * combat slots, and currently equipped slot assignments for the four-slot
 * pyramid loadout.
 *
 * A fresh game begins with [ElementType.NEUTRAL] in [CombatSlot.CENTER], but
 * neither position nor element carries permanent equipment restrictions: any
 * learned whole element may be equipped into or swapped between any unlocked
 * slots. Any introductory UI gating belongs outside this model.
 *
 * Independent of Android, Compose, Room, SharedPreferences, and [GameEngine].
 */
class CombatLoadout private constructor(
    val learnedElements: Set<ElementType>,
    val unlockedSlots: Set<CombatSlot>,
    val equippedBySlot: Map<CombatSlot, ElementType>
) {
    init {
        require(unlockedSlots.containsAll(equippedBySlot.keys)) {
            "Every occupied combat slot must be unlocked."
        }
        require(learnedElements.containsAll(equippedBySlot.values)) {
            "Every equipped element must be learned."
        }
        require(equippedBySlot.values.distinct().size == equippedBySlot.size) {
            "Duplicate elements cannot be equipped across multiple slots."
        }
    }

    fun isLearned(element: ElementType): Boolean = element in learnedElements

    fun isSlotUnlocked(slot: CombatSlot): Boolean = slot in unlockedSlots

    fun isSlotOccupied(slot: CombatSlot): Boolean = slot in equippedBySlot

    fun isEquipped(element: ElementType): Boolean = element in equippedBySlot.values

    fun equippedIn(slot: CombatSlot): ElementType? = equippedBySlot[slot]

    fun unequippedLearnedElements(): Set<ElementType> =
        Collections.unmodifiableSet(
            LinkedHashSet(learnedElements.filter { it !in equippedBySlot.values })
        )

    /**
     * Learns [element].
     *
     * - Learning an already learned element (including [ElementType.NEUTRAL]) is a no-op.
     * - When a new element is learned and a slot remains locked, the next slot in
     *   [CombatSlot.UNLOCK_ORDER] is unlocked and assigned that element.
     * - Once all four slots are unlocked, newly learned elements are added to
     *   [learnedElements] without replacing existing equipped assignments.
     */
    fun learn(element: ElementType): CombatLoadout {
        if (element in learnedElements) return this

        val nextLearned = LinkedHashSet(learnedElements).apply { add(element) }
        val nextSlot = CombatSlot.UNLOCK_ORDER.firstOrNull { it !in unlockedSlots }

        return if (nextSlot != null) {
            val nextUnlocked = LinkedHashSet(unlockedSlots).apply { add(nextSlot) }
            val nextEquipped = LinkedHashMap(equippedBySlot).apply { put(nextSlot, element) }
            create(
                learnedElements = nextLearned,
                unlockedSlots = nextUnlocked,
                equippedBySlot = nextEquipped
            )
        } else {
            create(
                learnedElements = nextLearned,
                unlockedSlots = unlockedSlots,
                equippedBySlot = equippedBySlot
            )
        }
    }

    /**
     * Equips a learned, currently unequipped whole [element] into an unlocked
     * [slot] (replacing any previous assignment in that slot without unlearning
     * it).
     *
     * [CombatSlot.CENTER] and [ElementType.NEUTRAL] carry no permanent
     * restrictions: [CombatSlot.CENTER] accepts any learned unequipped element,
     * and [ElementType.NEUTRAL] may be replaced or equipped into any unlocked
     * slot while remaining in [learnedElements].
     *
     * Invalid requests return `this` unchanged without corrupting state:
     * - Locked slots cannot be equipped.
     * - Unlearned elements cannot be equipped.
     * - Duplicate equipped elements across slots are prohibited.
     */
    fun equipInSlot(slot: CombatSlot, element: ElementType): CombatLoadout {
        if (slot !in unlockedSlots) return this
        if (element !in learnedElements) return this
        if (equippedBySlot[slot] == element) return this
        if (element in equippedBySlot.values) return this

        val nextEquipped = LinkedHashMap(equippedBySlot).apply { put(slot, element) }
        return create(
            learnedElements = learnedElements,
            unlockedSlots = unlockedSlots,
            equippedBySlot = nextEquipped
        )
    }

    /**
     * Atomically swaps the equipped elements in two distinct, unlocked, occupied
     * slots without changing [learnedElements] or [unlockedSlots].
     *
     * [CombatSlot.CENTER] and [ElementType.NEUTRAL] are valid swap targets.
     * Invalid requests (identical slots, locked slots, or unoccupied slots)
     * return `this` unchanged.
     */
    fun swapSlots(first: CombatSlot, second: CombatSlot): CombatLoadout {
        if (first == second) return this
        if (first !in unlockedSlots || second !in unlockedSlots) return this
        val firstElement = equippedBySlot[first] ?: return this
        val secondElement = equippedBySlot[second] ?: return this

        val nextEquipped = LinkedHashMap(equippedBySlot).apply {
            put(first, secondElement)
            put(second, firstElement)
        }
        return create(
            learnedElements = learnedElements,
            unlockedSlots = unlockedSlots,
            equippedBySlot = nextEquipped
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CombatLoadout) return false
        return learnedElements == other.learnedElements &&
            unlockedSlots == other.unlockedSlots &&
            equippedBySlot == other.equippedBySlot
    }

    override fun hashCode(): Int {
        var result = learnedElements.hashCode()
        result = 31 * result + unlockedSlots.hashCode()
        result = 31 * result + equippedBySlot.hashCode()
        return result
    }

    override fun toString(): String =
        "CombatLoadout(learned=$learnedElements, unlocked=$unlockedSlots, equipped=$equippedBySlot)"

    companion object {
        private val INITIAL_LOADOUT: CombatLoadout = create(
            learnedElements = setOf(ElementType.NEUTRAL),
            unlockedSlots = setOf(CombatSlot.CENTER),
            equippedBySlot = mapOf(CombatSlot.CENTER to ElementType.NEUTRAL)
        )

        /**
         * Returns the fresh introductory loadout with only [ElementType.NEUTRAL]
         * learned and equipped in [CombatSlot.CENTER].
         */
        fun initial(): CombatLoadout = INITIAL_LOADOUT

        /**
         * Creates a validated, defensively copied immutable loadout snapshot.
         * Allows unlocked slots to remain unoccupied for future customization.
         */
        fun create(
            learnedElements: Set<ElementType>,
            unlockedSlots: Set<CombatSlot>,
            equippedBySlot: Map<CombatSlot, ElementType>
        ): CombatLoadout = CombatLoadout(
            learnedElements = Collections.unmodifiableSet(LinkedHashSet(learnedElements)),
            unlockedSlots = Collections.unmodifiableSet(LinkedHashSet(unlockedSlots)),
            equippedBySlot = Collections.unmodifiableMap(LinkedHashMap(equippedBySlot))
        )
    }
}
