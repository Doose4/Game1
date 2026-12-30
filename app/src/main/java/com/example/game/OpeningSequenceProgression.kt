package com.example.game

import com.example.game.progression.CharacterLevelUpResolution
import com.example.game.progression.CharacterLevelUpResolver
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.CharacterTrainingPolicy
import com.example.game.progression.EnemyDamageLedger
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.LearningRelationship
import com.example.game.progression.PermanentCharacterStats
import com.example.game.progression.PermanentStatGainSummary
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat
import java.util.Locale

/**
 * Reward definition for an eligible enemy defeat inside [TrainingEncounter.OPENING_SEQUENCE].
 * Kept separate from permanent campaign catalogs and save data.
 */
data class TrainingRewardSpec(
    val baseXp: Long,
    val enemyLevel: Int,
    val trainingStat: TrainingStat,
    val trainingPoints: Long
)

/**
 * Definition of one sequential wave in [TrainingEncounter.OPENING_SEQUENCE].
 */
data class OpeningWave(
    val waveIndex: Int,
    val label: String,
    val encounter: TrainingEncounter
)

/**
 * Spawn entry pairing a stable retry-safe [slotKey] with an instantiated enemy and optional reward.
 */
data class OpeningWaveSpawn(
    val slotKey: String,
    val enemy: EnemyEntity,
    val rewardSpec: TrainingRewardSpec
)

/**
 * Read-only progression snapshot exposed to [GameWorldFrame], the HUD XP strip,
 * and the Training Console summary card during [TrainingEncounter.OPENING_SEQUENCE].
 */
data class TrainingProgressionSummary(
    val waveNumber: Int,
    val totalWaves: Int,
    val isComplete: Boolean,
    val characterLevel: Int,
    val characterTotalXpWhole: Long,
    val characterXpProgress: Float,
    val neutralLevel: Int,
    val neutralTotalXpWhole: Long,
    val currentHp: Int,
    val maxHp: Int,
    val defenseFormatted: String,
    val closeAttackFormatted: String,
    val farAttackFormatted: String,
    val hpTraining: Long,
    val defenseTraining: Long,
    val closeTraining: Long,
    val farTraining: Long,
    val totalTrainingPoints: Long,
    val xpLevelUpEventId: Long
)

/**
 * Outcome returned when a tracked sequence enemy is defeated.
 */
data class TrainingRewardOutcome(
    val awarded: Boolean,
    val updatedCurrentHp: Int,
    val updatedMaxHp: Int,
    val characterXpGainedUnits: Long = 0L,
    val neutralXpGainedUnits: Long = 0L,
    val characterLevelResolution: CharacterLevelUpResolution? = null,
    val neutralPreviousLevel: Int = 1,
    val neutralNewLevel: Int = 1,
    val characterLevelUpNotice: String? = null,
    val neutralLevelUpNotice: String? = null,
    val xpLevelUpEventId: Long = 0L
)

/**
 * Self-contained, temporary session controller orchestrating A2.1 progression rules
 * for [TrainingEncounter.OPENING_SEQUENCE].
 *
 * Reuses [ProgressionTrack], [EnemyDamageLedger], [ExperienceRewardCalculator],
 * [CharacterTraining], [CharacterStatsCalculator], and [CharacterLevelUpResolver]
 * directly without duplicating any formulas. All state lives purely in memory and is
 * discarded when leaving [DebugTrainingRoom] or switching encounters.
 */
