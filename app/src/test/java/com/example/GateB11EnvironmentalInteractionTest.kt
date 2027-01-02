package com.example

import com.example.data.AdventureDecodeResult
import com.example.data.AdventureJsonCodec
import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.MapZoneRegistry
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomEntrance
import com.example.game.RoomRect
import com.example.game.TrainingCombat
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.MultiAttackEnemyCatalog
import com.example.game.combat.NeutralAbility
import com.example.game.combat.StoneguardState
import com.example.game.environment.BreakableObjectDef
import com.example.game.environment.EnvironmentConfig
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalFeedbackKind
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.PuzzleDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.TerrainKind
import com.example.game.environment.TerrainPermission
import com.example.game.environment.TerrainRegion
import com.example.game.environment.VisualBounds
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentModifierResolver
import com.example.game.equipment.LiveBaseAbilitySpecs
import com.example.game.progression.EnemyDamageLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GateB11EnvironmentalInteractionTest {

    private val arenaRect = RoomRect(0f, 0f, 800f, 600f)

    private fun testZone(
        id: String = "13.1.90",
        obstacles: List<ObstacleRect> = emptyList(),
        environment: RoomEnvironmentDef = RoomEnvironmentDef.EMPTY,
        defaultSpawn: Vec2 = Vec2(150f, 300f)
    ): ZoneDefinition = ZoneDefinition(
        id = id,
        title = "Env Test Room",
        worldWidth = 800f,
        worldHeight = 600f,
        groundBaseColorArgb = 0xFF333333,
        groundAccentColorArgb = 0xFF444444,
        particleColorArgb = 0xFFFFFFFF,
        defaultSpawn = defaultSpawn,
        walkableRects = listOf(arenaRect),
        obstacles = obstacles,
        entrances = listOf(RoomEntrance("ent_main", defaultSpawn)),
        environment = environment
    )

    private fun enemy(
        id: Int,
        pos: Vec2,
        hp: Int = 20,
        radius: Float = 20f,
        size: SizeCategory = SizeCategory.MEDIUM,
        enemyId: String = "COMMON_RAT"
    ): EnemyEntity = EnemyEntity(
        id = id,
        enemyId = enemyId,
        position = pos,
        homePosition = pos,
        hp = hp,
        maxHp = hp,
        radius = radius,
        isProductionEnemy = true,
        sizeCategory = size
    )

    @Test
    fun sizeCategory_andVisualBounds_areDecoupledFromStatsAndCollision() {
        val tinyVisualHugeCategory = MovableBoulderDef(
            id = "b_meta",
            initialPos = Vec2(300f, 300f),
            collisionRadius = 18f,
            sizeCategory = SizeCategory.MASSIVE,
            visualBounds = VisualBounds(width = 96f, height = 120f, spriteKey = "boulder_giant")
        )
        val smallEnemy = enemy(1, Vec2(400f, 300f), hp = 50, radius = 20f, size = SizeCategory.SMALL)
        val massiveEnemy = enemy(2, Vec2(500f, 300f), hp = 50, radius = 20f, size = SizeCategory.MASSIVE)

        assertEquals(SizeCategory.MASSIVE, tinyVisualHugeCategory.sizeCategory)
        assertEquals(18f, tinyVisualHugeCategory.collisionRadius, 0.001f)
        assertEquals(96f, tinyVisualHugeCategory.visualBounds.width, 0.001f)
        assertEquals(smallEnemy.hp, massiveEnemy.hp)
        assertEquals(smallEnemy.radius, massiveEnemy.radius, 0.001f)
    }

    @Test
    fun boulderPush_cardinalForgiveness_halfSpeed_noDiagonal_noChain_andFeedbackCooldown() {
        val env = EnvironmentSystem()
        env.loadRoom(
            roomId = "R1",
            definition = RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef(id = "b1", initialPos = Vec2(200f, 300f), collisionRadius = 22f),
                    MovableBoulderDef(id = "b2", initialPos = Vec2(246f, 300f), collisionRadius = 22f)
                )
            )
        )

        val events = mutableListOf<EngineEvent>()
        val speed = 200f
        val dt = 0.05f

        // 1. Forgiven off-axis input (~18 deg off +X) waits 0.15s sustained contact, accelerates over 0.15s, then pushes at 35% * analogMag strictly along +X.
        val openEnv = EnvironmentSystem()
        openEnv.loadRoom(
            roomId = "R_OPEN",
            definition = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef(id = "b_open", initialPos = Vec2(200f, 300f), collisionRadius = 22f))
            )
        )
        val startPlayer = Vec2(160f, 300f) // gap 40f == 18 + 22
        val offAxisRight = Vec2(0.95f, 0.31f)
        val offAxisMag = offAxisRight.length().coerceIn(0f, 1f)
        var pushedPlayer = startPlayer
        repeat(2) {
            pushedPlayer = openEnv.movePlayerWithEnvironment(
                playerPos = pushedPlayer,
                playerRadius = 18f,
                moveInput = offAxisRight,
                baseSpeed = speed,
                dt = dt,
                walkableRects = listOf(arenaRect),
                obstacles = emptyList(),
                enemies = emptyList(),
                events = events
            )
        }
        assertEquals(200f, openEnv.currentBoulders().single().position.x, 0.01f) // still holding (< 0.15s)
        // Complete contact delay (t=0.15s) + full 0.15s accel ramp (t=0.30s).
        repeat(4) {
            pushedPlayer = openEnv.movePlayerWithEnvironment(
                playerPos = pushedPlayer,
                playerRadius = 18f,
                moveInput = offAxisRight,
                baseSpeed = speed,
                dt = dt,
                walkableRects = listOf(arenaRect),
                obstacles = emptyList(),
                enemies = emptyList(),
                events = events
            )
        }
        val expectedAfterRamp = 200f + speed * 0.35f * offAxisMag * 0.075f
        assertEquals(expectedAfterRamp, openEnv.currentBoulders().single().position.x, 0.02f)
        // Steady-state 0.05s tick moves at 35% * analogMag strictly along +X.
        pushedPlayer = openEnv.movePlayerWithEnvironment(
            playerPos = pushedPlayer,
            playerRadius = 18f,
            moveInput = offAxisRight,
            baseSpeed = speed,
            dt = dt,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            enemies = emptyList(),
            events = events
        )
        val bOpen = openEnv.currentBoulders().single()
        assertEquals(expectedAfterRamp + speed * 0.35f * offAxisMag * dt, bOpen.position.x, 0.02f)
        assertEquals(300f, bOpen.position.y, 0.01f) // strictly cardinal
        assertTrue(pushedPlayer.distanceTo(bOpen.position) >= 18f + 22f - 0.05f)

        // 2. Diagonal input (45 deg) does NOT push diagonally and prevents penetration.
        events.clear()
        val diagPlayer = openEnv.movePlayerWithEnvironment(
            playerPos = Vec2(bOpen.position.x - 40f, 300f),
            playerRadius = 18f,
            moveInput = Vec2(0.707f, 0.707f),
            baseSpeed = speed,
            dt = dt,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            enemies = emptyList(),
            events = events
        )
        assertEquals(bOpen.position, openEnv.currentBoulders().single().position)
        assertTrue(diagPlayer.distanceTo(bOpen.position) >= 18f + 22f - 0.05f)

        // 3. Chain reaction prevented: b1 closes the 2u gap up to b2, stops without moving b2, and emits cooldown-gated BLOCKED_PUSH feedback.
        events.clear()
        var pBlocked1 = Vec2(160f, 300f)
        repeat(8) {
            pBlocked1 = env.movePlayerWithEnvironment(
                playerPos = pBlocked1,
                playerRadius = 18f,
                moveInput = Vec2(1f, 0f),
                baseSpeed = speed,
                dt = dt,
                walkableRects = listOf(arenaRect),
                obstacles = emptyList(),
                enemies = emptyList(),
                events = events
            )
        }
        assertTrue(env.currentBoulders()[0].position.x <= 202.01f)
        assertEquals(Vec2(246f, 300f), env.currentBoulders()[1].position)
        assertTrue(pBlocked1.distanceTo(env.currentBoulders()[0].position) >= 39.9f)
        assertEquals(1, events.count { it is EngineEvent.EnvironmentalFeedback && it.kind == EnvironmentalFeedbackKind.BLOCKED_PUSH })

        // Immediate next frame push does NOT re-trigger blocked sound/feedback event.
        events.clear()
        env.tickCooldowns(0.016f)
        env.movePlayerWithEnvironment(
            playerPos = pBlocked1,
            playerRadius = 18f,
            moveInput = Vec2(1f, 0f),
            baseSpeed = speed,
            dt = 0.016f,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            enemies = emptyList(),
            events = events
        )
        assertEquals(0, events.count { it is EngineEvent.EnvironmentalFeedback })

        // After cooldown expires, feedback fires again.
        env.tickCooldowns(0.40f)
        env.movePlayerWithEnvironment(
            playerPos = pBlocked1,
            playerRadius = 18f,
            moveInput = Vec2(1f, 0f),
            baseSpeed = speed,
            dt = 0.016f,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            enemies = emptyList(),
            events = events
        )
        assertEquals(1, events.count { it is EngineEvent.EnvironmentalFeedback && it.kind == EnvironmentalFeedbackKind.BLOCKED_PUSH })
    }

    @Test
    fun terrainPermissions_bridgeAllowsPlayerButBlocksBoulder() {
        val bridgeRect = RoomRect(220f, 240f, 160f, 120f)
        val env = EnvironmentSystem()
        env.loadRoom(
            roomId = "R_BRIDGE",
            definition = RoomEnvironmentDef(
                terrainRegions = listOf(TerrainRegion.bridge("br_1", bridgeRect)),
                boulders = listOf(MovableBoulderDef("b_bridge", Vec2(195f, 300f), collisionRadius = 22f))
            )
        )
        val events = mutableListOf<EngineEvent>()
        // Pushing boulder onto bridge closes remaining gap to bridge edge, then stops and emits feedback.
        var bridgePusher = Vec2(155f, 300f)
        repeat(8) {
            bridgePusher = env.movePlayerWithEnvironment(
                playerPos = bridgePusher,
                playerRadius = 18f,
                moveInput = Vec2(1f, 0f),
                baseSpeed = 200f,
                dt = 0.05f,
                walkableRects = listOf(arenaRect),
                obstacles = emptyList(),
                enemies = emptyList(),
                events = events
            )
        }
        assertTrue(env.currentBoulders().single().position.x <= 198.01f)
        assertTrue(events.any { it is EngineEvent.EnvironmentalFeedback && it.kind == EnvironmentalFeedbackKind.BLOCKED_PUSH })

        // Player alone can walk freely across the bridge.
        val playerOnBridge = env.movePlayerWithEnvironment(
            playerPos = Vec2(250f, 300f),
            playerRadius = 18f,
            moveInput = Vec2(1f, 0f),
            baseSpeed = 200f,
            dt = 0.05f,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            enemies = emptyList(),
            events = mutableListOf()
        )
        assertEquals(260f, playerOnBridge.x, 0.01f)
        assertTrue(env.isTerrainPermitted(Vec2(300f, 300f), 18f, isPlayer = true))
        assertFalse(env.isTerrainPermitted(Vec2(300f, 300f), 22f, isBoulder = true))

        // Verify custom permission region blocks enemies when disallowed.
        val restricted = TerrainRegion(
            id = "no_enemy",
            rect = RoomRect(400f, 200f, 100f, 100f),
            kind = TerrainKind.RESTRICTED,
            permission = TerrainPermission(allowPlayer = true, allowEnemy = false, allowBoulder = true)
        )
        val env2 = EnvironmentSystem()
        env2.loadRoom("R2", RoomEnvironmentDef(terrainRegions = listOf(restricted)))
        assertFalse(env2.isTerrainPermitted(Vec2(450f, 250f), 18f, isEnemy = true))
        assertTrue(env2.isTerrainPermitted(Vec2(450f, 250f), 18f, isPlayer = true))
    }

    @Test
    fun attackDisplacement_matchesExactApprovedThresholdsAndMaceModifiers() {
        val config = EnvironmentConfig.DEFAULT
        val mace = DebugEquipmentCatalog.EARTH_MACE

        val stonebreakerBase = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEBREAKER, null)
        val stonebreakerMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEBREAKER, mace)
        val boulderToss = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_BOULDER_TOSS, null)
        val neutralStrikeMace = EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_STRIKE, mace)

        assertEquals(55f, stonebreakerBase.knockbackUnits, 0.001f)
        assertEquals(27.5f, config.resolveLaunchDistance(stonebreakerBase.knockbackUnits), 0.001f)

        assertEquals(68.75f, stonebreakerMace.knockbackUnits, 0.001f)
        assertEquals(34.375f, config.resolveLaunchDistance(stonebreakerMace.knockbackUnits), 0.001f)

        assertEquals(90f, boulderToss.knockbackUnits, 0.001f)
        assertEquals(45f, config.resolveLaunchDistance(boulderToss.knockbackUnits), 0.001f)

        assertEquals(20f, neutralStrikeMace.knockbackUnits, 0.001f)
        assertEquals(0f, config.resolveLaunchDistance(neutralStrikeMace.knockbackUnits), 0.001f)

        // Configurable impact damage tiers.
        assertEquals(0, config.impactDamageForSpeed(99.9f))
        assertEquals(2, config.impactDamageForSpeed(100f))
        assertEquals(2, config.impactDamageForSpeed(219.9f))
        assertEquals(4, config.impactDamageForSpeed(220f))
        assertEquals(4, config.impactDamageForSpeed(349.9f))
        assertEquals(6, config.impactDamageForSpeed(350f))
    }

    @Test
    fun sweptImpactSpeed_isFrameRateIndependentAcrossMultipleDtValues() {
        val dtValues = listOf(0.008f, 0.016f, 0.033f, 0.050f)
        val recordedSpeeds = mutableListOf<Float>()
        val recordedDamages = mutableListOf<Int>()

        for (dt in dtValues) {
            val env = EnvironmentSystem()
            // Boulder starts at x=200 (r=22). Enemy at x=257 (r=20). Contact distance = 257 - 42 - 200 = 15f.
            env.loadRoom(
                roomId = "R_FPS",
                definition = RoomEnvironmentDef(
                    boulders = listOf(MovableBoulderDef("b1", Vec2(200f, 300f), collisionRadius = 22f))
                )
            )
            assertTrue(
                env.launchBoulder(
                    boulderId = "b1",
                    direction = Vec2(1f, 0f),
                    appliedKnockback = EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS, // 90 -> 45 dist
                    sourceElement = ElementType.EARTH,
                    fromEnemy = false,
                    sourceEntityKey = EnvironmentSystem.PLAYER_CREATURE_KEY
                )
            )
            val target = enemy(1, Vec2(257f, 300f), hp = 20, radius = 20f, size = SizeCategory.MEDIUM)
            var hitSpeed = -1f
            var hitDamage = -1
            val cb = object : EnvironmentSystem.CombatImpactCallbacks {
                override fun onBoulderHitPlayer(
                    boulderId: String, damage: Int, impactSpeed: Float,
                    sourceElement: ElementType?, fromEnemy: Boolean, events: MutableList<EngineEvent>
                ) = Unit

                override fun onBoulderHitEnemy(
                    enemyIndex: Int, enemy: EnemyEntity, boulderId: String, damage: Int, impactSpeed: Float,
                    sourceElement: ElementType?, fromEnemy: Boolean, sourceEnemyId: Int?, events: MutableList<EngineEvent>
                ) {
                    hitSpeed = impactSpeed
                    hitDamage = damage
                }
            }
            var t = 0f
            while (t < 0.30f && hitSpeed < 0f) {
                env.updateLaunchedBoulders(
                    dt = dt,
                    walkableRects = listOf(arenaRect),
                    obstacles = emptyList(),
                    playerPos = Vec2(50f, 50f),
                    playerRadius = 18f,
                    playerSize = SizeCategory.MEDIUM,
                    enemies = listOf(target),
                    callbacks = cb,
                    events = mutableListOf()
                )
                t += dt
            }
            assertTrue("Expected hit for dt=$dt", hitSpeed > 0f)
            recordedSpeeds += hitSpeed
            recordedDamages += hitDamage
        }

        // Exact analytical speed at d=15 of D=45, T=0.22: (90/0.22)*sqrt(1 - 15/45) = 334.02127f -> 4 HP.
        val expected = (90f / 0.22f) * kotlin.math.sqrt(1f - 15f / 45f)
        recordedSpeeds.forEach { speed ->
            assertTrue("Expected $expected, got $speed", abs(speed - expected) < 0.05f)
        }
        assertTrue(recordedDamages.all { it == 4 })
    }

    @Test
    fun launchedBoulder_oneHitPerCreature_sizePenetrationRules_selfHit_andFriendlyFire() {
        val env = EnvironmentSystem()
        // Boulder (MEDIUM, r=22) launched east from x=200 with D=45.
        // SMALL enemy (r=10) at x=240 (contact at d=8).
        // Dead LARGE enemy (r=15) at x=248 (passed through).
        // LARGE living enemy (r=15) at x=265 (contact at d=28 -> stops!).
        env.loadRoom(
            roomId = "R_SIZE",
            definition = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("b1", Vec2(200f, 300f), collisionRadius = 22f, sizeCategory = SizeCategory.MEDIUM))
            )
        )
        env.launchBoulder(
            boulderId = "b1",
            direction = Vec2(1f, 0f),
            appliedKnockback = 90f,
            sourceElement = null,
            fromEnemy = true,
            sourceEntityKey = "ENEMY_99"
        )
        val enemies = listOf(
            enemy(1, Vec2(240f, 300f), hp = 10, radius = 10f, size = SizeCategory.SMALL),
            enemy(2, Vec2(248f, 300f), hp = 0, radius = 15f, size = SizeCategory.LARGE),
            enemy(3, Vec2(265f, 300f), hp = 10, radius = 15f, size = SizeCategory.LARGE)
        )
        val hitLog = mutableListOf<String>()
        val cb = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun onBoulderHitPlayer(
                boulderId: String, damage: Int, impactSpeed: Float,
                sourceElement: ElementType?, fromEnemy: Boolean, events: MutableList<EngineEvent>
            ) {
                hitLog += "PLAYER:$damage"
            }

            override fun onBoulderHitEnemy(
                enemyIndex: Int, enemy: EnemyEntity, boulderId: String, damage: Int, impactSpeed: Float,
                sourceElement: ElementType?, fromEnemy: Boolean, sourceEnemyId: Int?, events: MutableList<EngineEvent>
            ) {
                hitLog += "ENEMY_${enemy.id}:$damage"
            }
        }
        repeat(15) {
            env.updateLaunchedBoulders(
                dt = 0.016f,
                walkableRects = listOf(arenaRect),
                obstacles = emptyList(),
                playerPos = Vec2(50f, 50f),
                playerRadius = 18f,
                playerSize = SizeCategory.MEDIUM,
                enemies = enemies,
                callbacks = cb,
                events = mutableListOf()
            )
        }
        // Hit enemy 1 (SMALL, continued), skipped dead enemy 2, hit enemy 3 (LARGE, stopped), each ONCE.
        assertEquals(2, hitLog.size)
        assertTrue(hitLog[0].startsWith("ENEMY_1:"))
        assertTrue(hitLog[1].startsWith("ENEMY_3:"))
        assertNull(env.currentBoulders().single().activeLaunch)

        // Player self-hit when boulder moves into player.
        env.loadRoom("R_SELF", RoomEnvironmentDef(boulders = listOf(MovableBoulderDef("b2", Vec2(200f, 300f), 22f))))
        env.launchBoulder("b2", Vec2(1f, 0f), 90f, ElementType.EARTH, fromEnemy = false, sourceEntityKey = null)
        hitLog.clear()
        env.updateLaunchedBoulders(
            dt = 0.05f,
            walkableRects = listOf(arenaRect),
            obstacles = emptyList(),
            playerPos = Vec2(248f, 300f),
            playerRadius = 18f,
            playerSize = SizeCategory.MEDIUM,
            enemies = emptyList(),
            callbacks = cb,
            events = mutableListOf()
        )
        assertEquals(1, hitLog.size)
        assertTrue(hitLog[0].startsWith("PLAYER:"))
    }

    @Test
    fun attribution_stoneguardAbsorption_andTrainerSelfDefeatProtection() {
        // 1. Stoneguard absorbs 4 HP boulder hit partially; ledger excludes absorbed damage & overkill.
        val sg = StoneguardState().apply { activate(displayedMaxHp = 30) } // 3 temp HP
        val absorb = sg.absorbDamage(4L)
        assertEquals(3, absorb.absorbedDamage)
        assertEquals(1L, absorb.actualHpDamage)
        assertTrue(absorb.broke)

        var ledger = EnemyDamageLedger.empty()
        ledger = ledger.record(ElementType.EARTH, hpBefore = 10, hpAfter = 6) // 4 player Earth
        ledger = ledger.recordUnattributed(hpBefore = 6, hpAfter = 2) // 4 enemy boulder unattributed
        ledger = ledger.record(ElementType.NEUTRAL, hpBefore = 2, hpAfter = -5) // 2 actual (overkill excluded)
        assertEquals(10L, ledger.totalActualDamage)
        assertEquals(4L, ledger.unattributedDamage)
        assertEquals(4L, ledger.contributionOf(ElementType.EARTH))
        assertEquals(2L, ledger.contributionOf(ElementType.NEUTRAL))
        assertEquals(0.4, ledger.contributionFraction(ElementType.EARTH), 0.0001)
        assertEquals(0.4, ledger.unattributedFraction, 0.0001)

        // 2. Trainer selfWallMinHp protects Earth Trainer from enemy-caused boulder self-defeat.
        val trainerCfg = MultiAttackEnemyCatalog.configFor(TrainingCombat.EARTH_TRAINER_ID)
        assertNotNull(trainerCfg)
        assertEquals(1, trainerCfg!!.selfWallMinHp)
    }

    @Test
    fun breakables_plates_puzzleResetOnReentry_suspensionPreserve_andRewardPersistence() {
        val bDef = MovableBoulderDef(
            id = "b_puz",
            initialPos = Vec2(200f, 300f),
            completedPos = Vec2(350f, 300f),
            puzzleId = "PUZ_GATE"
        )
        val brDef = BreakableObjectDef(
            id = "br_1",
            kind = EnvironmentalObjectKind.BREAKABLE_BRAMBLE,
            position = Vec2(260f, 200f),
            revealedRewardId = "REW_AES_1"
        )
        val plate1 = PressurePlateDef(id = "P1", position = Vec2(350f, 300f), puzzleId = "PUZ_GATE")
        val plate2 = PressurePlateDef(id = "P2", position = Vec2(350f, 400f), puzzleId = "PUZ_GATE")
        val puzzle = PuzzleDef(
            id = "PUZ_GATE",
            requiredPlateIds = setOf("P1", "P2"),
            continuousOccupancy = true,
            permanent = true,
            completedBoulderPositions = mapOf("b_puz" to Vec2(350f, 300f)),
            revealedRewardId = "REW_PUZ_1"
        )
        val reward1 = RewardDef(
            id = "REW_AES_1",
            position = Vec2(260f, 200f),
            aesAmount = 15L,
            startsHidden = true,
            revealedByBreakableId = "br_1"
        )
        val reward2 = RewardDef(
            id = "REW_PUZ_1",
            position = Vec2(450f, 300f),
            aesAmount = 25L,
            startsHidden = true,
            revealedByPuzzleId = "PUZ_GATE"
        )
        val def = RoomEnvironmentDef(
            boulders = listOf(bDef),
            breakables = listOf(brDef),
            plates = listOf(plate1, plate2),
            puzzles = listOf(puzzle),
            rewards = listOf(reward1, reward2)
        )

        val env = EnvironmentSystem()
        val events = mutableListOf<EngineEvent>()
        env.loadRoom("13.1.90", def)

        // Initially hidden rewards, unbroken bramble.
        assertEquals(RewardLifecycleState.HIDDEN, env.currentRewards().first { it.id == "REW_AES_1" }.lifecycle)

        // Enemy damaging attack destroys bramble and still reveals REW_AES_1!
        env.applyMeleeAttack(
            origin = Vec2(230f, 200f),
            direction = Vec2(1f, 0f),
            reach = 60f,
            halfWidth = 20f,
            appliedKnockback = 0f,
            sourceElement = null,
            fromEnemy = true,
            sourceEntityKey = "ENEMY_1",
            obstacles = emptyList(),
            events = events
        )
        assertTrue(env.currentBreakables().single().destroyed)
        assertEquals(RewardLifecycleState.REVEALED, env.currentRewards().first { it.id == "REW_AES_1" }.lifecycle)

        // Partial pickup transitions to PARTIALLY_COLLECTED.
        val partial = env.collectRewardPartial("REW_AES_1", 6L, events)
        assertNotNull(partial)
        assertEquals(6L, partial!!.collectedAes)
        assertEquals(9L, partial.remainingAes)
        assertEquals(RewardLifecycleState.PARTIALLY_COLLECTED, partial.lifecycle)

        // Push boulder partway after 0.15s sustained contact + 0.15s accel ramp (incomplete puzzle), capture suspension snapshot, restore preserves active state.
        var pushPos = Vec2(160f, 300f)
        repeat(6) {
            pushPos = env.movePlayerWithEnvironment(
                playerPos = pushPos, playerRadius = 18f,
                moveInput = Vec2(1f, 0f), baseSpeed = 200f, dt = 0.05f,
                walkableRects = listOf(arenaRect), obstacles = emptyList(), enemies = emptyList(), events = events
            )
        }
        val suspended = env.captureActiveSnapshot()
        assertEquals(205.25f, suspended.boulders.single().position.x, 0.02f)

        // Room re-entry resets incomplete puzzle boulder back to initialPos while preserving partial reward state!
        env.loadRoom(
            roomId = "13.1.90",
            definition = def,
            persistentRevealedRewardIds = setOf("REW_AES_1"),
            persistentRewardRemainingAesById = mapOf("REW_AES_1" to 9L)
        )
        assertEquals(200f, env.currentBoulders().single().position.x, 0.01f)
        val reloadedR1 = env.currentRewards().first { it.id == "REW_AES_1" }
        assertEquals(RewardLifecycleState.PARTIALLY_COLLECTED, reloadedR1.lifecycle)
        assertEquals(9L, reloadedR1.remainingAes)

        // Restoring suspension snapshot brings back active mid-puzzle position.
        env.restoreActiveSnapshot(suspended)
        assertEquals(205.25f, env.currentBoulders().single().position.x, 0.02f)

        // Simultaneous occupancy: player on P1 alone does not complete; enemy on P2 + player on P1 completes!
        env.updatePlatesAndPuzzles(Vec2(350f, 300f), 18f, emptyList(), events)
        assertFalse("PUZ_GATE" in env.currentCompletedPuzzleIds())
        val eOnP2 = enemy(10, Vec2(350f, 400f))
        env.updatePlatesAndPuzzles(Vec2(350f, 300f), 18f, listOf(eOnP2), events)
        assertTrue("PUZ_GATE" in env.currentCompletedPuzzleIds())
        assertEquals(RewardLifecycleState.REVEALED, env.currentRewards().first { it.id == "REW_PUZ_1" }.lifecycle)

        // Atomic one-time pickup prevents duplicate collection.
        val pickup1 = env.collectRewardAtomically("REW_PUZ_1", events)
        val pickup2 = env.collectRewardAtomically("REW_PUZ_1", events)
        assertEquals(25L, pickup1?.collectedAes)
        assertNull(pickup2)

        // Re-entry after permanent completion restores designated completed boulder position & collected state.
        env.loadRoom(
            roomId = "13.1.90",
            definition = def,
            persistentCompletedPuzzleIds = setOf("PUZ_GATE"),
            persistentRevealedRewardIds = setOf("REW_AES_1", "REW_PUZ_1"),
            persistentCollectedRewardIds = setOf("REW_PUZ_1")
        )
        assertEquals(Vec2(350f, 300f), env.currentBoulders().single().position)
        assertEquals(RewardLifecycleState.COLLECTED, env.currentRewards().first { it.id == "REW_PUZ_1" }.lifecycle)
    }

    @Test
    fun adventurePayload_isBackwardCompatible_andPreservesPuzzleAndRewardState() {
        val base = AdventurePermanentState.fresh("Hero")
        // Verify old v1 JSON without new fields decodes cleanly with empty defaults.
        val oldJson = AdventureJsonCodec.encodePermanent(base, "INST_ENV_1")
        assertFalse(oldJson.contains("completedPuzzleIds"))
        val oldDecoded = AdventureJsonCodec.decodePermanent(oldJson, AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION)
        assertTrue(oldDecoded is AdventureDecodeResult.Success)
        val oldState = (oldDecoded as AdventureDecodeResult.Success).value.state
        assertTrue(oldState.completedPuzzleIds.isEmpty())
        assertTrue(oldState.revealedRewardIds.isEmpty())
        assertTrue(oldState.collectedRewardIds.isEmpty())
        assertTrue(oldState.rewardRemainingAesById.isEmpty())

        // Verify populated puzzle & reward fields round-trip cleanly.
        val populated = base.copy(
            completedPuzzleIds = setOf("PUZ_GATE"),
            revealedRewardIds = setOf("REW_AES_1", "REW_PUZ_1"),
            collectedRewardIds = setOf("REW_PUZ_1"),
            rewardRemainingAesById = mapOf("REW_AES_1" to 9L)
        )
        val json = AdventureJsonCodec.encodePermanent(populated, "INST_ENV_2")
        val decoded = AdventureJsonCodec.decodePermanent(json, AdventureJsonCodec.CURRENT_PAYLOAD_FORMAT_VERSION)
        assertTrue(decoded is AdventureDecodeResult.Success)
        val state = (decoded as AdventureDecodeResult.Success).value.state
        assertEquals(setOf("PUZ_GATE"), state.completedPuzzleIds)
        assertEquals(setOf("REW_AES_1", "REW_PUZ_1"), state.revealedRewardIds)
        assertEquals(setOf("REW_PUZ_1"), state.collectedRewardIds)
        assertEquals(mapOf("REW_AES_1" to 9L), state.rewardRemainingAesById)
    }

    @Test
    fun engineIntegration_supportAbilityDoesNotBreakObjects_andRewardEventsFire() {
        val bramble = BreakableObjectDef(
            id = "br_eng",
            kind = EnvironmentalObjectKind.BREAKABLE_BRANCH,
            position = Vec2(210f, 300f),
            revealedRewardId = "rew_eng"
        )
        val reward = RewardDef(
            id = "rew_eng",
            position = Vec2(210f, 300f),
            aesAmount = 12L,
            startsHidden = true,
            revealedByBreakableId = "br_eng"
        )
        val zone = testZone(
            defaultSpawn = Vec2(160f, 300f),
            environment = RoomEnvironmentDef(
                breakables = listOf(bramble),
                rewards = listOf(reward)
            )
        )
        val registry = MapZoneRegistry(listOf(zone))
        val engine = GameEngine(zoneRegistry = registry)
        val perm = AdventurePermanentState.fresh("Hero")
        val resume = AdventureResumeState(roomId = zone.id, entranceId = "ent_main", visitId = "V1")
        engine.enterAdventureRoom(perm, resume)
        engine.setMoveInput(Vec2(1f, 0f))
        // Face east toward branch without stepping onto it.
        engine.tick(0.01f)
        engine.setMoveInput(Vec2.Zero)

        // Composure (support ability) does NOT destroy the branch!
        assertTrue(engine.castNeutralAbility(NeutralAbility.COMPOSURE))
        engine.tick(0.016f)
        assertFalse(engine.snapshot().breakables.single().destroyed)
        assertEquals(RewardLifecycleState.HIDDEN, engine.snapshot().rewards.single().lifecycle)

        // Advance past cast lock + cooldown, then Neutral Strike (damaging) destroys it in 1 hit!
        repeat(45) { engine.tick(0.05f) }
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        val strikeEvents = engine.tick(0.016f)
        assertTrue(engine.snapshot().breakables.single().destroyed)
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)
        assertTrue(strikeEvents.any { it is EngineEvent.BreakableDestroyed && it.revealedRewardId == "rew_eng" })

        // Walking onto revealed reward exposes contextual "Pick Up" without auto-collecting.
        engine.setMoveInput(Vec2(1f, 0f))
        var rewardEvents = 0
        repeat(4) {
            rewardEvents += engine.tick(0.05f).count { it is EngineEvent.RewardCollected }
        }
        engine.setMoveInput(Vec2.Zero)
        assertEquals(0, rewardEvents)
        assertEquals(RewardLifecycleState.REVEALED, engine.snapshot().rewards.single().lifecycle)
        val pickupTarget = engine.snapshot().contextualInteract
        assertNotNull(pickupTarget)
        assertEquals("Pick Up", pickupTarget!!.label)

        // Explicit activation collects Aes atomically once; duplicate activation does nothing.
        val firstPickup = engine.triggerContextualInteract(pickupTarget)
        assertEquals(1, firstPickup.count { it is EngineEvent.RewardCollected })
        assertTrue(engine.triggerContextualInteract(pickupTarget).isEmpty())
        assertEquals(RewardLifecycleState.COLLECTED, engine.snapshot().rewards.single().lifecycle)
    }

    @Test
    fun engineBoulderHit_belowMinKnockback_doesNotLaunch() {
        val wall = ObstacleRect(280f, 200f, 40f, 200f, ObstacleKind.STONE_PILLAR)
        val zone = testZone(
            defaultSpawn = Vec2(160f, 300f),
            obstacles = listOf(wall),
            environment = RoomEnvironmentDef(
                boulders = listOf(MovableBoulderDef("b_eng", Vec2(210f, 300f), collisionRadius = 22f))
            )
        )
        val registry = MapZoneRegistry(listOf(zone))
        val engine = GameEngine(zoneRegistry = registry)
        val perm = AdventurePermanentState.fresh("Hero")
        engine.enterAdventureRoom(perm, AdventureResumeState(roomId = zone.id, entranceId = "ent_main", visitId = "V2"))

        // Face east and hit boulder with Neutral Strike (0 KB < 40 -> does NOT launch).
        engine.setMoveInput(Vec2(1f, 0f))
        engine.tick(0.01f)
        engine.setMoveInput(Vec2.Zero)
        assertTrue(engine.castNeutralAbility(NeutralAbility.STRIKE))
        repeat(10) { engine.tick(0.03f) }
        assertEquals(210f, engine.snapshot().boulders.single().position.x, 0.01f)
        assertNull(engine.snapshot().boulders.single().activeLaunch)
    }

    @Test
    fun environmentSystem_reentryWithCompletedPuzzle_restoresDesignatedPositionsEvenIfBoulderMoved() {
        val def = RoomEnvironmentDef(
            boulders = listOf(
                MovableBoulderDef(
                    id = "b_slot",
                    initialPos = Vec2(120f, 300f),
                    completedPos = Vec2(420f, 300f),
                    puzzleId = "PUZ_PERSIST"
                )
            ),
            puzzles = listOf(
                PuzzleDef(
                    id = "PUZ_PERSIST",
                    requiredPlateIds = setOf("P_ONLY"),
                    permanent = true,
                    completedBoulderPositions = mapOf("b_slot" to Vec2(500f, 320f))
                )
            ),
            plates = listOf(PressurePlateDef(id = "P_ONLY", position = Vec2(420f, 300f), puzzleId = "PUZ_PERSIST"))
        )
        val env = EnvironmentSystem()
        env.loadRoom("13.1.90", def, persistentCompletedPuzzleIds = setOf("PUZ_PERSIST"))
        // Puzzle map override takes priority over boulderDef.completedPos.
        assertEquals(Vec2(500f, 320f), env.currentBoulders().single().position)
        assertTrue(env.currentPlates().single().isPressed)
    }
}
