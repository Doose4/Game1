package com.example

import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollisionSystemTest {

    private val crossWalkable = listOf(
        RoomRect(x = 100f, y = 0f, width = 100f, height = 300f),
        RoomRect(x = 0f, y = 100f, width = 300f, height = 100f)
    )

    private val centerPillar = listOf(
        ObstacleRect(x = 130f, y = 130f, width = 40f, height = 40f, kind = ObstacleKind.STONE_PILLAR)
    )

    @Test
    fun walkableShape_requiresAllCardinalSamplesWithinInsetRectUnion() {
        // Vertical corridor [100..200, 0..300] inset by 4f => x in [104..196]
        // At x = 188, radius = 12: right sample x = 200 leaves [104..196] above y=100
        assertFalse(CollisionSystem.isPointInsideWalkableShape(Vec2(188f, 50f), radius = 12f, walkableRects = crossWalkable))

        // At y = 150 (inside horizontal arm [0..300, 100..200]), x = 195 + 12 = 207 cleanly crosses seam
        assertTrue(CollisionSystem.isPointInsideWalkableShape(Vec2(195f, 150f), radius = 12f, walkableRects = crossWalkable))

        // Just inside top void edge: min y = 0 + 4 + 12 = 16
        assertTrue(CollisionSystem.isPointInsideWalkableShape(Vec2(150f, 16f), radius = 12f, walkableRects = crossWalkable))
        assertFalse(CollisionSystem.isPointInsideWalkableShape(Vec2(150f, 15.9f), radius = 12f, walkableRects = crossWalkable))
    }

    @Test
    fun pointBlocked_usesStrictCircleVsAabbDistance() {
        // Pillar occupies x in [130..170], y in [130..170], circle radius = 10
        // Exact tangent distance dx = 10 => dx^2 = 100 is NOT < 100 (unblocked)
        assertFalse(CollisionSystem.isPointBlocked(Vec2(120f, 150f), radius = 10f, walkableRects = crossWalkable, obstacles = centerPillar))

        // Overlapping by 0.1 unit => blocked
        assertTrue(CollisionSystem.isPointBlocked(Vec2(120.1f, 150f), radius = 10f, walkableRects = crossWalkable, obstacles = centerPillar))

        // Corner diagonal outside radius: dx = -8, dy = -8 => 64 + 64 = 128 > 100 (unblocked)
        assertFalse(CollisionSystem.isPointBlocked(Vec2(122f, 122f), radius = 10f, walkableRects = crossWalkable, obstacles = centerPillar))

        // Corner diagonal inside radius: dx = -7, dy = -7 => 49 + 49 = 98 < 100 (blocked)
        assertTrue(CollisionSystem.isPointBlocked(Vec2(123f, 123f), radius = 10f, walkableRects = crossWalkable, obstacles = centerPillar))
    }

    @Test
    fun moveWithCollision_resolvesFreeMoveWallSlideAndCornerStop() {
        // Free movement in open floor
        val free = CollisionSystem.moveWithCollision(
            pos = Vec2(50f, 150f),
            radius = 10f,
            delta = Vec2(12f, -8f),
            walkableRects = crossWalkable,
            obstacles = centerPillar
        )
        assertEquals(Vec2(62f, 142f), free)

        // Pressing East + South against West face of pillar (x=120, y=140, radius=10):
        // X is blocked (120 + 6 = 126 overlaps x=130), Y slides smoothly South (140 + 9 = 149)
        val slid = CollisionSystem.moveWithCollision(
            pos = Vec2(120f, 140f),
            radius = 10f,
            delta = Vec2(6f, 9f),
            walkableRects = crossWalkable,
            obstacles = centerPillar
        )
        assertEquals(Vec2(120f, 149f), slid)

        // Corner stop against top-left outer corner of horizontal arm (x=14, y=114, radius=10 -> min x=14, min y=114)
        val cornerStopped = CollisionSystem.moveWithCollision(
            pos = Vec2(14f, 114f),
            radius = 10f,
            delta = Vec2(-5f, -5f),
            walkableRects = crossWalkable,
            obstacles = centerPillar
        )
        assertEquals(Vec2(14f, 114f), cornerStopped)
    }

    @Test
    fun clampToZoneShape_keepsInteriorPointsAndSnapsVoidPointsToNearestRoom() {
        // Already inside walkable area
        val inside = CollisionSystem.clampToZoneShape(
            pos = Vec2(150f, 150f),
            worldWidth = 300f,
            worldHeight = 300f,
            walkableRects = crossWalkable
        )
        assertEquals(Vec2(150f, 150f), inside)

        // Out-of-bounds world coordinate on North arm gets clamped by default margin=26
        val worldClamped = CollisionSystem.clampToZoneShape(
            pos = Vec2(150f, -40f),
            worldWidth = 300f,
            worldHeight = 300f,
            walkableRects = crossWalkable
        )
        assertEquals(Vec2(150f, 26f), worldClamped)

        // Void corner (30, 30) is outside both arms; nearest RoomRect edge clamped with margin=26
        val voidSnapped = CollisionSystem.clampToZoneShape(
            pos = Vec2(30f, 30f),
            worldWidth = 300f,
            worldHeight = 300f,
            walkableRects = crossWalkable
        )
        assertTrue(CollisionSystem.isPointInsideWalkableShape(voidSnapped, radius = 8f, walkableRects = crossWalkable))
        assertTrue(voidSnapped.x >= 26f && voidSnapped.y >= 26f)
    }
}
