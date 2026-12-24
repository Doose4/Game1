# Veiled Compass — Codebase Architecture & Maintenance Guide

This guide explains how **Veiled Compass** is structured after the JSON content externalization and codebase refactoring milestones. It focuses on how components communicate at runtime, where responsibilities live, and how to extend game content safely.

---

## 1. Architectural Overview

The project is organized into five packages under `app/src/main/java/com/example/` plus externalized JSON assets under `app/src/main/assets/content/`:

- **`game/` (Pure Kotlin Simulation & Catalogs)** — Zero dependencies on Android, Jetpack Compose, or Room. Contains domain models (`GameModels.kt`, `ElementAndSpells.kt`), catalogs/registries (`SpellCatalog`, `EnemyCatalog`, `WorldZones`, `DialogueCatalog`), pure math/geometry (`combat/DamageCalculator.kt`, `movement/CollisionSystem.kt`), palette constants (`GamePalette.kt`), the deterministic simulation engine (`GameEngine.kt`), and Moshi content loaders/validators (`game/content/*`).
- **`data/` (Persistence & Android Asset Bridges)** — Room database (`CampaignDatabase.kt`), save domain model (`CampaignSave.kt`), `RoomCampaignRepository` (`CampaignRepository.kt`), `SharedPreferences`-backed `UserSettingsStore` (`UserSettings.kt`), and `Android*CatalogLoader` entrypoints that open `AssetManager` streams.
- **`ui/` (Compose Presentation & ViewModel)** — `GameViewModel.kt` owns the 60 FPS simulation loop, modal/save state flows, and persistence coordination. `WorldCanvas.kt`, `GameHud.kt`, `GameOverlays.kt`, and `TitleScreen.kt` are stateless UI/Canvas renderers driven by `GameWorldFrame`, `CampaignSave`, `UserSettings`, and `BillingUiState`. `UiColorAdapters.kt` bridges `Long` ARGB colors to Compose `Color`.
- **`audio/` (Procedural SFX)** — `SoundFxManager.kt` implements `SoundPlayer`, synthesizing retro-style tones off the main thread with `AudioTrack`.
- **`billing/` (Google Play Billing)** — `PlayBillingManager.kt` manages Google Play Billing Library connections, one-time consumable tips, and the non-consumable Supporter Pass.

---

## 2. Application Startup & Initialization Sequence

Startup begins in `MainActivity.kt`:

1. `MainActivity.onCreate()` calls `enableEdgeToEdge()`, applies `VeiledCompassTheme`, and renders `AppContent()` -> `GameSessionScreen(defaultHeroName = "Wanderer")`.
2. `GameSessionScreen` creates and remembers a `SoundFxManager` (released on disposal) and constructs `GameViewModel` inside Compose's `viewModel(factory = viewModelFactory { ... })`.
3. **Catalog Initialization Order (CRITICAL):** Inside the `viewModelFactory` initializer (on the main thread before `GameViewModel` is constructed), the four Android asset loaders execute in strict dependency order:
   1. `AndroidSpellCatalogLoader.initialize(app)` -> loads `assets/content/spells.json` into `SpellCatalog`.
   2. `AndroidEnemyCatalogLoader.initialize(app)` -> loads `assets/content/enemies.json` into `EnemyCatalog`.
   3. `AndroidZoneCatalogLoader.initialize(app)` -> loads `assets/content/zones.json` into `WorldZones`. **Depends on Step 2**: `ZoneContentValidator` verifies every `enemySpawns` entry against `EnemyCatalog`.
   4. `AndroidDialogueCatalogLoader.initialize(app)` -> loads `assets/content/dialogue.json` into `DialogueCatalog`. **Depends on Step 3**: validates against `WorldZones.dialogueInteractableRefs()`, installs entries, and calls `WorldZones.refreshDialogueOverlays()` so loaded `InteractableNode`s receive their JSON `dialogueTitle`, `dialogueBody`, and `loreFlagId`.
