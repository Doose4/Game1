package com.example.game.progression

import java.math.BigInteger

/**
 * Target permanent character statistic for monster-earned training points.
 */
enum class TrainingStat {
    MAX_HP,
    DEFENSE,
    CLOSE_ATTACK,
    FAR_ATTACK
}

/**
 * Immutable policy defining raw training point requirements and capacity limits.
 *
 * Derived rank limits are always computed from these raw point values via integer
 * division and are never hardcoded separately.
 */
data class CharacterTrainingPolicy(
    val rawPointsPerRank: Long = DEFAULT_RAW_POINTS_PER_RANK,
    val maxRawPointsPerStat: Long = DEFAULT_MAX_RAW_POINTS_PER_STAT,
    val maxCombinedRawPoints: Long = DEFAULT_MAX_COMBINED_RAW_POINTS
) {
    init {
        require(rawPointsPerRank > 0L) {
            "rawPointsPerRank must be positive (was $rawPointsPerRank)."
        }
        require(maxRawPointsPerStat >= 0L) {
            "maxRawPointsPerStat must be non-negative (was $maxRawPointsPerStat)."
        }
        require(maxCombinedRawPoints >= 0L) {
            "maxCombinedRawPoints must be non-negative (was $maxCombinedRawPoints)."
        }
    }

    val maxRanksPerStat: Long
        get() = maxRawPointsPerStat / rawPointsPerRank

    val maxCombinedRanks: Long
        get() = maxCombinedRawPoints / rawPointsPerRank

    companion object {
        const val DEFAULT_RAW_POINTS_PER_RANK: Long = 4L
        const val DEFAULT_MAX_RAW_POINTS_PER_STAT: Long = 128L
        const val DEFAULT_MAX_COMBINED_RAW_POINTS: Long = 256L

        val DEFAULT = CharacterTrainingPolicy()
    }
}

/**
 * Immutable result of applying a non-negative raw training point reward to a
 * [CharacterTraining] state.
 */
class CharacterTrainingGrantResult internal constructor(
    val updatedTraining: CharacterTraining,
    val stat: TrainingStat,
    val requestedPoints: Long,
    val acceptedPoints: Long,
    val discardedPoints: Long,
    val previousRank: Long,
    val updatedRank: Long
) {
    val ranksGained: Long
        get() = updatedRank - previousRank

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CharacterTrainingGrantResult) return false
        return updatedTraining == other.updatedTraining &&
            stat == other.stat &&
            requestedPoints == other.requestedPoints &&
            acceptedPoints == other.acceptedPoints &&
            discardedPoints == other.discardedPoints &&
            previousRank == other.previousRank &&
            updatedRank == other.updatedRank
    }

    override fun hashCode(): Int {
        var result = updatedTraining.hashCode()
        result = 31 * result + stat.hashCode()
        result = 31 * result + requestedPoints.hashCode()
        result = 31 * result + acceptedPoints.hashCode()
        result = 31 * result + discardedPoints.hashCode()
        result = 31 * result + previousRank.hashCode()
        result = 31 * result + updatedRank.hashCode()
        return result
    }

    override fun toString(): String =
        "CharacterTrainingGrantResult(" +
            "stat=$stat, requested=$requestedPoints, accepted=$acceptedPoints, " +
            "discarded=$discardedPoints, previousRank=$previousRank, updatedRank=$updatedRank, " +
            "updatedTraining=$updatedTraining)"
}

/**
 * Immutable record of monster-earned raw character training points.
 *
 * Stores the four raw point counters as the single source of truth; completed ranks
 * and partial progress toward the next rank are always derived using integer division
 * and remainder against [policy].
 *
 * Responsibility boundary:
 * - Tracks monster-earned training points only (excludes base ratings, boss crystal
 *   charm bonuses, story bonuses, equipment, temporary effects, and elemental bonuses).
 * - Independent of character XP, character level, elemental XP, and affinity.
 * - Earned ranks take effect immediately and can be converted to [CharacterTrainingRanks]
 *   or queried individually (for example, earned Defense ranks for future mitigation math).
 * - Migration between different [CharacterTrainingPolicy] limits will be handled
 *   explicitly in a future persistence gate; [restore] rejects out-of-policy values.
 */
