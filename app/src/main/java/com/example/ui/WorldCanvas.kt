package com.example.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.GameWorldFrame
import com.example.game.GroundEffectEntity
import com.example.game.GroundEffectKind
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ProjectileEntity
import com.example.game.ProjectileVisual
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeutralGrayReadyBorder
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.WaterBlue
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

private const val OBLIQUE_Y_SCALE = 0.78f

// Development-only override for Gate A4.1 temporary Earth floor texture experiment (SOUTH_2 only).
internal const val ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT = true
internal const val TEMP_EARTH_FLOOR_TILE_WORLD_SIZE = 140f
internal const val TEMP_EARTH_FLOOR_ZONE_ID = "SOUTH_2"

internal fun shouldUseTempEarthFloorTexture(
    zoneId: String,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT
): Boolean = isDebugBuild && experimentEnabled && zoneId == TEMP_EARTH_FLOOR_ZONE_ID

internal data class WorldFloorTextureTransform(
    val bitmapWidthPx: Int,
    val bitmapHeightPx: Int,
    val tileWorldWidth: Float = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
    val tileWorldHeight: Float = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
    val originWorldX: Float = 0f,
    val originWorldY: Float = 0f
) {
    init {
        require(bitmapWidthPx > 0 && bitmapHeightPx > 0) { "Bitmap dimensions must be positive." }
        require(tileWorldWidth > 0f && tileWorldHeight > 0f) { "Tile world dimensions must be positive." }
    }

    val matrixScaleX: Float get() = tileWorldWidth / bitmapWidthPx.toFloat()
    val matrixScaleY: Float get() = tileWorldHeight / bitmapHeightPx.toFloat()

    /**
     * Maps a world-space coordinate into repeating normalized texture space [0, 1).
     * Anchored to (originWorldX, originWorldY) so camera movement and rectangle
     * boundaries never reset or swim the pattern.
     */
    fun sampleNormalizedUv(worldX: Float, worldY: Float): Pair<Float, Float> {
        val rawU = (worldX - originWorldX) / tileWorldWidth
        val rawV = (worldY - originWorldY) / tileWorldHeight
        return (rawU - floor(rawU)) to (rawV - floor(rawV))
    }

    fun toShaderMatrix(): Matrix = Matrix().apply {
        setScale(matrixScaleX, matrixScaleY)
        postTranslate(originWorldX, originWorldY)
    }
}

internal fun createTempEarthFloorBrush(context: Context): ShaderBrush? {
    val options = BitmapFactory.Options().apply {
        inScaled = false
    }
    val bitmap = BitmapFactory.decodeResource(
        context.resources,
        R.drawable.tmp_earth_floor_flagstone_01,
        options
    ) ?: return null
    if (bitmap.width <= 0 || bitmap.height <= 0) return null

    val transform = WorldFloorTextureTransform(
        bitmapWidthPx = bitmap.width,
        bitmapHeightPx = bitmap.height,
        tileWorldWidth = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
        tileWorldHeight = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE
    )
    val shader = BitmapShader(
        bitmap,
        Shader.TileMode.REPEAT,
        Shader.TileMode.REPEAT
    ).apply {
        setLocalMatrix(transform.toShaderMatrix())
    }
    return ShaderBrush(shader)
}

// Development-only override for Gate A4.2 temporary Earth boulder obstacle experiment (SOUTH_2 left pillar only).
internal const val ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT = true
internal const val TEMP_EARTH_BOULDER_ZONE_ID = "SOUTH_2"
internal const val TEMP_EARTH_BOULDER_TARGET_X = 250f
internal const val TEMP_EARTH_BOULDER_TARGET_Y = 630f
internal const val TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX = 238f
internal const val TEMP_EARTH_BOULDER_ANCHOR_X_PX = 128f
internal const val TEMP_EARTH_BOULDER_ANCHOR_Y_PX = 206f

internal data class BoulderSpritePlacement(
    val anchorX: Float,
    val anchorY: Float,
    val spriteScale: Float,
    val drawLeft: Float,
    val drawTop: Float,
    val drawWidth: Float,
    val drawHeight: Float
)

internal fun shouldUseTempEarthBoulderInZone(
    zoneId: String,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
): Boolean = isDebugBuild && experimentEnabled && zoneId == TEMP_EARTH_BOULDER_ZONE_ID

internal fun shouldUseTempEarthBoulderForObstacle(
    zoneId: String,
    obs: ObstacleRect,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
): Boolean =
    shouldUseTempEarthBoulderInZone(zoneId, isDebugBuild, experimentEnabled) &&
        obs.kind == ObstacleKind.STONE_PILLAR &&
        obs.x == TEMP_EARTH_BOULDER_TARGET_X &&
        obs.y == TEMP_EARTH_BOULDER_TARGET_Y

internal fun computeTempEarthBoulderPlacement(
    obs: ObstacleRect,
    bitmapWidthPx: Int,
    bitmapHeightPx: Int,
    obliqueYScale: Float = OBLIQUE_Y_SCALE
): BoulderSpritePlacement {
    require(bitmapWidthPx > 0 && bitmapHeightPx > 0) { "Bitmap dimensions must be positive." }
    val anchorX = obs.x + obs.width / 2f
    val anchorY = (obs.y + obs.height) * obliqueYScale
    val spriteScale = obs.width / TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX
    val drawLeft = anchorX - TEMP_EARTH_BOULDER_ANCHOR_X_PX * spriteScale
    val drawTop = anchorY - TEMP_EARTH_BOULDER_ANCHOR_Y_PX * spriteScale
    val drawWidth = bitmapWidthPx * spriteScale
    val drawHeight = bitmapHeightPx * spriteScale
    return BoulderSpritePlacement(
        anchorX = anchorX,
        anchorY = anchorY,
        spriteScale = spriteScale,
        drawLeft = drawLeft,
        drawTop = drawTop,
        drawWidth = drawWidth,
        drawHeight = drawHeight
    )
}

internal fun loadTempEarthBoulderBitmap(context: Context): ImageBitmap? {
    val options = BitmapFactory.Options().apply {
        inScaled = false
    }
    val bitmap = BitmapFactory.decodeResource(
        context.resources,
        R.drawable.tmp_earth_prop_boulder_01,
        options
    ) ?: return null
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    return bitmap.asImageBitmap()
}