4. `VeiledCompassDatabase.getInstance(app).campaignDao()` opens `veiled_compass.db` and passes `RoomCampaignRepository(dao)`, `UserSettingsStore(app)`, and `soundFxManager` into `GameViewModel`.
5. `GameViewModel.init` sets initial SFX volume and calls `bootstrapAndObserve()`:
   - Calls `repository.ensurePrimarySave("Wanderer")` (creating `"primary"` at `TOWN_HAVEN` if none exists).
   - Calls `onSaveUpdated(initialSave)` which constructs `GameEngine(incoming, zoneRegistry = zoneRegistry)`, applies `kitingAutoAim`, and publishes the initial `GameWorldFrame`.
   - Starts `startSimulationLoop()`.
   - Collects `repository.observePrimarySave()` to keep `latestSave` and `GameEngine` synchronized with Room updates.
6. `GameSessionScreen` creates `PlayBillingManager`, calls `start()` / `ON_RESUME` refreshes via `LifecycleEventObserver`, and gates between `TitleScreen` and active gameplay (`WorldCanvas` + `GameHud` + `GameModalOverlay`) using `rememberSaveable` flag `hasEnteredWorld`.

---

## 3. Main Runtime Architecture & Data Flow

```
   User Touch / Input (GameHud, WorldCanvas, GameModalOverlay)
                            │
                            ▼
                GameViewModel (ui/GameViewModel.kt)
                  ├── Updates GameEngine input / casts / warps
                  ├── 60 FPS loop -> engine.tick(dt) -> List<EngineEvent>
                  ├── Publishes GameWorldFrame -> WorldCanvas & GameHud
                  ├── Handles EngineEvents -> SoundPlayer, GameModal, Room writes
                  └── Persists CampaignSave -> RoomCampaignRepository -> CampaignDao
                                                    │
                                      Flow<CampaignSave?>
                                                    ▼
                                      GameViewModel.onSaveUpdated()
                                        └── engine.syncFromSave(save)
```

---

## 4. Game Loop & State Updates

- `GameViewModel.startSimulationLoop()` runs on `viewModelScope` (`Dispatchers.Main`) with a `delay(16L)` cadence (~60 FPS).
- Each iteration computes `dt` from `System.nanoTime()` clamped to `0.001f..0.05f`.
- **Pause behavior:** Simulation ticks only when `engine != null && _activeModal.value == null`. Opening Dialogue, Compass/Grimoire/Settings Menu, or Epilogue Victory halts movement, timers, and AI immediately.
- When ticking:
  1. `activeEngine.tick(dt)` advances player movement, cooldowns, active buffs (`wardRemainingSec`, `hasteBuffSec`), exit triggers, ambient particles, lair hazards, projectiles, ground effects, enemy AI, and floating combat text, returning `List<EngineEvent>`.
  2. `_worldFrame.value = activeEngine.snapshot()` emits an immutable `GameWorldFrame` to Compose UI.
  3. `handleEngineEvents(events)` processes:
     - `SoundTriggered` -> `soundPlayer?.play(effect)`
     - `ShardsEarned` -> accumulated in `pendingShardsBuffer` (flushed to Room every `4.0f` seconds or immediately on zone transitions, boss defeats, player defeat, opening the menu, or interacting with the Spellwright Altar / Hearth Fountain).
     - `ZoneChanged` -> flushes shards, appends to `discoveredZones`, updates `currentZoneId`, persists to Room.
     - `BossDefeated` -> flushes shards, appends `rewardSigil` / `bossId`, sets `campaignCompleted` if `isFinalSovereign`, syncs engine, and opens `GameModal.EpilogueVictory` on final boss victory.
     - `PlayerDefeated` -> flushes shards, increments `defeatsCount`, updates `currentZoneId` to `TOWN_HAVEN`, persists to Room.
     - `InteractTriggered` -> delegates to `handleInteractNode(node)`.

---

## 5. Rendering Pipeline

