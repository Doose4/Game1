package com.example.game.equipment

import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.LiveAbilityCooldownCalculator
import com.example.game.combat.NeutralAbilitySpecs
import kotlin.math.max

/**
 * Equipment slots supported by the reusable equipment foundation.
 * Cloak and bracelet remain independent from these slots.
 */
enum class EquipmentSlot(val displayName: String) {
    WEAPON("Weapon"),
    HELMET("Helmet"),
    ARMOR("Armor"),
    BOOTS("Boots"),
    ACCESSORY("Accessory")
}

/**
 * Classifies whether a player ability receives close-offensive weapon modifiers.
 */
enum class WeaponAttackCategory {
    CLOSE_OFFENSIVE,
    FAR_OFFENSIVE,
    SUPPORT
}

/**
 * Weapon modifiers applied ONLY to [WeaponAttackCategory.CLOSE_OFFENSIVE] abilities.
 * Resolved once from base ability values before temporary combat effects.
 */
data class WeaponCloseAttackModifiers(
    val powerMultiplier: Double = 1.0,
    val cooldownMultiplier: Float = 1.0f,
    val reachMultiplier: Float = 1.0f,
    val widthMultiplier: Float = 1.0f,
    val knockbackMultiplier: Float = 1.0f,
    val minCloseKnockbackUnits: Float = 0f,
    val heavyWindUpBonusSec: Float = 0f
)

/**
 * Lightweight reusable equipment definition.
 * Weapons are compatible with every element.
 */
data class EquipmentItem(
    val id: String,
    val name: String,
    val slot: EquipmentSlot,
    val closeModifiers: WeaponCloseAttackModifiers? = null,
    val summary: String = ""
)

/**
 * Authoritative base ability parameters prior to equipment modifier resolution.
 */
data class BaseAbilitySpec(
    val element: ElementType,
    val gesture: CombatKeyGesture,
    val category: WeaponAttackCategory,
    val power: Double,
    val cooldownSec: Float,
    val reachUnits: Float,
    val widthUnits: Float,
    val knockbackUnits: Float,
    val windUpSec: Float,
    val moveSpeedFactor: Float,
    val castLockSec: Float,
    val impactVisualSec: Float = 0f
)

/**
 * Immutable attack properties resolved when a cast is accepted (or previewed).
 * Preserved through preparation and release; target defense is resolved at impact.
 */
data class ResolvedAbilitySpec(
    val element: ElementType,
    val gesture: CombatKeyGesture,
    val category: WeaponAttackCategory,
    val power: Double,
    val cooldownSec: Float,
    val crossCooldownSec: Float,
    val reachUnits: Float,
    val widthUnits: Float,
    val halfWidthUnits: Float,
    val knockbackUnits: Float,
    val windUpSec: Float,
    val moveSpeedFactor: Float,
    val castLockSec: Float,
    val impactVisualSec: Float,
    val appliedWeaponId: String?
)

/**
 * Separates equipment ownership from equipped state.
 */
data class EquipmentLoadout(
    val ownedIds: Set<String> = emptySet(),
    val equippedBySlot: Map<EquipmentSlot, String> = emptyMap()
) {
    fun isOwned(itemId: String): Boolean = itemId in ownedIds

    fun isEquipped(itemId: String): Boolean = equippedBySlot.values.any { it == itemId }

    fun equippedId(slot: EquipmentSlot): String? = equippedBySlot[slot]

    fun equippedWeapon(itemLookup: (String) -> EquipmentItem? = DebugEquipmentCatalog::findById): EquipmentItem? {
        val weaponId = equippedBySlot[EquipmentSlot.WEAPON] ?: return null
        if (weaponId !in ownedIds) return null
        return itemLookup(weaponId)
    }

    fun withOwned(itemId: String, owned: Boolean): EquipmentLoadout {
        return if (owned) {
            copy(ownedIds = ownedIds + itemId)
        } else {
            val prunedSlots = equippedBySlot.filterValues { it != itemId }
            copy(ownedIds = ownedIds - itemId, equippedBySlot = prunedSlots)
        }
    }

    fun withEquipped(item: EquipmentItem): EquipmentLoadout {
        if (item.id !in ownedIds) return this
        return copy(equippedBySlot = equippedBySlot + (item.slot to item.id))
    }

    fun withoutSlot(slot: EquipmentSlot): EquipmentLoadout {
        if (slot !in equippedBySlot) return this
        return copy(equippedBySlot = equippedBySlot - slot)
    }
}

