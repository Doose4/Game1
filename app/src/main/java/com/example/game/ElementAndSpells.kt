package com.example.game

import com.example.data.CampaignSave

enum class ElementType(
    val displayName: String,
    val virtue: String,
    val rangeProfile: String,
    val colorArgb: Long,
    val shortCode: String,
    val mechanicSummary: String
) {
    AIR(
        displayName = "Air",
        virtue = "Tranquility",
        rangeProfile = "Close Slash · Mid Gale Ring · Far Beam",
        colorArgb = GamePalette.AIR_YELLOW,
        shortCode = "AIR",
        mechanicSummary = "Beats Earth · Resisted by Fire · Restores HP on cast/hit"
    ),
    WATER(
        displayName = "Water",
        virtue = "Fluidity",
        rangeProfile = "Close Thrust · Mid Tide Ring · Far Cone",
        colorArgb = GamePalette.WATER_BLUE,
        shortCode = "WTR",
        mechanicSummary = "Beats Fire · Resisted by Earth · Slows foes & speeds you up"
    ),
    FIRE(
        displayName = "Fire",
        virtue = "Passion",
        rangeProfile = "Close Swipe · Mid Flare AoE · Far Detonation",
        colorArgb = GamePalette.FIRE_RED,
        shortCode = "FIR",
        mechanicSummary = "Beats Air · Resisted by Water · High damage; Mid/Far AoEs scorch you if too close"
    ),
    EARTH(
        displayName = "Earth",
        virtue = "Stubbornness",
        rangeProfile = "Close Fist · Mid Stone Ward · Far Fissure Shot",
        colorArgb = GamePalette.EARTH_GREEN,
        shortCode = "ERT",
        mechanicSummary = "Beats Water · Resisted by Air · Raises Ward & lowers enemy defense"
    ),
    NEUTRAL(
        displayName = "Neutral",
        virtue = "Equilibrium",
        rangeProfile = "Close Cut · Mid Pulse · Far Singularity",
        colorArgb = GamePalette.NEUTRAL_GRAY,
        shortCode = "NTR",
        mechanicSummary = "No weaknesses · Gains damage, range, disrupt, and Split AoE as bosses fall"
    );

    fun effectivenessAgainst(defender: ElementType): Float = when {
        this == WATER && defender == FIRE -> 1.50f
        this == FIRE && defender == WATER -> 0.68f
        this == FIRE && defender == AIR -> 1.50f
        this == AIR && defender == FIRE -> 0.68f
        this == AIR && defender == EARTH -> 1.50f
        this == EARTH && defender == AIR -> 0.68f
        this == EARTH && defender == WATER -> 1.50f
        this == WATER && defender == EARTH -> 0.68f
        else -> 1.0f
    }
}

enum class SpellTier(val label: String, val shortLabel: String) {
    FAST("Close", "▼"),
    MEDIUM("Mid", "●"),
    STRONG("Far", "▲")
}

enum class SpellDelivery {
    PROJECTILE,
    MELEE_ARC,
    RADIAL_AURA,
    TARGETED_AOE
}

enum class SpellStatusEffect {
    NONE,
    KNOCKBACK,
    SLOW,
    BURN,
    HEAL_MEND,
    WARD,
    PULL,
    STAGGER,
    SUNDER
}

data class SpellSpec(
    val id: String,
    val name: String,
    val element: ElementType,
    val tier: SpellTier,
    val delivery: SpellDelivery,
    val cooldownSec: Float,
    val castLockSec: Float,
    val rangeUnits: Float,
    val radiusUnits: Float,
    val projectileSpeed: Float,
    val baseDamage: Int,
    val piercing: Boolean = false,
    val statusEffect: SpellStatusEffect = SpellStatusEffect.NONE,
    val projectileVisual: ProjectileVisual = ProjectileVisual.SHARD,
    val aoeOnHitRadius: Float = 0f,
    val description: String
)

enum class SpellCatalogSource {
    BUILTIN_FALLBACK,
    ASSET_JSON
}

interface SpellRegistry {
    val allSpells: List<SpellSpec>
    fun get(element: ElementType, tier: SpellTier): SpellSpec
    fun spellsForElement(element: ElementType): List<SpellSpec>
}

class MapSpellRegistry(spells: List<SpellSpec>) : SpellRegistry {
    override val allSpells: List<SpellSpec> = spells.toList()
    private val byElementAndTier: Map<Pair<ElementType, SpellTier>, SpellSpec> =
        allSpells.associateBy { it.element to it.tier }

