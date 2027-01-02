package com.example.game

import com.example.game.combat.NeutralAbilitySpecs
import com.example.game.environment.InteractionVerb
import com.example.game.environment.SizeCategory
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
    val visualKey: String? = null,
    val phaseCondition: String? = null
)

data class ZoneExit(
    val label: String,
    val direction: CardinalDirection,
    val position: Vec2,
    val radius: Float = 44f,
    val targetZone: String,
    val spawnPos: Vec2,
    val accentColorArgb: Long,
    val targetEntranceId: String? = null
)

enum class InteractableType {
    ELDER_DIALOGUE,
    SPELLWRIGHT_ALTAR,
    HEARTH_FOUNTAIN,
    PYRE_HERMIT,
    LORE_TABLET,
    MIRROR_PORTAL,
    TRAINING_CONTROLLER,
    INTERACTION_SIGN,
    INTERACTION_BELL,
    INTERACTION_NPC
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
    val loreFlagId: String? = null,
    val interactionVerb: InteractionVerb? = null,
    val phaseCondition: String? = null,
    val visualKey: String? = null
)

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
    val element: ElementType = ElementType.NEUTRAL,
    val radius: Float = 20f,
    val isMiniBoss: Boolean = false,
    val isBoss: Boolean = false,
    val isTrainingTarget: Boolean = false,
    val isTrainingEnemy: Boolean = false,
    val trainingTrackTimerSec: Float = 0f,
    val activeAttackId: String? = null,
    val placementId: String? = null,
    val isProductionEnemy: Boolean = false,
    val sizeCategory: SizeCategory = SizeCategory.MEDIUM
) {
    val isHostileCombatant: Boolean
        get() = isTrainingEnemy || isProductionEnemy
}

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
    val enemyProjectileOrigin: Vec2 = Vec2.Zero,
    val sourceEnemyId: Int? = null
)

enum class GroundEffectKind {
    TELEGRAPH,
    CLEAVE_ARC,
    RECT_SLASH,
    RECT_PREP,
    RADIAL_BURST,
    SCORCH_ZONE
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
