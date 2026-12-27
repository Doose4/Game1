package com.example.game

import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.DamageRandomSource
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterStatsConfig
import com.example.game.progression.PermanentCharacterStats

/**
 * Encounter presets selectable from the temporary debug Training Console inside
 * [DebugTrainingRoom]. Kept isolated from campaign zones, catalogs, and saves.
 */
enum class TrainingEncounter(
    val displayName: String,
    val subtitle: String
) {
    TRAINING_TARGET(
        displayName = "Training Target",
        subtitle = "Stationary dummy · 1.5s respawn"
    ),
    ONE_RAT(
        displayName = "One Rat",
        subtitle = "Common Rat · Neutral Lv 0"
    ),
    TWO_RATS(
        displayName = "Two Rats",
        subtitle = "Two independent Rats · Neutral Lv 0"
    ),
    WOLF(
        displayName = "Wolf",
        subtitle = "Normal Wolf · Neutral Lv 1"
    ),
    OPENING_SEQUENCE(
        displayName = "Opening Sequence",
        subtitle = "3 waves · Live XP, training & level-up"
    )
}

/**
 * Provisional combat parameters for a temporary live enemy inside [DebugTrainingRoom].
 *
 * Combat stats (Max HP, Defense, Close Attack, Far Attack) are derived directly from
 * [CharacterStatsCalculator] so zero formulas are duplicated. Movement speeds, ranges,
 * wind-ups, recovery, and lunge distances are configurable provisional values.
 */
data class TrainingEnemySpec(
    val enemyId: String,
    val displayName: String,
    val characterLevel: Int,
    val attackingElementLevel: Int,
    val statsConfig: CharacterStatsConfig,
    val closeAttackPower: Double,
    val initialDelaySec: Float,
    val attackIntervalSec: Float,
    val radius: Float,
    val moveSpeed: Float,
    val attackRange: Float,
    val hitReach: Float,
    val telegraphRadius: Float,
    val telegraphOffset: Float,
    val windUpSec: Float,
    val recoverySec: Float,
    val lungeDistance: Float,
    val windUpTrackingSec: Float = 0f,
    val intervalFromPrepStart: Boolean = false
) {
    val stats: PermanentCharacterStats = CharacterStatsCalculator.calculate(
        characterLevel = characterLevel,
        config = statsConfig
    )
    val maxHp: Int = stats.maxHpWhole.toInt()
    val defenseHundredths: Long = stats.defenseHundredths
    val closeAttackHundredths: Long = stats.closeAttackHundredths
    val farAttackHundredths: Long = stats.farAttackHundredths
}

data class TrainingEnemyHitResult(
    val didHit: Boolean,
    val resolvedDamage: Long,
    val rawDamage: Double,
    val updatedEnemy: EnemyEntity
)

object TrainingCombat {
    const val COMMON_RAT_ID: String = "DEBUG_COMMON_RAT"
    const val NORMAL_WOLF_ID: String = "DEBUG_NORMAL_WOLF"
    const val PLAYER_COLLISION_RADIUS: Float = 18f

    // Common Rat: Neutral, level 0, base ratings 63/47/60/48 -> effective 6 / 4.70 / 6.00 / 4.80.
    // Close attack coeff 0.16, 3.0s initial delay and attack interval.
    val COMMON_RAT_SPEC: TrainingEnemySpec = TrainingEnemySpec(
        enemyId = COMMON_RAT_ID,
        displayName = "Common Rat",
        characterLevel = 0,
        attackingElementLevel = 1,
        statsConfig = CharacterStatsConfig(
            maxHpBaseRating = 63L,
            defenseBaseRating = 47L,
            closeAttackBaseRating = 60L,
            farAttackBaseRating = 48L
        ),
        closeAttackPower = 0.16,
        initialDelaySec = 3.0f,
        attackIntervalSec = 3.0f,
        radius = 18f,
        moveSpeed = 110f,
        attackRange = 54f,
        hitReach = 64f,
        telegraphRadius = 30f,
        telegraphOffset = 36f,
        windUpSec = 0.65f,
        recoverySec = 0.40f,
        lungeDistance = 0f
    )

