package com.example.game.combat

import kotlin.math.floor
import kotlin.math.min
import kotlin.random.Random

/**
 * Immutable configuration for controlled damage variation applied during final hit
 * resolution.
 *
 * Defaults reflect the approved Gate A2.2b working values:
 * - Relative variation rate: `0.03` (`±3%`)
 * - Absolute variation magnitude cap: `2.0`
 *
 * Setting either [variationRate] or [variationAbsoluteCap] to `0.0` cleanly disables
 * controlled variation while preserving probabilistic rounding.
 */
data class CombatDamageResolutionConfig(
    val variationRate: Double = DEFAULT_VARIATION_RATE,
    val variationAbsoluteCap: Double = DEFAULT_VARIATION_ABSOLUTE_CAP
) {
    init {
        require(variationRate.isFinite() && variationRate >= 0.0) {
            "variationRate must be finite and non-negative (was $variationRate)."
        }
        require(variationAbsoluteCap.isFinite() && variationAbsoluteCap >= 0.0) {
            "variationAbsoluteCap must be finite and non-negative (was $variationAbsoluteCap)."
        }
    }

    /**
     * `true` when both [variationRate] and [variationAbsoluteCap] are positive.
     */
    val isVariationEnabled: Boolean
        get() = variationRate > 0.0 && variationAbsoluteCap > 0.0

    companion object {
        const val DEFAULT_VARIATION_RATE: Double = 0.03
        const val DEFAULT_VARIATION_ABSOLUTE_CAP: Double = 2.0

        val DEFAULT = CombatDamageResolutionConfig()
        val NO_VARIATION = CombatDamageResolutionConfig(
            variationRate = 0.0,
            variationAbsoluteCap = 0.0
        )
    }
}

/**
 * Injectable source of independent uniform random samples in the half-open interval
 * `[0.0, 1.0)`.
 *
 * Production callers should wrap a long-lived [Random] instance via [fromRandom]
 * instead of seeding a new generator per hit. Unit tests can supply predetermined
 * sample sequences via [fromSequence] or a custom lambda.
 */
fun interface DamageRandomSource {
    /**
     * Returns the next uniform sample in `[0.0, 1.0)`.
     */
    fun nextUnitSample(): Double

    companion object {
        /**
         * Adapts a caller-managed [Random] instance without global mutable state.
         */
        fun fromRandom(random: Random): DamageRandomSource =
            DamageRandomSource { random.nextDouble() }

        /**
         * Creates a deterministic source emitting [samples] in order.
         *
         * Throws [IllegalStateException] if the resolver attempts to consume more
         * samples than supplied, helping tests verify sample consumption counts.
         */
        fun fromSequence(vararg samples: Double): DamageRandomSource {
            val copy = samples.copyOf()
            var index = 0
            return DamageRandomSource {
                check(index < copy.size) {
                    "DamageRandomSource sequence exhausted after ${copy.size} sample(s)."
                }
                copy[index++]
            }
        }
    }
}

/**
 * Immutable breakdown of a single final hit resolution produced by
 * [CombatDamageResolver].
 *
 * Whole-damage fields ([roundedDamage] and [finalDamage]) use [Long] to match the
 * progression system's authoritative HP integer representation (`maxHpWhole`,
 * `currentHp`, healing) without narrowing truncation.
 *
 * Invariants:
 * - For immune or zero-raw-damage results: `finalDamage == 0L`,
 *   `minimumDamageApplied == false`, `variationRoll == null`, `roundingRoll == null`,
 *   `randomSamplesConsumed == 0`.
 * - For positive non-immune results: `rawDamage + appliedVariation == variedDamage`,
 *   `variedDamage >= 0.0`, and `finalDamage >= 1L`.
 */
data class CombatDamageResolution(
    val sourceResult: CombatDamageResult,
    val rawDamage: Double,
    val variationRate: Double,
    val variationAbsoluteCap: Double,
    val variationMagnitude: Double,
    val variationRoll: Double?,
    val appliedVariation: Double,
    val variedDamage: Double,
    val roundingRoll: Double?,
    val roundedDamage: Long,
    val finalDamage: Long,
    val minimumDamageApplied: Boolean,
    val isImmune: Boolean,
    val randomSamplesConsumed: Int
)

