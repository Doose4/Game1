# CollisionSystem Architecture Notes (for C++ Developers Learning Kotlin)

## 1. Purpose

`CollisionSystem` (`app/src/main/java/com/example/game/movement/CollisionSystem.kt`) isolates all 2D movement collision, obstacle AABB blocking, and walkable-bounds clamping from `GameEngine`.

It is **100% pure Kotlin**: it imports only `Vec2`, `RoomRect`, and `ObstacleRect`, with zero Android SDK, Jetpack Compose, or `ZoneDefinition` dependencies.

---

## 2. What Changed

### Before (inside `GameEngine.kt`)
Four private methods lived inside `GameEngine.kt` (lines 1206–1253) and read `this.zone` directly as implicit member state:
- `moveWithCollision(pos, radius, delta)`
- `clampToZoneShape(pos, margin = 26f)`
- `isPointInsideWalkableShape(pos, radius)`
- `isPointBlocked(pos, radius)`

### After (Increment 1)
- All collision math now lives in `object CollisionSystem` as stateless functions taking explicit geometry inputs (`worldWidth`, `worldHeight`, `walkableRects`, `obstacles`).
- `GameEngine.kt` keeps private 1-line forwarding wrappers (`moveWithCollision`, `clampToZoneShape`, `isPointInsideWalkableShape`, `isPointBlocked`) so all 13 internal callers and the entire public API stay unchanged.

### Kotlin-to-C++ Mental Model
In Kotlin, `object CollisionSystem { ... }` is a singleton with no mutable fields—effectively the same as a C++ `namespace CollisionSystem` containing stateless free functions and `constexpr` constants:

```cpp
namespace CollisionSystem {
    inline constexpr float DEFAULT_WALKABLE_MARGIN = 4.0f;
    inline constexpr float DEFAULT_CLAMP_MARGIN    = 26.0f;

    Vec2 moveWithCollision(Vec2 pos, float radius, Vec2 delta,
                           const std::vector<RoomRect>& walkableRects,
                           const std::vector<ObstacleRect>& obstacles);
}
```

Passing `walkableRects` and `obstacles` explicitly instead of `ZoneDefinition` avoids pulling UI fields (`Color` properties on `ZoneDefinition`, `ZoneExit`, `InteractableNode`, and `ElementType`) into collision code.

---

## 3. How the Algorithms Work

1. **`isPointInsideWalkableShape(pos, radius, walkableRects)`**  
   Samples 5 points: center `(x, y)` plus 4 cardinal perimeter probes `(x ± radius, y)` and `(x, y ± radius)`. Every probe must lie inside at least one `RoomRect` inset by `DEFAULT_WALKABLE_MARGIN` (`4f`). Because each probe can match a *different* `RoomRect`, overlapping rectangles seamlessly join into L-shapes, cross plazas, or bridges.

2. **`isPointBlocked(pos, radius, walkableRects, obstacles)`**  
   - First rejects any position whose 5-point footprint exits `walkableRects`.
   - Next checks each `ObstacleRect` AABB by clamping `(pos.x, pos.y)` to `[obs.x, obs.x + obs.width]` × `[obs.y, obs.y + obs.height]` to find the nearest point on the box. If `dx² + dy² < radius²`, the circle overlaps the obstacle.

3. **`moveWithCollision(pos, radius, delta, walkableRects, obstacles)`**  
   Uses **axis-separated resolution**: tests `X` (`pos.x + delta.x, pos.y`) first, then tests `Y` (`afterX.x, afterX.y + delta.y`). If one axis hits a wall or obstacle while pushing diagonally, the other axis still advances, giving smooth wall sliding.

4. **`clampToZoneShape(pos, worldWidth, worldHeight, walkableRects, margin)`**  
   Clamps `pos` into `[margin, worldSize - margin]` (`margin = 26f` by default). If that point lands in non-walkable void space (checked with an `8f` probe radius), it finds the nearest `RoomRect` and clamps the point inside that rectangle's inset bounds. Used for spawn safety and targeted AoE spell placement.

---

## 4. Modifying and Testing Collision Behavior Later

- **Tuning margins or collision logic:** Edit `CollisionSystem.kt` directly (no UI or `GameEngine` signature changes needed unless adding a new parameter).
- **Direct geometry unit tests:** Add fast, zero-Android tests in `app/src/test/java/com/example/CollisionSystemTest.kt`.
- **Engine integration tests:** Keep or extend tests in `app/src/test/java/com/example/GameEngineTest.kt` to verify player sliding, doorway/seam traversal, projectile obstacle hits, and AoE clamping inside real zones.
- **Run full verification locally:**
  ```bash
  ./gradlew :app:assembleDebug --console=plain
  ./gradlew :app:testDebugUnitTest --console=plain
  ```