- **`WorldCanvas.kt`:** Renders a 3/4 oblique 2.5D projection (`OBLIQUE_Y_SCALE = 0.78f`) centered on `frame.playerPos` (plus `screenShake` offset) with responsive camera zoom `(minDimension / 485f).coerceIn(1.60f, 2.25f)`:
  - **Layer 1 (ground plane):** Extruded cliff drop walls under `walkableRects`, colored interior floors, 70-unit stone tile grid, `FINAL_SANCTUM` radial glow, `ambientParticles`, diamond `ZoneExit` threshold seals, `interactables` floor rings, and `groundEffects` (`SPELL_TELEGRAPH`, `CLEAVE_ARC`, `RADIAL_BURST`, `SCORCH_ZONE`, and `LAIR_*` hazards).
  - **Layer 2 & 3 (upright depth-sorted sprites):** Collects `obstacles`, `interactables`, `enemies`, and the player into a `DepthSprite` list sorted by ground-anchor Y (`depthSprites.sortBy { it.sortY }`), followed by `projectiles`, proximity/tap-revealed labels, and fading `floatingTexts`.
- **`TitleScreen.kt`:** Procedurally renders progressive cardinal watercolor washes and a 4-plate stencil castle driven by `save.unlockedSigils`.
- **`GameHud.kt`:** Renders top vitality/buff/shard plaque, active zone plaque, menu button, contextual interact button, bottom-left `VirtualJoystick`, bottom-right 5-key `CompassSpellPad` (tap = `MEDIUM`, flick down = `FAST`, flick up = `STRONG`), and the full-screen defeat overlay.
- **`GameModalOverlay` (`GameOverlays.kt`):** Hosts `DialogueModalCard`, 3-tab `GameMenuCard` (`Compass`, `Grimoire`, `Settings`), and `EpilogueVictoryCard`. Registers `BackHandler(onBack = onDismiss)`.

---

## 6. Content Loading & Fallback Behavior

All four game content domains follow the same decoupled pipeline:

| Domain | Asset File | Loader / Validator (`game/content/`) | Catalog Singleton (`game/`) | Android Bridge (`data/`) |
| :--- | :--- | :--- | :--- | :--- |
| Spells | `content/spells.json` | `SpellContentLoader`, `SpellContentValidator`, `SpellCatalogLoader` | `SpellCatalog` (`SpellRegistry`) | `AndroidSpellCatalogLoader` |
| Enemies | `content/enemies.json` | `EnemyContentLoader`, `EnemyContentValidator`, `EnemyCatalogLoader` | `EnemyCatalog` (`EnemyRegistry`) | `AndroidEnemyCatalogLoader` |
| Zones | `content/zones.json` | `ZoneContentLoader`, `ZoneContentValidator`, `ZoneCatalogLoader` | `WorldZones` (`ZoneRegistry`) | `AndroidZoneCatalogLoader` |
| Dialogue | `content/dialogue.json` | `DialogueContentLoader`, `DialogueContentValidator`, `DialogueCatalogLoader` | `DialogueCatalog` (`DialogueRegistry`) | `AndroidDialogueCatalogLoader` |

**Guarantees & Fallback:**
- Every `*FileDto` uses `schemaVersion = 1` and nullable DTO fields parsed by Moshi (`KotlinJsonAdapterFactory`) so missing or wrong-typed fields produce explicit `file / entryId / field` validation exceptions.
- Every `*CatalogLoader.loadIntoCatalogOrFallback(...)` catches any I/O, JSON syntax, or validation exception, restores the built-in catalog via `resetToFallback()`, logs a warning, and leaves `activeSource` as `BUILTIN_FALLBACK`.
- Built-in fallbacks (`SpellCatalog.builtinSpells`, `EnemyCatalog.builtinEnemies`, `WorldZones.builtinZones`, `DialogueCatalog.builtinEntries`) remain compiled in Kotlin so the app never crashes if an asset is damaged or missing.

---

## 7. Combat, Movement, Enemies, and Spells

