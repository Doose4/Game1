package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.AndroidEnemyCatalogLoader
import com.example.data.CampaignSave
import com.example.data.UserSettings
import com.example.game.ElementType
import com.example.game.EnemyArchetype
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.GameEngine
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.ui.GameModal
import com.example.ui.GameModalOverlay
import com.example.ui.MenuTab
import com.example.ui.theme.VeiledCompassTheme
import org.junit.After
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
class GrimoireUnlockTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        EnemyCatalog.resetToFallback()
    }

    private fun renderGrimoire(initialSave: CampaignSave): androidx.compose.runtime.MutableState<CampaignSave> {
        val saveState = mutableStateOf(initialSave)
        composeTestRule.setContent {
            val currentSave by saveState
            VeiledCompassTheme {
                GameModalOverlay(
                    modal = GameModal.Menu(MenuTab.GRIMOIRE),
                    save = currentSave,
                    userSettings = UserSettings(),
                    upgradeCostFn = { rank -> 20 + rank * 15 },
                    onPurchaseUpgrade = {},
                    onFastTravel = {},
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = {},
                    onUpdateKitingAutoAim = {},
                    onResetCampaign = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        return saveState
    }

    @Test
    fun grimoireUnlockStatus_followsActiveEnemyCatalogOverrideInsteadOfHardcodedSpellCatalog() {
        // Override AIR mini-boss ID in active EnemyCatalog while SpellCatalog still hardcodes MINI_NORTH_AIR
        val customAirBossId = "CUSTOM_TEMPEST_HERALD"
        val modifiedEnemies = EnemyCatalog.builtinEnemies.map { spec ->
            if (spec.archetype == EnemyArchetype.MINIBOSS_GALE_HERALD) {
                spec.copy(bossId = customAirBossId)
            } else {
                spec
            }
        }
        EnemyCatalog.installLoadedEnemies(modifiedEnemies)
        assertEquals(EnemyCatalogSource.ASSET_JSON, EnemyCatalog.activeSource)

        // Legacy hardcoded boss ID ("MINI_NORTH_AIR") no longer unlocks AIR Strong spell in engine or Grimoire
        val legacyDefeatedSave = CampaignSave(defeatedBosses = listOf("MINI_NORTH_AIR"))
        assertFalse(GameEngine(legacyDefeatedSave).isStrongUnlocked(ElementType.AIR))
        val saveState = renderGrimoire(legacyDefeatedSave)

        val airStrongName = SpellCatalog.get(ElementType.AIR, SpellTier.STRONG).name
        composeTestRule.onNodeWithText("Far: Locked (Stage 2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Far: $airStrongName").assertDoesNotExist()

        // Custom boss ID from active EnemyCatalog unlocks AIR Strong spell in both engine and Grimoire
        val customDefeatedSave = CampaignSave(defeatedBosses = listOf(customAirBossId))
        assertTrue(GameEngine(customDefeatedSave).isStrongUnlocked(ElementType.AIR))
        saveState.value = customDefeatedSave
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Far: $airStrongName").assertIsDisplayed()
        composeTestRule.onNodeWithText("Far: Locked (Stage 2)").assertDoesNotExist()
    }

    @Test
    fun grimoireUnlockStatus_fallsBackToBuiltinEnemyCatalogWhenAssetFails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val customEnemies = EnemyCatalog.builtinEnemies.map { spec ->
            if (spec.archetype == EnemyArchetype.MINIBOSS_GALE_HERALD) {
                spec.copy(bossId = "CUSTOM_TEMPEST_HERALD")
            } else {
                spec
            }
        }
        EnemyCatalog.installLoadedEnemies(customEnemies)

        val fallbackSource = AndroidEnemyCatalogLoader.initialize(
            context = context,
            assetPath = "content/nonexistent_enemies.json"
        )
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, fallbackSource)
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)

        val airStrongName = SpellCatalog.get(ElementType.AIR, SpellTier.STRONG).name
        val saveWithBuiltinBoss = CampaignSave(defeatedBosses = listOf("MINI_NORTH_AIR"))
        renderGrimoire(saveWithBuiltinBoss)

        composeTestRule.onNodeWithText("Far: $airStrongName").assertIsDisplayed()
        composeTestRule.onNodeWithText("Far: Locked (Stage 2)").assertDoesNotExist()
    }

    @Test
    fun grimoireUnlockStatus_preservesAllBuiltinElementRequirementsAndNeutralBehavior() {
        EnemyCatalog.resetToFallback()
        assertEquals(EnemyCatalogSource.BUILTIN_FALLBACK, EnemyCatalog.activeSource)

        // Verify locked state for all 4 cardinal elements and unlocked state for Neutral with no bosses defeated
        val saveState = renderGrimoire(CampaignSave(defeatedBosses = emptyList()))

        for (elem in listOf(ElementType.AIR, ElementType.WATER, ElementType.FIRE, ElementType.EARTH)) {
            composeTestRule.onNodeWithText(elem.shortCode).performClick()
            composeTestRule.waitForIdle()
            val strongName = SpellCatalog.get(elem, SpellTier.STRONG).name
            composeTestRule.onNodeWithText("Far: Locked (Stage 2)").assertIsDisplayed()
            composeTestRule.onNodeWithText("Far: $strongName").assertDoesNotExist()
        }

        composeTestRule.onNodeWithText(ElementType.NEUTRAL.shortCode).performClick()
        composeTestRule.waitForIdle()
        val neutralStrongName = SpellCatalog.get(ElementType.NEUTRAL, SpellTier.STRONG).name
        composeTestRule.onNodeWithText("Far: $neutralStrongName").assertIsDisplayed()

        // Verify each cardinal mini-boss unlocks its exact element and matches GameEngine
        val allMiniBossSave = CampaignSave(
            defeatedBosses = listOf(
                "MINI_NORTH_AIR",
                "MINI_EAST_WATER",
                "MINI_WEST_FIRE",
                "MINI_SOUTH_EARTH"
            )
        )
        val engine = GameEngine(allMiniBossSave)
        saveState.value = allMiniBossSave
        composeTestRule.waitForIdle()

        for (elem in ElementType.entries) {
            assertTrue(engine.isStrongUnlocked(elem))
            composeTestRule.onNodeWithText(elem.shortCode).performClick()
            composeTestRule.waitForIdle()
            val strongName = SpellCatalog.get(elem, SpellTier.STRONG).name
            composeTestRule.onNodeWithText("Far: $strongName").assertIsDisplayed()
            composeTestRule.onNodeWithText("Far: Locked (Stage 2)").assertDoesNotExist()
        }
    }
}
