package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.combat.CombatKeyGesture
import com.example.ui.CombatPadPreset
import com.example.ui.GameHud
import com.example.ui.resolveSelectedElementForLoadout
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h1600dp")
class PyramidCombatHudTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun baseFrame(
        selectedElement: ElementType = ElementType.NEUTRAL,
        cooldowns: Map<ElementType, Float> = emptyMap(),
        cooldownMax: Map<ElementType, Float> = emptyMap(),
        liveElements: Set<ElementType> = ElementType.entries.toSet(),
        liveActive: Boolean = true
    ): GameWorldFrame {
        val engine = GameEngine()
        engine.selectElement(selectedElement)
        return engine.snapshot().copy(
            selectedElement = selectedElement,
            elementCooldowns = cooldowns,
            elementCooldownMax = cooldownMax,
            isLiveNeutralCombatActive = liveActive,
            effectiveLiveElements = liveElements
        )
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun openingFirstSecondThirdUnlocks_renderExpectedSlotsAndKeepPositionsFixed() {
        var preset by mutableStateOf(CombatPadPreset.OPENING)
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout!!,
                    onLiveAbilityActivate = { _, _ -> true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pyramid_spell_pad").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_LEFT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_RIGHT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()
        for (absent in listOf(ElementType.EARTH, ElementType.WATER, ElementType.FIRE, ElementType.AIR)) {
            composeRule.onNodeWithTag("element_flick_${absent.name}").assertDoesNotExist()
        }
        val centerOpeningBounds = boundsOf("combat_slot_CENTER")

        preset = CombatPadPreset.FIRST_UNLOCK
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("combat_slot_LEFT").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_EARTH").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_RIGHT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()
        val leftFirstBounds = boundsOf("combat_slot_LEFT")
        assertEquals(centerOpeningBounds, boundsOf("combat_slot_CENTER"))
        assertEquals(centerOpeningBounds.bottom, leftFirstBounds.bottom, 1f)

        preset = CombatPadPreset.SECOND_UNLOCK
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("combat_slot_LEFT").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_RIGHT").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_WATER").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()
        val rightSecondBounds = boundsOf("combat_slot_RIGHT")
        assertEquals(centerOpeningBounds, boundsOf("combat_slot_CENTER"))
        assertEquals(leftFirstBounds, boundsOf("combat_slot_LEFT"))
        assertEquals(centerOpeningBounds.bottom, rightSecondBounds.bottom, 1f)

        preset = CombatPadPreset.THIRD_UNLOCK
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("combat_slot_TOP").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_FIRE").assertIsDisplayed()
        assertEquals(centerOpeningBounds, boundsOf("combat_slot_CENTER"))
        assertEquals(leftFirstBounds, boundsOf("combat_slot_LEFT"))
        assertEquals(rightSecondBounds, boundsOf("combat_slot_RIGHT"))
        val topBounds = boundsOf("combat_slot_TOP")
        assertTrue(topBounds.bottom < centerOpeningBounds.top)
        assertEquals(centerOpeningBounds.left, topBounds.left, 1f)
    }

    @Test
    fun emptySlots_neverDispatchSelectionOrLiveCallbacks() {
        val selected = mutableListOf<ElementType>()
        val activations = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.OPENING.loadout!!,
                    onLiveAbilityActivate = { elem, gesture -> activations += elem to gesture; true }
                )
            }
        }
        composeRule.waitForIdle()

        for (emptyTag in listOf("combat_slot_LEFT_empty", "combat_slot_RIGHT_empty", "combat_slot_TOP_empty")) {
            composeRule.onNodeWithTag(emptyTag).performTouchInput {
                click()
                down(center)
                moveBy(Offset(0f, -120f))
                up()
                down(center)
                moveBy(Offset(0f, 120f))
                up()
            }
        }
        composeRule.waitForIdle()

        assertTrue(selected.isEmpty())
        assertTrue(activations.isEmpty())
    }

    @Test
    fun reassignedPreset_placesNeutralOutsideCenterAndMatchesExpectedSlots() {
        val activations = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.REASSIGNED.loadout!!,
                    onLiveAbilityActivate = { elem, gesture -> activations += elem to gesture; true }
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(boundsOf("combat_slot_TOP"), boundsOf("element_flick_NEUTRAL"))
        assertEquals(boundsOf("combat_slot_LEFT"), boundsOf("element_flick_WATER"))
        assertEquals(boundsOf("combat_slot_CENTER"), boundsOf("element_flick_FIRE"))
        assertEquals(boundsOf("combat_slot_RIGHT"), boundsOf("element_flick_EARTH"))
        composeRule.onNodeWithTag("element_flick_AIR").assertDoesNotExist()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.NEUTRAL to CombatKeyGesture.TAP), activations)
    }

    @Test
    fun neutralReplacedPreset_operatesWithoutNeutralAndDispatchesGestures() {
        val activations = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(selectedElement = ElementType.FIRE),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_REPLACED.loadout!!,
                    onLiveAbilityActivate = { elem, gesture -> activations += elem to gesture; true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertDoesNotExist()
        assertEquals(boundsOf("combat_slot_TOP"), boundsOf("element_flick_AIR"))
        assertEquals(boundsOf("combat_slot_LEFT"), boundsOf("element_flick_EARTH"))
        assertEquals(boundsOf("combat_slot_CENTER"), boundsOf("element_flick_FIRE"))
        assertEquals(boundsOf("combat_slot_RIGHT"), boundsOf("element_flick_WATER"))

        composeRule.onNodeWithTag("element_flick_FIRE").performTouchInput { click() }
        composeRule.onNodeWithTag("element_flick_AIR").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        composeRule.onNodeWithTag("element_flick_WATER").performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f))
            up()
        }
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                ElementType.FIRE to CombatKeyGesture.TAP,
                ElementType.AIR to CombatKeyGesture.FLICK_UP,
                ElementType.WATER to CombatKeyGesture.FLICK_DOWN
            ),
            activations
        )
    }

    @Test
    fun configurationChange_preservesCooldownsCancelsActiveGestureAndSelectsFallback() {
        val engine = GameEngine()
        var activations = mutableListOf<Pair<ElementType, CombatKeyGesture>>()
        var preset by mutableStateOf(CombatPadPreset.FIRST_UNLOCK)
        var frame by mutableStateOf(
            baseFrame(
                cooldowns = mapOf(ElementType.EARTH to 1.8f),
                cooldownMax = mapOf(ElementType.EARTH to 2.4f)
            )
        )
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = { engine.selectElement(it); frame = frame.copy(selectedElement = it) },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout!!,
                    onLiveAbilityActivate = { elem, gesture -> activations += elem to gesture; true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { down(center) }
        composeRule.waitForIdle()
        preset = CombatPadPreset.NEUTRAL_REPLACED
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pyramid_spell_pad").performTouchInput { up() }
        composeRule.waitForIdle()

        assertTrue(activations.isEmpty())
        composeRule.onNodeWithText("1.8").assertIsDisplayed()

        assertEquals(
            ElementType.FIRE,
            resolveSelectedElementForLoadout(ElementType.NEUTRAL, CombatPadPreset.NEUTRAL_REPLACED.loadout)
        )
        assertNull(
            resolveSelectedElementForLoadout(ElementType.WATER, CombatPadPreset.NEUTRAL_REPLACED.loadout)
        )
        assertNull(
            resolveSelectedElementForLoadout(ElementType.AIR, CombatPadPreset.LEGACY_CAMPAIGN.loadout)
        )
        val centerEmpty = CombatLoadout.create(
            learnedElements = setOf(ElementType.EARTH, ElementType.WATER),
            unlockedSlots = setOf(CombatSlot.CENTER, CombatSlot.LEFT, CombatSlot.RIGHT),
            equippedBySlot = mapOf(CombatSlot.RIGHT to ElementType.WATER)
        )
        assertEquals(ElementType.WATER, resolveSelectedElementForLoadout(ElementType.AIR, centerEmpty))
    }
}
