package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.AndroidDialogueCatalogLoader
import com.example.data.AndroidEnemyCatalogLoader
import com.example.data.AndroidSpellCatalogLoader
import com.example.data.AndroidZoneCatalogLoader
import com.example.data.CampaignRepository
import com.example.data.CampaignSave
import com.example.data.UserSettings
import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.EnemyCatalog
import com.example.game.EnemyCatalogSource
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapZoneRegistry
import com.example.game.SpellCatalog
import com.example.game.SpellCatalogSource
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneCatalogSource
import com.example.game.ZoneId
import com.example.ui.GameModal
import com.example.ui.GameModalOverlay
import com.example.ui.GameViewModel
import com.example.ui.MenuTab
import com.example.ui.theme.VeiledCompassTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZoneRuntimeIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
        WorldZones.resetToFallback()
        EnemyCatalog.resetToFallback()
        SpellCatalog.resetToFallback()
    }

    @Test
    fun androidAssetLoader_loadsAll18ZonesAndMatchesBuiltins() {
        WorldZones.resetToFallback()
        val context = ApplicationProvider.getApplicationContext<Context>()

        val source = AndroidZoneCatalogLoader.initialize(context)

        assertEquals(ZoneCatalogSource.ASSET_JSON, source)
        assertEquals(ZoneCatalogSource.ASSET_JSON, WorldZones.activeSource)
        assertEquals(18, WorldZones.allZones.size)
        assertEquals(WorldZones.builtinZones, WorldZones.allZones)
        for (zoneId in ZoneId.entries) {
            val expected = WorldZones.builtinZones.first { it.id == zoneId }
            assertEquals(expected, WorldZones.get(zoneId))
        }
    }

    @Test
    fun androidAssetLoader_fallsBackSafelyWhenAssetIsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(ZoneCatalogSource.ASSET_JSON, AndroidZoneCatalogLoader.initialize(context))

        val fallbackSource = AndroidZoneCatalogLoader.initialize(
            context = context,
            assetPath = "content/missing_zones.json"
        )

        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, fallbackSource)
        assertEquals(ZoneCatalogSource.BUILTIN_FALLBACK, WorldZones.activeSource)
        assertEquals(18, WorldZones.allZones.size)
        assertEquals(WorldZones.builtinZones, WorldZones.allZones)
    }

    @Test
    fun startupInitOrder_loadsAllFourCatalogsAndDrivesTraversalAndProgression() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Exact MainActivity initialization order: Spells -> Enemies -> Zones -> Dialogue
        assertEquals(SpellCatalogSource.ASSET_JSON, AndroidSpellCatalogLoader.initialize(context))
        assertEquals(EnemyCatalogSource.ASSET_JSON, AndroidEnemyCatalogLoader.initialize(context))
        assertEquals(ZoneCatalogSource.ASSET_JSON, AndroidZoneCatalogLoader.initialize(context))
        assertEquals(DialogueCatalogSource.ASSET_JSON, AndroidDialogueCatalogLoader.initialize(context))

        // Verify Elder Maren dialogue is populated on the JSON-loaded TOWN_HAVEN
        val elderNode = WorldZones.get(ZoneId.TOWN_HAVEN).interactables.first { it.id == "npc_elder" }
        assertEquals("Elder Maren — Keeper of the Compass", elderNode.dialogueTitle)

        // 1. Walk North in TOWN_HAVEN into North exit -> transitions to NORTH_1
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))
        assertEquals(ZoneId.TOWN_HAVEN, engine.snapshot().zone.id)
        engine.setMoveInput(Vec2(0f, -1f))
        var movedToNorth: EngineEvent.ZoneChanged? = null
        for (i in 0 until 60) {
            val changed = engine.tick(0.05f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            if (changed != null) {
                movedToNorth = changed
                break
            }
        }
        assertEquals(ZoneId.NORTH_1, movedToNorth?.newZone)
        assertEquals(ZoneId.NORTH_1, engine.snapshot().zone.id)
        assertEquals("Zephyr Outskirts", engine.snapshot().zone.title)

        // 2. Warp to NORTH_4 -> Skyward Castle
        engine.warpToZone(ZoneId.NORTH_4)
        assertEquals(ZoneId.NORTH_4, engine.snapshot().zone.id)
        assertEquals("Skyward Castle", engine.snapshot().zone.title)

        // 3. Mirror Portal with 4 Sigils enters FINAL_SANCTUM, and combat defeat revives at TOWN_HAVEN
        val sanctumEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            )
        )
        assertTrue(sanctumEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.FINAL_SANCTUM, sanctumEngine.snapshot().zone.id)

        sanctumEngine.setMoveInput(Vec2(0f, 1f))
        repeat(45) { sanctumEngine.tick(0.04f) }
        sanctumEngine.setMoveInput(Vec2.Zero)

        var defeatedEvent: EngineEvent.PlayerDefeated? = null
        for (step in 0 until 950) {
            val defeated = sanctumEngine.tick(0.04f).filterIsInstance<EngineEvent.PlayerDefeated>().firstOrNull()
            if (defeated != null) {
                defeatedEvent = defeated
                break
            }
        }
        assertEquals(ZoneId.TOWN_HAVEN, defeatedEvent?.returnedToZone)
        assertEquals(ZoneId.TOWN_HAVEN, sanctumEngine.snapshot().zone.id)
    }

    @Test
    fun compassOverlayAndViewModel_resolveZoneTitlesFromActiveZoneDefinition() {
        val customZones = WorldZones.builtinZones.map { zone ->
            if (zone.id == ZoneId.TOWN_HAVEN) zone.copy(title = "Starlight Square")
            else if (zone.id == ZoneId.NORTH_1) zone.copy(title = "Breezeward Steppes")
            else zone
        }
        val customRegistry = MapZoneRegistry(customZones)
        val fakeRepo = InMemoryCampaignRepository(
            CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name)
        )
        val viewModel = GameViewModel(
            repository = fakeRepo,
            zoneRegistry = customRegistry
        )
        val store = ViewModelStore()
        store.put("zone_title_test", viewModel)

        try {
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Starlight Square", viewModel.zoneTitle(ZoneId.TOWN_HAVEN))
            assertEquals("Breezeward Steppes", viewModel.zoneTitle(ZoneId.NORTH_1))

            // Attempting fast travel to unvisited NORTH_1 uses active ZoneDefinition title
            viewModel.fastTravelTo(ZoneId.NORTH_1)
            assertEquals(
                "Explore Breezeward Steppes on foot first to attune its compass node.",
                viewModel.statusMessage.value
            )

            // Compass UI renders active ZoneDefinition titles via zoneTitleFn
            composeRule.setContent {
                VeiledCompassTheme {
                    GameModalOverlay(
                        modal = GameModal.Menu(MenuTab.COMPASS),
                        save = CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name),
                        userSettings = UserSettings(),
                        upgradeCostFn = viewModel::upgradeCostForRank,
                        onPurchaseUpgrade = {},
                        onFastTravel = {},
                        onUpdateSfxVolume = {},
                        onUpdateTextScale = {},
                        onUpdateKitingAutoAim = {},
                        onResetCampaign = {},
                        onDismiss = {},
                        zoneTitleFn = viewModel::zoneTitle
                    )
                }
            }

            composeRule.onNodeWithText("Starlight Square").assertIsDisplayed()
            composeRule.onNodeWithText("Breezeward Steppes").assertIsDisplayed()
        } finally {
            store.clear()
        }
    }

    private class InMemoryCampaignRepository(initial: CampaignSave) : CampaignRepository {
        private val flow = MutableStateFlow<CampaignSave?>(initial)

        override fun observePrimarySave(): Flow<CampaignSave?> = flow

        override suspend fun ensurePrimarySave(defaultHeroName: String): Result<CampaignSave> =
            Result.success(flow.value!!)

        override suspend fun saveProgress(save: CampaignSave): Result<Unit> {
            flow.value = save
            return Result.success(Unit)
        }

        override suspend fun saveUpgrades(save: CampaignSave): Result<Unit> = saveProgress(save)

        override suspend fun resetCampaign(heroName: String): Result<Unit> = Result.success(Unit)
    }
}
