package com.example.game

/**
 * Immutable snapshot of debug simulation-timing diagnostics.
 *
 * Measures the simulation loop (tick + snapshot work and active loop intervals),
 * NOT rendered compositor FPS.
 */
data class FrameTimingSnapshot(
    val isEnabled: Boolean = false,
    val slowFrameThresholdMs: Float = FrameTimingTracker.DEFAULT_SLOW_FRAME_THRESHOLD_MS,
    val frameCount: Long = 0L,
    val slowFrameCount: Long = 0L,
    val worstFrameMs: Float = 0f,
    val lastFrameMs: Float = 0f,
    val totalWorkMs: Float = 0f,
    val intervalCount: Long = 0L,
    val intervalsOver50msCount: Long = 0L,
    val worstIntervalMs: Float = 0f,
    val lastIntervalMs: Float = 0f,
    val totalIntervalMs: Float = 0f,
    val realActiveElapsedSec: Float = 0f,
    val simulatedElapsedSec: Float = 0f
) {
    val avgWorkMs: Float
        get() = if (frameCount > 0L) totalWorkMs / frameCount.toFloat() else 0f

    val avgIntervalMs: Float
        get() = if (intervalCount > 0L) totalIntervalMs / intervalCount.toFloat() else 0f

    val simUpdatesPerSec: Float
        get() = if (realActiveElapsedSec > 0f) intervalCount.toFloat() / realActiveElapsedSec else 0f

    val simTimeRatio: Float
        get() = if (realActiveElapsedSec > 0f) simulatedElapsedSec / realActiveElapsedSec else 1f
}

/**
 * Lightweight, allocation-free debug-only simulation-timing tracker.
 *
 * Disabled by default. Never writes per-frame log output or persists telemetry.
 */
class FrameTimingTracker(
    val slowFrameThresholdMs: Float = DEFAULT_SLOW_FRAME_THRESHOLD_MS
) {
    @Volatile
    var isEnabled: Boolean = false
        private set

    private var frameCount: Long = 0L
    private var slowFrameCount: Long = 0L
    private var worstFrameMs: Float = 0f
    private var lastFrameMs: Float = 0f
    private var totalWorkMs: Double = 0.0

    private var intervalCount: Long = 0L
    private var intervalsOver50msCount: Long = 0L
    private var worstIntervalMs: Float = 0f
    private var lastIntervalMs: Float = 0f
    private var totalIntervalMs: Double = 0.0
    private var realActiveElapsedSec: Double = 0.0
    private var simulatedElapsedSec: Double = 0.0

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
    }

    fun recordFrameDurationNanos(durationNs: Long) {
        if (!isEnabled || durationNs < 0L) return
        val ms = durationNs / 1_000_000f
        recordFrameDurationMs(ms)
    }

    fun recordFrameDurationMs(durationMs: Float) {
        if (!isEnabled || durationMs < 0f || !durationMs.isFinite()) return
        frameCount += 1L
        lastFrameMs = durationMs
        totalWorkMs += durationMs.toDouble()
        if (durationMs > worstFrameMs) {
            worstFrameMs = durationMs
        }
        if (durationMs >= slowFrameThresholdMs) {
            slowFrameCount += 1L
        }
    }

    fun recordActiveIntervalNanos(intervalNs: Long, simulatedDtSec: Float) {
        if (!isEnabled || intervalNs < 0L) return
        recordActiveIntervalMs(intervalNs / 1_000_000f, simulatedDtSec)
    }

    fun recordActiveIntervalMs(intervalMs: Float, simulatedDtSec: Float) {
        if (!isEnabled || intervalMs < 0f || !intervalMs.isFinite()) return
        if (simulatedDtSec < 0f || !simulatedDtSec.isFinite()) return
        intervalCount += 1L
        lastIntervalMs = intervalMs
        totalIntervalMs += intervalMs.toDouble()
        realActiveElapsedSec += (intervalMs / 1000f).toDouble()
        simulatedElapsedSec += simulatedDtSec.toDouble()
        if (intervalMs > worstIntervalMs) {
            worstIntervalMs = intervalMs
        }
        if (intervalMs > CLAMP_INTERVAL_THRESHOLD_MS) {
            intervalsOver50msCount += 1L
        }
    }

    fun reset() {
        frameCount = 0L
        slowFrameCount = 0L
        worstFrameMs = 0f
        lastFrameMs = 0f
        totalWorkMs = 0.0
        intervalCount = 0L
        intervalsOver50msCount = 0L
        worstIntervalMs = 0f
        lastIntervalMs = 0f
        totalIntervalMs = 0.0
        realActiveElapsedSec = 0.0
        simulatedElapsedSec = 0.0
    }

    fun snapshot(): FrameTimingSnapshot = FrameTimingSnapshot(
        isEnabled = isEnabled,
        slowFrameThresholdMs = slowFrameThresholdMs,
        frameCount = frameCount,
        slowFrameCount = slowFrameCount,
        worstFrameMs = worstFrameMs,
        lastFrameMs = lastFrameMs,
        totalWorkMs = totalWorkMs.toFloat(),
        intervalCount = intervalCount,
        intervalsOver50msCount = intervalsOver50msCount,
        worstIntervalMs = worstIntervalMs,
        lastIntervalMs = lastIntervalMs,
        totalIntervalMs = totalIntervalMs.toFloat(),
        realActiveElapsedSec = realActiveElapsedSec.toFloat(),
        simulatedElapsedSec = simulatedElapsedSec.toFloat()
    )

    companion object {
        const val DEFAULT_SLOW_FRAME_THRESHOLD_MS: Float = 20f
        const val CLAMP_INTERVAL_THRESHOLD_MS: Float = 50f
    }
}
