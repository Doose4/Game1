# DamageCalculator Architecture Notes (for C++ Developers Learning Kotlin)

## 1. Purpose

`DamageCalculator` (`app/src/main/java/com/example/game/combat/DamageCalculator.kt`) centralizes all combat damage, spell-evolution scaling, cooldown calculation, and mitigation formulas previously inline in `GameEngine.kt`.

It is **100% pure Kotlin**: it imports only `kotlin.math.max` and takes primitive parameters (`Int`, `Float`, `Boolean`), with zero dependencies on Android, Jetpack Compose, Room, `CampaignSave`, `ElementType.color`, or `ZoneDefinition`.

---

## 2. What Changed

### Before (inline inside `GameEngine.kt`)
- `computePlayerSpellDamage`, `scaledRange`, `scaledRadius` were private `GameEngine` methods reading `this.potencyMultiplier`.
- Cooldown calculation (`0.45f` / `0.22f` floors), Neutral status upgrade (`rank >= 2 -> SUNDER`), twin/split damage multipliers (`0.55f`, `0.58f`), Fire self-burn floors (`6` for explosion vs. `5` for telegraph), enemy damage (`0.58f` Tyranny, `typeMult`, `1.30f` Sunder), and player `WARD` mitigation (`0.60f`) were spread across `castSpell`, `triggerFireExplosion`, `updateGroundEffects`, `damageEnemy`, and `damagePlayer`.

### After (Step 2)
- All pure numeric formulas live in `object DamageCalculator` and `data class CooldownPair(fullSec, halfSec)`.
- `GameEngine.kt` keeps its public API unchanged and preserves its private forwarding helpers (`computePlayerSpellDamage`, `scaledRange`, `scaledRadius`).
- Exact `Float` constants, multiplication order, `.toInt()` truncation behavior, and distinct Fire self-burn minimum floors (`FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE = 6`, `FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE = 5`) are preserved verbatim.

### Kotlin-to-C++ Mental Model
In Kotlin, `object DamageCalculator` behaves like a C++ `namespace` of `inline`/`constexpr`-backed pure functions returning `int`, `float`, `bool`, or a small `struct CooldownPair { float fullSec; float halfSec; };`. Because it holds no mutable state (`this`), callers pass explicit inputs such as `potencyMultiplier` and `typeMultiplier`.

---

## 3. Extracted Functions

- **`computeSpellCooldowns(baseCooldownSec, hasteMultiplier)`** → `(baseCooldownSec * hasteMultiplier).coerceAtLeast(0.45f)` and half-lock `(fullCd * 0.5f).coerceAtLeast(0.22f)`.
- **`computePlayerSpellDamage(baseDamage, isNeutral, neutralRank, potencyMultiplier)`** → applies Neutral boss-rank multipliers (`1.0f`, `1.22f`, `1.35f`, `1.50f`, `1.65f + (rank - 4) * 0.12f`) in exact `(base * potency * neutral).toInt().coerceAtLeast(1)` order.
- **`scaledRange(baseRangeUnits, isNeutral, neutralRank)`** & **`scaledRadius(baseRadiusUnits, isNeutral, neutralRank)`** → scales Neutral range at ranks `1`, `2`, `3+` (`1.18f`, `1.24f`, `1.32f`) and Neutral radius at rank `3+` (`1.35f`).
- **`shouldUpgradeNeutralToSunder(isNeutral, neutralRank, hasBaseStatus)`** → upgrades statusless Neutral spells (`Arcane Cut`) to `SUNDER` at rank `>= 2`.
- **`computeEnemyDamage(rawDamage, typeMultiplier, inTyranny, isSundered)`** → computes `max(1, (rawDamage * tyrannyMult * typeMultiplier * sunderMult).toInt())`.
- **`computePlayerIncomingDamage(rawDamage, hasWard)`** → applies `0.60f` Earth Ward mitigation with a minimum of `1` damage.
- **`computeScaledSubDamage(damage, multiplier, minDamage)`** → computes split/follow-up spell damage and Fire self-burn (`0.25f` with distinct `6` vs. `5` floors).

---

## 4. Modifying and Testing Later

- **Tuning combat balance:** Update constants/formulas in `DamageCalculator.kt` without touching UI, rendering, or save data.
- **Direct formula tests:** Add pure-JVM unit tests in `app/src/test/java/com/example/DamageCalculatorTest.kt`.
- **Full verification:**
  ```bash
  ./gradlew :app:assembleDebug --console=plain
  ./gradlew :app:testDebugUnitTest --console=plain
  ```
