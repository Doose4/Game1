package com.example.game.combat

import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.GroundEffectEntity
import com.example.game.GroundEffectKind
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem
import kotlin.math.max
import kotlin.math.min

/**
 * Geometric delivery shape for a reusable multi-attack enemy move.
 */
enum class EnemyAttackGeometry {
    MELEE_RECT,
    GROUND_CIRCLE,
    CHARGE_LINE,
    PROJECTILE
}

/**
 * Configurable definition for one attack inside a multi-attack enemy moveset.
 * Pure Kotlin and independent of Android, Compose, and GameEngine.
 */
data class EnemyAttackSpec(
    val id: String,
    val displayName: String,
    val power: Double,
    val useFarAttackStat: Boolean = false,
    val geometry: EnemyAttackGeometry,
    val minRange: Float = 0f,
    val maxRange: Float,
    val reach: Float = 0f,
    val width: Float = 0f,
    val radius: Float = 0f,
    val offset: Float = 0f,
    val windUpSec: Float,
    val trackingSec: Float = 0f,
    val windUpMoveFraction: Float = 0f,
    val windUpMinPlayerDist: Float = 50f,
    val recoverySec: Float,
    val cooldownSec: Float,
    val knockbackUnits: Float = 0f,
    val chargeSpeed: Float = 0f,
    val selfWallDamage: Int = 0,
    val selfWallStaggerSec: Float = 0f,
    val projectileSpeed: Float = 0f,
    val projectileRadius: Float = 0f,
    val projectileMaxRange: Float = 0f
)

/**
 * Reusable moveset and optional Stoneguard configuration for a multi-attack training enemy.
 */
data class MultiAttackEnemyConfig(
    val attacks: List<EnemyAttackSpec>,
    val stoneguardTriggerHpFraction: Float = 0f,
    val stoneguardDurationSec: Float = EarthAbilitySpecs.STONEGUARD_DURATION_SEC,
    val stoneguardMoveOverride: Float? = null,
    val selfWallMinHp: Int = 1,
    val tacticalStyle: EnemyTacticalStyle = EnemyTacticalStyle.AGGRESSIVE_ROTATION
) {
    fun attackById(id: String?): EnemyAttackSpec? =
        if (id == null) null else attacks.firstOrNull { it.id == id }
}

enum class EnemyTacticalStyle {
    /** Low tactical intelligence: rotates aggressively, rushes recklessly when out of melee reach. */
    UNSTABLE_TRAINER,
    /** Deliberate single-phase pressure: prefers gap-closing strike or ranged toss by distance. */
    AGGRESSIVE_ROTATION
}

/**
 * Mutable per-enemy runtime state for multi-attack cooldowns, active charge motion,
 * and optional uncontrolled Stoneguard. Kept outside [EnemyEntity] so core models stay lean.
 */
class EnemyAttackRuntimeState(
    initialDelaySec: Float
) {
    val attackCooldowns = mutableMapOf<String, Float>()
    var globalPaceTimerSec: Float = initialDelaySec
    var rotationCursor: Int = 0
    var activeAttackId: String? = null
    var chargeActive: Boolean = false
    var chargeDirection: Vec2 = Vec2(0f, 1f)
    var chargeRemainingDist: Float = 0f
    var chargeHasHitPlayer: Boolean = false
    var stoneguardTriggered: Boolean = false
    val stoneguard: StoneguardState = StoneguardState()

    fun tickTimers(dt: Float) {
        if (globalPaceTimerSec > 0f) {
            globalPaceTimerSec = max(0f, globalPaceTimerSec - dt)
        }
        val keys = attackCooldowns.keys.toList()
        for (k in keys) {
            val rem = (attackCooldowns[k] ?: 0f) - dt
            if (rem <= 0f) attackCooldowns.remove(k) else attackCooldowns[k] = rem
        }
        if (stoneguard.isActive) {
            stoneguard.tick(dt)
        }
    }

    fun isOffCooldown(attackId: String): Boolean = (attackCooldowns[attackId] ?: 0f) <= 0f

    fun startCooldown(spec: EnemyAttackSpec) {
        attackCooldowns[spec.id] = spec.cooldownSec
    }

    fun clearActiveAttack() {
        activeAttackId = null
        chargeActive = false
        chargeRemainingDist = 0f
        chargeHasHitPlayer = false
    }

    fun clear() {
        attackCooldowns.clear()
        clearActiveAttack()
        stoneguard.clear()
        stoneguardTriggered = false
        globalPaceTimerSec = 0f
        rotationCursor = 0
    }
}

