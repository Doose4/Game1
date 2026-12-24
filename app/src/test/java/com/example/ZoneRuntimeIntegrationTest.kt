package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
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
import com.example.ui.buildOrderedCompassZones
import com.example.ui.resolveCompassDescription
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
            val expected = WorldZones.builtinZones.first { it.id == zoneId.name }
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
    fun androidZoneCatalogLoader_fallsBackSafelyWhenDialogueAssetIsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(ZoneCatalogSource.ASSET_JSON, AndroidZoneCatalogLoader.initialize(context))

        val fallbackSource = AndroidZoneCatalogLoader.initialize(
            context = context,
            dialogueAssetPath = "content/missing_dialogue.json"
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
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
        engine.setMoveInput(Vec2(0f, -1f))
        var movedToNorth: EngineEvent.ZoneChanged? = null
        for (i in 0 until 60) {
            val changed = engine.tick(0.05f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            if (changed != null) {
                movedToNorth = changed
                break
            }
        }
        assertEquals(ZoneId.NORTH_1.name, movedToNorth?.newZone)
        assertEquals(ZoneId.NORTH_1.name, engine.snapshot().zone.id)
        assertEquals("Zephyr Outskirts", engine.snapshot().zone.title)

        // 2. Warp to NORTH_4 -> Skyward Castle
        engine.warpToZone(ZoneId.NORTH_4)
        assertEquals(ZoneId.NORTH_4.name, engine.snapshot().zone.id)
        assertEquals("Skyward Castle", engine.snapshot().zone.title)

        // 3. Mirror Portal with 4 Sigils enters FINAL_SANCTUM, and combat defeat revives at TOWN_HAVEN
        val sanctumEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            )
        )
        assertTrue(sanctumEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.FINAL_SANCTUM.name, sanctumEngine.snapshot().zone.id)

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
        assertEquals(ZoneId.TOWN_HAVEN.name, defeatedEvent?.returnedToZone)
        assertEquals(ZoneId.TOWN_HAVEN.name, sanctumEngine.snapshot().zone.id)
    }

    @Test
    fun compassOverlayAndViewModel_resolveZoneTitlesFromActiveZoneDefinition() {
        val customZones = WorldZones.builtinZones.map { zone ->
            if (zone.id == ZoneId.TOWN_HAVEN.name) zone.copy(title = "Starlight Square")
            else if (zone.id == ZoneId.NORTH_1.name) zone.copy(title = "Breezeward Steppes")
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

    @Test
    fun expandableZones_supportExitTraversalSavedZoneLoadingUnknownFallbackAndCompass() {
        val dungeon1 = com.example.game.ZoneDefinition(
            id = "DUNGEON_1",
            title = "Echoing Vault",
            subtitle = "Deep Reliquary · I",
            virtueTheme = "Memory & Echo",
            difficultyLabel = "Bonus Depth 1",
            worldWidth = 860f,
            worldHeight = 860f,
            groundBaseColorArgb = 0xFF141824L,
            groundAccentColorArgb = 0xFF232C42L,
            particleColorArgb = 0xFFE5B85BL,
            defaultSpawn = Vec2(430f, 700f),
            walkableRects = listOf(com.example.game.RoomRect(120f, 120f, 620f, 620f)),
            obstacles = emptyList(),
            exits = listOf(
                com.example.game.ZoneExit(
                    label = "S: Skyward Castle",
                    direction = com.example.game.CardinalDirection.SOUTH,
                    position = Vec2(430f, 700f),
                    targetZone = ZoneId.NORTH_4.name,
                    spawnPos = Vec2(460f, 450f),
                    accentColorArgb = 0xFF7DD3FCL
                ),
                com.example.game.ZoneExit(
                    label = "N: Velvet Depths",
                    direction = com.example.game.CardinalDirection.NORTH,
                    position = Vec2(430f, 175f),
                    targetZone = "DUNGEON_2",
                    spawnPos = Vec2(430f, 640f),
                    accentColorArgb = 0xFFE5B85BL
                )
            ),
            interactables = emptyList(),
            enemySpawns = emptyList()
        )
        val dungeon2 = com.example.game.ZoneDefinition(
            id = "DUNGEON_2",
            title = "Velvet Depths",
            subtitle = "Deep Reliquary · II",
            virtueTheme = "Memory & Echo",
            difficultyLabel = "Bonus Depth 2",
            worldWidth = 860f,
            worldHeight = 860f,
            groundBaseColorArgb = 0xFF0E101BL,
            groundAccentColorArgb = 0xFF1E2238L,
            particleColorArgb = 0xFFE5B85BL,
            defaultSpawn = Vec2(430f, 640f),
            walkableRects = listOf(com.example.game.RoomRect(140f, 140f, 580f, 580f)),
            obstacles = emptyList(),
            exits = listOf(
                com.example.game.ZoneExit(
                    label = "S: Echoing Vault",
                    direction = com.example.game.CardinalDirection.SOUTH,
                    position = Vec2(430f, 640f),
                    targetZone = "DUNGEON_1",
                    spawnPos = Vec2(430f, 260f),
                    accentColorArgb = 0xFFE5B85BL
                )
            ),
            interactables = emptyList(),
            enemySpawns = emptyList()
        )

        val linkedBuiltins = WorldZones.builtinZones.map { zone ->
            if (zone.id == ZoneId.NORTH_4.name) {
                zone.copy(
                    exits = zone.exits + com.example.game.ZoneExit(
                        label = "N: Echoing Vault",
                        direction = com.example.game.CardinalDirection.NORTH,
                        position = Vec2(460f, 700f),
                        targetZone = "DUNGEON_1",
                        spawnPos = Vec2(430f, 590f),
                        accentColorArgb = 0xFFE5B85BL
                    )
                )
            } else {
                zone
            }
        }
        val expandedRegistry = MapZoneRegistry(linkedBuiltins + dungeon1 + dungeon2)

        // 1. Saved zone IDs: built-in, legacy alias, additional JSON zone, and unknown/invalid fallback
        assertEquals("NORTH_2", expandedRegistry.parseOrDefault("NORTH_2"))
        assertEquals("NORTH_4", expandedRegistry.parseOrDefault("NORTH_CASTLE"))
        assertEquals("DUNGEON_1", expandedRegistry.parseOrDefault("DUNGEON_1"))
        assertEquals("TOWN_HAVEN", expandedRegistry.parseOrDefault("NONEXISTENT_ZONE"))
        assertEquals("TOWN_HAVEN", expandedRegistry.parseOrDefault(""))
        assertEquals("TOWN_HAVEN", expandedRegistry.parseOrDefault("bad|zone"))

        val unknownSaveEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = "REMOVED_MOD_ZONE"),
            zoneRegistry = expandedRegistry
        )
        assertEquals("TOWN_HAVEN", unknownSaveEngine.snapshot().zone.id)

        val legacyEngine = GameEngine(
            initialSave = CampaignSave(currentZoneId = "NORTH_CASTLE"),
            zoneRegistry = expandedRegistry
        )
        assertEquals("NORTH_4", legacyEngine.snapshot().zone.id)

        // 2. Walk from original NORTH_4 into DUNGEON_1, then North into DUNGEON_2
        legacyEngine.setMoveInput(Vec2(0f, -1f))
        var enteredDungeon1: EngineEvent.ZoneChanged? = null
        for (step in 0 until 30) {
            val ev = legacyEngine.tick(0.05f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            if (ev != null) {
                enteredDungeon1 = ev
                break
            }
        }
        assertEquals("DUNGEON_1", enteredDungeon1?.newZone)
        assertEquals("DUNGEON_1", legacyEngine.snapshot().zone.id)
        assertEquals("Echoing Vault", legacyEngine.snapshot().zone.title)

        legacyEngine.setMoveInput(Vec2(0f, -1f))
        var enteredDungeon2: EngineEvent.ZoneChanged? = null
        for (step in 0 until 60) {
            val ev = legacyEngine.tick(0.05f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            if (ev != null) {
                enteredDungeon2 = ev
                break
            }
        }
        assertEquals("DUNGEON_2", enteredDungeon2?.newZone)
        assertEquals("DUNGEON_2", legacyEngine.snapshot().zone.id)

        // 3. ViewModel fast-travel & Compass UI support additional JSON zones + unknown ID safety
        val fakeRepo = InMemoryCampaignRepository(
            CampaignSave(
                currentZoneId = "DUNGEON_1",
                discoveredZones = listOf("TOWN_HAVEN", "DUNGEON_1", "DUNGEON_2")
            )
        )
        val viewModel = GameViewModel(
            repository = fakeRepo,
            zoneRegistry = expandedRegistry
        )
        val store = ViewModelStore()
        store.put("expandable_zones_test", viewModel)
        try {
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Echoing Vault", viewModel.zoneTitle("DUNGEON_1"))
            assertEquals("MISSING_ZONE", viewModel.zoneTitle("MISSING_ZONE"))

            viewModel.fastTravelTo("DUNGEON_2")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("DUNGEON_2", viewModel.worldFrame.value?.zone?.id)

            viewModel.fastTravelTo("MISSING_ZONE")
            assertEquals("Compass destination 'MISSING_ZONE' is unavailable.", viewModel.statusMessage.value)

            composeRule.setContent {
                VeiledCompassTheme {
                    GameModalOverlay(
                        modal = GameModal.Menu(MenuTab.COMPASS),
                        save = CampaignSave(
                            currentZoneId = "DUNGEON_2",
                            discoveredZones = listOf("TOWN_HAVEN", "DUNGEON_1", "DUNGEON_2")
                        ),
                        userSettings = UserSettings(),
                        upgradeCostFn = viewModel::upgradeCostForRank,
                        onPurchaseUpgrade = {},
                        onFastTravel = {},
                        onUpdateSfxVolume = {},
                        onUpdateTextScale = {},
                        onUpdateKitingAutoAim = {},
                        onResetCampaign = {},
                        onDismiss = {},
                        zoneTitleFn = viewModel::zoneTitle,
                        availableZones = viewModel.availableZones
                    )
                }
            }

            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Memory & Echo · Bonus Depth 2"))
            composeRule.onNodeWithText("Velvet Depths").assertIsDisplayed()
            composeRule.onNodeWithText("Memory & Echo · Bonus Depth 2").assertIsDisplayed()
        } finally {
            store.clear()
        }
    }

    @Test
    fun compassMetadata_preservesOriginal18EntriesSupportsJsonZonesAndSafeFallbacks() {
        val expectedBuiltinEntries = listOf(
            "TOWN_HAVEN" to "Center · Sanctuary & Mirror Portal",
            "NORTH_1" to "North I · Zephyr Outskirts",
            "NORTH_2" to "North II · Mini-Boss (Air Far)",
            "NORTH_3" to "North III · Cloudbridge Steps",
            "NORTH_4" to "North IV · Skyward Castle (Air Sigil)",
            "EAST_1" to "East I · Tideglass Shallows",
            "EAST_2" to "East II · Mini-Boss (Water Far)",
            "EAST_3" to "East III · Riptide Causeway",
            "EAST_4" to "East IV · Abyssal Grotto (Water Sigil)",
            "WEST_1" to "West I · Embercrag Foothills",
            "WEST_2" to "West II · Mini-Boss (Fire Far)",
            "WEST_3" to "West III · Ashen Caldera",
            "WEST_4" to "West IV · Hermit's Summit (Fire Sigil)",
            "SOUTH_1" to "South I · Ironwaste Border",
            "SOUTH_2" to "South II · Mini-Boss (Earth Far)",
            "SOUTH_3" to "South III · Monolith Causeway",
            "SOUTH_4" to "South IV · Iron Bastion (Earth Sigil)",
            "FINAL_SANCTUM" to "Village Portal · Requires 4/4 Sigils"
        )

        // 1. Built-in fallback preserves exact 18 entries & order
        WorldZones.resetToFallback()
        assertEquals(expectedBuiltinEntries, buildOrderedCompassZones(WorldZones.allZones))

        // 2. Runtime zones.json preserves exact 18 entries & order even if input list is shuffled
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(ZoneCatalogSource.ASSET_JSON, AndroidZoneCatalogLoader.initialize(context))
        assertEquals(expectedBuiltinEntries, buildOrderedCompassZones(WorldZones.allZones))
        assertEquals(expectedBuiltinEntries, buildOrderedCompassZones(WorldZones.allZones.reversed()))

        // 3. Additional JSON zones with explicit compassOrder, compassDescription, compassRegion & fallbacks
        val baseZone = WorldZones.builtinZones.first { it.id == ZoneId.NORTH_1.name }.copy(exits = emptyList())
        val extraOrdered = baseZone.copy(
            id = "DUNGEON_GATE",
            title = "Echo Gate",
            virtueTheme = "Hidden Depths",
            difficultyLabel = "Depth 0",
            compassOrder = 18,
            compassDescription = "Vault Entrance",
            compassRegion = "Sunken Crypt"
        )
        val extraGroupedA = baseZone.copy(
            id = "CRYPT_NORTH",
            title = "Crypt Hall",
            virtueTheme = "Hidden Depths",
            difficultyLabel = "Depth 1",
            compassOrder = null,
            compassDescription = null,
            compassRegion = "Sunken Crypt"
        )
        val extraOtherRegion = baseZone.copy(
            id = "SKY_BELFRY",
            title = "Sky Belfry",
            virtueTheme = "High Winds",
            difficultyLabel = "Bonus Spire",
            compassOrder = null,
            compassDescription = "Skyward · Wind Bell",
            compassRegion = "Skyward"
        )
        val extraGroupedB = baseZone.copy(
            id = "CRYPT_DEEP",
            title = "Crypt Archive",
            virtueTheme = "Hidden Depths",
            difficultyLabel = "Depth 2",
            compassOrder = null,
            compassDescription = "Sunken Crypt · Deep Library",
            compassRegion = "Sunken Crypt"
        )
        val extraNoMetadata = baseZone.copy(
            id = "VOID_ANTEROOM",
            title = "Void Anteroom",
            virtueTheme = "Uncharted Mist",
            difficultyLabel = "Side Chamber",
            compassOrder = null,
            compassDescription = null,
            compassRegion = null
        )

        val combinedZones = WorldZones.allZones + listOf(
            extraGroupedA,
            extraOtherRegion,
            extraGroupedB,
            extraOrdered,
            extraNoMetadata
        )
        val ordered = buildOrderedCompassZones(combinedZones)

        assertEquals(expectedBuiltinEntries, ordered.take(18))
        assertEquals(
            listOf(
                "DUNGEON_GATE" to "Sunken Crypt · Vault Entrance",
                "CRYPT_NORTH" to "Sunken Crypt · Depth 1",
                "CRYPT_DEEP" to "Sunken Crypt · Deep Library",
                "SKY_BELFRY" to "Skyward · Wind Bell",
                "VOID_ANTEROOM" to "Uncharted Mist · Side Chamber"
            ),
            ordered.drop(18)
        )
        assertEquals("Sunken Crypt · Vault Entrance", resolveCompassDescription(extraOrdered))
        assertEquals("Uncharted Mist · Side Chamber", resolveCompassDescription(extraNoMetadata))

        // 4. Render Compass UI with combined zones and verify supplied metadata and fallbacks appear
        var fastTravelTarget: String? = null
        composeRule.setContent {
            VeiledCompassTheme {
                GameModalOverlay(
                    modal = GameModal.Menu(MenuTab.COMPASS),
                    save = CampaignSave(
                        currentZoneId = ZoneId.TOWN_HAVEN.name,
                        discoveredZones = listOf("TOWN_HAVEN", "NORTH_1", "DUNGEON_GATE", "VOID_ANTEROOM")
                    ),
                    userSettings = UserSettings(),
                    upgradeCostFn = { 20 },
                    onPurchaseUpgrade = {},
                    onFastTravel = { fastTravelTarget = it },
                    onUpdateSfxVolume = {},
                    onUpdateTextScale = {},
                    onUpdateKitingAutoAim = {},
                    onResetCampaign = {},
                    onDismiss = {},
                    zoneTitleFn = { id -> combinedZones.firstOrNull { it.id == id }?.title ?: id },
                    availableZones = combinedZones
                )
            }
        }

        // Verify built-in zone entry still renders and works
        composeRule.onNodeWithText("Havenreach Square").assertIsDisplayed()
        composeRule.onNodeWithText("Center · Sanctuary & Mirror Portal").assertIsDisplayed()
        composeRule.onNodeWithText("North I · Zephyr Outskirts").assertIsDisplayed()

        // Scroll to added zones and verify metadata + fallback display
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Sunken Crypt · Vault Entrance"))
        composeRule.onNodeWithText("Echo Gate").assertIsDisplayed()
        composeRule.onNodeWithText("Sunken Crypt · Vault Entrance").assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Uncharted Mist · Side Chamber"))
        composeRule.onNodeWithText("Void Anteroom").assertIsDisplayed()
        composeRule.onNodeWithText("Uncharted Mist · Side Chamber").assertIsDisplayed()
        assertEquals(null, fastTravelTarget)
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