    // Normal Wolf: Neutral, level 1, base ratings 82/132/149/98 -> effective 11 / 18.48 / 20.86 / 13.72.
    // Close attack coeff 0.12, 3.00s initial delay, 2.50s prep-start-to-prep-start interval,
    // 0.675s windup (0.15s player tracking + 0.525s locked), 0.40s recovery, 75u lunge.
    val NORMAL_WOLF_SPEC: TrainingEnemySpec = TrainingEnemySpec(
        enemyId = NORMAL_WOLF_ID,
        displayName = "Normal Wolf",
        characterLevel = 1,
        attackingElementLevel = 1,
        statsConfig = CharacterStatsConfig(
            maxHpBaseRating = 82L,
            defenseBaseRating = 132L,
            closeAttackBaseRating = 149L,
            farAttackBaseRating = 98L
        ),
        closeAttackPower = 0.12,
        initialDelaySec = 3.00f,
        attackIntervalSec = 2.50f,
        radius = 24f,
        moveSpeed = 185f,
        attackRange = 95f,
        hitReach = 56f,
        telegraphRadius = 38f,
        telegraphOffset = 0f,
        windUpSec = 0.675f,
        recoverySec = 0.40f,
        lungeDistance = 75f,
        windUpTrackingSec = 0.15f,
        intervalFromPrepStart = true
    )

    val RAT_SINGLE_SPAWN: Vec2 = Vec2(430f, 300f)
    val RAT_PAIR_LEFT_SPAWN: Vec2 = Vec2(335f, 300f)
    val RAT_PAIR_RIGHT_SPAWN: Vec2 = Vec2(525f, 255f)
    const val RAT_PAIR_RIGHT_EXTRA_DELAY_SEC: Float = 0.90f
    val WOLF_SPAWN: Vec2 = Vec2(430f, 290f)

    // Adjustable lightweight separation & approach bias for live training enemies.
    // For two Rats (radius 18f + 18f), 6f padding yields 42f preferred center-to-center distance.
    const val PREFERRED_SEPARATION_PADDING: Float = 6f
    const val SEPARATION_GAIN: Float = 5.5f
    const val SEPARATION_MAX_SPEED: Float = 90f
    const val SEPARATION_EPSILON: Float = 0.5f
    const val LATERAL_BIAS_FRACTION: Float = 0.28f
    const val LATERAL_BIAS_MIN_DIST: Float = 92f
    const val LATERAL_BIAS_FULL_DIST: Float = 160f

    fun specFor(enemyId: String): TrainingEnemySpec = when (enemyId) {
        COMMON_RAT_ID -> COMMON_RAT_SPEC
        NORMAL_WOLF_ID -> NORMAL_WOLF_SPEC
        else -> error("Unknown debug training enemy: $enemyId")
    }

    fun isTrainingEnemyId(enemyId: String): Boolean =
        enemyId == COMMON_RAT_ID || enemyId == NORMAL_WOLF_ID

    fun createEnemy(
        entityId: Int,
        spec: TrainingEnemySpec,
        position: Vec2,
        initialDelaySec: Float = spec.initialDelaySec
    ): EnemyEntity = EnemyEntity(
        id = entityId,
        enemyId = spec.enemyId,
        position = position,
        homePosition = position,
        hp = spec.maxHp,
        maxHp = spec.maxHp,
        facing = Vec2(0f, 1f),
        phase = EnemyAiPhase.CHASE,
        phaseTimer = 0f,
        attackCooldown = initialDelaySec,
        targetPos = position,
        archetype = null,
        element = ElementType.NEUTRAL,
        radius = spec.radius,
        isMiniBoss = false,
        isBoss = false,
        isTrainingTarget = false,
        isTrainingEnemy = true
    )

