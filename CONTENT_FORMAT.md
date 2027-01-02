# Veiled Compass — Room & Environmental Content Format

This document defines the active JSON content schema parsed by `ZoneContentLoader` and validated by `ZoneContentValidator` / `EnvironmentContentValidator` (pure-Kotlin Moshi pipeline, `schemaVersion = 1`).

No Excel conversion, MasterData import, or production dungeon rooms are implied here. Adding a new valid room to `zones.json` requires **no changes to `GameEngine.kt`**.

---

## 1. Root Document (`ZonesFileDto`)

| Field | Type | Required | Description |
| --- | --- | --- | --- |
| `schemaVersion` | `Int` | Yes | Must be `1`. |
| `zones` | `Array<Zone>` | Yes | Non-empty array of room definitions. |

---

## 2. Coordinates, Units & Identifiers

- **World coordinates:** Continuous 2D world units (`Float`, finite). Provisional grid reference is `48` world units per cell.
- **Rectangles:** `{ "x": Float, "y": Float, "width": Float (>0), "height": Float (>0) }`.
- **Points / Vectors:** `{ "x": Float, "y": Float }`.
- **Colors:** 32-bit ARGB hex strings matching `^#[0-9A-Fa-f]{8}$` (e.g. `"#FF151926"`).
- **Zone IDs:** Pattern `^[A-Za-z0-9_.]+$` (must be globally unique).
- **Room-scoped environmental & non-dialogue IDs:**
  - Local IDs (`boulder`, `breakable`, `plate`, `puzzle`, `reward`, `terrainRegion`, and non-dialogue `interactable`) only need to be unique **within their room**.
  - Different rooms may safely reuse local IDs such as `PUZ_01`, `REW_01`, or `SIGN_01`.
  - When persisted through `AdventureSessionController` with `roomId`, puzzle/reward IDs are stored as `roomId:localId` (using `RoomScopedIds`). Reads match **both** `roomId:localId` and legacy unscoped `localId` for backward compatibility.
  - Explicit enemy `placementId` values are also scoped at runtime via `EnemySpawn.resolvedPlacementId(zoneId, index)` as `roomId:localId` (uniqueness validated per room; legacy unscoped saved IDs remain readable on spawn and section-retry clearing).
  - Dialogue/lore interactables (`type` in `MapDialogueRegistry.DIALOGUE_INTERACTABLE_TYPES`) remain globally unique and validated against `expectedDialogueRefs`.
- **Forbidden prefixes in production `placementId`:** `DEBUG_` and `SYNTHETIC_` (enforced by `AdventureValidation.isForbiddenDebugId`).

---

## 3. Zone Definition (`ZoneJsonDto`)

### Required Fields
- `id`: unique zone ID
- `title`, `subtitle`, `difficultyLabel`: non-blank strings
- `worldWidth`, `worldHeight`: positive finite floats
- `groundBaseColor`, `groundAccentColor`, `particleColor`: ARGB hex
- `defaultSpawn`: `Vec2` (must not be blocked for player radius `18f`)
- `walkableRects`: non-empty array of `RoomRect`
- `obstacles`: array of `{ x, y, width, height, kind, visualKey? }`
- `exits`: array of `{ label, direction, position, radius, targetZone, spawnPos, accentColor, targetEntranceId? }`
- `interactables`: array of `InteractableNode`
- `enemySpawns`: array of `{ enemyId|id|archetype, position, placementId? }`

### Optional Fields
- `virtueTheme` (default `""`)
- `isSafeZone` (default `false`), `isLockedEncounter` (default `false`), `isHometown` (default `false`), `allowLiveCombat` (default `true`), `isOpeningDefeatExempt` (default `false`)
- `dungeonId`, `sectionId`, `checkpointId`, `floorVisualKey`
- `retryCheckpointRoomId`, `retryCheckpointEntranceId`: optional explicit defeat-retry target room and entrance (validated if provided; falls back deterministically to `checkpointId` matching sorted by ascending `id`, preferring hometown then safe zones)
- `entrances`: array of `{ id, spawnPos, facing? }` (`id` unique per room; `spawnPos` validated unblocked; `facing` defaults to `(0, -1)`)
- `environment`: optional `EnvironmentJsonDto` (defaults to `RoomEnvironmentDef.EMPTY`)
- Retained compatibility placeholders: `isLairCorruptionActive`, `compassOrder`, `compassDescription`, `compassRegion`

