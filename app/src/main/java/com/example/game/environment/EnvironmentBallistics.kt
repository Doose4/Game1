package com.example.game.environment

import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem

/**
 * Focused helper for swept launched-boulder movement, exact analytical frame-rate-independent
 * collision speed along the quadratic ease-out curve, one-hit-per-launch enforcement,
 * size-category penetration rules, breakable smashing, and projectile hit detection.
 */
internal class EnvironmentBallistics(
    private val config: EnvironmentConfig,
    private val pushing: EnvironmentPushing
) {
    private val sweptCandidates = mutableListOf<SweptCandidate>()
    fun updateLaunchedBoulders(
        dt: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: MutableList<MovableBoulderState>,
        breakables: MutableList<BreakableObjectState>,
        playerPos: Vec2,
        playerRadius: Float,
        playerSize: SizeCategory,
        enemies: List<EnemyEntity>,
        callbacks: EnvironmentSystem.CombatImpactCallbacks,
        onDestroyBreakable: (index: Int, byPlayer: Boolean, events: MutableList<EngineEvent>) -> Unit,
        events: MutableList<EngineEvent>,
        onBoulderMoved: ((String) -> Unit)? = null
    ) {
        if (boulders.isEmpty() || dt <= 0f) return
        for (bi in boulders.indices) {
            val initialBoulder = boulders[bi]
            if (initialBoulder.isSettled) {
                if (initialBoulder.activeLaunch != null) {
                    boulders[bi] = initialBoulder.copy(activeLaunch = null)
                }
                continue
            }
            val launch = initialBoulder.activeLaunch ?: continue
            val (nextLaunchBase, startDist, stepLen) = launch.advance(dt)
            if (stepLen <= 0f) {
                boulders[bi] = initialBoulder.copy(
                    activeLaunch = if (nextLaunchBase.isComplete) null else nextLaunchBase
                )
                continue
            }

            val startPos = initialBoulder.position
            val fullEnd = startPos + launch.direction * stepLen

            var stopFraction = CollisionSystem.segmentObstacleHitFraction(
                start = startPos,
                end = fullEnd,
                obstacles = obstacles,
                padding = initialBoulder.collisionRadius
            )
            val envStopT = findStopFraction(
                boulder = initialBoulder,
                boulders = boulders,
                start = startPos,
                end = fullEnd,
                walkableRects = walkableRects,
                obstacles = obstacles,
                terrainRegions = terrainRegions
            )
            if (envStopT != null && (stopFraction == null || envStopT < stopFraction)) {
                stopFraction = envStopT
            }

            val maxT = stopFraction ?: 1f
            sweptCandidates.clear()
            val candidates = sweptCandidates
            val hitCreatureKeys = launch.hitCreatureKeys.toMutableSet()
            val hitBreakableIds = launch.hitBreakableIds.toMutableSet()

            for (bri in breakables.indices) {
                val br = breakables[bri]
                if (br.destroyed || br.id in hitBreakableIds) continue
                val t = CollisionSystem.segmentCircleHitFraction(
                    start = startPos,
                    end = fullEnd,
                    circleCenter = br.position,
                    circleRadius = initialBoulder.collisionRadius + br.collisionRadius
                ) ?: continue
                if (t <= maxT) {
                    candidates += SweptCandidate(t, CandidateKind.BREAKABLE, bri, br.id)
                }
            }

            val playerKey = EnvironmentSystem.PLAYER_CREATURE_KEY
            if (playerKey !in hitCreatureKeys) {
                val toPlayer = playerPos - startPos
                val dot = toPlayer.x * launch.direction.x + toPlayer.y * launch.direction.y
                if (launch.sourceEntityKey != playerKey || dot > 0.01f) {
                    val t = CollisionSystem.segmentCircleHitFraction(
                        start = startPos,
                        end = fullEnd,
                        circleCenter = playerPos,
                        circleRadius = initialBoulder.collisionRadius + playerRadius
                    )
                    if (t != null && t <= maxT) {
                        candidates += SweptCandidate(t, CandidateKind.PLAYER, -1, playerKey, playerSize)
                    }
                }
            }

            for (ei in enemies.indices) {
                val enemy = enemies[ei]
                val key = "ENEMY_${enemy.id}"
                if (key in hitCreatureKeys) continue
                val toEnemy = enemy.position - startPos
                val dot = toEnemy.x * launch.direction.x + toEnemy.y * launch.direction.y
                if (launch.sourceEntityKey == key && dot <= 0.01f) continue
                val t = CollisionSystem.segmentCircleHitFraction(
                    start = startPos,
                    end = fullEnd,
                    circleCenter = enemy.position,
                    circleRadius = initialBoulder.collisionRadius + enemy.radius
                ) ?: continue
                if (t <= maxT) {
                    candidates += SweptCandidate(t, CandidateKind.ENEMY, ei, key, enemy.sizeCategory)
                }
            }

            candidates.sortBy { it.t }

            var stoppedBySolid = stopFraction != null
            var effectiveStopT = maxT
            for (candidate in candidates) {
                if (candidate.t > effectiveStopT) break
                val dHit = startDist + candidate.t * stepLen
                val impactSpeed = config.computeEaseOutSpeedAtDistance(
                    totalDistance = launch.totalDistance,
                    durationSec = launch.durationSec,
                    traveledDistance = dHit
                )
                val damage = config.impactDamageForSpeed(impactSpeed)

                when (candidate.kind) {
                    CandidateKind.BREAKABLE -> {
                        if (candidate.key !in hitBreakableIds) {
                            hitBreakableIds += candidate.key
                            onDestroyBreakable(candidate.index, !launch.fromEnemy, events)
                        }
                    }
                    CandidateKind.PLAYER -> {
                        hitCreatureKeys += candidate.key
                        callbacks.onBoulderHitPlayer(
                            boulderId = initialBoulder.id,
                            damage = damage,
                            impactSpeed = impactSpeed,
                            sourceElement = launch.sourceElement,
                            fromEnemy = launch.fromEnemy,
                            events = events
                        )
                        if (callbacks.isPlayerAlive() && playerSize.ordinal >= initialBoulder.sizeCategory.ordinal) {
                            stoppedBySolid = true
                            effectiveStopT = candidate.t
                            break
                        }
                    }
                    CandidateKind.ENEMY -> {
                        val enemy = enemies[candidate.index]
                        if (enemy.hp > 0) {
                            hitCreatureKeys += candidate.key
                            callbacks.onBoulderHitEnemy(
                                enemyIndex = candidate.index,
                                enemy = enemy,
                                boulderId = initialBoulder.id,
                                damage = damage,
                                impactSpeed = impactSpeed,
                                sourceElement = launch.sourceElement,
                                fromEnemy = launch.fromEnemy,
                                sourceEnemyId = launch.sourceEnemyId,
                                events = events
                            )
                            val survived = enemies[candidate.index].hp > 0
                            if (survived && candidate.sizeCategory.ordinal >= initialBoulder.sizeCategory.ordinal) {
                                stoppedBySolid = true
                                effectiveStopT = candidate.t
                                break
                            }
                        }
                    }
                }
            }

            val movedDist = stepLen * effectiveStopT
            val finalPos = startPos + launch.direction * movedDist
            if (movedDist > 0.001f) {
                onBoulderMoved?.invoke(initialBoulder.id)
            }
            val updatedLaunch = if (stoppedBySolid || nextLaunchBase.isComplete) {
                null
            } else {
                nextLaunchBase.copy(
                    hitCreatureKeys = hitCreatureKeys,
                    hitBreakableIds = hitBreakableIds
                )
            }
            boulders[bi] = initialBoulder.copy(position = finalPos, activeLaunch = updatedLaunch)
            if (stoppedBySolid) {
                events += EngineEvent.EnvironmentalFeedback(
                    objectId = initialBoulder.id,
                    kind = EnvironmentalFeedbackKind.BOULDER_STOPPED,
                    position = finalPos,
                    shakeIntensity = 2.0f,
                    playSound = true
                )
            }
        }
    }

    fun findClosestProjectileHit(
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        start: Vec2,
        end: Vec2,
        projectileRadius: Float
    ): EnvironmentProjectileHit? {
        var best: EnvironmentProjectileHit? = null
        for (br in breakables) {
            if (br.destroyed) continue
            val t = CollisionSystem.segmentCircleHitFraction(
                start = start,
                end = end,
                circleCenter = br.position,
                circleRadius = br.collisionRadius + projectileRadius
            ) ?: continue
            if (best == null || t < best.hitFraction) {
                best = EnvironmentProjectileHit(br.kind, br.id, t)
            }
        }
        for (b in boulders) {
            val t = CollisionSystem.segmentCircleHitFraction(
                start = start,
                end = end,
                circleCenter = b.position,
                circleRadius = b.collisionRadius + projectileRadius
            ) ?: continue
            if (best == null || t < best.hitFraction) {
                best = EnvironmentProjectileHit(EnvironmentalObjectKind.MOVABLE_BOULDER, b.id, t)
            }
        }
        return best
    }

    private fun findStopFraction(
        boulder: MovableBoulderState,
        boulders: List<MovableBoulderState>,
        start: Vec2,
        end: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>
    ): Float? {
        var bestT: Float? = null
        for (other in boulders) {
            if (other.id == boulder.id) continue
            val t = CollisionSystem.segmentCircleHitFraction(
                start = start,
                end = end,
                circleCenter = other.position,
                circleRadius = boulder.collisionRadius + other.collisionRadius
            ) ?: continue
            if (bestT == null || t < bestT) bestT = t
        }
        val samples = 8
        for (s in 1..samples) {
            val t = s.toFloat() / samples.toFloat()
            if (bestT != null && t >= bestT) break
            val pt = start + (end - start) * t
            val blocked = CollisionSystem.isPointBlocked(pt, boulder.collisionRadius, walkableRects, obstacles) ||
                !pushing.isTerrainPermitted(terrainRegions, pt, boulder.collisionRadius, isBoulder = true)
            if (blocked) {
                var lo = (s - 1).toFloat() / samples.toFloat()
                var hi = t
                repeat(10) {
                    val mid = (lo + hi) * 0.5f
                    val midPt = start + (end - start) * mid
                    val midBlocked = CollisionSystem.isPointBlocked(
                        midPt, boulder.collisionRadius, walkableRects, obstacles
                    ) || !pushing.isTerrainPermitted(terrainRegions, midPt, boulder.collisionRadius, isBoulder = true)
                    if (midBlocked) hi = mid else lo = mid
                }
                if (bestT == null || lo < bestT) bestT = lo
                break
            }
        }
        return bestT
    }

    private enum class CandidateKind { BREAKABLE, PLAYER, ENEMY }

    private data class SweptCandidate(
        val t: Float,
        val kind: CandidateKind,
        val index: Int,
        val key: String,
        val sizeCategory: SizeCategory = SizeCategory.SMALL
    )
}