    fun spawnEncounter(
        encounter: TrainingEncounter,
        nextId: () -> Int
    ): List<EnemyEntity> = when (encounter) {
        TrainingEncounter.TRAINING_TARGET -> listOf(
            DebugTrainingRoom.createTrainingTarget(nextId())
        )
        TrainingEncounter.ONE_RAT -> listOf(
            createEnemy(nextId(), COMMON_RAT_SPEC, RAT_SINGLE_SPAWN)
        )
        TrainingEncounter.TWO_RATS -> listOf(
            createEnemy(nextId(), COMMON_RAT_SPEC, RAT_PAIR_LEFT_SPAWN, COMMON_RAT_SPEC.initialDelaySec),
            createEnemy(
                nextId(),
                COMMON_RAT_SPEC,
                RAT_PAIR_RIGHT_SPAWN,
                COMMON_RAT_SPEC.initialDelaySec + RAT_PAIR_RIGHT_EXTRA_DELAY_SEC
            )
        )
        TrainingEncounter.WOLF -> listOf(
            createEnemy(nextId(), NORMAL_WOLF_SPEC, WOLF_SPAWN)
        )
        TrainingEncounter.OPENING_SEQUENCE -> spawnOpeningWave(waveIndex = 0, nextId = nextId).map { it.enemy }
    }

    /**
     * Spawns the enemies for a specific wave index (`0` = One Rat, `1` = Two Rats, `2` = Wolf)
     * paired with stable retry-safe slot keys and A2.1 reward specs.
     */
    fun spawnOpeningWave(
        waveIndex: Int,
        nextId: () -> Int
    ): List<OpeningWaveSpawn> = when (waveIndex) {
        0 -> listOf(
            OpeningWaveSpawn(
                slotKey = "w1_rat0",
                enemy = createEnemy(nextId(), COMMON_RAT_SPEC, RAT_SINGLE_SPAWN),
                rewardSpec = TrainingProgressionSession.RAT_REWARD_SPEC
            )
        )
        1 -> listOf(
            OpeningWaveSpawn(
                slotKey = "w2_rat0",
                enemy = createEnemy(nextId(), COMMON_RAT_SPEC, RAT_PAIR_LEFT_SPAWN, COMMON_RAT_SPEC.initialDelaySec),
                rewardSpec = TrainingProgressionSession.RAT_REWARD_SPEC
            ),
            OpeningWaveSpawn(
                slotKey = "w2_rat1",
                enemy = createEnemy(
                    nextId(),
                    COMMON_RAT_SPEC,
                    RAT_PAIR_RIGHT_SPAWN,
                    COMMON_RAT_SPEC.initialDelaySec + RAT_PAIR_RIGHT_EXTRA_DELAY_SEC
                ),
                rewardSpec = TrainingProgressionSession.RAT_REWARD_SPEC
            )
        )
        2 -> listOf(
            OpeningWaveSpawn(
                slotKey = "w3_wolf0",
                enemy = createEnemy(nextId(), NORMAL_WOLF_SPEC, WOLF_SPAWN),
                rewardSpec = TrainingProgressionSession.WOLF_REWARD_SPEC
            )
        )
        else -> emptyList()
    }

    fun telegraphCenter(enemy: EnemyEntity, spec: TrainingEnemySpec): Vec2 =
        if (spec.lungeDistance > 0f) {
            enemy.targetPos
        } else {
            enemy.position + (enemy.facing.normalized() * spec.telegraphOffset)
        }

    /**
     * Checks whether the player's current position falls inside the enemy's locked
     * telegraph strike zone at the moment the attack releases. Ordinary movement
     * away from the telegraph cleanly dodges the attack.
     */
    fun isPlayerInAttackHitZone(
        enemy: EnemyEntity,
        spec: TrainingEnemySpec,
        playerPos: Vec2,
        playerRadius: Float = PLAYER_COLLISION_RADIUS
    ): Boolean {
        val strikeCenter = telegraphCenter(enemy, spec)
        val effectiveRadius = if (spec.lungeDistance > 0f) {
            spec.telegraphRadius
        } else {
            spec.telegraphRadius + playerRadius
        }
        return playerPos.distanceTo(strikeCenter) <= effectiveRadius
    }

    /**
     * Resolves incoming melee damage from a live training enemy against the player's
     * current effective stats using A2.2's authoritative damage calculator and resolver.
     */
    fun resolveIncomingAttack(
        spec: TrainingEnemySpec,
        defenderDefenseHundredths: Long,
        randomSource: DamageRandomSource
    ): Pair<Double, Long> {
        val rawResult = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = spec.closeAttackHundredths,
            defenseStatHundredths = defenderDefenseHundredths,
            abilityPower = spec.closeAttackPower,
            effectiveness = DebugTrainingRoom.NEUTRAL_EFFECTIVENESS,
            attackingElementLevel = spec.attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = 0L
        )
        val resolution = CombatDamageResolver.resolve(
            damageResult = rawResult,
            randomSource = randomSource,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        return rawResult.finalRawDamage to resolution.finalDamage
    }

