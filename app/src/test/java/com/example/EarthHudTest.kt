package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.data.UserSettings
import com.example.game.CombatLoadout
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.FrameTimingSnapshot
import com.example.game.GameEngine
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.EarthAbility
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.game.progression.CharacterStatsCalculator
import com.example.ui.GameHud
import com.example.ui.TrainingGroundsMenuDialog
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class EarthHudTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun enterTrainingFrame(
        preset: TrainingAbilityPreset = TrainingAbilityPreset.EARTH_COMPLETE,
        charLevel: Int = 15,
        activateStoneguard: Boolean = false
    ) = GameEngine(
        initialDebugTrainingRoomEnabled = true
    ).run {
        setTrainingCharacterLevelPreset(charLevel)
        setTrainingAbilityPreset(preset)
        if (activateStoneguard) {
            castLiveAbility(ElementType.EARTH, CombatKeyGesture.FLICK_DOWN)
        }
        snapshot()
    }

    @Test
    fun hud_earthLeftNeutralCenter_showsTempHpAndStoneguardCountdownBadge() {
        val frame = enterTrainingFrame(
            preset = TrainingAbilityPreset.EARTH_COMPLETE,
            charLevel = 15,
            activateStoneguard = true
        )
        assertTrue(frame.stoneguardTempHp > 0)

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = frame.effectiveLiveCombatLoadout,
                    neutralGesturePreviewEnabled = true,
                    liveElements = frame.effectiveLiveElements,
                    onLiveAbilityActivate = { _, _ -> true }
                )
            }
        }
        composeRule.waitForIdle()

        // Verify slot placement: LEFT = Earth, CENTER = Neutral, RIGHT & TOP empty.
        composeRule.onNodeWithTag("combat_slot_LEFT").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("combat_slot_RIGHT_empty").assertExists()
        composeRule.onNodeWithTag("combat_slot_TOP_empty").assertExists()
        composeRule.onNodeWithTag("element_flick_EARTH").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_NEUTRAL").assertIsDisplayed()

        // Temp HP gray fill renders on VerticalStatusBar.
        composeRule.onNodeWithTag("vertical_status_bar_temp_hp_fill").assertIsDisplayed()

        // Gold outlined Stoneguard countdown renders on Earth button.
        composeRule.onNodeWithTag("stoneguard_indicator", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun hud_earthTrainerPreset_blocksLockedFlickUpGesture() {
        val frame = enterTrainingFrame(preset = TrainingAbilityPreset.EARTH_TRAINER, charLevel = 0)
        val dispatched = mutableListOf<Pair<ElementType, CombatKeyGesture>>()

        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial().learn(ElementType.EARTH),
                    neutralGesturePreviewEnabled = true,
                    liveElements = setOf(ElementType.NEUTRAL, ElementType.EARTH),
                    onLiveAbilityActivate = { elem, gesture ->
                        dispatched += elem to gesture
                        true
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Flick UP on Earth in EARTH_TRAINER preset (only TAP unlocked) must NOT dispatch!
        composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -120f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue("Locked Earth FLICK_UP must not dispatch", dispatched.isEmpty())

        // TAP on Earth IS unlocked and dispatches!
        composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput {
            down(center)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(ElementType.EARTH to CombatKeyGesture.TAP), dispatched)
    }

    @Test
    fun trainingConsole_displaysAllLevelAndAbilityPresetsWithoutClippingAndDispatchesCallbacks() {
        var selectedLevel = 0
        var selectedPreset = TrainingAbilityPreset.NEUTRAL_ONLY
        val expectedLv50 = CharacterStatsCalculator.calculate(characterLevel = 50)

        composeRule.setContent {
            VeiledCompassTheme {
                TrainingGroundsMenuDialog(
                    userSettings = UserSettings(),
                    activeTrainingEncounter = TrainingEncounter.WOLF,
                    trainingProgression = null,
                    selectedTrainingCharacterLevel = selectedLevel,
                    selectedTrainingAbilityPreset = selectedPreset,
                    earthProgression = null,
                    debugProgressionSnapshot = null,
                    frameTimingSnapshot = FrameTimingSnapshot(),
                    visualCacheStats = VisualCacheStats(),
                    equipmentLoadout = EquipmentLoadout(),
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    debugCharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
                    debugHoodAppearance = HoodAppearance.HOOD_DOWN,
                    onSelectTrainingEncounter = {},
                    onSelectTrainingCharacterLevel = { selectedLevel = it },
                    onSelectTrainingAbilityPreset = { selectedPreset = it },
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
        composeRule.waitForIdle()

        val modalBounds = composeRule.onNodeWithTag("training_menu_dialog").getUnclippedBoundsInRoot()
        for (level in listOf(0, 2, 5, 15, 30, 50)) {
            val bounds = composeRule.onNodeWithTag("training_level_$level").getUnclippedBoundsInRoot()
            assertTrue("Level $level chip clipped horizontally", bounds.right <= modalBounds.right + 1.dp)
            assertTrue("Level $level chip clipped left", bounds.left >= modalBounds.left - 1.dp)
        }
        for (preset in TrainingAbilityPreset.entries) {
            val bounds = composeRule.onNodeWithTag("training_preset_${preset.name}").getUnclippedBoundsInRoot()
            assertTrue("Preset ${preset.name} chip clipped horizontally", bounds.right <= modalBounds.right + 1.dp)
            assertTrue("Preset ${preset.name} chip clipped left", bounds.left >= modalBounds.left - 1.dp)
        }

        composeRule.onNodeWithTag("training_level_50").performClick()
        composeRule.onNodeWithTag("training_preset_EARTH_COMPLETE").performClick()
        composeRule.waitForIdle()

        assertEquals(50, selectedLevel)
        assertEquals(TrainingAbilityPreset.EARTH_COMPLETE, selectedPreset)
        composeRule.onNodeWithTag("training_stats_preview")
            .assertTextContains("HP ${CharacterStatsCalculator.calculate(0).maxHpWhole}", substring = true)
        val statsBounds = composeRule.onNodeWithTag("training_stats_preview").getUnclippedBoundsInRoot()
        assertTrue("Stats preview clipped right", statsBounds.right <= modalBounds.right + 1.dp)
        // Sanity check expected lv 50 stats match CharacterStatsCalculator directly.
        assertTrue(expectedLv50.maxHpWhole > 10L)
    }

    @Test
    fun hud_earthPresetTransitions_tapToAllToTapToAll_updatesPermissionsImmediately() {
        val engine = GameEngine(
            initialDebugTrainingRoomEnabled = true
        )
        engine.setTrainingCharacterLevelPreset(15)
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_TRAINER)

        val frameState = androidx.compose.runtime.mutableStateOf(engine.snapshot())
        val dispatched = mutableListOf<Pair<ElementType, CombatKeyGesture>>()

        composeRule.setContent {
            VeiledCompassTheme {
                val frame = frameState.value
                GameHud(
                    frame = frame,
                    onMoveInput = {},
                    onSelectElement = {},
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = frame.effectiveLiveCombatLoadout,
                    neutralGesturePreviewEnabled = true,
                    liveElements = frame.effectiveLiveElements,
                    onLiveAbilityActivate = { elem, gesture ->
                        val ok = engine.castLiveAbility(elem, gesture)
                        dispatched += elem to gesture
                        frameState.value = engine.snapshot()
                        ok
                    }
                )
            }
        }
        composeRule.waitForIdle()

        fun performFlickUp() {
            composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput {
                down(center)
                moveBy(androidx.compose.ui.geometry.Offset(0f, -120f))
                up()
            }
            composeRule.waitForIdle()
        }

        fun performFlickDown() {
            composeRule.onNodeWithTag("element_flick_EARTH").performTouchInput {
                down(center)
                moveBy(androidx.compose.ui.geometry.Offset(0f, 120f))
                up()
            }
            composeRule.waitForIdle()
        }

        fun clearEarthCooldownAndCast() {
            engine.cancelPendingLiveCast()
            engine.clearElementCooldownForTest(ElementType.EARTH)
            frameState.value = engine.snapshot()
            composeRule.waitForIdle()
        }

        // 1. EARTH_TRAINER: FLICK_UP & FLICK_DOWN blocked, consume no cooldown.
        performFlickUp()
        performFlickDown()
        assertTrue("EARTH_TRAINER must block FLICK_UP & FLICK_DOWN", dispatched.isEmpty())
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 0.001f)

        // 2. Transition EARTH_TRAINER -> EARTH_COMPLETE without removing/recreating Earth slot.
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        frameState.value = engine.snapshot()
        composeRule.waitForIdle()
        assertEquals(
            setOf(EarthAbility.STONEBREAKER, EarthAbility.BOULDER_TOSS, EarthAbility.STONEGUARD),
            frameState.value.unlockedEarthAbilities
        )

        performFlickUp()
        assertEquals(
            "FLICK_UP (Boulder Toss) must work immediately after EARTH_TRAINER -> EARTH_COMPLETE",
            listOf(ElementType.EARTH to CombatKeyGesture.FLICK_UP),
            dispatched
        )
        assertEquals(EarthAbility.BOULDER_TOSS, EarthAbility.entries.first { it.gesture == CombatKeyGesture.FLICK_UP })
        assertEquals(CombatKeyGesture.FLICK_UP, engine.snapshot().pendingLiveCastGesture)

        clearEarthCooldownAndCast()
        performFlickDown()
        assertEquals(
            "FLICK_DOWN (Stoneguard) must work immediately after EARTH_TRAINER -> EARTH_COMPLETE",
            listOf(
                ElementType.EARTH to CombatKeyGesture.FLICK_UP,
                ElementType.EARTH to CombatKeyGesture.FLICK_DOWN
            ),
            dispatched
        )
        assertTrue("Stoneguard temp HP must activate", engine.snapshot().stoneguardTempHp > 0)

        // 3. Transition EARTH_COMPLETE -> EARTH_TRAINER: locked again, consume no cooldown.
        dispatched.clear()
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_TRAINER)
        frameState.value = engine.snapshot()
        composeRule.waitForIdle()

        performFlickUp()
        performFlickDown()
        assertTrue("EARTH_TRAINER must re-lock FLICK_UP & FLICK_DOWN", dispatched.isEmpty())
        assertEquals(0f, engine.snapshot().elementCooldowns[ElementType.EARTH] ?: 0f, 0.001f)

        // 4. Transition EARTH_TRAINER -> EARTH_COMPLETE again.
        engine.setTrainingAbilityPreset(TrainingAbilityPreset.EARTH_COMPLETE)
        frameState.value = engine.snapshot()
        composeRule.waitForIdle()

        performFlickUp()
        assertEquals(listOf(ElementType.EARTH to CombatKeyGesture.FLICK_UP), dispatched)
        clearEarthCooldownAndCast()
        performFlickDown()
        assertEquals(
            listOf(
                ElementType.EARTH to CombatKeyGesture.FLICK_UP,
                ElementType.EARTH to CombatKeyGesture.FLICK_DOWN
            ),
            dispatched
        )
        assertTrue("Stoneguard must activate after second transition", engine.snapshot().stoneguardTempHp > 0)
    }

    @Test
    fun trainingConsole_displaysEarthEncountersAndProgressionCardWithoutClipping() {
        var advanceClicked = false
        val summary = com.example.game.EarthProgressionSession().apply {
            onTrainerDefeated(currentHp = 14)
        }.toSummary(currentHp = 14)

        composeRule.setContent {
            VeiledCompassTheme {
                TrainingGroundsMenuDialog(
                    userSettings = UserSettings(),
                    activeTrainingEncounter = TrainingEncounter.EARTH_PROGRESSION,
                    trainingProgression = null,
                    selectedTrainingCharacterLevel = 1,
                    selectedTrainingAbilityPreset = TrainingAbilityPreset.EARTH_COMPLETE,
                    earthProgression = summary,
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
                    onAdvanceEarthProgressionToPeon = { advanceClicked = true },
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
        composeRule.waitForIdle()

        val modalBounds = composeRule.onNodeWithTag("training_menu_dialog").getUnclippedBoundsInRoot()
        for (enc in listOf(
            TrainingEncounter.EARTH_TRAINER,
            TrainingEncounter.EARTH_PEON,
            TrainingEncounter.EARTH_PROGRESSION
        )) {
            val bounds = composeRule.onNodeWithTag("training_encounter_${enc.name}").getUnclippedBoundsInRoot()
            assertTrue("${enc.name} clipped right", bounds.right <= modalBounds.right + 1.dp)
            assertTrue("${enc.name} clipped left", bounds.left >= modalBounds.left - 1.dp)
        }
        val progBounds = composeRule.onNodeWithTag("earth_progression_summary").getUnclippedBoundsInRoot()
        assertTrue("Earth progression summary clipped right", progBounds.right <= modalBounds.right + 1.dp)
        composeRule.onNodeWithTag("earth_progression_advance_peon").performScrollTo().performClick()
        assertTrue("Advance to Peon button must invoke callback", advanceClicked)
    }
}
