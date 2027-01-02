# Veiled Compass — Architecture Guide

This document describes the **post-Gate B1.8.1** architecture of Veiled Compass, including generalized production room resolution, room-scoped enemy placements, deterministic checkpoint/visit transitions, single-source level-up healing and events, smooth simulation-driven character XP animations (`CharacterXpAnimator`), replay-safe partial reward collection, destination-based boulder settlement puzzles with optional smooth settling (`boulderSettleDurationSec`), `PressurePlateMode` (`CONSTANT_PRESSURE` / `TOGGLE`), `ContextualInteractionResolver`, transition-driven environmental audio hooks, geometric fallback presentation, the isolated Environmental Practice arena, buffered playtime / deduplicated safety UI emissions, zero-allocation terrain permission checks, and strict debug/release isolation.

---

## 1. Directory Structure & Source Sets

```text
/
├── ARCHITECTURE.md                       # This guide
├── app/
│   ├── build.gradle.kts                  # Android config, dependencies, Room schema export
│   ├── schemas/
│   │   └── com.example.data.VeiledCompassDatabase/
│   │       ├── 2.json                    # Historical v2 schema (campaigns + adventures)
│   │       └── 3.json                    # Current v3 schema (adventures only)
│   └── src/
│       ├── main/                         # Production code (72 .kt files, 30,616 lines)
│       │   ├── java/com/example/
│       │   │   ├── MainActivity.kt       # Edge-to-edge host, lifecycle hooks, root Compose screen
│       │   │   ├── audio/                # HapticFeedbackManager, SoundFxManager
│       │   │   ├── data/                 # Room v3 DB, migrations, AdventureRepository, JSON codec, UserSettings
│       │   │   ├── game/                 # Pure-Kotlin simulation core (no Android/Compose UI imports)
│       │   │   │   ├── GameEngine.kt     # Authoritative tick loop & state coordinator
│       │   │   │   ├── GameEngineModels.kt
│       │   │   │   ├── ElementType.kt    # Shared elemental affinity & effectiveness cycle
│       │   │   │   ├── ZoneModels.kt     # ZoneDefinition, ZoneRegistry, MapZoneRegistry, RoomRegistry
│       │   │   │   ├── OpeningAdventureRoom.kt  # Active opening room (13.1.01)
│       │   │   │   ├── DebugTrainingRoom.kt     # Standalone Training Grounds & Environmental Practice arena
│       │   │   │   ├── TrainingCombat.kt        # Training enemy specs & spawn helpers
│       │   │   │   ├── adventure/        # AdventureSessionController, ProductionAdventureRuntime, save/recovery policies
│       │   │   │   ├── combat/           # Live Neutral/Earth abilities, EnemyAttackSystem, ProjectileSystem,
│       │   │   │   │                     # TrainingEnemyUpdater, KnockbackSystem, Damage math
│       │   │   │   ├── content/          # Reusable Moshi JSON loaders & validators (Zone, Enemy, Dialogue)
│       │   │   │   ├── environment/      # EnvironmentModels, EnvironmentSystem coordinator, EnvironmentPushing,
│       │   │   │   │                     # EnvironmentBallistics, EnvironmentPuzzleAndRewards, ContextualInteractionResolver
│       │   │   │   ├── equipment/        # EquipmentLoadout, weapon modifiers, change permissions
│       │   │   │   ├── movement/         # CollisionSystem (circle-vs-walkable-rect & obstacle resolution)
│       │   │   │   └── progression/      # ExperienceCurve, ProgressionTrack, CharacterTraining,
│       │   │   │                         # CharacterStatsCalculator, EnemyDamageLedger, LevelUpResolver
│       │   │   └── ui/                   # Jetpack Compose UI, ViewModel, rendering & theme
│       │       │   ├── GameViewModel.kt  # Simulation loop coroutine, lifecycle freeze, modals, persistence wiring
│       │       │   ├── TitleScreen.kt    # Continue / New Adventure / Settings / Debug Tools entry
│       │       │   ├── AdventureOverlays.kt / AdventureSaveUi.kt / SettingsControls.kt
│       │       │   ├── GameHud.kt        # Live combat pyramid pad, status bars, banners
│       │       │   ├── VirtualJoystick.kt / VerticalStatusBar.kt / CharacterXpAnimator.kt / CombatPadConfig.kt
│       │       │   ├── WorldCanvas.kt    # Camera transform, floor/obstacle/entity/effect rendering
│       │       │   ├── rendering/        # VisualAssetSystem, CharacterSpriteSystem, ViewportCulling, EnvironmentRenderer
│       │       │   └── theme/            # Color, Theme, Type
│       │   └── res/                      # Drawables (adaptive icon + tmp_* rendering proof sheets), XML values
│       ├── debug/                        # Debug-only tools (5 .kt files, 2,314 lines)
│       │   └── java/com/example/ui/
│       │       ├── DebugToolsHost.kt     # Developer Tools dialog, Training Grounds menu, proof host
│       │       ├── DebugAdventureProof.kt# Isolated file-backed DB save/recovery proof overlay
│       │       ├── DebugDiagnosticsCards.kt
│       │       ├── DebugTrainingSelectorCard.kt
│       │       └── WorldPreviewSupport.kt# Isolated World Preview loader & in-memory repository
│       ├── release/                      # Release no-op boundary (1 .kt file, 87 lines)
│       │   └── java/com/example/ui/
│       │       └── DebugToolsHost.kt     # No-op stubs (isAvailable = false)
│       └── test/                         # Local JVM + Robolectric suites (61 .kt files, 26,698 lines)
```

