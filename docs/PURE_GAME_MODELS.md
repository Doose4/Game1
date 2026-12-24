# Pure Game Models & ARGB Color Separation (for C++ Developers Learning Kotlin)

## 1. Purpose

Step 3 removes **all** Jetpack Compose and Android UI dependencies (`androidx.compose.ui.graphics.Color`, `com.example.ui.theme.*`) from `com.example.game.*`.

Game state, zones, elements, exits, interactables, particles, and combat floating text now store colors as **pure-Kotlin 32-bit ARGB `Long` literals** (`0xAARRGGBBL`), while Compose `Color` conversion lives strictly in the presentation layer (`com.example.ui`).

---

## 2. What Changed

### New Files
- **`app/src/main/java/com/example/game/GamePalette.kt`**: Pure-Kotlin `const val` 32-bit ARGB `Long` constants matching `ui/theme/Color.kt` bit-for-bit (`BURNISHED_GOLD`, `MUTED_STEEL`, `AIR_YELLOW`, `WATER_BLUE`, `FIRE_RED`, `EARTH_GREEN`, `NEUTRAL_GRAY`, `CRIMSON_DANGER`, `EMERALD_VITAL`).
- **`app/src/main/java/com/example/ui/UiColorAdapters.kt`**: Presentation-layer adapter helpers:
  - `Long.toComposeColor(): Color`
  - `ElementType.composeColor: Color`

### Updated Game & Content Files (now UI-independent)
- **`GameModels.kt`**: Renamed `ZoneExit.accentColor`, `InteractableNode.accentColor`, `FloatingText.color`, and `AmbientParticle.color` to `*Argb: Long`.
- **`ElementAndSpells.kt`**: Replaced `ElementType.color: Color` with `colorArgb: Long = GamePalette.*`.
- **`WorldZones.kt`**, **`WorldZonesNorthEast.kt`**, **`WorldZonesWestSouth.kt`**: Replaced `ZoneDefinition.groundBaseColor`, `groundAccentColor`, and `particleColor` with `*ColorArgb: Long`, using `0xAARRGGBBL` hex literals and `GamePalette.*` constants across all 18 zones.
- **`GameEngine.kt`**: Updated `spawnFloatingText(..., colorArgb: Long)` and all emission sites to use `GamePalette.*`, `element.colorArgb`, and `zone.particleColorArgb`.

### Updated UI Consumers (`com.example.ui`)
- **`WorldCanvas.kt`**, **`GameHud.kt`**, **`GameOverlays.kt`**: Convert `.*Argb` via `.toComposeColor()` and read `element.composeColor` at render time. Theme-only colors inside UI files (`ObsidianVoid`, `BurnishedGold`, etc.) remain unchanged in `com.example.ui.theme`.

---

## 3. Kotlin-to-C++ Mental Model

In C++, keeping your simulation library free of SDL/DirectX/ImGui headers is achieved by storing raw `uint32_t` ARGB integers (`0xFFE5B85B`) in simulation structs and converting at the renderer boundary.

Kotlin has no `constexpr uint32_t` literal syntax that plugs cleanly into Compose's `Color(Long)` constructor without signed/unsigned conversion, so Kotlin uses signed 64-bit `Long` literals (`0xFFE5B85BL`) whose lower 32 bits match `0xAARRGGBB` identically:
- `0xFF` = Alpha (255, fully opaque)
- `0xE5` = Red, `0xB8` = Green, `0x5B` = Blue
- `Color(argbLong)` reads those exact 32 bits with zero rounding or color-space drift.

Kotlin extension functions (`fun Long.toComposeColor()`) act like free non-member helper functions in a separate header (`UiColorAdapters.kt`): `com.example.game` never includes or depends on them.

---

## 4. How This Prepares for Future JSON Content

Because `ZoneDefinition`, `ZoneExit`, `InteractableNode`, and `ElementType` no longer reference Compose `Color` objects:
1. All world/zone data can be serialized/deserialized cleanly on any JVM or Kotlin layer without initializing Android UI or Compose.
2. Future JSON files can store hex strings such as `"#FFE5B85B"` or `"0xFFE5B85B"`, parse them into `Long` (`java.lang.Long.decode` / `toLong(16)`), and pass them straight into `ZoneDefinition` without touching rendering code.
3. No JSON loader was added in this step so behavior and existing hardcoded data remain unchanged and easy to review.

---

## 5. Verification

```bash
./gradlew :app:assembleDebug --console=plain
./gradlew :app:testDebugUnitTest --console=plain
```

- `ColorMappingTest.kt` checks 32-bit `toArgb()` parity for every `GamePalette` entry against `ui/theme/Color.kt`, `Long.toComposeColor()` channel fidelity, and opaque `0xFF` ARGB round-trips across all 5 elements and 18 zones.
- `GameEngineTest.kt` (`colors_matchExactArgbValuesAcrossElementsZonesAndRuntimeEffects`) verifies runtime particles, floating combat text, and zone/element colors.