    init {
        require(allSpells.all { it.id.isNotBlank() }) {
            "Spell IDs must not be blank."
        }
        require(allSpells.map { it.id }.distinct().size == allSpells.size) {
            "Duplicate spell IDs in SpellRegistry."
        }
        for (element in ElementType.entries) {
            for (tier in SpellTier.entries) {
                require((element to tier) in byElementAndTier) {
                    "Missing spell definition for slot (${element.name}, ${tier.name})."
                }
            }
        }
    }

    override fun get(element: ElementType, tier: SpellTier): SpellSpec =
        byElementAndTier.getValue(element to tier)

    override fun spellsForElement(element: ElementType): List<SpellSpec> =
        listOf(
            get(element, SpellTier.FAST),
            get(element, SpellTier.MEDIUM),
            get(element, SpellTier.STRONG)
        )
}

object SpellCatalog : SpellRegistry {
    val builtinSpells: List<SpellSpec> = listOf(
        // AIR — ▼ Close Slash | ● Mid Wind Ring | ▲ Far Piercing Beam (Mends Caster)
        SpellSpec(
            id = "air_fast",
            name = "Wind Slash",
            element = ElementType.AIR,
            tier = SpellTier.FAST,
            delivery = SpellDelivery.MELEE_ARC,
            cooldownSec = 1.15f,
            castLockSec = 0.12f,
            rangeUnits = 96f,
            radiusUnits = 74f,
            projectileSpeed = 0f,
            baseDamage = 15,
            statusEffect = SpellStatusEffect.HEAL_MEND,
            description = "DOWN (Close): Crisp frontal wind slash that mends +6 HP on hit."
        ),
        SpellSpec(
            id = "air_medium",
            name = "Zephyr Ring",
            element = ElementType.AIR,
            tier = SpellTier.MEDIUM,
            delivery = SpellDelivery.RADIAL_AURA,
            cooldownSec = 2.4f,
            castLockSec = 0.20f,
            rangeUnits = 135f,
            radiusUnits = 115f,
            projectileSpeed = 0f,
            baseDamage = 28,
            statusEffect = SpellStatusEffect.KNOCKBACK,
            description = "TAP (Mid): Expanding gale around you that pushes foes back and heals +13 HP."
        ),
        SpellSpec(
            id = "air_strong",
            name = "Tempest Beam",
            element = ElementType.AIR,
            tier = SpellTier.STRONG,
            delivery = SpellDelivery.PROJECTILE,
            cooldownSec = 4.8f,
            castLockSec = 0.30f,
            rangeUnits = 340f,
            radiusUnits = 24f,
            projectileSpeed = 520f,
            baseDamage = 56,
            piercing = true,
            statusEffect = SpellStatusEffect.HEAL_MEND,
            projectileVisual = ProjectileVisual.BEAM,
            description = "UP (Far): Long piercing sky-beam that cuts a line of foes and heals +26 HP."
        ),

        // WATER — ▼ Close Thrust | ● Mid Tide Ring | ▲ Far Crashing Cone (Slows & Hastes)
        SpellSpec(
            id = "water_fast",
            name = "Tidal Jab",
            element = ElementType.WATER,
            tier = SpellTier.FAST,
            delivery = SpellDelivery.MELEE_ARC,
            cooldownSec = 1.15f,
            castLockSec = 0.12f,
            rangeUnits = 100f,
            radiusUnits = 74f,
            projectileSpeed = 0f,
            baseDamage = 18,
            statusEffect = SpellStatusEffect.SLOW,
            description = "DOWN (Close): Quick frontal water thrust that slows foes and hastens you."
        ),
        SpellSpec(
            id = "water_medium",
            name = "Riptide Surge",
            element = ElementType.WATER,
            tier = SpellTier.MEDIUM,
            delivery = SpellDelivery.RADIAL_AURA,
            cooldownSec = 2.4f,
            castLockSec = 0.20f,
            rangeUnits = 140f,
            radiusUnits = 120f,
            projectileSpeed = 0f,
            baseDamage = 33,
            statusEffect = SpellStatusEffect.SLOW,
            description = "TAP (Mid): Mid-range tide ring around you that chills enemies and boosts speed."
        ),
        SpellSpec(
            id = "water_strong",
            name = "Abyssal Torrent",
            element = ElementType.WATER,
            tier = SpellTier.STRONG,
            delivery = SpellDelivery.PROJECTILE,
            cooldownSec = 4.9f,
            castLockSec = 0.28f,
            rangeUnits = 310f,
            radiusUnits = 38f,
            projectileSpeed = 370f,
            baseDamage = 62,
            piercing = true,
            statusEffect = SpellStatusEffect.SLOW,
            projectileVisual = ProjectileVisual.CONE,
            description = "UP (Far): Sweeping long-range tidal wave cone that slows all foes in its path."
        ),

        // FIRE — ▼ Close Swipe | ● Mid Flare Ring (Self-Risk) | ▲ Far Exploding Shot
        SpellSpec(
            id = "fire_fast",
            name = "Flame Swipe",
            element = ElementType.FIRE,
            tier = SpellTier.FAST,
            delivery = SpellDelivery.MELEE_ARC,
            cooldownSec = 1.25f,
            castLockSec = 0.14f,
            rangeUnits = 96f,
            radiusUnits = 72f,
            projectileSpeed = 0f,
            baseDamage = 22,
            statusEffect = SpellStatusEffect.BURN,
            description = "DOWN (Close): Fierce frontal flame slash that ignites enemies with Burn."
        ),
        SpellSpec(
            id = "fire_medium",
            name = "Cinder Flare",
            element = ElementType.FIRE,
            tier = SpellTier.MEDIUM,
            delivery = SpellDelivery.TARGETED_AOE,
            cooldownSec = 2.6f,
            castLockSec = 0.22f,
            rangeUnits = 135f,
            radiusUnits = 96f,
            projectileSpeed = 0f,
            baseDamage = 42,
            statusEffect = SpellStatusEffect.BURN,
            description = "TAP (Mid): Mid-range eruption off your position. High burn—step clear or get scorched!"
        ),
        SpellSpec(
            id = "fire_strong",
            name = "Solar Detonation",
            element = ElementType.FIRE,
            tier = SpellTier.STRONG,
            delivery = SpellDelivery.PROJECTILE,
            cooldownSec = 5.2f,
            castLockSec = 0.34f,
            rangeUnits = 330f,
            radiusUnits = 20f,
            projectileSpeed = 430f,
            baseDamage = 84,
            piercing = false,
            statusEffect = SpellStatusEffect.BURN,
            projectileVisual = ProjectileVisual.ORB,
            aoeOnHitRadius = 96f,
            description = "UP (Far): Exploding fireball hurled downrange that leaves searing flames on impact."
        ),

        // EARTH — ▼ Close Fist | ● Mid Tectonic Ward | ▲ Far Fissure Shot (Armor & Sunder)
        SpellSpec(
            id = "earth_fast",
            name = "Granite Fist",
            element = ElementType.EARTH,
            tier = SpellTier.FAST,
            delivery = SpellDelivery.MELEE_ARC,
            cooldownSec = 1.25f,
            castLockSec = 0.14f,
            rangeUnits = 94f,
            radiusUnits = 72f,
            projectileSpeed = 0f,
            baseDamage = 21,
            statusEffect = SpellStatusEffect.SUNDER,
            description = "DOWN (Close): Heavy frontal punch that shatters armor (+30% damage taken)."
        ),
        SpellSpec(
            id = "earth_medium",
            name = "Tectonic Guard",
            element = ElementType.EARTH,
            tier = SpellTier.MEDIUM,
            delivery = SpellDelivery.RADIAL_AURA,
            cooldownSec = 2.6f,
            castLockSec = 0.22f,
            rangeUnits = 130f,
            radiusUnits = 114f,
            projectileSpeed = 0f,
            baseDamage = 36,
            statusEffect = SpellStatusEffect.WARD,
            description = "TAP (Mid): Quake ring that knocks foes back, sunders armor, and raises Stone Ward."
        ),
        SpellSpec(
            id = "earth_strong",
            name = "Fissure Lance",
            element = ElementType.EARTH,
            tier = SpellTier.STRONG,
            delivery = SpellDelivery.PROJECTILE,
            cooldownSec = 5.1f,
            castLockSec = 0.32f,
            rangeUnits = 305f,
            radiusUnits = 24f,
            projectileSpeed = 420f,
            baseDamage = 68,
            piercing = true,
            statusEffect = SpellStatusEffect.STAGGER,
            projectileVisual = ProjectileVisual.BEAM,
            description = "UP (Far): Long-range granite shockwave that stuns/sunders foes and grants Stone Ward."
        ),

        // NEUTRAL — ▼ Close Cut | ● Mid Runic Pulse | ▲ Far Astral Singularity (Scales per Boss)
        SpellSpec(
            id = "neutral_fast",
            name = "Arcane Cut",
            element = ElementType.NEUTRAL,
            tier = SpellTier.FAST,
            delivery = SpellDelivery.MELEE_ARC,
            cooldownSec = 1.15f,
            castLockSec = 0.12f,
            rangeUnits = 96f,
            radiusUnits = 74f,
            projectileSpeed = 0f,
            baseDamage = 14,
            description = "DOWN (Close): Balanced frontal slash. Gains damage and twin-arc follow-up as bosses fall."
        ),
        SpellSpec(
            id = "neutral_medium",
            name = "Runic Pulse",
            element = ElementType.NEUTRAL,
            tier = SpellTier.MEDIUM,
            delivery = SpellDelivery.RADIAL_AURA,
            cooldownSec = 2.4f,
            castLockSec = 0.20f,
            rangeUnits = 140f,
            radiusUnits = 116f,
            projectileSpeed = 0f,
            baseDamage = 25,
            statusEffect = SpellStatusEffect.KNOCKBACK,
            description = "TAP (Mid): Unresisted radial wave. Gains Disrupt and double pulse at higher ranks."
        ),
        SpellSpec(
            id = "neutral_strong",
            name = "Astral Singularity",
            element = ElementType.NEUTRAL,
            tier = SpellTier.STRONG,
            delivery = SpellDelivery.TARGETED_AOE,
            cooldownSec = 4.7f,
            castLockSec = 0.28f,
            rangeUnits = 285f,
            radiusUnits = 86f,
            projectileSpeed = 0f,
            baseDamage = 34,
            statusEffect = SpellStatusEffect.PULL,
            description = "UP (Far): Starts modest, then evolves per boss defeated into a huge Split AoE!"
        )
    )