---

## 2. Subsystem Responsibilities & Dependency Boundaries

| Layer | Package | Allowed Dependencies | Responsibility |
| :--- | :--- | :--- | :--- |
| **Domain / Simulation** | `com.example.game.*` | Pure Kotlin + Moshi (in `content/`) | Deterministic game state, physics, collision, live Neutral/Earth combat, progression math, equipment rules, adventure session logic, JSON content validation. **No Compose, no Room, no Android `Context`.** |
| **Data / Persistence** | `com.example.data.*` | `game.*`, Room, Moshi, Android `Context` (for `UserSettingsStore`) | Room v3 `VeiledCompassDatabase`, explicit `MIGRATION_1_2` and `MIGRATION_2_3`, `AdventureRepository`, JSON encoding/decoding, `UserSettingsStore` (`SharedPreferences`). |
| **Audio / Haptics** | `com.example.audio.*` | Android `SoundPool` / `Vibrator` | Sound effects and haptic feedback triggered from `EngineEvent` emissions. |
| **UI / Rendering** | `com.example.ui.*` | `game.*`, `data.*`, `audio.*`, Jetpack Compose, Material 3 | `GameViewModel` bridge, title/adventure/HUD/settings screens, `WorldCanvas`, `VisualAssetSystem`, `CharacterSpriteSystem`, `ViewportCulling`. |
| **Debug Isolation** | `src/debug/.../ui/` vs `src/release/.../ui/` | Debug may inspect diagnostics & isolated proof DB | All developer tools, Training Grounds selector UI, frame timing cards, sprite presentation toggles, and `DebugAdventureProof` live exclusively in `src/debug`. Release builds compile against no-op stubs in `src/release`. |

---

## 3. Authoritative Simulation Flow