/**
 * Pure-Kotlin final hit damage resolver consuming deterministic unrounded
 * [CombatDamageResult] values produced by [CombatDamageCalculator].
 *
 * Resolution order:
 * 1. Validate `sourceResult.finalRawDamage` (finite, non-negative).
 * 2. Resolve true immunity (`sourceResult.isImmune == true`) to exact `0L`.
 * 3. Preserve exact zero raw damage (`finalRawDamage == 0.0`) as `0L`.
 * 4. Apply uniform signed controlled variation to positive raw damage when
 *    `variationMagnitude = min(cap, rawDamage * rate) > 0.0`.
 * 5. Apply probabilistic rounding to `variedDamage`.
 * 6. Enforce minimum successful damaging hit of [MINIMUM_POSITIVE_DAMAGE] (`1L`).
 *
 * Random sample consumption contract (strictly independent `[0.0, 1.0)` samples):
 * - Immune result (`isImmune == true`): **0 samples**.
 * - Zero raw damage (`finalRawDamage == 0.0`): **0 samples**.
 * - Positive non-immune hit with `variationMagnitude == 0.0` (variation disabled):
 *   **1 sample** (`roundingRoll`).
 * - Positive non-immune hit with `variationMagnitude > 0.0` (variation enabled):
 *   **2 samples** (first `variationRoll`, then `roundingRoll`).
 *
 * Safe integer conversion:
 * - Rejects values at or above `2^63` (`9223372036854775808.0`) and checked `Long`
 *   addition overflow with [ArithmeticException] rather than silently saturating.
 *
 * Does **not** modify legacy [DamageCalculator], apply HP changes, award XP, or
 * execute combat rules.
 */
object CombatDamageResolver {

    const val MINIMUM_POSITIVE_DAMAGE: Long = 1L

    // Exact IEEE-754 representation of 2^63 (first Double strictly exceeding Long.MAX_VALUE).
    private const val LONG_MAX_EXCLUSIVE_DOUBLE: Double = 9223372036854775808.0

