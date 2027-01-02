package com.example.ui.rendering

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.game.GameWorldFrame
import com.example.game.environment.BreakableObjectState
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.MovableBoulderState
import com.example.game.environment.PressurePlateState
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RewardRuntimeState
import com.example.game.environment.TerrainKind
import com.example.game.environment.TerrainRegion
import com.example.game.environment.WildlifeCritterState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Reusable zero-allocation geometric fallback renderer for environmental terrain,
 * pressure plates, movable boulders, breakable barriers, and revealed sparkling rewards.
 *
 * Uses [MovableBoulderState.visualBounds] / [BreakableObjectState.visualBounds] independently
 * of physical collision radii and preserves the active camera/oblique projection.
 */
object EnvironmentRenderer {
    private val WaterDeep = Color(0xFF173A54)
    private val WaterShallow = Color(0xFF285F82)
    private val WaterRipple = Color(0xFF7FD0F2)
    private val BridgeShadow = Color(0xFF1A1410)
    private val BridgeWood = Color(0xFF7B5738)
    private val BridgePlank = Color(0xFF5A3D24)
    private val BridgeRail = Color(0xFFA8835B)
    private val RestrictedFill = Color(0xFF20222A)
    private val RestrictedEdge = Color(0xFF5A5D69)

    private val PlateBaseShadow = Color(0xFF0D0F16)
    private val PlateRaisedTop = Color(0xFF6A707D)
    private val PlateRaisedRim = Color(0xFFB4BCCB)
    private val PlatePressedTop = Color(0xFF284239)
    private val PlatePressedGlow = Color(0xFF5AE095)

    private val BoulderShadow = Color(0xFF080A10)
    private val BoulderBase = Color(0xFF5C6069)
    private val BoulderMid = Color(0xFF7B808C)
    private val BoulderTop = Color(0xFFA4A9B5)
    private val BoulderEdge = Color(0xFF2E3138)
    private val BoulderLaunchGlow = Color(0xFFE7C572)

    private val BranchDark = Color(0xFF46301D)
    private val BranchLight = Color(0xFF755233)
    private val BranchLeaf = Color(0xFF5E8A4F)
    private val BrambleThorn = Color(0xFF6C3E4A)

    private val SparklePureWhite = Color(0xFFFFFFFF)
    private val SparkleHalo = Color(0xFFE8F6FF)

    fun isTerrainRegionVisible(region: TerrainRegion, viewport: ViewportBounds): Boolean {
        val r = region.rect
        return r.x + r.width >= viewport.worldRect.left &&
            r.x <= viewport.worldRect.right &&
            r.y + r.height >= viewport.worldRect.top &&
            r.y <= viewport.worldRect.bottom
    }

    fun isPlateVisible(plate: PressurePlateState, viewport: ViewportBounds): Boolean {
        val halfW = max(plate.radius, plate.visualBounds.width * 0.5f) + 6f
        val halfH = max(plate.radius, plate.visualBounds.height * 0.5f) + 6f
        return plate.position.x + halfW >= viewport.worldRect.left &&
            plate.position.x - halfW <= viewport.worldRect.right &&
            plate.position.y + halfH >= viewport.worldRect.top &&
            plate.position.y - halfH <= viewport.worldRect.bottom
    }

    fun isBoulderVisible(
        boulder: MovableBoulderState,
        viewport: ViewportBounds,
        obliqueYScale: Float
    ): Boolean {
        val halfW = max(boulder.collisionRadius, boulder.visualBounds.width * 0.5f) + 12f
        val visualH = max(boulder.collisionRadius * 1.4f, boulder.visualBounds.height)
        val anchorY = boulder.position.y * obliqueYScale
        return boulder.position.x + halfW >= viewport.worldRect.left &&
            boulder.position.x - halfW <= viewport.worldRect.right &&
            anchorY + 18f >= viewport.obliqueMinY &&
            anchorY - visualH - 12f <= viewport.obliqueMaxY
    }