1. **`GameViewModel`** runs the foreground simulation loop (clamping delta time to `0.05f` seconds and delaying ~16 ms between iterations). Backgrounding (`setGameplayForegrounded(false)`) or opening a modal freezes simulation time cleanly without losing input/modal state.
2. **`GameEngine.tick(dtRaw)`** executes in a strict, deterministic order:
   1. Clamp `dt = dtRaw.coerceIn(0.001f, 0.05f)` and advance `simulationElapsedSec`.
   2. Drain queued events and decay transient timers (tap highlight, screen shake, banner, elemental cooldowns, global/neutral cast locks, Composure, level-up notices).
   3. When live combat is active: advance combat clock, record wall-recovery input buffer, tick stagger and Stoneguard duration (natural expiry triggers no break/knockback).
   4. Handle training defeat reset timer, inter-wave timer, and dummy respawn timer when in Training Grounds.
   5. Move player using `CollisionSystem` (or advance active knockback/wall-impact recovery).
   6. Advance pending live cast wind-up and release when `remainingWindUpSec <= 0f`.
   7. Check zone exits (honoring reentry guards and Training Grounds encounter locks).
   8. Update ambient particles.
   9. Delegate projectile simulation and hits to **`ProjectileSystem.updateProjectiles(...)`**.
   10. When not in defeat hold, update ground effects and delegate enemy AI/attacks to **`TrainingEnemyUpdater.updateEnemies(...)`**.
   11. Drain newly queued events and decay floating combat texts.
   12. Emit immutable **`GameWorldFrame`** snapshots via `snapshot()` and **`EngineEvent`** lists for audio, haptics, and persistence hooks.
3. **Production vs. Training Isolation:**
   - **Production Adventure** uses explicit `EngineSessionMode.ADVENTURE`, resolving any saved room and entrance through `ZoneRegistry` via **`ProductionAdventureRoomResolver`** (no `13.1.01`-only check). Unavailable or invalid saved rooms/entrances fail safely without overwriting persisted data. It restores exact `actualHp` without auto-healing, spawns non-defeated placements with stable `placementId` via **`ProductionEncounterRuntime`**, emits `EngineEvent.ZoneChanged` for transition autosaving (`AdventureSessionController.enterRoom()`), attributes damage via `EnemyDamageLedger`, grants XP/training once per placement, uses `AdventureSessionController.resolveDefeat(...)` instead of training auto-reset, and strictly rejects synthetic debug equipment.
   - **Training Grounds** uses explicit `EngineSessionMode.TRAINING`, entering `DebugTrainingRoom` (`DEBUG_TRAINING`, `exits = emptyList()`) via `enterStandaloneTrainingGrounds()` without creating, reading, or mutating any production adventure record.
