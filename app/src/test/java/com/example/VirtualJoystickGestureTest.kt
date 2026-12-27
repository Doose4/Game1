package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.data.CampaignSave
import com.example.game.CombatLoadout
import com.example.game.DebugTrainingRoom
import com.example.game.GameEngine
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.NeutralAbility
import com.example.ui.GameHud
import com.example.ui.theme.VeiledCompassTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class VirtualJoystickGestureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun trainingFrame() = GameEngine(
        initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name, aetherShards = 42),
        initialDebugTrainingRoomEnabled = true
    ).let { engine ->
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(100) {
            engine.tick(0.04f)
            if (engine.snapshot().zone.id == DebugTrainingRoom.ZONE_ID) {
                engine.setMoveInput(Vec2.Zero)
                return@repeat
            }
        }
        engine.snapshot()
    }

    @Test
    fun touchOffCenter_movesImmediatelyWithoutDrag_andCenterDeadzoneStaysZero() {
        val events = mutableListOf<Vec2>()
        val frame = trainingFrame()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { events.add(it) },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { true }
                )
            }
        }

        val joystick = composeRule.onNodeWithTag("virtual_joystick")
        joystick.performTouchInput {
            down(center + Offset(width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        val rightVec = events.last()
        assertTrue("Expected positive X movement without drag, got $rightVec", rightVec.x > 0.5f)
        assertTrue("Expected near-zero Y movement, got $rightVec", abs(rightVec.y) < 0.05f)

        joystick.performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        // Center deadzone (< 0.12f of max radius) emits zero.
        joystick.performTouchInput {
            down(center + Offset(width * 0.02f, 0f))
        }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        joystick.performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())
    }

    @Test
    fun releaseAndImmediateRetouch_andRapidRepeatedGestures_reacquireImmediately() {
        val events = mutableListOf<Vec2>()
        val frame = trainingFrame()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { events.add(it) },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { true }
                )
            }
        }

        val joystick = composeRule.onNodeWithTag("virtual_joystick")
        val directions = listOf(
            Offset(1f, 0f) to { v: Vec2 -> v.x > 0.5f },
            Offset(-1f, 0f) to { v: Vec2 -> v.x < -0.5f },
            Offset(0f, -1f) to { v: Vec2 -> v.y < -0.5f },
            Offset(0f, 1f) to { v: Vec2 -> v.y > 0.5f }
        )

        // Rapid lift + immediate retouch across 12 back-to-back gestures.
        repeat(12) { idx ->
            val (dir, predicate) = directions[idx % directions.size]
            joystick.performTouchInput {
                val target = center + Offset(dir.x * width * 0.35f, dir.y * height * 0.35f)
                down(pointerId = idx, position = target)
                up(pointerId = idx)
            }
            composeRule.waitForIdle()
            val nonZero = events.lastOrNull { it != Vec2.Zero }
            assertTrue("Gesture $idx failed to emit expected direction, last=$nonZero", nonZero != null && predicate(nonZero))
            assertEquals("Gesture $idx did not zero on release", Vec2.Zero, events.last())
            events.clear()
        }
    }

    @Test
    fun directionReversal_andCancel_andReacquire_workCleanly() {
        val events = mutableListOf<Vec2>()
        val frame = trainingFrame()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { events.add(it) },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { true }
                )
            }
        }

        val joystick = composeRule.onNodeWithTag("virtual_joystick")
        joystick.performTouchInput {
            down(pointerId = 1, position = center + Offset(-width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected left vector, got ${events.last()}", events.last().x < -0.5f)

        // Reverse directly to the right during the same held gesture.
        joystick.performTouchInput {
            moveTo(pointerId = 1, position = center + Offset(width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected right vector after reversal, got ${events.last()}", events.last().x > 0.5f)

        // Cancel gesture must immediately reset movement to zero.
        joystick.performTouchInput {
            cancel()
        }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        // Next touch must immediately reacquire cleanly.
        joystick.performTouchInput {
            down(pointerId = 2, position = center + Offset(0f, -height * 0.35f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected up vector after cancel recovery, got ${events.last()}", events.last().y < -0.5f)

        joystick.performTouchInput { up(pointerId = 2) }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())
    }

    @Test
    fun multiPointer_moveWhileCasting_andReacquireWhileAttackPointerStaysDown() {
        val moveEvents = mutableListOf<Vec2>()
        val casts = mutableListOf<NeutralAbility>()
        val frame = trainingFrame()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { moveEvents.add(it) },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { ability ->
                        casts.add(ability)
                        true
                    }
                )
            }
        }

        val joystickBounds = composeRule.onNodeWithTag("virtual_joystick").getUnclippedBoundsInRoot()
        val neutralBounds = composeRule.onNodeWithTag("element_flick_NEUTRAL").getUnclippedBoundsInRoot()
        val rootDensity = composeRule.density

        val joyCenter = with(rootDensity) {
            Offset(
                ((joystickBounds.left + joystickBounds.right) / 2f).toPx(),
                ((joystickBounds.top + joystickBounds.bottom) / 2f).toPx()
            )
        }
        val joyOffsetPx = with(rootDensity) { 42.dp.toPx() }
        val neutralCenter = with(rootDensity) {
            Offset(
                ((neutralBounds.left + neutralBounds.right) / 2f).toPx(),
                ((neutralBounds.top + neutralBounds.bottom) / 2f).toPx()
            )
        }

        val rootNode = composeRule.onNodeWithTag("virtual_joystick")
        // Send multi-touch in root coordinates via the neutral node or root view; here use two independent node injections:
        // Wait: inject on the first node using root-relative coordinates by translating via unclipped bounds.
        val joyLocalRight = Offset(joyCenter.x - with(rootDensity) { joystickBounds.left.toPx() } + joyOffsetPx,
            joyCenter.y - with(rootDensity) { joystickBounds.top.toPx() })
        val joyLocalLeft = Offset(joyCenter.x - with(rootDensity) { joystickBounds.left.toPx() } - joyOffsetPx,
            joyCenter.y - with(rootDensity) { joystickBounds.top.toPx() })
        val neutralInJoyCoords = Offset(
            neutralCenter.x - with(rootDensity) { joystickBounds.left.toPx() },
            neutralCenter.y - with(rootDensity) { joystickBounds.top.toPx() }
        )

        // Hold movement right (pointer 0), press & hold Neutral attack (pointer 1),
        // release movement and IMMEDIATELY reacquire left (pointer 2) WHILE attack pointer 1 stays down,
        // then release attack (pointer 1) and verify Strike fired while movement stayed active!
        rootNode.performTouchInput {
            down(pointerId = 0, position = joyLocalRight)
            advanceEventTime(16L)
            down(pointerId = 1, position = neutralInJoyCoords)
        }
        composeRule.waitForIdle()
        assertTrue("Expected right movement while attack held, got ${moveEvents.last()}", moveEvents.last().x > 0.5f)
        assertTrue("Attack should not trigger before release", casts.isEmpty())

        rootNode.performTouchInput {
            up(pointerId = 0)
            advanceEventTime(16L)
            down(pointerId = 2, position = joyLocalLeft)
        }
        composeRule.waitForIdle()
        assertTrue(
            "Expected immediate left reacquisition while attack pointer remains down, got ${moveEvents.last()}",
            moveEvents.last().x < -0.5f
        )

        rootNode.performTouchInput {
            up(pointerId = 1)
        }
        composeRule.waitForIdle()
        assertEquals(listOf(NeutralAbility.STRIKE), casts)
        assertTrue("Movement should stay active left after attack release, got ${moveEvents.last()}", moveEvents.last().x < -0.5f)

        rootNode.performTouchInput {
            up(pointerId = 2)
        }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, moveEvents.last())
    }

    @Test
    fun disablingInput_clearsMovementAndIgnoresTouches_reenablingAllowsFreshTouch() {
        val inputEnabled = mutableStateOf(true)
        val events = mutableListOf<Vec2>()
        val frame = trainingFrame()
        composeRule.setContent {
            VeiledCompassTheme {
                GameHud(
                    frame = frame,
                    save = CampaignSave(),
                    onMoveInput = { events.add(it) },
                    onSelectElement = {},
                    onCastSpell = { _, _ -> },
                    onInteract = {},
                    onOpenMenu = {},
                    combatLoadout = CombatLoadout.initial(),
                    neutralGesturePreviewEnabled = true,
                    onNeutralAbilityActivate = { true },
                    inputEnabled = inputEnabled.value
                )
            }
        }

        val joystick = composeRule.onNodeWithTag("virtual_joystick")
        joystick.performTouchInput {
            down(pointerId = 10, position = center + Offset(width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected positive X movement before modal, got ${events.last()}", events.last().x > 0.5f)

        // Open modal -> disables joystick input and must immediately clear movement to zero.
        composeRule.runOnIdle { inputEnabled.value = false }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        // Releasing held pointer while disabled and touching while disabled must stay zero.
        joystick.performTouchInput {
            up(pointerId = 10)
            advanceEventTime(16L)
            down(pointerId = 11, position = center + Offset(width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        joystick.performTouchInput { up(pointerId = 11) }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())

        // Close modal -> fresh touch must immediately move again.
        composeRule.runOnIdle { inputEnabled.value = true }
        composeRule.waitForIdle()
        joystick.performTouchInput {
            down(pointerId = 12, position = center + Offset(-width * 0.35f, 0f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected left movement after re-enabling, got ${events.last()}", events.last().x < -0.5f)

        joystick.performTouchInput { up(pointerId = 12) }
        composeRule.waitForIdle()
        assertEquals(Vec2.Zero, events.last())
    }
}
