package com.example.game.movement

import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import kotlin.math.sqrt

/**
 * Pure-Kotlin 2D collision and walkable-bounds geometry system.
 *
 * Operates exclusively on primitive world dimensions, [RoomRect], [ObstacleRect], and [Vec2],
 * keeping collision logic completely independent of Android, Jetpack Compose, and ZoneDefinition.
 */
object CollisionSystem {

    const val DEFAULT_WALKABLE_MARGIN: Float = 4f
    const val DEFAULT_CLAMP_MARGIN: Float = 26f
    private const val CLAMP_PROBE_RADIUS: Float = 8f

    /**
     * Detailed result of axis-separated circle movement including solid surface contact info.
     */
    data class CollisionMoveResult(
        val position: Vec2,
        val hitX: Boolean,
        val hitY: Boolean,
        val wallNormal: Vec2
    ) {
        val hitAny: Boolean get() = hitX || hitY
    }

    /**
     * Resolves axis-separated movement ([delta]) from [pos] for a circle of [radius],
     * allowing smooth wall sliding when one axis is blocked by an obstacle or void edge,
     * and reporting the struck surface normal when contact occurs.
     */
    fun moveWithCollisionDetailed(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        preferredDirection: Vec2 = delta
    ): CollisionMoveResult {
        val tryX = Vec2(pos.x + delta.x, pos.y)
        val hitX = delta.x != 0f && isPointBlocked(tryX, radius, walkableRects, obstacles)
        val afterX = if (!hitX) tryX else pos
        val tryY = Vec2(afterX.x, afterX.y + delta.y)
        val hitY = delta.y != 0f && isPointBlocked(tryY, radius, walkableRects, obstacles)
        val finalPos = if (!hitY) tryY else afterX
        val normal = when {
            hitX && hitY -> {
                if (kotlin.math.abs(preferredDirection.x) >= kotlin.math.abs(preferredDirection.y)) {
                    Vec2(if (delta.x > 0f) -1f else 1f, 0f)
                } else {
                    Vec2(0f, if (delta.y > 0f) -1f else 1f)
                }
            }
            hitX -> Vec2(if (delta.x > 0f) -1f else 1f, 0f)
            hitY -> Vec2(0f, if (delta.y > 0f) -1f else 1f)
            else -> Vec2.Zero
        }
        return CollisionMoveResult(
            position = finalPos,
            hitX = hitX,
            hitY = hitY,
            wallNormal = normal
        )
    }

    /**
     * Resolves axis-separated movement ([delta]) from [pos] for a circle of [radius],
     * allowing smooth wall sliding when one axis is blocked by an obstacle or void edge.
     */
    fun moveWithCollision(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>
    ): Vec2 = moveWithCollisionDetailed(pos, radius, delta, walkableRects, obstacles).position

    /**
     * Clamps [pos] into the world bounds and nearest [RoomRect] inside [walkableRects].
     */
    fun clampToZoneShape(
        pos: Vec2,
        worldWidth: Float,
        worldHeight: Float,
        walkableRects: List<RoomRect>,
        margin: Float = DEFAULT_CLAMP_MARGIN
    ): Vec2 {
        val clamped = Vec2(
            pos.x.coerceIn(margin, worldWidth - margin),
            pos.y.coerceIn(margin, worldHeight - margin)
        )
        if (isPointInsideWalkableShape(clamped, CLAMP_PROBE_RADIUS, walkableRects)) return clamped
        val rect = walkableRects.minByOrNull { r ->
            val cx = clamped.x.coerceIn(r.x + margin, r.x + r.width - margin)
            val cy = clamped.y.coerceIn(r.y + margin, r.y + r.height - margin)
            clamped.distanceTo(Vec2(cx, cy))
        } ?: return clamped
        return Vec2(
            clamped.x.coerceIn(rect.x + margin, rect.x + rect.width - margin),
            clamped.y.coerceIn(rect.y + margin, rect.y + rect.height - margin)
        )
    }