    fun isBreakableVisible(
        breakable: BreakableObjectState,
        viewport: ViewportBounds,
        obliqueYScale: Float
    ): Boolean {
        if (breakable.destroyed) return false
        val halfW = max(breakable.collisionRadius, breakable.visualBounds.width * 0.5f) + 12f
        val visualH = max(breakable.collisionRadius * 1.2f, breakable.visualBounds.height)
        val anchorY = breakable.position.y * obliqueYScale
        return breakable.position.x + halfW >= viewport.worldRect.left &&
            breakable.position.x - halfW <= viewport.worldRect.right &&
            anchorY + 14f >= viewport.obliqueMinY &&
            anchorY - visualH - 10f <= viewport.obliqueMaxY
    }

    fun isRewardVisible(
        reward: RewardRuntimeState,
        viewport: ViewportBounds,
        obliqueYScale: Float
    ): Boolean {
        if (reward.lifecycle != RewardLifecycleState.REVEALED &&
            reward.lifecycle != RewardLifecycleState.PARTIALLY_COLLECTED
        ) {
            return false
        }
        val pad = max(reward.radius, 28f)
        val anchorY = reward.position.y * obliqueYScale
        return reward.position.x + pad >= viewport.worldRect.left &&
            reward.position.x - pad <= viewport.worldRect.right &&
            anchorY + pad >= viewport.obliqueMinY &&
            anchorY - pad * 1.8f <= viewport.obliqueMaxY
    }

    /**
     * Draws ground-plane terrain restrictions (water, bridges, restricted tiles) and pressure plates.
     * Expected to run inside Layer 1's transformed [DrawScope] (already scaled by `OBLIQUE_Y_SCALE`).
     */
    fun DrawScope.drawEnvironmentFloor(
        frame: GameWorldFrame,
        viewport: ViewportBounds
    ) {
        val elapsed = frame.simulationElapsedSec
        // Draw decorative ground zones (grass, roads, plazas) underneath water, bridges, and plates.
        for (region in frame.zone.environment.terrainRegions) {
            if (region.kind != TerrainKind.SOLID_GROUND) continue
            if (!com.example.game.environment.PhaseAvailability.isActive(region.phaseCondition, frame.activePhases)) continue
            if (!isTerrainRegionVisible(region, viewport)) continue
            drawDecorativeGroundRegion(region)
        }
        for (region in frame.zone.environment.terrainRegions) {
            if (region.kind == TerrainKind.SOLID_GROUND) continue
            if (!com.example.game.environment.PhaseAvailability.isActive(region.phaseCondition, frame.activePhases)) continue
            if (!isTerrainRegionVisible(region, viewport)) continue
            when (region.kind) {
                TerrainKind.WATER_HAZARD -> drawWaterRegion(region, elapsed)
                TerrainKind.BRIDGE -> drawBridgeRegion(region)
                TerrainKind.RESTRICTED -> drawRestrictedRegion(region)
                TerrainKind.SOLID_GROUND -> Unit
            }
        }
        for (plate in frame.pressurePlates) {
            if (!isPlateVisible(plate, viewport)) continue
            drawPressurePlateFloor(plate)
        }
    }

    private fun DrawScope.drawDecorativeGroundRegion(region: TerrainRegion) {
        val key = region.visualKey ?: return
        val r = region.rect
        val topLeft = Offset(r.x, r.y)
        val rectSize = Size(r.width, r.height)
        when {
            key == "geo_road" -> {
                drawRect(color = Color(0xFF4B4338), topLeft = topLeft, size = rectSize)
                drawRect(
                    color = Color(0xFF6A5E4E).copy(alpha = 0.55f),
                    topLeft = topLeft,
                    size = rectSize,
                    style = Stroke(width = 2.0f)
                )
            }
            key == "geo_square" -> {
                drawRect(color = Color(0xFF5A5D66), topLeft = topLeft, size = rectSize)
                drawRect(
                    color = Color(0xFF7D828E).copy(alpha = 0.6f),
                    topLeft = topLeft,
                    size = rectSize,
                    style = Stroke(width = 2.5f)
                )
            }
            key == "geo_grass" -> {
                drawRect(color = Color(0xFF284634), topLeft = topLeft, size = rectSize)
                drawRect(
                    color = Color(0xFF396448).copy(alpha = 0.35f),
                    topLeft = topLeft,
                    size = rectSize,
                    style = Stroke(width = 1.5f)
                )
            }
            key == "geo_dirt" -> {
                drawRect(color = Color(0xFF3E352B), topLeft = topLeft, size = rectSize)
            }
        }
    }