/**
 * Pure-Kotlin provisional movesets and targeting/geometry helpers for Gate A2.5
 * Earth Trainer and Earth Peon.
 */
object MultiAttackEnemyCatalog {

    const val TRAINER_HEAVY_SWING_ID: String = "trainer_heavy_swing"
    const val TRAINER_UNCONTROLLED_SLAM_ID: String = "trainer_uncontrolled_slam"
    const val TRAINER_STUMBLING_RUSH_ID: String = "trainer_stumbling_rush"

    const val PEON_GAUNTLET_STRIKE_ID: String = "peon_gauntlet_strike"
    const val PEON_HEAVY_GAUNTLET_ID: String = "peon_heavy_gauntlet"
    const val PEON_BOULDER_TOSS_ID: String = "peon_boulder_toss"

    // Earth Trainer — Level 2, HP 55, Def 21.6, Close 27.9, Far 14.4.
    // Aggressive, unstable, low tactical intelligence.
    val EARTH_TRAINER_CONFIG: MultiAttackEnemyConfig = MultiAttackEnemyConfig(
        attacks = listOf(
            EnemyAttackSpec(
                id = TRAINER_HEAVY_SWING_ID,
                displayName = "Heavy Swing",
                power = 0.075,
                useFarAttackStat = false,
                geometry = EnemyAttackGeometry.MELEE_RECT,
                minRange = 0f,
                maxRange = 104f,
                reach = 96f,
                width = 104f,
                windUpSec = 0.62f,
                trackingSec = 0.15f,
                windUpMoveFraction = 0.40f,
                windUpMinPlayerDist = 48f,
                recoverySec = 0.45f,
                cooldownSec = 2.40f,
                knockbackUnits = 52f
            ),
            EnemyAttackSpec(
                id = TRAINER_UNCONTROLLED_SLAM_ID,
                displayName = "Uncontrolled Slam",
                power = 0.110,
                useFarAttackStat = false,
                geometry = EnemyAttackGeometry.GROUND_CIRCLE,
                minRange = 0f,
                maxRange = 96f,
                radius = 68f,
                offset = 28f,
                windUpSec = 0.95f,
                trackingSec = 0.10f,
                windUpMoveFraction = 0.25f,
                windUpMinPlayerDist = 48f,
                recoverySec = 0.72f,
                cooldownSec = 4.20f,
                knockbackUnits = 75f
            ),
            EnemyAttackSpec(
                id = TRAINER_STUMBLING_RUSH_ID,
                displayName = "Stumbling Rush",
                power = 0.085,
                useFarAttackStat = false,
                geometry = EnemyAttackGeometry.CHARGE_LINE,
                minRange = 95f,
                maxRange = 250f,
                reach = 210f,
                width = 56f,
                windUpSec = 0.75f,
                trackingSec = 0.15f,
                windUpMoveFraction = 0f,
                recoverySec = 0.85f,
                cooldownSec = 5.00f,
                knockbackUnits = 70f,
                chargeSpeed = 380f,
                selfWallDamage = 4,
                selfWallStaggerSec = 0.55f
            )
        ),
        stoneguardTriggerHpFraction = 0.60f,
        stoneguardDurationSec = EarthAbilitySpecs.STONEGUARD_DURATION_SEC,
        stoneguardMoveOverride = EarthAbilitySpecs.STONEGUARD_TRAINER_MOVE_OVERRIDE,
        selfWallMinHp = 1,
        tacticalStyle = EnemyTacticalStyle.UNSTABLE_TRAINER
    )