4. **Safety Snapshot & Tick Efficiency:** `GameViewModel` reuses the single `GameWorldFrame` returned by `activeEng.snapshot()` each tick to update `AdventureSessionController.updateSafetyContext(...)` with authoritative `isEncounterLocked`, `isEncounterWaveLocked`, `isDefeatPending`, `pendingWallRecoverySec`, committed-attack, displacement, and hostile-enemy flags.
5. **Environmental Interaction Flow & Rendering:** `EnvironmentSystem` (610 lines) acts as a slim runtime coordinator delegating to `EnvironmentPushing` (437 lines — terrain permissions, cardinal snapping with joystick forgiveness, configurable `0.15s` sustained contact delay, analog joystick magnitude scaling up to `0.35f` max speed factor, frame-rate-independent analytical `0.15s` acceleration ramp with immediate reset/stop on release, and cooldown-gated blocked feedback), `EnvironmentBallistics` (300 lines — swept quadratic ease-out launched-boulder impacts `v = (2D/T) * sqrt(1 - d/D)`, one-hit-per-launch enforcement, size-category rules where launched `MEDIUM` boulders pass through `SMALL` and **defeated** `MEDIUM+` creatures while stopping on **surviving** `MEDIUM+` creatures, breakable smashing, and projectile queries), `EnvironmentPuzzleAndRewards` (226 lines — plate occupancy, simultaneous continuous puzzle completion, reveal, line-of-sight/range-validated explicit pickup, and atomic/partial Aes pickup lifecycles), and `ContextualInteractionResolver` (325 lines — zero-allocation reusable target selection for `PICK_UP`, `TALK`, `READ`, `OPEN`, `RING`, `EXAMINE` with facing preference, hysteresis stability, range/LOS checks, duplicate pickup prevention, and bell ring cooldown deduplication). Transition-driven `EngineEvent.EnvironmentalAudioTriggered` hooks emit `BOULDER_MOVE_STARTED` / `BOULDER_MOVE_STOPPED` (plus `isAnyBoulderMoving()` state hook for future grinding SFX), cooldown-gated `BOULDER_BLOCKED`, `BRANCH_DESTROYED`, `PLATE_ACTIVATED` / `PLATE_RELEASED`, `REWARD_COLLECTED`, and `BELL_RUNG` (paired with synthesized `GameSoundEffect.BELL_CHIME` in `SoundFxManager`). Rewards are never auto-collected on tick; nearby eligible sparkles expose a generic `"Pick Up"` `ContextualInteractTarget` (no reward identity/amount leaked) rendered via a solid burnished-gold `178dp × 48dp` contextual button with bold dark charcoal text anchored `6dp` below the pyramid pad inside the existing `54dp` clearance. `GameViewModel` syncs `GameEngine.activeAdventurePermanent` immediately after breakable reveal, puzzle completion, reward collection, and transition commits so backtracking restores authoritative state. `EnvironmentRenderer` (553 lines) renders geometric fallbacks for water, bridges, restricted terrain, raised/depressed plates, boulders, breakables, animated white sparkling rewards, and temporary Gate B1.3 synthetic sign/bell/observer fixtures outside `WorldCanvas.kt` with zero draw-loop allocations. `TrainingEncounter.ENVIRONMENTAL_PRACTICE` extends water to both arena walls (`x = 80..382`, `478..780`), uses a `SizeCategory.MEDIUM` boulder (`96×96` visual, `48f` radius) at `y = 370f`, and places overlapping synthetic `DEBUG_ENV_SIGN` (`READ`), `DEBUG_ENV_BELL` (`RING`), and `DEBUG_ENV_OBSERVER` (`TALK`) fixtures clear of spawn/water/plates with zero production save writes.

---

## 4. Persistence & Migration Strategy

- **Database:** `VeiledCompassDatabase` (**Room v3**), storing only the `adventures` table (`AdventureEntity`).
- **Explicit Migrations (no destructive fallback):**
  - `MIGRATION_1_2`: Added `adventures` while preserving legacy v1 `campaigns`.
  - `MIGRATION_2_3`: Drops the retired `campaigns` table while preserving every existing `adventures` row untouched.
- **Record Structure:** One local offline record (`primary_adventure`) with monotonic `saveRevision`, `payloadFormatVersion`, `instanceId` (blocks stale pre-reset retries from resurrecting replaced saves), `permanentStateJson`, `resumeStateJson`, and `updatedAtMs`.
- **Settings:** Stored independently in `SharedPreferences` (`veiled_compass_prefs`) via `UserSettingsStore`.
- **Schema Export:** Exported under `app/schemas/com.example.data.VeiledCompassDatabase/`. Always run `:app:compileDebugKotlin` and `:app:compileReleaseKotlin` sequentially after schema changes to avoid parallel KSP write races on the schema JSON file.

---

## 5. How to Extend Safely

### Add a New Room
1. Define the room using `ZoneDefinition` with optional `dungeonId`, `sectionId`, `checkpointId`, `entrances` (`RoomEntrance`), `isLockedEncounter`, `isHometown`, `allowLiveCombat`, and `isOpeningDefeatExempt` (preferred: validated JSON loaded via `ZoneContentLoader` / `ZoneCatalogLoader`, supporting dotted IDs such as `13.1.02` via `ZoneIdRules`).
2. Assign stable `placementId` values to `EnemySpawn` entries and `targetEntranceId` to `ZoneExit` links. Verify `defaultSpawn`, entrance `spawnPos`, and every `exit.spawnPos` are unobstructed against `walkableRects` and `obstacles` (`ZoneContentValidator` checks this automatically).
3. Register or install rooms through `ZoneRegistry` (`RoomRegistry.installLoadedZones(...)` or an injected `MapZoneRegistry` in tests).
4. Add unit tests verifying geometry, entrances, exits, placement persistence, and save/resume transitions with `AdventureResumeState`.

