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
    ),
    KNOCKBACK_PRACTICE(
        displayName = "Knockback Practice",
        subtitle = "Heavy pushback · Wall recovery & shield test"
    ),
    EARTH_TRAINER(
        displayName = "Earth Trainer",
        subtitle = "Lv 2 · 55 HP · Multi-attack & Stoneguard"
    ),
    EARTH_PEON(
        displayName = "Earth Peon",
        subtitle = "Lv 5 · 153 HP · Gauntlets & Boulder Toss"
    ),
    EARTH_PROGRESSION(
        displayName = "Earth Progression",
        subtitle = "Debug sim · Trainer (Lv 2) -> Peon (Lv 4)"
    ),
    ENVIRONMENTAL_PRACTICE(
        displayName = "Environmental Practice",
        subtitle = "Boulder, bridge, plates, branch & sparkle (2 Aes)"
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
    val intervalFromPrepStart: Boolean = false,
    val windUpMoveSpeedFraction: Float = 0f,
    val windUpMinPlayerDistance: Float = 0f,
    val knockbackUnits: Float = 0f,
    val fixedMaxHp: Int? = null
) {
    val stats: PermanentCharacterStats = CharacterStatsCalculator.calculate(
        characterLevel = characterLevel,
        config = statsConfig
    )
    val maxHp: Int = fixedMaxHp ?: stats.maxHpWhole.toInt()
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
    const val KNOCKBACK_TRAINER_ID: String = "DEBUG_KNOCKBACK_TRAINER"
    const val EARTH_TRAINER_ID: String = "DEBUG_EARTH_TRAINER"
    const val EARTH_PEON_ID: String = "DEBUG_EARTH_PEON"
    const val PLAYER_COLLISION_RADIUS: Float = 18f

    // Common Rat: Neutral, level 0, base ratings 63/47/60/48 -> effective 6 / 4.70 / 6.00 / 4.80.
    // Close attack coeff 0.16, 3.0s initial delay/interval, 72u initiation range,
    // 0.65s windup (0.30s tracking + 65% speed approach stopping at 40u min dist, 0.35s locked).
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
        attackRange = 72f,
        hitReach = 64f,
        telegraphRadius = 30f,
        telegraphOffset = 36f,
        windUpSec = 0.65f,
        recoverySec = 0.40f,
        lungeDistance = 0f,
        windUpTrackingSec = 0.30f,
        windUpMoveSpeedFraction = 0.65f,
        windUpMinPlayerDistance = PLAYER_COLLISION_RADIUS + 18f + 4f
    )

    // Normal Wolf: Neutral, level 1, base ratings 82/132/149/98 -> effective 11 / 18.48 / 20.86 / 13.72.
    // Close attack coeff 0.12, 3.00s initial delay, 2.50s prep-start-to-prep-start interval,
    // 115u initiation range, 0.675s windup (0.15s tracking + 75% speed approach stopping at 50u min dist,
    // 0.525s locked), 0.40s recovery, 75u lunge.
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
        attackRange = 115f,
        hitReach = 56f,
        telegraphRadius = 38f,
        telegraphOffset = 0f,
        windUpSec = 0.675f,
        recoverySec = 0.40f,
        lungeDistance = 75f,
        windUpTrackingSec = 0.15f,
        intervalFromPrepStart = true,
        windUpMoveSpeedFraction = 0.75f,
        windUpMinPlayerDistance = PLAYER_COLLISION_RADIUS + 24f + 8f
    )

    val RAT_SINGLE_SPAWN: Vec2 = Vec2(430f, 300f)
    val RAT_PAIR_LEFT_SPAWN: Vec2 = Vec2(335f, 300f)
    val RAT_PAIR_RIGHT_SPAWN: Vec2 = Vec2(525f, 255f)
    const val RAT_PAIR_RIGHT_EXTRA_DELAY_SEC: Float = 0.90f
    val WOLF_SPAWN: Vec2 = Vec2(430f, 290f)
    val KNOCKBACK_TRAINER_SPAWN: Vec2 = Vec2(430f, 360f)

    // Provisional repeatable heavy-knockback trainer for Gate A2.4c wall recovery & shield tests.
    // Zero XP or campaign rewards.
    val KNOCKBACK_TRAINER_SPEC: TrainingEnemySpec = TrainingEnemySpec(
        enemyId = KNOCKBACK_TRAINER_ID,
        displayName = "Heavy Striker",
        characterLevel = 0,
        attackingElementLevel = 1,
        statsConfig = CharacterStatsConfig(
            maxHpBaseRating = 800L,
            defenseBaseRating = 47L,
            closeAttackBaseRating = 60L,
            farAttackBaseRating = 48L
        ),
        closeAttackPower = 0.16,
        initialDelaySec = 1.60f,
        attackIntervalSec = 2.60f,
        radius = 24f,
        moveSpeed = 125f,
        attackRange = 110f,
        hitReach = 96f,
        telegraphRadius = 46f,
        telegraphOffset = 40f,
        windUpSec = 0.85f,
        recoverySec = 0.55f,
        lungeDistance = 0f,
        windUpTrackingSec = 0.20f,
        intervalFromPrepStart = true,
        windUpMoveSpeedFraction = 0.50f,
        windUpMinPlayerDistance = PLAYER_COLLISION_RADIUS + 24f + 8f,
        knockbackUnits = 110f
    )

    val EARTH_TRAINER_SPAWN: Vec2 = Vec2(430f, 290f)
    val EARTH_PEON_SPAWN: Vec2 = Vec2(430f, 270f)

    // Earth Trainer — Level 2, encounter HP 55, Def 21.6, Close 27.9, Far 14.4.
    // Base ratings 306/120/155/80 at growth 18% -> exact 21.60 / 27.90 / 14.40 (fixedMaxHp=55).
    val EARTH_TRAINER_SPEC: TrainingEnemySpec = TrainingEnemySpec(
        enemyId = EARTH_TRAINER_ID,
        displayName = "Earth Trainer",
        characterLevel = 2,
        attackingElementLevel = 1,
        statsConfig = CharacterStatsConfig(
            maxHpBaseRating = 306L,
            defenseBaseRating = 120L,
            closeAttackBaseRating = 155L,
            farAttackBaseRating = 80L
        ),
        closeAttackPower = 0.075,
        initialDelaySec = 1.25f,
        attackIntervalSec = 1.15f,
        radius = 25f,
        moveSpeed = 148f,
        attackRange = 104f,
        hitReach = 96f,
        telegraphRadius = 68f,
        telegraphOffset = 28f,
        windUpSec = 0.62f,
        recoverySec = 0.45f,
        lungeDistance = 0f,
        fixedMaxHp = 55
    )

    // Earth Peon — Level 5, fixed encounter HP 153, base 51/122/189/133.
    // At growth 30% -> exact Def 36.60, Close 56.70, Far 39.90. Standard power 0.057.
    val EARTH_PEON_SPEC: TrainingEnemySpec = TrainingEnemySpec(
        enemyId = EARTH_PEON_ID,
        displayName = "Earth Peon",
        characterLevel = 5,
        attackingElementLevel = 1,
        statsConfig = CharacterStatsConfig(
            maxHpBaseRating = 51L,
            defenseBaseRating = 122L,
            closeAttackBaseRating = 189L,
            farAttackBaseRating = 133L
        ),
        closeAttackPower = 0.057,
        initialDelaySec = 1.10f,
        attackIntervalSec = 0.90f,
        radius = 26f,
        moveSpeed = 156f,
        attackRange = 104f,
        hitReach = 96f,
        telegraphRadius = 40f,
        telegraphOffset = 40f,
        windUpSec = 0.48f,
        recoverySec = 0.36f,
        lungeDistance = 0f,
        fixedMaxHp = 153
    )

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
        KNOCKBACK_TRAINER_ID -> KNOCKBACK_TRAINER_SPEC
        EARTH_TRAINER_ID -> EARTH_TRAINER_SPEC
        EARTH_PEON_ID -> EARTH_PEON_SPEC
        else -> error("Unknown debug training enemy: $enemyId")
    }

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
        TrainingEncounter.KNOCKBACK_PRACTICE -> listOf(
            createEnemy(nextId(), KNOCKBACK_TRAINER_SPEC, KNOCKBACK_TRAINER_SPAWN)
        )
        TrainingEncounter.EARTH_TRAINER,
        TrainingEncounter.EARTH_PROGRESSION -> listOf(
            createEnemy(nextId(), EARTH_TRAINER_SPEC, EARTH_TRAINER_SPAWN)
        )
        TrainingEncounter.EARTH_PEON -> listOf(
            createEnemy(nextId(), EARTH_PEON_SPEC, EARTH_PEON_SPAWN)
        )
        TrainingEncounter.ENVIRONMENTAL_PRACTICE -> listOf(
            DebugTrainingRoom.createEnvironmentalPracticeTarget(nextId())
        )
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
     * Computes a bounded approach displacement during the early tracking portion of
     * [EnemyAiPhase.WIND_UP]. Returns [Vec2.Zero] when movement is disabled (default),
     * after tracking expires, or once within [TrainingEnemySpec.windUpMinPlayerDistance].
     * Caps step distance by remaining tracking time and distance to the minimum spacing
     * so enemies never overshoot or walk through the player.
     */
    fun computeWindUpApproachStep(
        enemy: EnemyEntity,
        spec: TrainingEnemySpec,
        playerPos: Vec2,
        dt: Float
    ): Vec2 {
        if (spec.windUpMoveSpeedFraction <= 0f || enemy.trainingTrackTimerSec <= 0f || dt <= 0f) {
            return Vec2.Zero
        }
        val dist = enemy.position.distanceTo(playerPos)
        val minAllowedDist = spec.windUpMinPlayerDistance.coerceAtLeast(0f)
        if (dist <= minAllowedDist || dist < 0.001f) return Vec2.Zero

        val trackDt = minOf(dt, enemy.trainingTrackTimerSec)
        val maxStep = spec.moveSpeed * spec.windUpMoveSpeedFraction * trackDt
        val clampedStep = minOf(maxStep, dist - minAllowedDist)
        if (clampedStep <= 0f) return Vec2.Zero
        return (playerPos - enemy.position).normalized() * clampedStep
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
        randomSource: DamageRandomSource,
        earnedDefenseTrainingRanks: Long = 0L
    ): Pair<Double, Long> = resolveIncomingAttack(
        attackStatHundredths = spec.closeAttackHundredths,
        abilityPower = spec.closeAttackPower,
        attackingElementLevel = spec.attackingElementLevel,
        defenderDefenseHundredths = defenderDefenseHundredths,
        randomSource = randomSource,
        earnedDefenseTrainingRanks = earnedDefenseTrainingRanks
    )

    fun resolveIncomingAttack(
        attackStatHundredths: Long,
        abilityPower: Double,
        attackingElementLevel: Int,
        defenderDefenseHundredths: Long,
        randomSource: DamageRandomSource,
        earnedDefenseTrainingRanks: Long = 0L
    ): Pair<Double, Long> {
        val rawResult = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = attackStatHundredths,
            defenseStatHundredths = defenderDefenseHundredths,
            abilityPower = abilityPower,
            effectiveness = DebugTrainingRoom.NEUTRAL_EFFECTIVENESS,
            attackingElementLevel = attackingElementLevel,
            direction = CombatDamageDirection.INCOMING_DIRECT_TO_PLAYER,
            earnedDefenseTrainingRanks = earnedDefenseTrainingRanks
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
        val activePeers = allEnemies.count { it.isHostileCombatant && it.hp > 0 }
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
        if (!enemy.isHostileCombatant || enemy.hp <= 0 || enemy.phase == EnemyAiPhase.WIND_UP) {
            return Vec2.Zero
        }
        var pushX = 0f
        var pushY = 0f
        var maxOverlap = 0f

        for (other in allEnemies) {
            if (!other.isHostileCombatant || other.hp <= 0 || other.id == enemy.id) continue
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
