# Spell Content JSON Pipeline (Step 4a)

## 1. Purpose

Step 4a introduces the first external JSON content file (`app/src/main/assets/content/spells.json`) together with a Moshi-backed loader and validator (`SpellContentLoader.kt`), while keeping the existing hardcoded `SpellCatalog` active in `GameEngine` and `GameViewModel` until runtime integration is approved.

---

## 2. Files Added

- **`app/src/main/assets/content/spells.json`**: Holds all 15 spell definitions (`air_fast` through `neutral_strong`) with `schemaVersion: 1`.
- **`app/src/main/java/com/example/game/content/SpellContentLoader.kt`**:
  - `SpellsFileDto` / `SpellJsonDto` (nullable fields + raw enum strings so missing/invalid entries produce clear diagnostics instead of failing silently).
  - `ContentValidationError(file, spellId, field, message)` and `ContentValidationException`.
  - `SpellContentLoader.loadFromJson(...)` and `loadFromStream(...)` using Moshi `1.15.2` (`KotlinJsonAdapterFactory`).
  - `SpellContentValidator.validateAndConvert(...)` checking schema version, required fields, enum names, positive/non-negative bounds, `PROJECTILE` speed `> 0`, duplicate spell IDs, duplicate `(element, tier)` slots, and missing slots across all 15 `(ElementType, SpellTier)` pairs.
- **`app/src/test/java/com/example/SpellContentLoaderTest.kt`**: Covers valid JSON, optional field defaults, malformed syntax, type mismatches, bad schema version, invalid enum names, missing fields, numeric bounds, duplicate IDs/slots, and missing spell slots.
- **`app/src/test/java/com/example/SpellCatalogParityTest.kt`**: Verifies exact field-by-field parity between `spells.json` and `SpellCatalog.allSpells`.

---

## 3. Verification

```bash
./gradlew :app:assembleDebug --console=plain
./gradlew :app:testDebugUnitTest --console=plain
```