private fun computeCameraZoom(minDimension: Float): Float =
    (minDimension / 485f).coerceIn(1.60f, 2.25f)

private data class DepthSprite(
    val sortY: Float,
    val draw: DrawScope.() -> Unit
)

@Composable
fun WorldCanvas(
    frame: GameWorldFrame,
    textScaleFactor: Float = 1.0f,
    onTapWorld: (Vec2) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val damageStyle = remember(textScaleFactor) {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (11f * textScaleFactor).sp
        )
    }
    val labelStyle = remember(textScaleFactor) {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = (9.5f * textScaleFactor).sp
        )
    }

    val latestPlayerPos by rememberUpdatedState(frame.playerPos)
    val latestOnTapWorld by rememberUpdatedState(onTapWorld)
    val context = LocalContext.current
    val useTempEarthFloor = shouldUseTempEarthFloorTexture(frame.zone.id)
    val tempEarthFloorBrush = remember(context, useTempEarthFloor) {
        if (useTempEarthFloor) createTempEarthFloorBrush(context) else null
    }
    val useTempEarthBoulder = shouldUseTempEarthBoulderInZone(frame.zone.id)
    val tempEarthBoulderBitmap = remember(context, useTempEarthBoulder) {
        if (useTempEarthBoulder) loadTempEarthBoulderBitmap(context) else null
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(frame.zone.id) {
                detectTapGestures { offset ->
                    val minDim = min(size.width, size.height).toFloat()
                    val cameraZoom = computeCameraZoom(minDim)
                    val worldX = (offset.x - size.width / 2f) / cameraZoom + latestPlayerPos.x
                    val worldY = (offset.y - size.height / 2f) / (cameraZoom * OBLIQUE_Y_SCALE) + latestPlayerPos.y
                    latestOnTapWorld(Vec2(worldX, worldY))
                }
            }
    ) {
        val shakeOffset = if (frame.screenShake > 0.2f) {
            Offset(
                x = sin(frame.screenShake * 19f) * frame.screenShake,
                y = cos(frame.screenShake * 23f) * frame.screenShake
            )
        } else {
            Offset.Zero
        }

        // Deep void exterior
        drawRect(color = ObsidianVoid)

        val cameraZoom = computeCameraZoom(size.minDimension)

        // LAYER 1: 60-degree tilted ground plane (foreshortened floor, cliff drops, floor seals & telegraphs)
        withTransform({
            translate(left = size.width / 2f, top = size.height / 2f)
            scale(scaleX = cameraZoom, scaleY = cameraZoom * OBLIQUE_Y_SCALE, pivot = Offset.Zero)
            translate(
                left = -frame.playerPos.x - shakeOffset.x,
                top = -frame.playerPos.y - shakeOffset.y
            )
        }) {
            val rects = frame.zone.walkableRects

            // 1a. Extruded cliff drop face beneath walkable platforms for 60° depth
            rects.forEach { r ->
                drawRect(
                    color = Color(0xFF070910),
                    topLeft = Offset(r.x - 4f, r.y + 12f),
                    size = Size(r.width + 8f, r.height + 16f)
                )
            }
            rects.forEach { r ->
                drawRect(
                    color = frame.zone.groundAccentColorArgb.toComposeColor().copy(alpha = 0.72f),
                    topLeft = Offset(r.x - 4f, r.y + 6f),
                    size = Size(r.width + 8f, r.height + 12f)
                )
            }
            rects.forEach { r ->
                drawRect(
                    color = frame.zone.particleColorArgb.toComposeColor().copy(alpha = 0.58f),
                    topLeft = Offset(r.x - 4f, r.y - 4f),
                    size = Size(r.width + 8f, r.height + 8f)
                )
            }

            // 1b. Interior shaped floor (solid fallback always rendered first)
            rects.forEach { r ->
                drawRect(
                    color = frame.zone.groundBaseColorArgb.toComposeColor(),
                    topLeft = Offset(r.x, r.y),
                    size = Size(r.width, r.height)
                )
            }

            if (tempEarthFloorBrush != null) {
                // 1c (dev experiment). Repeating world-space overhead flagstone texture.
                // Layer 1's withTransform already applies OBLIQUE_Y_SCALE = 0.78f once.
                rects.forEach { r ->
                    drawRect(
                        brush = tempEarthFloorBrush,
                        topLeft = Offset(r.x, r.y),
                        size = Size(r.width, r.height)
                    )
                }
            } else {
                // 1c. Stone tile grid across walkable floor
                val tileStep = 70f
                rects.forEach { r ->
                    var gx = ((r.x / tileStep).toInt() + 1) * tileStep
                    while (gx < r.x + r.width) {
                        drawLine(
                            color = frame.zone.groundAccentColorArgb.toComposeColor().copy(alpha = 0.42f),
                            start = Offset(gx, r.y),
                            end = Offset(gx, r.y + r.height),
                            strokeWidth = 1.4f
                        )
                        gx += tileStep
                    }
                    var gy = ((r.y / tileStep).toInt() + 1) * tileStep
                    while (gy < r.y + r.height) {
                        drawLine(
                            color = frame.zone.groundAccentColorArgb.toComposeColor().copy(alpha = 0.42f),
                            start = Offset(r.x, gy),
                            end = Offset(r.x + r.width, gy),
                            strokeWidth = 1.4f
                        )
                        gy += tileStep
                    }
                }
            }

            if (frame.zone.id == ZoneId.FINAL_SANCTUM.name) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF332054).copy(alpha = 0.48f), Color.Transparent),
                        center = Offset(460f, 540f),
                        radius = 360f
                    ),
                    radius = 360f,
                    center = Offset(460f, 540f)
                )
            }

            // 2. Ambient particles on ground plane
            frame.ambientParticles.forEach { pt ->
                drawDiamond(
                    center = Offset(pt.position.x, pt.position.y),
                    radius = pt.size,
                    color = pt.colorArgb.toComposeColor().copy(alpha = pt.alpha)
                )
            }

            // 3. Cardinal Exits (ground threshold seals)
            frame.zone.exits.forEach { exit ->
                val center = Offset(exit.position.x, exit.position.y)
                val exitColor = exit.accentColorArgb.toComposeColor()
                drawDiamond(
                    center = center,
                    radius = exit.radius * 0.88f,
                    color = exitColor.copy(alpha = 0.20f)
                )
                drawDiamondOutline(
                    center = center,
                    radius = exit.radius * 0.88f,
                    color = exitColor.copy(alpha = 0.92f),
                    strokeWidth = 2.8f
                )
                drawDiamondOutline(
                    center = center,
                    radius = exit.radius * 0.56f,
                    color = exitColor.copy(alpha = 0.50f),
                    strokeWidth = 1.6f
                )
            }

            // 4. Interactable floor rings
            frame.zone.interactables.forEach { node ->
                val center = Offset(node.position.x, node.position.y)
                val ringColor = if (node.type == InteractableType.MIRROR_PORTAL) {
                    if (frame.unlockedSigilsCount >= 4) BurnishedGold else Color(0xFF4B5563)
                } else {
                    node.accentColorArgb.toComposeColor()
                }
                drawCircle(
                    color = ringColor.copy(alpha = 0.16f),
                    radius = node.radius,
                    center = center
                )
                drawCircle(
                    color = ringColor.copy(alpha = 0.45f),
                    radius = node.radius * 0.72f,
                    center = center,
                    style = Stroke(width = 1.6f)
                )
            }

            // 5. Ground Effects & Telegraphs (exact circular hitboxes projected cleanly onto 60° plane)
            frame.groundEffects.forEach { eff ->
                drawGroundEffect(eff, Offset(eff.position.x, eff.position.y))
            }
        }

        // LAYER 2 & 3: Upright 3/4 oblique world props, structures, characters, projectiles & labels
        withTransform({
            translate(left = size.width / 2f, top = size.height / 2f)
            scale(scaleX = cameraZoom, scaleY = cameraZoom, pivot = Offset.Zero)
            translate(
                left = -frame.playerPos.x - shakeOffset.x,
                top = -(frame.playerPos.y + shakeOffset.y) * OBLIQUE_Y_SCALE
            )
        }) {
            val depthSprites = ArrayList<DepthSprite>(
                frame.zone.obstacles.size +
                    frame.zone.interactables.size +
                    frame.enemies.size + 1
            )

            // Obstacles sorted by their front base edge
            frame.zone.obstacles.forEach { obs ->
                val bottomY = (obs.y + obs.height) * OBLIQUE_Y_SCALE
                val boulderBitmap = if (
                    tempEarthBoulderBitmap != null &&
                    shouldUseTempEarthBoulderForObstacle(frame.zone.id, obs)
                ) {
                    tempEarthBoulderBitmap
                } else {
                    null
                }
                depthSprites += DepthSprite(bottomY) {
                    if (boulderBitmap != null) {
                        drawTempEarthBoulderOblique(obs, boulderBitmap)
                    } else {
                        drawObstacleOblique(obs, frame.zone.groundAccentColorArgb.toComposeColor())
                    }
                }
            }

            // Upright Interactables
            frame.zone.interactables.forEach { node ->
                val groundAnchor = Offset(node.position.x, node.position.y * OBLIQUE_Y_SCALE)
                depthSprites += DepthSprite(groundAnchor.y) {
                    drawInteractableOblique(node, groundAnchor, frame)
                }
            }

            // Upright Enemies
            frame.enemies.forEach { enemy ->
                val groundAnchor = Offset(enemy.position.x, enemy.position.y * OBLIQUE_Y_SCALE)
                depthSprites += DepthSprite(groundAnchor.y) {
                    drawEnemyOblique(enemy, groundAnchor)
                }
            }

            // Upright Hero
            val heroAnchor = Offset(frame.playerPos.x, frame.playerPos.y * OBLIQUE_Y_SCALE)
            depthSprites += DepthSprite(heroAnchor.y) {
                drawPlayerOblique(frame, heroAnchor)
            }

            depthSprites.sortBy { it.sortY }
            depthSprites.forEach { sprite ->
                sprite.draw(this)
            }

            // Projectiles flying cleanly above tilted floor
            frame.projectiles.forEach { proj ->
                drawProjectileOblique(proj)
            }

            // Exit & Interactable Labels (non-squashed, revealed only on tap or proximity)
            frame.zone.exits.forEach { exit ->
                val exitId = "exit_${exit.targetZone}"
                val showLabel = frame.playerPos.distanceTo(exit.position) <= exit.radius + 68f ||
                    frame.tappedEntityId == exitId
                if (showLabel) {
                    val anchor = Offset(exit.position.x, exit.position.y * OBLIQUE_Y_SCALE)
                    drawLabel(
                        textMeasurer = textMeasurer,
                        text = exit.label,
                        center = anchor + Offset(0f, exit.radius * OBLIQUE_Y_SCALE + 12f),
                        color = exit.accentColorArgb.toComposeColor(),
                        style = labelStyle
                    )
                }
            }

            frame.zone.interactables.forEach { node ->
                val showLabel = frame.playerPos.distanceTo(node.position) <= node.radius + 68f ||
                    frame.tappedEntityId == node.id
                if (showLabel) {
                    val anchor = Offset(node.position.x, node.position.y * OBLIQUE_Y_SCALE)
                    if (node.type == InteractableType.MIRROR_PORTAL) {
                        val unlocked = frame.unlockedSigilsCount >= 4
                        drawLabel(
                            textMeasurer = textMeasurer,
                            text = if (unlocked) "Mirror Portal (OPEN)" else "Portal (${frame.unlockedSigilsCount}/4 Sigils)",
                            center = anchor + Offset(0f, -64f),
                            color = if (unlocked) BurnishedGold else ParchmentInk,
                            style = labelStyle
                        )
                    } else {
                        drawLabel(
                            textMeasurer = textMeasurer,
                            text = node.label,
                            center = anchor + Offset(0f, -46f),
                            color = ParchmentInk,
                            style = labelStyle
                        )
                    }
                }
            }

            // Floating Combat Text
            frame.floatingTexts.forEach { ft ->
                val alpha = (ft.remainingSec / ft.totalSec).coerceIn(0f, 1f)
                val pos = Offset(ft.position.x, ft.position.y * OBLIQUE_Y_SCALE - 18f)
                drawLabel(
                    textMeasurer = textMeasurer,
                    text = ft.text,
                    center = pos,
                    color = ft.colorArgb.toComposeColor().copy(alpha = alpha),
                    style = damageStyle
                )
            }
        }
    }
}

