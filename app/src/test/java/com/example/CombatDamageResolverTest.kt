package com.example

import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.CombatDamageResult
import com.example.game.combat.DamageRandomSource
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTrainingRanks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class CombatDamageResolverTest {

    private val eps = 1e-9

    private val failIfConsumed = DamageRandomSource {
        throw AssertionError("Unexpected random sample consumption.")
    }

    private fun syntheticResult(
        finalRawDamage: Double,
        isImmune: Boolean = false
    ): CombatDamageResult = CombatDamageResult(
        attackEffective = 8.0,
        defenseEffective = 8.0,
        abilityPower = 0.32,
        effectiveness = if (isImmune) 0.0 else 1.0,
        attackingElementLevel = 1,
        direction = CombatDamageDirection.OUTGOING,
        elementalLevelMultiplier = 1.0,
        defenseFactor = 1.0,
        damageBeforeTrainingMitigation = finalRawDamage,
        trainingMitigationMultiplier = 1.0,
        finalRawDamage = finalRawDamage,
        isImmune = isImmune
    )

    // --- Test 1: No variation ---

    @Test
    fun test1_noVariation_roundsProbabilisticallyAround2_56() {
        val raw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(2.56, raw.finalRawDamage, eps)

        val roundUp = CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = DamageRandomSource.fromSequence(0.20),
            config = CombatDamageResolutionConfig.NO_VARIATION
        )
        assertEquals(0.0, roundUp.variationMagnitude, 0.0)
        assertNull(roundUp.variationRoll)
        assertEquals(0.0, roundUp.appliedVariation, 0.0)
        assertEquals(2.56, roundUp.variedDamage, eps)
        assertEquals(0.20, roundUp.roundingRoll!!, 0.0)
        assertEquals(3L, roundUp.roundedDamage)
        assertEquals(3L, roundUp.finalDamage)
        assertFalse(roundUp.minimumDamageApplied)
        assertFalse(roundUp.isImmune)
        assertEquals(1, roundUp.randomSamplesConsumed)

        val roundDown = CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = DamageRandomSource.fromSequence(0.80),
            config = CombatDamageResolutionConfig.NO_VARIATION
        )
        assertEquals(2L, roundDown.roundedDamage)
        assertEquals(2L, roundDown.finalDamage)
        assertEquals(1, roundDown.randomSamplesConsumed)
    }

    // --- Test 2: Exact whole damage ---

    @Test
    fun test2_exactWholeDamage_neverRoundsUpForValidUnitSamples() {
        val raw = syntheticResult(3.0)
        val samples = listOf(0.0, 1e-12, 0.25, 0.5, 0.999999999999)
        for (sample in samples) {
            val resolved = CombatDamageResolver.resolve(
                damageResult = raw,
                randomSource = DamageRandomSource.fromSequence(sample),
                config = CombatDamageResolutionConfig.NO_VARIATION
            )
            assertEquals("sample=$sample", 3L, resolved.finalDamage)
            assertEquals(3L, resolved.roundedDamage)
            assertFalse(resolved.minimumDamageApplied)
            assertEquals(1, resolved.randomSamplesConsumed)
        }
    }

    // --- Test 3: Negative variation boundary ---

    @Test
    fun test3_negativeVariationBoundary_on10_0() {
        val resolved = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(0.0, 0.99),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0.30, resolved.variationMagnitude, eps)
        assertEquals(-0.30, resolved.appliedVariation, eps)
        assertEquals(9.70, resolved.variedDamage, eps)
        assertEquals(9L, resolved.roundedDamage)
        assertEquals(9L, resolved.finalDamage)
        assertEquals(2, resolved.randomSamplesConsumed)
    }

    // --- Test 4: Midpoint variation ---

    @Test
    fun test4_midpointVariation_on10_0() {
        val resolved = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(0.5, 0.5),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0.30, resolved.variationMagnitude, eps)
        assertEquals(0.0, resolved.appliedVariation, eps)
        assertEquals(10.0, resolved.variedDamage, eps)
        assertEquals(10L, resolved.finalDamage)
        assertEquals(2, resolved.randomSamplesConsumed)
    }

    // --- Test 5: Positive variation ---

    @Test
    fun test5_positiveVariation_on10_0() {
        val resolved = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(0.75, 0.10),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0.30, resolved.variationMagnitude, eps)
        assertEquals(0.15, resolved.appliedVariation, eps)
        assertEquals(10.15, resolved.variedDamage, eps)
        assertEquals(11L, resolved.finalDamage)
        assertEquals(2, resolved.randomSamplesConsumed)
    }

    // --- Test 6: Absolute variation cap ---

    @Test
    fun test6_absoluteVariationCap_clampsAt2_0On100_0() {
        val low = CombatDamageResolver.resolve(
            damageResult = syntheticResult(100.0),
            randomSource = DamageRandomSource.fromSequence(0.0, 0.0),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(2.0, low.variationMagnitude, eps)
        assertEquals(-2.0, low.appliedVariation, eps)
        assertEquals(98.0, low.variedDamage, eps)
        assertEquals(98L, low.finalDamage)

        val high = CombatDamageResolver.resolve(
            damageResult = syntheticResult(100.0),
            randomSource = DamageRandomSource.fromSequence(0.9999, 0.5),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(2.0, high.variationMagnitude, eps)
        assertEquals((0.9999 * 2.0 - 1.0) * 2.0, high.appliedVariation, eps)
        assertTrue(high.appliedVariation < 2.0 && high.appliedVariation > 1.999)
        assertEquals(100.0 + high.appliedVariation, high.variedDamage, eps)
        assertEquals(102L, high.finalDamage)
    }

    // --- Test 7: Minimum successful damaging hit ---

    @Test
    fun test7_minimumSuccessfulDamagingHit_lifts0_40To1() {
        val raw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.05,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(0.40, raw.finalRawDamage, eps)

        val resolved = CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = DamageRandomSource.fromSequence(0.0, 0.99),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0.388, resolved.variedDamage, eps)
        assertEquals(0L, resolved.roundedDamage)
        assertEquals(1L, resolved.finalDamage)
        assertTrue(resolved.minimumDamageApplied)
        assertFalse(resolved.isImmune)
        assertEquals(2, resolved.randomSamplesConsumed)
    }

    // --- Test 8: True immunity ---

    @Test
    fun test8_trueImmunity_returnsExactZeroWithoutConsumingRng() {
        val immune = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 16_800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 0.0,
            attackingElementLevel = 50
        )
        assertTrue(immune.isImmune)
        assertEquals(0.0, immune.finalRawDamage, 0.0)

        val resolved = CombatDamageResolver.resolve(
            damageResult = immune,
            randomSource = failIfConsumed,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertTrue(resolved.isImmune)
        assertEquals(0L, resolved.roundedDamage)
        assertEquals(0L, resolved.finalDamage)
        assertFalse(resolved.minimumDamageApplied)
        assertNull(resolved.variationRoll)
        assertNull(resolved.roundingRoll)
        assertEquals(0, resolved.randomSamplesConsumed)
    }

    // --- Test 9: Zero-power attack ---

    @Test
    fun test9_zeroPowerAttack_returnsExactZeroWithoutMinimumOrRng() {
        val zeroPower = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.0,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertFalse(zeroPower.isImmune)
        assertEquals(0.0, zeroPower.finalRawDamage, 0.0)

        val resolved = CombatDamageResolver.resolve(
            damageResult = zeroPower,
            randomSource = failIfConsumed,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertFalse(resolved.isImmune)
        assertEquals(0L, resolved.roundedDamage)
        assertEquals(0L, resolved.finalDamage)
        assertFalse(resolved.minimumDamageApplied)
        assertEquals(0, resolved.randomSamplesConsumed)
    }

    // --- Test 10: Zero Attack ---

    @Test
    fun test10_zeroAttackWithPositiveDefense_returnsExactZeroWithoutMinimumOrRng() {
        val zeroAttack = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 0L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertFalse(zeroAttack.isImmune)
        assertEquals(0.0, zeroAttack.finalRawDamage, 0.0)

        val resolved = CombatDamageResolver.resolve(
            damageResult = zeroAttack,
            randomSource = failIfConsumed,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0L, resolved.finalDamage)
        assertFalse(resolved.minimumDamageApplied)
        assertEquals(0, resolved.randomSamplesConsumed)
    }

    // --- Test 11: Independent random samples ---

    @Test
    fun test11_variationAndRoundingConsumeIndependentSamplesInOrder() {
        val recorded = mutableListOf<Double>()
        val sequence = listOf(0.0, 0.10) // variationRoll = 0.0 -> 9.70, roundingRoll = 0.10 < 0.70 -> 10
        var idx = 0
        val spySource = DamageRandomSource {
            val v = sequence[idx++]
            recorded.add(v)
            v
        }

        val resolved = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = spySource,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(sequence, recorded)
        assertEquals(0.0, resolved.variationRoll!!, 0.0)
        assertEquals(0.10, resolved.roundingRoll!!, 0.0)
        assertEquals(9.70, resolved.variedDamage, eps)
        assertEquals(10L, resolved.finalDamage)
        assertEquals(2, resolved.randomSamplesConsumed)

        // Swapping the order must change the result because samples are independent.
        val swapped = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(0.10, 0.0),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(9.76, swapped.variedDamage, eps)
        assertTrue(resolved.variedDamage != swapped.variedDamage)
    }

    @Test(expected = IllegalStateException::class)
    fun test11b_missingRoundingSample_throwsInsteadOfReusingVariationSample() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(0.5),
            config = CombatDamageResolutionConfig.DEFAULT
        )
    }

    // --- Test 12: Repeatability ---

    @Test
    fun test12_identicalInputsAndSeededRandom_produceIdenticalResults() {
        val raw = syntheticResult(12.345)
        val first = CombatDamageResolver.resolve(raw, Random(42L), CombatDamageResolutionConfig.DEFAULT)
        val second = CombatDamageResolver.resolve(raw, Random(42L), CombatDamageResolutionConfig.DEFAULT)
        assertEquals(first, second)

        val seq1 = CombatDamageResolver.resolve(
            raw,
            DamageRandomSource.fromSequence(0.25, 0.65),
            CombatDamageResolutionConfig.DEFAULT
        )
        val seq2 = CombatDamageResolver.resolve(
            raw,
            DamageRandomSource.fromSequence(0.25, 0.65),
            CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(seq1, seq2)
    }

    // --- Test 13: Probabilistic rounding distribution ---

    @Test
    fun test13_probabilisticRoundingDistribution_over10000MidpointSamples() {
        val raw = syntheticResult(2.56)
        val sampleCount = 10_000
        var count2 = 0
        var count3 = 0
        var sum = 0L

        for (i in 0 until sampleCount) {
            val roll = (i + 0.5) / sampleCount.toDouble()
            val resolved = CombatDamageResolver.resolve(
                damageResult = raw,
                randomSource = DamageRandomSource.fromSequence(roll),
                config = CombatDamageResolutionConfig.NO_VARIATION
            )
            when (resolved.finalDamage) {
                2L -> count2++
                3L -> count3++
                else -> throw AssertionError("Unexpected damage: ${resolved.finalDamage}")
            }
            sum += resolved.finalDamage
        }

        val mean = sum.toDouble() / sampleCount.toDouble()
        assertEquals(5_600, count3)
        assertEquals(4_400, count2)
        assertTrue("Expected mean close to 2.56 (was $mean)", abs(mean - 2.56) < 0.001)
    }

    // --- Test 14: Configurable variation ---

    @Test
    fun test14_customVariationConfig_andZeroRateOrZeroCapDisableVariation() {
        val custom = CombatDamageResolutionConfig(
            variationRate = 0.10,
            variationAbsoluteCap = 1.5
        )
        // 10.0 * 0.10 = 1.0 < 1.5 -> magnitude 1.0
        val uncapped = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(1.0 - 1e-12, 0.99),
            config = custom
        )
        assertEquals(1.0, uncapped.variationMagnitude, eps)
        assertEquals(11.0, uncapped.variedDamage, eps)

        // 50.0 * 0.10 = 5.0 > 1.5 -> capped at 1.5
        val capped = CombatDamageResolver.resolve(
            damageResult = syntheticResult(50.0),
            randomSource = DamageRandomSource.fromSequence(0.0, 0.99),
            config = custom
        )
        assertEquals(1.5, capped.variationMagnitude, eps)
        assertEquals(48.5, capped.variedDamage, eps)

        val zeroRate = CombatDamageResolutionConfig(variationRate = 0.0, variationAbsoluteCap = 2.0)
        assertFalse(zeroRate.isVariationEnabled)
        val resZeroRate = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.4),
            randomSource = DamageRandomSource.fromSequence(0.9),
            config = zeroRate
        )
        assertEquals(0.0, resZeroRate.variationMagnitude, 0.0)
        assertEquals(10.4, resZeroRate.variedDamage, eps)
        assertEquals(1, resZeroRate.randomSamplesConsumed)

        val zeroCap = CombatDamageResolutionConfig(variationRate = 0.03, variationAbsoluteCap = 0.0)
        assertFalse(zeroCap.isVariationEnabled)
        val resZeroCap = CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.4),
            randomSource = DamageRandomSource.fromSequence(0.1),
            config = zeroCap
        )
        assertEquals(0.0, resZeroCap.variationMagnitude, 0.0)
        assertEquals(10.4, resZeroCap.variedDamage, eps)
        assertEquals(11L, resZeroCap.finalDamage)
        assertEquals(1, resZeroCap.randomSamplesConsumed)
    }

    // --- Test 15: Invalid input handling ---

    @Test(expected = IllegalArgumentException::class)
    fun test15a_negativeRawDamage_isRejected() {
        CombatDamageResolver.resolve(syntheticResult(-0.01), failIfConsumed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15b_nanRawDamage_isRejected() {
        CombatDamageResolver.resolve(syntheticResult(Double.NaN), failIfConsumed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15c_infiniteRawDamage_isRejected() {
        CombatDamageResolver.resolve(syntheticResult(Double.POSITIVE_INFINITY), failIfConsumed)
    }

    @Test(expected = ArithmeticException::class)
    fun test15d_unsafeOverflowRawDamage_throwsArithmeticException() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(9223372036854775808.0), // 2^63
            randomSource = DamageRandomSource.fromSequence(0.5),
            config = CombatDamageResolutionConfig.NO_VARIATION
        )
    }

    @Test(expected = ArithmeticException::class)
    fun test15e_variationArithmeticOverflow_throwsArithmeticException() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(Double.MAX_VALUE),
            randomSource = DamageRandomSource.fromSequence(0.5, 0.5),
            config = CombatDamageResolutionConfig.DEFAULT
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15f_negativeVariationRate_isRejected() {
        CombatDamageResolutionConfig(variationRate = -0.01)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15g_nanVariationCap_isRejected() {
        CombatDamageResolutionConfig(variationAbsoluteCap = Double.NaN)
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15h_variationSampleEqualToOne_isRejected() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(1.0, 0.5)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15i_negativeRoundingSample_isRejected() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(-0.1),
            config = CombatDamageResolutionConfig.NO_VARIATION
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun test15j_nanRoundingSample_isRejected() {
        CombatDamageResolver.resolve(
            damageResult = syntheticResult(10.0),
            randomSource = DamageRandomSource.fromSequence(Double.NaN),
            config = CombatDamageResolutionConfig.NO_VARIATION
        )
    }

    @Test
    fun test15k_excessiveCustomVariationClampsVariedDamageNonNegative() {
        val extremeConfig = CombatDamageResolutionConfig(
            variationRate = 2.0,
            variationAbsoluteCap = 100.0
        )
        val resolved = CombatDamageResolver.resolve(
            damageResult = syntheticResult(5.0),
            randomSource = DamageRandomSource.fromSequence(0.0, 0.99),
            config = extremeConfig
        )
        assertEquals(0.0, resolved.variedDamage, 0.0)
        assertEquals(-5.0, resolved.appliedVariation, 0.0)
        assertEquals(0L, resolved.roundedDamage)
        assertEquals(1L, resolved.finalDamage)
        assertTrue(resolved.minimumDamageApplied)
    }

    // --- Opening Rat and Wolf fixtures (Tests 16–21) ---

    private fun sampleGridResults(raw: CombatDamageResult): Set<Long> {
        val variationRolls = listOf(0.0, 0.25, 0.5, 0.75, 0.999999999)
        val roundingRolls = listOf(0.0, 0.1, 0.25, 0.5, 0.75, 0.9, 0.999999999)
        val outcomes = sortedSetOf<Long>()
        for (v in variationRolls) {
            for (r in roundingRolls) {
                val res = CombatDamageResolver.resolve(
                    damageResult = raw,
                    randomSource = DamageRandomSource.fromSequence(v, r),
                    config = CombatDamageResolutionConfig.DEFAULT
                )
                outcomes.add(res.finalDamage)
            }
        }
        return outcomes
    }

    // --- Test 16: Opening Rat Strike fixture ---

    @Test
    fun test16_openingRatStrike_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Close Attack 8.00
        val raw = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = playerStats,
            useCloseAttack = true,
            defenderDefenseHundredths = 470L, // Rat Defense 4.70 (creature level 0)
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1 // Neutral level 1 -> multiplier 1.0
        )
        assertEquals(3.22519685, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(3L, 4L), outcomes)
    }

    // --- Test 17: Opening Rat Slingshot fixture ---

    @Test
    fun test17_openingRatSlingshot_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Far Attack 8.00
        val raw = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = playerStats,
            useCloseAttack = false,
            defenderDefenseHundredths = 470L,
            abilityPower = 0.28,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(2.82204724, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(2L, 3L), outcomes)
    }

    // --- Test 18: Opening Rat bite fixture ---

    @Test
    fun test18_openingRatBite_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Defense 8.00
        val raw = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 600L, // Rat Attack 6.00
            defenderPlayerStats = playerStats,
            earnedDefenseRanks = CharacterTrainingRanks.NONE,
            abilityPower = 0.16,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(0.82285714, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(1L), outcomes)

        val minHit = CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = DamageRandomSource.fromSequence(0.0, 0.99),
            config = CombatDamageResolutionConfig.DEFAULT
        )
        assertEquals(0L, minHit.roundedDamage)
        assertEquals(1L, minHit.finalDamage)
        assertTrue(minHit.minimumDamageApplied)
    }

    // --- Test 19: Opening Wolf Strike fixture ---

    @Test
    fun test19_openingWolfStrike_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Close Attack 8.00
        val raw = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = playerStats,
            useCloseAttack = true,
            defenderDefenseHundredths = 1_848L, // Wolf Defense 18.48 (creature level 1)
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(1.54682779, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(1L, 2L), outcomes)
    }

    // --- Test 20: Opening Wolf Slingshot fixture ---

    @Test
    fun test20_openingWolfSlingshot_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Far Attack 8.00
        val raw = CombatDamageCalculator.calculateOutgoingFromStats(
            attackerStats = playerStats,
            useCloseAttack = false,
            defenderDefenseHundredths = 1_848L,
            abilityPower = 0.28,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(1.35347432, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(1L, 2L), outcomes)
    }

    // --- Test 21: Opening Wolf bite fixture ---

    @Test
    fun test21_openingWolfBite_fixture() {
        val playerStats = CharacterStatsCalculator.calculate(0) // Defense 8.00
        val raw = CombatDamageCalculator.calculateIncomingToPlayer(
            enemyAttackHundredths = 2_086L, // Wolf Attack 20.86
            defenderPlayerStats = playerStats,
            earnedDefenseRanks = CharacterTrainingRanks.NONE,
            abilityPower = 0.12,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        assertEquals(3.61862453, raw.finalRawDamage, 1e-8)

        val outcomes = sampleGridResults(raw)
        assertEquals(setOf(3L, 4L), outcomes)
    }

    // --- Test 22: Immutability ---

    @Test
    fun test22_immutability_leavesOriginalResultAndConfigUnchanged() {
        val raw = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = 800L,
            defenseStatHundredths = 800L,
            abilityPower = 0.32,
            effectiveness = 1.0,
            attackingElementLevel = 1
        )
        val rawSnapshot = raw.copy()
        val config = CombatDamageResolutionConfig(variationRate = 0.03, variationAbsoluteCap = 2.0)
        val configSnapshot = config.copy()

        val resolution = CombatDamageResolver.resolve(
            damageResult = raw,
            randomSource = DamageRandomSource.fromSequence(0.2, 0.8),
            config = config
        )

        assertEquals(rawSnapshot, raw)
        assertEquals(configSnapshot, config)
        assertEquals(rawSnapshot, resolution.sourceResult)
    }
}
