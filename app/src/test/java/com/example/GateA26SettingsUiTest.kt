package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.audio.HapticEffect
import com.example.audio.HapticPlayer
import com.example.data.CampaignSave
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import com.example.game.DebugCharacterProgressionSnapshot
import com.example.game.FrameTimingSnapshot
import com.example.ui.GameModal
import com.example.ui.GameModalOverlay
import com.example.ui.MenuTab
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
@Config(sdk = [36])
class GateA26SettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun userSettingsStore_persistsVibrationPreference() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = UserSettingsStore(context)
        assertTrue("Vibration defaults to enabled", store.load().vibrationEnabled)

        store.save(UserSettings(vibrationEnabled = false))
        assertFalse(store.load().vibrationEnabled)

        store.save(UserSettings(vibrationEnabled = true))
        assertTrue(store.load().vibrationEnabled)
    }

    @Test
    fun settingsMenu_showsVibrationToggleDebugStatsAndFrameTiming_atStandardAndLargeScale() {
        var vibration by mutableStateOf(true)
        var timingEnabled by mutableStateOf(false)
        var resets = 0
        var scale by mutableStateOf(HudTextScale.STANDARD)

        val sampleStats = DebugCharacterProgressionSnapshot(
            sourceLabel = "Earth Progression (Stage 1: Earth Trainer)",
            characterLevel = 2,
            characterTotalXpWhole = 300L,
            currentHp = 18,
            maxHp = 18,
            defenseFormatted = "21.60",
            closeAttackFormatted = "27.90",
            farAttackFormatted = "14.40",
            activeElementSummary = "Neutral active · Earth locked",
            rawTrainingSummary = "Def+2"
        )

        composeRule.setContent {
            VeiledCompassTheme {
                GameModalOverlay(
                    modal = GameModal.Menu(initialTab = MenuTab.SETTINGS),
                    save = CampaignSave(),
                    userSettings = UserSettings(
                        textScale = scale,
                        vibrationEnabled = vibration
                    ),
                    upgradeCostFn = { 20 },
                    onPurchaseUpgrade = {},
                    onFastTravel = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = { scale = it },
                    onUpdateKitingAutoAim = {},
                    onUpdateVibrationEnabled = { vibration = it },
                    onResetCampaign = {},
                    onDismiss = {},
                    debugProgressionSnapshot = sampleStats,
                    frameTimingSnapshot = FrameTimingSnapshot(
                        isEnabled = timingEnabled,
                        frameCount = 120L,
                        slowFrameCount = 2L,
                        worstFrameMs = 24.5f,
                        lastFrameMs = 8.1f
                    ),
                    onSetFrameTimingEnabled = { timingEnabled = it },
                    onResetFrameTiming = { resets++ }
                )
            }
        }

        val list = composeRule.onNode(hasScrollToNodeAction())

        list.performScrollToNode(hasTestTag("vibration_switch"))
        composeRule.onNodeWithTag("vibration_switch").assertIsDisplayed().assertIsOn()
        composeRule.onNodeWithTag("vibration_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(vibration)
        composeRule.onNodeWithTag("vibration_switch").assertIsOff()

        list.performScrollToNode(hasTestTag("debug_progression_stats_card"))
        composeRule.onNodeWithTag("debug_progression_stats_card").assertIsDisplayed()
        composeRule.onNodeWithTag("debug_raw_training_line").assertIsDisplayed()

        list.performScrollToNode(hasTestTag("debug_frame_timing_card"))
        composeRule.onNodeWithTag("debug_frame_timing_card").assertIsDisplayed()
        composeRule.onNodeWithTag("frame_timing_switch").assertIsOff().performClick()
        composeRule.waitForIdle()
        assertTrue(timingEnabled)
        list.performScrollToNode(hasTestTag("frame_timing_reset_button"))
        composeRule.onNodeWithTag("frame_timing_reset_button").performClick()
        assertEquals(1, resets)

        // Verify LARGE text scale keeps cards displayed cleanly.
        composeRule.runOnIdle { scale = HudTextScale.LARGE }
        composeRule.waitForIdle()
        list.performScrollToNode(hasTestTag("debug_progression_stats_card"))
        composeRule.onNodeWithTag("debug_progression_stats_card").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("debug_frame_timing_card"))
        composeRule.onNodeWithTag("debug_frame_timing_card").assertIsDisplayed()
    }

    @Test
    fun hapticPlayerInterface_respectsToggleCleanly() {
        val triggered = mutableListOf<HapticEffect>()
        var active = true
        val fake = object : HapticPlayer {
            override fun setEnabled(enabled: Boolean) {
                active = enabled
            }

            override fun trigger(effect: HapticEffect) {
                if (active) triggered += effect
            }
        }
        fake.trigger(HapticEffect.PLAYER_DAMAGE)
        fake.trigger(HapticEffect.BOSS_DOOR_LOCKED)
        fake.setEnabled(false)
        fake.trigger(HapticEffect.PLAYER_DAMAGE)
        assertEquals(listOf(HapticEffect.PLAYER_DAMAGE, HapticEffect.BOSS_DOOR_LOCKED), triggered)
    }
}
