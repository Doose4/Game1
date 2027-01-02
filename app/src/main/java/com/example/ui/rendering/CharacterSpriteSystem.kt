package com.example.ui.rendering

import com.example.BuildConfig
import com.example.R
import com.example.game.DebugTrainingRoom
import com.example.game.Vec2
import kotlin.math.abs

enum class FacingCardinal {
    SOUTH,
    NORTH,
    EAST,
    WEST
}

/**
 * Selects a 4-way presentation direction from an arbitrary freeform facing vector
 * without altering gameplay facing, movement, targeting, or hitboxes.
 * A small hysteresis band prevents flickering across 45-degree diagonals.
 */
fun resolveCardinalDirection(
    facing: Vec2,
    previous: FacingCardinal = FacingCardinal.SOUTH,
    hysteresis: Float = 0.10f
): FacingCardinal {
    if (!facing.x.isFinite() || !facing.y.isFinite()) return previous
    val ax = abs(facing.x)
    val ay = abs(facing.y)
    if (ax < 0.001f && ay < 0.001f) return previous

    val wasHorizontal = previous == FacingCardinal.EAST || previous == FacingCardinal.WEST
    val pickHorizontal = when {
        wasHorizontal -> ax + hysteresis >= ay
        else -> ax > ay + hysteresis
    }
    return if (pickHorizontal) {
        if (facing.x >= 0f) FacingCardinal.EAST else FacingCardinal.WEST
    } else {
        if (facing.y >= 0f) FacingCardinal.SOUTH else FacingCardinal.NORTH
    }
}

enum class CharacterAnimState {
    IDLE,
    WALK,
    ATTACK
}

enum class HoodAppearance(val label: String) {
    HOOD_DOWN("Hood Down"),
    HOOD_UP("Hood Up")
}

enum class CharacterPresentationMode(val label: String) {
    GEOMETRIC("Geometric"),
    SPRITE("Sprite")
}

data class SpriteAnimationClip(
    val startColumn: Int,
    val frameCount: Int,
    val frameDurationSec: Float,
    val loop: Boolean = true
) {
    init {
        require(startColumn >= 0) { "Clip startColumn must be >= 0." }
        require(frameCount > 0) { "Clip frameCount must be > 0." }
        require(frameDurationSec > 0f && frameDurationSec.isFinite()) {
            "Clip frameDurationSec must be positive and finite."
        }
    }

    fun frameIndexAt(elapsedSec: Float): Int {
        if (frameCount == 1 || !elapsedSec.isFinite() || elapsedSec <= 0f) return 0
        val raw = (elapsedSec / frameDurationSec).toInt()
        return if (loop) raw % frameCount else raw.coerceAtMost(frameCount - 1)
    }

    fun columnAt(elapsedSec: Float): Int = startColumn + frameIndexAt(elapsedSec)
}

data class ResolvedCharacterFrame(
    val srcX: Int,
    val srcY: Int,
    val srcWidthPx: Int,
    val srcHeightPx: Int,
    val mirrorX: Boolean,
    val column: Int,
    val row: Int,
    val anchorXPx: Float,
    val anchorYPx: Float,
    val scale: Float
)

/**
 * Defines a uniform grid sprite sheet (or static single-frame image when columns=1, rows=1)
 * with resolution-independent aspect-ratio-preserving scaling and a shared foot anchor.
 * Integer-scaled exports (e.g. 2x/3x PNGs of the same grid) are accommodated automatically.
 */