### Add a New Enemy
1. Define an `EnemySpec` (preferred: validated JSON loaded via `EnemyContentLoader` / `EnemyCatalogLoader`; legacy `shardReward`, `rewardSigil`, and `unlocksStrongElement` fields remain deprecated compatibility placeholders until the MasterData creature schema import arrives).
2. Validate `id` format (`^[A-Za-z0-9_]+$`), positive stats, and boss/mini-boss exclusivity (`MapEnemyRegistry` enforces all invariants).
3. Supply runtime combat/reward profiles through `ProductionEnemyProfileResolver` and wire behavior through `EnemyAttackSystem` / `TrainingEnemyUpdater` rather than adding room- or enemy-specific branches to `GameEngine`.
4. Ensure defeat accounting records rewards through `EnemyDamageLedger`, `ExperienceRewardCalculator`, and persistent `placementId` / permanent victory IDs (never duplicate rewards on retry or backtrack).

### Add an Equipment Item
1. Define an `EquipmentItem` with slot and optional `WeaponCloseAttackModifiers` (applied only to `CLOSE_OFFENSIVE` abilities).
2. Keep ownership (`ownedIds`) separate from equipped state (`equippedBySlot`) inside `EquipmentLoadout`.
3. Enforce change restrictions via `evaluateEquipmentChangePermission(...)`. Keep debug/synthetic test items strictly inside `DEBUG_TRAINING`.

### Add Dialogue
1. Define `DialogueEntry` records linked by `interactableId`, `zoneId`, and `category` (`ELDER_DIALOGUE`, `PYRE_HERMIT`, or `LORE_TABLET`).
2. Validate via `DialogueContentLoader` / `MapDialogueRegistry` with expected `DialogueInteractableRef`s from the target rooms.

### Add a Visual Asset or Sprite Sheet
1. Place unscaled pixel/sprite assets in `app/src/main/res/drawable-nodpi/`.
2. Register the asset key in `VisualAssetSystem` (and frame/clip metadata in `CharacterSpriteSystem` for characters).
3. Reuse `VisualAssetCache` (bounded LRU with trim-memory eviction) and `ViewportCulling`. Preserve visual/collision independence.

---

## 6. Permanent Engineering Guidelines

