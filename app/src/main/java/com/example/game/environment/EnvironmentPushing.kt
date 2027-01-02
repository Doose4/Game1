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
 * snapping with joystick forgiveness, sustained contact delay (0.15s default), analog
 * magnitude scaling with smooth 0.15s acceleration ramp, non-penetrating sliding, and
 * cooldown-gated blocked-push feedback.
 *
 * Walking pushes move boulders continuously up to [EnvironmentConfig.pushSpeedFactor] (35%)
 * and never inflict impact damage.
 */
internal class EnvironmentPushing(
    private val config: EnvironmentConfig
) {
    private val cardinalCosThreshold: Float =
        cos(Math.toRadians(config.cardinalForgivenessAngleDeg.toDouble())).toFloat()
    private val blockedPushCooldownByBoulder: MutableMap<String, Float> = HashMap()

    // Authoritative single-source state for sustained contact pushing and acceleration ramp.
    private var contactBoulderId: String? = null
    private var contactPushDir: Vec2 = Vec2.Zero
    private var contactElapsedSec: Float = 0f
    private var pushEngaged: Boolean = false
    private var pushAccelElapsedSec: Float = 0f

    val activeContactSec: Float get() = contactElapsedSec
    val activePushAccelSec: Float get() = pushAccelElapsedSec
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
        pushAccelElapsedSec = 0f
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
        val px = pos.x
        val py = pos.y
        val leftX = px - radius
        val rightX = px + radius
        val topY = py - radius
        val bottomY = py + radius
        for (i in terrainRegions.indices) {
            val region = terrainRegions[i]
            val perm = region.permission
            val blocksQueriedMover = (isPlayer && !perm.allowPlayer) ||
                (isEnemy && !perm.allowEnemy) ||
                (isBoulder && !perm.allowBoulder)
            if (!blocksQueriedMover) continue
            val r = region.rect
            val rxMax = r.x + r.width
            val ryMax = r.y + r.height
            val overlaps =
                (px >= r.x && px <= rxMax && py >= r.y && py <= ryMax) ||
                    (leftX >= r.x && leftX <= rxMax && py >= r.y && py <= ryMax) ||
                    (rightX >= r.x && rightX <= rxMax && py >= r.y && py <= ryMax) ||
                    (px >= r.x && px <= rxMax && topY >= r.y && topY <= ryMax) ||
                    (px >= r.x && px <= rxMax && bottomY >= r.y && bottomY <= ryMax) ||
                    circleOverlapsRect(px, py, radius, r)
            if (overlaps) return false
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
        events: MutableList<EngineEvent>,
        onBoulderMoved: ((String) -> Unit)? = null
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
        if (boulder.isSettled || boulder.activeLaunch != null) {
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
        val sameContact = contactBoulderId == boulder.id &&
            contactPushDir.x == pushDir.x &&
            contactPushDir.y == pushDir.y
        val wasEngaged = sameContact && pushEngaged
        if (sameContact) {
            contactElapsedSec += dt
        } else {
            contactBoulderId = boulder.id
            contactPushDir = pushDir
            contactElapsedSec = dt
            pushEngaged = false
            pushAccelElapsedSec = 0f
        }
        if (!pushEngaged && contactElapsedSec + 1e-5f < config.pushContactDelaySec) {
            return resolveNonPenetratingSlide(
                playerPos, playerRadius, pushDir, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables
            )
        }
        pushEngaged = true

        // Integrate linear ramp analytically over [t0, t1] so push distance is frame-rate independent.
        val rampDt = if (wasEngaged) {
            dt
        } else {
            (contactElapsedSec - config.pushContactDelaySec).coerceIn(0f, dt)
        }
        val accelDuration = config.pushAccelDurationSec.coerceAtLeast(0f)
        val t0 = pushAccelElapsedSec
        val t1 = t0 + rampDt
        val effectiveRampTime = if (accelDuration <= 0f) {
            rampDt
        } else {
            rampIntegral(t1, accelDuration) - rampIntegral(t0, accelDuration)
        }
        pushAccelElapsedSec = t1

        val analogMag = moveInput.length().coerceIn(0f, 1f)
        val pushStepDist = baseSpeed * config.pushSpeedFactor * analogMag * effectiveRampTime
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

        if (pushStepDist <= 0f) {
            return resolveNonPenetratingSlide(
                playerPos, playerRadius, pushDir, fullDelta, walkableRects, obstacles,
                terrainRegions, boulders, breakables
            )
        }

        boulders[contactedIdx] = boulder.copy(position = nextBoulderPos)
        onBoulderMoved?.invoke(boulder.id)
        val dist = nextPlayerPos.distanceTo(nextBoulderPos)
        val minDist = playerRadius + boulder.collisionRadius
        return if (dist < minDist) nextBoulderPos - pushDir * minDist else nextPlayerPos
    }

    private fun rampIntegral(t: Float, durationSec: Float): Float = when {
        t <= 0f -> 0f
        t <= durationSec -> (t * t) / (2f * durationSec)
        else -> (durationSec * 0.5f) + (t - durationSec)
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
        events += EngineEvent.EnvironmentalAudioTriggered(
            kind = EnvironmentalAudioKind.BOULDER_BLOCKED,
            objectId = boulder.id
        )
    }

    private fun circleOverlapsRect(cx: Float, cy: Float, radius: Float, rect: RoomRect): Boolean {
        val closestX = cx.coerceIn(rect.x, rect.x + rect.width)
        val closestY = cy.coerceIn(rect.y, rect.y + rect.height)
        val dx = cx - closestX
        val dy = cy - closestY
        return dx * dx + dy * dy < radius * radius
    }
}