### Interactable Node (`InteractableNodeJsonDto`)
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room (globally unique only for dialogue types) |
| `label` | `String` | Yes | — |
| `type` | `InteractableType` | Yes | — |
| `position` | `Vec2` | Yes | — |
| `radius` | `Float (>0)` | Yes | — |
| `accentColor` | `ARGB Hex` | Yes | — |
| `interactionVerb` | `InteractionVerb` | No | Derived by `ContextualInteractionResolver` (`PICK_UP`, `TALK`, `READ`, `OPEN`, `RING`, `EXAMINE`) |
| `phaseCondition` | `String` | No | `null` / `"ALL"` (always active) |
| `visualKey` | `String` | No | `null` (geometric fallback if omitted or missing) |

---

## 4. Optional `environment` Block (`EnvironmentJsonDto`)

All sub-arrays are optional and default to empty. Physical collision geometry, `visualBounds`, and `sizeCategory` (`SMALL`, `MEDIUM`, `LARGE`, `MASSIVE`) are strictly independent.

### 4.1 `terrainRegions`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `rect` | `RoomRect` | Yes | — |
| `kind` | `TerrainKind` | No | `SOLID_GROUND` (`SOLID_GROUND`, `BRIDGE`, `WATER_HAZARD`, `RESTRICTED`) |
| `permissionPreset` | `String` | No | Derived from `kind` (`ALL_ALLOWED`, `BRIDGE`, `IMPASSABLE`) |
| `permission` | `{ allowPlayer?, allowEnemy?, allowBoulder? }` | No | Overrides preset (each defaults to `true`) |
| `visualKey` | `String` | No | Geometric fallback |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

### 4.2 `boulders`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `initialPos` | `Vec2` | Yes | — |
| `collisionRadius` | `Float (>0)` | No | `22.0` |
| `sizeCategory` | `SizeCategory` | No | `MEDIUM` |
| `visualBounds` | `{ width (>0)?, height (>0)?, spriteKey? }` | No | `48 × 48` |
| `puzzleId` | `String` | No | Must exist in `environment.puzzles` |
| `completedPos` | `Vec2` | No | Single designated completion spot |
| `completedPositions` | `Array<Vec2>` | No | One or more valid completion spots (validated unblocked & boulder-permitted) |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

### 4.3 `breakables`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `kind` | `EnvironmentalObjectKind` | No | `BREAKABLE_BRANCH` (`BREAKABLE_BRANCH`, `BREAKABLE_BRAMBLE`) |
| `position` | `Vec2` | Yes | — |
| `collisionRadius` | `Float (>0)` | No | `20.0` |
| `sizeCategory` | `SizeCategory` | No | `SMALL` |
| `visualBounds` | `VisualBounds` | No | `44 × 44` |
| `revealedRewardId` | `String` | No | Must exist in `environment.rewards` |
| `puzzleId` | `String` | No | Must exist in `environment.puzzles` |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

### 4.4 `plates`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `position` | `Vec2` | Yes | — |
| `radius` | `Float (>0)` | No | `24.0` |
| `visualBounds` | `VisualBounds` | No | `50 × 50` |
| `puzzleId` | `String` | No | Must exist in `environment.puzzles` |
| `allowPlayer` / `allowEnemy` / `allowBoulder` | `Boolean` | No | `true` / `true` / `true` |
| `activationMode` | `PressurePlateMode` | No | `CONSTANT_PRESSURE` (`CONSTANT_PRESSURE` or `TOGGLE`; `TOGGLE` flips only on empty→occupied transition) |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