data class CharacterSpriteSheetSpec(
    val key: String,
    val drawableResId: Int,
    val frameWidthPx: Int,
    val frameHeightPx: Int,
    val sheetColumns: Int,
    val sheetRows: Int,
    val anchorXPx: Float,
    val anchorYPx: Float,
    val displayWorldWidth: Float = 0f,
    val displayWorldHeight: Float = 0f,
    val filterMode: VisualFilterMode = VisualFilterMode.NEAREST_NEIGHBOR,
    val rowByDirection: Map<FacingCardinal, Int> = DEFAULT_DIRECTION_ROWS,
    val mirrorWestFromEast: Boolean = true,
    val idleClip: SpriteAnimationClip,
    val walkClip: SpriteAnimationClip = idleClip,
    val attackClip: SpriteAnimationClip? = null,
    val debugOnly: Boolean = true
) {
    init {
        require(key.isNotBlank()) { "CharacterSpriteSheetSpec key must not be blank." }
        require(frameWidthPx > 0 && frameHeightPx > 0) { "Frame dimensions must be positive for '$key'." }
        require(sheetColumns > 0 && sheetRows > 0) { "Sheet grid must be positive for '$key'." }
        require(displayWorldWidth > 0f || displayWorldHeight > 0f) {
            "At least one of displayWorldWidth or displayWorldHeight must be positive for '$key'."
        }
    }

    fun toVisualAssetSpec(): VisualAssetSpec = VisualAssetSpec(
        key = key,
        drawableResId = drawableResId,
        sourceWidthPx = frameWidthPx * sheetColumns,
        sourceHeightPx = frameHeightPx * sheetRows,
        anchorXPx = anchorXPx,
        anchorYPx = anchorYPx,
        presentation = VisualPresentation.UPRIGHT_SPRITE,
        filterMode = filterMode,
        explicitWorldWidth = displayWorldWidth,
        explicitWorldHeight = displayWorldHeight,
        debugOnly = debugOnly
    )

    fun clipFor(state: CharacterAnimState): SpriteAnimationClip = when (state) {
        CharacterAnimState.IDLE -> idleClip
        CharacterAnimState.WALK -> walkClip
        CharacterAnimState.ATTACK -> attackClip ?: idleClip
    }

    fun resolveFrame(
        direction: FacingCardinal,
        animState: CharacterAnimState,
        elapsedSec: Float,
        actualSheetWidthPx: Int = frameWidthPx * sheetColumns,
        actualSheetHeightPx: Int = frameHeightPx * sheetRows,
        overrideDisplayWidth: Float? = null,
        overrideDisplayHeight: Float? = null
    ): ResolvedCharacterFrame? {
        if (actualSheetWidthPx <= 0 || actualSheetHeightPx <= 0) return null
        if (actualSheetWidthPx % sheetColumns != 0 || actualSheetHeightPx % sheetRows != 0) {
            return null
        }

        val cellW = actualSheetWidthPx / sheetColumns
        val cellH = actualSheetHeightPx / sheetRows
        if (cellW <= 0 || cellH <= 0) return null

        val explicitRow = rowByDirection[direction]
        val row: Int
        val mirrorX: Boolean
        when {
            explicitRow != null -> {
                row = explicitRow
                mirrorX = false
            }
            direction == FacingCardinal.WEST && mirrorWestFromEast -> {
                row = rowByDirection[FacingCardinal.EAST] ?: return null
                mirrorX = true
            }
            else -> {
                row = rowByDirection[FacingCardinal.SOUTH] ?: 0
                mirrorX = false
            }
        }
        if (row !in 0 until sheetRows) return null

        val col = clipFor(animState).columnAt(elapsedSec)
        if (col !in 0 until sheetColumns) return null

        val targetW = overrideDisplayWidth ?: displayWorldWidth
        val targetH = overrideDisplayHeight ?: displayWorldHeight
        val scale = when {
            targetW > 0f && targetH > 0f ->
                minOf(targetW / cellW.toFloat(), targetH / cellH.toFloat())
            targetH > 0f -> targetH / cellH.toFloat()
            else -> targetW / cellW.toFloat()
        }

        val anchorScaleX = cellW.toFloat() / frameWidthPx.toFloat()
        val anchorScaleY = cellH.toFloat() / frameHeightPx.toFloat()

        return ResolvedCharacterFrame(
            srcX = col * cellW,
            srcY = row * cellH,
            srcWidthPx = cellW,
            srcHeightPx = cellH,
            mirrorX = mirrorX,
            column = col,
            row = row,
            anchorXPx = anchorXPx * anchorScaleX,
            anchorYPx = anchorYPx * anchorScaleY,
            scale = scale
        )
    }

    companion object {
        val DEFAULT_DIRECTION_ROWS: Map<FacingCardinal, Int> = mapOf(
            FacingCardinal.SOUTH to 0,
            FacingCardinal.NORTH to 1,
            FacingCardinal.EAST to 2
        )

        fun staticSingleFrame(
            key: String,
            drawableResId: Int,
            frameWidthPx: Int,
            frameHeightPx: Int,
            anchorXPx: Float = frameWidthPx / 2f,
            anchorYPx: Float = frameHeightPx.toFloat(),
            displayWorldWidth: Float = 0f,
            displayWorldHeight: Float = 0f,
            filterMode: VisualFilterMode = VisualFilterMode.NEAREST_NEIGHBOR,
            debugOnly: Boolean = true
        ): CharacterSpriteSheetSpec {
            val singleClip = SpriteAnimationClip(startColumn = 0, frameCount = 1, frameDurationSec = 1f)
            return CharacterSpriteSheetSpec(
                key = key,
                drawableResId = drawableResId,
                frameWidthPx = frameWidthPx,
                frameHeightPx = frameHeightPx,
                sheetColumns = 1,
                sheetRows = 1,
                anchorXPx = anchorXPx,
                anchorYPx = anchorYPx,
                displayWorldWidth = displayWorldWidth,
                displayWorldHeight = displayWorldHeight,
                filterMode = filterMode,
                rowByDirection = mapOf(FacingCardinal.SOUTH to 0),
                mirrorWestFromEast = false,
                idleClip = singleClip,
                walkClip = singleClip,
                attackClip = null,
                debugOnly = debugOnly
            )
        }
    }
}

