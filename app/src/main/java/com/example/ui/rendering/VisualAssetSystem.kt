package com.example.ui.rendering

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.example.BuildConfig
import com.example.R
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.ZoneDefinition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor

const val DEFAULT_OBLIQUE_Y_SCALE: Float = 0.78f
const val DEFAULT_VISUAL_CACHE_MAX_BYTES: Int = 16 * 1024 * 1024
private const val MAX_FAILED_VISUAL_KEYS: Int = 64

enum class VisualPresentation {
    GROUND_TILE,
    UPRIGHT_SPRITE
}

enum class VisualFilterMode {
    NEAREST_NEIGHBOR,
    SMOOTH;

    fun toFilterQuality(): FilterQuality = when (this) {
        NEAREST_NEIGHBOR -> FilterQuality.None
        SMOOTH -> FilterQuality.Low
    }
}

data class WorldBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun intersects(other: WorldBounds): Boolean =
        right >= other.left &&
            left <= other.right &&
            bottom >= other.top &&
            top <= other.bottom

    fun expandedBy(paddingX: Float, paddingY: Float = paddingX): WorldBounds = WorldBounds(
        left = left - paddingX,
        top = top - paddingY,
        right = right + paddingX,
        bottom = bottom + paddingY
    )
}

/**
 * Reusable definition describing how a visual asset maps onto the oblique world
 * independently of collision geometry.
 */
data class VisualAssetSpec(
    val key: String,
    val drawableResId: Int,
    val sourceWidthPx: Int,
    val sourceHeightPx: Int,
    val anchorXPx: Float = sourceWidthPx / 2f,
    val anchorYPx: Float = sourceHeightPx.toFloat(),
    val presentation: VisualPresentation,
    val filterMode: VisualFilterMode = VisualFilterMode.NEAREST_NEIGHBOR,
    val tileWorldWidth: Float = 0f,
    val tileWorldHeight: Float = 0f,
    val visibleWidthPx: Float = 0f,
    val explicitWorldWidth: Float = 0f,
    val explicitWorldHeight: Float = 0f,
    val visualPaddingLeft: Float = 0f,
    val visualPaddingTop: Float = 0f,
    val visualPaddingRight: Float = 0f,
    val visualPaddingBottom: Float = 0f,
    val debugOnly: Boolean = false,
    val loadingFallbackColorArgb: Long? = null
) {
    init {
        require(key.isNotBlank()) { "VisualAssetSpec key must not be blank." }
        require(sourceWidthPx > 0 && sourceHeightPx > 0) { "Source dimensions must be positive for '$key'." }
        if (presentation == VisualPresentation.GROUND_TILE) {
            require(tileWorldWidth > 0f && tileWorldHeight > 0f) {
                "Ground tile '$key' must define positive tileWorldWidth and tileWorldHeight."
            }
        }
    }
}

data class SpritePlacement(
    val anchorX: Float,
    val anchorY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val drawLeft: Float,
    val drawTop: Float,
    val drawWidth: Float,
    val drawHeight: Float
) {
    val spriteScale: Float get() = scaleX
    val isUniformScale: Boolean get() = abs(scaleX - scaleY) < 0.0001f

    fun toBounds(
        paddingLeft: Float = 0f,
        paddingTop: Float = 0f,
        paddingRight: Float = 0f,
        paddingBottom: Float = 0f
    ): WorldBounds = WorldBounds(
        left = drawLeft - paddingLeft,
        top = drawTop - paddingTop,
        right = drawLeft + drawWidth + paddingRight,
        bottom = drawTop + drawHeight + paddingBottom
    )
}

