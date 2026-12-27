package com.example.game.combat

import com.example.game.ElementType

/**
 * Shared cooldown calculation for the revised multi-element live combat system.
 *
 * Pure Kotlin and independent of `DEBUG_TRAINING`, Android, and legacy
 * `DamageCalculator.computeSpellCooldowns`.
 */
object LiveAbilityCooldownCalculator {
    const val OTHER_EQUIPPED_COOLDOWN_FACTOR: Float = 0.5f

    /**
     * Computes updated cooldown values for a live ability activation:
     * - [activatedElement] receives the full [abilityCooldownSec] (if longer than current).
     * - Every other element in [equippedElements] receives half of [abilityCooldownSec]
     *   (if longer than current).
     * - Existing longer cooldowns are never shortened.
     * - Unequipped elements receive no new cooldown.
     */
    fun computeUpdatedCooldowns(
        currentCooldowns: Map<ElementType, Float>,
        activatedElement: ElementType,
        abilityCooldownSec: Float,
        equippedElements: Collection<ElementType>
    ): Map<ElementType, Float> {
        if (abilityCooldownSec <= 0f || !abilityCooldownSec.isFinite()) return emptyMap()
        if (activatedElement !in equippedElements) return emptyMap()

        val updates = LinkedHashMap<ElementType, Float>()
        val existingSelf = currentCooldowns[activatedElement] ?: 0f
        if (abilityCooldownSec > existingSelf) {
            updates[activatedElement] = abilityCooldownSec
        }

        val sharedOtherCd = abilityCooldownSec * OTHER_EQUIPPED_COOLDOWN_FACTOR
        if (sharedOtherCd > 0f) {
            for (other in equippedElements) {
                if (other == activatedElement) continue
                val existingOther = currentCooldowns[other] ?: 0f
                if (sharedOtherCd > existingOther) {
                    updates[other] = sharedOtherCd
                }
            }
        }
        return updates
    }

    /**
     * Applies [computeUpdatedCooldowns] into mutable engine cooldown maps, updating
     * [cooldownMax] only when a cooldown value is actually raised.
     */
    fun applySharedCooldown(
        cooldowns: MutableMap<ElementType, Float>,
        cooldownMax: MutableMap<ElementType, Float>,
        activatedElement: ElementType,
        abilityCooldownSec: Float,
        equippedElements: Collection<ElementType>
    ): Map<ElementType, Float> {
        val updates = computeUpdatedCooldowns(
            currentCooldowns = cooldowns,
            activatedElement = activatedElement,
            abilityCooldownSec = abilityCooldownSec,
            equippedElements = equippedElements
        )
        updates.forEach { (element, durationSec) ->
            cooldowns[element] = durationSec
            cooldownMax[element] = durationSec
        }
        return updates
    }
}
