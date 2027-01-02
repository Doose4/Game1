package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GameEngine
import com.example.game.GamePalette
import com.example.game.GameSoundEffect
import com.example.game.InteractableNode
import com.example.game.InteractableType
import com.example.game.ObstacleKind
import com.example.game.ObstacleRect
import com.example.game.RoomRect
import com.example.game.TrainingEncounter
import com.example.game.Vec2
import com.example.game.ZoneDefinition
import com.example.game.combat.CombatKeyGesture
import com.example.game.environment.BreakableObjectDef
import com.example.game.environment.ContextualInteractKind
import com.example.game.environment.ContextualInteractTarget
import com.example.game.environment.ContextualInteractionConfig
import com.example.game.environment.ContextualInteractionResolver
import com.example.game.environment.EnvironmentConfig
import com.example.game.environment.EnvironmentSystem
import com.example.game.environment.EnvironmentalAudioKind
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.InteractionVerb
import com.example.game.environment.MovableBoulderDef
import com.example.game.environment.PressurePlateDef
import com.example.game.environment.RewardDef
import com.example.game.environment.RoomEnvironmentDef
import com.example.game.environment.SizeCategory
import com.example.game.environment.VisualBounds
import com.example.ui.GameHud
import com.example.ui.theme.VeiledCompassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-mdpi")
class GateB13InteractionAndPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun testZone(
        interactables: List<InteractableNode> = emptyList(),
        obstacles: List<ObstacleRect> = emptyList(),
        environment: RoomEnvironmentDef = RoomEnvironmentDef.EMPTY
    ): ZoneDefinition = ZoneDefinition(
        id = "TEST_B13",
        title = "Gate B1.3 Test",
        subtitle = "Synthetic",
        virtueTheme = "Test",
        difficultyLabel = "Safe",
        worldWidth = 800f,
        worldHeight = 600f,
        groundBaseColorArgb = 0xFF151926L,
        groundAccentColorArgb = 0xFF242D42L,
        particleColorArgb = GamePalette.NEUTRAL_GRAY,
        defaultSpawn = Vec2(400f, 300f),
        isSafeZone = true,
        isLairCorruptionActive = false,
        walkableRects = listOf(RoomRect(0f, 0f, 800f, 600f)),
        obstacles = obstacles,
        exits = emptyList(),
        interactables = interactables,
        enemySpawns = emptyList(),
        compassOrder = null,
        compassDescription = null,
        compassRegion = null,
        environment = environment
    )

    private fun node(
        id: String,
        pos: Vec2,
        verb: InteractionVerb,
        type: InteractableType = InteractableType.INTERACTION_SIGN,
        radius: Float = 44f
    ): InteractableNode = InteractableNode(
        id = id,
        label = verb.defaultLabel,
        type = type,
        position = pos,
        radius = radius,
        accentColorArgb = GamePalette.BURNISHED_GOLD,
        dialogueTitle = id,
        dialogueBody = "Synthetic",
        interactionVerb = verb
    )

    private fun enemy(
        id: Int,
        pos: Vec2,
        hp: Int,
        size: SizeCategory,
        radius: Float = 16f
    ): EnemyEntity = EnemyEntity(
        id = id,
        enemyId = "SYNTH_$id",
        position = pos,
        homePosition = pos,
        hp = hp,
        maxHp = hp.coerceAtLeast(1),
        facing = Vec2(-1f, 0f),
        element = ElementType.NEUTRAL,
        radius = radius,
        isMiniBoss = false,
        isBoss = false,
        sizeCategory = size
    )

    @Test
    fun resolver_supportsAllSixVerbs_andNeverLeaksRewardIdentity() {
        val resolver = ContextualInteractionResolver()
        val env = EnvironmentSystem()
        env.loadRoom(
            "TEST_VERBS",
            RoomEnvironmentDef(
                rewards = listOf(
                    RewardDef(
                        id = "SECRET_GOLD_CACHE_999",
                        position = Vec2(105f, 100f),
                        radius = 20f,
                        aesAmount = 42L,
                        startsHidden = false
                    )
                )
            )
        )

        val pickup = resolver.resolve(
            playerPos = Vec2(100f, 100f),
            playerRadius = 18f,
            playerFacing = Vec2(1f, 0f),
            interactables = emptyList(),
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertNotNull(pickup)
        assertEquals(InteractionVerb.PICK_UP, pickup!!.verb)
        assertEquals("Pick Up", pickup.label)
        assertFalse(pickup.label.contains("42"))
        assertFalse(pickup.label.contains("AES", ignoreCase = true))
        assertFalse(pickup.label.contains("SECRET", ignoreCase = true))

        val expectedLabels = mapOf(
            InteractionVerb.PICK_UP to "Pick Up",
            InteractionVerb.TALK to "Talk",
            InteractionVerb.READ to "Read",
            InteractionVerb.OPEN to "Open",
            InteractionVerb.RING to "Ring",
            InteractionVerb.EXAMINE to "Examine"
        )
        expectedLabels.forEach { (verb, expectedLabel) ->
            val targetNode = node("N_${verb.name}", Vec2(100f, 100f), verb)
            assertEquals(verb, resolver.resolveVerb(targetNode))
            assertEquals(expectedLabel, resolver.resolveLabel(targetNode))
        }
    }

    @Test
    fun resolver_closestWins_facingPreferenceBreaksTie_andHysteresisPreventsFlicker() {
        val config = ContextualInteractionConfig(
            interactMargin = 14f,
            facingPreferenceUnits = 10f,
            hysteresisMarginUnits = 8f
        )
        val resolver = ContextualInteractionResolver(config)
        val env = EnvironmentSystem()

        val west = node("WEST_SIGN", Vec2(360f, 300f), InteractionVerb.READ, InteractableType.INTERACTION_SIGN)
        val east = node("EAST_BELL", Vec2(440f, 300f), InteractionVerb.RING, InteractableType.INTERACTION_BELL)
        val items = listOf(west, east)

        // Exact tie broken by facing east.
        val faceEast = resolver.resolve(
            playerPos = Vec2(400f, 300f),
            playerRadius = 18f,
            playerFacing = Vec2(1f, 0f),
            interactables = items,
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertEquals("EAST_BELL", faceEast?.id)

        // Flip facing west while still equidistant (score delta 20 > hysteresis 8) -> switches cleanly.
        val faceWest = resolver.resolve(
            playerPos = Vec2(400f, 300f),
            playerRadius = 18f,
            playerFacing = Vec2(-1f, 0f),
            interactables = items,
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertEquals("WEST_SIGN", faceWest?.id)

        // Hysteresis stability: slight jitter with neutral facing keeps WEST_SIGN sticky.
        resolver.reset()
        val first = resolver.resolve(
            playerPos = Vec2(398f, 300f), // dist west=38, east=42
            playerRadius = 18f,
            playerFacing = Vec2.Zero,
            interactables = items,
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertEquals("WEST_SIGN", first?.id)

        val jittered = resolver.resolve(
            playerPos = Vec2(403f, 300f), // dist west=43, east=37 (diff 6 <= hysteresis 8)
            playerRadius = 18f,
            playerFacing = Vec2.Zero,
            interactables = items,
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertEquals("WEST_SIGN", jittered?.id)

        // Crossing past hysteresis margin switches to EAST_BELL.
        val decisive = resolver.resolve(
            playerPos = Vec2(406f, 300f), // dist west=46, east=34 (diff 12 > hysteresis 8)
            playerRadius = 18f,
            playerFacing = Vec2.Zero,
            interactables = items,
            environmentSystem = env,
            obstacles = emptyList()
        )
        assertEquals("EAST_BELL", decisive?.id)
    }

    @Test
    fun resolver_blockedLos_outOfRange_duplicatePickup_andBellCooldownDeduplication() {
        val resolver = ContextualInteractionResolver(
            ContextualInteractionConfig(bellRingCooldownSec = 0.25f)
        )
        val env = EnvironmentSystem()
        env.loadRoom(
            "TEST_LOS",
            RoomEnvironmentDef(
                rewards = listOf(
                    RewardDef("REW_1", Vec2(120f, 100f), radius = 20f, aesAmount = 10L, startsHidden = false)
                )
            )
        )
        val wall = listOf(ObstacleRect(x = 108f, y = 60f, width = 8f, height = 80f, kind = ObstacleKind.CASTLE_WALL))
        val bell = node("BELL_1", Vec2(115f, 100f), InteractionVerb.RING, InteractableType.INTERACTION_BELL)

        // Wall blocks line of sight for both reward and bell.
        assertNull(resolver.resolve(Vec2(95f, 100f), 18f, Vec2(1f, 0f), listOf(bell), env, wall))
        val blockedBellTarget = ContextualInteractTarget(
            ContextualInteractKind.INTERACTABLE, bell.id, "Ring", GamePalette.BURNISHED_GOLD, InteractionVerb.RING
        )
        assertTrue(resolver.activate(blockedBellTarget, Vec2(95f, 100f), 18f, Vec2(1f, 0f), listOf(bell), env, wall) {}.isEmpty())

        // Out of range clears target and rejects stale activation.
        assertNull(resolver.resolve(Vec2(300f, 300f), 18f, Vec2(-1f, 0f), listOf(bell), env, emptyList()))
        assertTrue(resolver.activate(blockedBellTarget, Vec2(300f, 300f), 18f, Vec2(-1f, 0f), listOf(bell), env, emptyList()) {}.isEmpty())

        // Duplicate pickup prevention + REWARD_COLLECTED emitted once.
        val pickupTarget = resolver.resolve(Vec2(118f, 100f), 18f, Vec2(1f, 0f), emptyList(), env, emptyList())
        assertEquals(ContextualInteractKind.REWARD_PICKUP, pickupTarget?.kind)
        val firstPick = resolver.activate(pickupTarget, Vec2(118f, 100f), 18f, Vec2(1f, 0f), emptyList(), env, emptyList()) {}
        assertEquals(1, firstPick.filterIsInstance<EngineEvent.RewardCollected>().size)
        assertEquals(
            1,
            firstPick.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
                .count { it.kind == EnvironmentalAudioKind.REWARD_COLLECTED }
        )
        assertTrue(resolver.activate(pickupTarget, Vec2(118f, 100f), 18f, Vec2(1f, 0f), emptyList(), env, emptyList()) {}.isEmpty())

        // Bell ring emits BELL_RUNG + BELL_CHIME and enforces cooldown deduplication.
        val ring1 = resolver.activate(blockedBellTarget, Vec2(115f, 100f), 18f, Vec2(1f, 0f), listOf(bell), env, emptyList()) {}
        assertEquals(
            1,
            ring1.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
                .count { it.kind == EnvironmentalAudioKind.BELL_RUNG }
        )
        assertEquals(1, ring1.filterIsInstance<EngineEvent.SoundTriggered>().count { it.sound == GameSoundEffect.BELL_CHIME })

        // Immediate repeat suppressed.
        assertTrue(resolver.activate(blockedBellTarget, Vec2(115f, 100f), 18f, Vec2(1f, 0f), listOf(bell), env, emptyList()) {}.isEmpty())
        resolver.tickCooldowns(0.30f)
        val ring2 = resolver.activate(blockedBellTarget, Vec2(115f, 100f), 18f, Vec2(1f, 0f), listOf(bell), env, emptyList()) {}
        assertEquals(
            1,
            ring2.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
                .count { it.kind == EnvironmentalAudioKind.BELL_RUNG }
        )
    }

    @Test
    fun mediumBoulderClassification_continuesThroughSmallAndDefeatedMedium_stopsOnSurvivingMedium() {
        // Verify practice boulder is MEDIUM while retaining 96x96 visual bounds and 48f collision radius.
        val practiceBoulder = DebugTrainingRoom.createEnvironmentalPracticeEnvironment().boulders.single()
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_BOULDER_ID, practiceBoulder.id)
        assertEquals(SizeCategory.MEDIUM, practiceBoulder.sizeCategory)
        assertEquals(48f, practiceBoulder.collisionRadius, 0.001f)
        assertEquals(VisualBounds(width = 96f, height = 96f), practiceBoulder.visualBounds)

        // Scenario A: launched MEDIUM boulder passes through SMALL, passes through MEDIUM killed on impact,
        // hits surviving MEDIUM and stops, each hit exactly once.
        val env = EnvironmentSystem(EnvironmentConfig.DEFAULT)
        env.loadRoom(
            "TEST_MEDIUM_PASS",
            RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef(
                        id = "B_MED",
                        initialPos = Vec2(100f, 300f),
                        collisionRadius = 48f,
                        sizeCategory = SizeCategory.MEDIUM,
                        visualBounds = VisualBounds(96f, 96f)
                    )
                )
            )
        )
        val enemies = mutableListOf(
            enemy(1, Vec2(180f, 300f), hp = 20, size = SizeCategory.SMALL),
            enemy(2, Vec2(240f, 300f), hp = 2, size = SizeCategory.MEDIUM),
            enemy(3, Vec2(310f, 300f), hp = 20, size = SizeCategory.MEDIUM)
        )
        val hitsByEnemy = mutableMapOf<Int, Int>()
        val callbacks = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun onBoulderHitPlayer(
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                events: MutableList<EngineEvent>
            ) = Unit

            override fun onBoulderHitEnemy(
                enemyIndex: Int,
                enemy: EnemyEntity,
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                sourceEnemyId: Int?,
                events: MutableList<EngineEvent>
            ) {
                hitsByEnemy[enemy.id] = (hitsByEnemy[enemy.id] ?: 0) + 1
                enemies[enemyIndex] = enemy.copy(hp = (enemy.hp - maxOf(2, damage)).coerceAtLeast(0))
            }
        }

        val events = mutableListOf<EngineEvent>()
        assertTrue(env.launchBoulder("B_MED", Vec2(1f, 0f), appliedKnockback = 360f, sourceElement = ElementType.NEUTRAL, fromEnemy = false, events = events))
        repeat(20) {
            env.updateLaunchedBoulders(
                dt = 0.02f,
                walkableRects = listOf(RoomRect(0f, 0f, 900f, 600f)),
                obstacles = emptyList(),
                playerPos = Vec2(50f, 50f),
                playerRadius = 18f,
                playerSize = SizeCategory.MEDIUM,
                enemies = enemies,
                callbacks = callbacks,
                events = events
            )
        }
        assertEquals(1, hitsByEnemy[1]) // SMALL hit once and passed through
        assertEquals(1, hitsByEnemy[2]) // MEDIUM killed on impact -> hit once and passed through
        assertEquals(0, enemies[1].hp)
        assertEquals(1, hitsByEnemy[3]) // surviving MEDIUM hit once and stopped the boulder
        assertTrue(enemies[2].hp > 0)
        assertNull(env.currentBoulders().single().activeLaunch)
        assertTrue(env.currentBoulders().single().position.x < enemies[2].position.x)

        // Scenario B: LARGE remains independently supported and continues through surviving MEDIUM.
        val largeEnv = EnvironmentSystem(EnvironmentConfig.DEFAULT)
        largeEnv.loadRoom(
            "TEST_LARGE_PASS",
            RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef(
                        id = "B_LRG",
                        initialPos = Vec2(100f, 300f),
                        collisionRadius = 48f,
                        sizeCategory = SizeCategory.LARGE,
                        visualBounds = VisualBounds(96f, 96f)
                    )
                )
            )
        )
        val survivingMed = mutableListOf(enemy(10, Vec2(200f, 300f), hp = 20, size = SizeCategory.MEDIUM))
        val largeHits = mutableMapOf<Int, Int>()
        val largeCb = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun onBoulderHitPlayer(
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                events: MutableList<EngineEvent>
            ) = Unit

            override fun onBoulderHitEnemy(
                enemyIndex: Int,
                enemy: EnemyEntity,
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                sourceEnemyId: Int?,
                events: MutableList<EngineEvent>
            ) {
                largeHits[enemy.id] = (largeHits[enemy.id] ?: 0) + 1
                survivingMed[enemyIndex] = enemy.copy(hp = (enemy.hp - 1).coerceAtLeast(0))
            }
        }
        assertTrue(largeEnv.launchBoulder("B_LRG", Vec2(1f, 0f), appliedKnockback = 240f, sourceElement = ElementType.NEUTRAL, fromEnemy = false))
        repeat(20) {
            largeEnv.updateLaunchedBoulders(
                dt = 0.02f,
                walkableRects = listOf(RoomRect(0f, 0f, 900f, 600f)),
                obstacles = emptyList(),
                playerPos = Vec2(50f, 50f),
                playerRadius = 18f,
                playerSize = SizeCategory.MEDIUM,
                enemies = survivingMed,
                callbacks = largeCb,
                events = mutableListOf()
            )
        }
        assertEquals(1, largeHits[10])
        assertTrue(largeEnv.currentBoulders().single().position.x > survivingMed[0].position.x)
    }

    @Test
    fun mediumBoulder_continuesThroughPlayerDefeatedByImpact() {
        val env = EnvironmentSystem(EnvironmentConfig.DEFAULT)
        env.loadRoom(
            "TEST_PLAYER_KILL",
            RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef(
                        id = "B_MED",
                        initialPos = Vec2(100f, 300f),
                        collisionRadius = 48f,
                        sizeCategory = SizeCategory.MEDIUM
                    )
                )
            )
        )
        var playerHp = 1
        var hits = 0
        val cb = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun isPlayerAlive(): Boolean = playerHp > 0
            override fun onBoulderHitPlayer(
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                events: MutableList<EngineEvent>
            ) {
                hits++
                playerHp = 0
            }

            override fun onBoulderHitEnemy(
                enemyIndex: Int,
                enemy: EnemyEntity,
                boulderId: String,
                damage: Int,
                impactSpeed: Float,
                sourceElement: ElementType?,
                fromEnemy: Boolean,
                sourceEnemyId: Int?,
                events: MutableList<EngineEvent>
            ) = Unit
        }
        assertTrue(env.launchBoulder("B_MED", Vec2(1f, 0f), appliedKnockback = 240f, sourceElement = null, fromEnemy = true))
        repeat(20) {
            env.updateLaunchedBoulders(
                dt = 0.02f,
                walkableRects = listOf(RoomRect(0f, 0f, 900f, 600f)),
                obstacles = emptyList(),
                playerPos = Vec2(190f, 300f),
                playerRadius = 18f,
                playerSize = SizeCategory.MEDIUM,
                enemies = emptyList(),
                callbacks = cb,
                events = mutableListOf()
            )
        }
        assertEquals(1, hits)
        assertTrue(env.currentBoulders().single().position.x > 190f)
    }

    @Test
    fun environmentalAudioHooks_areTransitionDrivenAndDeduplicated() {
        val env = EnvironmentSystem(EnvironmentConfig.DEFAULT)
        env.loadRoom(
            "TEST_AUDIO",
            RoomEnvironmentDef(
                boulders = listOf(
                    MovableBoulderDef("B_AUDIO", Vec2(200f, 300f), collisionRadius = 24f, sizeCategory = SizeCategory.MEDIUM),
                    MovableBoulderDef("B_WALL", Vec2(140f, 120f), collisionRadius = 24f, sizeCategory = SizeCategory.MEDIUM)
                ),
                breakables = listOf(
                    BreakableObjectDef(
                        id = "BR_AUDIO",
                        kind = EnvironmentalObjectKind.BREAKABLE_BRANCH,
                        position = Vec2(320f, 300f),
                        collisionRadius = 20f
                    )
                ),
                plates = listOf(
                    PressurePlateDef("PL_AUDIO", Vec2(500f, 300f), radius = 24f)
                )
            )
        )
        val walkable = listOf(RoomRect(0f, 0f, 800f, 600f))
        val events = mutableListOf<EngineEvent>()
        val noopCb = object : EnvironmentSystem.CombatImpactCallbacks {
            override fun onBoulderHitPlayer(boulderId: String, damage: Int, impactSpeed: Float, sourceElement: ElementType?, fromEnemy: Boolean, events: MutableList<EngineEvent>) = Unit
            override fun onBoulderHitEnemy(enemyIndex: Int, enemy: EnemyEntity, boulderId: String, damage: Int, impactSpeed: Float, sourceElement: ElementType?, fromEnemy: Boolean, sourceEnemyId: Int?, events: MutableList<EngineEvent>) = Unit
        }

        // Launched boulder movement start fires ONCE across multiple moving ticks, stop fires ONCE after settling.
        env.launchBoulder("B_AUDIO", Vec2(1f, 0f), appliedKnockback = 240f, sourceElement = ElementType.NEUTRAL, fromEnemy = false, events = events)
        repeat(6) {
            env.updateLaunchedBoulders(0.02f, walkable, emptyList(), Vec2(50f, 50f), 18f, SizeCategory.MEDIUM, emptyList(), noopCb, events)
            env.flushBoulderMovementAudio(events)
            assertTrue(env.isAnyBoulderMoving())
        }
        val audioAfterMove = events.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
        assertEquals(1, audioAfterMove.count { it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STARTED })
        assertEquals(1, audioAfterMove.count { it.kind == EnvironmentalAudioKind.BRANCH_DESTROYED })
        assertEquals(0, audioAfterMove.count { it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED })

        // Let launch finish and confirm stop fires exactly once.
        repeat(25) {
            env.updateLaunchedBoulders(0.02f, walkable, emptyList(), Vec2(50f, 50f), 18f, SizeCategory.MEDIUM, emptyList(), noopCb, events)
            env.flushBoulderMovementAudio(events)
        }
        assertFalse(env.isAnyBoulderMoving())
        assertEquals(
            1,
            events.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
                .count { it.kind == EnvironmentalAudioKind.BOULDER_MOVE_STOPPED }
        )

        // Pressure plate emits PLATE_ACTIVATED once while held and PLATE_RELEASED once on exit.
        events.clear()
        repeat(5) {
            env.updatePlatesAndPuzzles(Vec2(500f, 300f), 18f, emptyList(), events)
        }
        repeat(5) {
            env.updatePlatesAndPuzzles(Vec2(650f, 300f), 18f, emptyList(), events)
        }
        val plateAudio = events.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
        assertEquals(1, plateAudio.count { it.kind == EnvironmentalAudioKind.PLATE_ACTIVATED })
        assertEquals(1, plateAudio.count { it.kind == EnvironmentalAudioKind.PLATE_RELEASED })

        // Blocked boulder push audio is cooldown-gated (no spam across consecutive blocked frames).
        val wall = listOf(ObstacleRect(x = 165f, y = 80f, width = 20f, height = 80f, kind = ObstacleKind.CASTLE_WALL))
        events.clear()
        repeat(15) {
            env.tickCooldowns(0.02f)
            env.movePlayerWithEnvironment(
                playerPos = Vec2(98f, 120f),
                playerRadius = 18f,
                moveInput = Vec2(1f, 0f),
                baseSpeed = 272f,
                dt = 0.02f,
                walkableRects = walkable,
                obstacles = wall,
                enemies = emptyList(),
                events = events
            )
        }
        val blockedCount = events.filterIsInstance<EngineEvent.EnvironmentalAudioTriggered>()
            .count { it.kind == EnvironmentalAudioKind.BOULDER_BLOCKED }
        assertEquals(1, blockedCount)
    }

    @Test
    fun environmentalPractice_containsOverlappingFixtures_isolatedFromDefaultTrainingAndSaves() {
        val defaultRoom = DebugTrainingRoom.createDefinition()
        assertEquals(listOf(DebugTrainingRoom.TRAINING_CONTROLLER_ID), defaultRoom.interactables.map { it.id })

        val engine = GameEngine(
            heroName = "Trainer",
            initialDebugTrainingRoomEnabled = true
        ).apply { enterStandaloneTrainingGrounds() }
        assertTrue(engine.selectTrainingEncounter(TrainingEncounter.ENVIRONMENTAL_PRACTICE))
        val snap = engine.snapshot()
        val ids = snap.zone.interactables.map { it.id }.toSet()
        assertTrue(DebugTrainingRoom.ENV_PRACTICE_SIGN_ID in ids)
        assertTrue(DebugTrainingRoom.ENV_PRACTICE_BELL_ID in ids)
        assertTrue(DebugTrainingRoom.ENV_PRACTICE_OBSERVER_ID in ids)
        assertFalse(engine.isAdventureRoomActive())
        assertTrue(engine.isTrainingRoomActive())

        // Standing at (569, 545) overlaps all three synthetic fixtures simultaneously.
        val center = Vec2(569f, 545f)
        val resolver = ContextualInteractionResolver()
        val env = EnvironmentSystem()
        val eastTarget = resolver.resolve(center, 18f, Vec2(1f, 0f), snap.zone.interactables, env, emptyList())
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_BELL_ID, eastTarget?.id)

        // Immediately flipping facing without moving keeps bell sticky (score delta 7.57 <= hysteresis 8.0).
        val stickyWest = resolver.resolve(center, 18f, Vec2(-1f, 0f), snap.zone.interactables, env, emptyList())
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_BELL_ID, stickyWest?.id)

        // Fresh resolution from each facing cleanly picks the faced fixture.
        resolver.reset()
        val westTarget = resolver.resolve(center, 18f, Vec2(-1f, 0f), snap.zone.interactables, env, emptyList())
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_SIGN_ID, westTarget?.id)
        resolver.reset()
        val southTarget = resolver.resolve(center, 18f, Vec2(0f, 1f), snap.zone.interactables, env, emptyList())
        assertEquals(DebugTrainingRoom.ENV_PRACTICE_OBSERVER_ID, southTarget?.id)
    }

    @Test
    fun contextualInteractButton_preservesDimensionsGapAndFlickDownIsolation() {
        val engine = GameEngine(
            heroName = "Trainer",
            initialDebugTrainingRoomEnabled = true
        ).apply { enterStandaloneTrainingGrounds() }
        val target = ContextualInteractTarget(
            kind = ContextualInteractKind.INTERACTABLE,
            id = DebugTrainingRoom.ENV_PRACTICE_BELL_ID,
            label = "Ring",
            accentColorArgb = GamePalette.BURNISHED_GOLD,
            verb = InteractionVerb.RING
        )
        val frame = engine.snapshot().copy(contextualInteract = target)
        var clicked = 0
        var lastFlicked: Pair<ElementType, CombatKeyGesture>? = null

        composeRule.setContent {
            VeiledCompassTheme {
                Box(modifier = Modifier.size(412.dp, 800.dp)) {
                    GameHud(
                        frame = frame,
                        textScaleFactor = 1.0f,
                        onMoveInput = {},
                        onSelectElement = {},
                        onInteract = { clicked++ },
                        onOpenMenu = {},
                        onContextualInteract = { clicked++ },
                        onLiveAbilityActivate = { element, gesture ->
                            lastFlicked = element to gesture
                            true
                        }
                    )
                }
            }
        }

        val pyramidBounds = composeRule.onNodeWithTag("pyramid_spell_pad").getUnclippedBoundsInRoot()
        val button = composeRule.onNodeWithTag("interact_button").assertIsDisplayed()
        composeRule.onNodeWithText("Ring").assertIsDisplayed()
        val buttonBounds = button.getUnclippedBoundsInRoot()
        assertTrue(abs((buttonBounds.right - buttonBounds.left).value - 178f) <= 1.5f)
        assertTrue(abs((buttonBounds.bottom - buttonBounds.top).value - 48f) <= 1.5f)
        assertTrue(abs((buttonBounds.top - pyramidBounds.bottom).value - 6f) <= 1.5f)

        // Flick-down starting on pyramid NEUTRAL key activates combat gesture without clicking contextual button.
        composeRule.onNodeWithTag("element_flick_NEUTRAL").performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(0, clicked)
        assertEquals(ElementType.NEUTRAL to CombatKeyGesture.FLICK_DOWN, lastFlicked)

        button.performClick()
        composeRule.waitForIdle()
        assertEquals(1, clicked)
    }
}