    // Earth Peon — Level 5, fixed HP 153, Def 36.6, Close 56.7, Far 39.9.
    // Single phase, deliberate aggressive behavior. Standard attack power 0.057.
    val EARTH_PEON_CONFIG: MultiAttackEnemyConfig = MultiAttackEnemyConfig(
        attacks = listOf(
            EnemyAttackSpec(
                id = PEON_GAUNTLET_STRIKE_ID,
                displayName = "Gauntlet Strike",
                power = 0.057,
                useFarAttackStat = false,
                geometry = EnemyAttackGeometry.MELEE_RECT,
                minRange = 0f,
                maxRange = 92f,
                reach = 84f,
                width = 64f,
                windUpSec = 0.48f,
                trackingSec = 0.16f,
                windUpMoveFraction = 0.65f,
                windUpMinPlayerDist = 48f,
                recoverySec = 0.36f,
                cooldownSec = 1.80f,
                knockbackUnits = 55f
            ),
            EnemyAttackSpec(
                id = PEON_HEAVY_GAUNTLET_ID,
                displayName = "Heavy Gauntlet",
                power = 0.074,
                useFarAttackStat = false,
                geometry = EnemyAttackGeometry.MELEE_RECT,
                minRange = 0f,
                maxRange = 104f,
                reach = 96f,
                width = 80f,
                windUpSec = 0.72f,
                trackingSec = 0.14f,
                windUpMoveFraction = 0.40f,
                windUpMinPlayerDist = 50f,
                recoverySec = 0.52f,
                cooldownSec = 3.20f,
                knockbackUnits = 68f
            ),
            EnemyAttackSpec(
                id = PEON_BOULDER_TOSS_ID,
                displayName = "Boulder Toss",
                power = 0.057,
                useFarAttackStat = true,
                geometry = EnemyAttackGeometry.PROJECTILE,
                minRange = 125f,
                maxRange = 360f,
                radius = 20f,
                windUpSec = 0.72f,
                trackingSec = 0.20f,
                windUpMoveFraction = 0f,
                recoverySec = 0.48f,
                cooldownSec = 3.60f,
                knockbackUnits = 60f,
                projectileSpeed = 330f,
                projectileRadius = 20f,
                projectileMaxRange = 380f
            )
        ),
        stoneguardTriggerHpFraction = 0f,
        tacticalStyle = EnemyTacticalStyle.AGGRESSIVE_ROTATION
    )

    fun configFor(enemyId: String): MultiAttackEnemyConfig? = when (enemyId) {
        "DEBUG_EARTH_TRAINER" -> EARTH_TRAINER_CONFIG
        "DEBUG_EARTH_PEON" -> EARTH_PEON_CONFIG
        else -> null
    }

    /**
     * Selects the next ready attack based on distance and tactical style.
     * Returns `null` if no attack is currently in range and off cooldown.
     */
    fun selectNextAttack(
        config: MultiAttackEnemyConfig,
        state: EnemyAttackRuntimeState,
        distanceToPlayer: Float
    ): EnemyAttackSpec? {
        if (state.globalPaceTimerSec > 0f) return null
        val ready = config.attacks.filter { atk ->
            state.isOffCooldown(atk.id) &&
                distanceToPlayer >= atk.minRange &&
                distanceToPlayer <= atk.maxRange
        }
        if (ready.isEmpty()) return null

        val chosen = when (config.tacticalStyle) {
            EnemyTacticalStyle.UNSTABLE_TRAINER -> {
                // Recklessly prioritize Rush at range; otherwise rotate through melee swings and slams.
                ready.firstOrNull { it.geometry == EnemyAttackGeometry.CHARGE_LINE }
                    ?: ready[state.rotationCursor % ready.size]
            }
            EnemyTacticalStyle.AGGRESSIVE_ROTATION -> {
                // Deliberate spacing: prefer Boulder Toss at distance; rotate Gauntlet Strike / Heavy Gauntlet up close.
                if (distanceToPlayer >= 125f) {
                    ready.firstOrNull { it.geometry == EnemyAttackGeometry.PROJECTILE }
                        ?: ready[state.rotationCursor % ready.size]
                } else {
                    ready[state.rotationCursor % ready.size]
                }
            }
        }
        state.rotationCursor = (state.rotationCursor + 1) % max(1, config.attacks.size)
        return chosen
    }

    /**
     * Evaluates hit detection for instant-release melee and ground-circle attacks.
     */
    fun doesInstantAttackHitPlayer(
        enemy: EnemyEntity,
        attack: EnemyAttackSpec,
        playerPos: Vec2,
        playerRadius: Float = 18f
    ): Boolean = when (attack.geometry) {
        EnemyAttackGeometry.MELEE_RECT -> CollisionSystem.intersectsOrientedRectCircle(
            origin = enemy.position,
            direction = enemy.facing.normalized(),
            reach = attack.reach,
            halfWidth = attack.width * 0.5f,
            circleCenter = playerPos,
            circleRadius = playerRadius
        )
        EnemyAttackGeometry.GROUND_CIRCLE -> {
            val center = enemy.position + enemy.facing.normalized() * attack.offset
            playerPos.distanceTo(center) <= attack.radius + playerRadius
        }
        EnemyAttackGeometry.CHARGE_LINE,
        EnemyAttackGeometry.PROJECTILE -> false
    }

    fun circleTelegraphCenter(enemy: EnemyEntity, attack: EnemyAttackSpec): Vec2 =
        enemy.position + enemy.facing.normalized() * attack.offset

