package com.example.ui.rendering

import com.example.game.AmbientParticle
import com.example.game.EnemyEntity
import com.example.game.GroundEffectEntity
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ProjectileEntity
import com.example.game.ProjectileVisual
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneExit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

const val CAMERA_MIN_ZOOM: Float = 1.60f
const val CAMERA_MAX_ZOOM: Float = 2.25f
const val CAMERA_BASE_DIVISOR: Float = 485f

fun computeCameraZoom(minDimension: Float): Float =
    (minDimension / CAMERA_BASE_DIVISOR).coerceIn(CAMERA_MIN_ZOOM, CAMERA_MAX_ZOOM)

/**
 * Conservative visible bounds derived from the active camera transform for both
 * the foreshortened ground plane (Layer 1) and the upright oblique plane (Layers 2/3).
 */
data class ViewportBounds(
    val worldRect: WorldBounds,
    val obliqueMinY: Float,
    val obliqueMaxY: Float
)

fun computeViewportBounds(
    canvasWidth: Float,
    canvasHeight: Float,
    playerPos: Vec2,
    cameraZoom: Float,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE,
    screenShake: Float = 0f,
    extraPadWorld: Float = 0f
): ViewportBounds {
    val safeZoom = cameraZoom.coerceAtLeast(0.01f)
    val safeOblique = obliqueYScale.coerceAtLeast(0.01f)
    val shakePad = if (screenShake > 0.2f) screenShake else 0f
    val pad = shakePad + extraPadWorld.coerceAtLeast(0f)

    val halfW = (canvasWidth / 2f) / safeZoom
    val halfH = (canvasHeight / 2f) / safeZoom
    val halfWorldH = halfH / safeOblique

    return ViewportBounds(
        worldRect = WorldBounds(
            left = playerPos.x - halfW - pad,
            top = playerPos.y - halfWorldH - pad,
            right = playerPos.x + halfW + pad,
            bottom = playerPos.y + halfWorldH + pad
        ),
        obliqueMinY = (playerPos.y - pad) * safeOblique - halfH,
        obliqueMaxY = (playerPos.y + pad) * safeOblique + halfH
    )
}

fun isObliqueBoundsVisible(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    viewport: ViewportBounds
): Boolean =
    right >= viewport.worldRect.left &&
        left <= viewport.worldRect.right &&
        bottom >= viewport.obliqueMinY &&
        top <= viewport.obliqueMaxY

fun isRectVisibleInWorld(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    viewport: ViewportBounds,
    padLeft: Float = 0f,
    padTop: Float = 0f,
    padRight: Float = 0f,
    padBottom: Float = 0f
): Boolean =
    x + width + padRight >= viewport.worldRect.left &&
        x - padLeft <= viewport.worldRect.right &&
        y + height + padBottom >= viewport.worldRect.top &&
        y - padTop <= viewport.worldRect.bottom

fun isWalkableRectVisible(rect: RoomRect, viewport: ViewportBounds): Boolean =
    isRectVisibleInWorld(
        x = rect.x,
        y = rect.y,
        width = rect.width,
        height = rect.height,
        viewport = viewport,
        padLeft = 4f,
        padTop = 4f,
        padRight = 4f,
        padBottom = 28f
    )

/**
 * Returns the inclusive `[firstLine, lastLine]` range of interior grid coordinates
 * strictly inside `(rectStart, rectEnd)` that fall within `[viewStart, viewEnd]`.
 */
fun visibleGridRange(
    rectStart: Float,
    rectEnd: Float,
    viewStart: Float,
    viewEnd: Float,
    step: Float
): Pair<Float, Float>? {
    if (step <= 0f || rectEnd <= rectStart) return null
    val firstInterior = (floor(rectStart / step) + 1f) * step
    if (firstInterior >= rectEnd) return null
    val lastInterior = (ceil(rectEnd / step) - 1f) * step
    if (lastInterior <= rectStart) return null

    val startLine = maxOf(firstInterior, floor(viewStart / step) * step)
    val endLine = minOf(lastInterior, ceil(viewEnd / step) * step)
    return if (startLine <= endLine) startLine to endLine else null
}

fun obstacleExtrudeHeight(kind: ObstacleKind): Float = when (kind) {
    ObstacleKind.OBSIDIAN_SPIRE -> 36f
    ObstacleKind.TOWN_HOUSE -> 30f
    ObstacleKind.CASTLE_WALL -> 28f
    ObstacleKind.SHARP_TREE -> 26f
    ObstacleKind.STONE_PILLAR -> 24f
    ObstacleKind.CORAL_REEF -> 20f
}