private fun DrawScope.drawInteractableOblique(
    node: InteractableNode,
    anchor: Offset,
    frame: GameWorldFrame
) {
    when (node.type) {
        InteractableType.MIRROR_PORTAL -> {
            val unlocked = frame.unlockedSigilsCount >= 4
            val portalColor = if (unlocked) BurnishedGold else Color(0xFF4B5563)

            // Shadow plinth on floor
            drawOval(
                color = Color.Black.copy(alpha = 0.50f),
                topLeft = anchor + Offset(-32f, -6f),
                size = Size(64f, 20f)
            )
            // Upright stone archway
            val archW = 48f
            val archH = 54f
            val archOuter = Path().apply {
                moveTo(anchor.x - archW / 2f, anchor.y + 2f)
                lineTo(anchor.x - archW / 2f, anchor.y - archH * 0.58f)
                quadraticTo(anchor.x, anchor.y - archH * 1.15f, anchor.x + archW / 2f, anchor.y - archH * 0.58f)
                lineTo(anchor.x + archW / 2f, anchor.y + 2f)
                close()
            }
            drawPath(archOuter, color = ObsidianVoid)
            drawPath(archOuter, color = portalColor, style = Stroke(width = if (unlocked) 3.4f else 2.2f))

            // Inner mirror surface
            val innerW = 30f
            val innerH = 38f
            val archInner = Path().apply {
                moveTo(anchor.x - innerW / 2f, anchor.y)
                lineTo(anchor.x - innerW / 2f, anchor.y - innerH * 0.56f)
                quadraticTo(anchor.x, anchor.y - innerH * 1.1f, anchor.x + innerW / 2f, anchor.y - innerH * 0.56f)
                lineTo(anchor.x + innerW / 2f, anchor.y)
                close()
            }
            drawPath(
                archInner,
                color = if (unlocked) BurnishedGold.copy(alpha = 0.34f) else Color(0xFF1F2433)
            )
            if (unlocked) {
                drawDiamond(center = anchor + Offset(0f, -20f), radius = 11f, color = BurnishedGold.copy(alpha = 0.85f))
            }

            // 4 element-specific cardinal sigil lights orbiting the archway
            val cardinalPips = listOf(
                Triple(ElementType.AIR, Offset(0f, -52f), AirYellow),
                Triple(ElementType.WATER, Offset(32f, -22f), WaterBlue),
                Triple(ElementType.FIRE, Offset(-32f, -22f), FireRed),
                Triple(ElementType.EARTH, Offset(0f, 8f), EarthGreen)
            )
            cardinalPips.forEach { (elem, off, pipColor) ->
                val lit = elem in frame.unlockedSigilElements
                drawDiamond(
                    center = anchor + off,
                    radius = if (lit) 6.2f else 4.5f,
                    color = if (lit) pipColor else Color(0xFF374151)
                )
                if (lit) {
                    drawDiamondOutline(
                        center = anchor + off,
                        radius = 7.8f,
                        color = Color.White.copy(alpha = 0.78f),
                        strokeWidth = 1.4f
                    )
                }
            }
        }

        InteractableType.ELDER_DIALOGUE,
        InteractableType.PYRE_HERMIT -> {
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-16f, -4f),
                size = Size(32f, 12f)
            )
            val robe = Path().apply {
                moveTo(anchor.x, anchor.y - 34f)
                lineTo(anchor.x + 14f, anchor.y + 2f)
                lineTo(anchor.x - 14f, anchor.y + 2f)
                close()
            }
            drawPath(robe, color = Color(0xFF1F2437))
            drawPath(robe, color = node.accentColorArgb.toComposeColor(), style = Stroke(width = 2.4f))
            drawCircle(color = ObsidianVoid, radius = 8f, center = anchor + Offset(0f, -34f))
            drawCircle(color = node.accentColorArgb.toComposeColor(), radius = 8f, center = anchor + Offset(0f, -34f), style = Stroke(width = 2.2f))
            // Staff
            drawLine(
                color = BurnishedGold,
                start = anchor + Offset(14f, 2f),
                end = anchor + Offset(16f, -36f),
                strokeWidth = 2.2f
            )
            drawDiamond(center = anchor + Offset(16f, -38f), radius = 4.2f, color = node.accentColorArgb.toComposeColor())
        }

        InteractableType.HEARTH_FOUNTAIN -> {
            val nodeAccent = node.accentColorArgb.toComposeColor()
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-24f, -6f),
                size = Size(48f, 18f)
            )
            // Stone basin wall + glowing water rim
            drawRect(
                color = Color(0xFF283044),
                topLeft = anchor + Offset(-19f, -18f),
                size = Size(38f, 18f)
            )
            drawRect(
                color = nodeAccent,
                topLeft = anchor + Offset(-19f, -18f),
                size = Size(38f, 18f),
                style = Stroke(width = 2.2f)
            )
            drawOval(
                color = nodeAccent.copy(alpha = 0.55f),
                topLeft = anchor + Offset(-17f, -24f),
                size = Size(34f, 12f)
            )
            drawDiamond(center = anchor + Offset(0f, -28f), radius = 7f, color = nodeAccent)
        }

        InteractableType.SPELLWRIGHT_ALTAR -> {
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-20f, -5f),
                size = Size(40f, 14f)
            )
            drawRect(
                color = Color(0xFF252A3D),
                topLeft = anchor + Offset(-16f, -22f),
                size = Size(32f, 22f)
            )
            drawRect(
                color = node.accentColorArgb.toComposeColor(),
                topLeft = anchor + Offset(-16f, -22f),
                size = Size(32f, 22f),
                style = Stroke(width = 2.2f)
            )
            drawDiamond(center = anchor + Offset(0f, -32f), radius = 9f, color = BurnishedGold)
        }

        InteractableType.LORE_TABLET -> {
            val nodeAccent = node.accentColorArgb.toComposeColor()
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-16f, -4f),
                size = Size(32f, 12f)
            )
            val stele = Path().apply {
                moveTo(anchor.x - 12f, anchor.y)
                lineTo(anchor.x - 10f, anchor.y - 34f)
                lineTo(anchor.x, anchor.y - 42f)
                lineTo(anchor.x + 10f, anchor.y - 34f)
                lineTo(anchor.x + 12f, anchor.y)
                close()
            }
            drawPath(stele, color = Color(0xFF1F2738))
            drawPath(stele, color = nodeAccent, style = Stroke(width = 2.4f))
            drawDiamond(center = anchor + Offset(0f, -22f), radius = 5.5f, color = nodeAccent)
        }

        InteractableType.TRAINING_CONTROLLER -> {
            val nodeAccent = node.accentColorArgb.toComposeColor()
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-20f, -5f),
                size = Size(40f, 14f)
            )
            // Compact stone console base
            drawRect(
                color = Color(0xFF1D2434),
                topLeft = anchor + Offset(-16f, -14f),
                size = Size(32f, 14f)
            )
            drawRect(
                color = nodeAccent.copy(alpha = 0.85f),
                topLeft = anchor + Offset(-16f, -14f),
                size = Size(32f, 14f),
                style = Stroke(width = 2f)
            )
            // Angled slate plinth
            val plinth = Path().apply {
                moveTo(anchor.x - 13f, anchor.y - 14f)
                lineTo(anchor.x - 10f, anchor.y - 28f)
                lineTo(anchor.x + 10f, anchor.y - 28f)
                lineTo(anchor.x + 13f, anchor.y - 14f)
                close()
            }
            drawPath(plinth, color = Color(0xFF283146))
            drawPath(plinth, color = NeutralGrayReadyBorder, style = Stroke(width = 1.8f))
            // Neutral diamond selector crest above plinth
            drawDiamond(center = anchor + Offset(0f, -36f), radius = 7.5f, color = nodeAccent)
            drawDiamondOutline(
                center = anchor + Offset(0f, -36f),
                radius = 10f,
                color = NeutralGrayReadyBorder.copy(alpha = 0.9f),
                strokeWidth = 1.5f
            )
        }
    }
}