    /**
     * Computes the desired displacement vector for an enemy during early wind-up tracking.
     * Returns [Vec2.Zero] when tracking movement does not apply on this tick.
     */
    fun computeWindUpTrackingDelta(
        enemyPos: Vec2,
        playerPos: Vec2,
        distToPlayer: Float,
        moveSpeed: Float,
        moveMult: Float,
        trackTimerSec: Float,
        dt: Float,
        attack: EnemyAttackSpec
    ): Vec2 {
        if (attack.windUpMoveFraction <= 0f || distToPlayer <= attack.windUpMinPlayerDist || distToPlayer <= 0.001f) {
            return Vec2.Zero
        }
        val trackDt = min(dt, trackTimerSec)
        val maxStep = moveSpeed * attack.windUpMoveFraction * moveMult * trackDt
        val clampedStep = min(maxStep, distToPlayer - attack.windUpMinPlayerDist)
        if (clampedStep <= 0f) return Vec2.Zero
        return (playerPos - enemyPos).normalized() * clampedStep
    }

    /**
     * Resolves HP clamping when a committed charge hits a wall, never dropping below
     * [MultiAttackEnemyConfig.selfWallMinHp]. Returns `(clampedHp, actualSelfDamage)`.
     */
    fun resolveChargeWallImpactHp(
        currentHp: Int,
        chargeSpec: EnemyAttackSpec,
        config: MultiAttackEnemyConfig
    ): Pair<Int, Int> {
        val clampedHp = max(config.selfWallMinHp, currentHp - chargeSpec.selfWallDamage)
        return clampedHp to max(0, currentHp - clampedHp)
    }

    /**
     * Creates the ground telegraph entity representing [attack]'s geometry.
     */
    fun createTelegraphEffect(
        effectId: Int,
        enemy: EnemyEntity,
        attack: EnemyAttackSpec
    ): GroundEffectEntity = when (attack.geometry) {
        EnemyAttackGeometry.MELEE_RECT,
        EnemyAttackGeometry.CHARGE_LINE -> GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.RECT_PREP,
            element = ElementType.EARTH,
            position = enemy.position,
            facing = enemy.facing.normalized(),
            radius = attack.reach,
            remainingSec = attack.windUpSec,
            totalSec = attack.windUpSec,
            damage = 0,
            fromPlayer = false,
            ownerEnemyId = enemy.id,
            length = attack.reach,
            width = attack.width
        )
        EnemyAttackGeometry.GROUND_CIRCLE -> GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.SPELL_TELEGRAPH,
            element = ElementType.EARTH,
            position = circleTelegraphCenter(enemy, attack),
            radius = attack.radius,
            remainingSec = attack.windUpSec,
            totalSec = attack.windUpSec,
            damage = 0,
            fromPlayer = false,
            ownerEnemyId = enemy.id
        )
        EnemyAttackGeometry.PROJECTILE -> GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.SPELL_TELEGRAPH,
            element = ElementType.EARTH,
            position = enemy.position + enemy.facing.normalized() * 24f,
            facing = enemy.facing.normalized(),
            radius = attack.projectileRadius,
            remainingSec = attack.windUpSec,
            totalSec = attack.windUpSec,
            damage = 0,
            fromPlayer = false,
            ownerEnemyId = enemy.id
        )
    }

    /**
     * Updates a telegraph [effect] to follow [enemy] during early tracking.
     * Returns [effect] unchanged if it does not belong to [enemy] or does not track.
     */
    fun updateTelegraphEffect(
        effect: GroundEffectEntity,
        enemy: EnemyEntity,
        attack: EnemyAttackSpec
    ): GroundEffectEntity {
        if (effect.ownerEnemyId != enemy.id) return effect
        return when {
            effect.kind == GroundEffectKind.RECT_PREP && !effect.fromPlayer ->
                effect.copy(position = enemy.position, facing = enemy.facing.normalized())
            effect.kind == GroundEffectKind.SPELL_TELEGRAPH && attack.geometry == EnemyAttackGeometry.GROUND_CIRCLE ->
                effect.copy(position = circleTelegraphCenter(enemy, attack))
            effect.kind == GroundEffectKind.SPELL_TELEGRAPH && attack.geometry == EnemyAttackGeometry.PROJECTILE ->
                effect.copy(
                    position = enemy.position + enemy.facing.normalized() * 24f,
                    facing = enemy.facing.normalized()
                )
            else -> effect
        }
    }
}
