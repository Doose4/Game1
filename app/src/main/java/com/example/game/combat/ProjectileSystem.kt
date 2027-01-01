package com.example.game.combat

import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.ObstacleRect
import com.example.game.ProjectileEntity
import com.example.game.RoomRect
import com.example.game.TrainingCombat
import com.example.game.Vec2
import com.example.game.environment.EnvironmentProjectileHit
import com.example.game.movement.CollisionSystem
import kotlin.math.max
import kotlin.math.min

/**
 * Swept projectile movement and collision resolution for live combat projectiles.
 * Keeps swept hit fractions, obstacle padding, and removal ordering exact.
 */
object ProjectileSystem {

    fun computeSweptStep(
        p: ProjectileEntity,
        delta: Vec2,
        traveled: Float,
        obstacles: List<ObstacleRect>
    ): Pair<Vec2, Float?> {
        val clampedTraveled = min(traveled, max(0f, p.remainingDistance))
        val stepEnd = if (traveled > 1e-6f) {
            p.position + delta * (clampedTraveled / traveled)
        } else {
            p.position
        }
        val obsT = CollisionSystem.segmentObstacleHitFraction(
            start = p.position,
            end = stepEnd,
            obstacles = obstacles,
            padding = p.radius
        )
        return stepEnd to obsT
    }