private fun DrawScope.drawProjectileOblique(proj: ProjectileEntity) {
    val p = Offset(proj.position.x, proj.position.y * OBLIQUE_Y_SCALE - 11f)
    val angle = atan2(proj.velocity.y * OBLIQUE_Y_SCALE, proj.velocity.x) * (180f / PI.toFloat())
    when (proj.visual) {
        ProjectileVisual.BEAM -> {
            rotate(degrees = angle, pivot = p) {
                val len = proj.radius * 2.6f
                val halfH = proj.radius * 0.42f
                val lance = Path().apply {
                    moveTo(p.x + len, p.y)
                    lineTo(p.x - len * 0.7f, p.y - halfH)
                    lineTo(p.x - len * 0.45f, p.y)
                    lineTo(p.x - len * 0.7f, p.y + halfH)
                    close()
                }
                drawPath(path = lance, color = proj.element.composeColor)
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(p.x - len * 0.45f, p.y),
                    end = Offset(p.x + len * 0.85f, p.y),
                    strokeWidth = 3f
                )
            }
        }

        ProjectileVisual.CONE -> {
            rotate(degrees = angle, pivot = p) {
                val r = proj.radius * 1.45f
                drawArc(
                    color = proj.element.composeColor.copy(alpha = 0.42f),
                    startAngle = -42f,
                    sweepAngle = 84f,
                    useCenter = true,
                    topLeft = Offset(p.x - r, p.y - r),
                    size = Size(r * 2f, r * 2f)
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.82f),
                    startAngle = -42f,
                    sweepAngle = 84f,
                    useCenter = false,
                    topLeft = Offset(p.x - r, p.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = 3f)
                )
            }
        }

        ProjectileVisual.ORB -> {
            drawCircle(
                color = proj.element.composeColor.copy(alpha = 0.35f),
                radius = proj.radius * 1.5f,
                center = p
            )
            drawCircle(
                color = proj.element.composeColor,
                radius = proj.radius * 0.95f,
                center = p
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = proj.radius * 0.48f,
                center = p
            )
        }

        ProjectileVisual.SHARD -> {
            rotate(degrees = angle, pivot = p) {
                val shard = Path().apply {
                    moveTo(p.x + proj.radius * 1.45f, p.y)
                    lineTo(p.x - proj.radius * 0.65f, p.y - proj.radius * 0.65f)
                    lineTo(p.x - proj.radius * 0.2f, p.y)
                    lineTo(p.x - proj.radius * 0.65f, p.y + proj.radius * 0.65f)
                    close()
                }
                drawPath(path = shard, color = proj.element.composeColor)
                drawPath(path = shard, color = Color.White.copy(alpha = 0.78f), style = Stroke(width = 1.6f))
            }
        }

        ProjectileVisual.BOULDER -> {
            val r = proj.radius
            val rockPath = Path().apply {
                moveTo(p.x - r * 0.72f, p.y - r * 0.42f)
                lineTo(p.x - r * 0.12f, p.y - r * 0.94f)
                lineTo(p.x + r * 0.66f, p.y - r * 0.58f)
                lineTo(p.x + r * 0.96f, p.y + r * 0.12f)
                lineTo(p.x + r * 0.52f, p.y + r * 0.84f)
                lineTo(p.x - r * 0.48f, p.y + r * 0.88f)
                lineTo(p.x - r * 0.94f, p.y + r * 0.22f)
                close()
            }
            // Ground contact shadow beneath the rolling boulder
            drawOval(
                color = Color.Black.copy(alpha = 0.42f),
                topLeft = Offset(p.x - r * 0.9f, p.y + r * 0.55f),
                size = Size(r * 1.8f, r * 0.55f)
            )
            drawPath(path = rockPath, color = Color(0xFF5D5348))
            drawPath(path = rockPath, color = EarthGreen.copy(alpha = 0.75f), style = Stroke(width = 2.4f))
            // Inner stone facet highlight
            drawLine(
                color = ParchmentInk.copy(alpha = 0.45f),
                start = Offset(p.x - r * 0.45f, p.y - r * 0.4f),
                end = Offset(p.x + r * 0.25f, p.y - r * 0.6f),
                strokeWidth = 2.2f
            )
        }
    }
}

