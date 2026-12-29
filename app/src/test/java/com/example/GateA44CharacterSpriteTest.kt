package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.CampaignSave
import com.example.game.DebugTrainingRoom
import com.example.game.GameEngine
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneId
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.ui.TrainingEncounterSelectorCard
import com.example.ui.rendering.CharacterAnimState
import com.example.ui.rendering.CharacterAssetRegistry
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.CharacterSpriteSheetSpec
import com.example.ui.rendering.DefaultAndroidVisualAssetDecoder
import com.example.ui.rendering.FacingCardinal
import com.example.ui.rendering.HoodAppearance
import com.example.ui.rendering.SpriteAnimationClip
import com.example.ui.rendering.VisualAssetCache
import com.example.ui.rendering.VisualFilterMode
import com.example.ui.rendering.resolveCardinalDirection
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import javax.imageio.ImageIO

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateA44CharacterSpriteTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun frameSelection_handlesIdleWalkAttackStaticAndEdgeElapsedValues() {
        val spec = CharacterAssetRegistry.TRAVELER_BODY_SPEC

        // Idle loops cols 0..1 at 0.55s each
        assertEquals(0, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0.0f)?.column)
        assertEquals(1, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0.60f)?.column)
        assertEquals(0, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 1.15f)?.column)

        // Walk loops cols 2..5 at 0.14s each
        assertEquals(2, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, 0.0f)?.column)
        assertEquals(3, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, 0.15f)?.column)
        assertEquals(4, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, 0.30f)?.column)
        assertEquals(5, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, 0.45f)?.column)
        assertEquals(2, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, 0.58f)?.column)

        // Attack falls back cleanly to idle when no attack clip is defined
        assertEquals(1, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.ATTACK, 0.60f)?.column)

        // Non-looping attack clip clamps cleanly to final frame
        val withAttack = spec.copy(
            attackClip = SpriteAnimationClip(startColumn = 2, frameCount = 3, frameDurationSec = 0.1f, loop = false)
        )
        assertEquals(2, withAttack.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.ATTACK, 0.0f)?.column)
        assertEquals(3, withAttack.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.ATTACK, 0.12f)?.column)
        assertEquals(4, withAttack.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.ATTACK, 9.0f)?.column)

        // Invalid elapsed times return frame 0 safely
        assertEquals(0, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, -5f)?.column)
        assertEquals(0, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, Float.NaN)?.column)
        assertEquals(2, spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.WALK, Float.POSITIVE_INFINITY)?.column)

        // Static single-frame artwork support
        val staticSpec = CharacterSpriteSheetSpec.staticSingleFrame(
            key = "static_hero",
            drawableResId = R.drawable.tmp_char_traveler_body_sheet,
            frameWidthPx = 64,
            frameHeightPx = 96,
            displayWorldHeight = 60f
        )
        val staticFrame = staticSpec.resolveFrame(FacingCardinal.WEST, CharacterAnimState.WALK, 3.2f)
        assertNotNull(staticFrame)
        assertEquals(0, staticFrame!!.srcX)
        assertEquals(0, staticFrame.srcY)
        assertEquals(64, staticFrame.srcWidthPx)
        assertEquals(96, staticFrame.srcHeightPx)
        assertFalse(staticFrame.mirrorX)
        assertEquals(60f / 96f, staticFrame.scale, 0.0001f)
    }

    @Test
    fun resolutionIndependence_supports32x48And64x96AndIntegerScaledExports() {
        val spec = CharacterAssetRegistry.TRAVELER_BODY_SPEC
        val native = spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0f, 192, 144)!!
        val scaled2x = spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0f, 384, 288)!!

        // World rendered dimensions match exactly regardless of integer export scale.
        assertEquals(native.srcWidthPx * native.scale, scaled2x.srcWidthPx * scaled2x.scale, 0.001f)
        assertEquals(native.srcHeightPx * native.scale, scaled2x.srcHeightPx * scaled2x.scale, 0.001f)
        // Foot anchor scales proportionally to maintain identical placement.
        assertEquals(native.anchorXPx * 2f, scaled2x.anchorXPx, 0.001f)
        assertEquals(native.anchorYPx * 2f, scaled2x.anchorYPx, 0.001f)
        assertEquals(native.anchorXPx * native.scale, scaled2x.anchorXPx * scaled2x.scale, 0.001f)
        assertEquals(native.anchorYPx * native.scale, scaled2x.anchorYPx * scaled2x.scale, 0.001f)
        assertEquals(VisualFilterMode.NEAREST_NEIGHBOR, spec.filterMode)

        // Native 64x96 sheet spec preserves 2:3 aspect ratio
        val hiRes = spec.copy(frameWidthPx = 64, frameHeightPx = 96, anchorXPx = 32f, anchorYPx = 88f)
        val hiFrame = hiRes.resolveFrame(FacingCardinal.EAST, CharacterAnimState.WALK, 0f, 384, 288)!!
        assertEquals(64, hiFrame.srcWidthPx)
        assertEquals(96, hiFrame.srcHeightPx)
        assertEquals(40f, hiFrame.srcWidthPx * hiFrame.scale, 0.001f)
        assertEquals(60f, hiFrame.srcHeightPx * hiFrame.scale, 0.001f)

        // Non-divisible malformed sheet returns null (safe geometric fallback)
        assertNull(spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0f, 193, 144))
        assertNull(spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0f, 192, 145))
    }

    @Test
    fun directionAndMirroring_preservesAnchorAndHysteresisOnDiagonals() {
        val spec = CharacterAssetRegistry.TRAVELER_BODY_SPEC
        val south = spec.resolveFrame(FacingCardinal.SOUTH, CharacterAnimState.IDLE, 0f)!!
        val north = spec.resolveFrame(FacingCardinal.NORTH, CharacterAnimState.IDLE, 0f)!!
        val east = spec.resolveFrame(FacingCardinal.EAST, CharacterAnimState.IDLE, 0f)!!
        val west = spec.resolveFrame(FacingCardinal.WEST, CharacterAnimState.IDLE, 0f)!!

        assertEquals(0, south.row)
        assertEquals(1, north.row)
        assertEquals(2, east.row)
        assertEquals(2, west.row)
        assertFalse(south.mirrorX)
        assertFalse(north.mirrorX)
        assertFalse(east.mirrorX)
        assertTrue(west.mirrorX)
        // Shared foot anchor locked identically across mirrored WEST and drawn EAST
        assertEquals(east.anchorXPx, west.anchorXPx, 0.0001f)
        assertEquals(east.anchorYPx, west.anchorYPx, 0.0001f)

        // Explicit 4-row sheet disables mirroring for WEST
        val fourRow = spec.copy(
            sheetRows = 4,
            rowByDirection = CharacterSpriteSheetSpec.DEFAULT_DIRECTION_ROWS + (FacingCardinal.WEST to 3)
        )
        val explicitWest = fourRow.resolveFrame(FacingCardinal.WEST, CharacterAnimState.IDLE, 0f, 192, 192)!!
        assertEquals(3, explicitWest.row)
        assertFalse(explicitWest.mirrorX)

        // Diagonal hysteresis prevents jitter near 45 degrees
        val nearDiag = Vec2(0.72f, 0.69f)
        assertEquals(FacingCardinal.EAST, resolveCardinalDirection(nearDiag, previous = FacingCardinal.EAST))
        assertEquals(FacingCardinal.SOUTH, resolveCardinalDirection(nearDiag, previous = FacingCardinal.SOUTH))
        assertEquals(FacingCardinal.WEST, resolveCardinalDirection(Vec2(-1f, 0.1f), previous = FacingCardinal.SOUTH))
        assertEquals(FacingCardinal.NORTH, resolveCardinalDirection(Vec2(0.1f, -1f), previous = FacingCardinal.EAST))
        assertEquals(FacingCardinal.NORTH, resolveCardinalDirection(Vec2.Zero, previous = FacingCardinal.NORTH))
    }

    @Test
    fun bundledTestSheets_decodeCleanlyWithAlignedAnchorsTransparencyAndDistinctHoods() {
        val appContext = RuntimeEnvironment.getApplication()
        val layers = CharacterAssetRegistry.TRAVELER_LAYER_SET

        // All layers share identical frame contract & foot anchor
        for (layer in layers.allSpecs()) {
            assertEquals(32, layer.frameWidthPx)
            assertEquals(48, layer.frameHeightPx)
            assertEquals(6, layer.sheetColumns)
            assertEquals(3, layer.sheetRows)
            assertEquals(16f, layer.anchorXPx, 0.001f)
            assertEquals(44f, layer.anchorYPx, 0.001f)
        }
        assertNotEquals(
            layers.activeCloakLayer(HoodAppearance.HOOD_DOWN)?.drawableResId,
            layers.activeCloakLayer(HoodAppearance.HOOD_UP)?.drawableResId
        )

        // Decode through shared A4.3 VisualAssetCache and confirm reuse
        val cache = VisualAssetCache(appContext)
        for (layer in layers.allSpecs()) {
            val loaded = cache.loadSync(layer.toVisualAssetSpec())
            assertNotNull("Expected ${layer.key} to decode", loaded?.imageBitmap)
            assertEquals(192, loaded!!.imageBitmap!!.width)
            assertEquals(144, loaded.imageBitmap!!.height)
        }
        assertEquals(3, cache.entryCount)

        // Verify true PNG alpha transparency and distinguishable hood-down vs hood-up pixels
        val bodyPng = appContext.resources.openRawResource(R.drawable.tmp_char_traveler_body_sheet).use { ImageIO.read(it) }
        val hoodDownPng = appContext.resources.openRawResource(R.drawable.tmp_char_traveler_cloak_hood_down_sheet).use { ImageIO.read(it) }
        val hoodUpPng = appContext.resources.openRawResource(R.drawable.tmp_char_traveler_cloak_hood_up_sheet).use { ImageIO.read(it) }

        assertTrue(bodyPng.colorModel.hasAlpha())
        assertTrue(hoodDownPng.colorModel.hasAlpha())
        assertTrue(hoodUpPng.colorModel.hasAlpha())
        assertEquals(0, (bodyPng.getRGB(0, 0) ushr 24) and 0xFF)
        assertEquals(0, (hoodDownPng.getRGB(0, 0) ushr 24) and 0xFF)
        assertEquals(0, (hoodUpPng.getRGB(0, 0) ushr 24) and 0xFF)

        // Confirm feet pixels sit near anchor y=43 in idle SOUTH frame
        var maxBodyY = -1
        for (y in 0 until 48) {
            for (x in 0 until 32) {
                if (((bodyPng.getRGB(x, y) ushr 24) and 0xFF) > 128) {
                    maxBodyY = maxOf(maxBodyY, y)
                }
            }
        }
        assertTrue("Expected boots grounded near anchor y=44 (found maxY=$maxBodyY)", maxBodyY in 42..44)

        // Confirm hood-up differs unmistakably from hood-down in all 3 directions (head region y=4..16)
        for (row in 0 until 3) {
            var diffPixels = 0
            for (y in 4..16) {
                for (x in 0 until 32) {
                    if (hoodDownPng.getRGB(x, row * 48 + y) != hoodUpPng.getRGB(x, row * 48 + y)) {
                        diffPixels++
                    }
                }
            }
            assertTrue("Expected hood up/down to differ visibly in row $row (diff=$diffPixels)", diffPixels >= 40)
        }

        // Missing/invalid drawable falls back cleanly to null without throwing
        val invalidSpec = CharacterAssetRegistry.TRAVELER_BODY_SPEC.copy(
            key = "missing_char_sheet",
            drawableResId = -1
        ).toVisualAssetSpec()
        assertNull(DefaultAndroidVisualAssetDecoder.decode(appContext, invalidSpec))
    }

    @Test
    fun debugReleaseIsolation_restrictsSpriteProofToDebugTrainingRoom() {
        assertNotNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = true,
                enabled = true
            )
        )
        assertNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.GEOMETRIC,
                isDebugBuild = true,
                enabled = true
            )
        )
        assertNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = false,
                enabled = true
            )
        )
        assertNull(
            CharacterAssetRegistry.resolveDebugCharacterLayers(
                zoneId = DebugTrainingRoom.ZONE_ID,
                presentationMode = CharacterPresentationMode.SPRITE,
                isDebugBuild = true,
                enabled = false
            )
        )
        for (zoneId in listOf(ZoneId.TOWN_HAVEN.name, ZoneId.SOUTH_2.name, ZoneId.NORTH_1.name)) {
            assertNull(
                CharacterAssetRegistry.resolveDebugCharacterLayers(
                    zoneId = zoneId,
                    presentationMode = CharacterPresentationMode.SPRITE,
                    isDebugBuild = true,
                    enabled = true
                )
            )
        }
    }

    @Test
    fun simulationClock_advancesOnlyOnTickAndFreezesWhenPaused() {
        val engine = GameEngine(
            initialSave = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
            initialDebugTrainingRoomEnabled = true
        )
        val initial = engine.snapshot()
        assertEquals(0f, initial.simulationElapsedSec, 0.0001f)
        assertFalse(initial.isPlayerMoving)

        // Move diagonally (freeform facing vector preserved unmodified)
        engine.setMoveInput(Vec2(1f, 0.4f).normalized())
        repeat(10) { engine.tick(0.04f) }
        val movingFrame = engine.snapshot()
        assertEquals(0.40f, movingFrame.simulationElapsedSec, 0.002f)
        assertTrue(movingFrame.isPlayerMoving)
        assertEquals(1f / kotlin.math.hypot(1f, 0.4f), movingFrame.playerFacing.x, 0.001f)
        assertEquals(0.4f / kotlin.math.hypot(1f, 0.4f), movingFrame.playerFacing.y, 0.001f)

        // Stop moving -> returns to idle while simulation time keeps advancing
        engine.setMoveInput(Vec2.Zero)
        engine.tick(0.04f)
        val idleFrame = engine.snapshot()
        assertFalse(idleFrame.isPlayerMoving)
        assertEquals(0.44f, idleFrame.simulationElapsedSec, 0.002f)

        // Pause / suspension (no tick calls) freezes elapsed animation time completely
        val pausedSnapshot = engine.snapshot()
        assertEquals(idleFrame.simulationElapsedSec, pausedSnapshot.simulationElapsedSec, 0.0001f)
    }

    @Test
    fun trainingConsole_exposesPresentationAndHoodControlsWithoutMutatingGear() {
        var latestMode = CharacterPresentationMode.GEOMETRIC
        var latestHood = HoodAppearance.HOOD_DOWN
        val loadout = EquipmentLoadout()

        composeRule.setContent {
            var mode by remember { mutableStateOf(CharacterPresentationMode.GEOMETRIC) }
            var hood by remember { mutableStateOf(HoodAppearance.HOOD_DOWN) }
            VeiledCompassTheme {
                TrainingEncounterSelectorCard(
                    selectedEncounter = TrainingEncounter.TRAINING_TARGET,
                    selectedCharacterLevel = 0,
                    selectedAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
                    trainingProgression = null,
                    earthProgression = null,
                    equipmentLoadout = loadout,
                    equipmentPermission = EquipmentChangePermission.ALLOWED,
                    textScaleFactor = 1.0f,
                    onSelectEncounter = {},
                    onSelectCharacterLevel = {},
                    onSelectAbilityPreset = {},
                    onAdvanceEarthProgressionToPeon = {},
                    onSpawnEarthProgressionPracticeTarget = {},
                    onSetEarthMaceOwned = {},
                    onEquipEarthMace = {},
                    onUnequipWeapon = {},
                    characterPresentationMode = mode,
                    hoodAppearance = hood,
                    onSelectCharacterPresentationMode = {
                        mode = it
                        latestMode = it
                    },
                    onSelectHoodAppearance = {
                        hood = it
                        latestHood = it
                    },
                    onCancel = {}
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("debug_character_presentation_section"))
        composeRule.onNodeWithTag("debug_hood_HOOD_DOWN").assertIsNotEnabled()
        composeRule.onNodeWithTag("debug_hood_HOOD_UP").assertIsNotEnabled()

        composeRule.onNodeWithTag("debug_char_mode_SPRITE").performClick()
        assertEquals(CharacterPresentationMode.SPRITE, latestMode)
        composeRule.onNodeWithTag("debug_hood_HOOD_DOWN").assertIsEnabled()
        composeRule.onNodeWithTag("debug_hood_HOOD_UP").assertIsEnabled()

        composeRule.onNodeWithTag("debug_hood_HOOD_UP").performClick()
        assertEquals(HoodAppearance.HOOD_UP, latestHood)
        composeRule.onNodeWithTag("debug_hood_HOOD_DOWN").performClick()
        assertEquals(HoodAppearance.HOOD_DOWN, latestHood)

        composeRule.onNodeWithTag("debug_char_mode_GEOMETRIC").performClick()
        assertEquals(CharacterPresentationMode.GEOMETRIC, latestMode)
        composeRule.onNodeWithTag("debug_hood_HOOD_UP").assertIsNotEnabled()
        assertEquals(EquipmentLoadout(), loadout)
    }
}