fun isObstacleVisible(
    obs: ObstacleRect,
    viewport: ViewportBounds,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE,
    spritePlacement: SpritePlacement? = null,
    spec: VisualAssetSpec? = null
): Boolean {
    if (spritePlacement != null) {
        val shadowHalfW = obs.width * 0.45f
        val shadowBottom = spritePlacement.anchorY + obs.height * 0.26f * 0.42f
        val left = minOf(
            spritePlacement.drawLeft - (spec?.visualPaddingLeft ?: 0f),
            spritePlacement.anchorX - shadowHalfW
        )
        val right = maxOf(
            spritePlacement.drawLeft + spritePlacement.drawWidth + (spec?.visualPaddingRight ?: 0f),
            spritePlacement.anchorX + shadowHalfW
        )
        val top = spritePlacement.drawTop - (spec?.visualPaddingTop ?: 0f)
        val bottom = maxOf(
            spritePlacement.drawTop + spritePlacement.drawHeight + (spec?.visualPaddingBottom ?: 0f),
            shadowBottom
        )
        return isObliqueBoundsVisible(left, top, right, bottom, viewport)
    }

    val baseTop = obs.y * obliqueYScale
    val baseHeight = obs.height * obliqueYScale
    val baseBottom = baseTop + baseHeight
    val vKey = obs.visualKey
    val extrudeH = when {
        vKey == "geo_building_tall" -> 72f
        vKey == "geo_building_hall" -> 58f
        vKey == "geo_building" -> 48f
        vKey == "geo_building_hut" -> 36f
        vKey == "geo_tree" -> 54f
        else -> obstacleExtrudeHeight(obs.kind)
    }
    val crownOverhang = when {
        vKey == "geo_tree" -> 34f
        vKey?.startsWith("geo_building") == true -> 14f
        obs.kind == ObstacleKind.OBSIDIAN_SPIRE -> 16f
        obs.kind == ObstacleKind.SHARP_TREE -> min(obs.width, baseHeight) * 0.45f
        else -> 0f
    }

    val left = obs.x - crownOverhang - 4f
    val right = obs.x + obs.width + crownOverhang + 10f
    val top = baseTop - extrudeH - crownOverhang - 4f
    val bottom = baseBottom + 12f
    return isObliqueBoundsVisible(left, top, right, bottom, viewport)
}

fun isParticleVisible(pt: AmbientParticle, viewport: ViewportBounds): Boolean =
    isRectVisibleInWorld(
        x = pt.position.x - pt.size,
        y = pt.position.y - pt.size,
        width = pt.size * 2f,
        height = pt.size * 2f,
        viewport = viewport,
        padLeft = 2f,
        padTop = 2f,
        padRight = 2f,
        padBottom = 2f
    )

fun isExitFloorVisible(exit: ZoneExit, viewport: ViewportBounds): Boolean {
    val r = exit.radius + 4f
    return isRectVisibleInWorld(
        x = exit.position.x - r,
        y = exit.position.y - r,
        width = r * 2f,
        height = r * 2f,
        viewport = viewport
    )
}

fun isInteractableFloorVisible(node: InteractableNode, viewport: ViewportBounds): Boolean {
    val r = node.radius + 4f
    return isRectVisibleInWorld(
        x = node.position.x - r,
        y = node.position.y - r,
        width = r * 2f,
        height = r * 2f,
        viewport = viewport
    )
}

fun isInteractableObliqueVisible(
    node: InteractableNode,
    viewport: ViewportBounds,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE
): Boolean {
    val anchorX = node.position.x
    val anchorY = node.position.y * obliqueYScale
    return when (node.type) {
        InteractableType.MIRROR_PORTAL -> isObliqueBoundsVisible(
            left = anchorX - 42f,
            top = anchorY - 64f,
            right = anchorX + 42f,
            bottom = anchorY + 18f,
            viewport = viewport
        )
        else -> isObliqueBoundsVisible(
            left = anchorX - 28f,
            top = anchorY - 48f,
            right = anchorX + 28f,
            bottom = anchorY + 14f,
            viewport = viewport
        )
    }
}

fun isEnemyVisible(
    enemy: EnemyEntity,
    viewport: ViewportBounds,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE
): Boolean {
    val r = enemy.radius
    val anchorX = enemy.position.x
    val anchorY = enemy.position.y * obliqueYScale
    val hoverLift = if (enemy.isBoss) 16f else 11f
    val bodyCenterY = anchorY - hoverLift
    val halfW = maxOf(r * 1.12f + 12f, r * 1.05f + 2f)
    val top = bodyCenterY - maxOf(r + 20f, r * 1.12f + 12f)
    val bottom = maxOf(anchorY + r * 0.34f + 2f, bodyCenterY + r * 1.12f + 10f)
    return isObliqueBoundsVisible(
        left = anchorX - halfW,
        top = top,
        right = anchorX + halfW,
        bottom = bottom,
        viewport = viewport
    )
}

fun isProjectileVisible(
    proj: ProjectileEntity,
    viewport: ViewportBounds,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE
): Boolean {
    val pX = proj.position.x
    val pY = proj.position.y * obliqueYScale - 11f
    val extent = when (proj.visual) {
        ProjectileVisual.BEAM -> proj.radius * 2.6f + 4f
        ProjectileVisual.ORB -> proj.radius * 1.5f + 4f
        ProjectileVisual.CONE -> proj.radius * 1.45f + 4f
        ProjectileVisual.SHARD -> proj.radius * 1.45f + 4f
        ProjectileVisual.BOULDER -> proj.radius * 1.2f + 4f
    }
    return isObliqueBoundsVisible(
        left = pX - extent,
        top = pY - extent,
        right = pX + extent,
        bottom = pY + extent + if (proj.visual == ProjectileVisual.BOULDER) proj.radius * 0.25f else 0f,
        viewport = viewport
    )
}

fun isGroundEffectVisible(eff: GroundEffectEntity, viewport: ViewportBounds): Boolean {
    val maxReach = maxOf(eff.radius, eff.length, eff.width) + 6f
    return isRectVisibleInWorld(
        x = eff.position.x - maxReach,
        y = eff.position.y - maxReach,
        width = maxReach * 2f,
        height = maxReach * 2f,
        viewport = viewport
    )
}

fun isLabelVisible(
    centerX: Float,
    centerY: Float,
    estimatedHalfWidth: Float,
    estimatedHalfHeight: Float,
    viewport: ViewportBounds
): Boolean = isObliqueBoundsVisible(
    left = centerX - estimatedHalfWidth,
    top = centerY - estimatedHalfHeight,
    right = centerX + estimatedHalfWidth,
    bottom = centerY + estimatedHalfHeight,
    viewport = viewport
)