    fun isWildlifeVisible(
        critter: WildlifeCritterState,
        viewport: ViewportBounds,
        obliqueYScale: Float
    ): Boolean {
        if (critter.isGone) return false
        val pad = 28f
        val anchorY = critter.position.y * obliqueYScale
        return critter.position.x + pad >= viewport.worldRect.left &&
            critter.position.x - pad <= viewport.worldRect.right &&
            anchorY + pad >= viewport.obliqueMinY &&
            anchorY - pad <= viewport.obliqueMaxY
    }

    /**
     * Minimal geometric placeholder for untargetable fleeing wildlife (armadillo).
     */
    fun DrawScope.drawWildlifeOblique(
        critter: WildlifeCritterState,
        anchor: Offset,
        elapsedSec: Float
    ) {
        val dirX = if (abs(critter.facing.x) >= 0.08f) {
            if (critter.facing.x >= 0f) 1f else -1f
        } else {
            1f
        }
        val bob = if (critter.isTriggered) abs(sin(elapsedSec * 18f)) * 4.5f else sin(elapsedSec * 2.5f) * 1.0f
        val y = anchor.y - bob
        // Ground shadow
        drawOval(
            color = BoulderShadow.copy(alpha = 0.45f),
            topLeft = Offset(anchor.x - 16f, anchor.y - 4f),
            size = Size(32f, 10f)
        )
        // Tail
        drawLine(
            color = Color(0xFF6B5B4B),
            start = Offset(anchor.x - dirX * 11f, y - 5f),
            end = Offset(anchor.x - dirX * 20f, y - 2f),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
        // Armored rounded shell
        drawOval(
            color = Color(0xFF7B6B58),
            topLeft = Offset(anchor.x - 13f, y - 16f),
            size = Size(26f, 16f)
        )
        drawOval(
            color = Color(0xFF3E342A),
            topLeft = Offset(anchor.x - 13f, y - 16f),
            size = Size(26f, 16f),
            style = Stroke(width = 1.6f)
        )
        // Shell bands
        drawLine(
            color = Color(0xFF9E8B73),
            start = Offset(anchor.x - 4f, y - 15f),
            end = Offset(anchor.x - 4f, y - 2f),
            strokeWidth = 2f
        )
        drawLine(
            color = Color(0xFF9E8B73),
            start = Offset(anchor.x + 4f, y - 15f),
            end = Offset(anchor.x + 4f, y - 2f),
            strokeWidth = 2f
        )
        // Snout & tiny ear
        drawOval(
            color = Color(0xFFA89078),
            topLeft = Offset(anchor.x + dirX * 10f - 5f, y - 11f),
            size = Size(10f, 7f)
        )
        drawCircle(
            color = Color(0xFF201A14),
            radius = 1.4f,
            center = Offset(anchor.x + dirX * 13f, y - 8f)
        )
    }

    private fun DrawScope.drawWaterRegion(region: TerrainRegion, elapsedSec: Float) {
        val r = region.rect
        val topLeft = Offset(r.x, r.y)
        val rectSize = Size(r.width, r.height)
        drawRect(color = WaterDeep, topLeft = topLeft, size = rectSize)
        drawRect(
            color = WaterShallow.copy(alpha = 0.60f),
            topLeft = Offset(r.x + 4f, r.y + 4f),
            size = Size((r.width - 8f).coerceAtLeast(0f), (r.height - 8f).coerceAtLeast(0f))
        )
        drawRect(
            color = WaterRipple.copy(alpha = 0.35f),
            topLeft = topLeft,
            size = rectSize,
            style = Stroke(width = 2f)
        )
        val rows = 3
        val stepY = r.height / (rows + 1)
        for (i in 1..rows) {
            val drift = sin(elapsedSec * 2.1f + i * 1.4f + r.x * 0.03f) * 8f
            val y = r.y + stepY * i
            val xStart = (r.x + 12f + drift).coerceIn(r.x + 4f, r.x + r.width - 14f)
            val xEnd = (xStart + r.width * 0.42f).coerceAtMost(r.x + r.width - 6f)
            drawLine(
                color = WaterRipple.copy(alpha = 0.45f),
                start = Offset(xStart, y),
                end = Offset(xEnd, y),
                strokeWidth = 1.8f,
                cap = StrokeCap.Round
            )
        }
    }

    private fun DrawScope.drawBridgeRegion(region: TerrainRegion) {
        val r = region.rect
        drawRect(
            color = BridgeShadow.copy(alpha = 0.55f),
            topLeft = Offset(r.x + 3f, r.y + 5f),
            size = Size(r.width, r.height)
        )
        drawRect(
            color = BridgeWood,
            topLeft = Offset(r.x, r.y),
            size = Size(r.width, r.height)
        )
        val plankStep = 18f
        var py = r.y + plankStep
        while (py < r.y + r.height - 2f) {
            drawLine(
                color = BridgePlank,
                start = Offset(r.x + 3f, py),
                end = Offset(r.x + r.width - 3f, py),
                strokeWidth = 2.0f
            )
            py += plankStep
        }
        // Raised side rails signal narrow bridge / boulder restriction.
        drawLine(
            color = BridgeRail,
            start = Offset(r.x + 3f, r.y),
            end = Offset(r.x + 3f, r.y + r.height),
            strokeWidth = 5.0f
        )
        drawLine(
            color = BridgeRail,
            start = Offset(r.x + r.width - 3f, r.y),
            end = Offset(r.x + r.width - 3f, r.y + r.height),
            strokeWidth = 5.0f
        )
    }

    private fun DrawScope.drawRestrictedRegion(region: TerrainRegion) {
        val r = region.rect
        drawRect(color = RestrictedFill, topLeft = Offset(r.x, r.y), size = Size(r.width, r.height))
        drawRect(
            color = RestrictedEdge.copy(alpha = 0.7f),
            topLeft = Offset(r.x, r.y),
            size = Size(r.width, r.height),
            style = Stroke(width = 2f)
        )
    }

    private fun DrawScope.drawPressurePlateFloor(plate: PressurePlateState) {
        val sizeW = max(plate.visualBounds.width, plate.radius * 2f)
        val sizeH = max(plate.visualBounds.height, plate.radius * 2f)
        val left = plate.position.x - sizeW * 0.5f
        val top = plate.position.y - sizeH * 0.5f
        val corner = CornerRadius(6f, 6f)

        // Outer socket bezel stays fixed in floor.
        drawRoundRect(
            color = PlateBaseShadow,
            topLeft = Offset(left - 2f, top - 2f),
            size = Size(sizeW + 4f, sizeH + 4f),
            cornerRadius = corner
        )

        if (plate.isPressed) {
            // Depressed plate sits flush inside socket with glowing active ring.
            drawRoundRect(
                color = PlatePressedTop,
                topLeft = Offset(left + 1f, top + 2f),
                size = Size(sizeW - 2f, sizeH - 2f),
                cornerRadius = CornerRadius(4f, 4f)
            )
            drawRoundRect(
                color = PlatePressedGlow,
                topLeft = Offset(left + 3f, top + 4f),
                size = Size(sizeW - 6f, sizeH - 6f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(width = 2.4f)
            )
            drawCircle(
                color = PlatePressedGlow.copy(alpha = 0.30f),
                radius = minOf(sizeW, sizeH) * 0.28f,
                center = Offset(plate.position.x, plate.position.y + 1f)
            )
        } else {
            // Raised plate shows visible front bevel thickness and brighter cap.
            drawRoundRect(
                color = PlateRaisedRim.copy(alpha = 0.45f),
                topLeft = Offset(left, top + 2f),
                size = Size(sizeW, sizeH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = PlateRaisedTop,
                topLeft = Offset(left, top - 3f),
                size = Size(sizeW, sizeH - 2f),
                cornerRadius = corner
            )
            drawRoundRect(
                color = PlateRaisedRim,
                topLeft = Offset(left + 2f, top - 1f),
                size = Size(sizeW - 4f, sizeH - 6f),
                cornerRadius = CornerRadius(4f, 4f),
                style = Stroke(width = 1.6f)
            )
            drawCircle(
                color = PlateRaisedRim.copy(alpha = 0.55f),
                radius = minOf(sizeW, sizeH) * 0.22f,
                center = Offset(plate.position.x, plate.position.y - 4f),
                style = Stroke(width = 1.8f)
            )
        }
    }

    /**
     * Draws an upright extruded stone boulder anchored at [anchor] (ground center in oblique space).
     * Visual size follows [MovableBoulderState.visualBounds] independently of [MovableBoulderState.collisionRadius].
     */
    fun DrawScope.drawMovableBoulderOblique(
        boulder: MovableBoulderState,
        anchor: Offset,
        scratchPath: Path
    ) {
        val visualW = max(boulder.visualBounds.width, boulder.collisionRadius * 1.9f)
        val visualH = max(boulder.visualBounds.height, boulder.collisionRadius * 1.4f)
        val halfW = visualW * 0.5f
        val bodyH = visualH * 0.68f
        val footY = anchor.y + boulder.collisionRadius * 0.14f

        // Ground shadow ellipse
        drawOval(
            color = BoulderShadow.copy(alpha = 0.50f),
            topLeft = Offset(anchor.x - halfW * 1.02f, footY - visualH * 0.20f),
            size = Size(visualW * 1.04f, visualH * 0.42f)
        )

        // Outer silhouette hull
        scratchPath.reset()
        scratchPath.moveTo(anchor.x - halfW * 0.88f, footY)
        scratchPath.lineTo(anchor.x - halfW * 0.96f, footY - bodyH * 0.46f)
        scratchPath.lineTo(anchor.x - halfW * 0.52f, footY - bodyH)
        scratchPath.lineTo(anchor.x + halfW * 0.46f, footY - bodyH * 1.04f)
        scratchPath.lineTo(anchor.x + halfW * 0.96f, footY - bodyH * 0.50f)
        scratchPath.lineTo(anchor.x + halfW * 0.86f, footY)
        scratchPath.close()
        drawPath(path = scratchPath, color = BoulderBase)
        drawPath(
            path = scratchPath,
            color = if (boulder.activeLaunch != null) BoulderLaunchGlow else BoulderEdge,
            style = Stroke(width = if (boulder.activeLaunch != null) 3.0f else 2.2f)
        )

        // Mid bevel face
        scratchPath.reset()
        scratchPath.moveTo(anchor.x - halfW * 0.72f, footY - bodyH * 0.34f)
        scratchPath.lineTo(anchor.x - halfW * 0.44f, footY - bodyH * 0.92f)
        scratchPath.lineTo(anchor.x + halfW * 0.40f, footY - bodyH * 0.94f)
        scratchPath.lineTo(anchor.x + halfW * 0.74f, footY - bodyH * 0.42f)
        scratchPath.lineTo(anchor.x + halfW * 0.14f, footY - bodyH * 0.26f)
        scratchPath.close()
        drawPath(path = scratchPath, color = BoulderMid)

        // Lit top facet
        scratchPath.reset()
        scratchPath.moveTo(anchor.x - halfW * 0.40f, footY - bodyH * 0.84f)
        scratchPath.lineTo(anchor.x + halfW * 0.34f, footY - bodyH * 0.86f)
        scratchPath.lineTo(anchor.x + halfW * 0.52f, footY - bodyH * 0.54f)
        scratchPath.lineTo(anchor.x - halfW * 0.22f, footY - bodyH * 0.50f)
        scratchPath.close()
        drawPath(path = scratchPath, color = BoulderTop.copy(alpha = 0.82f))
    }

    /**
     * Draws an unbroken breakable branch or bramble cluster anchored at [anchor].
     */
    fun DrawScope.drawBreakableOblique(
        breakable: BreakableObjectState,
        anchor: Offset
    ) {
        if (breakable.destroyed) return
        val w = max(breakable.visualBounds.width, breakable.collisionRadius * 2f)
        val h = max(breakable.visualBounds.height, breakable.collisionRadius * 1.4f)
        val halfW = w * 0.48f
        val isBramble = breakable.kind == EnvironmentalObjectKind.BREAKABLE_BRAMBLE
        val primary = if (isBramble) BrambleThorn else BranchDark
        val accent = if (isBramble) BranchDark else BranchLight

        drawOval(
            color = BoulderShadow.copy(alpha = 0.40f),
            topLeft = Offset(anchor.x - halfW, anchor.y - h * 0.16f),
            size = Size(halfW * 2f, h * 0.34f)
        )
        drawLine(
            color = primary,
            start = Offset(anchor.x - halfW, anchor.y - 4f),
            end = Offset(anchor.x + halfW, anchor.y - h * 0.58f),
            strokeWidth = 7.5f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accent,
            start = Offset(anchor.x + halfW * 0.92f, anchor.y - 3f),
            end = Offset(anchor.x - halfW * 0.88f, anchor.y - h * 0.54f),
            strokeWidth = 6.0f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = primary,
            start = Offset(anchor.x - halfW * 0.65f, anchor.y - h * 0.28f),
            end = Offset(anchor.x + halfW * 0.72f, anchor.y - h * 0.22f),
            strokeWidth = 4.5f,
            cap = StrokeCap.Round
        )
        // Small foliage accents distinguish ordinary breakable branches from stone obstacles.
        drawCircle(
            color = BranchLeaf.copy(alpha = if (isBramble) 0.55f else 0.88f),
            radius = 5.5f,
            center = Offset(anchor.x - halfW * 0.48f, anchor.y - h * 0.50f)
        )
        drawCircle(
            color = BranchLeaf.copy(alpha = if (isBramble) 0.55f else 0.82f),
            radius = 4.8f,
            center = Offset(anchor.x + halfW * 0.46f, anchor.y - h * 0.44f)
        )
    }

    /**
     * Draws an animated white sparkling pickup for revealed or partially collected rewards.
     */
    fun DrawScope.drawRewardSparkleOblique(
        reward: RewardRuntimeState,
        anchor: Offset,
        elapsedSec: Float,
        scratchPath: Path
    ) {
        if (reward.lifecycle != RewardLifecycleState.REVEALED &&
            reward.lifecycle != RewardLifecycleState.PARTIALLY_COLLECTED
        ) {
            return
        }
        val bob = sin(elapsedSec * 4.2f + reward.position.x * 0.05f) * 3.5f
        val pulse = 0.85f + 0.25f * sin(elapsedSec * 6.0f)
        val center = Offset(anchor.x, anchor.y - 16f + bob)
        val outerR = 13f * pulse
        val innerR = 3.2f * pulse

        drawCircle(
            color = SparkleHalo.copy(alpha = 0.28f),
            radius = outerR * 1.45f,
            center = center
        )
        // 4-point white star sparkle
        scratchPath.reset()
        scratchPath.moveTo(center.x, center.y - outerR)
        scratchPath.lineTo(center.x + innerR, center.y - innerR)
        scratchPath.lineTo(center.x + outerR, center.y)
        scratchPath.lineTo(center.x + innerR, center.y + innerR)
        scratchPath.lineTo(center.x, center.y + outerR)
        scratchPath.lineTo(center.x - innerR, center.y + innerR)
        scratchPath.lineTo(center.x - outerR, center.y)
        scratchPath.lineTo(center.x - innerR, center.y - innerR)
        scratchPath.close()
        drawPath(path = scratchPath, color = SparklePureWhite)

        // Two orbiting secondary twinkle dots
        val angleA = elapsedSec * 2.8f
        val angleB = angleA + Math.PI.toFloat()
        drawCircle(
            color = SparklePureWhite.copy(alpha = 0.85f),
            radius = 2.4f,
            center = Offset(center.x + cos(angleA) * 14f, center.y + sin(angleA) * 9f)
        )
        drawCircle(
            color = SparklePureWhite.copy(alpha = 0.70f),
            radius = 1.9f,
            center = Offset(center.x + cos(angleB) * 12f, center.y + sin(angleB) * 8f)
        )
    }

    /**
     * Temporary Gate B1.3 geometric presentation for synthetic [com.example.game.InteractableType.INTERACTION_SIGN].
     */
    fun DrawScope.drawSyntheticSignOblique(anchor: Offset, accent: Color) {
        drawOval(
            color = BoulderShadow.copy(alpha = 0.45f),
            topLeft = Offset(anchor.x - 16f, anchor.y - 5f),
            size = Size(32f, 11f)
        )
        // Post
        drawRect(
            color = BranchDark,
            topLeft = Offset(anchor.x - 3f, anchor.y - 26f),
            size = Size(6f, 26f)
        )
        // Signboard
        drawRoundRect(
            color = BranchLight,
            topLeft = Offset(anchor.x - 15f, anchor.y - 38f),
            size = Size(30f, 18f),
            cornerRadius = CornerRadius(3f, 3f)
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(anchor.x - 15f, anchor.y - 38f),
            size = Size(30f, 18f),
            cornerRadius = CornerRadius(3f, 3f),
            style = Stroke(width = 1.8f)
        )
        // Minimal glyph lines indicating readable text
        drawLine(
            color = SparkleHalo.copy(alpha = 0.85f),
            start = Offset(anchor.x - 9f, anchor.y - 32f),
            end = Offset(anchor.x + 9f, anchor.y - 32f),
            strokeWidth = 1.6f
        )
        drawLine(
            color = SparkleHalo.copy(alpha = 0.70f),
            start = Offset(anchor.x - 9f, anchor.y - 26f),
            end = Offset(anchor.x + 5f, anchor.y - 26f),
            strokeWidth = 1.6f
        )
    }

    /**
     * Temporary Gate B1.3 geometric presentation for synthetic [com.example.game.InteractableType.INTERACTION_BELL].
     */
    fun DrawScope.drawSyntheticBellOblique(anchor: Offset, accent: Color, scratchPath: Path) {
        drawOval(
            color = BoulderShadow.copy(alpha = 0.45f),
            topLeft = Offset(anchor.x - 16f, anchor.y - 5f),
            size = Size(32f, 11f)
        )
        // Simple frame arch
        drawLine(color = BranchDark, start = Offset(anchor.x - 12f, anchor.y), end = Offset(anchor.x - 12f, anchor.y - 38f), strokeWidth = 3.5f)
        drawLine(color = BranchDark, start = Offset(anchor.x + 12f, anchor.y), end = Offset(anchor.x + 12f, anchor.y - 38f), strokeWidth = 3.5f)
        drawLine(color = BranchLight, start = Offset(anchor.x - 14f, anchor.y - 38f), end = Offset(anchor.x + 14f, anchor.y - 38f), strokeWidth = 4.0f)
        // Bell dome
        scratchPath.reset()
        scratchPath.moveTo(anchor.x - 9f, anchor.y - 16f)
        scratchPath.lineTo(anchor.x - 6f, anchor.y - 30f)
        scratchPath.quadraticTo(anchor.x, anchor.y - 36f, anchor.x + 6f, anchor.y - 30f)
        scratchPath.lineTo(anchor.x + 9f, anchor.y - 16f)
        scratchPath.close()
        drawPath(scratchPath, color = accent)
        drawPath(scratchPath, color = BoulderEdge, style = Stroke(width = 1.6f))
        drawCircle(color = BoulderEdge, radius = 2.6f, center = Offset(anchor.x, anchor.y - 14f))
    }

    /**
     * Temporary Gate B1.3 geometric presentation for synthetic [com.example.game.InteractableType.INTERACTION_NPC].
     */
    fun DrawScope.drawSyntheticObserverOblique(anchor: Offset, accent: Color, scratchPath: Path) {
        drawOval(
            color = BoulderShadow.copy(alpha = 0.45f),
            topLeft = Offset(anchor.x - 14f, anchor.y - 4f),
            size = Size(28f, 10f)
        )
        // Cloaked geometric figure
        scratchPath.reset()
        scratchPath.moveTo(anchor.x, anchor.y - 30f)
        scratchPath.lineTo(anchor.x + 12f, anchor.y + 1f)
        scratchPath.lineTo(anchor.x - 12f, anchor.y + 1f)
        scratchPath.close()
        drawPath(scratchPath, color = Color(0xFF283044))
        drawPath(scratchPath, color = accent, style = Stroke(width = 2.0f))
        // Head
        drawCircle(color = Color(0xFF1A2030), radius = 7.5f, center = Offset(anchor.x, anchor.y - 32f))
        drawCircle(color = accent, radius = 7.5f, center = Offset(anchor.x, anchor.y - 32f), style = Stroke(width = 1.8f))
    }
}
