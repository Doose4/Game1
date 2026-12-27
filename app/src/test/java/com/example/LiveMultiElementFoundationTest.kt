package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.data.CampaignSave
import com.example.game.CombatLoadout
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.LiveAbilityCooldownCalculator
import com.example.game.combat.NeutralAbility
import com.example.ui.GameHud
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class LiveMultiElementFoundationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun enterTrainingEngine(): GameEngine {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(120) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return engine
            }
        }
        error("Failed to enter DEBUG_TRAINING")
    }

    @Test
    fun liveCooldownCalculator_appliesFullSelfHalfOtherEquippedNeverShortensAndSkipsUnequipped() {
        val twoElements = CombatLoadout.initial().learn(ElementType.EARTH)
        val first = LiveAbilityCooldownCalculator.computeUpdatedCooldowns(
            currentCooldowns = emptyMap(),
            activatedElement = ElementType.NEUTRAL,
            abilityCooldownSec = 1.50f,
            equippedElements = twoElements.equippedBySlot.values
        )
        assertEquals(1.50f, first[ElementType.NEUTRAL] ?: 0f, 0.0001f)
        assertEquals(0.75f, first[ElementType.EARTH] ?: 0f, 0.0001f)
        assertNull(first[ElementType.FIRE])
        assertNull(first[ElementType.WATER])
        assertNull(first[ElementType.AIR])

        // Existing longer cooldown on Earth (1.10s) must NOT be shortened by Neutral's 0.75s shared half.
        val existingLonger = mapOf(ElementType.EARTH to 1.10f)
        val second = LiveAbilityCooldownCalculator.computeUpdatedCooldowns(
            currentCooldowns = existingLonger,
            activatedElement = ElementType.NEUTRAL,
            abilityCooldownSec = 1.50f,
            equippedElements = twoElements.equippedBySlot.values
        )
        assertEquals(1.50f, second[ElementType.NEUTRAL] ?: 0f, 0.0001f)
        assertNull(second[ElementType.EARTH])

        // Unequipped activator returns no updates.
        val ignored = LiveAbilityCooldownCalculator.computeUpdatedCooldowns(
            currentCooldowns = emptyMap(),
            activatedElement = ElementType.FIRE,
            abilityCooldownSec = 1.50f,
            equippedElements = twoElements.equippedBySlot.values
        )
        assertTrue(ignored.isEmpty())

        // Three equipped elements: activating Earth gives Earth full CD, Neutral & Water half CD, Fire/Air none.
        val threeElements = twoElements.learn(ElementType.WATER)
        val third = LiveAbilityCooldownCalculator.computeUpdatedCooldowns(
            currentCooldowns = mapOf(ElementType.WATER to 0.20f),
            activatedElement = ElementType.EARTH,
            abilityCooldownSec = 2.00f,
            equippedElements = threeElements.equippedBySlot.values
        )
        assertEquals(2.00f, third[ElementType.EARTH] ?: 0f, 0.0001f)
        assertEquals(1.00f, third[ElementType.NEUTRAL] ?: 0f, 0.0001f)
        assertEquals(1.00f, third[ElementType.WATER] ?: 0f, 0.0001f)
        assertNull(third[ElementType.FIRE])
        assertNull(third[ElementType.AIR])
    }

    @Test
    fun engine_castLiveAbility_dispatchesNeutralAppliesMultiElementSharedCooldownAndBlocksUnimplemented() {
        val engine = enterTrainingEngine()
        val syntheticLoadout = CombatLoadout.initial()
            .learn(ElementType.EARTH)
            .learn(ElementType.WATER)
        engine.setLiveCombatLoadout(syntheticLoadout)

        // Unimplemented equipped element returns false without creating cooldowns or effects.
        assertFalse(engine.castLiveAbility(ElementType.EARTH, CombatKeyGesture.TAP))
        assertTrue(engine.snapshot().elementCooldowns.isEmpty())
        assertTrue(engine.snapshot().groundEffects.isEmpty())

        // Unequipped element returns false.
        assertFalse(engine.castLiveAbility(ElementType.FIRE, CombatKeyGesture.TAP))

        // Neutral Strike sets 1.20s on NEUTRAL, 0.60s on equipped EARTH & WATER, none on FIRE/AIR.
        assertTrue(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.TAP))
        val frame = engine.snapshot()
        assertEquals(1.20f, frame.elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.001f)
        assertEquals(0.60f, frame.elementCooldowns[ElementType.EARTH] ?: 0f, 0.001f)
        assertEquals(0.60f, frame.elementCooldowns[ElementType.WATER] ?: 0f, 0.001f)
        assertNull(frame.elementCooldowns[ElementType.FIRE])
        assertNull(frame.elementCooldowns[ElementType.AIR])
        assertEquals(0.12f, frame.neutralCastLockSec, 0.001f)

        // All gestures on Neutral share its cooldown.
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_UP))
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN))
    }

    @Test
    fun engine_sharedCastLock_blocksActivationIndependentlyOfCooldownAndKeepsFullMoveSpeed() {
        val engine = enterTrainingEngine()

        // Strike -> 0.12s cast lock.
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        assertEquals(0.12f, engine.snapshot().neutralCastLockSec, 0.001f)

        // Simulate element cooldown cleared externally -> cast lock ALONE must reject casts!
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        val effectsBefore = engine.snapshot().groundEffects.size
        val projectilesBefore = engine.snapshot().projectiles.size
        assertFalse(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertFalse(engine.castLiveAbility(ElementType.NEUTRAL, CombatKeyGesture.FLICK_DOWN))
        assertNull(engine.snapshot().elementCooldowns[ElementType.NEUTRAL])
        assertEquals(effectsBefore, engine.snapshot().groundEffects.size)
        assertEquals(projectilesBefore, engine.snapshot().projectiles.size)

        // Movement stays 100% during active cast lock.
        val posBefore = engine.snapshot().playerPos
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(2) { engine.tick(0.05f) } // 0.10s inside 0.12s lock
        assertEquals(27.2f, engine.snapshot().playerPos.x - posBefore.x, 0.2f)
        assertFalse(engine.castNeutralAbility(NeutralAbility.STRIKE))

        // Advance past 0.12s -> unlocked.
        engine.tick(0.05f) // 0.15s total
        assertEquals(0f, engine.snapshot().neutralCastLockSec, 0.001f)
        assertTrue(engine.castNeutralAbility(NeutralAbility.SLINGSHOT))
        assertEquals(0.18f, engine.snapshot().neutralCastLockSec, 0.001f)

        // Composure has 0.00s cast lock.
        engine.clearElementCooldownForTest(ElementType.NEUTRAL)
        repeat(4) { engine.tick(0.05f) } // 0.20s -> lock expired
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        assertEquals(0.00f, engine.snapshot().neutralCastLockSec, 0.001f)
    }

    @Test
    fun hud_dispatchesElementAndGestureForMultipleLiveElements_withoutPlaceholderActivation() {
        val received = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        val loadout = CombatLoadout.initial().learn(ElementType.EARTH)
        val frame = enterTrainingEngine().snapshot()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = loadout,
                    neutralGesturePreviewEnabled = true,
                    liveElements = setOf(ElementType.NEUTRAL, ElementType.EARTH),
                    onLiveAbilityActivate = { element, gesture ->
                        received += element to gesture
                        element == ElementType.NEUTRAL
                    }
                )
            }
        }

        // Neutral TAP and FLICK_UP.
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center); up()
        }
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center); moveBy(Offset(0f, -80f)); up()
        }
        // Earth FLICK_DOWN routes cleanly with ElementType.EARTH.
        composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput {
            down(center); moveBy(Offset(0f, 80f)); up()
        }
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                ElementType.NEUTRAL to CombatKeyGesture.TAP,
                ElementType.NEUTRAL to CombatKeyGesture.FLICK_UP,
                ElementType.EARTH to CombatKeyGesture.FLICK_DOWN
            ),
            received
        )
    }

    @Test
    fun hud_rapidAttackGesturesAndCancelRecovery_workWhileJoystickRemainsActive() {
        val moveEvents = mutableListOf<Vec2>()
        val casts = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        val frame = enterTrainingEngine().snapshot()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { moveEvents += it },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    liveElements = setOf(ElementType.NEUTRAL),
                    onLiveAbilityActivate = { element, gesture ->
                        casts += element to gesture
                        true
                    }
                )
            }
        }

        val density = composeRule.density
        val joyBounds = composeRule.onNodeWithTag("virtual_joystick").getUnclippedBoundsInRoot()
        val keyBounds = composeRule.onNodeWithTag("element_flick_NEUTRAL").getUnclippedBoundsInRoot()
        val joyRightLocal = with(density) {
            Offset(
                ((joyBounds.right - joyBounds.left) / 2f + 42.dp).toPx(),
                ((joyBounds.bottom - joyBounds.top) / 2f).toPx()
            )
        }
        val keyInJoyCoords = with(density) {
            Offset(
                (((keyBounds.left + keyBounds.right) / 2f) - joyBounds.left).toPx(),
                (((keyBounds.top + keyBounds.bottom) / 2f) - joyBounds.top).toPx()
            )
        }

        val joyNode = composeRule.onNodeWithTag("virtual_joystick")
        joyNode.performTouchInput {
            // Keep joystick held down on pointer 0 throughout rapid attacks.
            down(pointerId = 0, position = joyRightLocal)
            advanceEventTime(16L)
            // Rapid TAP 1
            down(pointerId = 1, position = keyInJoyCoords)
            up(pointerId = 1)
            advanceEventTime(16L)
            // Rapid FLICK_UP 2
            down(pointerId = 2, position = keyInJoyCoords)
            moveBy(pointerId = 2, delta = Offset(0f, -80f))
            up(pointerId = 2)
            advanceEventTime(16L)
            // Rapid FLICK_DOWN 3
            down(pointerId = 3, position = keyInJoyCoords)
            moveBy(pointerId = 3, delta = Offset(0f, 80f))
            up(pointerId = 3)
            advanceEventTime(16L)
            // Attack gesture cancellation does NOT interrupt joystick or block immediate next TAP.
            down(pointerId = 4, position = keyInJoyCoords)
            advanceEventTime(16L)
            cancel()
        }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, moveEvents.last())

        // Immediately reacquire BOTH joystick and attack key cleanly after cancel.
        joyNode.performTouchInput {
            down(pointerId = 5, position = joyRightLocal)
            advanceEventTime(16L)
            down(pointerId = 6, position = keyInJoyCoords)
            up(pointerId = 6)
        }
        composeRule.waitForIdle()
        assertTrue("Expected joystick active after cancel recovery, got ${moveEvents.last()}", moveEvents.last().x > 0.5f)
        assertEquals(
            listOf(
                ElementType.NEUTRAL to CombatKeyGesture.TAP,
                ElementType.NEUTRAL to CombatKeyGesture.FLICK_UP,
                ElementType.NEUTRAL to CombatKeyGesture.FLICK_DOWN,
                ElementType.NEUTRAL to CombatKeyGesture.TAP
            ),
            casts
        )

        joyNode.performTouchInput { up(pointerId = 5) }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, moveEvents.last())
    }
}