    /**
     * Preferred center-to-center distance between two live training enemies.
     * Equals sum of collision radii plus [PREFERRED_SEPARATION_PADDING] (42f for two Rats).
     */
    fun preferredSeparationDistance(a: EnemyEntity, b: EnemyEntity): Float =
        a.radius + b.radius + PREFERRED_SEPARATION_PADDING

    /**
     * Deterministic opposing lateral bias sign per enemy ID so paired Rats approach from
     * slightly different sides without flipping sign if the other Rat is defeated.
     */
    fun lateralBiasSignFor(enemy: EnemyEntity, allEnemies: List<EnemyEntity>): Float {
        val activePeers = allEnemies.count { it.isTrainingEnemy && it.hp > 0 }
        if (activePeers < 2) return 0f
        return if (enemy.id % 2 == 0) 1f else -1f
    }

    /**
     * Computes a normalized chase direction with a small opposing lateral approach bias
     * when far from the player. Smoothly tapers to direct approach inside [LATERAL_BIAS_MIN_DIST]
     * so enemies never orbit or fail to reach attack range.
     */
    fun computeApproachDirection(
        enemy: EnemyEntity,
        playerPos: Vec2,
        allEnemies: List<EnemyEntity>
    ): Vec2 {
        val toPlayer = (playerPos - enemy.position).normalized()
        val biasSign = lateralBiasSignFor(enemy, allEnemies)
        if (biasSign == 0f) return toPlayer

        val dist = enemy.position.distanceTo(playerPos)
        val t = ((dist - LATERAL_BIAS_MIN_DIST) / (LATERAL_BIAS_FULL_DIST - LATERAL_BIAS_MIN_DIST))
            .coerceIn(0f, 1f)
        if (t <= 0f) return toPlayer

        val perp = Vec2(-toPlayer.y, toPlayer.x) * (biasSign * LATERAL_BIAS_FRACTION * t)
        return (toPlayer + perp).normalized()
    }

    /**
     * Computes a smooth, bounded separation displacement pushing [enemy] gently away from
     * overlapping or nearby live training enemies. Returns [Vec2.Zero] during wind-up so
     * locked telegraphs never drift, and clamps per-step speed to prevent jitter/teleporting.
     */
    fun computeSeparationStep(
        enemy: EnemyEntity,
        allEnemies: List<EnemyEntity>,
        dt: Float
    ): Vec2 {
        if (!enemy.isTrainingEnemy || enemy.hp <= 0 || enemy.phase == EnemyAiPhase.WIND_UP) {
            return Vec2.Zero
        }
        var pushX = 0f
        var pushY = 0f
        var maxOverlap = 0f

        for (other in allEnemies) {
            if (!other.isTrainingEnemy || other.hp <= 0 || other.id == enemy.id) continue
            val preferred = preferredSeparationDistance(enemy, other)
            val dx = enemy.position.x - other.position.x
            val dy = enemy.position.y - other.position.y
            val dist = kotlin.math.hypot(dx, dy)
            if (dist >= preferred) continue

            val overlap = preferred - dist
            if (overlap <= SEPARATION_EPSILON) continue
            if (overlap > maxOverlap) maxOverlap = overlap

            val dirX: Float
            val dirY: Float
            if (dist < 0.001f) {
                dirX = if (enemy.id < other.id) -1f else 1f
                dirY = 0f
            } else {
                dirX = dx / dist
                dirY = dy / dist
            }
            val weight = (overlap / preferred).coerceIn(0f, 1f)
            pushX += dirX * weight
            pushY += dirY * weight
        }

        val mag = kotlin.math.hypot(pushX, pushY)
        if (mag < 0.001f || maxOverlap <= SEPARATION_EPSILON) return Vec2.Zero

        val desiredStep = (maxOverlap * 0.5f * SEPARATION_GAIN * dt)
            .coerceAtMost(maxOverlap * 0.5f)
            .coerceAtMost(SEPARATION_MAX_SPEED * dt)
        return Vec2((pushX / mag) * desiredStep, (pushY / mag) * desiredStep)
    }
}
