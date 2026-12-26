package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.example.data.CampaignSave
import com.example.data.UserSettings
import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.SpellTier
import com.example.ui.CombatPadPreset
import com.example.ui.GameHud
import com.example.ui.GameModal
import com.example.ui.GameModalOverlay
import com.example.ui.MenuTab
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
        unlockedStrong: Set<ElementType> = ElementType.entries.toSet(),
        cooldowns: Map<ElementType, Float> = emptyMap(),
        cooldownMax: Map<ElementType, Float> = emptyMap()
    ): GameWorldFrame {
        val engine = GameEngine(CampaignSave())
        engine.selectElement(selectedElement)
        return engine.snapshot().copy(
            selectedElement = selectedElement,
            unlockedStrongElements = unlockedStrong,
            elementCooldowns = cooldowns,
            elementCooldownMax = cooldownMax
        )
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun legacyLayout_retainsAllFiveKeys() {
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.LEGACY_CAMPAIGN.loadout
                )
            }
        }
        composeRule.waitForIdle()

        for (element in ElementType.entries) {
            composeRule.onNodeWithTag("element_flick_${element.name}").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("pyramid_spell_pad").assertDoesNotExist()
    }

    @Test
    fun openingFirstSecondThirdUnlocks_renderExpectedSlotsAndKeepPositionsFixed() {
        var preset by mutableStateOf(CombatPadPreset.LEGACY_CAMPAIGN)
        var clearancePx = 0f
        composeRule.setContent {
            clearancePx = 54f * LocalDensity.current.density
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout
                )
            }
        }
        composeRule.waitForIdle()

        // Capture legacy bottom edge (EARTH is the bottom row key of CompassSpellPad)
        val legacyBottomY = boundsOf("element_flick_EARTH").bottom
        val expectedPyramidBottomY = legacyBottomY - clearancePx

        // Opening: NEUTRAL only in CENTER
        preset = CombatPadPreset.OPENING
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
        assertEquals(expectedPyramidBottomY, centerOpeningBounds.bottom, 1f)

        // First unlock: LEFT = EARTH, CENTER = NEUTRAL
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
        assertEquals(expectedPyramidBottomY, leftFirstBounds.bottom, 1f)

        // Second unlock: LEFT = EARTH, CENTER = NEUTRAL, RIGHT = WATER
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
        assertEquals(expectedPyramidBottomY, rightSecondBounds.bottom, 1f)

        // Third unlock: TOP = FIRE, LEFT = EARTH, CENTER = NEUTRAL, RIGHT = WATER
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
    fun pyramidBottomClearance_raisesAllPresetsAndHintWithoutMovingLegacy() {
        var preset by mutableStateOf(CombatPadPreset.LEGACY_CAMPAIGN)
        var clearancePx = 0f
        var deltaDownPx = 0f
        composeRule.setContent {
            val density = LocalDensity.current.density
            clearancePx = 54f * density
            deltaDownPx = 3f * density
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout,
                    neutralGesturePreviewEnabled = preset.isNeutralGesturePreview
                )
            }
        }
        composeRule.waitForIdle()

        val legacyBottomY = boundsOf("element_flick_EARTH").bottom
        val legacyTopY = boundsOf("element_flick_AIR").top
        val legacyHintBounds = composeRule.onNodeWithText("TAP MID · ▲ FAR · ▼ CLOSE").fetchSemanticsNode().boundsInRoot
        val expectedBottomY = legacyBottomY - clearancePx

        val pyramidPresets = CombatPadPreset.entries.filter { it.loadout != null }
        for (p in pyramidPresets) {
            preset = p
            composeRule.waitForIdle()
            val expectedHint = if (p.isNeutralGesturePreview) {
                "TAP Strike · ▲ Slingshot · ▼ Composure"
            } else {
                "TAP MID · ▲ FAR · ▼ CLOSE"
            }
            val centerBounds = boundsOf("combat_slot_CENTER")
            val padBounds = boundsOf("pyramid_spell_pad")
            val hintBounds = composeRule.onNodeWithText(expectedHint).fetchSemanticsNode().boundsInRoot

            assertEquals("${p.name} center bottom", expectedBottomY, centerBounds.bottom, 1f)
            assertEquals("${p.name} pad bottom", expectedBottomY, padBounds.bottom, 1f)
            assertEquals("${p.name} top sits 3.dp below legacy AIR top", legacyTopY + deltaDownPx, padBounds.top, 1f)
            assertEquals("${p.name} hint stays above pad", legacyHintBounds.bottom + deltaDownPx, hintBounds.bottom, 1f)
            assertTrue("${p.name} hint clears pad top", hintBounds.bottom < padBounds.top)
        }
    }

    @Test
    fun emptySlots_neverDispatchSelectionOrCastCallbacks() {
        val selected = mutableListOf<ElementType>()
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.OPENING.loadout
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
        assertTrue(casts.isEmpty())
    }

    @Test
    fun reassignedPreset_placesNeutralOutsideCenterAndMatchesExpectedSlots() {
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.REASSIGNED.loadout
                )
            }
        }
        composeRule.waitForIdle()

        // Expected: TOP=NEUTRAL, LEFT=WATER, CENTER=FIRE, RIGHT=EARTH
        assertEquals(boundsOf("combat_slot_TOP"), boundsOf("element_flick_NEUTRAL"))
        assertEquals(boundsOf("combat_slot_LEFT"), boundsOf("element_flick_WATER"))
        assertEquals(boundsOf("combat_slot_CENTER"), boundsOf("element_flick_FIRE"))
        assertEquals(boundsOf("combat_slot_RIGHT"), boundsOf("element_flick_EARTH"))
        composeRule.onNodeWithTag("element_flick_AIR").assertDoesNotExist()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.NEUTRAL to SpellTier.MEDIUM), casts)
    }

    @Test
    fun neutralReplacedPreset_operatesWithoutNeutralAndDispatchesGestures() {
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(selectedElement = ElementType.FIRE),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_REPLACED.loadout
                )
            }
        }
        composeRule.waitForIdle()

        // Expected: TOP=AIR, LEFT=EARTH, CENTER=FIRE, RIGHT=WATER (no NEUTRAL key)
        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertDoesNotExist()
        assertEquals(boundsOf("combat_slot_TOP"), boundsOf("element_flick_AIR"))
        assertEquals(boundsOf("combat_slot_LEFT"), boundsOf("element_flick_EARTH"))
        assertEquals(boundsOf("combat_slot_CENTER"), boundsOf("element_flick_FIRE"))
        assertEquals(boundsOf("combat_slot_RIGHT"), boundsOf("element_flick_WATER"))

        // Tap = MEDIUM, Up = STRONG, Down = FAST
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
                ElementType.FIRE to SpellTier.MEDIUM,
                ElementType.AIR to SpellTier.STRONG,
                ElementType.WATER to SpellTier.FAST
            ),
            casts
        )
    }

    @Test
    fun lockedStrongAndCoolingDownElements_areRejectedInPyramidLayout() {
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(
                        unlockedStrong = setOf(ElementType.NEUTRAL),
                        cooldowns = mapOf(ElementType.EARTH to 1.8f),
                        cooldownMax = mapOf(ElementType.EARTH to 2.4f)
                    ),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.THIRD_UNLOCK.loadout
                )
            }
        }
        composeRule.waitForIdle()

        // Locked STRONG flick on FIRE is rejected
        composeRule.onNodeWithTag("element_flick_FIRE").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        // Cooling-down EARTH tap is rejected
        composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput { click() }
        // Unlocked ready WATER tap still casts
        composeRule.onNodeWithTag("element_flick_WATER").performTouchInput { click() }
        composeRule.waitForIdle()

        assertEquals(listOf(ElementType.WATER to SpellTier.MEDIUM), casts)
    }

    @Test
    fun configurationChange_preservesCooldownsCancelsActiveGestureAndSelectsFallback() {
        val engine = GameEngine(CampaignSave())
        assertTrue(engine.castSpell(ElementType.EARTH, SpellTier.MEDIUM))
        val cdBefore = engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f
        assertTrue(cdBefore > 0f)

        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        var preset by mutableStateOf(CombatPadPreset.FIRST_UNLOCK)
        var frame by mutableStateOf(engine.snapshot())
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = { engine.selectElement(it); frame = engine.snapshot() },
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout
                )
            }
        }
        composeRule.waitForIdle()

        // Begin pressing NEUTRAL, switch preset mid-gesture, then release -> must not cast
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { down(center) }
        composeRule.waitForIdle()
        preset = CombatPadPreset.NEUTRAL_REPLACED
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pyramid_spell_pad").performTouchInput { up() }
        composeRule.waitForIdle()

        assertTrue(casts.isEmpty())
        assertEquals(cdBefore, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 0.0001f)
        // Cooldown label on EARTH stays visible after switching presets
        composeRule.onNodeWithText(String.format(java.util.Locale.US, "%.1f", cdBefore)).assertIsDisplayed()

        // Fallback selection helper prefers CENTER when previously selected element is missing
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

    @Test
    fun settingsOverlay_exposesDebugCombatPadSelectorAndUpdatesPreset() {
        var selected by mutableStateOf(CombatPadPreset.LEGACY_CAMPAIGN)
        composeRule.setContent {
            VeiledCompassTheme {
                GameModalOverlay(
                    modal = GameModal.Menu(MenuTab.SETTINGS),
                    save = CampaignSave(),
                    userSettings = UserSettings(),
                    upgradeCostFn = { 20 },
                    onPurchaseUpgrade = {},
                    onFastTravel = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = {},
                    onUpdateKitingAutoAim = {},
                    onResetCampaign = {},
                    onDismiss = {},
                    selectedCombatPadPreset = selected,
                    onSelectCombatPadPreset = { selected = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("combat_pad_dev_selector"))
        composeRule.onNodeWithTag("combat_pad_dev_selector").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("combat_pad_preset_reassigned"))
        composeRule.onNodeWithTag("combat_pad_preset_reassigned").performClick()
        composeRule.waitForIdle()

        assertEquals(CombatPadPreset.REASSIGNED, selected)
    }
}
