package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import com.example.data.CampaignSave
import com.example.game.CombatLoadout
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.GameEngine
import com.example.game.GameWorldFrame
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.NeutralAbility
import com.example.ui.CombatPadPreset
import com.example.ui.GameHud
import com.example.ui.isDebugTrainingRoomEnabled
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
@Config(sdk = [36])
class NeutralLiveCombatHudTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun liveTrainingFrame(
        cooldownSec: Float = 0f,
        composureSec: Float = 0f
    ): GameWorldFrame {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(100) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return@repeat
            }
        }
        val base = engine.snapshot()
        return base.copy(
            elementCooldowns = if (cooldownSec > 0f) mapOf(ElementType.NEUTRAL to cooldownSec) else emptyMap(),
            elementCooldownMax = if (cooldownSec > 0f) mapOf(ElementType.NEUTRAL to 1.5f) else emptyMap(),
            composureRemainingSec = composureSec
        )
    }

    @Test
    fun liveTrainingHud_dispatchesAllThreeGesturesWithoutPreviewLabel() {
        val activated = mutableListOf<NeutralAbility>()
        val frame = liveTrainingFrame()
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
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { ability ->
                        activated += ability
                        true
                    }
                )
            }
        }

        // TAP -> Strike
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        composeRule.onNodeWithTag("neutral_live_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("✓ Strike").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("neutral_preview_confirmation").fetchSemanticsNodes().isEmpty())

        // FLICK_UP -> Slingshot
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 120f)
        }
        composeRule.onNodeWithText("✓ Slingshot").assertIsDisplayed()

        // FLICK_DOWN -> Composure
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 120f)
        }
        composeRule.onNodeWithText("✓ Composure").assertIsDisplayed()

        assertEquals(
            listOf(NeutralAbility.STRIKE, NeutralAbility.SLINGSHOT, NeutralAbility.COMPOSURE),
            activated
        )
    }

    @Test
    fun liveTrainingHud_cancelledGestureAndCooldownInputDoNotActivateOrShowConfirmation() {
        val activated = mutableListOf<NeutralAbility>()
        val readyFrame = liveTrainingFrame(cooldownSec = 0f)
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = readyFrame,
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { ability ->
                        activated += ability
                        true
                    }
                )
            }
        }

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, -90f))
            cancel()
        }
        assertTrue(activated.isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("neutral_live_confirmation").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun liveTrainingHud_showsCooldownCountdownAndBlocksActivationDuringCooldown() {
        val activated = mutableListOf<NeutralAbility>()
        val coolingFrame = liveTrainingFrame(cooldownSec = 1.2f, composureSec = 3.4f)
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = coolingFrame,
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { ability ->
                        activated += ability
                        true
                    }
                )
            }
        }

        composeRule.onNodeWithText("1.2").assertIsDisplayed()
        composeRule.onNodeWithTag("composure_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("4").assertIsDisplayed()
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        assertTrue(activated.isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("neutral_live_confirmation").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun outsideTrainingRoom_retainsPreviewBehaviorAndReleaseGuard() {
        val townEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        val townFrame = townEngine.snapshot()
        assertFalse(townFrame.isLiveNeutralCombatActive)

        var liveCalls = 0
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = townFrame,
                    save = CampaignSave(),
                    onMoveInput = {},
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = {
                        liveCalls++
                        true
                    }
                )
            }
        }

        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput { click() }
        assertEquals(0, liveCalls)
        composeRule.onNodeWithTag("neutral_preview_confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("Preview").assertIsDisplayed()

        // Release guard check.
        assertEquals(
            CombatPadPreset.LEGACY_CAMPAIGN,
            resolveActiveCombatPadPreset(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, isDebug = false)
        )
        assertFalse(isDebugTrainingRoomEnabled(CombatPadPreset.NEUTRAL_COMBAT_PREVIEW, isDebug = false))
    }
}
