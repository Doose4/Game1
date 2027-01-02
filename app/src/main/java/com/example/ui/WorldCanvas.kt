package com.example.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.GameWorldFrame
import com.example.game.GroundEffectEntity
import com.example.game.GroundEffectKind
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.ui.rendering.EnvironmentRenderer
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ProjectileEntity
import com.example.game.ProjectileVisual
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.ui.rendering.CachedVisualAsset
import com.example.ui.rendering.CharacterAnimState
import com.example.ui.rendering.CharacterAssetRegistry
import com.example.ui.rendering.CharacterLayerSet
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.CharacterSpriteSheetSpec
import com.example.ui.rendering.DEFAULT_OBLIQUE_Y_SCALE
import com.example.ui.rendering.DefaultAndroidVisualAssetDecoder
import com.example.ui.rendering.FacingCardinal
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.ResolvedCharacterFrame
import com.example.ui.rendering.SpritePlacement
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualAssetRegistry
import com.example.ui.rendering.VisualAssetSpec
import com.example.ui.rendering.computeCameraZoom
import com.example.ui.rendering.computeSpritePlacement
import com.example.ui.rendering.computeViewportBounds
import com.example.ui.rendering.isEnemyVisible
import com.example.ui.rendering.isExitFloorVisible
import com.example.ui.rendering.isGroundEffectVisible
import com.example.ui.rendering.isInteractableFloorVisible
import com.example.ui.rendering.isInteractableObliqueVisible
import com.example.ui.rendering.isLabelVisible
import com.example.ui.rendering.isObstacleVisible
import com.example.ui.rendering.isParticleVisible
import com.example.ui.rendering.isProjectileVisible
import com.example.ui.rendering.isRectVisibleInWorld
import com.example.ui.rendering.isWalkableRectVisible
import com.example.ui.rendering.obstacleExtrudeHeight
import com.example.ui.rendering.rememberVisualAssetCache
import com.example.ui.rendering.resolveCardinalDirection
import com.example.ui.rendering.visibleGridRange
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
import kotlin.math.min
import kotlin.math.sin

private const val OBLIQUE_Y_SCALE = DEFAULT_OBLIQUE_Y_SCALE

// Development-only override for Gate A4.1 temporary Earth floor texture experiment (SOUTH_2 only).
internal const val ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT = true
internal const val TEMP_EARTH_FLOOR_TILE_WORLD_SIZE = VisualAssetRegistry.TEMP_EARTH_FLOOR_TILE_WORLD_SIZE
internal const val TEMP_EARTH_FLOOR_ZONE_ID = VisualAssetRegistry.LEGACY_EXPERIMENT_ZONE_ID

internal typealias WorldFloorTextureTransform = com.example.ui.rendering.WorldFloorTextureTransform

internal fun shouldUseTempEarthFloorTexture(
    zoneId: String,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT
): Boolean = VisualAssetRegistry.resolveZoneFloorSpec(
    zoneId = zoneId,
    floorVisualKey = null,
    isDebugBuild = isDebugBuild,
    experimentsEnabled = experimentEnabled
) != null

internal fun createTempEarthFloorBrush(context: Context): ShaderBrush? =
    DefaultAndroidVisualAssetDecoder.decode(
        appContext = context.applicationContext,
        spec = VisualAssetRegistry.TEMP_EARTH_FLOOR_SPEC
    )?.floorShaderBrush

// Development-only override for Gate A4.2 temporary Earth boulder obstacle experiment (SOUTH_2 left pillar only).
internal const val ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT = true
internal const val TEMP_EARTH_BOULDER_ZONE_ID = VisualAssetRegistry.LEGACY_EXPERIMENT_ZONE_ID
internal const val TEMP_EARTH_BOULDER_TARGET_X = VisualAssetRegistry.LEGACY_BOULDER_TARGET_X
internal const val TEMP_EARTH_BOULDER_TARGET_Y = VisualAssetRegistry.LEGACY_BOULDER_TARGET_Y
internal const val TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX = VisualAssetRegistry.TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX
internal const val TEMP_EARTH_BOULDER_ANCHOR_X_PX = VisualAssetRegistry.TEMP_EARTH_BOULDER_ANCHOR_X_PX
internal const val TEMP_EARTH_BOULDER_ANCHOR_Y_PX = VisualAssetRegistry.TEMP_EARTH_BOULDER_ANCHOR_Y_PX

internal typealias BoulderSpritePlacement = SpritePlacement

internal fun shouldUseTempEarthBoulderInZone(
    zoneId: String,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
): Boolean =
    zoneId == TEMP_EARTH_BOULDER_ZONE_ID &&
        VisualAssetRegistry.resolve(
            key = VisualAssetRegistry.KEY_TEMP_EARTH_BOULDER,
            isDebugBuild = isDebugBuild,
            experimentsEnabled = experimentEnabled
        ) != null

internal fun shouldUseTempEarthBoulderForObstacle(
    zoneId: String,
    obs: ObstacleRect,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    experimentEnabled: Boolean = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
): Boolean = VisualAssetRegistry.resolveObstacleSpec(
    zoneId = zoneId,
    obs = obs,
    isDebugBuild = isDebugBuild,
    experimentsEnabled = experimentEnabled
) != null

internal fun computeTempEarthBoulderPlacement(
    obs: ObstacleRect,
    bitmapWidthPx: Int,
    bitmapHeightPx: Int,
    obliqueYScale: Float = OBLIQUE_Y_SCALE
): BoulderSpritePlacement = computeSpritePlacement(
    spec = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC,
    obs = obs,
    bitmapWidthPx = bitmapWidthPx,
    bitmapHeightPx = bitmapHeightPx,
    obliqueYScale = obliqueYScale
)

internal fun loadTempEarthBoulderBitmap(context: Context): ImageBitmap? =
    DefaultAndroidVisualAssetDecoder.decode(
        appContext = context.applicationContext,
        spec = VisualAssetRegistry.TEMP_EARTH_BOULDER_SPEC
    )?.imageBitmap

private data class DepthSprite(
    val sortY: Float,
    val draw: DrawScope.() -> Unit
)

internal fun resolveZoneFloorFillColorArgb(
    zoneBaseColorArgb: Long,
    floorSpec: VisualAssetSpec?,
    hasFloorBrush: Boolean,
    hasFloorFailed: Boolean
): Long = if (floorSpec != null && !hasFloorBrush && !hasFloorFailed && floorSpec.loadingFallbackColorArgb != null) {
    floorSpec.loadingFallbackColorArgb
} else {
    zoneBaseColorArgb
}

class ViewportObstacleStats {
    @Volatile var totalObstacles: Int = 0
    @Volatile var visibleObstacles: Int = 0
}

