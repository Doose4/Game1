package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.game.FrameTimingSnapshot
import com.example.game.TrainingEncounter
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentSlot
import com.example.ui.TrainingGroundsMenuDialog
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.VisualCacheStats
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA3EquipmentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun trainingConsoleEquipmentControls_grantEquipUnequipAndBlockedState_standardAndLargeScale() {
        var loadout by mutableStateOf(EquipmentLoadout())
        var permission by mutableStateOf(EquipmentChangePermission.ALLOWED)
        var textScale by mutableStateOf(HudTextScale.STANDARD)

        composeRule.setContent {
            VeiledCompassTheme {
                TrainingGroundsMenuDialog(
                    userSettings = UserSettings(textScale = textScale),
                    activeTrainingEncounter = TrainingEncounter.TRAINING_TARGET,
                    trainingProgression = null,
                    selectedTrainingCharacterLevel = 1,
                    selectedTrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    earthProgression = null,
                    debugProgressionSnapshot = null,
                    frameTimingSnapshot = FrameTimingSnapshot(),
                    visualCacheStats = VisualCacheStats(),
                    equipmentLoadout = loadout,
                    equipmentPermission = permission,
                    debugCharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
                    debugHoodAppearance = HoodAppearance.HOOD_DOWN,
                    onSelectTrainingEncounter = {},
                    onSelectTrainingCharacterLevel = {},
                    onSelectTrainingAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = { owned ->
                        loadout = loadout.withOwned(DebugEquipmentCatalog.EARTH_MACE_ID, owned)
                    },
                    onEquipEarthMace = {
                        if (permission.allowed && loadout.isOwned(DebugEquipmentCatalog.EARTH_MACE_ID)) {
                            loadout = loadout.withEquipped(DebugEquipmentCatalog.EARTH_MACE)
                        }
                    },
                    onUnequipWeapon = {
                        if (permission.allowed) {
                            loadout = loadout.withoutSlot(EquipmentSlot.WEAPON)
                        }
                    },
                    onSelectDebugCharacterPresentationMode = {},
                    onSelectDebugHoodAppearance = {},
                    onSetFrameTimingEnabled = {},
                    onResetFrameTiming = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = { textScale = it },
                    onUpdateKitingAutoAim = {},
                    onUpdateVibrationEnabled = {},
                    onReturnToTitle = {},
                    onDismiss = {}
                )
            }
        }

        // Initial state: not owned, Equip & Remove disabled.
        composeRule.onNodeWithTag("debug_equipment_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("debug_mace_ownership_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertTrue(loadout.isOwned(DebugEquipmentCatalog.EARTH_MACE_ID))

        // Owned: Equip enabled, Remove disabled.
        composeRule.onNodeWithTag("debug_mace_equip_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertTrue(loadout.isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID))

        // Equipped: Remove enabled. Verify resolved mace preview displayed.
        composeRule.onNodeWithTag("debug_equipment_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("debug_mace_unequip_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertFalse(loadout.isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID))

        // Switch to LARGE text scale and simulate blocked hostile-room permission.
        textScale = HudTextScale.LARGE
        permission = EquipmentChangePermission(false, "Blocked: hostile enemies remain in room.")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debug_mace_equip_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("debug_equipment_permission_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Blocked: hostile enemies remain in room.").assertIsDisplayed()
    }
}