    fun updateProjectiles(
        projectiles: MutableList<ProjectileEntity>,
        enemies: List<EnemyEntity>,
        playerPos: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        dt: Float,
        isPendingClear: () -> Boolean,
        flushPendingClear: () -> Unit,
        onHitEnemy: (
            index: Int,
            attackStatHundredths: Long,
            abilityPower: Double,
            attackElement: ElementType,
            attackingElementLevel: Int,
            effectiveness: Double,
            knockbackTargetUnits: Float,
            knockbackDirection: Vec2,
            events: MutableList<EngineEvent>
        ) -> Unit,
        onHitPlayer: (
            attackStatHundredths: Long,
            abilityPower: Double,
            attackingElementLevel: Int,
            knockbackUnits: Float,
            knockbackOrigin: Vec2,
            events: MutableList<EngineEvent>
        ) -> Unit,
        events: MutableList<EngineEvent>,
        findEnvironmentHit: ((start: Vec2, end: Vec2, radius: Float) -> EnvironmentProjectileHit?)? = null,
        onHitEnvironment: ((
            hit: EnvironmentProjectileHit,
            direction: Vec2,
            fromPlayer: Boolean,
            sourceElement: ElementType,
            knockbackUnits: Float,
            sourceEnemyId: Int?,
            events: MutableList<EngineEvent>
        ) -> Unit)? = null
    ) {
        val toRemove = mutableListOf<Int>()
        for (i in projectiles.indices) {
            if (isPendingClear()) break
            val p = projectiles[i]
            val delta = p.velocity * dt
            val traveled = delta.length()

            if (p.isNeutralTrainingProjectile) {
                val (stepEnd, obsT) = computeSweptStep(p, delta, traveled, obstacles)
                var bestEnemyIdx = -1
                var bestEnemyT = Float.MAX_VALUE
                for (ei in enemies.indices) {
                    val enemy = enemies[ei]
                    if (enemy.hp <= 0 || enemy.id in p.hitEnemyIds) continue
                    val hitT = CollisionSystem.segmentCircleHitFraction(
                        start = p.position,
                        end = stepEnd,
                        circleCenter = enemy.position,
                        circleRadius = enemy.radius + p.radius
                    )
                    if (hitT != null && hitT < bestEnemyT) {
                        bestEnemyT = hitT
                        bestEnemyIdx = ei
                    }
                }
                val envHit = findEnvironmentHit?.invoke(p.position, stepEnd, p.radius)
                val envT = envHit?.hitFraction
                if (envHit != null && envT != null &&
                    (obsT == null || envT <= obsT) &&
                    (bestEnemyIdx < 0 || envT < bestEnemyT)
                ) {
                    val projDir = if (traveled > 1e-4f) p.velocity.normalized() else Vec2(0f, -1f)
                    onHitEnvironment?.invoke(
                        envHit,
                        projDir,
                        true,
                        p.liveAttackElement,
                        p.knockbackTargetUnits,
                        null,
                        events
                    )
                    toRemove += i
                    continue
                }
                if (bestEnemyIdx >= 0 && (obsT == null || bestEnemyT <= obsT)) {
                    val projDir = if (traveled > 1e-4f) p.velocity.normalized() else Vec2(0f, -1f)
                    onHitEnemy(
                        bestEnemyIdx,
                        p.neutralAttackHundredths,
                        p.neutralAbilityPower,
                        p.liveAttackElement,
                        p.liveAttackElementLevel,
                        p.liveAttackEffectiveness,
                        p.knockbackTargetUnits,
                        projDir,
                        events
                    )
                    if (isPendingClear()) break
                    toRemove += i
                    continue
                }
                val blocked = CollisionSystem.isPointBlocked(stepEnd, 5f, walkableRects, obstacles)
                if (obsT != null || blocked || p.remainingDistance - traveled <= 0f) {
                    toRemove += i
                    continue
                }
                projectiles[i] = p.copy(
                    position = stepEnd,
                    remainingDistance = p.remainingDistance - traveled
                )
                continue
            }

            if (p.isEnemyTrainingProjectile) {
                val (stepEnd, obsT) = computeSweptStep(p, delta, traveled, obstacles)
                val playerHitT = CollisionSystem.segmentCircleHitFraction(
                    start = p.position,
                    end = stepEnd,
                    circleCenter = playerPos,
                    circleRadius = TrainingCombat.PLAYER_COLLISION_RADIUS + p.radius
                )
                val envHit = findEnvironmentHit?.invoke(p.position, stepEnd, p.radius)
                val envT = envHit?.hitFraction
                if (envHit != null && envT != null &&
                    (obsT == null || envT <= obsT) &&
                    (playerHitT == null || envT < playerHitT)
                ) {
                    val projDir = if (traveled > 1e-4f) p.velocity.normalized() else Vec2(0f, 1f)
                    onHitEnvironment?.invoke(
                        envHit,
                        projDir,
                        false,
                        p.liveAttackElement,
                        p.enemyProjectileKnockbackUnits,
                        p.sourceEnemyId,
                        events
                    )
                    toRemove += i
                    continue
                }
                if (playerHitT != null && (obsT == null || playerHitT <= obsT)) {
                    onHitPlayer(
                        p.neutralAttackHundredths,
                        p.neutralAbilityPower,
                        p.liveAttackElementLevel,
                        p.enemyProjectileKnockbackUnits,
                        p.enemyProjectileOrigin,
                        events
                    )
                    toRemove += i
                    continue
                }
                val blocked = CollisionSystem.isPointBlocked(stepEnd, 5f, walkableRects, obstacles)
                if (obsT != null || blocked || p.remainingDistance - traveled <= 0f) {
                    toRemove += i
                    continue
                }
                projectiles[i] = p.copy(
                    position = stepEnd,
                    remainingDistance = p.remainingDistance - traveled
                )
                continue
            }

            val nextPos = p.position + delta
            val blocked = CollisionSystem.isPointBlocked(nextPos, 5f, walkableRects, obstacles)
            if (blocked || p.remainingDistance - traveled <= 0f) {
                toRemove += i
                continue
            }
            projectiles[i] = p.copy(
                position = nextPos,
                remainingDistance = p.remainingDistance - traveled
            )
        }

        if (isPendingClear()) {
            flushPendingClear()
        } else {
            // toRemove is strictly ascending, so reverse iteration avoids sorting allocations.
            for (ri in toRemove.indices.reversed()) {
                val idx = toRemove[ri]
                if (idx in projectiles.indices) {
                    projectiles.removeAt(idx)
                }
            }
        }
    }
}
