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
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.NeutralAbility
import com.example.game.combat.NeutralGestureMapping
import com.example.ui.CombatPadPreset
import com.example.ui.GameHud
import com.example.ui.defaultCombatPadPreset
import com.example.ui.resolveActiveCombatPadPreset
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h1600dp")
class NeutralGesturePreviewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun baseFrame(
        selectedElement: ElementType = ElementType.NEUTRAL,
        cooldowns: Map<ElementType, Float> = emptyMap(),
        cooldownMax: Map<ElementType, Float> = emptyMap()
    ): GameWorldFrame {
        val engine = GameEngine()
        engine.selectElement(selectedElement)
        return engine.snapshot().copy(
            selectedElement = selectedElement,
            elementCooldowns = cooldowns,
            elementCooldownMax = cooldownMax
        )
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun gestureMapping_mapsTapUpDownToStrikeSlingshotComposure() {
        assertEquals(NeutralAbility.STRIKE, NeutralGestureMapping.abilityFor(CombatKeyGesture.TAP))
        assertEquals(NeutralAbility.SLINGSHOT, NeutralGestureMapping.abilityFor(CombatKeyGesture.FLICK_UP))
        assertEquals(NeutralAbility.COMPOSURE, NeutralGestureMapping.abilityFor(CombatKeyGesture.FLICK_DOWN))
    }

    @Test
    fun neutralPreview_updatesBannerOnGestureChanges_andResolvesSingleIntentWithoutSelecting() {
        val selected = mutableListOf<ElementType>()
        val previewReleases = mutableListOf<NeutralAbility>()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout!!,
                    neutralGesturePreviewEnabled = true,
                    onNeutralPreviewAbility = { previewReleases += it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
        composeRule.onNodeWithText("TAP Strike · ▲ Slingshot · ▼ Composure").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { down(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Strike").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { moveBy(Offset(0f, -120f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Slingshot").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { moveBy(Offset(0f, 240f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Composure").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { moveBy(Offset(0f, -120f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Strike").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { up() }
        composeRule.waitForIdle()

        assertEquals(listOf(NeutralAbility.STRIKE), previewReleases)
        assertTrue(selected.isEmpty())
    }

    @Test
    fun neutralPreview_tapUpAndDownReleases_mapToExactSingleAbility() {
        val releases = mutableListOf<NeutralAbility>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout!!,
                    neutralGesturePreviewEnabled = true,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f))
            up()
        }
        composeRule.waitForIdle()

        assertEquals(
            listOf(NeutralAbility.STRIKE, NeutralAbility.SLINGSHOT, NeutralAbility.COMPOSURE),
            releases
        )
    }

    @Test
    fun neutralPreview_cancelledGesture_clearsPreviewAndDispatchesNothing() {
        val releases = mutableListOf<NeutralAbility>()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout!!,
                    neutralGesturePreviewEnabled = true,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Slingshot").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { cancel() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("neutral_preview_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
        assertTrue(releases.isEmpty())
    }

    @Test
    fun neutralPreview_matchesOpeningCenterPlacement_andOtherSlotsAreInvisibleAndInert() {
        var preset by mutableStateOf(CombatPadPreset.OPENING)
        val releases = mutableListOf<NeutralAbility>()
        val selected = mutableListOf<ElementType>()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout!!,
                    neutralGesturePreviewEnabled = preset.isNeutralGesturePreview,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        val openingCenter = boundsOf("combat_slot_CENTER")
        val openingPad = boundsOf("pyramid_spell_pad")

        preset = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW
        composeRule.waitForIdle()

        assertEquals(openingCenter, boundsOf("combat_slot_CENTER"))
        assertEquals(openingPad, boundsOf("pyramid_spell_pad"))
        composeRule.onNodeWithTag("combat_slot_LEFT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_RIGHT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()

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
        assertTrue(releases.isEmpty())
    }

    @Test
    fun switchingPresets_cancelsActivePreviewAndClearsConfirmation() {
        var preset by mutableStateOf(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW)
        val releases = mutableListOf<NeutralAbility>()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = preset.loadout!!,
                    neutralGesturePreviewEnabled = preset.isNeutralGesturePreview,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { down(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_banner").assertIsDisplayed()

        preset = CombatPadPreset.OPENING
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pyramid_spell_pad").performTouchInput { up() }
        composeRule.waitForIdle()

        assertTrue(releases.isEmpty())
        composeRule.onNodeWithTag("neutral_preview_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
    }

    @Test
    fun confirmation_expiresAfterDelay_andRepeatedGestureReplacesStaleTimer() {
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = baseFrame(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout!!,
                    neutralGesturePreviewEnabled = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false

        fun settleAfterGesture() {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(100)
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        settleAfterGesture()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Strike").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Strike").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        settleAfterGesture()
        composeRule.onNodeWithText("✓ Slingshot").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Slingshot").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(350)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
    }

    @Test
    fun releaseBuildGuard_preventsActivatingNeutralCombatPreview() {
        assertEquals(
            CombatPadPreset.LEGACY_CAMPAIGN,
            resolveActiveCombatPadPreset(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, isDebug = false)
        )
        assertEquals(
            CombatPadPreset.NEUTRAL_COMBAT_PREVIEW,
            resolveActiveCombatPadPreset(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, isDebug = true)
        )
        assertEquals(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, defaultCombatPadPreset(isDebug = true))
        assertEquals(CombatPadPreset.LEGACY_CAMPAIGN, defaultCombatPadPreset(isDebug = false))
        assertEquals(CombatLoadout.initial(), CombatPadPreset.OPENING.loadout)
        assertEquals(CombatLoadout.initial(), CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout)
    }

    @Test
    fun freshDebugSession_showsSingleNeutralCenterWithoutCrossOrAutoAttack() {
        val engine = GameEngine()
        val selected = mutableListOf<ElementType>()
        val previewReleases = mutableListOf<NeutralAbility>()
        val debugDefault = resolveActiveCombatPadPreset(
            requested = defaultCombatPadPreset(isDebug = true),
            isDebug = true
        )

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = engine.snapshot(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = debugDefault.loadout!!,
                    neutralGesturePreviewEnabled = debugDefault.isNeutralGesturePreview,
                    onNeutralPreviewAbility = { previewReleases += it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pyramid_spell_pad").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertIsDisplayed()
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_LEFT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_RIGHT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()
        for (absent in listOf(ElementType.AIR, ElementType.FIRE, ElementType.WATER, ElementType.EARTH)) {
            composeRule.onNodeWithTag("element_flick_${absent.name}").assertDoesNotExist()
        }

        assertTrue(selected.isEmpty())
        assertTrue(previewReleases.isEmpty())
    }
}
