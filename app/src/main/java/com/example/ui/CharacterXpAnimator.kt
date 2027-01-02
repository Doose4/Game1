package com.example.ui

/**
 * Configurable timing constants for smooth character XP bar presentation.
 * Actual XP, level advancement, and HP healing are applied immediately in gameplay;
 * these timings govern visual feedback only.
 */
data class CharacterXpAnimationConfig(
    val gainDelaySec: Float = DEFAULT_GAIN_DELAY_SEC,
    val ordinaryFillDurationSec: Float = DEFAULT_ORDINARY_FILL_DURATION_SEC,
    val levelUpFillToMaxDurationSec: Float = DEFAULT_LEVEL_UP_FILL_TO_MAX_DURATION_SEC,
    val goldMaxGlowDurationSec: Float = DEFAULT_GOLD_MAX_GLOW_DURATION_SEC,
    val carryoverFillDurationSec: Float = DEFAULT_CARRYOVER_FILL_DURATION_SEC,
    val levelUpNoticeDurationSec: Float = DEFAULT_LEVEL_UP_NOTICE_DURATION_SEC
) {
    companion object {
        const val DEFAULT_GAIN_DELAY_SEC: Float = 0.30f
        const val DEFAULT_ORDINARY_FILL_DURATION_SEC: Float = 0.80f
        const val DEFAULT_LEVEL_UP_FILL_TO_MAX_DURATION_SEC: Float = 0.90f
        const val DEFAULT_GOLD_MAX_GLOW_DURATION_SEC: Float = 0.50f
        const val DEFAULT_CARRYOVER_FILL_DURATION_SEC: Float = 0.60f
        const val DEFAULT_LEVEL_UP_NOTICE_DURATION_SEC: Float = 3.00f

        val DEFAULT: CharacterXpAnimationConfig = CharacterXpAnimationConfig()
    }
}

enum class CharacterXpAnimPhase {
    IDLE,
    GAIN_DELAY,
    ORDINARY_FILL,
    LEVEL_UP_FILL_TO_MAX,
    GOLD_MAX_GLOW,
    CARRYOVER_FILL
}

/**
 * Pure-Kotlin state machine driving smooth upward character XP bar animations,
 * level-up gold glow + particle burst progress, multi-level stepping, and
 * consecutive-reward coalescing without blocking gameplay or restarting delays.
 *
 * Driven externally by monotonic simulation time (`simulationElapsedSec` deltas)
 * so pause, modal, and background suspension freeze presentation automatically.
 */