data class CharacterLayerSet(
    val bodyLayer: CharacterSpriteSheetSpec,
    val cloakHoodDownLayer: CharacterSpriteSheetSpec? = null,
    val cloakHoodUpLayer: CharacterSpriteSheetSpec? = null
) {
    fun allSpecs(): List<CharacterSpriteSheetSpec> = buildList(3) {
        add(bodyLayer)
        cloakHoodDownLayer?.let(::add)
        cloakHoodUpLayer?.let(::add)
    }

    fun activeCloakLayer(hoodAppearance: HoodAppearance): CharacterSpriteSheetSpec? = when (hoodAppearance) {
        HoodAppearance.HOOD_DOWN -> cloakHoodDownLayer
        HoodAppearance.HOOD_UP -> cloakHoodUpLayer
    }
}

object CharacterAssetRegistry {
    const val KEY_TRAVELER_BODY: String = "tmp_char_traveler_body"
    const val KEY_TRAVELER_CLOAK_HOOD_DOWN: String = "tmp_char_traveler_cloak_hood_down"
    const val KEY_TRAVELER_CLOAK_HOOD_UP: String = "tmp_char_traveler_cloak_hood_up"

    const val TRAVELER_FRAME_WIDTH_PX: Int = 32
    const val TRAVELER_FRAME_HEIGHT_PX: Int = 48
    const val TRAVELER_SHEET_COLUMNS: Int = 6
    const val TRAVELER_SHEET_ROWS: Int = 3
    const val TRAVELER_ANCHOR_X_PX: Float = 16f
    const val TRAVELER_ANCHOR_Y_PX: Float = 44f
    const val TRAVELER_DISPLAY_WORLD_WIDTH: Float = 40f
    const val TRAVELER_DISPLAY_WORLD_HEIGHT: Float = 60f

    val TRAVELER_IDLE_CLIP = SpriteAnimationClip(
        startColumn = 0,
        frameCount = 2,
        frameDurationSec = 0.55f,
        loop = true
    )

    val TRAVELER_WALK_CLIP = SpriteAnimationClip(
        startColumn = 2,
        frameCount = 4,
        frameDurationSec = 0.14f,
        loop = true
    )

    val TRAVELER_BODY_SPEC = CharacterSpriteSheetSpec(
        key = KEY_TRAVELER_BODY,
        drawableResId = R.drawable.tmp_char_traveler_body_sheet,
        frameWidthPx = TRAVELER_FRAME_WIDTH_PX,
        frameHeightPx = TRAVELER_FRAME_HEIGHT_PX,
        sheetColumns = TRAVELER_SHEET_COLUMNS,
        sheetRows = TRAVELER_SHEET_ROWS,
        anchorXPx = TRAVELER_ANCHOR_X_PX,
        anchorYPx = TRAVELER_ANCHOR_Y_PX,
        displayWorldWidth = TRAVELER_DISPLAY_WORLD_WIDTH,
        displayWorldHeight = TRAVELER_DISPLAY_WORLD_HEIGHT,
        filterMode = VisualFilterMode.NEAREST_NEIGHBOR,
        idleClip = TRAVELER_IDLE_CLIP,
        walkClip = TRAVELER_WALK_CLIP,
        attackClip = null,
        debugOnly = true
    )

    val TRAVELER_CLOAK_HOOD_DOWN_SPEC = TRAVELER_BODY_SPEC.copy(
        key = KEY_TRAVELER_CLOAK_HOOD_DOWN,
        drawableResId = R.drawable.tmp_char_traveler_cloak_hood_down_sheet
    )

    val TRAVELER_CLOAK_HOOD_UP_SPEC = TRAVELER_BODY_SPEC.copy(
        key = KEY_TRAVELER_CLOAK_HOOD_UP,
        drawableResId = R.drawable.tmp_char_traveler_cloak_hood_up_sheet
    )

    val TRAVELER_LAYER_SET = CharacterLayerSet(
        bodyLayer = TRAVELER_BODY_SPEC,
        cloakHoodDownLayer = TRAVELER_CLOAK_HOOD_DOWN_SPEC,
        cloakHoodUpLayer = TRAVELER_CLOAK_HOOD_UP_SPEC
    )

    fun resolveDebugCharacterLayers(
        zoneId: String,
        presentationMode: CharacterPresentationMode,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        enabled: Boolean = true,
        allowOutsideTraining: Boolean = false
    ): CharacterLayerSet? {
        if (!isDebugBuild || !enabled) return null
        if (!allowOutsideTraining && zoneId != DebugTrainingRoom.ZONE_ID) return null
        if (presentationMode != CharacterPresentationMode.SPRITE) return null
        return TRAVELER_LAYER_SET
    }
}
