package com.example.game

import com.example.game.combat.NeutralAbilitySpecs
import kotlin.math.hypot

data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vec2(x * scalar, y * scalar)

    fun length(): Float = hypot(x, y)

    fun normalized(): Vec2 {
        val len = length()
        return if (len > 0.0001f) Vec2(x / len, y / len) else Vec2(0f, -1f)
    }

    fun distanceTo(other: Vec2): Float = hypot(x - other.x, y - other.y)

    companion object {
        val Zero = Vec2(0f, 0f)
    }
}

enum class ZoneId(val title: String) {
    TOWN_HAVEN("Havenreach Square"),

    // North — Air & Tranquility (4 Zones)
    NORTH_1("Zephyr Outskirts"),
    NORTH_2("Windmill Ridge"),
    NORTH_3("Cloudbridge Steps"),
    NORTH_4("Skyward Castle"),

    // East — Water & Fluidity (4 Zones)
    EAST_1("Tideglass Shallows"),
    EAST_2("Sunken Pier"),
    EAST_3("Riptide Causeway"),
    EAST_4("Abyssal Grotto"),

    // West — Fire & Passion (4 Zones)
    WEST_1("Embercrag Foothills"),
    WEST_2("Cinder Switchback"),
    WEST_3("Ashen Caldera"),
    WEST_4("Hermit's Summit"),

    // South — Earth & Stubbornness (4 Zones)
    SOUTH_1("Ironwaste Border"),
    SOUTH_2("Shattered Quarry"),
    SOUTH_3("Monolith Causeway"),
    SOUTH_4("Iron Bastion"),

    // Final Portal Zone inside Havenreach Village (4/4 Sigils)
    FINAL_SANCTUM("The Obsidian Sanctum")
}

enum class CardinalDirection(val label: String) {
    NORTH("N"),
    EAST("E"),
    WEST("W"),
    SOUTH("S")
}

data class RoomRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
) {
    fun contains(pos: Vec2, margin: Float = 0f): Boolean =
        pos.x >= x + margin &&
            pos.x <= x + width - margin &&
            pos.y >= y + margin &&
            pos.y <= y + height - margin
}

enum class ObstacleKind {
    STONE_PILLAR,
    SHARP_TREE,
    CORAL_REEF,
    OBSIDIAN_SPIRE,
    TOWN_HOUSE,
    CASTLE_WALL
}

data class ObstacleRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val kind: ObstacleKind,
    val visualKey: String? = null
)

data class ZoneExit(
    val label: String,
    val direction: CardinalDirection,
    val position: Vec2,
    val radius: Float = 44f,
    val targetZone: String,
    val spawnPos: Vec2,
    val accentColorArgb: Long
)

enum class InteractableType {
    ELDER_DIALOGUE,
    SPELLWRIGHT_ALTAR,
    HEARTH_FOUNTAIN,
    PYRE_HERMIT,
    LORE_TABLET,
    MIRROR_PORTAL,
    TRAINING_CONTROLLER
}

data class InteractableNode(
    val id: String,
    val label: String,
    val type: InteractableType,
    val position: Vec2,
    val radius: Float = 46f,
    val accentColorArgb: Long,
    val dialogueTitle: String = "",
    val dialogueBody: String = "",
    val loreFlagId: String? = null
)