### 4.5 `rewards`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `position` | `Vec2` | Yes | — |
| `radius` | `Float (>0)` | No | `24.0` |
| `visualBounds` | `VisualBounds` | No | `32 × 32` |
| `aesAmount` | `Long (>=0)` | No | `0` |
| `startsHidden` | `Boolean` | No | `true` if `revealedByBreakableId` or `revealedByPuzzleId` is set, else `false` |
| `revealedByBreakableId` | `String` | No | Must exist in `environment.breakables` |
| `revealedByPuzzleId` | `String` | No | Must exist in `environment.puzzles` |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

### 4.6 `puzzles`
| Field | Type | Required | Default |
| --- | --- | --- | --- |
| `id` | `String` | Yes | Unique per room |
| `requiredPlateIds` | `Array<String>` | Conditional | Must be non-empty unless `requiredBoulderPositions` is non-empty; no duplicates; each must exist in `environment.plates` |
| `requiredBoulderPositions` | `Map<boulderId, Vec2>` | No | Optional destination-based completion targets; every key must exist in `environment.boulders`; every position validated unblocked & boulder-permitted. Completing settles & locks the boulder. |
| `boulderDestinationTolerance` | `Float (>0)` | No | `16.0` (radius tolerance around each required destination) |
| `boulderSettleDurationSec` | `Float (>=0)` | No | `0.0` (finite duration in seconds for smooth eased auto-settlement into `completedBoulderPositions` once tolerance is entered; `0.0` snaps immediately) |
| `continuousOccupancy` | `Boolean` | No | `true` |
| `permanent` | `Boolean` | No | `true` |
| `completedBoulderPositions` | `Map<boulderId, Vec2>` | No | Every key must exist in `environment.boulders`; every position validated unblocked & boulder-permitted |
| `revealedRewardId` | `String` | No | Must exist in `environment.rewards` |
| `prerequisitePuzzleIds` | `Array<String>` | No | Must exist in `environment.puzzles`; no self-loops or cycles |
| `phaseCondition` | `String` | No | `null` / `"ALL"` |

---

## 5. Declarative Phase Availability

`phaseCondition` accepts:
- Omitted / `null` / `""` / `"ALL"` — always active.
- Any declarative phase token (e.g. `"INTRO_PHASE"`, `"POST_SURGE"`). Active when present in the engine's effective phase set (`setWorldPhases(...)` or `AdventurePermanentState.progressionIds`). No story flags are hardcoded in `GameEngine`.

Temporarily inactive objects keep their runtime state intact across phase switches and are filtered out of collision, pushing, puzzle completion, interaction selection, tap reveal, and rendering.

---

## 6. Validation Errors vs Fallback Warnings

### Fatal Errors (`ZoneValidationException`, naming `file`, `zoneId`, `field`)
- Duplicate zone IDs, duplicate entrance IDs, duplicate local IDs in any environmental list, duplicate dialogue IDs across zones
- Missing references (`targetZone`, `targetEntranceId`, `puzzleId`, `requiredPlateIds`, `revealedRewardId`, `revealedByBreakableId`, `revealedByPuzzleId`, `prerequisitePuzzleIds`, `completedBoulderPositions` keys)
- Self-referential or circular `prerequisitePuzzleIds` (DFS cycle detection)
- Non-finite floats (`NaN`, `Infinity`) or non-positive widths/heights/radii
- Unknown enum values (`TerrainKind`, `permissionPreset`, `SizeCategory`, `EnvironmentalObjectKind`, `InteractionVerb`, `InteractableType`)
- Negative `aesAmount`
- Blocked `defaultSpawn`, `entrance.spawnPos`, or `exit.spawnPos`
- Completed boulder position blocked by void/obstacle or overlapping boulder-restricted terrain (e.g. bridge or water)