@Composable
fun WorldCanvas(
    frame: GameWorldFrame,
    textScaleFactor: Float = 1.0f,
    onTapWorld: (Vec2) -> Unit = {},
    characterPresentationMode: CharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
    hoodAppearance: HoodAppearance = HoodAppearance.HOOD_DOWN,
    visualCache: VisualAssetCache? = null,
    resolveZoneById: ((String) -> ZoneDefinition?)? = null,
    allowCharacterSpriteOutsideTraining: Boolean = false,
    characterSpriteDisplaySize: Pair<Float, Float>? = null,
    viewportObstacleStats: ViewportObstacleStats? = null,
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
    val ownedVisualCache = if (visualCache == null) rememberVisualAssetCache() else null
    val activeVisualCache = visualCache ?: ownedVisualCache!!
    val floorSpec = remember(frame.zone.id, frame.zone.floorVisualKey) {
        VisualAssetRegistry.resolveZoneFloorSpec(
            zoneId = frame.zone.id,
            floorVisualKey = frame.zone.floorVisualKey,
            isDebugBuild = BuildConfig.DEBUG,
            experimentsEnabled = ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT
        )
    }
    val resolvedObstacleSpecs = remember(frame.zone.id, frame.zone.obstacles) {
        frame.zone.obstacles.map { obs ->
            VisualAssetRegistry.resolveObstacleSpec(
                zoneId = frame.zone.id,
                obs = obs,
                isDebugBuild = BuildConfig.DEBUG,
                experimentsEnabled = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
            )
        }
    }
    val characterLayerSet = remember(frame.zone.id, characterPresentationMode, allowCharacterSpriteOutsideTraining) {
        CharacterAssetRegistry.resolveDebugCharacterLayers(
            zoneId = frame.zone.id,
            presentationMode = characterPresentationMode,
            isDebugBuild = BuildConfig.DEBUG,
            allowOutsideTraining = allowCharacterSpriteOutsideTraining
        )
    }
    val requiredSpecs = remember(floorSpec, resolvedObstacleSpecs, characterLayerSet) {
        buildList {
            val seen = HashSet<String>()
            if (floorSpec != null && seen.add(floorSpec.key)) {
                add(floorSpec)
            }
            for (spec in resolvedObstacleSpecs) {
                if (spec != null && seen.add(spec.key)) {
                    add(spec)
                }
            }
            characterLayerSet?.allSpecs()?.forEach { charSpec ->
                if (seen.add(charSpec.key)) {
                    add(charSpec.toVisualAssetSpec())
                }
            }
        }
    }
    val adjacentSpecs = remember(frame.zone, resolveZoneById) {
        val resolver = resolveZoneById ?: return@remember emptyList()
        VisualAssetRegistry.resolveAdjacentZoneSpecs(
            zone = frame.zone,
            resolveZoneById = resolver,
            isDebugBuild = BuildConfig.DEBUG,
            floorExperimentsEnabled = ENABLE_TEMP_EARTH_FLOOR_TEXTURE_EXPERIMENT,
            boulderExperimentsEnabled = ENABLE_TEMP_EARTH_BOULDER_EXPERIMENT
        )
    }
    val cacheEvictionEpoch by activeVisualCache.evictionEpoch.collectAsStateWithLifecycle()
    var assetLoadGeneration by remember(activeVisualCache) { mutableIntStateOf(0) }
    var activeAssetsSettled by remember(activeVisualCache, requiredSpecs, cacheEvictionEpoch) {
        mutableStateOf(false)
    }
    LaunchedEffect(activeVisualCache, requiredSpecs, cacheEvictionEpoch) {
        activeAssetsSettled = false
        var loadedPending = false
        for (spec in requiredSpecs) {
            if (activeVisualCache.getIfCached(spec.key) == null && !activeVisualCache.hasFailed(spec.key)) {
                val loaded = activeVisualCache.loadAsync(spec)
                if (loaded != null) {
                    if (floorSpec != null && spec.key == floorSpec.key) {
                        // Reveal the active floor as soon as it decodes rather than waiting for secondary props.
                        assetLoadGeneration++
                    } else {
                        loadedPending = true
                    }
                } else if (floorSpec != null && spec.key == floorSpec.key) {
                    // Trigger immediate revert to exact geometric fallback when floor decode fails.
                    assetLoadGeneration++
                }
            }
        }
        if (loadedPending) {
            assetLoadGeneration++
        }
        activeAssetsSettled = true
    }
    LaunchedEffect(activeVisualCache, adjacentSpecs, activeAssetsSettled, cacheEvictionEpoch) {
        if (!activeAssetsSettled || adjacentSpecs.isEmpty()) return@LaunchedEffect
        for (spec in adjacentSpecs) {
            if (activeVisualCache.getIfCached(spec.key) == null && !activeVisualCache.hasFailed(spec.key)) {
                activeVisualCache.loadAsync(spec)
            }
        }
    }
    val cachedObstaclePlacements = remember(frame.zone.id, resolvedObstacleSpecs, assetLoadGeneration, cacheEvictionEpoch) {
        Array<SpritePlacement?>(resolvedObstacleSpecs.size) { null }
    }
    val lastPlayerCardinal = remember { arrayOf(FacingCardinal.SOUTH) }
    val visibleWalkableRects = remember { ArrayList<RoomRect>(8) }
    val depthSprites = remember { ArrayList<DepthSprite>(64) }
    val scratchDiamondPath = remember { Path() }
    val scratchEntityPath = remember { Path() }
    val scratchArchOuterPath = remember { Path() }
    val scratchArchInnerPath = remember { Path() }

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

        // Read generation & eviction epoch counters so Canvas redraws on async load or cache eviction.
        @Suppress("UNUSED_EXPRESSION")
        assetLoadGeneration
        @Suppress("UNUSED_EXPRESSION")
        cacheEvictionEpoch

        val cameraZoom = computeCameraZoom(size.minDimension)
        val viewport = computeViewportBounds(
            canvasWidth = size.width,
            canvasHeight = size.height,
            playerPos = frame.playerPos,
            cameraZoom = cameraZoom,
            obliqueYScale = OBLIQUE_Y_SCALE,
            screenShake = frame.screenShake
        )
        val floorBrush = floorSpec?.let { activeVisualCache.getIfCached(it.key)?.floorShaderBrush }
        val floorFailed = floorSpec != null && activeVisualCache.hasFailed(floorSpec.key)

        // LAYER 1: 60-degree tilted ground plane (foreshortened floor, cliff drops, floor seals & telegraphs)
        withTransform({
            translate(left = size.width / 2f, top = size.height / 2f)
            scale(scaleX = cameraZoom, scaleY = cameraZoom * OBLIQUE_Y_SCALE, pivot = Offset.Zero)
            translate(
                left = -frame.playerPos.x - shakeOffset.x,
                top = -frame.playerPos.y - shakeOffset.y
            )
        }) {
            visibleWalkableRects.clear()
            for (r in frame.zone.walkableRects) {
                if (isWalkableRectVisible(r, viewport)) {
                    visibleWalkableRects.add(r)
                }
            }
            val accentColor = frame.zone.groundAccentColorArgb.toComposeColor()
            val accentDropColor = accentColor.copy(alpha = 0.72f)
            val accentTileColor = accentColor.copy(alpha = 0.42f)
            val particleRimColor = frame.zone.particleColorArgb.toComposeColor().copy(alpha = 0.58f)
            val baseFloorColor = resolveZoneFloorFillColorArgb(
                zoneBaseColorArgb = frame.zone.groundBaseColorArgb,
                floorSpec = floorSpec,
                hasFloorBrush = floorBrush != null,
                hasFloorFailed = floorFailed
            ).toComposeColor()

            // 1a. Extruded cliff drop face beneath walkable platforms for 60° depth
            for (r in visibleWalkableRects) {
                drawRect(
                    color = Color(0xFF070910),
                    topLeft = Offset(r.x - 4f, r.y + 12f),
                    size = Size(r.width + 8f, r.height + 16f)
                )
            }
            for (r in visibleWalkableRects) {
                drawRect(
                    color = accentDropColor,
                    topLeft = Offset(r.x - 4f, r.y + 6f),
                    size = Size(r.width + 8f, r.height + 12f)
                )
            }
            for (r in visibleWalkableRects) {
                drawRect(
                    color = particleRimColor,
                    topLeft = Offset(r.x - 4f, r.y - 4f),
                    size = Size(r.width + 8f, r.height + 8f)
                )
            }

            // 1b. Interior shaped floor (solid fallback always rendered first)
            for (r in visibleWalkableRects) {
                drawRect(
                    color = baseFloorColor,
                    topLeft = Offset(r.x, r.y),
                    size = Size(r.width, r.height)
                )
            }

            if (floorBrush != null) {
                // 1c (textured floor). Repeating world-space overhead tile texture.
                // Layer 1's withTransform already applies OBLIQUE_Y_SCALE = 0.78f once.
                for (r in visibleWalkableRects) {
                    drawRect(
                        brush = floorBrush,
                        topLeft = Offset(r.x, r.y),
                        size = Size(r.width, r.height)
                    )
                }
            } else {
                // 1c. Stone tile grid across visible portion of walkable floor
                val tileStep = 70f
                for (r in visibleWalkableRects) {
                    val xRange = visibleGridRange(
                        rectStart = r.x,
                        rectEnd = r.x + r.width,
                        viewStart = viewport.worldRect.left,
                        viewEnd = viewport.worldRect.right,
                        step = tileStep
                    )
                    if (xRange != null) {
                        var gx = xRange.first
                        while (gx <= xRange.second) {
                            drawLine(
                                color = accentTileColor,
                                start = Offset(gx, r.y),
                                end = Offset(gx, r.y + r.height),
                                strokeWidth = 1.4f
                            )
                            gx += tileStep
                        }
                    }
                    val yRange = visibleGridRange(
                        rectStart = r.y,
                        rectEnd = r.y + r.height,
                        viewStart = viewport.worldRect.top,
                        viewEnd = viewport.worldRect.bottom,
                        step = tileStep
                    )
                    if (yRange != null) {
                        var gy = yRange.first
                        while (gy <= yRange.second) {
                            drawLine(
                                color = accentTileColor,
                                start = Offset(r.x, gy),
                                end = Offset(r.x + r.width, gy),
                                strokeWidth = 1.4f
                            )
                            gy += tileStep
                        }
                    }
                }
            }

            // 2. Ambient particles on ground plane
            for (pt in frame.ambientParticles) {
                if (!isParticleVisible(pt, viewport)) continue
                drawDiamond(
                    center = Offset(pt.position.x, pt.position.y),
                    radius = pt.size,
                    color = pt.colorArgb.toComposeColor().copy(alpha = pt.alpha),
                    scratchPath = scratchDiamondPath
                )
            }

            // 3. Cardinal Exits (ground threshold seals)
            for (exit in frame.zone.exits) {
                if (!isExitFloorVisible(exit, viewport)) continue
                val center = Offset(exit.position.x, exit.position.y)
                val exitColor = exit.accentColorArgb.toComposeColor()
                drawDiamond(
                    center = center,
                    radius = exit.radius * 0.88f,
                    color = exitColor.copy(alpha = 0.20f),
                    scratchPath = scratchDiamondPath
                )
                drawDiamondOutline(
                    center = center,
                    radius = exit.radius * 0.88f,
                    color = exitColor.copy(alpha = 0.92f),
                    strokeWidth = 2.8f,
                    scratchPath = scratchDiamondPath
                )
                drawDiamondOutline(
                    center = center,
                    radius = exit.radius * 0.56f,
                    color = exitColor.copy(alpha = 0.50f),
                    strokeWidth = 1.6f,
                    scratchPath = scratchDiamondPath
                )
            }

            // 4. Interactable floor rings
            for (node in frame.zone.interactables) {
                if (!com.example.game.environment.PhaseAvailability.isActive(node.phaseCondition, frame.activePhases)) continue
                if (!isInteractableFloorVisible(node, viewport)) continue
                val center = Offset(node.position.x, node.position.y)
                val ringColor = node.accentColorArgb.toComposeColor()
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

            // 4b. Environmental terrain regions (water, bridges, restricted) and pressure plates
            if (frame.zone.environment.terrainRegions.isNotEmpty() || frame.pressurePlates.isNotEmpty()) {
                with(EnvironmentRenderer) {
                    drawEnvironmentFloor(frame = frame, viewport = viewport)
                }
            }

            // 5. Ground Effects & Telegraphs (exact circular hitboxes projected cleanly onto 60° plane)
            for (eff in frame.groundEffects) {
                if (!isGroundEffectVisible(eff, viewport)) continue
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
            depthSprites.clear()
            val obstacleAccentColor = frame.zone.groundAccentColorArgb.toComposeColor()

            // Obstacles sorted by their front base edge (phase-filtered & culled before creating DepthSprite entries)
            var activeObstacleCount = 0
            var visibleObstacleCount = 0
            for (obsIndex in frame.zone.obstacles.indices) {
                val obs = frame.zone.obstacles[obsIndex]
                if (!com.example.game.environment.PhaseAvailability.isActive(obs.phaseCondition, frame.activePhases)) {
                    continue
                }
                activeObstacleCount++
                val obsSpec = resolvedObstacleSpecs.getOrNull(obsIndex)
                val cachedAsset = obsSpec?.let { activeVisualCache.getIfCached(it.key) }
                val spriteBitmap = cachedAsset?.imageBitmap
                val placement = if (obsSpec != null && spriteBitmap != null) {
                    cachedObstaclePlacements.getOrNull(obsIndex) ?: computeSpritePlacement(
                        spec = obsSpec,
                        obs = obs,
                        bitmapWidthPx = spriteBitmap.width,
                        bitmapHeightPx = spriteBitmap.height,
                        obliqueYScale = OBLIQUE_Y_SCALE
                    ).also { computed ->
                        if (obsIndex < cachedObstaclePlacements.size) {
                            cachedObstaclePlacements[obsIndex] = computed
                        }
                    }
                } else {
                    null
                }
                if (!isObstacleVisible(obs, viewport, OBLIQUE_Y_SCALE, placement, obsSpec)) continue
                visibleObstacleCount++

                val bottomY = (obs.y + obs.height) * OBLIQUE_Y_SCALE
                val elapsedNow = frame.simulationElapsedSec
                depthSprites += DepthSprite(bottomY) {
                    if (cachedAsset != null && placement != null && spriteBitmap != null) {
                        drawSpriteObstacleOblique(obs, cachedAsset, spriteBitmap, placement)
                    } else if (obs.visualKey?.startsWith("geo_") == true) {
                        drawGeometricPropOblique(obs, elapsedNow)
                    } else {
                        drawObstacleOblique(obs, obstacleAccentColor, scratchEntityPath, scratchDiamondPath)
                    }
                }
            }
            viewportObstacleStats?.totalObstacles = activeObstacleCount
            viewportObstacleStats?.visibleObstacles = visibleObstacleCount

            // Upright Interactables
            for (node in frame.zone.interactables) {
                if (!com.example.game.environment.PhaseAvailability.isActive(node.phaseCondition, frame.activePhases)) continue
                if (!isInteractableObliqueVisible(node, viewport, OBLIQUE_Y_SCALE)) continue
                val groundAnchor = Offset(node.position.x, node.position.y * OBLIQUE_Y_SCALE)
                depthSprites += DepthSprite(groundAnchor.y) {
                    drawInteractableOblique(
                        node = node,
                        anchor = groundAnchor,
                        frame = frame,
                        archOuterPath = scratchArchOuterPath,
                        archInnerPath = scratchArchInnerPath,
                        entityPath = scratchEntityPath,
                        diamondPath = scratchDiamondPath
                    )
                }
            }

            // Upright environmental props: movable boulders, breakables, and revealed sparkling rewards
            if (frame.boulders.isNotEmpty() || frame.breakables.isNotEmpty() || frame.rewards.isNotEmpty()) {
                for (boulder in frame.boulders) {
                    if (!EnvironmentRenderer.isBoulderVisible(boulder, viewport, OBLIQUE_Y_SCALE)) continue
                    val anchor = Offset(boulder.position.x, boulder.position.y * OBLIQUE_Y_SCALE)
                    depthSprites += DepthSprite(anchor.y) {
                        with(EnvironmentRenderer) {
                            drawMovableBoulderOblique(boulder, anchor, scratchEntityPath)
                        }
                    }
                }
                for (breakable in frame.breakables) {
                    if (!EnvironmentRenderer.isBreakableVisible(breakable, viewport, OBLIQUE_Y_SCALE)) continue
                    val anchor = Offset(breakable.position.x, breakable.position.y * OBLIQUE_Y_SCALE)
                    depthSprites += DepthSprite(anchor.y) {
                        with(EnvironmentRenderer) {
                            drawBreakableOblique(breakable, anchor)
                        }
                    }
                }
                for (reward in frame.rewards) {
                    if (!EnvironmentRenderer.isRewardVisible(reward, viewport, OBLIQUE_Y_SCALE)) continue
                    val anchor = Offset(reward.position.x, reward.position.y * OBLIQUE_Y_SCALE)
                    depthSprites += DepthSprite(anchor.y) {
                        with(EnvironmentRenderer) {
                            drawRewardSparkleOblique(reward, anchor, frame.simulationElapsedSec, scratchDiamondPath)
                        }
                    }
                }
            }
            for (critter in frame.wildlife) {
                if (!EnvironmentRenderer.isWildlifeVisible(critter, viewport, OBLIQUE_Y_SCALE)) continue
                val anchor = Offset(critter.position.x, critter.position.y * OBLIQUE_Y_SCALE)
                depthSprites += DepthSprite(anchor.y) {
                    with(EnvironmentRenderer) {
                        drawWildlifeOblique(critter, anchor, frame.simulationElapsedSec)
                    }
                }
            }

            // Upright Enemies
            for (enemy in frame.enemies) {
                if (!isEnemyVisible(enemy, viewport, OBLIQUE_Y_SCALE)) continue
                val groundAnchor = Offset(enemy.position.x, enemy.position.y * OBLIQUE_Y_SCALE)
                depthSprites += DepthSprite(groundAnchor.y) {
                    drawEnemyOblique(enemy, groundAnchor, scratchEntityPath, scratchDiamondPath)
                }
            }

            // Upright Hero (camera anchor, always visible)
            val heroAnchor = Offset(frame.playerPos.x, frame.playerPos.y * OBLIQUE_Y_SCALE)
            depthSprites += DepthSprite(heroAnchor.y) {
                drawPlayerOblique(
                    frame = frame,
                    anchor = heroAnchor,
                    entityPath = scratchEntityPath,
                    diamondPath = scratchDiamondPath,
                    characterLayerSet = characterLayerSet,
                    hoodAppearance = hoodAppearance,
                    visualCache = activeVisualCache,
                    lastPlayerCardinal = lastPlayerCardinal,
                    spriteDisplaySize = characterSpriteDisplaySize
                )
            }

            depthSprites.sortBy { it.sortY }
            for (sprite in depthSprites) {
                sprite.draw(this)
            }

            // Projectiles flying cleanly above tilted floor
            for (proj in frame.projectiles) {
                if (!isProjectileVisible(proj, viewport, OBLIQUE_Y_SCALE)) continue
                drawProjectileOblique(proj, scratchEntityPath)
            }

            // Exit & Interactable Labels (non-squashed, revealed only on tap or proximity)
            for (exit in frame.zone.exits) {
                val exitId = "exit_${exit.targetZone}"
                val showLabel = frame.playerPos.distanceTo(exit.position) <= exit.radius + 68f ||
                    frame.tappedEntityId == exitId
                if (showLabel) {
                    val anchor = Offset(exit.position.x, exit.position.y * OBLIQUE_Y_SCALE)
                    val labelCenter = anchor + Offset(0f, exit.radius * OBLIQUE_Y_SCALE + 12f)
                    if (!isLabelVisible(labelCenter.x, labelCenter.y, 120f, 20f * textScaleFactor, viewport)) continue
                    drawLabel(
                        textMeasurer = textMeasurer,
                        text = exit.label,
                        center = labelCenter,
                        color = exit.accentColorArgb.toComposeColor(),
                        style = labelStyle
                    )
                }
            }

            for (node in frame.zone.interactables) {
                if (!com.example.game.environment.PhaseAvailability.isActive(node.phaseCondition, frame.activePhases)) continue
                val showLabel = frame.playerPos.distanceTo(node.position) <= node.radius + 68f ||
                    frame.tappedEntityId == node.id
                if (showLabel) {
                    val anchor = Offset(node.position.x, node.position.y * OBLIQUE_Y_SCALE)
                    val labelCenter = anchor + Offset(0f, -46f)
                    if (!isLabelVisible(labelCenter.x, labelCenter.y, 120f, 20f * textScaleFactor, viewport)) continue
                    drawLabel(
                        textMeasurer = textMeasurer,
                        text = node.label,
                        center = labelCenter,
                        color = ParchmentInk,
                        style = labelStyle
                    )
                }
            }

            // Floating Combat Text
            for (ft in frame.floatingTexts) {
                val pos = Offset(ft.position.x, ft.position.y * OBLIQUE_Y_SCALE - 18f)
                if (!isLabelVisible(pos.x, pos.y, 70f, 18f * textScaleFactor, viewport)) continue
                val alpha = (ft.remainingSec / ft.totalSec).coerceIn(0f, 1f)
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
    frame: GameWorldFrame,
    archOuterPath: Path,
    archInnerPath: Path,
    entityPath: Path,
    diamondPath: Path
) {
    when (node.type) {
        InteractableType.MIRROR_PORTAL -> {
            drawOval(
                color = Color.Black.copy(alpha = 0.50f),
                topLeft = anchor + Offset(-32f, -6f),
                size = Size(64f, 20f)
            )
            val archW = 48f
            val archH = 54f
            archOuterPath.reset()
            archOuterPath.apply {
                moveTo(anchor.x - archW / 2f, anchor.y + 2f)
                lineTo(anchor.x - archW / 2f, anchor.y - archH * 0.58f)
                quadraticTo(anchor.x, anchor.y - archH * 1.15f, anchor.x + archW / 2f, anchor.y - archH * 0.58f)
                lineTo(anchor.x + archW / 2f, anchor.y + 2f)
                close()
            }
            drawPath(archOuterPath, color = ObsidianVoid)
            drawPath(archOuterPath, color = Color(0xFF4B5563), style = Stroke(width = 2.2f))
            val innerW = 30f
            val innerH = 38f
            archInnerPath.reset()
            archInnerPath.apply {
                moveTo(anchor.x - innerW / 2f, anchor.y)
                lineTo(anchor.x - innerW / 2f, anchor.y - innerH * 0.56f)
                quadraticTo(anchor.x, anchor.y - innerH * 1.1f, anchor.x + innerW / 2f, anchor.y - innerH * 0.56f)
                lineTo(anchor.x + innerW / 2f, anchor.y)
                close()
            }
            drawPath(archInnerPath, color = Color(0xFF1F2433))
        }

        InteractableType.ELDER_DIALOGUE,
        InteractableType.PYRE_HERMIT -> {
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-16f, -4f),
                size = Size(32f, 12f)
            )
            entityPath.reset()
            entityPath.apply {
                moveTo(anchor.x, anchor.y - 34f)
                lineTo(anchor.x + 14f, anchor.y + 2f)
                lineTo(anchor.x - 14f, anchor.y + 2f)
                close()
            }
            drawPath(entityPath, color = Color(0xFF1F2437))
            drawPath(entityPath, color = node.accentColorArgb.toComposeColor(), style = Stroke(width = 2.4f))
            drawCircle(color = ObsidianVoid, radius = 8f, center = anchor + Offset(0f, -34f))
            drawCircle(color = node.accentColorArgb.toComposeColor(), radius = 8f, center = anchor + Offset(0f, -34f), style = Stroke(width = 2.2f))
            // Staff
            drawLine(
                color = BurnishedGold,
                start = anchor + Offset(14f, 2f),
                end = anchor + Offset(16f, -36f),
                strokeWidth = 2.2f
            )
            drawDiamond(
                center = anchor + Offset(16f, -38f),
                radius = 4.2f,
                color = node.accentColorArgb.toComposeColor(),
                scratchPath = diamondPath
            )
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
            drawDiamond(
                center = anchor + Offset(0f, -28f),
                radius = 7f,
                color = nodeAccent,
                scratchPath = diamondPath
            )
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
            drawDiamond(
                center = anchor + Offset(0f, -32f),
                radius = 9f,
                color = BurnishedGold,
                scratchPath = diamondPath
            )
        }

        InteractableType.LORE_TABLET -> {
            val nodeAccent = node.accentColorArgb.toComposeColor()
            drawOval(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = anchor + Offset(-16f, -4f),
                size = Size(32f, 12f)
            )
            entityPath.reset()
            entityPath.apply {
                moveTo(anchor.x - 12f, anchor.y)
                lineTo(anchor.x - 10f, anchor.y - 34f)
                lineTo(anchor.x, anchor.y - 42f)
                lineTo(anchor.x + 10f, anchor.y - 34f)
                lineTo(anchor.x + 12f, anchor.y)
                close()
            }
            drawPath(entityPath, color = Color(0xFF1F2738))
            drawPath(entityPath, color = nodeAccent, style = Stroke(width = 2.4f))
            drawDiamond(
                center = anchor + Offset(0f, -22f),
                radius = 5.5f,
                color = nodeAccent,
                scratchPath = diamondPath
            )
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
            entityPath.reset()
            entityPath.apply {
                moveTo(anchor.x - 13f, anchor.y - 14f)
                lineTo(anchor.x - 10f, anchor.y - 28f)
                lineTo(anchor.x + 10f, anchor.y - 28f)
                lineTo(anchor.x + 13f, anchor.y - 14f)
                close()
            }
            drawPath(entityPath, color = Color(0xFF283146))
            drawPath(entityPath, color = NeutralGrayReadyBorder, style = Stroke(width = 1.8f))
            // Neutral diamond selector crest above plinth
            drawDiamond(
                center = anchor + Offset(0f, -36f),
                radius = 7.5f,
                color = nodeAccent,
                scratchPath = diamondPath
            )
            drawDiamondOutline(
                center = anchor + Offset(0f, -36f),
                radius = 10f,
                color = NeutralGrayReadyBorder.copy(alpha = 0.9f),
                strokeWidth = 1.5f,
                scratchPath = diamondPath
            )
        }

        InteractableType.INTERACTION_SIGN -> {
            with(EnvironmentRenderer) {
                drawSyntheticSignOblique(anchor, node.accentColorArgb.toComposeColor())
            }
        }

        InteractableType.INTERACTION_BELL -> {
            with(EnvironmentRenderer) {
                drawSyntheticBellOblique(anchor, node.accentColorArgb.toComposeColor(), entityPath)
            }
        }

        InteractableType.INTERACTION_NPC -> {
            with(EnvironmentRenderer) {
                drawSyntheticObserverOblique(anchor, node.accentColorArgb.toComposeColor(), entityPath)
            }
        }
    }
}

private fun DrawScope.drawProjectileOblique(proj: ProjectileEntity, entityPath: Path) {
    val p = Offset(proj.position.x, proj.position.y * OBLIQUE_Y_SCALE - 11f)
    val angle = atan2(proj.velocity.y * OBLIQUE_Y_SCALE, proj.velocity.x) * (180f / PI.toFloat())
    when (proj.visual) {
        ProjectileVisual.BEAM -> {
            rotate(degrees = angle, pivot = p) {
                val len = proj.radius * 2.6f
                val halfH = proj.radius * 0.42f
                entityPath.reset()
                entityPath.apply {
                    moveTo(p.x + len, p.y)
                    lineTo(p.x - len * 0.7f, p.y - halfH)
                    lineTo(p.x - len * 0.45f, p.y)
                    lineTo(p.x - len * 0.7f, p.y + halfH)
                    close()
                }
                drawPath(path = entityPath, color = proj.element.composeColor)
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
                entityPath.reset()
                entityPath.apply {
                    moveTo(p.x + proj.radius * 1.45f, p.y)
                    lineTo(p.x - proj.radius * 0.65f, p.y - proj.radius * 0.65f)
                    lineTo(p.x - proj.radius * 0.2f, p.y)
                    lineTo(p.x - proj.radius * 0.65f, p.y + proj.radius * 0.65f)
                    close()
                }
                drawPath(path = entityPath, color = proj.element.composeColor)
                drawPath(path = entityPath, color = Color.White.copy(alpha = 0.78f), style = Stroke(width = 1.6f))
            }
        }

        ProjectileVisual.BOULDER -> {
            val r = proj.radius
            entityPath.reset()
            entityPath.apply {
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
            drawPath(path = entityPath, color = Color(0xFF5D5348))
            drawPath(path = entityPath, color = EarthGreen.copy(alpha = 0.75f), style = Stroke(width = 2.4f))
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

private fun DrawScope.drawPlayerOblique(
    frame: GameWorldFrame,
    anchor: Offset,
    entityPath: Path,
    diamondPath: Path,
    characterLayerSet: CharacterLayerSet? = null,
    hoodAppearance: HoodAppearance = HoodAppearance.HOOD_DOWN,
    visualCache: VisualAssetCache? = null,
    lastPlayerCardinal: Array<FacingCardinal>? = null,
    spriteDisplaySize: Pair<Float, Float>? = null
) {
    val accent = frame.selectedElement.composeColor

    // Ground contact shadow + foreshortened aura ring
    drawOval(
        color = Color.Black.copy(alpha = 0.50f),
        topLeft = anchor + Offset(-19f, -6f),
        size = Size(38f, 14f)
    )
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
        entityPath.reset()
        entityPath.apply {
            moveTo(bodyCenter.x + 28f, bodyCenter.y)
            lineTo(bodyCenter.x + 15f, bodyCenter.y - 7f)
            lineTo(bodyCenter.x + 15f, bodyCenter.y + 7f)
            close()
        }
        drawPath(entityPath, color = accent.copy(alpha = 0.92f))
    }

    // Attempt layered sprite presentation when enabled and cached; fall back cleanly to geometry.
    if (characterLayerSet != null && visualCache != null) {
        val bodySpec = characterLayerSet.bodyLayer
        val bodyBitmap = visualCache.getIfCached(bodySpec.key)?.imageBitmap
        if (bodyBitmap != null) {
            val prevCardinal = lastPlayerCardinal?.get(0) ?: FacingCardinal.SOUTH
            val cardinal = resolveCardinalDirection(frame.playerFacing, prevCardinal)
            lastPlayerCardinal?.set(0, cardinal)
            val animState = if (frame.isPlayerMoving) CharacterAnimState.WALK else CharacterAnimState.IDLE
            val bodyFrame = bodySpec.resolveFrame(
                direction = cardinal,
                animState = animState,
                elapsedSec = frame.simulationElapsedSec,
                actualSheetWidthPx = bodyBitmap.width,
                actualSheetHeightPx = bodyBitmap.height,
                overrideDisplayWidth = spriteDisplaySize?.first,
                overrideDisplayHeight = spriteDisplaySize?.second
            )
            if (bodyFrame != null) {
                drawCharacterSpriteLayer(bodyBitmap, bodySpec, bodyFrame, anchor)
                val cloakSpec = characterLayerSet.activeCloakLayer(hoodAppearance)
                val cloakBitmap = cloakSpec?.let { visualCache.getIfCached(it.key)?.imageBitmap }
                if (cloakSpec != null && cloakBitmap != null) {
                    val cloakFrame = cloakSpec.resolveFrame(
                        direction = cardinal,
                        animState = animState,
                        elapsedSec = frame.simulationElapsedSec,
                        actualSheetWidthPx = cloakBitmap.width,
                        actualSheetHeightPx = cloakBitmap.height,
                        overrideDisplayWidth = spriteDisplaySize?.first,
                        overrideDisplayHeight = spriteDisplaySize?.second
                    )
                    if (cloakFrame != null) {
                        drawCharacterSpriteLayer(cloakBitmap, cloakSpec, cloakFrame, anchor)
                    }
                }
                return
            }
        }
    }

    // Upright cloaked adventurer figure (geometric fallback & default outside DEBUG_TRAINING sprite proof)
    entityPath.reset()
    entityPath.apply {
        moveTo(anchor.x, anchor.y - 34f)
        lineTo(anchor.x + 16f, anchor.y - 3f)
        lineTo(anchor.x, anchor.y + 2f)
        lineTo(anchor.x - 16f, anchor.y - 3f)
        close()
    }
    drawPath(entityPath, color = ObsidianVoid)
    drawPath(entityPath, color = accent, style = Stroke(width = 3f))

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
    drawDiamond(
        center = anchor + Offset(0f, -14f),
        radius = 7.2f,
        color = BurnishedGold,
        scratchPath = diamondPath
    )
}

private fun DrawScope.drawCharacterSpriteLayer(
    sheetBitmap: ImageBitmap,
    spec: CharacterSpriteSheetSpec,
    resolved: ResolvedCharacterFrame,
    anchor: Offset
) {
    // Mirror horizontally around the exact foot anchor so WEST stays aligned with body and cloak.
    withTransform({
        translate(left = anchor.x, top = anchor.y)
        scale(
            scaleX = if (resolved.mirrorX) -resolved.scale else resolved.scale,
            scaleY = resolved.scale,
            pivot = Offset.Zero
        )
        translate(left = -resolved.anchorXPx, top = -resolved.anchorYPx)
    }) {
        drawImage(
            image = sheetBitmap,
            srcOffset = IntOffset(resolved.srcX, resolved.srcY),
            srcSize = IntSize(resolved.srcWidthPx, resolved.srcHeightPx),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(resolved.srcWidthPx, resolved.srcHeightPx),
            filterQuality = spec.filterMode.toFilterQuality()
        )
    }
}

private fun DrawScope.drawEnemyOblique(
    enemy: EnemyEntity,
    anchor: Offset,
    entityPath: Path,
    diamondPath: Path
) {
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
            strokeWidth = 2.2f,
            scratchPath = diamondPath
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

    // Compute polygon once and draw the lower 3D skirt shadow via a vertical translate.
    entityPath.reset()
    for (i in 0 until sides) {
        val a = angleOffset + (i * 2f * PI.toFloat() / sides)
        val rad = if ((enemy.isBoss || enemy.isMiniBoss) && i % 2 == 0) r * 1.12f else r
        val px = bodyCenter.x + cos(a) * rad
        val py = bodyCenter.y + sin(a) * rad * 0.88f
        if (i == 0) entityPath.moveTo(px, py) else entityPath.lineTo(px, py)
    }
    entityPath.close()

    withTransform({ translate(top = 8f) }) {
        drawPath(path = entityPath, color = Color(0xFF0E111B))
    }

    val fill = when {
        enemy.staggerTimer > 0f -> Color(0xFF4B5563)
        enemy.burnTimer > 0f -> Color(0xFF451A1A)
        else -> Color(0xFF1A1F2E)
    }
    drawPath(path = entityPath, color = fill)
    drawPath(
        path = entityPath,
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
    drawDiamond(
        center = bodyCenter,
        radius = r * 0.36f,
        color = color,
        scratchPath = diamondPath
    )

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

private fun DrawScope.drawSpriteObstacleOblique(
    obs: ObstacleRect,
    asset: CachedVisualAsset,
    spriteBitmap: ImageBitmap,
    placement: SpritePlacement
) {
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

    // Anchored upright sprite with configurable nearest-neighbor or smooth filtering.
    withTransform({
        translate(left = placement.drawLeft, top = placement.drawTop)
        scale(scaleX = placement.scaleX, scaleY = placement.scaleY, pivot = Offset.Zero)
    }) {
        drawImage(
            image = spriteBitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(spriteBitmap.width, spriteBitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(spriteBitmap.width, spriteBitmap.height),
            filterQuality = asset.spec.filterMode.toFilterQuality()
        )
    }
}

private fun DrawScope.drawObstacleOblique(
    obs: ObstacleRect,
    accent: Color,
    entityPath: Path,
    diamondPath: Path
) {
    val baseTop = obs.y * OBLIQUE_Y_SCALE
    val baseHeight = obs.height * OBLIQUE_Y_SCALE
    val baseBottom = baseTop + baseHeight

    val extrudeH = obstacleExtrudeHeight(obs.kind)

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
        entityPath.reset()
        entityPath.apply {
            moveTo(apex.x, apex.y)
            lineTo(obs.x + obs.width - 6f, roofTop + baseHeight * 0.65f)
            lineTo(obs.x + 6f, roofTop + baseHeight * 0.65f)
            close()
        }
        drawPath(entityPath, color = Color(0xFF2D1E46))
        drawPath(entityPath, color = edge, style = Stroke(width = 2f))
    } else if (obs.kind == ObstacleKind.SHARP_TREE) {
        drawDiamond(
            center = Offset(obs.x + obs.width / 2f, roofTop + baseHeight * 0.35f),
            radius = min(obs.width, baseHeight) * 0.45f,
            color = Color(0xFF1F4E46),
            scratchPath = diamondPath
        )
        drawDiamondOutline(
            center = Offset(obs.x + obs.width / 2f, roofTop + baseHeight * 0.35f),
            radius = min(obs.width, baseHeight) * 0.45f,
            color = edge,
            strokeWidth = 2f,
            scratchPath = diamondPath
        )
    }
}

private fun DrawScope.drawGeometricPropOblique(
    obs: ObstacleRect,
    elapsedSec: Float
) {
    val baseTop = obs.y * OBLIQUE_Y_SCALE
    val baseH = obs.height * OBLIQUE_Y_SCALE
    val baseBottom = baseTop + baseH
    val key = obs.visualKey ?: return

    // Ground footprint shadow
    drawRect(
        color = Color.Black.copy(alpha = 0.36f),
        topLeft = Offset(obs.x + 6f, baseTop + 5f),
        size = Size(obs.width, baseH + 3f)
    )

    when {
        key.startsWith("geo_building") -> {
            val extrudeH = when (key) {
                "geo_building_tall" -> 70f
                "geo_building_hall" -> 56f
                "geo_building_hut" -> 34f
                else -> 46f
            }
            val roofColor = when (key) {
                "geo_building_tall" -> Color(0xFF5B3B3A)
                "geo_building_hall" -> Color(0xFF3A4E64)
                "geo_building_hut" -> Color(0xFF6B5439)
                else -> Color(0xFF4F4640)
            }
            val wallColor = Color(0xFF33302E)
            val wallEdge = Color(0xFF9C8D79)
            drawRect(color = wallColor, topLeft = Offset(obs.x, baseBottom - extrudeH), size = Size(obs.width, extrudeH))
            drawRect(color = wallEdge, topLeft = Offset(obs.x, baseBottom - extrudeH), size = Size(obs.width, extrudeH), style = Stroke(2f))
            val doorW = (obs.width * 0.22f).coerceIn(14f, 28f)
            val doorH = (extrudeH * 0.56f).coerceAtMost(32f)
            drawRect(color = Color(0xFF191512), topLeft = Offset(obs.x + (obs.width - doorW) * 0.5f, baseBottom - doorH), size = Size(doorW, doorH))
            // Warm small windows on wider buildings
            if (obs.width >= 96f) {
                drawRect(color = Color(0xFFE7C572).copy(alpha = 0.65f), topLeft = Offset(obs.x + 14f, baseBottom - extrudeH + 12f), size = Size(12f, 12f))
                drawRect(color = Color(0xFFE7C572).copy(alpha = 0.65f), topLeft = Offset(obs.x + obs.width - 26f, baseBottom - extrudeH + 12f), size = Size(12f, 12f))
            }
            val overhang = 8f
            val roofTop = baseTop - extrudeH
            drawRect(color = roofColor, topLeft = Offset(obs.x - overhang, roofTop), size = Size(obs.width + overhang * 2f, baseH))
            drawRect(color = wallEdge.copy(alpha = 0.85f), topLeft = Offset(obs.x - overhang, roofTop), size = Size(obs.width + overhang * 2f, baseH), style = Stroke(2.2f))
            drawLine(color = Color.White.copy(alpha = 0.22f), start = Offset(obs.x - overhang + 6f, roofTop + baseH * 0.45f), end = Offset(obs.x + obs.width + overhang - 6f, roofTop + baseH * 0.45f), strokeWidth = 2.5f)
        }
        key == "geo_tree" -> {
            // Trunk anchored strictly to the physical footprint; canopy overhangs cleanly above.
            val cx = obs.x + obs.width * 0.5f
            val trunkW = obs.width.coerceAtLeast(10f)
            drawRect(color = Color(0xFF4F3824), topLeft = Offset(cx - trunkW * 0.45f, baseBottom - 36f), size = Size(trunkW * 0.9f, 36f))
            drawCircle(color = Color(0xFF214A31), radius = 30f, center = Offset(cx, baseBottom - 46f))
            drawCircle(color = Color(0xFF316A44), radius = 23f, center = Offset(cx - 8f, baseBottom - 54f))
            drawCircle(color = Color(0xFF3B7D50), radius = 19f, center = Offset(cx + 10f, baseBottom - 50f))
        }
        key == "geo_fence" || key == "geo_fence_removable" -> {
            val railColor = if (key == "geo_fence_removable") Color(0xFFD6A44D) else Color(0xFF7E6142)
            val postColor = if (key == "geo_fence_removable") Color(0xFF8C6226) else Color(0xFF4E3924)
            val fenceH = 22f
            val horizontal = obs.width >= obs.height
            if (horizontal) {
                drawLine(color = railColor, start = Offset(obs.x, baseBottom - fenceH * 0.75f), end = Offset(obs.x + obs.width, baseBottom - fenceH * 0.75f), strokeWidth = 4f)
                drawLine(color = railColor, start = Offset(obs.x, baseBottom - fenceH * 0.35f), end = Offset(obs.x + obs.width, baseBottom - fenceH * 0.35f), strokeWidth = 3.5f)
                var px = obs.x + 4f
                while (px <= obs.x + obs.width - 2f) {
                    drawRect(color = postColor, topLeft = Offset(px - 3f, baseBottom - fenceH), size = Size(6f, fenceH))
                    px += 28f
                }
            } else {
                drawRect(color = railColor.copy(alpha = 0.78f), topLeft = Offset(obs.x, baseBottom - fenceH), size = Size(obs.width, fenceH))
                drawRect(color = postColor, topLeft = Offset(obs.x, baseBottom - fenceH), size = Size(obs.width, fenceH), style = Stroke(2f))
            }
        }
        key == "geo_wagon" -> {
            drawRect(color = Color(0xFF6B4B2A), topLeft = Offset(obs.x, baseBottom - 22f), size = Size(obs.width, 16f))
            drawRoundRect(color = Color(0xFFCBBBA0), topLeft = Offset(obs.x + 4f, baseBottom - 44f), size = Size((obs.width - 8f).coerceAtLeast(16f), 26f), cornerRadius = CornerRadius(12f, 12f))
            drawRoundRect(color = Color(0xFF7D6B52), topLeft = Offset(obs.x + 4f, baseBottom - 44f), size = Size((obs.width - 8f).coerceAtLeast(16f), 26f), cornerRadius = CornerRadius(12f, 12f), style = Stroke(2f))
            drawCircle(color = Color(0xFF2B2016), radius = 9f, center = Offset(obs.x + 14f, baseBottom - 3f))
            drawCircle(color = Color(0xFF2B2016), radius = 9f, center = Offset(obs.x + obs.width - 14f, baseBottom - 3f))
        }
        key == "geo_boxes" -> {
            val h = 24f
            drawRect(color = Color(0xFF8C6944), topLeft = Offset(obs.x, baseBottom - h), size = Size(obs.width, h))
            drawRect(color = Color(0xFF47331E), topLeft = Offset(obs.x, baseBottom - h), size = Size(obs.width, h), style = Stroke(2f))
            drawLine(color = Color(0xFF47331E), start = Offset(obs.x, baseBottom - h), end = Offset(obs.x + obs.width, baseBottom), strokeWidth = 1.6f)
            drawRect(color = Color(0xFFA37E52), topLeft = Offset(obs.x + 2f, baseTop - h), size = Size((obs.width - 4f).coerceAtLeast(8f), baseH))
            drawRect(color = Color(0xFF47331E), topLeft = Offset(obs.x + 2f, baseTop - h), size = Size((obs.width - 4f).coerceAtLeast(8f), baseH), style = Stroke(1.8f))
        }
        key == "geo_fountain" -> {
            val cx = obs.x + obs.width * 0.5f
            val cy = baseTop + baseH * 0.5f
            val rx = obs.width * 0.5f
            val ry = baseH * 0.5f
            drawOval(color = Color(0xFF6B707B), topLeft = Offset(obs.x, baseTop - 8f), size = Size(obs.width, baseH + 8f))
            drawOval(color = Color(0xFF2B6F99), topLeft = Offset(obs.x + 8f, baseTop - 2f), size = Size((obs.width - 16f).coerceAtLeast(10f), (baseH - 4f).coerceAtLeast(10f)))
            val ripple = 0.35f + 0.25f * sin(elapsedSec * 3.2f)
            drawOval(
                color = Color(0xFF9DE2FF).copy(alpha = ripple),
                topLeft = Offset(cx - rx * 0.45f, cy - ry * 0.35f - 4f),
                size = Size(rx * 0.9f, ry * 0.7f),
                style = Stroke(2f)
            )
            drawRect(color = Color(0xFF8B909C), topLeft = Offset(cx - 8f, cy - 28f), size = Size(16f, 24f))
            drawCircle(color = Color(0xFFAEE8FF), radius = 6f + 1.5f * sin(elapsedSec * 5f), center = Offset(cx, cy - 30f))
        }
        key == "geo_side_door" -> {
            drawRect(color = Color(0xFF2E313B), topLeft = Offset(obs.x, baseBottom - 36f), size = Size(obs.width, 36f))
            drawRoundRect(color = Color(0xFF14161D), topLeft = Offset(obs.x + obs.width * 0.2f, baseBottom - 26f), size = Size(obs.width * 0.6f, 26f), cornerRadius = CornerRadius(10f, 10f))
            drawRect(color = Color(0xFF7B808E), topLeft = Offset(obs.x, baseBottom - 36f), size = Size(obs.width, 36f), style = Stroke(2f))
        }
        else -> {
            drawRect(color = Color(0xFF3E4452), topLeft = Offset(obs.x, baseBottom - 24f), size = Size(obs.width, 24f))
            drawRect(color = Color(0xFF7D8596), topLeft = Offset(obs.x, baseTop - 24f), size = Size(obs.width, baseH), style = Stroke(2f))
        }
    }
}

private fun DrawScope.drawGroundEffect(eff: GroundEffectEntity, center: Offset) {
    val progress = (1f - (eff.remainingSec / eff.totalSec).coerceIn(0f, 1f))
    when (eff.kind) {
        GroundEffectKind.TELEGRAPH -> {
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

        GroundEffectKind.SCORCH_ZONE -> {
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

private fun Path.setDiamond(center: Offset, radius: Float) {
    reset()
    moveTo(center.x, center.y - radius)
    lineTo(center.x + radius, center.y)
    lineTo(center.x, center.y + radius)
    lineTo(center.x - radius, center.y)
    close()
}

private fun DrawScope.drawDiamond(
    center: Offset,
    radius: Float,
    color: Color,
    scratchPath: Path? = null
) {
    val path = scratchPath ?: Path()
    path.setDiamond(center, radius)
    drawPath(path = path, color = color)
}

private fun DrawScope.drawDiamondOutline(
    center: Offset,
    radius: Float,
    color: Color,
    strokeWidth: Float,
    scratchPath: Path? = null
) {
    val path = scratchPath ?: Path()
    path.setDiamond(center, radius)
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