private fun DrawScope.drawPlayerOblique(frame: GameWorldFrame, anchor: Offset) {
    val accent = frame.selectedElement.composeColor

    // Ground contact shadow + foreshortened aura ring
    drawOval(
        color = Color.Black.copy(alpha = 0.50f),
        topLeft = anchor + Offset(-19f, -6f),
        size = Size(38f, 14f)
    )
    if (frame.hasteRemainingSec > 0f) {
        drawOval(
            color = WaterBlue.copy(alpha = 0.70f),
            topLeft = anchor + Offset(-27f, -20f),
            size = Size(54f, 40f),
            style = Stroke(width = 2.2f)
        )
    }
    if (frame.wardRemainingSec > 0f) {
        drawOval(
            color = EarthGreen.copy(alpha = 0.90f),
            topLeft = anchor + Offset(-30f, -22f),
            size = Size(60f, 44f),
            style = Stroke(width = 2.8f)
        )
    }
    if (frame.composureRemainingSec > 0f) {
        drawOval(
            color = NeutralGrayReadyBorder.copy(alpha = 0.85f),
            topLeft = anchor + Offset(-25f, -18f),
            size = Size(50f, 36f),
            style = Stroke(width = 2.2f)
        )
    }
    if (frame.stoneguardTempHp > 0 && frame.stoneguardRemainingSec > 0f) {
        drawOval(
            color = EarthGreen.copy(alpha = 0.88f),
            topLeft = anchor + Offset(-31f, -23f),
            size = Size(62f, 46f),
            style = Stroke(width = 3.0f)
        )
    }

    // Directional aim indicator along tilted plane
    val angle = atan2(frame.playerFacing.y * OBLIQUE_Y_SCALE, frame.playerFacing.x) * (180f / PI.toFloat())
    val bodyCenter = anchor + Offset(0f, -15f)
    rotate(degrees = angle, pivot = bodyCenter) {
        val pointer = Path().apply {
            moveTo(bodyCenter.x + 28f, bodyCenter.y)
            lineTo(bodyCenter.x + 15f, bodyCenter.y - 7f)
            lineTo(bodyCenter.x + 15f, bodyCenter.y + 7f)
            close()
        }
        drawPath(pointer, color = accent.copy(alpha = 0.92f))
    }

    // Upright cloaked adventurer figure (reads clearly at 60° angle)
    val cloak = Path().apply {
        moveTo(anchor.x, anchor.y - 34f)
        lineTo(anchor.x + 16f, anchor.y - 3f)
        lineTo(anchor.x, anchor.y + 2f)
        lineTo(anchor.x - 16f, anchor.y - 3f)
        close()
    }
    drawPath(cloak, color = ObsidianVoid)
    drawPath(cloak, color = accent, style = Stroke(width = 3f))

    // Hood / head crest + central gold compass badge
    drawCircle(
        color = Color(0xFF1C2233),
        radius = 8.5f,
        center = anchor + Offset(0f, -31f)
    )
    drawCircle(
        color = accent,
        radius = 8.5f,
        center = anchor + Offset(0f, -31f),
        style = Stroke(width = 2.2f)
    )
    drawDiamond(center = anchor + Offset(0f, -14f), radius = 7.2f, color = BurnishedGold)
}

