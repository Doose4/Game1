package com.example

import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.example.data.UserSettings
import com.example.game.CombatLoadout
import com.example.game.DebugTrainingRoom
import com.example.game.FrameTimingSnapshot
import com.example.game.GameEngine
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.ui.GameHud
import com.example.ui.TrainingGroundsMenuDialog
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.VerticalStatusBar
import com.example.ui.formatComposureBadgeSeconds
import com.example.ui.resolveVerticalStatusBarAlpha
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
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class TrainingHudRevisionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun trainingFrame(
        trainingHp: Int = 10,
        composureSec: Float = 0f
    ) = GameEngine(
        initialDebugTrainingRoomEnabled = true
    ).snapshot().copy(
        trainingPlayerHp = trainingHp,
        composureRemainingSec = composureSec
    )

    @Test
    fun composureBadgeFormatter_roundsUpWholeSecondsAndHidesAtZero() {
        assertEquals("4", formatComposureBadgeSeconds(4.0f))
        assertEquals("4", formatComposureBadgeSeconds(3.99f))
        assertEquals("4", formatComposureBadgeSeconds(3.01f))
        assertEquals("3", formatComposureBadgeSeconds(3.0f))
        assertEquals("3", formatComposureBadgeSeconds(2.01f))
        assertEquals("2", formatComposureBadgeSeconds(1.1f))
        assertEquals("1", formatComposureBadgeSeconds(0.01f))
        assertNull(formatComposureBadgeSeconds(0f))
        assertNull(formatComposureBadgeSeconds(-0.2f))
    }

    @Test
    fun verticalStatusBarOpacityRules_matchSafetyAndCombatStates() {
        assertEquals(1f, resolveVerticalStatusBarAlpha(currentHp = 10, maxHp = 10, isInCombat = true, isActiveTraining = false, isSafeZone = false))
        assertEquals(1f, resolveVerticalStatusBarAlpha(currentHp = 10, maxHp = 10, isInCombat = false, isActiveTraining = true, isSafeZone = true))
        assertEquals(1f, resolveVerticalStatusBarAlpha(currentHp = 7, maxHp = 10, isInCombat = false, isActiveTraining = false, isSafeZone = true))
        assertEquals(0.38f, resolveVerticalStatusBarAlpha(currentHp = 10, maxHp = 10, isInCombat = false, isActiveTraining = false, isSafeZone = false))
        assertEquals(0f, resolveVerticalStatusBarAlpha(currentHp = 10, maxHp = 10, isInCombat = false, isActiveTraining = false, isSafeZone = true))
    }

    @Test
    fun verticalStatusBar_rendersBorderlessWidthXpTempHpAndOptionalNumericLabel() {
        composeRule.setContent {
            VeiledCompassTheme {
                VerticalStatusBar(
                    currentHp = 6,
                    maxHp = 10,
                    xpFraction = 0.45f,
                    tempHp = 3,
                    showNumericHp = true,
                    alpha = 1f,
                    modifier = Modifier.height(220.dp)
                )
            }
        }

        composeRule.onNodeWithTag("vertical_status_bar_track")
            .assertIsDisplayed()
            .assertWidthIsEqualTo(24.dp)
        composeRule.onNodeWithTag("vertical_status_bar_hp_fill")
            .assertIsDisplayed()
            .assertWidthIsEqualTo(24.dp)
        composeRule.onNodeWithTag("vertical_status_bar_xp_fill")
            .assertIsDisplayed()
            .assertWidthIsEqualTo(8.dp) // 1/3 of 24.dp
        composeRule.onNodeWithTag("vertical_status_bar_temp_hp_fill")
            .assertIsDisplayed()
            .assertWidthIsEqualTo(12.dp) // 24.dp - 8.dp XP - 4.dp HP peek
        composeRule.onNodeWithTag("vertical_status_bar_numeric_hp").assertIsDisplayed()
        composeRule.onNodeWithText("6/10").assertIsDisplayed()
    }

    @Test
    fun trainingHud_replacesLegacyTopPlaquesWithVerticalBarAndKeepsMenuAndComposureBadge() {
        var menuClicks = 0
        var neutralActivations = 0
        val frame = trainingFrame(trainingHp = 8, composureSec = 2.2f)
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = { menuClicks++ },
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = {
                        neutralActivations++
                        true
                    }
                )
            }
        }

        val barNode = composeRule.onNodeWithTag("vertical_status_bar").assertIsDisplayed()
        val trackNode = composeRule.onNodeWithTag("vertical_status_bar_track").assertWidthIsEqualTo(24.dp)
        val menuNode = composeRule.onNodeWithTag("menu_button").assertIsDisplayed()
        val composureNode = composeRule.onNodeWithTag("composure_indicator").assertIsDisplayed()
        val neutralNode = composeRule.onNodeWithTag("element_flick_NEUTRAL")
            .assertWidthIsEqualTo(56.dp)
            .assertHeightIsAtLeast(52.dp)

        // Single accessible Menu button positioned 8.dp directly above and centered with the vertical bar.
        assertEquals(1, composeRule.onAllNodesWithTag("menu_button").fetchSemanticsNodes().size)
        val menuBounds = menuNode.getUnclippedBoundsInRoot()
        val barBounds = barNode.getUnclippedBoundsInRoot()
        val trackBounds = trackNode.getUnclippedBoundsInRoot()
        assertTrue((menuBounds.right - menuBounds.left) >= 48.dp)
        assertTrue((menuBounds.bottom - menuBounds.top) >= 48.dp)
        assertEquals(8f, (barBounds.top - menuBounds.bottom).value, 1.5f)
        val menuCenterX = (menuBounds.left + menuBounds.right).value / 2f
        val trackCenterX = (trackBounds.left + trackBounds.right).value / 2f
        assertTrue(abs(menuCenterX - trackCenterX) <= 1.5f)

        // Menu remains clickable and bar bottom sits aligned near the gesture hint.
        menuNode.performClick()
        assertEquals(1, menuClicks)
        val hintBounds = composeRule.onNodeWithTag("neutral_preview_hint").getUnclippedBoundsInRoot()
        assertTrue(barBounds.bottom >= hintBounds.top - 4.dp && barBounds.bottom <= hintBounds.bottom + 4.dp)

        // Composure countdown shows rounded-up whole seconds, overhangs bottom-right of Neutral, and does not block taps.
        composeRule.onNodeWithText("3", useUnmergedTree = true).assertIsDisplayed()
        val neutralBounds = neutralNode.getUnclippedBoundsInRoot()
        val composureBounds = composureNode.getUnclippedBoundsInRoot()
        assertTrue(composureBounds.right > neutralBounds.right)
        assertTrue(composureBounds.bottom > neutralBounds.bottom)
        neutralNode.performTouchInput { click() }
        assertEquals(1, neutralActivations)

        // Legacy shard/HP text and permanent numeric HP are absent.
        assertTrue(composeRule.onAllNodesWithTag("vertical_status_bar_numeric_hp").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("vertical_status_bar_xp_fill").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun encounterSelectorModal_listsFourOptionsSupportsSelectionAndCancel() {
        var selected: TrainingEncounter? = null
        var dismissed = false
        composeRule.setContent {
            VeiledCompassTheme {
                TrainingGroundsMenuDialog(
                    userSettings = UserSettings(),
                    activeTrainingEncounter = TrainingEncounter.ONE_RAT,
                    trainingProgression = null,
                    selectedTrainingCharacterLevel = 0,
                    selectedTrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    earthProgression = null,
                    debugProgressionSnapshot = null,
                    frameTimingSnapshot = FrameTimingSnapshot(),
                    visualCacheStats = VisualCacheStats(),
                    equipmentLoadout = EquipmentLoadout(),
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    debugCharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
                    debugHoodAppearance = HoodAppearance.HOOD_DOWN,
                    onSelectTrainingEncounter = { selected = it },
                    onSelectTrainingCharacterLevel = {},
                    onSelectTrainingAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = {},
                    onEquipEarthMace = {},
                    onUnequipWeapon = {},
                    onSelectDebugCharacterPresentationMode = {},
                    onSelectDebugHoodAppearance = {},
                    onSetFrameTimingEnabled = {},
                    onResetFrameTiming = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = {},
                    onUpdateKitingAutoAim = {},
                    onUpdateVibrationEnabled = {},
                    onReturnToTitle = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("training_menu_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("training_encounter_TRAINING_TARGET").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("training_encounter_ONE_RAT").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("training_encounter_TWO_RATS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("training_encounter_WOLF").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("training_encounter_OPENING_SEQUENCE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Active").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("training_progression_summary").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("training_encounter_WOLF").performScrollTo().performClick()
        assertEquals(TrainingEncounter.WOLF, selected)

        composeRule.onNodeWithTag("training_encounter_cancel").performScrollTo().performClick()
        assertTrue(dismissed)
    }

    @Test
    fun encounterSelectorModal_rendersReadOnlyOpeningSequenceProgressionSummary() {
        val summary = com.example.game.TrainingProgressionSummary(
            waveNumber = 3,
            totalWaves = 3,
            isComplete = true,
            characterLevel = 1,
            characterTotalXpWhole = 110L,
            characterXpProgress = 0.05f,
            neutralLevel = 2,
            neutralTotalXpWhole = 320L,
            currentHp = 14,
            maxHp = 14,
            defenseFormatted = "11.20",
            closeAttackFormatted = "11.20",
            farAttackFormatted = "11.20",
            hpTraining = 3L,
            defenseTraining = 0L,
            closeTraining = 1L,
            farTraining = 0L,
            totalTrainingPoints = 4L,
            xpLevelUpEventId = 1L
        )
        composeRule.setContent {
            VeiledCompassTheme {
                TrainingGroundsMenuDialog(
                    userSettings = UserSettings(),
                    activeTrainingEncounter = TrainingEncounter.OPENING_SEQUENCE,
                    trainingProgression = summary,
                    selectedTrainingCharacterLevel = 1,
                    selectedTrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    earthProgression = null,
                    debugProgressionSnapshot = null,
                    frameTimingSnapshot = FrameTimingSnapshot(),
                    visualCacheStats = VisualCacheStats(),
                    equipmentLoadout = EquipmentLoadout(),
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    debugCharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
                    debugHoodAppearance = HoodAppearance.HOOD_DOWN,
                    onSelectTrainingEncounter = {},
                    onSelectTrainingCharacterLevel = {},
                    onSelectTrainingAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = {},
                    onEquipEarthMace = {},
                    onUnequipWeapon = {},
                    onSelectDebugCharacterPresentationMode = {},
                    onSelectDebugHoodAppearance = {},
                    onSetFrameTimingEnabled = {},
                    onResetFrameTiming = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = {},
                    onUpdateKitingAutoAim = {},
                    onUpdateVibrationEnabled = {},
                    onReturnToTitle = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("training_progression_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Opening Progression · Sequence Complete").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Char Lv 1 · 110 XP  |  Neutral Lv 2 · 320 XP").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("HP 14/14 · Def 11.20 · Close 11.20 · Far 11.20").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Training HP 3 · Def 0 · Close 1 · Far 0 (Total 4)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun trainingHud_displaysNonblockingLevelUpNoticeWithoutHealingAndUpdatesXpBar() {
        val summary = com.example.game.TrainingProgressionSummary(
            waveNumber = 3,
            totalWaves = 3,
            isComplete = true,
            characterLevel = 1,
            characterTotalXpWhole = 110L,
            characterXpProgress = 0.05f,
            neutralLevel = 2,
            neutralTotalXpWhole = 320L,
            currentHp = 14,
            maxHp = 14,
            defenseFormatted = "11.20",
            closeAttackFormatted = "11.20",
            farAttackFormatted = "11.20",
            hpTraining = 3L,
            defenseTraining = 0L,
            closeTraining = 1L,
            farTraining = 0L,
            totalTrainingPoints = 4L,
            xpLevelUpEventId = 1L
        )
        val frame = trainingFrame(trainingHp = 14).copy(
            trainingPlayerMaxHp = 14,
            activeTrainingEncounter = TrainingEncounter.OPENING_SEQUENCE,
            trainingProgression = summary,
            characterXpProgress = summary.characterXpProgress,
            levelUpNoticeText = "Level 1! HP +4 · Def +3.20 · Close +3.20 · Far +3.20",
            neutralLevelUpNoticeText = "Neutral Lv 2",
            xpLevelUpEventId = 1L
        )
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { true }
                )
            }
        }

        composeRule.onNodeWithTag("level_up_notification").assertIsDisplayed()
        composeRule.onNodeWithText("Level 1! HP +4 · Def +3.20 · Close +3.20 · Far +3.20").assertIsDisplayed()
        composeRule.onNodeWithText("Neutral Lv 2").assertIsDisplayed()
        // Must never display healing amount.
        assertTrue(composeRule.onAllNodesWithText("heal", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("vertical_status_bar_xp_fill").assertIsDisplayed().assertWidthIsEqualTo(8.dp)
        composeRule.onNodeWithTag("vertical_status_bar_hp_fill").assertIsDisplayed().assertWidthIsEqualTo(24.dp)
    }

    @Test
    fun verticalStatusBar_triggersGoldGlowOnLevelUpEventIncrement() {
        val eventIdState = androidx.compose.runtime.mutableLongStateOf(0L)
        val xpState = androidx.compose.runtime.mutableFloatStateOf(0.30f)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            VeiledCompassTheme {
                VerticalStatusBar(
                    currentHp = 10,
                    maxHp = 10,
                    xpFraction = xpState.floatValue,
                    xpLevelUpEventId = eventIdState.longValue,
                    modifier = Modifier.height(220.dp)
                )
            }
        }

        assertTrue(composeRule.onAllNodesWithTag("vertical_status_bar_xp_glow").fetchSemanticsNodes().isEmpty())

        composeRule.runOnIdle {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                xpState.floatValue = 0.05f
                eventIdState.longValue = 1L
            }
        }
        composeRule.mainClock.advanceTimeBy(160L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vertical_status_bar_xp_glow").assertIsDisplayed()
        composeRule.onNodeWithTag("vertical_status_bar_hp_fill").assertIsDisplayed()

        // After animation completes, glow clears and carried-over XP remains displayed.
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("vertical_status_bar_xp_glow").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("vertical_status_bar_xp_fill").assertIsDisplayed()
    }
}