/**
 * Permission evaluation result for equipping, replacing, or removing gear.
 * Inspection remains permitted regardless of [allowed].
 */
data class EquipmentChangePermission(
    val allowed: Boolean,
    val reason: String? = null
) {
    companion object {
        val ALLOWED: EquipmentChangePermission = EquipmentChangePermission(allowed = true, reason = null)
    }
}

/**
 * Evaluates equipment change rules using the owner-amended rule:
 * changes are permitted anywhere without living hostile enemies in the current room.
 */
object EquipmentPermissionEvaluator {
    fun evaluate(
        enemies: List<EnemyEntity>,
        allowTrainingDummyException: Boolean,
        isEncounterWaveLocked: Boolean,
        isAttackCommitted: Boolean,
        isDisplacementUnresolved: Boolean,
        isDefeated: Boolean
    ): EquipmentChangePermission {
        if (isDefeated) {
            return EquipmentChangePermission(false, "Cannot change gear while defeated.")
        }
        if (isAttackCommitted) {
            return EquipmentChangePermission(false, "Cannot change gear during a committed attack.")
        }
        if (isDisplacementUnresolved) {
            return EquipmentChangePermission(false, "Cannot change gear during knockback or stagger.")
        }
        if (isEncounterWaveLocked) {
            return EquipmentChangePermission(false, "Locked during active wave encounter.")
        }
        val hasLivingHostile = enemies.any { enemy ->
            enemy.hp > 0 && !(allowTrainingDummyException && enemy.isTrainingTarget)
        }
        if (hasLivingHostile) {
            return EquipmentChangePermission(false, "Blocked: hostile enemies remain in room.")
        }
        return EquipmentChangePermission.ALLOWED
    }
}

/**
 * Pure single-pass modifier resolver from [BaseAbilitySpec] and equipped weapon.
 * Guarantees no cumulative drift across repeated swaps and leaves far/support unchanged.
 */
object EquipmentModifierResolver {
    fun resolveAbility(
        base: BaseAbilitySpec,
        equippedWeapon: EquipmentItem?
    ): ResolvedAbilitySpec {
        val mod = if (base.category == WeaponAttackCategory.CLOSE_OFFENSIVE) {
            equippedWeapon?.closeModifiers
        } else {
            null
        }
        if (mod == null) {
            val cross = base.cooldownSec * LiveAbilityCooldownCalculator.OTHER_EQUIPPED_COOLDOWN_FACTOR
            return ResolvedAbilitySpec(
                element = base.element,
                gesture = base.gesture,
                category = base.category,
                power = base.power,
                cooldownSec = base.cooldownSec,
                crossCooldownSec = cross,
                reachUnits = base.reachUnits,
                widthUnits = base.widthUnits,
                halfWidthUnits = base.widthUnits * 0.5f,
                knockbackUnits = base.knockbackUnits,
                windUpSec = base.windUpSec,
                moveSpeedFactor = base.moveSpeedFactor,
                castLockSec = base.castLockSec,
                impactVisualSec = base.impactVisualSec,
                appliedWeaponId = null
            )
        }

        val resolvedPower = base.power * mod.powerMultiplier
        // Never shorten an existing ability cooldown.
        val resolvedCooldown = max(base.cooldownSec, base.cooldownSec * mod.cooldownMultiplier)
        val resolvedCrossCooldown = resolvedCooldown * LiveAbilityCooldownCalculator.OTHER_EQUIPPED_COOLDOWN_FACTOR
        val resolvedReach = base.reachUnits * mod.reachMultiplier
        val resolvedWidth = base.widthUnits * mod.widthMultiplier
        val resolvedKnockback = max(mod.minCloseKnockbackUnits, base.knockbackUnits * mod.knockbackMultiplier)
        // Heavy close windup bonus applies only to heavy close attacks with base windup > 0.
        val resolvedWindUp = if (base.windUpSec > 0f) {
            base.windUpSec + mod.heavyWindUpBonusSec
        } else {
            base.windUpSec
        }

        return ResolvedAbilitySpec(
            element = base.element,
            gesture = base.gesture,
            category = base.category,
            power = resolvedPower,
            cooldownSec = resolvedCooldown,
            crossCooldownSec = resolvedCrossCooldown,
            reachUnits = resolvedReach,
            widthUnits = resolvedWidth,
            halfWidthUnits = resolvedWidth * 0.5f,
            knockbackUnits = resolvedKnockback,
            windUpSec = resolvedWindUp,
            moveSpeedFactor = base.moveSpeedFactor,
            castLockSec = base.castLockSec,
            impactVisualSec = base.impactVisualSec,
            appliedWeaponId = equippedWeapon?.id
        )
    }
}

