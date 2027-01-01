package com.example.game.environment

import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem
import kotlin.math.abs
import kotlin.math.cos

/**
 * Focused helper owning terrain movement permissions, solid prop checks, cardinal push
 * snapping with joystick forgiveness, sustained contact delay (0.15s default), non-penetrating
 * sliding, and cooldown-gated blocked-push feedback.
 *
 * Walking pushes move boulders continuously at [EnvironmentConfig.pushSpeedFactor] (50%) and
 * never inflict impact damage.
 */
internal class EnvironmentPushing(
    private val config: EnvironmentConfig
) {
    private val cardinalCosThreshold: Float =
        cos(Math.toRadians(config.cardinalForgivenessAngleDeg.toDouble())).toFloat()
    private val blockedPushCooldownByBoulder: MutableMap<String, Float> = HashMap()

    // Authoritative single-source state for sustained contact pushing.
    private var contactBoulderId: String? = null
    private var contactPushDir: Vec2 = Vec2.Zero
    private var contactElapsedSec: Float = 0f
    private var pushEngaged: Boolean = false

    val activeContactSec: Float get() = contactElapsedSec
    val isPushEngaged: Boolean get() = pushEngaged

    fun reset() {
        blockedPushCooldownByBoulder.clear()
        clearContact()
    }

    fun clearContact() {
        contactBoulderId = null
        contactPushDir = Vec2.Zero
        contactElapsedSec = 0f
        pushEngaged = false
    }

    fun tickCooldowns(dt: Float) {
        if (dt <= 0f || blockedPushCooldownByBoulder.isEmpty()) return
        val iter = blockedPushCooldownByBoulder.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val rem = entry.value - dt
            if (rem <= 0f) iter.remove() else entry.setValue(rem)
        }
    }

    fun isTerrainPermitted(
        terrainRegions: List<TerrainRegion>,
        pos: Vec2,
        radius: Float,
        isPlayer: Boolean = false,
        isEnemy: Boolean = false,
        isBoulder: Boolean = false
    ): Boolean {
        if (terrainRegions.isEmpty()) return true
        val samples = arrayOf(
            pos,
            Vec2(pos.x - radius, pos.y),
            Vec2(pos.x + radius, pos.y),
            Vec2(pos.x, pos.y - radius),
            Vec2(pos.x, pos.y + radius)
        )
        for (region in terrainRegions) {
            val overlaps = samples.any { pt -> region.rect.contains(pt, margin = 0f) } ||
                circleOverlapsRect(pos, radius, region.rect)
            if (!overlaps) continue
            val perm = region.permission
            if (isPlayer && !perm.allowPlayer) return false
            if (isEnemy && !perm.allowEnemy) return false
            if (isBoulder && !perm.allowBoulder) return false
        }
        return true
    }

    fun isBlockedBySolidProp(
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        pos: Vec2,
        radius: Float,
        ignoreBoulderId: String? = null
    ): Boolean {
        for (b in boulders) {
            if (b.id == ignoreBoulderId) continue
            if (pos.distanceTo(b.position) < radius + b.collisionRadius - 0.01f) return true
        }
        for (br in breakables) {
            if (br.destroyed) continue
            if (pos.distanceTo(br.position) < radius + br.collisionRadius - 0.01f) return true
        }
        return false
    }

    fun snapCardinalPushDirection(input: Vec2): Vec2? {
        val len = input.length()
        if (len <= 0.05f) return null
        val nx = input.x / len
        val ny = input.y / len
        return when {
            abs(nx) >= abs(ny) && abs(nx) + 1e-4f >= cardinalCosThreshold ->
                Vec2(if (nx >= 0f) 1f else -1f, 0f)
            abs(ny) > abs(nx) && abs(ny) + 1e-4f >= cardinalCosThreshold ->
                Vec2(0f, if (ny >= 0f) 1f else -1f)
            else -> null
        }
    }

    fun movePlayer(
        playerPos: Vec2,
        playerRadius: Float,
        moveInput: Vec2,
        baseSpeed: Float,
        dt: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: MutableList<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        enemies: List<EnemyEntity>,
        events: MutableList<EngineEvent>
    ): Vec2 {
        val fullDelta = moveInput * (baseSpeed * dt)
        val pushDir = snapCardinalPushDirection(moveInput)
        val contactedIdx = findContactedBoulderIndex(
            boulders = boulders,
            playerPos = playerPos,
            candidatePos = playerPos + fullDelta,
            playerRadius = playerRadius
        )

        if (contactedIdx < 0) {
            clearContact()
            return resolveSolidMove(
                pos = playerPos,
                radius = playerRadius,
                delta = fullDelta,
                walkableRects = walkableRects,
                obstacles = obstacles,
                terrainRegions = terrainRegions,
                boulders = boulders,
                breakables = breakables,
                isPlayer = true
            )
        }

        val boulder = boulders[contactedIdx]
        if (boulder.activeLaunch != null) {
            clearContact()
            return resolveSolidMove(
                playerPos, playerRadius, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables, isPlayer = true
            )
        }

        // Diagonal input outside forgiveness cone prevents penetration and diagonal pushing.
        if (pushDir == null) {
            clearContact()
            emitBlockedPushFeedback(boulder, events)
            return resolveSolidMove(
                playerPos, playerRadius, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables, isPlayer = true
            )
        }

        // Require active movement directed toward the contacted boulder.
        val toBoulder = (boulder.position - playerPos)
        val toBoulderLen = toBoulder.length()
        val towardDot = if (toBoulderLen > 0.001f) {
            (pushDir.x * toBoulder.x + pushDir.y * toBoulder.y) / toBoulderLen
        } else {
            1f
        }
        if (towardDot <= 0.30f) {
            clearContact()
            return resolveSolidMove(
                playerPos, playerRadius, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables, isPlayer = true
            )
        }

        // Enforce sustained contact delay before pushing starts; never repeat while pushing continues.
        if (contactBoulderId == boulder.id &&
            contactPushDir.x == pushDir.x &&
            contactPushDir.y == pushDir.y
        ) {
            contactElapsedSec += dt
        } else {
            contactBoulderId = boulder.id
            contactPushDir = pushDir
            contactElapsedSec = dt
            pushEngaged = false
        }
        if (!pushEngaged && contactElapsedSec + 1e-5f < config.pushContactDelaySec) {
            return resolveNonPenetratingSlide(
                playerPos, playerRadius, pushDir, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables
            )
        }
        pushEngaged = true

        val pushStepDist = baseSpeed * config.pushSpeedFactor * dt
        val pushDelta = pushDir * pushStepDist
        val nextBoulderPos = boulder.position + pushDelta

        val boulderBlocked =
            CollisionSystem.isPointBlocked(nextBoulderPos, boulder.collisionRadius, walkableRects, obstacles) ||
                !isTerrainPermitted(terrainRegions, nextBoulderPos, boulder.collisionRadius, isBoulder = true) ||
                isBlockedBySolidProp(boulders, breakables, nextBoulderPos, boulder.collisionRadius, ignoreBoulderId = boulder.id) ||
                enemies.any { e ->
                    e.hp > 0 && nextBoulderPos.distanceTo(e.position) < boulder.collisionRadius + e.radius - 0.01f
                }

        val nextPlayerPos = playerPos + pushDelta
        val playerBlocked =
            CollisionSystem.isPointBlocked(nextPlayerPos, playerRadius, walkableRects, obstacles) ||
                !isTerrainPermitted(terrainRegions, nextPlayerPos, playerRadius, isPlayer = true) ||
                isBlockedBySolidProp(boulders, breakables, nextPlayerPos, playerRadius, ignoreBoulderId = boulder.id)

        if (boulderBlocked || playerBlocked) {
            emitBlockedPushFeedback(boulder, events)
            return resolveNonPenetratingSlide(
                playerPos, playerRadius, pushDir, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables
            )
        }

        boulders[contactedIdx] = boulder.copy(position = nextBoulderPos)
        val dist = nextPlayerPos.distanceTo(nextBoulderPos)
        val minDist = playerRadius + boulder.collisionRadius
        return if (dist < minDist) nextBoulderPos - pushDir * minDist else nextPlayerPos
    }

    fun moveEnemy(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>
    ): Vec2 = resolveSolidMove(
        pos, radius, delta, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer = false
    )

    fun moveEnemyDetailed(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        preferredDirection: Vec2
    ): CollisionSystem.CollisionMoveResult {
        val tryX = Vec2(pos.x + delta.x, pos.y)
        val hitX = delta.x != 0f && isPointBlocked(
            tryX, radius, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer = false
        )
        val afterX = if (!hitX) tryX else pos
        val tryY = Vec2(afterX.x, afterX.y + delta.y)
        val hitY = delta.y != 0f && isPointBlocked(
            tryY, radius, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer = false
        )
        val finalPos = if (!hitY) tryY else afterX
        val normal = when {
            hitX && hitY -> {
                if (abs(preferredDirection.x) >= abs(preferredDirection.y)) {
                    Vec2(if (delta.x > 0f) -1f else 1f, 0f)
                } else {
                    Vec2(0f, if (delta.y > 0f) -1f else 1f)
                }
            }
            hitX -> Vec2(if (delta.x > 0f) -1f else 1f, 0f)
            hitY -> Vec2(0f, if (delta.y > 0f) -1f else 1f)
            else -> Vec2.Zero
        }
        return CollisionSystem.CollisionMoveResult(finalPos, hitX, hitY, normal)
    }

    private fun resolveSolidMove(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        isPlayer: Boolean
    ): Vec2 {
        val tryX = Vec2(pos.x + delta.x, pos.y)
        val hitX = delta.x != 0f && isPointBlocked(
            tryX, radius, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer
        )
        val afterX = if (!hitX) tryX else pos
        val tryY = Vec2(afterX.x, afterX.y + delta.y)
        val hitY = delta.y != 0f && isPointBlocked(
            tryY, radius, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer
        )
        return if (!hitY) tryY else afterX
    }

    private fun resolveNonPenetratingSlide(
        playerPos: Vec2,
        playerRadius: Float,
        pushDir: Vec2,
        fullDelta: Vec2,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>
    ): Vec2 {
        val tangent = Vec2(-pushDir.y, pushDir.x)
        val proj = fullDelta.x * tangent.x + fullDelta.y * tangent.y
        if (abs(proj) <= 0.001f) return playerPos
        val candidate = playerPos + tangent * proj
        return if (isPointBlocked(
                candidate, playerRadius, walkableRects, obstacles, terrainRegions, boulders, breakables, isPlayer = true
            )
        ) {
            playerPos
        } else {
            candidate
        }
    }

    private fun isPointBlocked(
        pos: Vec2,
        radius: Float,
        walkableRects: List<RoomRect>,
        obstacles: List<ObstacleRect>,
        terrainRegions: List<TerrainRegion>,
        boulders: List<MovableBoulderState>,
        breakables: List<BreakableObjectState>,
        isPlayer: Boolean
    ): Boolean = CollisionSystem.isPointBlocked(pos, radius, walkableRects, obstacles) ||
        !isTerrainPermitted(terrainRegions, pos, radius, isPlayer = isPlayer, isEnemy = !isPlayer) ||
        isBlockedBySolidProp(boulders, breakables, pos, radius)

    private fun findContactedBoulderIndex(
        boulders: List<MovableBoulderState>,
        playerPos: Vec2,
        candidatePos: Vec2,
        playerRadius: Float
    ): Int {
        for (i in boulders.indices) {
            val b = boulders[i]
            val minDist = playerRadius + b.collisionRadius
            if (candidatePos.distanceTo(b.position) < minDist - 0.01f) {
                val currDist = playerPos.distanceTo(b.position)
                if (candidatePos.distanceTo(b.position) < currDist || currDist <= minDist + 1.5f) {
                    return i
                }
            }
        }
        return -1
    }

    private fun emitBlockedPushFeedback(
        boulder: MovableBoulderState,
        events: MutableList<EngineEvent>
    ) {
        val activeCd = blockedPushCooldownByBoulder[boulder.id] ?: 0f
        if (activeCd > 0f) return
        blockedPushCooldownByBoulder[boulder.id] = config.blockedPushFeedbackCooldownSec
        events += EngineEvent.EnvironmentalFeedback(
            objectId = boulder.id,
            kind = EnvironmentalFeedbackKind.BLOCKED_PUSH,
            position = boulder.position,
            shakeIntensity = config.blockedPushShakeIntensity,
            playSound = true
        )
    }

    private fun circleOverlapsRect(center: Vec2, radius: Float, rect: RoomRect): Boolean {
        val closestX = center.x.coerceIn(rect.x, rect.x + rect.width)
        val closestY = center.y.coerceIn(rect.y, rect.y + rect.height)
        val dx = center.x - closestX
        val dy = center.y - closestY
        return dx * dx + dy * dy < radius * radius
    }
}