class CharacterTraining private constructor(
    val maxHpPoints: Long,
    val defensePoints: Long,
    val closeAttackPoints: Long,
    val farAttackPoints: Long,
    val policy: CharacterTrainingPolicy
) {
    /**
     * Combined raw points across all four training counters.
     */
    val totalRawPoints: Long
        get() {
            val hpAndDef = Math.addExact(maxHpPoints, defensePoints)
            val attacks = Math.addExact(closeAttackPoints, farAttackPoints)
            return Math.addExact(hpAndDef, attacks)
        }

    /**
     * Combined completed ranks across all four statistics (sum of per-stat integer quotients).
     */
    val totalCompletedRanks: Long
        get() = completedRanksOf(TrainingStat.MAX_HP) +
            completedRanksOf(TrainingStat.DEFENSE) +
            completedRanksOf(TrainingStat.CLOSE_ATTACK) +
            completedRanksOf(TrainingStat.FAR_ATTACK)

    val remainingSharedCapacity: Long
        get() = (policy.maxCombinedRawPoints - totalRawPoints).coerceAtLeast(0L)

    fun rawPointsOf(stat: TrainingStat): Long = when (stat) {
        TrainingStat.MAX_HP -> maxHpPoints
        TrainingStat.DEFENSE -> defensePoints
        TrainingStat.CLOSE_ATTACK -> closeAttackPoints
        TrainingStat.FAR_ATTACK -> farAttackPoints
    }

    fun remainingIndividualCapacity(stat: TrainingStat): Long =
        (policy.maxRawPointsPerStat - rawPointsOf(stat)).coerceAtLeast(0L)

    fun remainingGrantCapacity(stat: TrainingStat): Long =
        minOf(remainingIndividualCapacity(stat), remainingSharedCapacity)

    fun completedRanksOf(stat: TrainingStat): Long =
        rawPointsOf(stat) / policy.rawPointsPerRank

    fun partialPointsOf(stat: TrainingStat): Long =
        rawPointsOf(stat) % policy.rawPointsPerRank

    /**
     * Converts current derived completed ranks into the existing [CharacterTrainingRanks]
     * input type consumed by [CharacterStatsCalculator].
     */
    fun toCharacterTrainingRanks(): CharacterTrainingRanks = CharacterTrainingRanks(
        maxHpRanks = completedRanksOf(TrainingStat.MAX_HP),
        defenseRanks = completedRanksOf(TrainingStat.DEFENSE),
        closeAttackRanks = completedRanksOf(TrainingStat.CLOSE_ATTACK),
        farAttackRanks = completedRanksOf(TrainingStat.FAR_ATTACK)
    )

    /**
     * Applies a non-negative raw training point reward to [stat] without mutating `this`.
     *
     * Accepted points equal `min(requestedPoints, remainingIndividualCapacity, remainingSharedCapacity)`.
     * Excess points are discarded and never redistributed.
     *
     * @throws IllegalArgumentException if [requestedPoints] is negative.
     */
    fun grant(stat: TrainingStat, requestedPoints: Long): CharacterTrainingGrantResult {
        require(requestedPoints >= 0L) {
            "requestedPoints must be non-negative (was $requestedPoints)."
        }

        val previousRank = completedRanksOf(stat)
        val acceptedPoints = minOf(requestedPoints, remainingGrantCapacity(stat))
        val discardedPoints = requestedPoints - acceptedPoints

        val updatedTraining = if (acceptedPoints == 0L) {
            this
        } else {
            val updatedValue = Math.addExact(rawPointsOf(stat), acceptedPoints)
            when (stat) {
                TrainingStat.MAX_HP -> CharacterTraining(
                    maxHpPoints = updatedValue,
                    defensePoints = defensePoints,
                    closeAttackPoints = closeAttackPoints,
                    farAttackPoints = farAttackPoints,
                    policy = policy
                )
                TrainingStat.DEFENSE -> CharacterTraining(
                    maxHpPoints = maxHpPoints,
                    defensePoints = updatedValue,
                    closeAttackPoints = closeAttackPoints,
                    farAttackPoints = farAttackPoints,
                    policy = policy
                )
                TrainingStat.CLOSE_ATTACK -> CharacterTraining(
                    maxHpPoints = maxHpPoints,
                    defensePoints = defensePoints,
                    closeAttackPoints = updatedValue,
                    farAttackPoints = farAttackPoints,
                    policy = policy
                )
                TrainingStat.FAR_ATTACK -> CharacterTraining(
                    maxHpPoints = maxHpPoints,
                    defensePoints = defensePoints,
                    closeAttackPoints = closeAttackPoints,
                    farAttackPoints = updatedValue,
                    policy = policy
                )
            }
        }

        return CharacterTrainingGrantResult(
            updatedTraining = updatedTraining,
            stat = stat,
            requestedPoints = requestedPoints,
            acceptedPoints = acceptedPoints,
            discardedPoints = discardedPoints,
            previousRank = previousRank,
            updatedRank = updatedTraining.completedRanksOf(stat)
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CharacterTraining) return false
        return maxHpPoints == other.maxHpPoints &&
            defensePoints == other.defensePoints &&
            closeAttackPoints == other.closeAttackPoints &&
            farAttackPoints == other.farAttackPoints &&
            policy == other.policy
    }

    override fun hashCode(): Int {
        var result = maxHpPoints.hashCode()
        result = 31 * result + defensePoints.hashCode()
        result = 31 * result + closeAttackPoints.hashCode()
        result = 31 * result + farAttackPoints.hashCode()
        result = 31 * result + policy.hashCode()
        return result
    }

    override fun toString(): String =
        "CharacterTraining(hp=$maxHpPoints, def=$defensePoints, " +
            "close=$closeAttackPoints, far=$farAttackPoints, policy=$policy)"

    companion object {
        private val EMPTY_DEFAULT = CharacterTraining(
            maxHpPoints = 0L,
            defensePoints = 0L,
            closeAttackPoints = 0L,
            farAttackPoints = 0L,
            policy = CharacterTrainingPolicy.DEFAULT
        )

        /**
         * Returns an empty training state with all counters at zero.
         */
        fun empty(
            policy: CharacterTrainingPolicy = CharacterTrainingPolicy.DEFAULT
        ): CharacterTraining =
            if (policy == CharacterTrainingPolicy.DEFAULT) EMPTY_DEFAULT
            else CharacterTraining(0L, 0L, 0L, 0L, policy)

        /**
         * Strictly restores training counters from persisted values.
         *
         * Rejects negative counters, individual counters exceeding [policy.maxRawPointsPerStat],
         * and combined totals exceeding [policy.maxCombinedRawPoints] (computed with
         * [BigInteger] to prevent overflow). Policy migration must be handled explicitly
         * by a future persistence gate rather than silently clamping or discarding values here.
         *
         * @throws IllegalArgumentException if any counter or combined total violates [policy].
         */
        fun restore(
            maxHpPoints: Long,
            defensePoints: Long,
            closeAttackPoints: Long,
            farAttackPoints: Long,
            policy: CharacterTrainingPolicy = CharacterTrainingPolicy.DEFAULT
        ): CharacterTraining {
            validateIndividualCounter("maxHpPoints", maxHpPoints, policy)
            validateIndividualCounter("defensePoints", defensePoints, policy)
            validateIndividualCounter("closeAttackPoints", closeAttackPoints, policy)
            validateIndividualCounter("farAttackPoints", farAttackPoints, policy)

            val combined = BigInteger.valueOf(maxHpPoints)
                .add(BigInteger.valueOf(defensePoints))
                .add(BigInteger.valueOf(closeAttackPoints))
                .add(BigInteger.valueOf(farAttackPoints))
            val maxCombined = BigInteger.valueOf(policy.maxCombinedRawPoints)
            require(combined <= maxCombined) {
                "Combined raw points ($combined) exceed policy maxCombinedRawPoints (${policy.maxCombinedRawPoints})."
            }

            return CharacterTraining(
                maxHpPoints = maxHpPoints,
                defensePoints = defensePoints,
                closeAttackPoints = closeAttackPoints,
                farAttackPoints = farAttackPoints,
                policy = policy
            )
        }

        private fun validateIndividualCounter(
            name: String,
            value: Long,
            policy: CharacterTrainingPolicy
        ) {
            require(value >= 0L) { "$name must be non-negative (was $value)." }
            require(value <= policy.maxRawPointsPerStat) {
                "$name ($value) exceeds policy maxRawPointsPerStat (${policy.maxRawPointsPerStat})."
            }
        }
    }
}