1. **`GameEngine` coordinates systems; it should not accumulate every subsystem inline.** Prefer extracting focused modules (as done for `ProjectileSystem`, `TrainingEnemyUpdater`, and `GameEngineModels`).
2. **Data-driven JSON first.** Keep reusable Moshi loaders and strict validators for rooms, enemies, and dialogue rather than hardcoding large catalogs in Kotlin.
3. **Strict debug/release isolation.** Developer tools, diagnostic cards, synthetic gear, and proof databases belong strictly under `src/debug/`, behind the no-op `src/release/` boundary.
4. **Review files over 1,000 lines for modularization.** Current files exceeding 1,000 lines (as of **Gate B1.8.1** — 61 suites / 565 passing tests, 72 main Kotlin files / 30,616 lines, 5 debug files / 2,314 lines, 1 release file / 87 lines, 61 test files / 26,698 lines, debug APK 19,514,074 bytes):
   - `app/src/main/java/com/example/game/GameEngine.kt` (2,854 lines; +19 vs B1.8's 2,835 — forwarded `dt` to `environmentSystem.updatePlatesAndPuzzles(...)`, tracked `adventureCharacterLevel` / `GameWorldFrame.characterLevel` defaulting to `ExperienceCurve.CHARACTER_START_LEVEL = 0`, and emitted `xpLevelUpEventId` + `"Level Up! Lv. $nextLevel"` notice from authoritative `handleProductionEnemyDefeated` level deltas)
   - `app/src/main/java/com/example/ui/WorldCanvas.kt` (unchanged vs B1.8)
   - `app/src/main/java/com/example/game/adventure/AdventureSession.kt` (1,542 lines; +35 vs B1.8's 1,507 — buffered sub-second `pendingPlaytimeMs` flushed at `>= 1,000 ms` and before saves/transitions/pause/suspend/dialogue/defeats, and deduplicated unchanged `updateSafetyContext(...)` `_uiState` updates)
   - `app/src/main/java/com/example/game/content/ZoneContentLoader.kt` (unchanged vs B1.8)
   - `app/src/main/java/com/example/ui/GameViewModel.kt` (1,268 lines; unchanged vs B1.8)
   - `app/src/main/java/com/example/ui/GameHud.kt` (passed `characterLevel`, `simulationElapsedSec`, and `xpAnimationResetKey` to `VerticalStatusBar`)
5. **Preserve save compatibility.** Never use destructive Room migrations; add explicit `Migration(n, n+1)` classes, export schemas, and verify on-disk upgrades in Robolectric tests.
6. **Preserve simulation & control parity.** Do not alter combat timing, hitboxes, dt clamping (`0.05f`), effectiveness cycle (`Water > Fire > Air > Earth > Water`), or touch-target accessibility (`>= 48.dp`) without explicit design approval.
7. **Keep code readable, modular, and teachable.**
8. **Data-driven environmental schema & scalability.** See `/CONTENT_FORMAT.md` for optional `environment` JSON blocks, `RoomScopedIds` (`roomId:localId` with legacy unscoped read compatibility), declarative `PhaseAvailability`, and `ZoneValidationWarning` geometric fallbacks. Large-room scalability baseline (75×49 cells = 3,600×2,352 world units) is covered by `GateB16LargeRoomScalabilityTest`.
9. **Temporary World Preview boundary (Gate B1.7 / B1.8 / B1.8.1).** Debug-only playable World Preview (`PREVIEW.OP_1`..`PREVIEW.OP_5`, `PREVIEW.TOWN`) lives strictly in `app/src/debug/assets/world_preview.json`, `app/src/debug/java/com/example/ui/WorldPreviewSupport.kt`, and `app/src/debug/java/com/example/ui/DebugToolsHost.kt` (mirrored as no-ops in `src/release/`). Production uses only reusable hooks: `ObstacleRect.phaseCondition`, `CollisionSystem.findNearestUnblockedPosition(...)`, `WildlifeCritterDef`/`WildlifeCritterState` + `EngineEvent.RewardRevealed`, `CharacterSpriteSheetSpec.resolveFrame` display-box overrides (aspect ratio & foot anchor preserved; `allowOutsideTraining = false` default), `ViewportObstacleStats`, and `WorldPreviewLaunchConfig`. Ephemeral session state uses `InMemoryPreviewAdventureRepository` (isolated from production Room saves, Save Diagnostics, and Training Grounds). Removing the preview requires deleting only the debug asset/support files and no-op release stubs.
10. **Gate B1.8 / B1.8.1 Reusable Environmental, Progression & Responsiveness Contracts.**
    - **Destination boulder puzzles & smooth auto-settlement:** `PuzzleDef.requiredBoulderPositions`, `boulderDestinationTolerance` (global default `16f`), and optional `boulderSettleDurationSec` (global default `0f` for instant snap) complete once when boulders enter tolerance, immediately mark completion & lock (`MovableBoulderState.isSettled = true`), emit a single `BOULDER_SETTLED` (`GameSoundEffect.BOULDER_SETTLE`) + `PuzzleCompleted`, and attach `SettlingBoulder` when `boulderSettleDurationSec > 0f`. Active settling honors walkable/obstacle/terrain/prop collisions (no tunneling) and separates overlapping players safely (no trapping). In `world_preview.json`, only `pz_op2_north` and `pz_op2_south` set `boulderDestinationTolerance = 76` and `boulderSettleDurationSec = 0.30`.
    - **Pressure plate modes:** `PressurePlateMode.CONSTANT_PRESSURE` (default) vs `TOGGLE` (flips only on empty→occupied transition; never repeats while occupied). Runtime plate activation is decoupled from permanent puzzle completion. Transition audio emits `PLATE_ACTIVATED`/`PLATE_RELEASED` (`GameSoundEffect.STONE_CLICK`).
    - **Visit continuity & explicit retry checkpoints:** `ProductionAdventureRoomResolver.resolveVisitTransition(...)` is the single authority for dungeon visit persistence, defeat resets, and hometown arrival flagging. `resolveRetryCheckpointResume(...)` prefers explicit validated `retryCheckpointRoomId` / `retryCheckpointEntranceId`, then deterministic `checkpointId` matching sorted by `id`.
    - **Room-scoped enemy placements:** `EnemySpawn.resolvedPlacementId(zoneId, index)` scopes explicit IDs as `roomId:localId` via `RoomScopedIds` while keeping legacy unscoped read compatibility in `ProductionEncounterRuntime.spawnEnemiesForRoom` and `GameViewModel.sectionOrdinaryPlacements`.
    - **Single authoritative level-up healing, events & animated XP presentation:** `EngineEvent.ProductionEnemyDefeated.resolvedPermanentState` prevents duplicate level-up healing between `GameEngine` and `GameViewModel`. `handleProductionEnemyDefeated` emits `xpLevelUpEventId` and `levelUpNoticeText = "Level Up! Lv. $nextLevel"` (3.00s) from resolved level deltas (`ExperienceCurve.MIN_LEVEL = 0..50`). `CharacterXpAnimator.kt` (291 lines) drives `VerticalStatusBar` outside `GameEngine` from monotonic `simulationElapsedSec` deltas (`0.30s` delay, `0.80s` ordinary fill, `0.90s` level-up fill, `0.50s` gold max glow/burst, `0.60s` carryover, `3.00s` notice), coalescing consecutive rewards without resetting delay, snapping silently on init/restore/reset, and freezing on pause/background. `VerticalStatusBar` renders burnished-gold `Lv. X` directly beneath the track without shifting controls.
    - **Preview tick responsiveness:** `AdventureSessionController.tickPlaytime(...)` buffers sub-second increments (`PLAYTIME_UI_FLUSH_INTERVAL_MS = 1_000L`) and flushes exact ms on saves, room transitions, defeats, pause, suspension, dialogue, and title return; `updateSafetyContext(...)` skips `_uiState.update` when eligibility booleans are unchanged. `EnvironmentPushing.isTerrainPermitted(...)` skips non-restricting regions (e.g., `ALL_ALLOWED`) and checks point/circle overlaps inline with zero heap allocations.

---

## 7. Instructions for Future Coding Agents

- **Inspect before editing.** Read target files with `view_file` and follow existing conventions (`MVVM`, `StateFlow`, `collectAsStateWithLifecycle`, Material 3 theme tokens).
- **Never reintroduce retired legacy systems** (`WorldZones`, 15 legacy spells, `CampaignSave`, `CampaignRepository`, `PlayBillingManager`, or the Room `campaigns` table).
- **Do not modify `signingConfigs`** or `buildTypes.*.signingConfig` in `app/build.gradle.kts`.
- **Do not bypass `AdventureValidation`** (debug/synthetic IDs must remain rejected in production saves).
- **Verify changes thoroughly:**
  - Run `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain`
  - Run `./gradlew :app:compileReleaseKotlin --console=plain` **sequentially** (never in the same invocation as debug KSP when Room schemas change).
  - Compare simulation summary output lines (`OPENING_SEQUENCE_SIM_SUMMARY`, `TRAINER_SIM_SUMMARY`, `PEON_SIM_SUMMARY`, `A3_PEON_COMPARE`, `A31_NEUTRAL_LEVEL_SCALING`, `A31_DEFENSE_MITIGATION`, `ADVENTURE_JSON_SIZE_SUMMARY`) whenever combat, progression, or persistence code is touched.
- **No Git operations or backup folders.**