fun computeSpritePlacement(
    spec: VisualAssetSpec,
    obs: ObstacleRect,
    bitmapWidthPx: Int = spec.sourceWidthPx,
    bitmapHeightPx: Int = spec.sourceHeightPx,
    obliqueYScale: Float = DEFAULT_OBLIQUE_Y_SCALE
): SpritePlacement {
    require(bitmapWidthPx > 0 && bitmapHeightPx > 0) { "Bitmap dimensions must be positive." }
    require(obliqueYScale > 0f) { "Oblique Y scale must be positive." }

    val anchorX = obs.x + obs.width / 2f
    val anchorY = (obs.y + obs.height) * obliqueYScale

    val scaleX: Float
    val scaleY: Float
    when {
        spec.explicitWorldWidth > 0f && spec.explicitWorldHeight > 0f -> {
            scaleX = spec.explicitWorldWidth / bitmapWidthPx.toFloat()
            scaleY = spec.explicitWorldHeight / bitmapHeightPx.toFloat()
        }
        spec.explicitWorldWidth > 0f -> {
            val uniform = spec.explicitWorldWidth / bitmapWidthPx.toFloat()
            scaleX = uniform
            scaleY = uniform
        }
        spec.explicitWorldHeight > 0f -> {
            val uniform = spec.explicitWorldHeight / bitmapHeightPx.toFloat()
            scaleX = uniform
            scaleY = uniform
        }
        spec.visibleWidthPx > 0f -> {
            val uniform = obs.width / spec.visibleWidthPx
            scaleX = uniform
            scaleY = uniform
        }
        else -> {
            val uniform = obs.width / bitmapWidthPx.toFloat()
            scaleX = uniform
            scaleY = uniform
        }
    }

    val drawLeft = anchorX - spec.anchorXPx * scaleX
    val drawTop = anchorY - spec.anchorYPx * scaleY
    val drawWidth = bitmapWidthPx * scaleX
    val drawHeight = bitmapHeightPx * scaleY

    return SpritePlacement(
        anchorX = anchorX,
        anchorY = anchorY,
        scaleX = scaleX,
        scaleY = scaleY,
        drawLeft = drawLeft,
        drawTop = drawTop,
        drawWidth = drawWidth,
        drawHeight = drawHeight
    )
}