class CharacterXpAnimationStateMachine(
    val config: CharacterXpAnimationConfig = CharacterXpAnimationConfig.DEFAULT
) {
    var displayedLevel: Int = 0
        private set
    var displayedFraction: Float = 0f
        private set
    var phase: CharacterXpAnimPhase = CharacterXpAnimPhase.IDLE
        private set

    var pendingTargetLevel: Int = 0
        private set
    var pendingTargetFraction: Float = 0f
        private set

    private var fillStartFraction: Float = 0f
    private var phaseElapsedSec: Float = 0f
    private var lastEventId: Long = 0L
    private var initialized: Boolean = false

    val isAnimating: Boolean
        get() = phase != CharacterXpAnimPhase.IDLE

    /** Normalized [0f..1f] burst progress while in [CharacterXpAnimPhase.GOLD_MAX_GLOW]. */
    val burstProgress: Float
        get() {
            if (phase != CharacterXpAnimPhase.GOLD_MAX_GLOW) return 0f
            val dur = config.goldMaxGlowDurationSec.coerceAtLeast(0.001f)
            return (phaseElapsedSec / dur).coerceIn(0f, 1f)
        }

    /** Gold glow overlay alpha during [CharacterXpAnimPhase.GOLD_MAX_GLOW]. */
    val goldGlowAlpha: Float
        get() {
            if (phase != CharacterXpAnimPhase.GOLD_MAX_GLOW) return 0f
            val norm = burstProgress
            val envelope = if (norm < 0.35f) norm / 0.35f else (1f - norm) / 0.65f
            return envelope.coerceIn(0f, 1f) * 0.85f
        }

    /** Immediately aligns visual state with authoritative progression with zero animation. */
    fun snapTo(level: Int, fraction: Float, eventId: Long = 0L) {
        val safeLevel = level.coerceAtLeast(0)
        val safeFraction = fraction.coerceIn(0f, 1f)
        displayedLevel = safeLevel
        displayedFraction = safeFraction
        pendingTargetLevel = safeLevel
        pendingTargetFraction = safeFraction
        fillStartFraction = safeFraction
        phaseElapsedSec = 0f
        phase = CharacterXpAnimPhase.IDLE
        lastEventId = eventId
        initialized = true
    }

    /**
     * Submits an updated authoritative `(targetLevel, targetFraction)` snapshot.
     * - First submission snaps silently (no false animation on Continue/restore/init).
     * - Resetting downward (lower level, lower event ID, or lower fraction at same level)
     *   snaps silently rather than animating backward or replaying stale events.
     * - Consecutive upward gains coalesce cleanly without restarting [CharacterXpAnimPhase.GAIN_DELAY].
     */
    fun onTargetUpdated(targetLevel: Int, targetFraction: Float, eventId: Long = lastEventId) {
        val safeLevel = targetLevel.coerceAtLeast(0)
        val safeFraction = targetFraction.coerceIn(0f, 1f)
        if (!initialized) {
            snapTo(safeLevel, safeFraction, eventId)
            return
        }
        val isDownwardReset = safeLevel < pendingTargetLevel ||
            eventId < lastEventId ||
            (safeLevel == pendingTargetLevel && safeFraction + 1e-5f < pendingTargetFraction)
        if (isDownwardReset) {
            snapTo(safeLevel, safeFraction, eventId)
            return
        }
        val hasProgressIncrease = safeLevel > pendingTargetLevel ||
            (safeLevel == pendingTargetLevel && safeFraction > pendingTargetFraction + 1e-5f)
        val hasNewLevelEvent = eventId > lastEventId && safeLevel > displayedLevel
        lastEventId = eventId
        if (!hasProgressIncrease && !hasNewLevelEvent) {
            return
        }

        val leveledUpSincePending = safeLevel > pendingTargetLevel
        pendingTargetLevel = safeLevel
        pendingTargetFraction = safeFraction

        when (phase) {
            CharacterXpAnimPhase.IDLE -> {
                if (config.gainDelaySec > 0f) {
                    phase = CharacterXpAnimPhase.GAIN_DELAY
                    phaseElapsedSec = 0f
                } else {
                    enterActivePhaseFromIdle()
                }
            }
            CharacterXpAnimPhase.GAIN_DELAY -> {
                // Preserve elapsed delay so consecutive gains do not postpone fill indefinitely.
            }
            CharacterXpAnimPhase.ORDINARY_FILL,
            CharacterXpAnimPhase.CARRYOVER_FILL -> {
                if (leveledUpSincePending || pendingTargetLevel > displayedLevel) {
                    fillStartFraction = displayedFraction
                    phaseElapsedSec = 0f
                    phase = CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX
                } else {
                    // Continue smoothly from current displayed fraction toward new higher target.
                    fillStartFraction = displayedFraction
                    phaseElapsedSec = 0f
                }
            }
            CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX,
            CharacterXpAnimPhase.GOLD_MAX_GLOW -> {
                // Updated pending target will be picked up automatically after glow completes.
            }
        }
    }

    /** Advances animation state by [dtSec] (ignored when `<= 0f` or non-finite). */
    fun step(dtSec: Float) {
        if (!initialized || phase == CharacterXpAnimPhase.IDLE) return
        if (!dtSec.isFinite() || dtSec <= 0f) return

        var remaining = dtSec
        var guard = 0
        while (remaining > 0f && phase != CharacterXpAnimPhase.IDLE && guard < 16) {
            guard++
            when (phase) {
                CharacterXpAnimPhase.IDLE -> return

                CharacterXpAnimPhase.GAIN_DELAY -> {
                    val dur = config.gainDelaySec.coerceAtLeast(0f)
                    val need = (dur - phaseElapsedSec).coerceAtLeast(0f)
                    if (remaining >= need) {
                        remaining -= need
                        enterActivePhaseFromIdle()
                    } else {
                        phaseElapsedSec += remaining
                        remaining = 0f
                    }
                }

                CharacterXpAnimPhase.ORDINARY_FILL -> {
                    val dur = config.ordinaryFillDurationSec.coerceAtLeast(0.001f)
                    val need = (dur - phaseElapsedSec).coerceAtLeast(0f)
                    if (remaining >= need) {
                        remaining -= need
                        displayedFraction = pendingTargetFraction
                        fillStartFraction = pendingTargetFraction
                        phaseElapsedSec = 0f
                        phase = if (pendingTargetLevel > displayedLevel) {
                            CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX
                        } else {
                            CharacterXpAnimPhase.IDLE
                        }
                    } else {
                        phaseElapsedSec += remaining
                        remaining = 0f
                        val t = (phaseElapsedSec / dur).coerceIn(0f, 1f)
                        displayedFraction = lerp(fillStartFraction, pendingTargetFraction, easeOutCubic(t))
                    }
                }

                CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX -> {
                    val dur = config.levelUpFillToMaxDurationSec.coerceAtLeast(0.001f)
                    val need = (dur - phaseElapsedSec).coerceAtLeast(0f)
                    if (remaining >= need) {
                        remaining -= need
                        displayedFraction = 1f
                        fillStartFraction = 1f
                        phaseElapsedSec = 0f
                        phase = CharacterXpAnimPhase.GOLD_MAX_GLOW
                    } else {
                        phaseElapsedSec += remaining
                        remaining = 0f
                        val t = (phaseElapsedSec / dur).coerceIn(0f, 1f)
                        displayedFraction = lerp(fillStartFraction, 1f, easeOutCubic(t))
                    }
                }

                CharacterXpAnimPhase.GOLD_MAX_GLOW -> {
                    val dur = config.goldMaxGlowDurationSec.coerceAtLeast(0.001f)
                    val need = (dur - phaseElapsedSec).coerceAtLeast(0f)
                    if (remaining >= need) {
                        remaining -= need
                        displayedLevel = (displayedLevel + 1).coerceAtMost(pendingTargetLevel)
                        displayedFraction = 0f
                        fillStartFraction = 0f
                        phaseElapsedSec = 0f
                        phase = when {
                            pendingTargetLevel > displayedLevel -> CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX
                            pendingTargetFraction > 0f -> CharacterXpAnimPhase.CARRYOVER_FILL
                            else -> CharacterXpAnimPhase.IDLE
                        }
                    } else {
                        phaseElapsedSec += remaining
                        remaining = 0f
                        displayedFraction = 1f
                    }
                }

                CharacterXpAnimPhase.CARRYOVER_FILL -> {
                    val dur = config.carryoverFillDurationSec.coerceAtLeast(0.001f)
                    val need = (dur - phaseElapsedSec).coerceAtLeast(0f)
                    if (remaining >= need) {
                        remaining -= need
                        displayedFraction = pendingTargetFraction
                        fillStartFraction = pendingTargetFraction
                        phaseElapsedSec = 0f
                        phase = if (pendingTargetLevel > displayedLevel) {
                            CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX
                        } else {
                            CharacterXpAnimPhase.IDLE
                        }
                    } else {
                        phaseElapsedSec += remaining
                        remaining = 0f
                        val t = (phaseElapsedSec / dur).coerceIn(0f, 1f)
                        displayedFraction = lerp(fillStartFraction, pendingTargetFraction, easeOutCubic(t))
                    }
                }
            }
        }
    }

    private fun enterActivePhaseFromIdle() {
        phaseElapsedSec = 0f
        fillStartFraction = displayedFraction
        phase = when {
            pendingTargetLevel > displayedLevel -> CharacterXpAnimPhase.LEVEL_UP_FILL_TO_MAX
            pendingTargetFraction > displayedFraction + 1e-5f -> CharacterXpAnimPhase.ORDINARY_FILL
            else -> {
                displayedFraction = pendingTargetFraction
                CharacterXpAnimPhase.IDLE
            }
        }
    }

    private fun lerp(start: Float, end: Float, t: Float): Float =
        (start + (end - start) * t).coerceIn(0f, 1f)

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }
}
