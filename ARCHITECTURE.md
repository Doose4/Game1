# Veiled Compass — Architecture Guide

This document describes the **post-Gate B0.2** architecture of Veiled Compass after retiring the original 18-zone campaign, 15 legacy spells, legacy progression menus, Play Billing, and Room `campaigns` table.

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
│       ├── main/                         # Production code (62 .kt files, 22,023 lines)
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
│       │   │   │   ├── DebugTrainingRoom.kt     # Standalone Training Grounds definition
│       │   │   │   ├── TrainingCombat.kt        # Training enemy specs & spawn helpers
│       │   │   │   ├── adventure/        # AdventureSessionController, save/recovery policies
│       │   │   │   ├── combat/           # Live Neutral/Earth abilities, EnemyAttackSystem, ProjectileSystem,
│       │   │   │   │                     # TrainingEnemyUpdater, KnockbackSystem, Damage math
│       │   │   │   ├── content/          # Reusable Moshi JSON loaders & validators (Zone, Enemy, Dialogue)
│       │   │   │   ├── equipment/        # EquipmentLoadout, weapon modifiers, change permissions
│       │   │   │   ├── movement/         # CollisionSystem (circle-vs-walkable-rect & obstacle resolution)
│       │   │   │   └── progression/      # ExperienceCurve, ProgressionTrack, CharacterTraining,
│       │   │   │                         # CharacterStatsCalculator, EnemyDamageLedger, LevelUpResolver
│       │   │   └── ui/                   # Jetpack Compose UI, ViewModel, rendering & theme
│       │       │   ├── GameViewModel.kt  # Simulation loop coroutine, lifecycle freeze, modals, persistence wiring
│       │       │   ├── TitleScreen.kt    # Continue / New Adventure / Settings / Debug Tools entry
│       │       │   ├── AdventureOverlays.kt / AdventureSaveUi.kt / SettingsControls.kt
│       │       │   ├── GameHud.kt        # Live combat pyramid pad, status bars, banners
│       │       │   ├── VirtualJoystick.kt / VerticalStatusBar.kt / CombatPadConfig.kt
│       │       │   ├── WorldCanvas.kt    # Camera transform, floor/obstacle/entity/effect rendering
│       │       │   ├── rendering/        # VisualAssetSystem, CharacterSpriteSystem, ViewportCulling
│       │       │   └── theme/            # Color, Theme, Type
│       │   └── res/                      # Drawables (adaptive icon + tmp_* rendering proof sheets), XML values
│       ├── debug/                        # Debug-only tools (4 .kt files, 1,681 lines)
│       │   └── java/com/example/ui/
│       │       ├── DebugToolsHost.kt     # Developer Tools dialog, Training Grounds menu, proof host
│       │       ├── DebugAdventureProof.kt# Isolated file-backed DB save/recovery proof overlay
│       │       ├── DebugDiagnosticsCards.kt
│       │       └── DebugTrainingSelectorCard.kt
│       ├── release/                      # Release no-op boundary (1 .kt file, 56 lines)
│       │   └── java/com/example/ui/
│       │       └── DebugToolsHost.kt     # No-op stubs (isAvailable = false)
│       └── test/                         # Local JVM + Robolectric suites (49 .kt files, 468 tests)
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
   - **Production Adventure** enters `OpeningAdventureRoom` (`13.1.01`) via `enterAdventureRoom(permanentState, resumeState)`. It restores exact `actualHp` without auto-healing and strictly rejects synthetic debug equipment.
   - **Training Grounds** enters `DebugTrainingRoom` (`DEBUG_TRAINING`, `exits = emptyList()`) via `enterStandaloneTrainingGrounds()` without creating, reading, or mutating any production adventure record.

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
1. Define the room using `ZoneDefinition` (preferred: validated JSON loaded via `ZoneContentLoader` / `ZoneCatalogLoader`, supporting dotted IDs such as `13.1.02` via `ZoneIdRules`).
2. Verify `defaultSpawn` and every `exit.spawnPos` are unobstructed against `walkableRects` and `obstacles` (`ZoneContentValidator` checks this automatically).
3. Register or install rooms through `ZoneRegistry` (`RoomRegistry.installLoadedZones(...)` or an injected `MapZoneRegistry` in tests).
4. Add unit tests verifying geometry, exits, and save/resume transitions with `AdventureResumeState`.

### Add a New Enemy
1. Define an `EnemySpec` (preferred: validated JSON loaded via `EnemyContentLoader` / `EnemyCatalogLoader`).
2. Validate `id` format (`^[A-Za-z0-9_]+$`), positive stats, and boss/mini-boss exclusivity (`MapEnemyRegistry` enforces all invariants).
3. Wire behavior through `EnemyAttackSystem` / `TrainingEnemyUpdater` rather than adding ad-hoc logic to `GameEngine`.
4. Ensure defeat accounting records rewards through `EnemyDamageLedger` and permanent victory IDs (never duplicate rewards on retry).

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
4. **Review files over 1,000 lines for modularization.** Current files exceeding 1,000 lines (flagged for incremental decomposition in future gates):
   - `app/src/main/java/com/example/game/GameEngine.kt` (2,085 lines — reduced from 3,777 in B0.2)
   - `app/src/main/java/com/example/ui/WorldCanvas.kt` (1,576 lines)
   - `app/src/main/java/com/example/game/adventure/AdventureSession.kt` (1,252 lines)
   - `app/src/main/java/com/example/ui/GameHud.kt` (1,003 lines)
5. **Preserve save compatibility.** Never use destructive Room migrations; add explicit `Migration(n, n+1)` classes, export schemas, and verify on-disk upgrades in Robolectric tests.
6. **Preserve simulation & control parity.** Do not alter combat timing, hitboxes, dt clamping (`0.05f`), effectiveness cycle (`Water > Fire > Air > Earth > Water`), or touch-target accessibility (`>= 48.dp`) without explicit design approval.
7. **Keep code readable, modular, and teachable.**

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