enum class EnemyArchetype(
    val displayName: String,
    val element: ElementType,
    val baseHp: Int,
    val moveSpeed: Float,
    val radius: Float,
    val attackDamage: Int,
    val attackRange: Float,
    val windUpSec: Float,
    val cooldownSec: Float,
    val shardReward: Int,
    val isMiniBoss: Boolean = false,
    val isBoss: Boolean = false,
    val bossId: String? = null,
    val rewardSigil: ElementType? = null,
    val unlocksStrongElement: ElementType? = null
) {
    // North — Low Level (Air)
    BREEZE_WISP("Breeze Wisp", ElementType.AIR, 50, 74f, 18f, 9, 175f, 1.15f, 2.6f, 8),
    GALE_SPRITE("Gale Sprite", ElementType.AIR, 66, 86f, 20f, 11, 120f, 1.05f, 2.3f, 10),
    MINIBOSS_GALE_HERALD(
        "Vesper, Gale Herald", ElementType.AIR, 145, 78f, 26f, 15, 185f, 1.25f, 2.5f, 28,
        isMiniBoss = true, bossId = "MINI_NORTH_AIR", unlocksStrongElement = ElementType.AIR
    ),
    CASTLE_SENTINEL("Stillness Sentinel", ElementType.AIR, 88, 68f, 23f, 13, 135f, 1.2f, 2.5f, 14),
    BOSS_CASTLE_STEWARD(
        "Aurelia, Steward of Still Air", ElementType.AIR, 235, 80f, 30f, 18, 200f, 1.3f, 2.35f, 55,
        isBoss = true, bossId = "NORTH_GUARDIAN", rewardSigil = ElementType.AIR
    ),

    // East — Medium-Low (Water)
    TIDE_SNAPPER("Tide Snapper", ElementType.WATER, 76, 76f, 21f, 12, 95f, 1.1f, 2.4f, 11),
    DRIFT_PHANTASM("Drift Phantasm", ElementType.WATER, 88, 80f, 21f, 14, 165f, 1.2f, 2.6f, 14),
    MINIBOSS_REEF_STALKER(
        "Coral Maw, Reef Stalker", ElementType.WATER, 175, 80f, 27f, 17, 130f, 1.2f, 2.4f, 32,
        isMiniBoss = true, bossId = "MINI_EAST_WATER", unlocksStrongElement = ElementType.WATER
    ),
    BOSS_TIDAL_SIREN(
        "Nerissa of the Shifting Tide", ElementType.WATER, 285, 84f, 32f, 20, 180f, 1.3f, 2.25f, 65,
        isBoss = true, bossId = "EAST_SIREN", rewardSigil = ElementType.WATER
    ),

    // West — Medium (Fire)
    CINDER_IMP("Cinder Imp", ElementType.FIRE, 92, 86f, 20f, 15, 185f, 1.15f, 2.4f, 15),
    MAGMA_HOUND("Magma Hound", ElementType.FIRE, 115, 92f, 23f, 18, 100f, 1.05f, 2.2f, 18),
    MINIBOSS_PYRE_SENTINEL(
        "Ignis, Pyre Sentinel", ElementType.FIRE, 210, 86f, 27f, 20, 190f, 1.25f, 2.3f, 38,
        isMiniBoss = true, bossId = "MINI_WEST_FIRE", unlocksStrongElement = ElementType.FIRE
    ),
    BOSS_PYRE_HERMIT(
        "Solon, The Pyre Hermit", ElementType.FIRE, 340, 88f, 32f, 23, 210f, 1.3f, 2.2f, 75,
        isBoss = true, bossId = "WEST_HERMIT", rewardSigil = ElementType.FIRE
    ),

    // South — Medium-High (Earth)
    DUNE_STALKER("Dune Stalker", ElementType.EARTH, 125, 84f, 22f, 19, 105f, 1.15f, 2.3f, 20),
    BASALT_GOLEM("Basalt Golem", ElementType.EARTH, 165, 66f, 26f, 24, 115f, 1.35f, 2.7f, 25),
    MINIBOSS_QUARRY_WARDEN(
        "Craghorn, Quarry Warden", ElementType.EARTH, 255, 74f, 29f, 24, 130f, 1.3f, 2.45f, 44,
        isMiniBoss = true, bossId = "MINI_SOUTH_EARTH", unlocksStrongElement = ElementType.EARTH
    ),
    BOSS_EARTH_BASTION(
        "Tauron, Bastion of Iron", ElementType.EARTH, 405, 76f, 34f, 27, 155f, 1.35f, 2.35f, 85,
        isBoss = true, bossId = "SOUTH_BASTION", rewardSigil = ElementType.EARTH
    ),

    // Final Portal Sanctum — Malakor (Misuse of all four)
    HOLLOW_ACOLYTE("Hollow Acolyte", ElementType.NEUTRAL, 180, 82f, 23f, 22, 195f, 1.25f, 2.5f, 30),
    BOSS_HOLLOW_SOVEREIGN(
        "Malakor, The Hollow Sovereign", ElementType.NEUTRAL, 640, 86f, 36f, 29, 215f, 1.3f, 2.15f, 150,
        isBoss = true, bossId = "FINAL_SOVEREIGN", rewardSigil = null
    )
}