class TrainingProgressionSession(
    private val trainingPolicy: CharacterTrainingPolicy = CharacterTrainingPolicy.DEFAULT
) {
    var characterTrack: ProgressionTrack = ProgressionTrack.newCharacter()
        private set
    var neutralTrack: ProgressionTrack = ProgressionTrack.newUnlockedElement()
        private set
    var training: CharacterTraining = CharacterTraining.empty(trainingPolicy)
        private set
    var permanentStats: PermanentCharacterStats = calculateCurrentStats()
        private set
    var levelUpSnapshot: CharacterLevelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
        private set
    var waveIndex: Int = 0
        private set
    var interWaveTimerSec: Float = 0f
        private set
    var isSequenceComplete: Boolean = false
        private set
    var xpLevelUpEventId: Long = 0L
        private set

    private val rewardedSlotKeys = mutableSetOf<String>()
    private val slotKeysByEnemyId = mutableMapOf<Int, String>()
    private val rewardsByEnemyId = mutableMapOf<Int, TrainingRewardSpec>()
    private val damageLedgersByEnemyId = mutableMapOf<Int, EnemyDamageLedger>()

    val maxHpWhole: Int
        get() = permanentStats.maxHpWhole.toInt()

    val currentWave: OpeningWave
        get() = OPENING_WAVES[waveIndex.coerceIn(0, OPENING_WAVES.lastIndex)]

    fun resetFresh() {
        characterTrack = ProgressionTrack.newCharacter()
        neutralTrack = ProgressionTrack.newUnlockedElement()
        training = CharacterTraining.empty(trainingPolicy)
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
        waveIndex = 0
        interWaveTimerSec = 0f
        isSequenceComplete = false
        xpLevelUpEventId = 0L
        rewardedSlotKeys.clear()
        clearActiveEnemyTracking()
    }

    internal fun setNeutralLevelForTest(level: Int) {
        neutralTrack = ProgressionTrack.restore(ExperienceCurve.thresholdUnits(level))
    }

    internal fun setDefenseTrainingPointsForTest(rawPoints: Long) {
        training = CharacterTraining.empty(trainingPolicy)
            .grant(TrainingStat.DEFENSE, rawPoints)
            .updatedTraining
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
    }

    fun clearActiveEnemyTracking() {
        slotKeysByEnemyId.clear()
        rewardsByEnemyId.clear()
        damageLedgersByEnemyId.clear()
    }

    fun registerEnemy(enemyId: Int, slotKey: String, rewardSpec: TrainingRewardSpec) {
        slotKeysByEnemyId[enemyId] = slotKey
        rewardsByEnemyId[enemyId] = rewardSpec
        damageLedgersByEnemyId[enemyId] = EnemyDamageLedger.empty()
    }

    fun ledgerFor(enemyId: Int): EnemyDamageLedger? = damageLedgersByEnemyId[enemyId]

    fun recordDamage(enemyId: Int, element: ElementType, hpBefore: Int, hpAfter: Int) {
        val current = damageLedgersByEnemyId[enemyId] ?: return
        damageLedgersByEnemyId[enemyId] = current.record(element, hpBefore, hpAfter)
    }

    fun recordUnattributedDamage(enemyId: Int, hpBefore: Int, hpAfter: Int) {
        val current = damageLedgersByEnemyId[enemyId] ?: return
        damageLedgersByEnemyId[enemyId] = current.recordUnattributed(hpBefore, hpAfter)
    }

    /**
     * Awards XP and raw training points once per unique [slotKey] inside this sequence session.
     *
     * Training ranks apply immediately without changing current HP.
     * Character level-ups resolve healing and combined stat summaries via [CharacterLevelUpResolver].
     * Player-facing level-up notice text intentionally excludes healing amounts.
     */
    fun onEnemyDefeated(enemyId: Int, currentHp: Int): TrainingRewardOutcome {
        val slotKey = slotKeysByEnemyId.remove(enemyId)
        val rewardSpec = rewardsByEnemyId.remove(enemyId)
        val ledger = damageLedgersByEnemyId.remove(enemyId) ?: EnemyDamageLedger.empty()

        if (slotKey == null || rewardSpec == null || slotKey in rewardedSlotKeys) {
            return TrainingRewardOutcome(
                awarded = false,
                updatedCurrentHp = currentHp.coerceAtLeast(0),
                updatedMaxHp = maxHpWhole,
                neutralPreviousLevel = neutralTrack.level,
                neutralNewLevel = neutralTrack.level,
                xpLevelUpEventId = xpLevelUpEventId
            )
        }

        rewardedSlotKeys += slotKey

        val xpResult = ExperienceRewardCalculator.calculate(
            baseXp = rewardSpec.baseXp,
            enemyLevel = rewardSpec.enemyLevel,
            damageLedger = ledger,
            learningRelationshipFor = { LearningRelationship.SAME_ELEMENT }
        )
        val neutralXpUnits = xpResult.elementXpUnitsOf(ElementType.NEUTRAL)

        val charGrant = characterTrack.grantXp(xpResult.characterXpUnits)
        val neutralGrant = neutralTrack.grantXp(neutralXpUnits)
        characterTrack = charGrant.updatedTrack
        neutralTrack = neutralGrant.updatedTrack

        val trainingGrant = training.grant(rewardSpec.trainingStat, rewardSpec.trainingPoints)
        training = trainingGrant.updatedTraining

        // Recalculate permanent stats from updated character level and immediately applied ranks.
        permanentStats = calculateCurrentStats()

        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = levelUpSnapshot,
            finalPermanentStats = permanentStats,
            currentHp = currentHp.coerceAtLeast(0).toLong()
        )
        levelUpSnapshot = resolution.updatedSnapshot

        var charNotice: String? = null
        if (resolution.didAdvanceLevel) {
            xpLevelUpEventId += 1L
            charNotice = resolution.statGainSummary?.let { formatCharacterLevelUpNotice(it) }
        }

        val neutralNotice = if (neutralGrant.levelsGained > 0) {
            "Neutral Lv ${neutralGrant.newLevel}"
        } else {
            null
        }

        return TrainingRewardOutcome(
            awarded = true,
            updatedCurrentHp = resolution.updatedCurrentHp.toInt(),
            updatedMaxHp = maxHpWhole,
            characterXpGainedUnits = charGrant.acceptedXpUnits,
            neutralXpGainedUnits = neutralGrant.acceptedXpUnits,
            characterLevelResolution = resolution,
            neutralPreviousLevel = neutralGrant.previousLevel,
            neutralNewLevel = neutralGrant.newLevel,
            characterLevelUpNotice = charNotice,
            neutralLevelUpNotice = neutralNotice,
            xpLevelUpEventId = xpLevelUpEventId
        )
    }

    fun startInterWaveDelay(delaySec: Float = INTER_WAVE_DELAY_SEC): Boolean {
        if (waveIndex >= OPENING_WAVES.lastIndex) {
            isSequenceComplete = true
            interWaveTimerSec = 0f
            return false
        }
        interWaveTimerSec = delaySec.coerceAtLeast(0f)
        return true
    }

    /**
     * Advances the inter-wave countdown. Returns `true` exactly when the delay expires
     * and the session advances to the next wave.
     */
    fun tickInterWave(dt: Float): Boolean {
        if (interWaveTimerSec <= 0f) return false
        interWaveTimerSec = (interWaveTimerSec - dt).coerceAtLeast(0f)
        if (interWaveTimerSec <= 0f && waveIndex < OPENING_WAVES.lastIndex) {
            waveIndex += 1
            return true
        }
        return false
    }

    fun clearInterWaveTimer() {
        interWaveTimerSec = 0f
    }

    /**
     * Applies direct XP/training rewards for deterministic progression tests without bypassing
     * [CharacterStatsCalculator] or [CharacterLevelUpResolver].
     */
    internal fun applyManualRewardsForTest(
        characterXpUnits: Long = 0L,
        neutralXpUnits: Long = 0L,
        trainingStat: TrainingStat? = null,
        trainingPoints: Long = 0L,
        currentHp: Int
    ): TrainingRewardOutcome {
        val charGrant = characterTrack.grantXp(characterXpUnits)
        val neutralGrant = neutralTrack.grantXp(neutralXpUnits)
        characterTrack = charGrant.updatedTrack
        neutralTrack = neutralGrant.updatedTrack
        if (trainingStat != null && trainingPoints > 0L) {
            training = training.grant(trainingStat, trainingPoints).updatedTraining
        }
        permanentStats = calculateCurrentStats()
        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = levelUpSnapshot,
            finalPermanentStats = permanentStats,
            currentHp = currentHp.coerceAtLeast(0).toLong()
        )
        levelUpSnapshot = resolution.updatedSnapshot
        var charNotice: String? = null
        if (resolution.didAdvanceLevel) {
            xpLevelUpEventId += 1L
            charNotice = resolution.statGainSummary?.let { formatCharacterLevelUpNotice(it) }
        }
        val neutralNotice = if (neutralGrant.levelsGained > 0) {
            "Neutral Lv ${neutralGrant.newLevel}"
        } else {
            null
        }
        return TrainingRewardOutcome(
            awarded = true,
            updatedCurrentHp = resolution.updatedCurrentHp.toInt(),
            updatedMaxHp = maxHpWhole,
            characterXpGainedUnits = charGrant.acceptedXpUnits,
            neutralXpGainedUnits = neutralGrant.acceptedXpUnits,
            characterLevelResolution = resolution,
            neutralPreviousLevel = neutralGrant.previousLevel,
            neutralNewLevel = neutralGrant.newLevel,
            characterLevelUpNotice = charNotice,
            neutralLevelUpNotice = neutralNotice,
            xpLevelUpEventId = xpLevelUpEventId
        )
    }

    fun toSummary(currentHp: Int): TrainingProgressionSummary {
        val xpUnitsPerWhole = ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        return TrainingProgressionSummary(
            waveNumber = (waveIndex + 1).coerceIn(1, OPENING_WAVES.size),
            totalWaves = OPENING_WAVES.size,
            isComplete = isSequenceComplete,
            characterLevel = characterTrack.level,
            characterTotalXpWhole = characterTrack.totalXpUnits / xpUnitsPerWhole,
            characterXpProgress = characterTrack.progressRatio.toFloat().coerceIn(0f, 1f),
            neutralLevel = neutralTrack.level,
            neutralTotalXpWhole = neutralTrack.totalXpUnits / xpUnitsPerWhole,
            currentHp = currentHp.coerceIn(0, maxHpWhole),
            maxHp = maxHpWhole,
            defenseFormatted = formatHundredths(permanentStats.defenseHundredths),
            closeAttackFormatted = formatHundredths(permanentStats.closeAttackHundredths),
            farAttackFormatted = formatHundredths(permanentStats.farAttackHundredths),
            hpTraining = training.maxHpPoints,
            defenseTraining = training.defensePoints,
            closeTraining = training.closeAttackPoints,
            farTraining = training.farAttackPoints,
            totalTrainingPoints = training.totalRawPoints,
            xpLevelUpEventId = xpLevelUpEventId
        )
    }

    private fun calculateCurrentStats(): PermanentCharacterStats =
        CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = training.toCharacterTrainingRanks()
        )

    companion object {
        const val INTER_WAVE_DELAY_SEC: Float = 2.0f
        const val LEVEL_UP_NOTICE_DURATION_SEC: Float = 1.5f

        val OPENING_WAVES: List<OpeningWave> = listOf(
            OpeningWave(waveIndex = 0, label = "Wave 1: One Rat", encounter = TrainingEncounter.ONE_RAT),
            OpeningWave(waveIndex = 1, label = "Wave 2: Two Rats", encounter = TrainingEncounter.TWO_RATS),
            OpeningWave(waveIndex = 2, label = "Wave 3: Wolf", encounter = TrainingEncounter.WOLF)
        )

        val RAT_REWARD_SPEC: TrainingRewardSpec = TrainingRewardSpec(
            baseXp = 10L,
            enemyLevel = 0,
            trainingStat = TrainingStat.MAX_HP,
            trainingPoints = 1L
        )

        val WOLF_REWARD_SPEC: TrainingRewardSpec = TrainingRewardSpec(
            baseXp = 80L,
            enemyLevel = 1,
            trainingStat = TrainingStat.CLOSE_ATTACK,
            trainingPoints = 1L
        )

        fun formatHundredths(value: Long): String =
            String.format(Locale.US, "%.2f", value / 100.0)

        fun formatCharacterLevelUpNotice(summary: PermanentStatGainSummary): String {
            val parts = mutableListOf<String>()
            if (summary.maxHpWholeGain > 0L) parts += "HP +${summary.maxHpWholeGain}"
            if (summary.defenseGainHundredths > 0L) parts += "Def +${formatHundredths(summary.defenseGainHundredths)}"
            if (summary.closeAttackGainHundredths > 0L) parts += "Close +${formatHundredths(summary.closeAttackGainHundredths)}"
            if (summary.farAttackGainHundredths > 0L) parts += "Far +${formatHundredths(summary.farAttackGainHundredths)}"
            val gains = parts.joinToString(" · ")
            return if (gains.isNotEmpty()) {
                "Level ${summary.newLevel}! $gains"
            } else {
                "Level ${summary.newLevel}!"
            }
        }
    }
}