- **Elements & Balance (`ElementAndSpells.kt`):** Four cardinal elements (`AIR`, `WATER`, `FIRE`, `EARTH`) form a counter loop (`Water > Fire > Air > Earth > Water`, `1.50f` vs `0.68f`), alongside `NEUTRAL` (`1.0f` vs all). Neutral spells scale with `neutralEvolutionRank = defeatedBossIds.distinct().size.coerceIn(0, 8)`.
- **Spells & Casting (`GameEngine.castSpell`):**
  - 3 tiers per element: `FAST` (Close), `MEDIUM` (Mid), `STRONG` (Far).
  - `STRONG` spells (except `NEUTRAL`) require the corresponding element's Stage-2 mini-boss ID from `EnemyCatalog.requiredMiniBossId(element)` to be in `defeatedBossIds`. Both `GameEngine` and `GameOverlays` (Grimoire) read `EnemyCatalog.requiredMiniBossId(element)`.
  - Casting applies full cooldown to the cast element, `max(existing, halfCd)` universal cooldown to all other elements, and `globalCastLockSec` movement slow (`0.58f` while casting).
  - `DamageCalculator` computes pure-Kotlin cooldowns, potency/neutral scaling, Ward (`0.60f` incoming damage), Sunder (`1.30f` damage taken), Lair Tyranny mitigation (`0.58f`), and Fire self-burn.
- **Movement & Collision (`CollisionSystem.kt`):**
  - Axis-separated movement (`moveWithCollision`) enables smooth wall sliding along `walkableRects` union edges and `obstacles` AABBs.
  - `clampToZoneShape` snaps spawns into valid floor bounds, and `exitsPendingReentry` prevents immediate re-triggering when spawning on top of a return exit.
- **Enemies & Bosses (`GameEngine.updateEnemies`):**
  - All enemies use an ID-driven `EnemySpec` (`EnemyCatalog.get(enemyId)`) with a 4-phase state machine: `PATROL -> CHASE -> WIND_UP -> RECOVER`.
  - Melee enemies spawn ground `SPELL_TELEGRAPH` hazards; ranged enemies (`attackRange > 145f`) fire projectiles toward `targetPos`.
  - Defeated non-final bosses/mini-bosses do not respawn on zone re-entry (`defeatedBossIds`); `BOSS_HOLLOW_SOVEREIGN` always spawns when entering `FINAL_SANCTUM` and cycles `sovereignPhaseIndex` (`0..3`) to drive the four `spawnLairCorruptionHazard()` effects.

---

## 8. Save / Load Architecture

- **Database (`CampaignDatabase.kt`):** Room database `veiled_compass.db` (`version = 1`, `exportSchema = false`), single table `campaign_saves` (`CampaignEntity`) accessed via `CampaignDao`.
- **Serialization:** String lists (`unlockedSigils`, `defeatedBosses`, `discoveredZones`, `discoveredLore`) use `CampaignTypeConverters` with pipe (`|`) delimiting. IDs must never contain `|` (enforced by content validators using `^[A-Za-z0-9_]+$`). Collection truncation limits were removed so lists expand with new zones/bosses/lore while preserving `.distinct()`.
- **Domain Clamping (`CampaignEntity.fromDomain`):** `heroName` is clamped to `30` chars, `aetherShards` to `0..1_000_000`, `vitalRank`/`hasteRank`/`powerRank` to `0..10`, and `defeatsCount` to `0..10_000`.
- **Legacy Compatibility:** `WorldZones.parseOrDefault()` resolves legacy zone ID aliases (`NORTH_PLAINS`, `NORTH_CASTLE`, `EAST_BEACH`, `WEST_MOUNTAIN`, `WEST_SUMMIT`, `SOUTH_DESERT`, `SOUTH_LAIR`) to current zone IDs or falls back to `TOWN_HAVEN`.
- **Settings & Billing Entitlements (`UserSettings.kt`):** `UserSettingsStore` persists `sfxVolume`, `textScale`, `kitingAutoAim`, `supporterPassOwned`, and `tipsCount` in `SharedPreferences` (`veiled_compass_prefs`).

---

## 9. How to Add New Content