private fun DrawScope.drawEnemyOblique(enemy: EnemyEntity, anchor: Offset) {
    val r = enemy.radius
    val color = enemy.element.composeColor

    // Ground shadow oval
    drawOval(
        color = Color.Black.copy(alpha = 0.46f),
        topLeft = anchor + Offset(-r * 0.9f, -r * 0.28f),
        size = Size(r * 1.8f, r * 0.62f)
    )

    val hoverLift = if (enemy.isBoss) 16f else 11f
    val bodyCenter = anchor + Offset(0f, -hoverLift)

    if (enemy.sunderTimer > 0f) {
        drawDiamondOutline(
            center = bodyCenter,
            radius = r + 6f,
            color = EarthGreen.copy(alpha = 0.85f),
            strokeWidth = 2.2f
        )
    }

    if (enemy.phase == EnemyAiPhase.WIND_UP) {
        drawCircle(
            color = CrimsonDanger.copy(alpha = 0.82f),
            radius = r + 9f,
            center = bodyCenter,
            style = Stroke(width = 3f)
        )
    }

    val sides = when {
        enemy.isBoss -> 6
        enemy.isMiniBoss -> 5
        else -> 4
    }
    val angleOffset = atan2(enemy.facing.y * OBLIQUE_Y_SCALE, enemy.facing.x)

    // Lower 3D skirt depth shadow shifted slightly downward
    val skirtPath = Path().apply {
        for (i in 0 until sides) {
            val a = angleOffset + (i * 2f * PI.toFloat() / sides)
            val rad = if ((enemy.isBoss || enemy.isMiniBoss) && i % 2 == 0) r * 1.12f else r
            val px = bodyCenter.x + cos(a) * rad
            val py = bodyCenter.y + 8f + sin(a) * rad * 0.88f
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path = skirtPath, color = Color(0xFF0E111B))

    val topPath = Path().apply {
        for (i in 0 until sides) {
            val a = angleOffset + (i * 2f * PI.toFloat() / sides)
            val rad = if ((enemy.isBoss || enemy.isMiniBoss) && i % 2 == 0) r * 1.12f else r
            val px = bodyCenter.x + cos(a) * rad
            val py = bodyCenter.y + sin(a) * rad * 0.88f
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }

    val fill = when {
        enemy.staggerTimer > 0f -> Color(0xFF4B5563)
        enemy.burnTimer > 0f -> Color(0xFF451A1A)
        else -> Color(0xFF1A1F2E)
    }
    drawPath(path = topPath, color = fill)
    drawPath(
        path = topPath,
        color = when {
            enemy.isBoss -> BurnishedGold
            enemy.isMiniBoss -> Color.White
            else -> color
        },
        style = Stroke(width = if (enemy.isBoss || enemy.isMiniBoss) 3.4f else 2.5f)
    )
    if (enemy.isTrainingTarget) {
        drawCircle(
            color = ParchmentInk.copy(alpha = 0.85f),
            radius = r * 0.56f,
            center = bodyCenter,
            style = Stroke(width = 1.8f)
        )
    }
    drawDiamond(center = bodyCenter, radius = r * 0.36f, color = color)

    val barW = r * 2.1f
    val barH = 5f
    val barTopLeft = bodyCenter + Offset(-barW / 2f, -r - 13f)
    drawRect(color = ObsidianVoid, topLeft = barTopLeft, size = Size(barW, barH))
    val ratio = (enemy.hp.toFloat() / enemy.maxHp.toFloat()).coerceIn(0f, 1f)
    drawRect(
        color = if (enemy.isBoss || enemy.isMiniBoss) BurnishedGold else CrimsonDanger,
        topLeft = barTopLeft,
        size = Size(barW * ratio, barH)
    )
}

private fun DrawScope.drawTempEarthBoulderOblique(
    obs: ObstacleRect,
    boulderBitmap: ImageBitmap
) {
    val placement = computeTempEarthBoulderPlacement(
        obs = obs,
        bitmapWidthPx = boulderBitmap.width,
        bitmapHeightPx = boulderBitmap.height
    )

    // Soft elliptical ground contact shadow instead of a rectangular pillar shadow
    val shadowW = obs.width * 0.90f
    val shadowH = obs.height * 0.26f
    drawOval(
        color = Color.Black.copy(alpha = 0.36f),
        topLeft = Offset(
            x = placement.anchorX - shadowW / 2f,
            y = placement.anchorY - shadowH * 0.58f
        ),
        size = Size(shadowW, shadowH)
    )

    // Uniform scale anchored at the boulder's front-contact point; no ground foreshortening on the sprite.
    withTransform({
        translate(left = placement.drawLeft, top = placement.drawTop)
        scale(scaleX = placement.spriteScale, scaleY = placement.spriteScale, pivot = Offset.Zero)
    }) {
        drawImage(
            image = boulderBitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(boulderBitmap.width, boulderBitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(boulderBitmap.width, boulderBitmap.height),
            filterQuality = FilterQuality.Low
        )
    }
}

private fun DrawScope.drawObstacleOblique(obs: ObstacleRect, accent: Color) {
    val baseTop = obs.y * OBLIQUE_Y_SCALE
    val baseHeight = obs.height * OBLIQUE_Y_SCALE
    val baseBottom = baseTop + baseHeight

    val extrudeH = when (obs.kind) {
        ObstacleKind.OBSIDIAN_SPIRE -> 36f
        ObstacleKind.TOWN_HOUSE -> 30f
        ObstacleKind.CASTLE_WALL -> 28f
        ObstacleKind.SHARP_TREE -> 26f
        ObstacleKind.STONE_PILLAR -> 24f
        ObstacleKind.CORAL_REEF -> 20f
    }

    val roofFill = when (obs.kind) {
        ObstacleKind.TOWN_HOUSE -> Color(0xFF333B54)
        ObstacleKind.CASTLE_WALL -> Color(0xFF31405A)
        ObstacleKind.CORAL_REEF -> Color(0xFF1A526E)
        ObstacleKind.OBSIDIAN_SPIRE -> Color(0xFF241B33)
        ObstacleKind.SHARP_TREE -> Color(0xFF1E4442)
        ObstacleKind.STONE_PILLAR -> Color(0xFF32384B)
    }
    val wallFaceFill = when (obs.kind) {
        ObstacleKind.TOWN_HOUSE -> Color(0xFF202638)
        ObstacleKind.CASTLE_WALL -> Color(0xFF1E283A)
        ObstacleKind.CORAL_REEF -> Color(0xFF12384C)
        ObstacleKind.OBSIDIAN_SPIRE -> Color(0xFF140F1D)
        ObstacleKind.SHARP_TREE -> Color(0xFF2D221E)
        ObstacleKind.STONE_PILLAR -> Color(0xFF212634)
    }
    val edge = when (obs.kind) {
        ObstacleKind.TOWN_HOUSE -> BurnishedGold.copy(alpha = 0.62f)
        ObstacleKind.CASTLE_WALL -> Color(0xFF60A5FA).copy(alpha = 0.62f)
        ObstacleKind.CORAL_REEF -> Color(0xFF2DD4BF).copy(alpha = 0.68f)
        ObstacleKind.OBSIDIAN_SPIRE -> Color(0xFFA855F7).copy(alpha = 0.64f)
        ObstacleKind.SHARP_TREE -> Color(0xFF34D399).copy(alpha = 0.62f)
        ObstacleKind.STONE_PILLAR -> accent.copy(alpha = 0.82f)
    }

    // Cast ground shadow
    drawRect(
        color = Color.Black.copy(alpha = 0.40f),
        topLeft = Offset(obs.x + 8f, baseTop + 7f),
        size = Size(obs.width, baseHeight + 4f)
    )

    // Front vertical wall face (connects roof bottom down to ground footprint bottom)
    drawRect(
        color = wallFaceFill,
        topLeft = Offset(obs.x, baseBottom - extrudeH),
        size = Size(obs.width, extrudeH)
    )
    drawRect(
        color = edge.copy(alpha = 0.55f),
        topLeft = Offset(obs.x, baseBottom - extrudeH),
        size = Size(obs.width, extrudeH),
        style = Stroke(width = 2f)
    )

    // Extra front facade details
    if (obs.kind == ObstacleKind.TOWN_HOUSE) {
        val doorW = (obs.width * 0.24f).coerceAtLeast(14f)
        val doorH = extrudeH * 0.68f
        drawRect(
            color = ObsidianVoid,
            topLeft = Offset(obs.x + obs.width * 0.5f - doorW / 2f, baseBottom - doorH),
            size = Size(doorW, doorH)
        )
    }

    // Roof / top face shifted upward by extrudeH
    val roofTop = baseTop - extrudeH
    drawRect(
        color = roofFill,
        topLeft = Offset(obs.x, roofTop),
        size = Size(obs.width, baseHeight)
    )
    drawRect(
        color = edge,
        topLeft = Offset(obs.x, roofTop),
        size = Size(obs.width, baseHeight),
        style = Stroke(width = 2.4f)
    )

    // Top bevel & architectural crown
    drawLine(
        color = edge.copy(alpha = 0.45f),
        start = Offset(obs.x + 6f, roofTop + 6f),
        end = Offset(obs.x + obs.width - 6f, roofTop + 6f),
        strokeWidth = 2f
    )
    if (obs.kind == ObstacleKind.OBSIDIAN_SPIRE) {
        val apex = Offset(obs.x + obs.width / 2f, roofTop - 16f)
        val spire = Path().apply {
            moveTo(apex.x, apex.y)
            lineTo(obs.x + obs.width - 6f, roofTop + baseHeight * 0.65f)
            lineTo(obs.x + 6f, roofTop + baseHeight * 0.65f)
            close()
        }
        drawPath(spire, color = Color(0xFF2D1E46))
        drawPath(spire, color = edge, style = Stroke(width = 2f))
    } else if (obs.kind == ObstacleKind.SHARP_TREE) {
        drawDiamond(
            center = Offset(obs.x + obs.width / 2f, roofTop + baseHeight * 0.35f),
            radius = min(obs.width, baseHeight) * 0.45f,
            color = Color(0xFF1F4E46)
        )
        drawDiamondOutline(
            center = Offset(obs.x + obs.width / 2f, roofTop + baseHeight * 0.35f),
            radius = min(obs.width, baseHeight) * 0.45f,
            color = edge,
            strokeWidth = 2f
        )
    }
}

private fun DrawScope.drawGroundEffect(eff: GroundEffectEntity, center: Offset) {
    val progress = (1f - (eff.remainingSec / eff.totalSec).coerceIn(0f, 1f))
    when (eff.kind) {
        GroundEffectKind.SPELL_TELEGRAPH -> {
            val baseColor = if (eff.fromPlayer) eff.element.composeColor else CrimsonDanger
            drawCircle(
                color = baseColor.copy(alpha = 0.14f),
                radius = eff.radius,
                center = center
            )
            drawCircle(
                color = baseColor.copy(alpha = 0.88f),
                radius = eff.radius,
                center = center,
                style = Stroke(width = 2.5f)
            )
            drawCircle(
                color = baseColor.copy(alpha = 0.32f),
                radius = eff.radius * progress,
                center = center
            )
        }

        GroundEffectKind.CLEAVE_ARC -> {
            val angle = atan2(eff.facing.y, eff.facing.x) * (180f / PI.toFloat())
            drawArc(
                color = eff.element.composeColor.copy(alpha = 0.52f * (1f - progress)),
                startAngle = angle - 58f,
                sweepAngle = 116f,
                useCenter = true,
                topLeft = center - Offset(eff.radius, eff.radius),
                size = Size(eff.radius * 2f, eff.radius * 2f)
            )
        }

        GroundEffectKind.RECT_SLASH -> {
            val alpha = (1f - progress).coerceIn(0f, 1f)
            val angle = atan2(eff.facing.y, eff.facing.x) * (180f / PI.toFloat())
            val len = if (eff.length > 0f) eff.length else eff.radius
            val w = if (eff.width > 0f) eff.width else eff.radius * 0.6f
            val baseColor = eff.element.composeColor
            rotate(degrees = angle, pivot = center) {
                drawRect(
                    color = baseColor.copy(alpha = 0.38f * alpha),
                    topLeft = Offset(center.x, center.y - w / 2f),
                    size = Size(len, w)
                )
                drawRect(
                    color = ParchmentInk.copy(alpha = 0.85f * alpha),
                    topLeft = Offset(center.x, center.y - w / 2f),
                    size = Size(len, w),
                    style = Stroke(width = 2.0f)
                )
            }
        }

        GroundEffectKind.RECT_PREP -> {
            val angle = atan2(eff.facing.y, eff.facing.x) * (180f / PI.toFloat())
            val len = if (eff.length > 0f) eff.length else eff.radius
            val w = if (eff.width > 0f) eff.width else eff.radius * 0.6f
            val baseColor = if (eff.fromPlayer) eff.element.composeColor else CrimsonDanger
            rotate(degrees = angle, pivot = center) {
                drawRect(
                    color = baseColor.copy(alpha = 0.14f),
                    topLeft = Offset(center.x, center.y - w / 2f),
                    size = Size(len, w)
                )
                drawRect(
                    color = baseColor.copy(alpha = 0.34f),
                    topLeft = Offset(center.x, center.y - w / 2f),
                    size = Size(len * progress, w)
                )
                drawRect(
                    color = baseColor.copy(alpha = 0.90f),
                    topLeft = Offset(center.x, center.y - w / 2f),
                    size = Size(len, w),
                    style = Stroke(width = 2.2f)
                )
            }
        }

        GroundEffectKind.RADIAL_BURST -> {
            val alpha = (1f - progress).coerceIn(0f, 1f)
            drawCircle(
                color = eff.element.composeColor.copy(alpha = 0.25f * alpha),
                radius = eff.radius * (0.4f + 0.6f * progress),
                center = center
            )
            drawCircle(
                color = eff.element.composeColor.copy(alpha = 0.9f * alpha),
                radius = eff.radius * (0.4f + 0.6f * progress),
                center = center,
                style = Stroke(width = 3.8f)
            )
        }

        GroundEffectKind.SCORCH_ZONE,
        GroundEffectKind.LAIR_STAGNATION,
        GroundEffectKind.LAIR_UNDERTOW,
        GroundEffectKind.LAIR_OBSESSION,
        GroundEffectKind.LAIR_TYRANNY -> {
            val alpha = (eff.remainingSec / eff.totalSec).coerceIn(0.15f, 0.85f)
            drawCircle(
                color = eff.element.composeColor.copy(alpha = 0.16f * alpha),
                radius = eff.radius,
                center = center
            )
            drawCircle(
                color = eff.element.composeColor.copy(alpha = 0.72f * alpha),
                radius = eff.radius,
                center = center,
                style = Stroke(width = 2.5f)
            )
        }
    }
}

private fun DrawScope.drawDiamond(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path = path, color = color)
}

private fun DrawScope.drawDiamondOutline(
    center: Offset,
    radius: Float,
    color: Color,
    strokeWidth: Float
) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path = path, color = color, style = Stroke(width = strokeWidth))
}

private fun DrawScope.drawLabel(
    textMeasurer: TextMeasurer,
    text: String,
    center: Offset,
    color: Color,
    style: TextStyle
) {
    val layout = textMeasurer.measure(text = text, style = style.copy(color = color))
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            x = center.x - layout.size.width / 2f,
            y = center.y - layout.size.height / 2f
        )
    )
}