    /**
     * Resolves [damageResult] into an immutable final whole-damage result using
     * independent random samples drawn from [randomSource].
     *
     * @throws IllegalArgumentException if `damageResult.finalRawDamage` is negative or
     *   non-finite, or if a consumed random sample is outside `[0.0, 1.0)` or non-finite.
     * @throws ArithmeticException if variation arithmetic overflows to a non-finite value
     *   or the resulting whole damage exceeds [Long.MAX_VALUE].
     */
    fun resolve(
        damageResult: CombatDamageResult,
        randomSource: DamageRandomSource,
        config: CombatDamageResolutionConfig = CombatDamageResolutionConfig.DEFAULT
    ): CombatDamageResolution {
        val rawInput = damageResult.finalRawDamage
        require(rawInput.isFinite() && rawInput >= 0.0) {
            "finalRawDamage must be finite and non-negative (was $rawInput)."
        }
        val rawDamage = normalizeZero(rawInput)

        if (damageResult.isImmune) {
            return zeroResolution(
                sourceResult = damageResult,
                rawDamage = rawDamage,
                config = config,
                isImmune = true
            )
        }

        if (rawDamage == 0.0) {
            return zeroResolution(
                sourceResult = damageResult,
                rawDamage = 0.0,
                config = config,
                isImmune = false
            )
        }

        val scaledVariation = rawDamage * config.variationRate
        if (!scaledVariation.isFinite()) {
            throw ArithmeticException(
                "variation calculation overflowed for rawDamage=$rawDamage, rate=${config.variationRate}."
            )
        }
        val variationMagnitude = normalizeZero(min(config.variationAbsoluteCap, scaledVariation))

        var samplesConsumed = 0
        val variationRoll: Double?
        val variedDamage: Double
        val appliedVariation: Double

        if (variationMagnitude > 0.0) {
            val roll = readValidatedUnitSample(randomSource, "variationRoll")
            samplesConsumed++
            variationRoll = roll
            val rawOffset = (roll * 2.0 - 1.0) * variationMagnitude
            val candidate = rawDamage + rawOffset
            if (!rawOffset.isFinite() || !candidate.isFinite()) {
                throw ArithmeticException(
                    "variedDamage overflowed for rawDamage=$rawDamage, offset=$rawOffset."
                )
            }
            variedDamage = normalizeZero(candidate.coerceAtLeast(0.0))
            appliedVariation = normalizeZero(variedDamage - rawDamage)
        } else {
            variationRoll = null
            variedDamage = rawDamage
            appliedVariation = 0.0
        }

        val roundingRoll = readValidatedUnitSample(randomSource, "roundingRoll")
        samplesConsumed++

        val wholePart = floor(variedDamage)
        val wholePartLong = toSafeNonNegativeLong(wholePart, "wholePart")
        val fraction = variedDamage - wholePart
        val roundedDamage = if (roundingRoll < fraction) {
            Math.addExact(wholePartLong, 1L)
        } else {
            wholePartLong
        }

        val minimumDamageApplied = roundedDamage < MINIMUM_POSITIVE_DAMAGE
        val finalDamage = if (minimumDamageApplied) MINIMUM_POSITIVE_DAMAGE else roundedDamage

        return CombatDamageResolution(
            sourceResult = damageResult,
            rawDamage = rawDamage,
            variationRate = config.variationRate,
            variationAbsoluteCap = config.variationAbsoluteCap,
            variationMagnitude = variationMagnitude,
            variationRoll = variationRoll,
            appliedVariation = appliedVariation,
            variedDamage = variedDamage,
            roundingRoll = roundingRoll,
            roundedDamage = roundedDamage,
            finalDamage = finalDamage,
            minimumDamageApplied = minimumDamageApplied,
            isImmune = false,
            randomSamplesConsumed = samplesConsumed
        )
    }

    /**
     * Convenience overload accepting a caller-managed Kotlin [Random] instance.
     */
    fun resolve(
        damageResult: CombatDamageResult,
        random: Random,
        config: CombatDamageResolutionConfig = CombatDamageResolutionConfig.DEFAULT
    ): CombatDamageResolution = resolve(
        damageResult = damageResult,
        randomSource = DamageRandomSource.fromRandom(random),
        config = config
    )

    private fun zeroResolution(
        sourceResult: CombatDamageResult,
        rawDamage: Double,
        config: CombatDamageResolutionConfig,
        isImmune: Boolean
    ): CombatDamageResolution = CombatDamageResolution(
        sourceResult = sourceResult,
        rawDamage = rawDamage,
        variationRate = config.variationRate,
        variationAbsoluteCap = config.variationAbsoluteCap,
        variationMagnitude = 0.0,
        variationRoll = null,
        appliedVariation = 0.0,
        variedDamage = 0.0,
        roundingRoll = null,
        roundedDamage = 0L,
        finalDamage = 0L,
        minimumDamageApplied = false,
        isImmune = isImmune,
        randomSamplesConsumed = 0
    )

    private fun readValidatedUnitSample(randomSource: DamageRandomSource, label: String): Double {
        val sample = randomSource.nextUnitSample()
        require(sample.isFinite() && sample >= 0.0 && sample < 1.0) {
            "$label must be finite and in [0.0, 1.0) (was $sample)."
        }
        return sample
    }

    private fun toSafeNonNegativeLong(value: Double, label: String): Long {
        if (!value.isFinite() || value < 0.0 || value >= LONG_MAX_EXCLUSIVE_DOUBLE) {
            throw ArithmeticException("$label cannot be converted safely to Long (was $value).")
        }
        return value.toLong()
    }

    private fun normalizeZero(value: Double): Double = if (value == 0.0) 0.0 else value
}