### Adding a New Zone (`assets/content/zones.json`)
1. Add a new object to `"zones"` in `zones.json` with a unique `id` matching `^[A-Za-z0-9_]+$` (no Kotlin `ZoneId` enum edit needed).
2. Provide required fields: `title`, `subtitle`, `virtueTheme`, `difficultyLabel`, `worldWidth`, `worldHeight`, ARGB hex colors (`groundBaseColor`, `groundAccentColor`, `particleColor` as `"#AARRGGBB"`), `defaultSpawn`, non-empty `walkableRects`, `obstacles`, `exits`, `interactables`, and `enemySpawns`.
3. Optionally include Compass metadata (`compassOrder`, `compassDescription`, `compassRegion`). If omitted, `GameOverlays.buildOrderedCompassZones` and `resolveCompassDescription` fall back gracefully using region grouping and `virtueTheme · difficultyLabel`.
4. Ensure any exit `spawnPos` in the target zone is not blocked for player radius `18f` (validated by `ZoneContentValidator`), and link at least one existing zone's exit to the new `id`.
5. **Current limitation:** New zones can freely add `HEARTH_FOUNTAIN`, `SPELLWRIGHT_ALTAR`, or `MIRROR_PORTAL` interactables, **but adding brand-new `ELDER_DIALOGUE` / `PYRE_HERMIT` / `LORE_TABLET` IDs** currently requires updating `WorldZones.builtinDialogueRefs()` (or relaxing `ZoneContentValidator`'s `expectedDialogueRefs` check) because `AndroidZoneCatalogLoader` validates dialogue interactables against `WorldZones.builtinDialogueRefs()`.

### Adding a New Enemy or Boss (`assets/content/enemies.json`)
1. Add an entry to `"enemies"` with a unique `id` matching `^[A-Za-z0-9_]+$` (set `"archetype": null` for new JSON-only enemies).
2. Set `displayName`, `element` (`AIR`, `WATER`, `FIRE`, `EARTH`, `NEUTRAL`), positive `baseHp`, `moveSpeed`, `radius`, `attackDamage`, `attackRange` (`> 145` fires projectiles), `windUpSec`, `cooldownSec`, and non-negative `shardReward`.
3. For mini-bosses or bosses:
   - Set `"isMiniBoss": true` or `"isBoss": true` (mutually exclusive) and provide a unique `bossId` without `|`.
   - Optionally set `"unlocksStrongElement"` (mini-boss only, non-`NEUTRAL`, unique per element) or `"rewardSigil"` (`isBoss` only).
4. Reference the new enemy `id` in any zone's `enemySpawns` using `"enemyId": "YOUR_NEW_ID"` (note: `"archetype"` is still accepted as a legacy JSON alias).

### Tuning or Replacing a Spell (`assets/content/spells.json`)
- Edit any of the 15 `(element, tier)` entries in `spells.json` (`name`, `delivery`, `cooldownSec`, `castLockSec`, `rangeUnits`, `radiusUnits`, `projectileSpeed`, `baseDamage`, `piercing`, `statusEffect`, `projectileVisual`, `aoeOnHitRadius`, `description`).
- **Invariant:** `SpellContentValidator` and `MapSpellRegistry` require **every** `(ElementType, SpellTier)` slot (all 15 combinations) to be uniquely present. Adding a 6th element or 4th tier requires updating `ElementType` / `SpellTier` and the 5-key `CompassSpellPad` in `GameHud.kt`.

### Editing or Adding Dialogue / Lore (`assets/content/dialogue.json`)
- Edit `title`, `body`, or `loreFlagId` on any existing entry in `dialogue.json` (`id`, `interactableId`, `zoneId`, `category`, `title`, `body`, `loreFlagId`).
- Each `interactableId` must match the corresponding `ELDER_DIALOGUE`, `PYRE_HERMIT`, or `LORE_TABLET` node in `zones.json` (and remember the `expectedDialogueRefs` constraint noted above when introducing brand-new dialogue interactable IDs).

---

## 10. Important Files & Responsibilities

| File | Responsibility |
| :--- | :--- |
| `app/src/main/java/com/example/MainActivity.kt` | Activity lifecycle, ordered catalog initialization, ViewModel & Billing setup, top-level screen routing |
| `app/src/main/java/com/example/ui/GameViewModel.kt` | 60 FPS simulation loop, `StateFlow` state exposure, `EngineEvent` handling, Room save mutex & shard batching |
| `app/src/main/java/com/example/game/GameEngine.kt` | Deterministic world simulation: movement, spell casting, projectiles, ground effects, enemy AI, boss progression, snapshots |
| `app/src/main/java/com/example/game/GameModels.kt` | Core immutable/entity models (`Vec2`, `ZoneId`, `RoomRect`, `ObstacleRect`, `ZoneExit`, `InteractableNode`, `EnemyArchetype`, `EnemyEntity`, etc.) |
| `app/src/main/java/com/example/game/ElementAndSpells.kt` | `ElementType`, `SpellTier`, `SpellDelivery`, `SpellSpec`, `SpellRegistry`, `SpellCatalog`, Neutral scaling |
| `app/src/main/java/com/example/game/EnemyCatalog.kt` | `EnemySpec`, `EnemyRegistry`, `MapEnemyRegistry`, `EnemyCatalog` (including `requiredMiniBossId`) |
| `app/src/main/java/com/example/game/WorldZones.kt` (+ `NorthEast`, `WestSouth`) | `ZoneDefinition`, `ZoneRegistry`, `MapZoneRegistry`, `WorldZones` runtime registry, legacy ID aliases, dialogue overlay merging |
| `app/src/main/java/com/example/game/DialogueCatalog.kt` | `DialogueEntry`, `DialogueRegistry`, `MapDialogueRegistry`, `DialogueCatalog` |
| `app/src/main/java/com/example/game/combat/DamageCalculator.kt` | Pure-Kotlin damage, cooldown, Ward/Sunder/Tyranny, and Neutral evolution math |
| `app/src/main/java/com/example/game/movement/CollisionSystem.kt` | Pure-Kotlin circle-vs-AABB/walkable-rect collision and spawn clamping |
| `app/src/main/java/com/example/game/content/*ContentLoader.kt` | Moshi JSON deserializers, strict schema/cross-reference validators, and `*CatalogLoader` fallback wrappers |
| `app/src/main/java/com/example/data/Android*CatalogLoader.kt` | Android `AssetManager` bridges for startup JSON loading |
| `app/src/main/java/com/example/data/CampaignDatabase.kt` | Room database, `CampaignEntity`, `CampaignDao`, pipe-delimited `CampaignTypeConverters` |
| `app/src/main/java/com/example/data/CampaignSave.kt` | Domain save state & player upgrade stat scaling helpers |
| `app/src/main/java/com/example/data/CampaignRepository.kt` | `CampaignRepository` interface & `RoomCampaignRepository` |
| `app/src/main/java/com/example/data/UserSettings.kt` | `UserSettings` & `SharedPreferences` persistence (`UserSettingsStore`) |
| `app/src/main/java/com/example/ui/WorldCanvas.kt` | 3/4 oblique Compose `Canvas` renderer & world-tap coordinate unprojection |
| `app/src/main/java/com/example/ui/GameHud.kt` | Status HUD, `VirtualJoystick`, 5-key flick `CompassSpellPad`, defeat overlay |
| `app/src/main/java/com/example/ui/GameOverlays.kt` | Dialogue modal, Compass/Grimoire/Settings menu, Epilogue Victory & Play Billing UI |
| `app/src/main/java/com/example/ui/TitleScreen.kt` | Procedural watercolor & 4-plate stencil-castle title screen |
| `app/src/main/java/com/example/audio/SoundFxManager.kt` | Off-thread procedural `AudioTrack` sound synthesizer |
| `app/src/main/java/com/example/billing/PlayBillingManager.kt` | Google Play Billing Client v8 wrapper for tips and Supporter Pass |
