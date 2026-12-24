package com.example

import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameEngineTest {

    @Test
    fun spellCatalog_usesCloseMidFarRangesAcrossAllElementsAndTypeChart() {
        assertEquals(15, SpellCatalog.allSpells.size)
        assertEquals(15, SpellCatalog.allSpells.map { it.id }.distinct().size)

        ElementType.entries.forEach { elem ->
            val closeSpell = SpellCatalog.get(elem, SpellTier.FAST)
            val midSpell = SpellCatalog.get(elem, SpellTier.MEDIUM)
            val farSpell = SpellCatalog.get(elem, SpellTier.STRONG)

            assertTrue("${closeSpell.name} should be close range", closeSpell.rangeUnits <= 110f)
            assertTrue("${midSpell.name} should be mid range", midSpell.rangeUnits in 120f..160f)
            assertTrue("${farSpell.name} should be far range", farSpell.rangeUnits >= 280f)
        }

        // Type advantage & resistance checks
        assertTrue(ElementType.WATER.effectivenessAgainst(ElementType.FIRE) > 1.4f)
        assertTrue(ElementType.FIRE.effectivenessAgainst(ElementType.WATER) < 0.8f)
        assertTrue(ElementType.FIRE.effectivenessAgainst(ElementType.AIR) > 1.4f)
        assertTrue(ElementType.AIR.effectivenessAgainst(ElementType.EARTH) > 1.4f)
        assertTrue(ElementType.EARTH.effectivenessAgainst(ElementType.WATER) > 1.4f)
        assertEquals(1.0f, ElementType.NEUTRAL.effectivenessAgainst(ElementType.FIRE), 0.001f)
    }

    @Test
    fun halfCooldownUniversalLock_blocksOtherElementsForHalfCastDuration() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))

        // Cast Fire Mid (CD = 2.6s); Fire gets 2.6s, others get 1.3s universal half-cooldown
        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        val snap = engine.snapshot()
        assertEquals(2.6f, snap.elementCooldowns[ElementType.FIRE] ?: 0f, 0.05f)
        assertEquals(1.3f, snap.elementCooldowns[ElementType.AIR] ?: 0f, 0.05f)
        assertFalse(engine.castSpell(ElementType.AIR, SpellTier.FAST))

        // Tick 1.4s: AIR is ready while FIRE still has ~1.2s remaining
        repeat(70) { engine.tick(0.02f) }
        assertTrue(engine.castSpell(ElementType.AIR, SpellTier.FAST))
        assertFalse(engine.castSpell(ElementType.FIRE, SpellTier.FAST))
    }

    @Test
    fun strongSpells_requireZone2MiniBossUnlockExceptNeutral() {
        val freshEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        assertTrue(freshEngine.castSpell(ElementType.NEUTRAL, SpellTier.STRONG))
        assertFalse(freshEngine.castSpell(ElementType.AIR, SpellTier.STRONG))
        assertFalse(freshEngine.castSpell(ElementType.WATER, SpellTier.STRONG))

        val unlockedEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.NORTH_2.name,
                defeatedBosses = listOf("MINI_NORTH_AIR", "MINI_EAST_WATER"),
                unlockedSigils = listOf("AIR")
            )
        )
        assertEquals(setOf(ElementType.AIR), unlockedEngine.snapshot().unlockedSigilElements)
        assertTrue(unlockedEngine.isStrongUnlocked(ElementType.AIR))
        assertTrue(unlockedEngine.isStrongUnlocked(ElementType.WATER))
        assertFalse(unlockedEngine.isStrongUnlocked(ElementType.FIRE))
        assertTrue(unlockedEngine.castSpell(ElementType.AIR, SpellTier.STRONG))
        // Universal half-cooldown blocks immediate Water cast until ~2.4s pass
        assertFalse(unlockedEngine.castSpell(ElementType.WATER, SpellTier.STRONG))
        repeat(130) { unlockedEngine.tick(0.02f) }
        assertTrue(unlockedEngine.castSpell(ElementType.WATER, SpellTier.STRONG))
        assertFalse(unlockedEngine.castSpell(ElementType.FIRE, SpellTier.STRONG))
    }

    @Test
    fun tapReveal_showsLabelTemporarilyThenExpires() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))
        assertNull(engine.snapshot().tappedEntityId)

        engine.revealTappedEntity("elder_rowan")
        assertEquals("elder_rowan", engine.snapshot().tappedEntityId)

        // Expires after 3.0s
        repeat(80) { engine.tick(0.04f) }
        assertNull(engine.snapshot().tappedEntityId)
    }

    @Test
    fun worldZones_haveFourZonesPerCardinalBranchAndVillagePortal() {
        val town = WorldZones.get(ZoneId.TOWN_HAVEN)
        assertEquals(
            setOf(ZoneId.NORTH_1, ZoneId.EAST_1, ZoneId.WEST_1, ZoneId.SOUTH_1),
            town.exits.map { it.targetZone }.toSet()
        )
        assertEquals(18, ZoneId.entries.size)
        ZoneId.entries.forEach { id ->
            val z = WorldZones.get(id)
            assertTrue("${id.name} must have shaped walkableRects", z.walkableRects.isNotEmpty())
        }
        val zonesWithHealing = ZoneId.entries.filter { id ->
            WorldZones.get(id).interactables.any { it.type == com.example.game.InteractableType.HEARTH_FOUNTAIN }
        }.toSet()
        assertEquals(setOf(ZoneId.TOWN_HAVEN, ZoneId.NORTH_3), zonesWithHealing)

        // Village portal blocked until 4/4 Sigils
        val blockedPortalEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE")
            )
        )
        assertFalse(blockedPortalEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.TOWN_HAVEN, blockedPortalEngine.snapshot().zone.id)

        val openPortalEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            )
        )
        assertTrue(openPortalEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.FINAL_SANCTUM, openPortalEngine.snapshot().zone.id)
    }

    @Test
    fun defeatInCombat_holdsOverlayBrieflyThenRevivesSafelyInHavenreach() {
        val engine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.FINAL_SANCTUM.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            )
        )
        engine.setMoveInput(Vec2(0f, 1f))
        repeat(45) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)

        var sawDefeatOverlay = false
        var defeatedEvent: EngineEvent.PlayerDefeated? = null
        for (step in 0 until 950) {
            val events = engine.tick(0.04f)
            if (engine.snapshot().isDefeatOverlayActive) {
                sawDefeatOverlay = true
            }
            val defeated = events.filterIsInstance<EngineEvent.PlayerDefeated>().firstOrNull()
            if (defeated != null) {
                defeatedEvent = defeated
                break
            }
        }

        assertTrue("Full-screen defeat overlay should hold briefly before town revive", sawDefeatOverlay)
        assertEquals(ZoneId.TOWN_HAVEN, defeatedEvent?.returnedToZone)
        val snap = engine.snapshot()
        assertFalse(snap.isDefeatOverlayActive)
        assertEquals(ZoneId.TOWN_HAVEN, snap.zone.id)
        assertEquals(snap.playerMaxHp, snap.playerHp)
        assertTrue(snap.elementCooldowns.isEmpty())
        assertTrue(snap.activeBanner?.contains("Awakened at Havenreach Hearth") == true)
    }

    @Test
    fun exitTrigger_requiresWalkingOutBeforeReentry() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        assertEquals(ZoneId.NORTH_1, engine.snapshot().zone.id)

        // Default spawn (430, 840) overlaps S: Havenreach exit (430, 875, r=44); staying inside must not trigger
        repeat(40) {
            val events = engine.tick(0.04f)
            assertTrue(events.none { it is EngineEvent.ZoneChanged })
        }
        assertEquals(ZoneId.NORTH_1, engine.snapshot().zone.id)

        // Walk North completely clear of the exit trigger zone (> radius + 14)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(18) { engine.tick(0.04f) }
        assertEquals(ZoneId.NORTH_1, engine.snapshot().zone.id)

        // Walk South back into the exit trigger zone -> transitions to TOWN_HAVEN
        engine.setMoveInput(Vec2(0f, 1f))
        var zoneChanged: EngineEvent.ZoneChanged? = null
        for (i in 0 until 40) {
            val hit = engine.tick(0.04f).filterIsInstance<EngineEvent.ZoneChanged>().firstOrNull()
            if (hit != null) {
                zoneChanged = hit
                break
            }
        }
        assertEquals(ZoneId.TOWN_HAVEN, zoneChanged?.newZone)
        assertEquals(ZoneId.TOWN_HAVEN, engine.snapshot().zone.id)
    }

    @Test
    fun kitingAutoAim_togglesBetweenAutoAimAndDirectionalCast() {
        // Kiting Auto-Aim ON: walking South away from a Northern enemy still snaps aim North toward it
        val autoEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        autoEngine.setMoveInput(Vec2(0f, -1f))
        repeat(20) { autoEngine.tick(0.04f) }
        autoEngine.setMoveInput(Vec2(0f, 1f))
        autoEngine.tick(0.04f)
        val enemyNorthOfPlayer = autoEngine.snapshot().enemies.minByOrNull {
            it.position.distanceTo(autoEngine.snapshot().playerPos)
        }
        assertTrue(enemyNorthOfPlayer != null && enemyNorthOfPlayer.position.y < autoEngine.snapshot().playerPos.y)

        assertTrue(autoEngine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        assertTrue(
            "Expected kiting auto-aim to face North toward foe, was ${autoEngine.snapshot().playerFacing}",
            autoEngine.snapshot().playerFacing.y < -0.5f
        )

        // Kiting Auto-Aim OFF: walking South fires South along movement direction
        val manualEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        manualEngine.setKitingAutoAim(false)
        manualEngine.setMoveInput(Vec2(0f, -1f))
        repeat(20) { manualEngine.tick(0.04f) }
        manualEngine.setMoveInput(Vec2(0f, 1f))
        manualEngine.tick(0.04f)

        assertTrue(manualEngine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        assertTrue(
            "Expected manual aim to cast South along movement, was ${manualEngine.snapshot().playerFacing}",
            manualEngine.snapshot().playerFacing.y > 0.5f
        )
    }

    @Test
    fun walkableBounds_crossesMultiRectSeamsAndStopsAtWalkableEdge() {
        // TOWN_HAVEN walkableRects: center square [180..680, 180..680] + East arm [60..800, 290..570]
        // Note: East exit is at (765, 430) with radius 44, so keep path clear of that portal.
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))
        assertEquals(Vec2(430f, 515f), engine.snapshot().playerPos)

        // Walk East across center-to-arm seam (x=680) to x ~= 713 (clear of East exit at x=765, r=44)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(26) { engine.tick(0.04f) }
        val inEastArm = engine.snapshot().playerPos
        assertEquals(ZoneId.TOWN_HAVEN, engine.snapshot().zone.id)
        assertTrue("Expected player to cross x=680 seam into East arm, got ${inEastArm.x}", inEastArm.x > 690f)
        assertTrue("Expected player to stop short of East exit trigger zone, got ${inEastArm.x}", inEastArm.x < 720f)

        // Walk North from East arm (x>680): stops at arm ceiling (290 + 4 margin + 18 radius = 312)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(25) { engine.tick(0.04f) }
        val atNorthVoidEdge = engine.snapshot().playerPos
        assertEquals(ZoneId.TOWN_HAVEN, engine.snapshot().zone.id)
        assertTrue("Expected player to stop above y>=312 ceiling, got ${atNorthVoidEdge.y}", atNorthVoidEdge.y >= 311.99f)
        assertTrue("Expected player to stay near ceiling y<325, got ${atNorthVoidEdge.y}", atNorthVoidEdge.y < 325f)

        // Walk East along ceiling (well North of East exit y=430): stops at East wall (800 - 4 - 18 = 778)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(10) { engine.tick(0.04f) }
        val atEastWall = engine.snapshot().playerPos
        assertEquals(ZoneId.TOWN_HAVEN, engine.snapshot().zone.id)
        assertTrue("Expected player to reach near East limit (x>767), got ${atEastWall.x}", atEastWall.x > 767f)
        assertTrue("Expected player to stop inside x<=778 bound, got ${atEastWall.x}", atEastWall.x <= 778.01f)
    }

    @Test
    fun diagonalMovement_slidesSmoothlyAlongObstacleAabb() {
        // TOWN_HAVEN bottom-right house: x in [560, 644], y in [575, 643]; player radius = 18
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))

        // Move South to y ~= 613 (aligned with West face of house), then East until blocked at x <= 542
        engine.setMoveInput(Vec2(0f, 1f))
        repeat(9) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(15) { engine.tick(0.04f) }

        val againstWall = engine.snapshot().playerPos
        assertTrue("Expected player to stop West of house (x<=542), got ${againstWall.x}", againstWall.x in 530f..542.01f)
        assertTrue("Expected y aligned with house [575..643], got ${againstWall.y}", againstWall.y in 590f..635f)

        // Push diagonally South-East: X stays blocked by wall while Y slides smoothly South past y=643
        engine.setMoveInput(Vec2(1f, 1f))
        repeat(12) { engine.tick(0.04f) }
        val slid = engine.snapshot().playerPos
        assertTrue("Expected diagonal push to slide South past house corner (y>650), got ${slid.y}", slid.y > 650f)
    }

    @Test
    fun projectile_stopsAtObstacleAndTriggersFireExplosionEarly() {
        val engine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                defeatedBosses = listOf("MINI_WEST_FIRE")
            )
        )
        // Align South to y ~= 613 and face East toward bottom-right house at x=560 (~95 units ahead, < 330 max range)
        engine.setMoveInput(Vec2(0f, 1f))
        repeat(9) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2(1f, 0f))
        engine.tick(0.04f)
        engine.setMoveInput(Vec2.Zero)

        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.STRONG))
        assertEquals(1, engine.snapshot().projectiles.size)

        repeat(12) { engine.tick(0.04f) }
        val snap = engine.snapshot()
        assertTrue("Expected Fireball to terminate on house obstacle", snap.projectiles.isEmpty())
        val burst = snap.groundEffects.firstOrNull { it.kind == GroundEffectKind.RADIAL_BURST }
        assertTrue("Expected Fire explosion triggered at obstacle (<570), got ${burst?.position}", burst != null && burst.position.x < 570f)
    }

    @Test
    fun targetedAoe_clampsSpawnPositionInsideWalkableShape() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))

        // Walk East to boundary (x ~= 772, facing East)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(45) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)

        // Fire Medium spawns targeted AoE at clampToZoneShape(playerPos + facing * 72); unclamped x would be >840
        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        val telegraph = engine.snapshot().groundEffects.firstOrNull {
            it.kind == GroundEffectKind.SPELL_TELEGRAPH && it.fromPlayer
        }
        assertTrue("Expected player targeted AoE telegraph", telegraph != null)
        // RoomRect East wall is 800f and clampToZoneShape default margin is 26f -> clamped x <= 774f
        assertTrue(
            "Expected targeted AoE x <= 774f, got ${telegraph?.position?.x}",
            telegraph != null && telegraph.position.x <= 774.01f
        )
    }
}

