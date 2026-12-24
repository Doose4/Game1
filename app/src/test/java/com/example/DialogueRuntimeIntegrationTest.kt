package com.example

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.AndroidDialogueCatalogLoader
import com.example.data.CampaignRepository
import com.example.data.CampaignSave
import com.example.game.DialogueCatalog
import com.example.game.DialogueCatalogSource
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapDialogueRegistry
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.ui.GameModal
import com.example.ui.GameViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DialogueRuntimeIntegrationTest {

    @After
    fun tearDown() {
        DialogueCatalog.resetToFallback()
    }

    @Test
    fun androidAssetLoader_loadsAll10EntriesFromAssetsAndMatchesBuiltins() {
        DialogueCatalog.resetToFallback()
        val context = ApplicationProvider.getApplicationContext<Context>()

        val source = AndroidDialogueCatalogLoader.initialize(context)

        assertEquals(DialogueCatalogSource.ASSET_JSON, source)
        assertEquals(DialogueCatalogSource.ASSET_JSON, DialogueCatalog.activeSource)
        assertEquals(10, DialogueCatalog.allEntries.size)
        assertEquals(DialogueCatalog.builtinEntries, DialogueCatalog.allEntries)

        for (expected in DialogueCatalog.builtinEntries) {
            val zoneNode = WorldZones.get(expected.zoneId)
                .interactables
                .first { it.id == expected.interactableId }
            assertEquals(expected.title, zoneNode.dialogueTitle)
            assertEquals(expected.body, zoneNode.dialogueBody)
            assertEquals(expected.loreFlagId, zoneNode.loreFlagId)
        }
    }

    @Test
    fun androidAssetLoader_fallsBackSafelyWhenAssetIsMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(DialogueCatalogSource.ASSET_JSON, AndroidDialogueCatalogLoader.initialize(context))

        val fallbackSource = AndroidDialogueCatalogLoader.initialize(
            context = context,
            assetPath = "content/missing_dialogue.json"
        )

        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, fallbackSource)
        assertEquals(DialogueCatalogSource.BUILTIN_FALLBACK, DialogueCatalog.activeSource)
        assertEquals(10, DialogueCatalog.allEntries.size)
        assertEquals(DialogueCatalog.builtinEntries, DialogueCatalog.allEntries)
    }

    @Test
    fun gameEngineAndViewModel_resolveNpcDialogueAndPersistLoreProgression() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(DialogueCatalogSource.ASSET_JSON, AndroidDialogueCatalogLoader.initialize(context))

        // 1. Verify GameEngine walks to Elder Maren and emits loaded dialogue node
        val engine = GameEngine(CampaignSave())
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(60) {
            if (engine.snapshot().nearbyInteractable?.id == "npc_elder") return@repeat
            engine.tick(0.05f)
        }
        assertEquals("npc_elder", engine.snapshot().nearbyInteractable?.id)
        val triggered = engine.triggerNearbyInteract() as? EngineEvent.InteractTriggered
        val expectedElder = DialogueCatalog.getByInteractableId("npc_elder")
        assertEquals(expectedElder.title, triggered?.node?.dialogueTitle)
        assertEquals(expectedElder.body, triggered?.node?.dialogueBody)

        // 2. Verify GameViewModel uses DialogueRegistry to display Elder Maren (no lore flag)
        //    and lore_north_1 (persists LORE_NORTH_1 in discoveredLore)
        val fakeRepo = InMemoryCampaignRepository(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                discoveredZones = listOf(ZoneId.TOWN_HAVEN.name, ZoneId.NORTH_1.name)
            )
        )
        val customEntries = DialogueCatalog.builtinEntries.map { entry ->
            when (entry.interactableId) {
                "npc_elder" -> entry.copy(
                    title = "Elder Maren — Loaded Title",
                    body = "Loaded Elder body text."
                )
                "lore_north_1" -> entry.copy(
                    title = "Tablet — Loaded Title",
                    body = "Loaded tablet body text."
                )
                else -> entry
            }
        }
        val viewModel = GameViewModel(
            repository = fakeRepo,
            dialogueRegistry = MapDialogueRegistry(customEntries)
        )
        val store = ViewModelStore()
        store.put("test", viewModel)

        try {
            shadowOf(Looper.getMainLooper()).idle()

            // Move north in Havenreach Square until Elder Maren is nearby
            viewModel.setMoveInput(Vec2(0f, -1f))
            val engineField = GameViewModel::class.java.getDeclaredField("engine").apply {
                isAccessible = true
            }
            val vmEngine = engineField.get(viewModel) as GameEngine
            repeat(60) {
                if (vmEngine.snapshot().nearbyInteractable?.id == "npc_elder") return@repeat
                vmEngine.tick(0.05f)
            }
            viewModel.setMoveInput(Vec2.Zero)
            // Update worldFrame snapshot via interactable-ready state
            val worldFrameField = GameViewModel::class.java.getDeclaredField("_worldFrame").apply {
                isAccessible = true
            }
            @Suppress("UNCHECKED_CAST")
            val worldFrameFlow = worldFrameField.get(viewModel) as MutableStateFlow<com.example.game.GameWorldFrame?>
            worldFrameFlow.value = vmEngine.snapshot()

            viewModel.interactWithNearby()
            val elderModal = viewModel.activeModal.value as GameModal.Dialogue
            assertEquals("Elder Maren — Loaded Title", elderModal.title)
            assertEquals("Loaded Elder body text.", elderModal.body)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(fakeRepo.savedProgress.lastOrNull()?.discoveredLore.orEmpty().isEmpty())

            viewModel.dismissModal()
            assertNull(viewModel.activeModal.value)

            // Fast-travel to NORTH_1 and approach lore_north_1 (210f, 310f) from defaultSpawn (430f, 840f)
            viewModel.fastTravelTo(ZoneId.NORTH_1)
            shadowOf(Looper.getMainLooper()).idle()
            val northSpawn = WorldZones.get(ZoneId.NORTH_1).interactables.first { it.id == "lore_north_1" }.position
            // Walk in straight segments inside NORTH_1 walkable rects:
            // (430,840) -> (430,310) -> (210,310)
            vmEngine.setMoveInput(Vec2(0f, -1f))
            repeat(100) {
                if (vmEngine.snapshot().playerPos.y <= northSpawn.y + 4f) return@repeat
                vmEngine.tick(0.05f)
            }
            vmEngine.setMoveInput(Vec2(-1f, 0f))
            repeat(80) {
                if (vmEngine.snapshot().nearbyInteractable?.id == "lore_north_1") return@repeat
                vmEngine.tick(0.05f)
            }
            vmEngine.setMoveInput(Vec2.Zero)
            worldFrameFlow.value = vmEngine.snapshot()

            assertEquals("lore_north_1", worldFrameFlow.value?.nearbyInteractable?.id)
            viewModel.interactWithNearby()
            shadowOf(Looper.getMainLooper()).idle()

            val tabletModal = viewModel.activeModal.value as GameModal.Dialogue
            assertEquals("Tablet — Loaded Title", tabletModal.title)
            assertEquals("Loaded tablet body text.", tabletModal.body)
            assertFalse(fakeRepo.savedProgress.isEmpty())
            assertTrue("LORE_NORTH_1" in fakeRepo.savedProgress.last().discoveredLore)
        } finally {
            store.clear()
        }
    }

    private class InMemoryCampaignRepository(initial: CampaignSave) : CampaignRepository {
        private val flow = MutableStateFlow<CampaignSave?>(initial)
        val savedProgress = mutableListOf<CampaignSave>()

        override fun observePrimarySave(): Flow<CampaignSave?> = flow

        override suspend fun ensurePrimarySave(defaultHeroName: String): Result<CampaignSave> =
            Result.success(flow.value!!)

        override suspend fun saveProgress(save: CampaignSave): Result<Unit> {
            savedProgress += save
            flow.value = save
            return Result.success(Unit)
        }

        override suspend fun saveUpgrades(save: CampaignSave): Result<Unit> = saveProgress(save)

        override suspend fun resetCampaign(heroName: String): Result<Unit> = Result.success(Unit)
    }
}
