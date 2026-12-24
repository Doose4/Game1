package com.example

import androidx.compose.ui.graphics.toArgb
import com.example.data.CampaignSave
import com.example.game.ElementType
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GroundEffectKind
import com.example.game.SpellCatalog
import com.example.game.SpellStatusEffect
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.WorldZones
import com.example.game.ZoneId
import com.example.ui.composeColor
import com.example.ui.toComposeColor
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.EmeraldVital
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.NeutralGray
import com.example.ui.theme.WaterBlue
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
            setOf(ZoneId.NORTH_1.name, ZoneId.EAST_1.name, ZoneId.WEST_1.name, ZoneId.SOUTH_1.name),
            town.exits.map { it.targetZone }.toSet()
        )
        assertEquals(18, ZoneId.entries.size)
        ZoneId.entries.forEach { id ->
            val z = WorldZones.get(id)
            assertTrue("${id.name} must have shaped walkableRects", z.walkableRects.isNotEmpty())
        }
        val zonesWithHealing = ZoneId.entries.map { it.name }.filter { id ->
            WorldZones.get(id).interactables.any { it.type == com.example.game.InteractableType.HEARTH_FOUNTAIN }
        }.toSet()
        assertEquals(setOf(ZoneId.TOWN_HAVEN.name, ZoneId.NORTH_3.name), zonesWithHealing)

        // Village portal blocked until 4/4 Sigils
        val blockedPortalEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE")
            )
        )
        assertFalse(blockedPortalEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.TOWN_HAVEN.name, blockedPortalEngine.snapshot().zone.id)

        val openPortalEngine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                unlockedSigils = listOf("AIR", "WATER", "FIRE", "EARTH")
            )
        )
        assertTrue(openPortalEngine.tryEnterMirrorPortal())
        assertEquals(ZoneId.FINAL_SANCTUM.name, openPortalEngine.snapshot().zone.id)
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
        assertEquals(ZoneId.TOWN_HAVEN.name, defeatedEvent?.returnedToZone)
        val snap = engine.snapshot()
        assertFalse(snap.isDefeatOverlayActive)
        assertEquals(ZoneId.TOWN_HAVEN.name, snap.zone.id)
        assertEquals(snap.playerMaxHp, snap.playerHp)
        assertTrue(snap.elementCooldowns.isEmpty())
        assertTrue(snap.activeBanner?.contains("Awakened at Havenreach Hearth") == true)
    }

    @Test
    fun exitTrigger_requiresWalkingOutBeforeReentry() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        assertEquals(ZoneId.NORTH_1.name, engine.snapshot().zone.id)

        // Default spawn (430, 840) overlaps S: Havenreach exit (430, 875, r=44); staying inside must not trigger
        repeat(40) {
            val events = engine.tick(0.04f)
            assertTrue(events.none { it is EngineEvent.ZoneChanged })
        }
        assertEquals(ZoneId.NORTH_1.name, engine.snapshot().zone.id)

        // Walk North completely clear of the exit trigger zone (> radius + 14)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(18) { engine.tick(0.04f) }
        assertEquals(ZoneId.NORTH_1.name, engine.snapshot().zone.id)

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
        assertEquals(ZoneId.TOWN_HAVEN.name, zoneChanged?.newZone)
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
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
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
        assertTrue("Expected player to cross x=680 seam into East arm, got ${inEastArm.x}", inEastArm.x > 690f)
        assertTrue("Expected player to stop short of East exit trigger zone, got ${inEastArm.x}", inEastArm.x < 720f)

        // Walk North from East arm (x>680): stops at arm ceiling (290 + 4 margin + 18 radius = 312)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(25) { engine.tick(0.04f) }
        val atNorthVoidEdge = engine.snapshot().playerPos
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
        assertTrue("Expected player to stop above y>=312 ceiling, got ${atNorthVoidEdge.y}", atNorthVoidEdge.y >= 311.99f)
        assertTrue("Expected player to stay near ceiling y<325, got ${atNorthVoidEdge.y}", atNorthVoidEdge.y < 325f)

        // Walk East along ceiling (well North of East exit y=430): stops at East wall (800 - 4 - 18 = 778)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(10) { engine.tick(0.04f) }
        val atEastWall = engine.snapshot().playerPos
        assertEquals(ZoneId.TOWN_HAVEN.name, engine.snapshot().zone.id)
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

    @Test
    fun neutralEvolution_scalesDamageRadiusStatusAndSplitCast() {
        // Rank 0 Neutral Strong: baseDamage=34, radius=86, status=PULL, single telegraph
        val rank0 = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))
        assertTrue(rank0.castSpell(ElementType.NEUTRAL, SpellTier.STRONG))
        val rank0Telegraphs = rank0.snapshot().groundEffects.filter {
            it.kind == GroundEffectKind.SPELL_TELEGRAPH && it.fromPlayer
        }
        assertEquals(1, rank0Telegraphs.size)
        assertEquals(34, rank0Telegraphs.first().damage)
        assertEquals(86f, rank0Telegraphs.first().radius, 0.01f)
        assertEquals(SpellStatusEffect.PULL, rank0Telegraphs.first().statusEffect)

        // Rank 2 Neutral Medium: baseDamage=25 * 1.35 = 33 (truncated), radius stays 116 (< rank 3)
        val rank2 = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                defeatedBosses = listOf("MINI_NORTH_AIR", "MINI_EAST_WATER")
            )
        )
        assertTrue(rank2.castSpell(ElementType.NEUTRAL, SpellTier.MEDIUM))
        val rank2Burst = rank2.snapshot().groundEffects.first { it.kind == GroundEffectKind.RADIAL_BURST }
        assertEquals(33, rank2Burst.damage)
        assertEquals(116f, rank2Burst.radius, 0.01f)

        // Rank 4 + powerRank=1 (potency=1.12f): Neutral Strong damage=(34 * 1.12 * 1.65)=62, radius=86*1.35=116.1, 3 split telegraphs
        val rank4 = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.TOWN_HAVEN.name,
                powerRank = 1,
                defeatedBosses = listOf("MINI_NORTH_AIR", "MINI_EAST_WATER", "MINI_WEST_FIRE", "MINI_SOUTH_EARTH")
            )
        )
        assertTrue(rank4.castSpell(ElementType.NEUTRAL, SpellTier.STRONG))
        val rank4Telegraphs = rank4.snapshot().groundEffects.filter {
            it.kind == GroundEffectKind.SPELL_TELEGRAPH && it.fromPlayer
        }
        assertEquals(3, rank4Telegraphs.size)
        assertEquals(62, rank4Telegraphs[0].damage)
        assertEquals(116.1f, rank4Telegraphs[0].radius, 0.05f)
        assertEquals(SpellStatusEffect.STAGGER, rank4Telegraphs[0].statusEffect)
        assertEquals(35, rank4Telegraphs[1].damage) // (62 * 0.58f).toInt()
    }

    @Test
    fun combatMultipliers_applyTypeResistanceSunderAndEarthWard() {
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        // Walk North toward Breeze Wisp (AIR, 50 HP)
        engine.setMoveInput(Vec2(0f, -1f))
        repeat(21) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)

        // Earth Fast (21 dmg) vs Air (0.68x) -> (21 * 0.68).toInt() = 14 dmg => 50 -> 36 HP, plus applies Sunder
        assertTrue(engine.castSpell(ElementType.EARTH, SpellTier.FAST))
        val wispAfterEarth = engine.snapshot().enemies.first { it.archetype.name == "BREEZE_WISP" }
        assertEquals(36, wispAfterEarth.hp)
        assertTrue(wispAfterEarth.sunderTimer > 0f)

        // Wait for universal half-cooldown (0.625s -> wait 0.8s)
        repeat(20) { engine.tick(0.04f) }

        // Fire Fast (22 dmg) vs Air (1.50x) with Sunder (1.30x) -> (22 * 1.50 * 1.30).toInt() = 42 dmg => defeats 36-HP wisp
        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.FAST))
        assertTrue(engine.snapshot().enemies.none { it.archetype.name == "BREEZE_WISP" })

        // Verify Earth Ward (0.60x incoming damage) against Breeze Wisp (9 attackDamage) in NORTH_1
        fun measureFirstEnemyHitDamage(castWard: Boolean): Int {
            val probe = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
            probe.setMoveInput(Vec2(0f, -1f))
            repeat(10) { probe.tick(0.04f) }
            probe.setMoveInput(Vec2.Zero)
            var wardCast = false
            for (step in 0 until 120) {
                probe.tick(0.04f)
                val snap = probe.snapshot()
                if (castWard && !wardCast && snap.groundEffects.any { !it.fromPlayer }) {
                    assertTrue(probe.castSpell(ElementType.EARTH, SpellTier.MEDIUM))
                    wardCast = true
                }
                if (snap.playerHp < snap.playerMaxHp) {
                    return snap.playerMaxHp - snap.playerHp
                }
            }
            return 0
        }
        assertEquals(9, measureFirstEnemyHitDamage(castWard = false))
        assertEquals(5, measureFirstEnemyHitDamage(castWard = true))
    }

    @Test
    fun fireMediumAndStrong_inflictExpectedSelfBurnDamageInCombatZone() {
        // NORTH_1 default spawn (430, 840) is >290 units from enemies so no combat interference
        val engine = GameEngine(
            CampaignSave(
                currentZoneId = ZoneId.NORTH_1.name,
                defeatedBosses = listOf("MINI_WEST_FIRE")
            )
        )
        assertEquals(125, engine.snapshot().playerHp)

        // Fire Medium telegraph centers 72 units North (within 96f radius of player) -> selfDmg = (42 * 0.25f).toInt() = 10
        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        repeat(9) { engine.tick(0.04f) }
        assertEquals(115, engine.snapshot().playerHp)

        // Step South clear of the spawned SCORCH_ZONE, then walk East to the room wall (x=620, well clear of South exit at x=430)
        engine.setMoveInput(Vec2(1f, 0f))
        repeat(20) { engine.tick(0.04f) }
        engine.setMoveInput(Vec2.Zero)
        repeat(55) { engine.tick(0.04f) }

        // Fire Strong explodes immediately on East wall next to player -> selfDmg = (84 * 0.25f).toInt() = 21 => 115 -> 94 HP
        engine.setKitingAutoAim(false)
        engine.setMoveInput(Vec2(1f, 0f))
        assertTrue(engine.castSpell(ElementType.FIRE, SpellTier.STRONG))
        repeat(2) { engine.tick(0.04f) }
        assertEquals(94, engine.snapshot().playerHp)
    }

    @Test
    fun colors_matchExactArgbValuesAcrossElementsZonesAndRuntimeEffects() {
        assertEquals(AirYellow.toArgb(), ElementType.AIR.composeColor.toArgb())
        assertEquals(WaterBlue.toArgb(), ElementType.WATER.composeColor.toArgb())
        assertEquals(FireRed.toArgb(), ElementType.FIRE.composeColor.toArgb())
        assertEquals(EarthGreen.toArgb(), ElementType.EARTH.composeColor.toArgb())
        assertEquals(NeutralGray.toArgb(), ElementType.NEUTRAL.composeColor.toArgb())

        val expectedZoneGrounds = mapOf(
            ZoneId.TOWN_HAVEN to Triple(0xFF151926.toInt(), 0xFF242D42.toInt(), BurnishedGold.toArgb()),
            ZoneId.FINAL_SANCTUM to Triple(0xFF0D0B14.toInt(), 0xFF1D172B.toInt(), NeutralGray.toArgb()),
            ZoneId.NORTH_1 to Triple(0xFF101D24.toInt(), 0xFF1A313C.toInt(), AirYellow.toArgb()),
            ZoneId.NORTH_2 to Triple(0xFF12212A.toInt(), 0xFF1E3846.toInt(), AirYellow.toArgb()),
            ZoneId.NORTH_3 to Triple(0xFF13202E.toInt(), 0xFF21364D.toInt(), AirYellow.toArgb()),
            ZoneId.NORTH_4 to Triple(0xFF131B29.toInt(), 0xFF213148.toInt(), AirYellow.toArgb()),
            ZoneId.EAST_1 to Triple(0xFF0E1D2B.toInt(), 0xFF14384F.toInt(), WaterBlue.toArgb()),
            ZoneId.EAST_2 to Triple(0xFF0C2133.toInt(), 0xFF17405D.toInt(), WaterBlue.toArgb()),
            ZoneId.EAST_3 to Triple(0xFF0C1A29.toInt(), 0xFF16354E.toInt(), WaterBlue.toArgb()),
            ZoneId.EAST_4 to Triple(0xFF0A1626.toInt(), 0xFF143150.toInt(), WaterBlue.toArgb()),
            ZoneId.WEST_1 to Triple(0xFF1F1215.toInt(), 0xFF391C1B.toInt(), FireRed.toArgb()),
            ZoneId.WEST_2 to Triple(0xFF221114.toInt(), 0xFF431C1A.toInt(), FireRed.toArgb()),
            ZoneId.WEST_3 to Triple(0xFF241213.toInt(), 0xFF491E19.toInt(), FireRed.toArgb()),
            ZoneId.WEST_4 to Triple(0xFF231113.toInt(), 0xFF471C19.toInt(), FireRed.toArgb()),
            ZoneId.SOUTH_1 to Triple(0xFF1E1912.toInt(), 0xFF332919.toInt(), EarthGreen.toArgb()),
            ZoneId.SOUTH_2 to Triple(0xFF1C1B13.toInt(), 0xFF2E2D1B.toInt(), EarthGreen.toArgb()),
            ZoneId.SOUTH_3 to Triple(0xFF1A1812.toInt(), 0xFF2F281A.toInt(), EarthGreen.toArgb()),
            ZoneId.SOUTH_4 to Triple(0xFF171612.toInt(), 0xFF2B281E.toInt(), EarthGreen.toArgb())
        )
        assertEquals(ZoneId.entries.size, expectedZoneGrounds.size)
        expectedZoneGrounds.forEach { (id, expected) ->
            val zone = WorldZones.get(id)
            assertEquals("$id groundBase", expected.first, zone.groundBaseColorArgb.toComposeColor().toArgb())
            assertEquals("$id groundAccent", expected.second, zone.groundAccentColorArgb.toComposeColor().toArgb())
            assertEquals("$id particle", expected.third, zone.particleColorArgb.toComposeColor().toArgb())
        }

        // Exits & interactables accents
        val town = WorldZones.get(ZoneId.TOWN_HAVEN)
        assertEquals(AirYellow.toArgb(), town.exits.first { it.targetZone == ZoneId.NORTH_1.name }.accentColorArgb.toComposeColor().toArgb())
        assertEquals(BurnishedGold.toArgb(), town.interactables.first { it.id == "npc_elder" }.accentColorArgb.toComposeColor().toArgb())
        assertEquals(EmeraldVital.toArgb(), town.interactables.first { it.id == "hearth_fountain" }.accentColorArgb.toComposeColor().toArgb())

        // Runtime emitted AmbientParticle and FloatingText colors
        val engine = GameEngine(CampaignSave(currentZoneId = ZoneId.TOWN_HAVEN.name))
        assertTrue(engine.snapshot().ambientParticles.all { it.colorArgb.toComposeColor().toArgb() == BurnishedGold.toArgb() })

        engine.healFullAtHearth()
        assertEquals(EmeraldVital.toArgb(), engine.snapshot().floatingTexts.last().colorArgb.toComposeColor().toArgb())

        assertTrue(engine.castSpell(ElementType.WATER, SpellTier.FAST))
        assertTrue(engine.snapshot().floatingTexts.any { it.text == "HASTE!" && it.colorArgb.toComposeColor().toArgb() == WaterBlue.toArgb() })

        // Combat floating text: RESIST (MutedSteel), WEAK! (BurnishedGold), SELF-BURN (CrimsonDanger)
        val combatEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        combatEngine.setMoveInput(Vec2(0f, -1f))
        repeat(21) { combatEngine.tick(0.04f) }
        combatEngine.setMoveInput(Vec2.Zero)
        assertTrue(combatEngine.castSpell(ElementType.EARTH, SpellTier.FAST))
        assertTrue(combatEngine.snapshot().floatingTexts.any { it.text.startsWith("RESIST ") && it.colorArgb.toComposeColor().toArgb() == MutedSteel.toArgb() })

        repeat(20) { combatEngine.tick(0.04f) }
        assertTrue(combatEngine.castSpell(ElementType.FIRE, SpellTier.FAST))
        assertTrue(combatEngine.snapshot().floatingTexts.any { it.text.startsWith("WEAK! ") && it.colorArgb.toComposeColor().toArgb() == BurnishedGold.toArgb() })

        val burnEngine = GameEngine(CampaignSave(currentZoneId = ZoneId.NORTH_1.name))
        assertTrue(burnEngine.castSpell(ElementType.FIRE, SpellTier.MEDIUM))
        repeat(9) { burnEngine.tick(0.04f) }
        assertTrue(burnEngine.snapshot().floatingTexts.any { it.text.startsWith("SELF-BURN") && it.colorArgb.toComposeColor().toArgb() == CrimsonDanger.toArgb() })
    }
}