/**
 * Authoritative base specs for currently live Neutral & Earth abilities.
 */
object LiveBaseAbilitySpecs {
    val NEUTRAL_STRIKE: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.NEUTRAL,
        gesture = CombatKeyGesture.TAP,
        category = WeaponAttackCategory.CLOSE_OFFENSIVE,
        power = NeutralAbilitySpecs.STRIKE_POWER,
        cooldownSec = NeutralAbilitySpecs.STRIKE_COOLDOWN_SEC,
        reachUnits = NeutralAbilitySpecs.STRIKE_REACH_UNITS,
        widthUnits = NeutralAbilitySpecs.STRIKE_WIDTH_UNITS,
        knockbackUnits = 0f,
        windUpSec = 0f,
        moveSpeedFactor = 1f,
        castLockSec = NeutralAbilitySpecs.STRIKE_CAST_LOCK_SEC,
        impactVisualSec = NeutralAbilitySpecs.STRIKE_VISUAL_DURATION_SEC
    )

    val NEUTRAL_SLINGSHOT: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.NEUTRAL,
        gesture = CombatKeyGesture.FLICK_UP,
        category = WeaponAttackCategory.FAR_OFFENSIVE,
        power = NeutralAbilitySpecs.SLINGSHOT_POWER,
        cooldownSec = NeutralAbilitySpecs.SLINGSHOT_COOLDOWN_SEC,
        reachUnits = NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS,
        widthUnits = NeutralAbilitySpecs.SLINGSHOT_PROJECTILE_RADIUS * 2f,
        knockbackUnits = 0f,
        windUpSec = 0f,
        moveSpeedFactor = 1f,
        castLockSec = NeutralAbilitySpecs.SLINGSHOT_CAST_LOCK_SEC
    )

    val NEUTRAL_COMPOSURE: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.NEUTRAL,
        gesture = CombatKeyGesture.FLICK_DOWN,
        category = WeaponAttackCategory.SUPPORT,
        power = 0.0,
        cooldownSec = NeutralAbilitySpecs.COMPOSURE_COOLDOWN_SEC,
        reachUnits = 0f,
        widthUnits = 0f,
        knockbackUnits = 0f,
        windUpSec = 0f,
        moveSpeedFactor = 1f,
        castLockSec = NeutralAbilitySpecs.COMPOSURE_CAST_LOCK_SEC
    )

    val EARTH_STONEBREAKER: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.EARTH,
        gesture = CombatKeyGesture.TAP,
        category = WeaponAttackCategory.CLOSE_OFFENSIVE,
        power = EarthAbilitySpecs.STONEBREAKER_POWER,
        cooldownSec = EarthAbilitySpecs.STONEBREAKER_COOLDOWN_SEC,
        reachUnits = EarthAbilitySpecs.STONEBREAKER_REACH_UNITS,
        widthUnits = EarthAbilitySpecs.STONEBREAKER_WIDTH_UNITS,
        knockbackUnits = EarthAbilitySpecs.STONEBREAKER_KNOCKBACK_TARGET_UNITS,
        windUpSec = EarthAbilitySpecs.STONEBREAKER_WINDUP_SEC,
        moveSpeedFactor = EarthAbilitySpecs.STONEBREAKER_WINDUP_MOVE_FACTOR,
        castLockSec = EarthAbilitySpecs.STONEBREAKER_CAST_LOCK_SEC,
        impactVisualSec = EarthAbilitySpecs.STONEBREAKER_IMPACT_VISUAL_SEC
    )

    val EARTH_BOULDER_TOSS: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.EARTH,
        gesture = CombatKeyGesture.FLICK_UP,
        category = WeaponAttackCategory.FAR_OFFENSIVE,
        power = EarthAbilitySpecs.BOULDER_TOSS_POWER,
        cooldownSec = EarthAbilitySpecs.BOULDER_TOSS_COOLDOWN_SEC,
        reachUnits = EarthAbilitySpecs.BOULDER_TOSS_MAX_RANGE_UNITS,
        widthUnits = EarthAbilitySpecs.BOULDER_TOSS_RADIUS * 2f,
        knockbackUnits = EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS,
        windUpSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
        moveSpeedFactor = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_MOVE_FACTOR,
        castLockSec = EarthAbilitySpecs.BOULDER_TOSS_CAST_LOCK_SEC
    )

    val EARTH_STONEGUARD: BaseAbilitySpec = BaseAbilitySpec(
        element = ElementType.EARTH,
        gesture = CombatKeyGesture.FLICK_DOWN,
        category = WeaponAttackCategory.SUPPORT,
        power = 0.0,
        cooldownSec = EarthAbilitySpecs.STONEGUARD_COOLDOWN_SEC,
        reachUnits = 0f,
        widthUnits = 0f,
        knockbackUnits = 0f,
        windUpSec = 0f,
        moveSpeedFactor = 1f,
        castLockSec = EarthAbilitySpecs.STONEGUARD_CAST_LOCK_SEC
    )

    fun baseFor(element: ElementType, gesture: CombatKeyGesture): BaseAbilitySpec? = when (element) {
        ElementType.NEUTRAL -> when (gesture) {
            CombatKeyGesture.TAP -> NEUTRAL_STRIKE
            CombatKeyGesture.FLICK_UP -> NEUTRAL_SLINGSHOT
            CombatKeyGesture.FLICK_DOWN -> NEUTRAL_COMPOSURE
        }
        ElementType.EARTH -> when (gesture) {
            CombatKeyGesture.TAP -> EARTH_STONEBREAKER
            CombatKeyGesture.FLICK_UP -> EARTH_BOULDER_TOSS
            CombatKeyGesture.FLICK_DOWN -> EARTH_STONEGUARD
        }
        else -> null
    }
}

/**
 * Debug-only synthetic equipment items for Gate A3 validation.
 * Kept out of campaign saves, merchants, and permanent inventory catalogs.
 */
object DebugEquipmentCatalog {
    const val EARTH_MACE_ID: String = "DEBUG_EARTH_MACE"

    val EARTH_MACE: EquipmentItem = EquipmentItem(
        id = EARTH_MACE_ID,
        name = "Earth Mace",
        slot = EquipmentSlot.WEAPON,
        closeModifiers = WeaponCloseAttackModifiers(
            powerMultiplier = 1.15,
            cooldownMultiplier = 1.15f,
            reachMultiplier = 1.10f,
            widthMultiplier = 1.20f,
            knockbackMultiplier = 1.25f,
            minCloseKnockbackUnits = 20f,
            heavyWindUpBonusSec = 0.10f
        ),
        summary = "Close only: +15% P/CD, +10% reach, +20% width, KB max(20, 1.25x), +0.10s heavy windup"
    )

    fun findById(id: String): EquipmentItem? = when (id) {
        EARTH_MACE_ID -> EARTH_MACE
        else -> null
    }
}
