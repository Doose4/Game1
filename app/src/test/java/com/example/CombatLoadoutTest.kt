package com.example

import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatLoadoutTest {

    @Test
    fun initialLoadout_containsOnlyNeutralInCenterWithRemainingSlotsLocked() {
        val loadout = CombatLoadout.initial()

        assertEquals(
            listOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
            CombatSlot.UNLOCK_ORDER
        )
        assertEquals(setOf(ElementType.NEUTRAL), loadout.learnedElements)
        assertEquals(setOf(CombatSlot.CENTER), loadout.unlockedSlots)
        assertEquals(mapOf(CombatSlot.CENTER to ElementType.NEUTRAL), loadout.equippedBySlot)

        assertTrue(loadout.isLearned(ElementType.NEUTRAL))
        assertTrue(loadout.isSlotUnlocked(CombatSlot.CENTER))
        assertTrue(loadout.isSlotOccupied(CombatSlot.CENTER))
        assertEquals(ElementType.NEUTRAL, loadout.equippedIn(CombatSlot.CENTER))

        for (slot in listOf(CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP)) {
            assertFalse(loadout.isSlotUnlocked(slot))
            assertFalse(loadout.isSlotOccupied(slot))
            assertNull(loadout.equippedIn(slot))
        }
        assertTrue(loadout.unequippedLearnedElements().isEmpty())
    }

    @Test
    fun firstUnlock_fillsLeft() {
        val updated = CombatLoadout.initial().learn(ElementType.EARTH)

        assertEquals(setOf(ElementType.NEUTRAL, ElementType.EARTH), updated.learnedElements)
        assertEquals(setOf(CombatSlot.CENTER, CombatSlot.LEFT), updated.unlockedSlots)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.EARTH
            ),
            updated.equippedBySlot
        )
        assertFalse(updated.isSlotUnlocked(CombatSlot.RIGHT))
        assertFalse(updated.isSlotUnlocked(CombatSlot.TOP))
    }

    @Test
    fun secondUnlock_fillsRight() {
        val updated = CombatLoadout.initial()
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)

        assertEquals(
            setOf(ElementType.NEUTRAL, ElementType.WATER, ElementType.FIRE),
            updated.learnedElements
        )
        assertEquals(
            setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT),
            updated.unlockedSlots
        )
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.WATER,
                CombatSlot.RIGHT to ElementType.FIRE
            ),
            updated.equippedBySlot
        )
        assertFalse(updated.isSlotUnlocked(CombatSlot.TOP))
    }

    @Test
    fun thirdUnlock_fillsTop() {
        val updated = CombatLoadout.initial()
            .learn(ElementType.FIRE)
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)

        assertEquals(
            setOf(ElementType.NEUTRAL, ElementType.FIRE, ElementType.EARTH, ElementType.WATER),
            updated.learnedElements
        )
        assertEquals(
            setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
            updated.unlockedSlots
        )
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.FIRE,
                CombatSlot.RIGHT to ElementType.EARTH,
                CombatSlot.TOP to ElementType.WATER
            ),
            updated.equippedBySlot
        )
    }

    @Test
    fun allSixAcquisitionOrders_ofEarthWaterFire_assignSlotsByOrder() {
        val permutations = listOf(
            listOf(ElementType.EARTH, ElementType.WATER, ElementType.FIRE),
            listOf(ElementType.EARTH, ElementType.FIRE, ElementType.WATER),
            listOf(ElementType.WATER, ElementType.EARTH, ElementType.FIRE),
            listOf(ElementType.WATER, ElementType.FIRE, ElementType.EARTH),
            listOf(ElementType.FIRE, ElementType.EARTH, ElementType.WATER),
            listOf(ElementType.FIRE, ElementType.WATER, ElementType.EARTH)
        )

        for (order in permutations) {
            val loadout = order.fold(CombatLoadout.initial()) { acc, element -> acc.learn(element) }

            assertEquals(
                mapOf(
                    CombatSlot.CENTER to ElementType.NEUTRAL,
                    CombatSlot.LEFT to order[0],
                    CombatSlot.RIGHT to order[1],
                    CombatSlot.TOP to order[2]
                ),
                loadout.equippedBySlot
            )
            assertEquals(
                setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
                loadout.unlockedSlots
            )
        }
    }

    @Test
    fun learningSameElementTwice_isIdempotentAndDoesNotUnlockOrDuplicate() {
        val afterFirst = CombatLoadout.initial().learn(ElementType.WATER)
        val afterDuplicate = afterFirst.learn(ElementType.WATER)

        assertSame(afterFirst, afterDuplicate)
        assertEquals(setOf(CombatSlot.CENTER, CombatSlot.LEFT), afterDuplicate.unlockedSlots)
        assertEquals(setOf(ElementType.NEUTRAL, ElementType.WATER), afterDuplicate.learnedElements)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.WATER
            ),
            afterDuplicate.equippedBySlot
        )
    }

    @Test
    fun learningNeutralAgain_hasNoEffect() {
        val initial = CombatLoadout.initial()
        val afterNeutral = initial.learn(ElementType.NEUTRAL)

        assertSame(initial, afterNeutral)

        val partial = initial.learn(ElementType.EARTH)
        val partialAfterNeutral = partial.learn(ElementType.NEUTRAL)

        assertSame(partial, partialAfterNeutral)
    }

    @Test
    fun learningFourthNonNeutralElement_keepsExistingEquippedAndStoresAirAsLearned() {
        val full = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
        val withAir = full.learn(ElementType.AIR)

        assertEquals(
            setOf(
                ElementType.NEUTRAL,
                ElementType.EARTH,
                ElementType.WATER,
                ElementType.FIRE,
                ElementType.AIR
            ),
            withAir.learnedElements
        )
        assertEquals(full.unlockedSlots, withAir.unlockedSlots)
        assertEquals(full.equippedBySlot, withAir.equippedBySlot)
        assertTrue(withAir.isLearned(ElementType.AIR))
        assertFalse(withAir.isEquipped(ElementType.AIR))
        assertEquals(setOf(ElementType.AIR), withAir.unequippedLearnedElements())
    }

    @Test
    fun replacingEquippedElement_equipsLearnedUnequippedAndKeepsReplacedLearned() {
        val withAir = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
            .learn(ElementType.AIR)

        val replaced = withAir.equipInSlot(CombatSlot.RIGHT, ElementType.AIR)

        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.EARTH,
                CombatSlot.RIGHT to ElementType.AIR,
                CombatSlot.TOP to ElementType.FIRE
            ),
            replaced.equippedBySlot
        )
        assertTrue(replaced.isLearned(ElementType.WATER))
        assertFalse(replaced.isEquipped(ElementType.WATER))
        assertEquals(setOf(ElementType.WATER), replaced.unequippedLearnedElements())
        assertEquals(withAir.unlockedSlots, replaced.unlockedSlots)
    }

    @Test
    fun invalidReplacementAttempts_preserveState() {
        val partial = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)

        // Locked slot
        assertSame(partial, partial.equipInSlot(CombatSlot.TOP, ElementType.EARTH))
        assertSame(partial, partial.equipInSlot(CombatSlot.RIGHT, ElementType.FIRE))

        val fullWithAir = partial
            .learn(ElementType.FIRE)
            .learn(ElementType.AIR)

        // Duplicate element already equipped in another slot
        assertSame(fullWithAir, fullWithAir.equipInSlot(CombatSlot.RIGHT, ElementType.EARTH))

        // Same element already in the same slot (no-op)
        assertSame(fullWithAir, fullWithAir.equipInSlot(CombatSlot.LEFT, ElementType.EARTH))

        // Unlearned element
        val oneUnlearned = CombatLoadout.initial().learn(ElementType.EARTH)
        assertSame(oneUnlearned, oneUnlearned.equipInSlot(CombatSlot.LEFT, ElementType.AIR))

        // Duplicate Neutral while Neutral is already equipped in CENTER
        assertSame(fullWithAir, fullWithAir.equipInSlot(CombatSlot.LEFT, ElementType.NEUTRAL))
        assertSame(fullWithAir, fullWithAir.equipInSlot(CombatSlot.RIGHT, ElementType.NEUTRAL))
        assertSame(fullWithAir, fullWithAir.equipInSlot(CombatSlot.TOP, ElementType.NEUTRAL))
    }

    @Test
    fun neutralCanSwapFromCenterToAnyOccupiedSlot() {
        val full = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)

        val swappedLeft = full.swapSlots(CombatSlot.CENTER, CombatSlot.LEFT)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.EARTH,
                CombatSlot.LEFT to ElementType.NEUTRAL,
                CombatSlot.RIGHT to ElementType.WATER,
                CombatSlot.TOP to ElementType.FIRE
            ),
            swappedLeft.equippedBySlot
        )
        assertEquals(full.learnedElements, swappedLeft.learnedElements)
        assertEquals(full.unlockedSlots, swappedLeft.unlockedSlots)

        val swappedRight = full.swapSlots(CombatSlot.CENTER, CombatSlot.RIGHT)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.WATER,
                CombatSlot.LEFT to ElementType.EARTH,
                CombatSlot.RIGHT to ElementType.NEUTRAL,
                CombatSlot.TOP to ElementType.FIRE
            ),
            swappedRight.equippedBySlot
        )

        val swappedTop = full.swapSlots(CombatSlot.CENTER, CombatSlot.TOP)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.FIRE,
                CombatSlot.LEFT to ElementType.EARTH,
                CombatSlot.RIGHT to ElementType.WATER,
                CombatSlot.TOP to ElementType.NEUTRAL
            ),
            swappedTop.equippedBySlot
        )
    }

    @Test
    fun swapSlots_exchangesAnyTwoOccupiedUnlockedPositions() {
        val full = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)

        val leftRight = full.swapSlots(CombatSlot.LEFT, CombatSlot.RIGHT)
        assertEquals(ElementType.WATER, leftRight.equippedIn(CombatSlot.LEFT))
        assertEquals(ElementType.EARTH, leftRight.equippedIn(CombatSlot.RIGHT))
        assertEquals(ElementType.NEUTRAL, leftRight.equippedIn(CombatSlot.CENTER))
        assertEquals(ElementType.FIRE, leftRight.equippedIn(CombatSlot.TOP))
        assertEquals(full.learnedElements, leftRight.learnedElements)
        assertEquals(full.unlockedSlots, leftRight.unlockedSlots)

        val leftTop = leftRight.swapSlots(CombatSlot.LEFT, CombatSlot.TOP)
        assertEquals(ElementType.FIRE, leftTop.equippedIn(CombatSlot.LEFT))
        assertEquals(ElementType.WATER, leftTop.equippedIn(CombatSlot.TOP))

        val rightTop = leftTop.swapSlots(CombatSlot.RIGHT, CombatSlot.TOP)
        assertEquals(ElementType.WATER, rightTop.equippedIn(CombatSlot.RIGHT))
        assertEquals(ElementType.EARTH, rightTop.equippedIn(CombatSlot.TOP))
        assertEquals(full.learnedElements, rightTop.learnedElements)
        assertEquals(full.unlockedSlots, rightTop.unlockedSlots)
    }

    @Test
    fun centerAcceptsLearnedNonNeutral_andNeutralCanBeReequippedElsewhere() {
        val withAir = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
            .learn(ElementType.FIRE)
            .learn(ElementType.AIR)

        val replacedCenter = withAir.equipInSlot(CombatSlot.CENTER, ElementType.AIR)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.AIR,
                CombatSlot.LEFT to ElementType.EARTH,
                CombatSlot.RIGHT to ElementType.WATER,
                CombatSlot.TOP to ElementType.FIRE
            ),
            replacedCenter.equippedBySlot
        )
        assertTrue(replacedCenter.isLearned(ElementType.NEUTRAL))
        assertFalse(replacedCenter.isEquipped(ElementType.NEUTRAL))
        assertEquals(setOf(ElementType.NEUTRAL), replacedCenter.unequippedLearnedElements())
        assertEquals(withAir.learnedElements, replacedCenter.learnedElements)
        assertEquals(withAir.unlockedSlots, replacedCenter.unlockedSlots)

        val neutralInRight = replacedCenter.equipInSlot(CombatSlot.RIGHT, ElementType.NEUTRAL)
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.AIR,
                CombatSlot.LEFT to ElementType.EARTH,
                CombatSlot.RIGHT to ElementType.NEUTRAL,
                CombatSlot.TOP to ElementType.FIRE
            ),
            neutralInRight.equippedBySlot
        )
        assertEquals(setOf(ElementType.WATER), neutralInRight.unequippedLearnedElements())
        assertTrue(neutralInRight.isEquipped(ElementType.NEUTRAL))
        assertEquals(withAir.learnedElements, neutralInRight.learnedElements)
        assertEquals(withAir.unlockedSlots, neutralInRight.unlockedSlots)

        // Prior snapshot remains unchanged
        assertEquals(ElementType.NEUTRAL, withAir.equippedIn(CombatSlot.CENTER))
        assertEquals(ElementType.AIR, replacedCenter.equippedIn(CombatSlot.CENTER))
        assertEquals(ElementType.WATER, replacedCenter.equippedIn(CombatSlot.RIGHT))
    }

    @Test
    fun fullLoadoutOfFourNonNeutralElements_isValid() {
        val allFourNonNeutral = CombatLoadout.create(
            learnedElements = setOf(
                ElementType.NEUTRAL,
                ElementType.AIR,
                ElementType.WATER,
                ElementType.FIRE,
                ElementType.EARTH
            ),
            unlockedSlots = setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
            equippedBySlot = mapOf(
                CombatSlot.CENTER to ElementType.AIR,
                CombatSlot.LEFT to ElementType.WATER,
                CombatSlot.RIGHT to ElementType.FIRE,
                CombatSlot.TOP to ElementType.EARTH
            )
        )

        assertFalse(allFourNonNeutral.isEquipped(ElementType.NEUTRAL))
        assertTrue(allFourNonNeutral.isLearned(ElementType.NEUTRAL))
        assertEquals(setOf(ElementType.NEUTRAL), allFourNonNeutral.unequippedLearnedElements())
        assertEquals(4, allFourNonNeutral.equippedBySlot.size)
    }

    @Test
    fun invalidSwapRequests_preserveOriginalState() {
        val partial = CombatLoadout.initial().learn(ElementType.EARTH)

        // Identical slot
        assertSame(partial, partial.swapSlots(CombatSlot.CENTER, CombatSlot.CENTER))
        assertSame(partial, partial.swapSlots(CombatSlot.LEFT, CombatSlot.LEFT))

        // Locked slot(s)
        assertSame(partial, partial.swapSlots(CombatSlot.LEFT, CombatSlot.RIGHT))
        assertSame(partial, partial.swapSlots(CombatSlot.TOP, CombatSlot.CENTER))
        assertSame(partial, partial.swapSlots(CombatSlot.RIGHT, CombatSlot.TOP))

        // Unlocked but unoccupied slot
        val emptyTop = CombatLoadout.create(
            learnedElements = setOf(ElementType.NEUTRAL, ElementType.EARTH, ElementType.WATER),
            unlockedSlots = setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
            equippedBySlot = mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.EARTH
            )
        )
        assertSame(emptyTop, emptyTop.swapSlots(CombatSlot.LEFT, CombatSlot.TOP))
        assertSame(emptyTop, emptyTop.swapSlots(CombatSlot.TOP, CombatSlot.LEFT))
        assertSame(emptyTop, emptyTop.swapSlots(CombatSlot.RIGHT, CombatSlot.TOP))
    }

    @Test
    fun reassigningBeforeAllSlotsUnlocked_preservesSubsequentUnlockOrder() {
        val step1 = CombatLoadout.initial().learn(ElementType.EARTH)
        val swapped = step1.swapSlots(CombatSlot.CENTER, CombatSlot.LEFT)
        val step2 = swapped.learn(ElementType.WATER)
        val step3 = step2.learn(ElementType.FIRE)

        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.EARTH,
                CombatSlot.LEFT to ElementType.NEUTRAL
            ),
            swapped.equippedBySlot
        )
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.EARTH,
                CombatSlot.LEFT to ElementType.NEUTRAL,
                CombatSlot.RIGHT to ElementType.WATER
            ),
            step2.equippedBySlot
        )
        assertEquals(
            mapOf(
                CombatSlot.CENTER to ElementType.EARTH,
                CombatSlot.LEFT to ElementType.NEUTRAL,
                CombatSlot.RIGHT to ElementType.WATER,
                CombatSlot.TOP to ElementType.FIRE
            ),
            step3.equippedBySlot
        )

        // Prior snapshots remain immutable
        assertEquals(ElementType.NEUTRAL, step1.equippedIn(CombatSlot.CENTER))
        assertEquals(ElementType.EARTH, step1.equippedIn(CombatSlot.LEFT))
        assertFalse(swapped.isSlotUnlocked(CombatSlot.RIGHT))
        assertFalse(step2.isSlotUnlocked(CombatSlot.TOP))
    }

    @Test(expected = UnsupportedOperationException::class)
    fun unlockOrder_isProtectedAgainstExternalMutation() {
        @Suppress("UNCHECKED_CAST")
        val mutable = CombatSlot.UNLOCK_ORDER as MutableList<CombatSlot>
        mutable.clear()
    }

    @Test
    fun unlockedSlotCanBeDistinguishedFromOccupiedSlot() {
        val unlockedEmptyTop = CombatLoadout.create(
            learnedElements = setOf(ElementType.NEUTRAL, ElementType.EARTH, ElementType.WATER),
            unlockedSlots = setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT, CombatSlot.TOP),
            equippedBySlot = mapOf(
                CombatSlot.CENTER to ElementType.NEUTRAL,
                CombatSlot.LEFT to ElementType.EARTH
            )
        )

        assertTrue(unlockedEmptyTop.isSlotUnlocked(CombatSlot.TOP))
        assertFalse(unlockedEmptyTop.isSlotOccupied(CombatSlot.TOP))
        assertNull(unlockedEmptyTop.equippedIn(CombatSlot.TOP))
        assertEquals(setOf(ElementType.WATER), unlockedEmptyTop.unequippedLearnedElements())

        val filledRight = unlockedEmptyTop.equipInSlot(CombatSlot.RIGHT, ElementType.WATER)
        assertTrue(filledRight.isSlotOccupied(CombatSlot.RIGHT))
        assertEquals(ElementType.WATER, filledRight.equippedIn(CombatSlot.RIGHT))
    }

    @Test
    fun previousLoadoutSnapshots_remainImmutableAfterSubsequentOperations() {
        val step0 = CombatLoadout.initial()
        val step1 = step0.learn(ElementType.EARTH)
        val step2 = step1.learn(ElementType.WATER)
        val step3 = step2.learn(ElementType.FIRE)
        val step4 = step3.learn(ElementType.AIR)
        val step5 = step4.equipInSlot(CombatSlot.LEFT, ElementType.AIR)

        assertEquals(setOf(ElementType.NEUTRAL), step0.learnedElements)
        assertEquals(setOf(CombatSlot.CENTER), step0.unlockedSlots)
        assertEquals(mapOf(CombatSlot.CENTER to ElementType.NEUTRAL), step0.equippedBySlot)

        assertEquals(setOf(ElementType.NEUTRAL, ElementType.EARTH), step1.learnedElements)
        assertEquals(setOf(CombatSlot.CENTER, CombatSlot.LEFT), step1.unlockedSlots)
        assertEquals(
            mapOf(CombatSlot.CENTER to ElementType.NEUTRAL, CombatSlot.LEFT to ElementType.EARTH),
            step1.equippedBySlot
        )

        assertEquals(ElementType.EARTH, step4.equippedIn(CombatSlot.LEFT))
        assertEquals(ElementType.AIR, step5.equippedIn(CombatSlot.LEFT))
        assertEquals(setOf(ElementType.AIR), step4.unequippedLearnedElements())
        assertEquals(setOf(ElementType.EARTH), step5.unequippedLearnedElements())

        // Verify defensive copying protects against mutating caller collections
        val mutableLearned = mutableSetOf(ElementType.NEUTRAL, ElementType.EARTH)
        val mutableUnlocked = mutableSetOf(CombatSlot.CENTER, CombatSlot.LEFT)
        val mutableEquipped = mutableMapOf(
            CombatSlot.CENTER to ElementType.NEUTRAL,
            CombatSlot.LEFT to ElementType.EARTH
        )
        val snapshot = CombatLoadout.create(mutableLearned, mutableUnlocked, mutableEquipped)
        mutableLearned.add(ElementType.AIR)
        mutableUnlocked.add(CombatSlot.RIGHT)
        mutableEquipped[CombatSlot.RIGHT] = ElementType.AIR

        assertEquals(setOf(ElementType.NEUTRAL, ElementType.EARTH), snapshot.learnedElements)
        assertEquals(setOf(CombatSlot.CENTER, CombatSlot.LEFT), snapshot.unlockedSlots)
        assertEquals(
            mapOf(CombatSlot.CENTER to ElementType.NEUTRAL, CombatSlot.LEFT to ElementType.EARTH),
            snapshot.equippedBySlot
        )
    }
}