enum class EnemyAiPhase {
    PATROL,
    CHASE,
    WIND_UP,
    RECOVER
}

data class EnemyEntity(
    val id: Int,
    val enemyId: String,
    val position: Vec2,
    val homePosition: Vec2,
    val hp: Int,
    val maxHp: Int,
    val facing: Vec2 = Vec2(0f, 1f),
    val phase: EnemyAiPhase = EnemyAiPhase.PATROL,
    val phaseTimer: Float = 0f,
    val attackCooldown: Float = 0.8f,
    val targetPos: Vec2 = position,
    val slowTimer: Float = 0f,
    val burnTimer: Float = 0f,
    val staggerTimer: Float = 0f,
    val sunderTimer: Float = 0f,
    val sovereignPhaseIndex: Int = 0,
    val archetype: EnemyArchetype? = EnemyArchetype.entries.firstOrNull { it.name == enemyId },
    val element: ElementType = archetype?.element ?: ElementType.NEUTRAL,
    val radius: Float = archetype?.radius ?: 20f,
    val isMiniBoss: Boolean = archetype?.isMiniBoss ?: false,
    val isBoss: Boolean = archetype?.isBoss ?: false,
    val isTrainingTarget: Boolean = false,
    val isTrainingEnemy: Boolean = false,
    val trainingTrackTimerSec: Float = 0f,
    val activeAttackId: String? = null
)

enum class ProjectileVisual {
    SHARD,
    BEAM,
    CONE,
    ORB,
    BOULDER
}

data class ProjectileEntity(
    val id: Int,
    val fromPlayer: Boolean,
    val element: ElementType,
    val position: Vec2,
    val velocity: Vec2,
    val radius: Float,
    val damage: Int,
    val remainingDistance: Float,
    val piercing: Boolean = false,
    val hitEnemyIds: Set<Int> = emptySet(),
    val statusEffect: SpellStatusEffect = SpellStatusEffect.NONE,
    val aoeOnHitRadius: Float = 0f,
    val visual: ProjectileVisual = ProjectileVisual.SHARD,
    val isNeutralTrainingProjectile: Boolean = false,
    val neutralAttackHundredths: Long = 0L,
    val neutralAbilityPower: Double = 0.0,
    val liveAttackElement: ElementType = ElementType.NEUTRAL,
    val liveAttackElementLevel: Int = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL,
    val liveAttackEffectiveness: Double = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS,
    val knockbackTargetUnits: Float = 0f,
    val isEnemyTrainingProjectile: Boolean = false,
    val enemyProjectileKnockbackUnits: Float = 0f,
    val enemyProjectileOrigin: Vec2 = Vec2.Zero
)

enum class GroundEffectKind {
    SPELL_TELEGRAPH,
    CLEAVE_ARC,
    RECT_SLASH,
    RECT_PREP,
    RADIAL_BURST,
    SCORCH_ZONE,
    LAIR_STAGNATION,
    LAIR_UNDERTOW,
    LAIR_OBSESSION,
    LAIR_TYRANNY
}

data class GroundEffectEntity(
    val id: Int,
    val kind: GroundEffectKind,
    val element: ElementType,
    val position: Vec2,
    val facing: Vec2 = Vec2(0f, -1f),
    val radius: Float,
    val remainingSec: Float,
    val totalSec: Float,
    val damage: Int = 0,
    val fromPlayer: Boolean = true,
    val statusEffect: SpellStatusEffect = SpellStatusEffect.NONE,
    val triggered: Boolean = false,
    val length: Float = 0f,
    val width: Float = 0f,
    val ownerEnemyId: Int? = null
)

data class FloatingText(
    val id: Int,
    val text: String,
    val position: Vec2,
    val colorArgb: Long,
    val remainingSec: Float,
    val totalSec: Float = 0.9f
)

data class AmbientParticle(
    val position: Vec2,
    val velocity: Vec2,
    val size: Float,
    val alpha: Float,
    val colorArgb: Long
)