data class WorldFloorTextureTransform(
    val bitmapWidthPx: Int,
    val bitmapHeightPx: Int,
    val tileWorldWidth: Float = VisualAssetRegistry.TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
    val tileWorldHeight: Float = VisualAssetRegistry.TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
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

object VisualAssetRegistry {
    const val KEY_TEMP_EARTH_FLOOR: String = "tmp_earth_floor_flagstone_01"
    const val KEY_TEMP_EARTH_BOULDER: String = "tmp_earth_prop_boulder_01"

    const val TEMP_EARTH_FLOOR_TILE_WORLD_SIZE: Float = 140f
    const val TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX: Float = 238f
    const val TEMP_EARTH_BOULDER_ANCHOR_X_PX: Float = 128f
    const val TEMP_EARTH_BOULDER_ANCHOR_Y_PX: Float = 206f

    // Narrow legacy bindings preserved solely for A4.1/A4.2 parity when zones omit explicit visual keys.
    internal const val LEGACY_EXPERIMENT_ZONE_ID: String = "SOUTH_2"
    internal const val LEGACY_BOULDER_TARGET_X: Float = 250f
    internal const val LEGACY_BOULDER_TARGET_Y: Float = 630f

    val TEMP_EARTH_FLOOR_SPEC = VisualAssetSpec(
        key = KEY_TEMP_EARTH_FLOOR,
        drawableResId = R.drawable.tmp_earth_floor_flagstone_01,
        sourceWidthPx = 256,
        sourceHeightPx = 256,
        presentation = VisualPresentation.GROUND_TILE,
        filterMode = VisualFilterMode.SMOOTH,
        tileWorldWidth = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
        tileWorldHeight = TEMP_EARTH_FLOOR_TILE_WORLD_SIZE,
        debugOnly = true,
        // Warm quarry-stone mid-tone approximating tmp_earth_floor_flagstone_01 while decoding.
        loadingFallbackColorArgb = 0xFF7A664EL
    )

    val TEMP_EARTH_BOULDER_SPEC = VisualAssetSpec(
        key = KEY_TEMP_EARTH_BOULDER,
        drawableResId = R.drawable.tmp_earth_prop_boulder_01,
        sourceWidthPx = 256,
        sourceHeightPx = 256,
        anchorXPx = TEMP_EARTH_BOULDER_ANCHOR_X_PX,
        anchorYPx = TEMP_EARTH_BOULDER_ANCHOR_Y_PX,
        presentation = VisualPresentation.UPRIGHT_SPRITE,
        filterMode = VisualFilterMode.SMOOTH,
        visibleWidthPx = TEMP_EARTH_BOULDER_VISIBLE_WIDTH_PX,
        debugOnly = true
    )

    val builtinSpecs: Map<String, VisualAssetSpec> = mapOf(
        KEY_TEMP_EARTH_FLOOR to TEMP_EARTH_FLOOR_SPEC,
        KEY_TEMP_EARTH_BOULDER to TEMP_EARTH_BOULDER_SPEC
    )

    fun resolve(
        key: String?,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        experimentsEnabled: Boolean = true,
        specs: Map<String, VisualAssetSpec> = builtinSpecs
    ): VisualAssetSpec? {
        val trimmed = key?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val spec = specs[trimmed] ?: return null
        if (spec.debugOnly && (!isDebugBuild || !experimentsEnabled)) {
            return null
        }
        return spec
    }

    /**
     * Resolves an explicit `floorVisualKey` first; falls back to the legacy A4.1
     * SOUTH_2 debug experiment only when `floorVisualKey` is omitted (`null`).
     */
    fun resolveZoneFloorSpec(
        zoneId: String,
        floorVisualKey: String?,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        experimentsEnabled: Boolean = true,
        specs: Map<String, VisualAssetSpec> = builtinSpecs
    ): VisualAssetSpec? {
        if (floorVisualKey != null) {
            return resolve(floorVisualKey, isDebugBuild, experimentsEnabled, specs)
        }
        return if (zoneId == LEGACY_EXPERIMENT_ZONE_ID) {
            resolve(KEY_TEMP_EARTH_FLOOR, isDebugBuild, experimentsEnabled, specs)
        } else {
            null
        }
    }

    /**
     * Resolves an explicit obstacle `visualKey` first with zero coordinate coupling;
     * falls back to the legacy A4.2 SOUTH_2 left-pillar experiment only when `visualKey` is omitted (`null`).
     */
    fun resolveObstacleSpec(
        zoneId: String,
        obs: ObstacleRect,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        experimentsEnabled: Boolean = true,
        specs: Map<String, VisualAssetSpec> = builtinSpecs
    ): VisualAssetSpec? {
        if (obs.visualKey != null) {
            return resolve(obs.visualKey, isDebugBuild, experimentsEnabled, specs)
        }
        return if (
            zoneId == LEGACY_EXPERIMENT_ZONE_ID &&
            obs.kind == ObstacleKind.STONE_PILLAR &&
            obs.x == LEGACY_BOULDER_TARGET_X &&
            obs.y == LEGACY_BOULDER_TARGET_Y
        ) {
            resolve(KEY_TEMP_EARTH_BOULDER, isDebugBuild, experimentsEnabled, specs)
        } else {
            null
        }
    }

    /**
     * Collects deduplicated visual asset specs required by zones directly reachable
     * from [zone]'s exits (including legacy SOUTH_2 debug-only bindings when adjacent).
     */
    fun resolveAdjacentZoneSpecs(
        zone: ZoneDefinition,
        resolveZoneById: (String) -> ZoneDefinition?,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        floorExperimentsEnabled: Boolean = true,
        boulderExperimentsEnabled: Boolean = true,
        specs: Map<String, VisualAssetSpec> = builtinSpecs
    ): List<VisualAssetSpec> {
        if (zone.exits.isEmpty()) return emptyList()
        val result = ArrayList<VisualAssetSpec>()
        val seenKeys = HashSet<String>()
        val seenZoneIds = HashSet<String>()
        for (exit in zone.exits) {
            val targetId = exit.targetZone
            if (targetId == zone.id || !seenZoneIds.add(targetId)) continue
            val targetZone = resolveZoneById(targetId) ?: continue
            val floorSpec = resolveZoneFloorSpec(
                zoneId = targetZone.id,
                floorVisualKey = targetZone.floorVisualKey,
                isDebugBuild = isDebugBuild,
                experimentsEnabled = floorExperimentsEnabled,
                specs = specs
            )
            if (floorSpec != null && seenKeys.add(floorSpec.key)) {
                result.add(floorSpec)
            }
            for (obs in targetZone.obstacles) {
                val obsSpec = resolveObstacleSpec(
                    zoneId = targetZone.id,
                    obs = obs,
                    isDebugBuild = isDebugBuild,
                    experimentsEnabled = boulderExperimentsEnabled,
                    specs = specs
                )
                if (obsSpec != null && seenKeys.add(obsSpec.key)) {
                    result.add(obsSpec)
                }
            }
        }
        return result
    }
}

data class VisualCacheStats(
    val hits: Long = 0L,
    val misses: Long = 0L,
    val decodeCount: Long = 0L,
    val failureCount: Long = 0L,
    val dedupedWaitCount: Long = 0L,
    val totalDecodeMs: Float = 0f,
    val lastDecodeMs: Float = 0f,
    val worstDecodeMs: Float = 0f,
    val entryCount: Int = 0,
    val sizeBytes: Int = 0,
    val maxBytes: Int = DEFAULT_VISUAL_CACHE_MAX_BYTES
) {
    val avgDecodeMs: Float
        get() = if (decodeCount > 0L) totalDecodeMs / decodeCount.toFloat() else 0f
}

data class CachedVisualAsset(
    val spec: VisualAssetSpec,
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap?,
    val floorShaderBrush: ShaderBrush?,
    val byteCount: Int = maxOf(1, bitmap.allocationByteCount)
)

fun interface VisualAssetDecoder {
    fun decode(appContext: Context, spec: VisualAssetSpec): CachedVisualAsset?
}

object DefaultAndroidVisualAssetDecoder : VisualAssetDecoder {
    override fun decode(appContext: Context, spec: VisualAssetSpec): CachedVisualAsset? {
        val options = BitmapFactory.Options().apply {
            inScaled = false
        }
        val bitmap = try {
            BitmapFactory.decodeResource(appContext.resources, spec.drawableResId, options)
        } catch (_: Resources.NotFoundException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: OutOfMemoryError) {
            return null
        } catch (_: RuntimeException) {
            return null
        } ?: return null

        if (bitmap.width <= 0 || bitmap.height <= 0) {
            return null
        }

        return try {
            when (spec.presentation) {
                VisualPresentation.GROUND_TILE -> {
                    val transform = WorldFloorTextureTransform(
                        bitmapWidthPx = bitmap.width,
                        bitmapHeightPx = bitmap.height,
                        tileWorldWidth = spec.tileWorldWidth,
                        tileWorldHeight = spec.tileWorldHeight
                    )
                    val shader = BitmapShader(
                        bitmap,
                        Shader.TileMode.REPEAT,
                        Shader.TileMode.REPEAT
                    ).apply {
                        setLocalMatrix(transform.toShaderMatrix())
                    }
                    CachedVisualAsset(
                        spec = spec,
                        bitmap = bitmap,
                        imageBitmap = null,
                        floorShaderBrush = ShaderBrush(shader)
                    )
                }

                VisualPresentation.UPRIGHT_SPRITE -> {
                    CachedVisualAsset(
                        spec = spec,
                        bitmap = bitmap,
                        imageBitmap = bitmap.asImageBitmap(),
                        floorShaderBrush = null
                    )
                }
            }
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}

/**
 * Bounded, application-context-scoped cache for decoded world visual assets.
 * Never retains Activity references and never decodes inside draw loops.
 */
class VisualAssetCache(
    context: Context,
    val maxBytes: Int = DEFAULT_VISUAL_CACHE_MAX_BYTES,
    private val decoder: VisualAssetDecoder = DefaultAndroidVisualAssetDecoder
) {
    init {
        require(maxBytes > 0) { "VisualAssetCache maxBytes must be positive." }
    }

    val appContext: Context = context.applicationContext

    private val lock = Any()
    private val lru = object : LruCache<String, CachedVisualAsset>(maxBytes) {
        override fun sizeOf(key: String, value: CachedVisualAsset): Int = value.byteCount
    }
    private val failedKeys = LinkedHashSet<String>()
    private val inFlight = HashMap<String, CompletableDeferred<CachedVisualAsset?>>()
    private val _evictionEpoch = MutableStateFlow(0L)
    val evictionEpoch: StateFlow<Long> = _evictionEpoch.asStateFlow()

    private var hits: Long = 0L
    private var misses: Long = 0L
    private var decodeCount: Long = 0L
    private var failureCount: Long = 0L
    private var dedupedWaitCount: Long = 0L
    private var totalDecodeNs: Long = 0L
    private var lastDecodeNs: Long = 0L
    private var worstDecodeNs: Long = 0L

    val sizeBytes: Int
        get() = synchronized(lock) { lru.size() }

    val entryCount: Int
        get() = synchronized(lock) { lru.snapshot().size }

    fun getIfCached(key: String): CachedVisualAsset? =
        synchronized(lock) { lru.get(key) }

    fun hasFailed(key: String): Boolean =
        synchronized(lock) { key in failedKeys }

    fun stats(): VisualCacheStats = synchronized(lock) {
        VisualCacheStats(
            hits = hits,
            misses = misses,
            decodeCount = decodeCount,
            failureCount = failureCount,
            dedupedWaitCount = dedupedWaitCount,
            totalDecodeMs = totalDecodeNs / 1_000_000f,
            lastDecodeMs = lastDecodeNs / 1_000_000f,
            worstDecodeMs = worstDecodeNs / 1_000_000f,
            entryCount = lru.snapshot().size,
            sizeBytes = lru.size(),
            maxBytes = maxBytes
        )
    }

    fun resetStats() {
        synchronized(lock) {
            hits = 0L
            misses = 0L
            decodeCount = 0L
            failureCount = 0L
            dedupedWaitCount = 0L
            totalDecodeNs = 0L
            lastDecodeNs = 0L
            worstDecodeNs = 0L
        }
    }

    fun loadSync(spec: VisualAssetSpec): CachedVisualAsset? {
        synchronized(lock) {
            lru.get(spec.key)?.let {
                hits += 1L
                return it
            }
            if (spec.key in failedKeys) {
                misses += 1L
                return null
            }
            misses += 1L
        }

        return decodeAndStore(spec)
    }

    suspend fun loadAsync(
        spec: VisualAssetSpec,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ): CachedVisualAsset? {
        var ownsDecode = false
        val deferred: CompletableDeferred<CachedVisualAsset?>
        synchronized(lock) {
            lru.get(spec.key)?.let {
                hits += 1L
                return it
            }
            if (spec.key in failedKeys) {
                misses += 1L
                return null
            }
            val existing = inFlight[spec.key]
            if (existing != null) {
                dedupedWaitCount += 1L
                deferred = existing
            } else {
                misses += 1L
                deferred = CompletableDeferred()
                inFlight[spec.key] = deferred
                ownsDecode = true
            }
        }

        if (!ownsDecode) {
            return deferred.await()
        }

        var result: CachedVisualAsset? = null
        try {
            result = withContext(dispatcher) {
                // Re-check inside worker in case a sync load completed between lock exit and dispatch.
                synchronized(lock) {
                    lru.get(spec.key)?.let { return@withContext it }
                    if (spec.key in failedKeys) return@withContext null
                }
                decodeAndStore(spec)
            }
            return result
        } finally {
            synchronized(lock) {
                if (inFlight[spec.key] === deferred) {
                    inFlight.remove(spec.key)
                }
                if (!deferred.isCompleted) {
                    deferred.complete(result)
                }
            }
        }
    }

    private fun decodeAndStore(spec: VisualAssetSpec): CachedVisualAsset? {
        val decodeStartNs = System.nanoTime()
        val decoded = decoder.decode(appContext, spec)
        val decodeDurationNs = (System.nanoTime() - decodeStartNs).coerceAtLeast(0L)
        synchronized(lock) {
            decodeCount += 1L
            totalDecodeNs += decodeDurationNs
            lastDecodeNs = decodeDurationNs
            if (decodeDurationNs > worstDecodeNs) {
                worstDecodeNs = decodeDurationNs
            }
            if (decoded == null) {
                failureCount += 1L
                recordFailureLocked(spec.key)
                return null
            }
            failedKeys.remove(spec.key)
            // Return cached instance if another thread populated it concurrently.
            lru.get(spec.key)?.let { return it }
            lru.put(spec.key, decoded)
            return decoded
        }
    }

    fun onTrimMemory(level: Int) {
        var didEvict = false
        synchronized(lock) {
            val prevSize = lru.size()
            val prevFailedCount = failedKeys.size
            when {
                level >= TRIM_MEMORY_COMPLETE_LEVEL ||
                    level == TRIM_MEMORY_RUNNING_CRITICAL_LEVEL -> {
                    lru.evictAll()
                    failedKeys.clear()
                    didEvict = prevSize > 0 || prevFailedCount > 0
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                    lru.trimToSize(maxBytes / 2)
                    didEvict = lru.size() != prevSize
                }
            }
        }
        if (didEvict) {
            _evictionEpoch.value += 1L
        }
    }

    fun clear() {
        var didEvict = false
        synchronized(lock) {
            didEvict = lru.size() > 0 || failedKeys.isNotEmpty()
            lru.evictAll()
            failedKeys.clear()
        }
        if (didEvict) {
            _evictionEpoch.value += 1L
        }
    }

    private fun recordFailureLocked(key: String) {
        if (failedKeys.size >= MAX_FAILED_VISUAL_KEYS) {
            val iterator = failedKeys.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        failedKeys.add(key)
    }

    private companion object {
        // Values match ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL (15) and TRIM_MEMORY_COMPLETE (80).
        const val TRIM_MEMORY_RUNNING_CRITICAL_LEVEL = 15
        const val TRIM_MEMORY_COMPLETE_LEVEL = 80
    }
}

@Composable
fun rememberVisualAssetCache(maxBytes: Int = DEFAULT_VISUAL_CACHE_MAX_BYTES): VisualAssetCache {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val cache = remember(appContext, maxBytes) { VisualAssetCache(appContext, maxBytes) }
    DisposableEffect(appContext, cache) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                cache.onTrimMemory(level)
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Android API; mirrors critical memory clearing.")
            override fun onLowMemory() {
                cache.clear()
            }
        }
        appContext.registerComponentCallbacks(callbacks)
        onDispose {
            appContext.unregisterComponentCallbacks(callbacks)
            cache.clear()
        }
    }
    return cache
}