    /**
     * Returns true when [pos] plus its 4 cardinal perimeter samples at [radius] all lie
     * within the union of [walkableRects] (inset by [DEFAULT_WALKABLE_MARGIN]).
     */
    fun isPointInsideWalkableShape(
        pos: Vec2,
        radius: Float,
        walkableRects: List<RoomRect>
    ): Boolean {
        val x = pos.x
        val y = pos.y
        return isSampleInsideWalkable(x, y, walkableRects) &&
            isSampleInsideWalkable(x - radius, y, walkableRects) &&
            isSampleInsideWalkable(x + radius, y, walkableRects) &&
            isSampleInsideWalkable(x, y - radius, walkableRects) &&
            isSampleInsideWalkable(x, y + radius, walkableRects)
    }

    private fun isSampleInsideWalkable(
        x: Float,
        y: Float,
        walkableRects: List<RoomRect>
    ): Boolean {
        val margin = DEFAULT_WALKABLE_MARGIN
        for (i in walkableRects.indices) {
            val rect = walkableRects[i]
            if (x >= rect.x + margin &&
                x <= rect.x + rect.width - margin &&
                y >= rect.y + margin &&
                y <= rect.y + rect.height - margin
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Returns true if a circle centered at [pos] with [radius] leaves the walkable floor
     * shape or overlaps any AABB in [obstacles].
     */
    fun isPointBlocked(
        pos: Vec2,
        radius: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>
    ): Boolean {
        if (!isPointInsideWalkableShape(pos, radius, walkableRects)) return true
        for (obs in obstacles) {
            val closestX = pos.x.coerceIn(obs.x, obs.x + obs.width)
            val closestY = pos.y.coerceIn(obs.y, obs.y + obs.height)
            val dx = pos.x - closestX
            val dy = pos.y - closestY
            if (dx * dx + dy * dy < radius * radius) return true
        }
        return false
    }

    /**
     * Searches expanding rings around [pos] for the nearest walkable, unobstructed point
     * for a circle of [radius]. Returns [pos] if it is already unblocked or if no free spot
     * exists within [maxSearchRadius].
     */
    fun findNearestUnblockedPosition(
        pos: Vec2,
        radius: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        maxSearchRadius: Float = 180f,
        stepSize: Float = 12f,
        angleSamples: Int = 16
    ): Vec2 {
        if (!isPointBlocked(pos, radius, walkableRects, obstacles)) return pos
        var ring = stepSize
        val angleStep = (Math.PI * 2.0) / angleSamples
        while (ring <= maxSearchRadius) {
            for (i in 0 until angleSamples) {
                val a = angleStep * i
                val candidate = Vec2(
                    pos.x + (kotlin.math.cos(a) * ring).toFloat(),
                    pos.y + (kotlin.math.sin(a) * ring).toFloat()
                )
                if (!isPointBlocked(candidate, radius, walkableRects, obstacles)) {
                    return candidate
                }
            }
            ring += stepSize
        }
        return pos
    }

    /**
     * Returns true when a circle centered at [pos] with [radius] overlaps [rect].
     */
    fun circleIntersectsRect(
        pos: Vec2,
        radius: Float,
        rect: RoomRect
    ): Boolean {
        val closestX = pos.x.coerceIn(rect.x, rect.x + rect.width)
        val closestY = pos.y.coerceIn(rect.y, rect.y + rect.height)
        val dx = pos.x - closestX
        val dy = pos.y - closestY
        return dx * dx + dy * dy < radius * radius
    }

    /**
     * Returns true when a circle at [circleCenter] with [circleRadius] overlaps an
     * oriented rectangle starting at [origin] extending [reach] units along [direction]
     * with lateral half-width [halfWidth]. Inclusive on edges.
     */
    fun intersectsOrientedRectCircle(
        origin: Vec2,
        direction: Vec2,
        reach: Float,
        halfWidth: Float,
        circleCenter: Vec2,
        circleRadius: Float
    ): Boolean {
        if (reach <= 0f || halfWidth < 0f || circleRadius < 0f) return false
        val dir = direction.normalized()
        val perp = Vec2(-dir.y, dir.x)
        val relX = circleCenter.x - origin.x
        val relY = circleCenter.y - origin.y
        val localForward = relX * dir.x + relY * dir.y
        val localSide = relX * perp.x + relY * perp.y
        val clampedForward = localForward.coerceIn(0f, reach)
        val clampedSide = localSide.coerceIn(-halfWidth, halfWidth)
        val dx = localForward - clampedForward
        val dy = localSide - clampedSide
        return dx * dx + dy * dy <= circleRadius * circleRadius
    }

    /**
     * Returns the earliest fraction `t` in `[0f, 1f]` where segment `[start, end]`
     * intersects a circle at [circleCenter] with [circleRadius], or `null` if no hit.
     */
    fun segmentCircleHitFraction(
        start: Vec2,
        end: Vec2,
        circleCenter: Vec2,
        circleRadius: Float
    ): Float? {
        if (circleRadius < 0f) return null
        val fx = start.x - circleCenter.x
        val fy = start.y - circleCenter.y
        val rSq = circleRadius * circleRadius
        if (fx * fx + fy * fy <= rSq) return 0f
        val dx = end.x - start.x
        val dy = end.y - start.y
        val a = dx * dx + dy * dy
        if (a <= 1e-8f) return null
        val b = 2f * (fx * dx + fy * dy)
        val c = fx * fx + fy * fy - rSq
        val disc = b * b - 4f * a * c
        if (disc < 0f) return null
        val sqrtDisc = sqrt(disc)
        val t1 = (-b - sqrtDisc) / (2f * a)
        if (t1 in 0f..1f) return t1
        val t2 = (-b + sqrtDisc) / (2f * a)
        return if (t2 in 0f..1f) t2 else null
    }

    /**
     * Returns the earliest fraction `t` in `[0f, 1f]` where segment `[start, end]`
     * intersects any AABB in [obstacles] (optionally expanded by [padding]), or `null`.
     */
    fun segmentObstacleHitFraction(
        start: Vec2,
        end: Vec2,
        obstacles: List<ObstacleRect>,
        padding: Float = 0f
    ): Float? {
        var best: Float? = null
        val dx = end.x - start.x
        val dy = end.y - start.y
        for (obs in obstacles) {
            val minX = obs.x - padding
            val maxX = obs.x + obs.width + padding
            val minY = obs.y - padding
            val maxY = obs.y + obs.height + padding
            var tMin = 0f
            var tMax = 1f

            if (dx == 0f) {
                if (start.x < minX || start.x > maxX) continue
            } else {
                val invDx = 1f / dx
                var tx1 = (minX - start.x) * invDx
                var tx2 = (maxX - start.x) * invDx
                if (tx1 > tx2) {
                    val tmp = tx1
                    tx1 = tx2
                    tx2 = tmp
                }
                tMin = maxOf(tMin, tx1)
                tMax = minOf(tMax, tx2)
                if (tMin > tMax) continue
            }

            if (dy == 0f) {
                if (start.y < minY || start.y > maxY) continue
            } else {
                val invDy = 1f / dy
                var ty1 = (minY - start.y) * invDy
                var ty2 = (maxY - start.y) * invDy
                if (ty1 > ty2) {
                    val tmp = ty1
                    ty1 = ty2
                    ty2 = tmp
                }
                tMin = maxOf(tMin, ty1)
                tMax = minOf(tMax, ty2)
                if (tMin > tMax) continue
            }

            if (best == null || tMin < best) {
                best = tMin
            }
        }
        return best
    }

    fun segmentIntersectsObstacle(
        start: Vec2,
        end: Vec2,
        obstacles: List<ObstacleRect>,
        padding: Float = 0f
    ): Boolean = segmentObstacleHitFraction(start, end, obstacles, padding) != null
}
