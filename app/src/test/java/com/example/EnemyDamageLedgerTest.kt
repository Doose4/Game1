package com.example

import com.example.game.ElementType
import com.example.game.progression.EnemyDamageLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class EnemyDamageLedgerTest {

    private val fractionTolerance = 1e-9

    @Test
    fun emptyLedger_returnsZeroTotalsAndSafeZeroFractions() {
        val ledger = EnemyDamageLedger.empty()

        assertEquals(0L, ledger.totalActualDamage)
        for (element in ElementType.entries) {
            assertEquals(0L, ledger.contributionOf(element))
            assertEquals(0.0, ledger.contributionFraction(element), fractionTolerance)
        }
    }

    @Test
    fun singleValidHit_recordsExactHpRemoved() {
        val ledger = EnemyDamageLedger.empty().record(
            element = ElementType.FIRE,
            hpBefore = 100,
            hpAfter = 70
        )

        assertEquals(30L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(30L, ledger.totalActualDamage)
        assertEquals(1.0, ledger.contributionFraction(ElementType.FIRE), fractionTolerance)
    }

    @Test
    fun repeatedHitsFromSameElement_accumulateCorrectly() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.WATER, hpBefore = 100, hpAfter = 82)
            .record(ElementType.WATER, hpBefore = 82, hpAfter = 50)
            .record(ElementType.WATER, hpBefore = 50, hpAfter = 35)

        assertEquals(65L, ledger.contributionOf(ElementType.WATER))
        assertEquals(65L, ledger.totalActualDamage)
        assertEquals(1.0, ledger.contributionFraction(ElementType.WATER), fractionTolerance)
    }

    @Test
    fun multipleElements_maintainIndependentContributionsAndSumFractionsToOne() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.AIR, hpBefore = 120, hpAfter = 90)
            .record(ElementType.WATER, hpBefore = 90, hpAfter = 30)
            .record(ElementType.EARTH, hpBefore = 30, hpAfter = 0)

        assertEquals(30L, ledger.contributionOf(ElementType.AIR))
        assertEquals(60L, ledger.contributionOf(ElementType.WATER))
        assertEquals(30L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(0L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(0L, ledger.contributionOf(ElementType.NEUTRAL))
        assertEquals(120L, ledger.totalActualDamage)

        val sum = ElementType.entries.sumOf { ledger.contributionFraction(it) }
        assertEquals(1.0, sum, fractionTolerance)
    }

    @Test
    fun designExample_matchesExpectedContributionsAndFractions() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.NEUTRAL, hpBefore = 100, hpAfter = 85)
            .record(ElementType.FIRE, hpBefore = 85, hpAfter = 65)
            .record(ElementType.FIRE, hpBefore = 65, hpAfter = 60)
            .record(ElementType.EARTH, hpBefore = 60, hpAfter = 35)
            .record(ElementType.NEUTRAL, hpBefore = 35, hpAfter = -465)

        assertEquals(50L, ledger.contributionOf(ElementType.NEUTRAL))
        assertEquals(25L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(25L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(0L, ledger.contributionOf(ElementType.WATER))
        assertEquals(0L, ledger.contributionOf(ElementType.AIR))
        assertEquals(100L, ledger.totalActualDamage)

        assertEquals(0.50, ledger.contributionFraction(ElementType.NEUTRAL), fractionTolerance)
        assertEquals(0.25, ledger.contributionFraction(ElementType.FIRE), fractionTolerance)
        assertEquals(0.25, ledger.contributionFraction(ElementType.EARTH), fractionTolerance)
        assertEquals(0.00, ledger.contributionFraction(ElementType.WATER), fractionTolerance)
        assertEquals(0.00, ledger.contributionFraction(ElementType.AIR), fractionTolerance)

        val fractionSum = ElementType.entries.sumOf { ledger.contributionFraction(it) }
        assertEquals(1.0, fractionSum, fractionTolerance)
    }

    @Test
    fun overkillHit_clampsRemainingHpToZero() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.EARTH, hpBefore = 10, hpAfter = -500)

        assertEquals(10L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(10L, ledger.totalActualDamage)
        assertEquals(1.0, ledger.contributionFraction(ElementType.EARTH), fractionTolerance)
    }

    @Test
    fun zeroDamage_contributesNothingAndReturnsSameInstance() {
        val base = EnemyDamageLedger.empty().record(ElementType.FIRE, hpBefore = 100, hpAfter = 80)
        val afterZero = base.record(ElementType.WATER, hpBefore = 80, hpAfter = 80)

        assertSame(base, afterZero)
        assertEquals(20L, afterZero.totalActualDamage)
        assertEquals(0L, afterZero.contributionOf(ElementType.WATER))
    }

    @Test
    fun healingOrIncreasingHp_contributesNothingAndReturnsSameInstance() {
        val base = EnemyDamageLedger.empty().record(ElementType.AIR, hpBefore = 100, hpAfter = 60)
        val afterHeal = base.record(ElementType.WATER, hpBefore = 60, hpAfter = 95)
        val afterOverheal = base.record(ElementType.NEUTRAL, hpBefore = 95, hpAfter = 150)

        assertSame(base, afterHeal)
        assertSame(base, afterOverheal)
        assertEquals(40L, afterOverheal.totalActualDamage)
        assertEquals(0L, afterOverheal.contributionOf(ElementType.WATER))
        assertEquals(0L, afterOverheal.contributionOf(ElementType.NEUTRAL))
    }

    @Test
    fun alreadyDeadEnemy_atZeroOrNegativeHp_contributesNothing() {
        val base = EnemyDamageLedger.empty().record(ElementType.FIRE, hpBefore = 40, hpAfter = 0)
        val hitAtZero = base.record(ElementType.AIR, hpBefore = 0, hpAfter = -25)
        val hitNegative = base.record(ElementType.EARTH, hpBefore = -10, hpAfter = -100)
        val healFromNegative = base.record(ElementType.WATER, hpBefore = -10, hpAfter = 0)

        assertSame(base, hitAtZero)
        assertSame(base, hitNegative)
        assertSame(base, healFromNegative)
        assertEquals(40L, base.totalActualDamage)
        assertEquals(0L, base.contributionOf(ElementType.AIR))
        assertEquals(0L, base.contributionOf(ElementType.EARTH))
        assertEquals(0L, base.contributionOf(ElementType.WATER))
    }

    @Test
    fun missingElement_returnsZeroContributionAndFraction() {
        val ledger = EnemyDamageLedger.empty().record(ElementType.NEUTRAL, hpBefore = 50, hpAfter = 25)

        assertEquals(0L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(0.0, ledger.contributionFraction(ElementType.FIRE), fractionTolerance)
    }

    @Test
    fun immutability_previousInstancesRemainUnchangedAfterNewRecords() {
        val empty = EnemyDamageLedger.empty()
        val afterNeutral = empty.record(ElementType.NEUTRAL, hpBefore = 100, hpAfter = 75)
        val afterFire = afterNeutral.record(ElementType.FIRE, hpBefore = 75, hpAfter = 25)
        val branchWater = afterNeutral.record(ElementType.WATER, hpBefore = 75, hpAfter = 0)

        assertNotSame(empty, afterNeutral)
        assertNotSame(afterNeutral, afterFire)
        assertNotSame(afterFire, branchWater)

        assertEquals(0L, empty.totalActualDamage)
        assertEquals(25L, afterNeutral.totalActualDamage)
        assertEquals(0L, afterNeutral.contributionOf(ElementType.FIRE))
        assertEquals(0L, afterNeutral.contributionOf(ElementType.WATER))

        assertEquals(75L, afterFire.totalActualDamage)
        assertEquals(50L, afterFire.contributionOf(ElementType.FIRE))
        assertEquals(0L, afterFire.contributionOf(ElementType.WATER))

        assertEquals(100L, branchWater.totalActualDamage)
        assertEquals(75L, branchWater.contributionOf(ElementType.WATER))
        assertEquals(0L, branchWater.contributionOf(ElementType.FIRE))
    }

    @Test
    fun independentEnemyLedgers_doNotShareState() {
        val enemyA = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = 100, hpAfter = 40)
        val enemyB = EnemyDamageLedger.empty()
            .record(ElementType.EARTH, hpBefore = 80, hpAfter = 20)

        assertEquals(60L, enemyA.contributionOf(ElementType.FIRE))
        assertEquals(0L, enemyA.contributionOf(ElementType.EARTH))
        assertEquals(60L, enemyB.contributionOf(ElementType.EARTH))
        assertEquals(0L, enemyB.contributionOf(ElementType.FIRE))
    }

    @Test
    fun largeHpInputs_accumulateSafelyWithoutIntOverflow() {
        val ledger = EnemyDamageLedger.empty()
            .record(ElementType.FIRE, hpBefore = Int.MAX_VALUE, hpAfter = 0)
            .record(ElementType.FIRE, hpBefore = Int.MAX_VALUE, hpAfter = 0)
            .record(ElementType.WATER, hpBefore = Int.MAX_VALUE, hpAfter = Int.MIN_VALUE)

        val maxInt = Int.MAX_VALUE.toLong()
        assertEquals(maxInt * 2L, ledger.contributionOf(ElementType.FIRE))
        assertEquals(maxInt, ledger.contributionOf(ElementType.WATER))
        assertEquals(maxInt * 3L, ledger.totalActualDamage)
        assertEquals(2.0 / 3.0, ledger.contributionFraction(ElementType.FIRE), fractionTolerance)
        assertEquals(1.0 / 3.0, ledger.contributionFraction(ElementType.WATER), fractionTolerance)
    }
}