    private val builtinByElementAndTier: Map<Pair<ElementType, SpellTier>, SpellSpec> =
        builtinSpells.associateBy { it.element to it.tier }

    @Volatile
    private var activeSpells: List<SpellSpec> = builtinSpells

    @Volatile
    private var activeByElementAndTier: Map<Pair<ElementType, SpellTier>, SpellSpec> =
        builtinByElementAndTier

    @Volatile
    var activeSource: SpellCatalogSource = SpellCatalogSource.BUILTIN_FALLBACK
        private set

    override val allSpells: List<SpellSpec>
        get() = activeSpells

    override fun get(element: ElementType, tier: SpellTier): SpellSpec =
        activeByElementAndTier.getValue(element to tier)

    override fun spellsForElement(element: ElementType): List<SpellSpec> =
        listOf(
            get(element, SpellTier.FAST),
            get(element, SpellTier.MEDIUM),
            get(element, SpellTier.STRONG)
        )

    @Synchronized
    fun installLoadedSpells(spells: List<SpellSpec>) {
        val validated = MapSpellRegistry(spells)
        activeByElementAndTier = validated.allSpells.associateBy { it.element to it.tier }
        activeSpells = validated.allSpells
        activeSource = SpellCatalogSource.ASSET_JSON
    }

    @Synchronized
    fun resetToFallback() {
        activeByElementAndTier = builtinByElementAndTier
        activeSpells = builtinSpells
        activeSource = SpellCatalogSource.BUILTIN_FALLBACK
    }

    fun requiredMiniBossId(element: ElementType): String? = when (element) {
        ElementType.AIR -> EnemyArchetype.MINIBOSS_GALE_HERALD.bossId
        ElementType.WATER -> EnemyArchetype.MINIBOSS_REEF_STALKER.bossId
        ElementType.FIRE -> EnemyArchetype.MINIBOSS_PYRE_SENTINEL.bossId
        ElementType.EARTH -> EnemyArchetype.MINIBOSS_QUARRY_WARDEN.bossId
        ElementType.NEUTRAL -> null
    }

    fun isStrongUnlocked(element: ElementType, defeatedBossIds: Collection<String>): Boolean {
        val req = requiredMiniBossId(element) ?: return true
        return req in defeatedBossIds
    }

    fun isStrongUnlocked(element: ElementType, save: CampaignSave): Boolean =
        isStrongUnlocked(element, save.defeatedBosses)

    fun neutralEvolutionRank(defeatedBossIds: Collection<String>): Int =
        defeatedBossIds.distinct().size.coerceIn(0, 8)
}