### Non-Fatal Warnings (`ZoneValidationWarning`)
- Unknown optional `floorVisualKey`, `visualKey`, or `spriteKey` (when `knownVisualKeys` is supplied) — safely falls back to geometric rendering.
- Player-permitted `BRIDGE` terrain overlapping player-impassable terrain in compatible phases — alerts authors that `EnvironmentPushing.isTerrainPermitted` will reject traversal until impassable regions are split around the bridge.
- Enemy spawn omitting an explicit `placementId` — alerts authors that the loader is synthesizing a positional fallback ID instead of a stable room-scoped identifier.

---

## 7. Complete Example Room

```json
{
  "schemaVersion": 1,
  "zones": [
    {
      "id": "SYN_HALL_01",
      "title": "Outer Hall",
      "subtitle": "Example Room",
      "difficultyLabel": "Safe",
      "worldWidth": 960,
      "worldHeight": 576,
      "groundBaseColor": "#FF202633",
      "groundAccentColor": "#FF39465E",
      "particleColor": "#FF9EB2D6",
      "defaultSpawn": { "x": 144, "y": 288 },
      "isSafeZone": true,
      "walkableRects": [{ "x": 0, "y": 0, "width": 960, "height": 576 }],
      "obstacles": [],
      "entrances": [
        { "id": "west_door", "spawnPos": { "x": 144, "y": 288 }, "facing": { "x": 1, "y": 0 } },
        { "id": "east_door", "spawnPos": { "x": 816, "y": 288 }, "facing": { "x": -1, "y": 0 } }
      ],
      "exits": [],
      "interactables": [
        {
          "id": "SIGN_01",
          "label": "Weathered Sign",
          "type": "INTERACTION_SIGN",
          "position": { "x": 240, "y": 200 },
          "radius": 28,
          "accentColor": "#FFD4B26A",
          "interactionVerb": "READ",
          "phaseCondition": "ALL"
        }
      ],
      "enemySpawns": [],
      "environment": {
        "terrainRegions": [
          {
            "id": "BRIDGE_01",
            "rect": { "x": 432, "y": 240, "width": 96, "height": 96 },
            "kind": "BRIDGE",
            "permissionPreset": "BRIDGE"
          }
        ],
        "boulders": [
          {
            "id": "BLD_01",
            "initialPos": { "x": 300, "y": 288 },
            "collisionRadius": 22,
            "sizeCategory": "MEDIUM",
            "visualBounds": { "width": 48, "height": 56, "spriteKey": "missing_optional_art" },
            "puzzleId": "PUZ_01",
            "completedPositions": [
              { "x": 640, "y": 220 },
              { "x": 640, "y": 360 }
            ]
          }
        ],
        "plates": [
          { "id": "PLT_01", "position": { "x": 640, "y": 220 }, "radius": 24, "puzzleId": "PUZ_01" }
        ],
        "rewards": [
          {
            "id": "REW_01",
            "position": { "x": 740, "y": 288 },
            "aesAmount": 12,
            "revealedByPuzzleId": "PUZ_01"
          }
        ],
        "puzzles": [
          {
            "id": "PUZ_01",
            "requiredPlateIds": ["PLT_01"],
            "continuousOccupancy": true,
            "permanent": true,
            "completedBoulderPositions": { "BLD_01": { "x": 640, "y": 220 } },
            "revealedRewardId": "REW_01"
          }
        ]
      }
    }
  ]
}
```

---

## 8. Adding a New Room Without Editing `GameEngine.kt`

1. Append the room definition (plus any optional `environment` block) to the JSON file loaded by `ZoneCatalogLoader.loadIntoCatalogOrFallback(...)`.
2. Ensure all `entrances`, `exits`, `targetEntranceId`s, and environmental references resolve cleanly.
3. Call `ZoneCatalogLoader.loadIntoCatalogOrFallback(...)` at startup (or pass custom `ZoneRegistry` into `GameEngine` in tests). `RoomRegistry`, `EnvironmentSystem`, `ContextualInteractionResolver`, and `WorldCanvas` handle room transitions, collisions, puzzle completion, phase visibility, and fallback rendering automatically.
