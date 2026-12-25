package com.example

import com.example.game.ElementType
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceRewardCalculatorTest {

    // Vector 1: Mixed elemental defeat (simulates e.g. Plant-like defender relationships via lookup)
    @Test
    fun vector1_mixedElementalDefeat_matchesApprovedUnits() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 40)
            .record(ElementType.WATER, hpBefore = 40, hpAfter = 10)
            .record(ElementType.NEUTRAL, hpBefore = 10, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 10L,
            enemyLevel = 10,
            damageLedger = ledger
        ) { element ->
            when (element) {
                ElementType.FIRE -> LearningRelationship.ADVANTAGEOUS
                ElementType.WATER -> LearningRelationship.RESISTED
                else -> LearningRelationship.ORDINARY
            }
        }

        assertEquals(100_000L, result.characterXpUnits)
        assertEquals(120_000L, result.elementXpUnitsOf(ElementType.FIRE))
        assertEquals(15_000L, result.elementXpUnitsOf(ElementType.WATER))
        assertEquals(10_000L, result.elementXpUnitsOf(ElementType.NEUTRAL))
        assertEquals(0L, result.elementXpUnitsOf(ElementType.AIR))
        assertEquals(0L, result.elementXpUnitsOf(ElementType.EARTH))
        assertFalse(ElementType.AIR in result.rewardsByElement)
        assertFalse(ElementType.EARTH in result.rewardsByElement)
    }

    // Vector 2: Healing and overkill
    @Test
    fun vector2_healingAndOverkill_usesActualDamageOnly() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 40)
            .record(ElementType.WATER, hpBefore = 40, hpAfter = 90) // heal: 0 credited
            .record(ElementType.FIRE, hpBefore = 90, hpAfter = 60)
            .record(ElementType.NEUTRAL, hpBefore = 60, hpAfter = -20) // overkill clamped to 0

        assertEquals(150L, ledger.totalActualDamage)
        assertEquals(90L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(60L, ledger.contributionOf(ElementType.NEUTRAL))

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 10L,
            enemyLevel = 10,
            damageLedger = ledger
        ) { element ->
            when (element) {
                ElementType.FIRE -> LearningRelationship.ADVANTAGEOUS
                else -> LearningRelationship.ORDINARY
            }
        }

        assertEquals(100_000L, result.characterXpUnits)
        assertEquals(120_000L, result.elementXpUnitsOf(ElementType.FIRE))
        assertEquals(40_000L, result.elementXpUnitsOf(ElementType.NEUTRAL))
        assertEquals(0L, result.elementXpUnitsOf(ElementType.WATER))
    }

    // Vector 3: Same-element resistance
    @Test
    fun vector3_sameElementResistance_overridesResistanceToTwoTimes() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.WATER, hpBefore = 20, hpAfter = 0)

        val relationship = ExperienceRewardCalculator.resolveLearningRelationship(
            isSameElement = true,
            isAdvantageous = false,
            isResisted = true
        )
        assertEquals(LearningRelationship.SAME_ELEMENT, relationship)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 10L,
            enemyLevel = 1,
            damageLedger = ledger
        ) { relationship }

        assertEquals(10_000L, result.characterXpUnits)
        assertEquals(20_000L, result.elementXpUnitsOf(ElementType.WATER))
    }

    // Vector 4: Fractional thirds (rounded half-up independently; residue not redistributed)
    @Test
    fun vector4_fractionalThirds_roundsEachElementOnceHalfUp() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 3, hpAfter = 2)
            .record(ElementType.NEUTRAL, hpBefore = 2, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 1L,
            enemyLevel = 1,
            damageLedger = ledger
        ) { element ->
            when (element) {
                ElementType.FIRE -> LearningRelationship.ADVANTAGEOUS
                else -> LearningRelationship.ORDINARY
            }
        }

        assertEquals(1_000L, result.characterXpUnits)
        assertEquals(667L, result.elementXpUnitsOf(ElementType.FIRE))
        assertEquals(667L, result.elementXpUnitsOf(ElementType.NEUTRAL))
    }

    // Vector 5: Opening enemy level fallback (enemyLevel = 0 treated as 1)
    @Test
    fun vector5_openingEnemyLevelZero_fallsBackToLevelOne() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.NEUTRAL, hpBefore = 20, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 10L,
            enemyLevel = 0,
            damageLedger = ledger
        ) {
            ExperienceRewardCalculator.resolveLearningRelationship(isSameElement = true)
        }

        assertEquals(10_000L, result.characterXpUnits)
        assertEquals(20_000L, result.elementXpUnitsOf(ElementType.NEUTRAL))
    }

    @Test
    fun learningRelationshipPrecedence_handlesOrdinaryResistedAndNonStackingSame() {
        assertEquals(
            LearningRelationship.ORDINARY,
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = false,
                isAdvantageous = false,
                isResisted = false
            )
        )
        assertEquals(
            LearningRelationship.RESISTED,
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = false,
                isAdvantageous = false,
                isResisted = true
            )
        )
        assertEquals(
            LearningRelationship.ADVANTAGEOUS,
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = false,
                isAdvantageous = true,
                isResisted = true
            )
        )
        // Same element + advantageous must stay 2/1 and never stack to 4/1
        assertEquals(
            LearningRelationship.SAME_ELEMENT,
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = true,
                isAdvantageous = true,
                isResisted = false
            )
        )
        assertEquals(2L, LearningRelationship.SAME_ELEMENT.numerator)
        assertEquals(1L, LearningRelationship.SAME_ELEMENT.denominator)
        assertEquals(
            LearningRelationship.SAME_ELEMENT,
            ExperienceRewardCalculator.resolveLearningRelationship(
                isSameElement = true,
                isAdvantageous = true,
                isResisted = true
            )
        )
    }

    @Test
    fun emptyLedger_avoidsDivisionByZeroAndGrantsNoElementalXp() {
        val result = ExperienceRewardCalculator.calculate(
            baseXp = 10L,
            enemyLevel = 5,
            damageLedger = EnemyDamageLedger.empty()
        ) { LearningRelationship.SAME_ELEMENT }

        assertEquals(50_000L, result.characterXpUnits)
        assertTrue(result.rewardsByElement.isEmpty())
        for (element in ElementType.entries) {
            assertEquals(0L, result.elementXpUnitsOf(element))
        }
    }

    @Test
    fun zeroBaseXp_returnsZeroCharacterAndElementalXp() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.EARTH, hpBefore = 100, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 0L,
            enemyLevel = 15,
            damageLedger = ledger
        ) { LearningRelationship.SAME_ELEMENT }

        assertEquals(0L, result.characterXpUnits)
        assertEquals(0L, result.elementXpUnitsOf(ElementType.EARTH))
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeBaseXp_isRejected() {
        ExperienceRewardCalculator.calculate(
            baseXp = -1L,
            enemyLevel = 1,
            damageLedger = EnemyDamageLedger.empty()
        ) { LearningRelationship.ORDINARY }
    }

    @Test
    fun exactHalfUnitRounding_roundsUpward() {
        // baseXp = 1, level = 1 -> character = 1000 units.
        // With totalDamage = 4000 and contribution = 1 at 1x -> 1000/4000 = 0.25 -> 0 units.
        // With contribution = 2 at 1x -> 2000/4000 = 0.50 exact -> rounds UP to 1 unit.
        // With contribution = 3 at 1x -> 3000/4000 = 0.75 -> 1 unit.
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.AIR, hpBefore = 4_000, hpAfter = 3_999)      // 1 HP -> 0.25 -> 0
            .record(ElementType.WATER, hpBefore = 3_999, hpAfter = 3_997)    // 2 HP -> 0.50 -> 1
            .record(ElementType.FIRE, hpBefore = 3_997, hpAfter = 3_994)     // 3 HP -> 0.75 -> 1
            .record(ElementType.NEUTRAL, hpBefore = 3_994, hpAfter = 0)      // 3994 HP

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 1L,
            enemyLevel = 1,
            damageLedger = ledger
        ) { LearningRelationship.ORDINARY }

        assertEquals(0L, result.elementXpUnitsOf(ElementType.AIR))
        assertEquals(1L, result.elementXpUnitsOf(ElementType.WATER))
        assertEquals(1L, result.elementXpUnitsOf(ElementType.FIRE))
        assertEquals(999L, result.elementXpUnitsOf(ElementType.NEUTRAL)) // 998.5 exact -> 999
    }

    @Test
    fun multipleHitsAggregateBeforeRounding() {
        // Three separate 1-HP Fire hits out of 3 total HP = 3/3 = 1000 units (not 3 * 333 = 999).
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 3, hpAfter = 2)
            .record(ElementType.FIRE, hpBefore = 2, hpAfter = 1)
            .record(ElementType.FIRE, hpBefore = 1, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 1L,
            enemyLevel = 1,
            damageLedger = ledger
        ) { LearningRelationship.ORDINARY }

        assertEquals(1_000L, result.characterXpUnits)
        assertEquals(1_000L, result.elementXpUnitsOf(ElementType.FIRE))
    }

    @Test
    fun inputLedgerRemainsUnchanged_andResultMapIsUnmodifiable() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 60)
            .record(ElementType.EARTH, hpBefore = 60, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = 5L,
            enemyLevel = 4,
            damageLedger = ledger
        ) { LearningRelationship.ORDINARY }

        assertEquals(40L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(60L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(100L, ledger.totalActualDamage)

        @Suppress("UNCHECKED_CAST")
        val mutableAttempt = result.rewardsByElement as MutableMap<ElementType, Long>
        var threwUnsupported = false
        try {
            mutableAttempt[ElementType.AIR] = 999_999L
        } catch (_: UnsupportedOperationException) {
            threwUnsupported = true
        }
        assertTrue("Expected rewardsByElement to be unmodifiable", threwUnsupported)
        assertEquals(0L, result.elementXpUnitsOf(ElementType.AIR))
    }

    @Test
    fun largeIntermediateValues_doNotSilentlyOverflow() {
        // characterXpUnits fits in Long (~9.22e18), while numerator * contributed * 2 (~1.84e25)
        // vastly exceeds Long.MAX_VALUE before dividing back down to an exact Long result.
        val baseXp = Long.MAX_VALUE / 1_000L
        val halfTotal = 1_000_000_000
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = halfTotal * 2, hpAfter = halfTotal)
            .record(ElementType.WATER, hpBefore = halfTotal, hpAfter = 0)

        val result = ExperienceRewardCalculator.calculate(
            baseXp = baseXp,
            enemyLevel = 1,
            damageLedger = ledger
        ) { element ->
            if (element == ElementType.FIRE) LearningRelationship.ADVANTAGEOUS
            else LearningRelationship.RESISTED
        }

        val expectedCharacterUnits = baseXp * 1_000L
        assertEquals(expectedCharacterUnits, result.characterXpUnits)
        assertEquals(expectedCharacterUnits, result.elementXpUnitsOf(ElementType.FIRE))
        assertEquals(expectedCharacterUnits / 4L, result.elementXpUnitsOf(ElementType.WATER))
    }

    @Test(expected = ArithmeticException::class)
    fun finalResultExceedingLongMax_throwsArithmeticExceptionInsteadOfOverflowing() {
        ExperienceRewardCalculator.calculate(
            baseXp = Long.MAX_VALUE,
            enemyLevel = 2,
            damageLedger = EnemyDamageLedger.empty()
        ) { LearningRelationship.ORDINARY }
    }

    @Test
    fun determinismAndCharacterXpIndependenceFromLearningClassifications() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 30)
            .record(ElementType.AIR, hpBefore = 30, hpAfter = 0)

        val runA = ExperienceRewardCalculator.calculate(10L, 5, ledger) { LearningRelationship.ADVANTAGEOUS }
        val runA2 = ExperienceRewardCalculator.calculate(10L, 5, ledger) { LearningRelationship.ADVANTAGEOUS }
        val runB = ExperienceRewardCalculator.calculate(10L, 5, ledger) { LearningRelationship.RESISTED }

        assertEquals(runA, runA2)
        assertEquals(50_000L, runA.characterXpUnits)
        assertEquals(runA.characterXpUnits, runB.characterXpUnits)
        assertTrue(runA.elementXpUnitsOf(ElementType.FIRE) > runB.elementXpUnitsOf(ElementType.FIRE))
    }
}
