package com.example.ui

import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType

/**
 * Debug-only in-memory combat pad presets for previewing the progressive
 * four-slot pyramid HUD alongside the legacy five-button cross.
 *
 * Equipment availability only: presets never alter boss progression,
 * strong-spell unlocks, cooldowns, or persisted campaign saves.
 */
enum class CombatPadPreset(
    val label: String,
    val summary: String,
    val loadout: CombatLoadout?
) {
    LEGACY_CAMPAIGN(
        label = "Legacy Campaign",
        summary = "Original 5-button cross",
        loadout = null
    ),
    OPENING(
        label = "Opening (1)",
        summary = "C: Neutral",
        loadout = CombatLoadout.initial()
    ),
    FIRST_UNLOCK(
        label = "First Unlock (2)",
        summary = "L: Earth · C: Neutral",
        loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
    ),
    SECOND_UNLOCK(
        label = "Second Unlock (3)",
        summary = "L: Earth · C: Neutral · R: Water",
        loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
    ),
    THIRD_UNLOCK(
        label = "Third Unlock (4)",
        summary = "T: Fire · L: Earth · C: Neutral · R: Water",
        loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
    ),
    REASSIGNED(
        label = "Reassigned",
        summary = "T: Neutral · L: Water · C: Fire · R: Earth",
        loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
            .swapSlots(CombatSlot.CENTER, CombatSlot.TOP)
            .swapSlots(CombatSlot.LEFT, CombatSlot.RIGHT)
    ),
    NEUTRAL_REPLACED(
        label = "Neutral Replaced",
        summary = "T: Air · L: Earth · C: Fire · R: Water",
        loadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
            .learn(ElementType.AIR)
            .swapSlots(CombatSlot.CENTER, CombatSlot.TOP)
            .equipInSlot(CombatSlot.TOP, ElementType.AIR)
    )
}

/**
 * Returns a safe fallback element when switching into a pyramid [loadout] whose
 * equipped elements do not include [currentSelected]. Prefers [CombatSlot.CENTER]
 * when occupied, otherwise the first occupied slot in [CombatSlot.UNLOCK_ORDER].
 * Returns `null` when no selection change is needed.
 */
fun resolveSelectedElementForLoadout(
    currentSelected: ElementType,
    loadout: CombatLoadout?
): ElementType? {
    if (loadout == null) return null
    if (loadout.isEquipped(currentSelected)) return null
    return loadout.equippedIn(CombatSlot.CENTER)
        ?: CombatSlot.UNLOCK_ORDER.firstNotNullOfOrNull { loadout.equippedIn(it) }
}
