package com.example.game.movement

import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2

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
     * Resolves axis-separated movement ([delta]) from [pos] for a circle of [radius],
     * allowing smooth wall sliding when one axis is blocked by an obstacle or void edge.
     */
    fun moveWithCollision(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>
    ): Vec2 {
        val tryX = Vec2(pos.x + delta.x, pos.y)
        val afterX = if (!isPointBlocked(tryX, radius, walkableRects, obstacles)) tryX else pos
        val tryY = Vec2(afterX.x, afterX.y + delta.y)
        return if (!isPointBlocked(tryY, radius, walkableRects, obstacles)) tryY else afterX
    }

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
        val samples = arrayOf(
            pos,
            Vec2(pos.x - radius, pos.y),
            Vec2(pos.x + radius, pos.y),
            Vec2(pos.x, pos.y - radius),
            Vec2(pos.x, pos.y + radius)
        )
        return samples.all { pt ->
            walkableRects.any { rect -> rect.contains(pt, margin = DEFAULT_WALKABLE_MARGIN) }
        }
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
}
