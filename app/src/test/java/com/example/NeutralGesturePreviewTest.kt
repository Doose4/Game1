package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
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
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.SpellTier
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.NeutralAbility
import com.example.game.combat.NeutralGestureMapping
import com.example.ui.CombatPadPreset
import com.example.ui.GameHud
import com.example.ui.GameModal
import com.example.ui.GameModalOverlay
import com.example.ui.MenuTab
import com.example.ui.defaultCombatPadPreset
import com.example.ui.resolveActiveCombatPadPreset
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val engine = GameEngine(CampaignSave())
        engine.selectElement(selectedElement)
        return engine.snapshot().copy(
            selectedElement = selectedElement,
            elementCooldowns = cooldowns,
            elementCooldownMax = cooldownMax
        )
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    // --- 1–3: Mapping unit tests ---

    @Test
    fun gestureMapping_mapsTapUpDownToStrikeSlingshotComposure() {
        assertEquals(NeutralAbility.STRIKE, NeutralGestureMapping.abilityFor(CombatKeyGesture.TAP))
        assertEquals(NeutralAbility.SLINGSHOT, NeutralGestureMapping.abilityFor(CombatKeyGesture.FLICK_UP))
        assertEquals(NeutralAbility.COMPOSURE, NeutralGestureMapping.abilityFor(CombatKeyGesture.FLICK_DOWN))
    }

    // --- 4–5 & 7–8: Active preview updates, single release intent, no legacy cast/cooldown/select ---

    @Test
    fun neutralPreview_updatesBannerOnGestureChanges_andResolvesSingleIntentWithoutCastingOrSelecting() {
        val engine = GameEngine(CampaignSave())
        assertTrue(engine.castSpell(ElementType.NEUTRAL, SpellTier.MEDIUM))
        val cdBefore = engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f
        assertTrue(cdBefore > 0f)

        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        val selected = mutableListOf<ElementType>()
        val previewReleases = mutableListOf<NeutralAbility>()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = engine.snapshot(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout,
                    neutralGesturePreviewEnabled = true,
                    onNeutralPreviewAbility = { previewReleases += it }
                )
            }
        }
        composeRule.waitForIdle()

        // Idle hint shown initially
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
        composeRule.onNodeWithText("TAP Strike · ▲ Slingshot · ▼ Composure").assertIsDisplayed()

        // Down -> Strike preview -> drag up -> Slingshot -> drag down -> Composure -> return -> Strike -> release
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Strike").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            moveBy(Offset(0f, -120f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Slingshot").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            moveBy(Offset(0f, 240f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Composure").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            moveBy(Offset(0f, -120f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Strike").assertIsDisplayed()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { up() }
        composeRule.waitForIdle()

        assertEquals(listOf(NeutralAbility.STRIKE), previewReleases)
        assertTrue(casts.isEmpty())
        assertTrue(selected.isEmpty())
        assertEquals(cdBefore, engine.snapshot().elementCooldowns[ElementType.NEUTRAL] ?: 0f, 0.0001f)
    }

    @Test
    fun neutralPreview_tapUpAndDownReleases_mapToExactSingleAbility() {
        val releases = mutableListOf<NeutralAbility>()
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
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout,
                    neutralGesturePreviewEnabled = true,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        // Tap -> Strike
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        // Flick up -> Slingshot
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        // Flick down -> Composure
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
        assertTrue(casts.isEmpty())
    }

    // --- 6: Cancellation dispatches no ability intent ---

    @Test
    fun neutralPreview_cancelledGesture_clearsPreviewAndDispatchesNothing() {
        val releases = mutableListOf<NeutralAbility>()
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
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout,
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
        assertTrue(casts.isEmpty())
    }

    // --- 9 & 10: Physical slot identity & empty slots inert ---

    @Test
    fun neutralPreview_matchesOpeningCenterPlacement_andOtherSlotsAreInvisibleAndInert() {
        var preset by mutableStateOf(CombatPadPreset.OPENING)
        val releases = mutableListOf<NeutralAbility>()
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
        val selected = mutableListOf<ElementType>()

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
                    combatLoadout = preset.loadout,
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
        assertTrue(casts.isEmpty())
        assertTrue(releases.isEmpty())
    }

    // --- 11 & 14: Existing 7 presets unchanged & legacy/opening callbacks functional ---

    @Test
    fun existingSevenPresets_remainUnchangedAndOpeningStillCastsLegacySpells() {
        val nonPreviewPresets = CombatPadPreset.entries.filterNot { it.isNeutralGesturePreview }
        assertEquals(7, nonPreviewPresets.size)
        assertEquals(CombatLoadout.initial(), CombatPadPreset.OPENING.loadout)
        assertEquals(CombatLoadout.initial(), CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout)
        assertTrue(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.isNeutralGesturePreview)
        for (p in nonPreviewPresets) {
            assertFalse("${p.name} must not enable Neutral preview", p.isNeutralGesturePreview)
        }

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
                    combatLoadout = CombatPadPreset.OPENING.loadout,
                    neutralGesturePreviewEnabled = CombatPadPreset.OPENING.isNeutralGesturePreview
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.NEUTRAL to SpellTier.MEDIUM), casts)
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
    }

    // --- 12: Switching presets cancels active preview and clears confirmation ---

    @Test
    fun switchingPresets_cancelsActivePreviewAndClearsConfirmation() {
        var preset by mutableStateOf(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW)
        val releases = mutableListOf<NeutralAbility>()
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
                    combatLoadout = preset.loadout,
                    neutralGesturePreviewEnabled = preset.isNeutralGesturePreview,
                    onNeutralPreviewAbility = { releases += it }
                )
            }
        }
        composeRule.waitForIdle()

        // Press & hold, then switch preset mid-gesture -> must cancel without release/cast
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { down(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_banner").assertIsDisplayed()

        preset = CombatPadPreset.OPENING
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pyramid_spell_pad").performTouchInput { up() }
        composeRule.waitForIdle()

        assertTrue(releases.isEmpty())
        assertTrue(casts.isEmpty())
        composeRule.onNodeWithTag("neutral_preview_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
    }

    // --- 13: Temporary confirmation disappears & repeated gestures replace stale timer ---

    @Test
    fun confirmation_expiresAfterDelay_andRepeatedGestureReplacesStaleTimer() {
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
                    combatLoadout = CombatPadPreset.NEUTRAL_COMBAT_PREVIEW.loadout,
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

        // First gesture: Strike
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        settleAfterGesture()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Strike").assertIsDisplayed()

        // 250 ms later (~350 ms since Strike < 550 ms) -> still displayed
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Strike").assertIsDisplayed()

        // Replace with Slingshot before Strike's 550 ms timer expires (~350 ms elapsed)
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            up()
        }
        settleAfterGesture()
        composeRule.onNodeWithText("✓ Slingshot").assertIsDisplayed()

        // 250 ms later (~700 ms since Strike > 550 ms, ~350 ms since Slingshot < 550 ms)
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Slingshot").assertIsDisplayed()

        // Advance past Slingshot's 550 ms window (~650 ms since Slingshot) -> disappears
        composeRule.mainClock.advanceTimeBy(350)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()
    }

    // --- 15: Release builds cannot activate preview ---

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
    }

    @Test
    fun settingsSelector_listsAndSelectsNeutralCombatPreviewInDebug() {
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

        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("combat_pad_preset_neutral_combat_preview"))
        composeRule.onNodeWithTag("combat_pad_preset_neutral_combat_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_pad_preset_neutral_combat_preview").performClick()
        composeRule.waitForIdle()

        assertEquals(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, selected)
    }

    // --- Gate A2.3a.1: Debug default & release safety regression tests ---

    @Test
    fun defaultCombatPadPreset_debugStartsInNeutralPreview_andReleaseStaysOnLegacy() {
        val debugDefault = defaultCombatPadPreset(isDebug = true)
        val releaseDefault = defaultCombatPadPreset(isDebug = false)

        assertEquals(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, debugDefault)
        assertEquals(
            CombatPadPreset.NEUTRAL_COMBAT_PREVIEW,
            resolveActiveCombatPadPreset(debugDefault, isDebug = true)
        )
        assertEquals(CombatPadPreset.LEGACY_CAMPAIGN, releaseDefault)
        assertEquals(
            CombatPadPreset.LEGACY_CAMPAIGN,
            resolveActiveCombatPadPreset(releaseDefault, isDebug = false)
        )
        assertEquals(
            CombatPadPreset.LEGACY_CAMPAIGN,
            resolveActiveCombatPadPreset(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, isDebug = false)
        )
    }

    @Test
    fun freshDebugSession_showsSingleNeutralCenterWithoutCrossOrAutoAttack() {
        val engine = GameEngine(CampaignSave())
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()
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
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = { selected += it },
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = debugDefault.loadout,
                    neutralGesturePreviewEnabled = debugDefault.isNeutralGesturePreview,
                    onNeutralPreviewAbility = { previewReleases += it }
                )
            }
        }
        composeRule.waitForIdle()

        // Single Neutral CENTER pyramid key displayed; five-button cross absent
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

        // No automatic attack, selection, or cooldown consumption on session start
        assertTrue(casts.isEmpty())
        assertTrue(selected.isEmpty())
        assertTrue(previewReleases.isEmpty())
        assertTrue(engine.snapshot().elementCooldowns.values.all { it <= 0f })
    }

    @Test
    fun releaseDefault_rendersFiveButtonCrossAndRetainsLegacyCasting() {
        val releaseDefault = resolveActiveCombatPadPreset(
            requested = defaultCombatPadPreset(isDebug = false),
            isDebug = false
        )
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
                    combatLoadout = releaseDefault.loadout,
                    neutralGesturePreviewEnabled = releaseDefault.isNeutralGesturePreview
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pyramid_spell_pad").assertDoesNotExist()
        composeRule.onNodeWithTag("neutral_preview_hint").assertDoesNotExist()
        for (element in ElementType.entries) {
            composeRule.onNodeWithTag("element_flick_${element.name}").assertIsDisplayed()
        }

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.NEUTRAL to SpellTier.MEDIUM), casts)
    }

    @Test
    fun manualPresetSelection_persistsAcrossOpeningAndClosingSettings() {
        assertEquals(8, CombatPadPreset.entries.size)
        var selectedPreset by mutableStateOf(defaultCombatPadPreset(isDebug = true))
        var settingsOpen by mutableStateOf(false)
        val casts = mutableListOf<Pair<ElementType, SpellTier>>()

        composeRule.setContent {
            VeiledCompassTheme {
                val active = resolveActiveCombatPadPreset(selectedPreset, isDebug = true)
                GameHud(
                    frame = baseFrame(),
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { elem, tier -> casts += elem to tier },
                    onInteract = {},
                    onOpenMenu = { settingsOpen = true },
                    combatLoadout = active.loadout,
                    neutralGesturePreviewEnabled = active.isNeutralGesturePreview
                )
                if (settingsOpen) {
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
                        onDismiss = { settingsOpen = false },
                        selectedCombatPadPreset = active,
                        onSelectCombatPadPreset = { selectedPreset = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Starts in Neutral Combat Preview
        assertEquals(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, selectedPreset)
        composeRule.onNodeWithTag("neutral_preview_hint").assertIsDisplayed()

        // Open Settings and manually switch to Legacy Campaign
        composeRule.onNodeWithTag("menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("combat_pad_preset_legacy_campaign"))
        composeRule.onNodeWithTag("combat_pad_preset_legacy_campaign").performClick()
        composeRule.waitForIdle()
        assertEquals(CombatPadPreset.LEGACY_CAMPAIGN, selectedPreset)

        // Close Settings -> Legacy Campaign remains active
        settingsOpen = false
        composeRule.waitForIdle()
        assertEquals(CombatPadPreset.LEGACY_CAMPAIGN, selectedPreset)
        composeRule.onNodeWithTag("pyramid_spell_pad").assertDoesNotExist()
        for (element in ElementType.entries) {
            composeRule.onNodeWithTag("element_flick_${element.name}").assertIsDisplayed()
        }

        // Re-open and close Settings -> manual choice must not reset
        composeRule.onNodeWithTag("menu_button").performClick()
        composeRule.waitForIdle()
        settingsOpen = false
        composeRule.waitForIdle()
        assertEquals(CombatPadPreset.LEGACY_CAMPAIGN, selectedPreset)
        composeRule.onNodeWithTag("element_flick_FIRE").performTouchInput { click() }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.FIRE to SpellTier.MEDIUM), casts)
    }
}
