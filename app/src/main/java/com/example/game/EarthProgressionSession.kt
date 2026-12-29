package com.example.game

import com.example.game.combat.EarthAbility
import com.example.game.combat.EarthGestureMapping
import com.example.game.progression.CharacterCharmBonuses
import com.example.game.progression.CharacterLevelUpResolver
import com.example.game.progression.CharacterLevelUpSnapshot
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.CharacterTraining
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.PermanentCharacterStats
import com.example.game.progression.ProgressionTrack
import com.example.game.progression.TrainingStat

/**
 * Stage within the accelerated debug-only Earth Progression simulation.
 */
enum class EarthProgressionStage(val label: String) {
    TRAINER("Stage 1: Earth Trainer"),
    AWAITING_PEON_TRANSITION("Trainer Cleared · Ready for Lv 4 Well"),
    PEON("Stage 2: Earth Peon"),
    COMPLETE("Complete · Practice Ready")
}

/**
 * Read-only summary of the debug-only Earth Progression simulation exposed to
 * [GameWorldFrame] and the Training Console.
 */
data class EarthProgressionSummary(
    val stage: EarthProgressionStage,
    val characterLevel: Int,
    val characterTotalXpWhole: Long,
    val characterXpProgress: Float = 0f,
    val earthUnlocked: Boolean,
    val earthLevel: Int,
    val earthTotalXpWhole: Long,
    val unlockedEarthAbilities: Set<EarthAbility>,
    val defenseTrainingPoints: Long,
    val crystalBonusesApplied: Boolean,
    val currentHp: Int,
    val maxHp: Int,
    val defenseFormatted: String,
    val closeAttackFormatted: String,
    val farAttackFormatted: String,
    val trainerRewardAwarded: Boolean,
    val peonRewardAwarded: Boolean
)

/**
 * Self-contained, temporary in-memory session controller for Gate A2.5's accelerated
 * debug-only two-encounter Earth unlock simulation.
 *
 * Reuses [ProgressionTrack], [CharacterTraining], [CharacterCharmBonuses],
 * [CharacterStatsCalculator], and [CharacterLevelUpResolver] directly.
 * Never persists to campaign saves or modifies story state.
 */
class EarthProgressionSession {
    var stage: EarthProgressionStage = EarthProgressionStage.TRAINER
        private set
    var characterTrack: ProgressionTrack = ProgressionTrack.restore(
        ExperienceCurve.thresholdUnits(START_CHARACTER_LEVEL)
    )
        private set
    var earthTrack: ProgressionTrack? = null
        private set
    var training: CharacterTraining = CharacterTraining.empty()
        private set
    var charmBonuses: CharacterCharmBonuses = CharacterCharmBonuses.NONE
        private set
    var loadout: CombatLoadout = CombatLoadout.initial()
        private set
    var unlockedEarthAbilities: Set<EarthAbility> = emptySet()
        private set
    var permanentStats: PermanentCharacterStats = calculateCurrentStats()
        private set
    var levelUpSnapshot: CharacterLevelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
        private set

    private val rewardedSlotKeys = mutableSetOf<String>()

    val maxHpWhole: Int
        get() = permanentStats.maxHpWhole.toInt()

    val isTrainerRewardAwarded: Boolean
        get() = TRAINER_SLOT_KEY in rewardedSlotKeys

    val isPeonRewardAwarded: Boolean
        get() = PEON_SLOT_KEY in rewardedSlotKeys

    val liveElements: Set<ElementType>
        get() = if (earthTrack != null) {
            setOf(ElementType.NEUTRAL, ElementType.EARTH)
        } else {
            setOf(ElementType.NEUTRAL)
        }

    fun isGestureUnlocked(element: ElementType, gesture: com.example.game.combat.CombatKeyGesture): Boolean =
        when (element) {
            ElementType.NEUTRAL -> true
            ElementType.EARTH -> earthTrack != null && EarthGestureMapping.abilityFor(gesture) in unlockedEarthAbilities
            else -> false
        }

    fun resetFresh() {
        stage = EarthProgressionStage.TRAINER
        characterTrack = ProgressionTrack.restore(ExperienceCurve.thresholdUnits(START_CHARACTER_LEVEL))
        earthTrack = null
        training = CharacterTraining.empty()
        charmBonuses = CharacterCharmBonuses.NONE
        loadout = CombatLoadout.initial()
        unlockedEarthAbilities = emptySet()
        rewardedSlotKeys.clear()
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
    }

    internal fun setEarthLevelForTest(level: Int) {
        earthTrack = ProgressionTrack.restore(ExperienceCurve.thresholdUnits(level))
    }

    internal fun setDefenseTrainingPointsForTest(rawPoints: Long) {
        training = CharacterTraining.empty()
            .grant(TrainingStat.DEFENSE, rawPoints)
            .updatedTraining
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
    }

    /**
     * Awards the Earth Trainer victory rewards once:
     * - 210 character XP
     * - 2 raw Defense training points
     * - Unlocks Earth level 1, auto-equips Earth LEFT, unlocks TAP (Stonebreaker) only
     */
    fun onTrainerDefeated(currentHp: Int): Pair<Boolean, Int> {
        if (TRAINER_SLOT_KEY in rewardedSlotKeys) {
            return false to currentHp.coerceIn(0, maxHpWhole)
        }
        rewardedSlotKeys += TRAINER_SLOT_KEY

        val charGrant = characterTrack.grantXp(TRAINER_CHARACTER_XP_WHOLE * ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP)
        characterTrack = charGrant.updatedTrack
        training = training.grant(TrainingStat.DEFENSE, TRAINER_DEFENSE_TRAINING_POINTS).updatedTraining
        earthTrack = ProgressionTrack.newUnlockedElement()
        loadout = CombatLoadout.initial().learn(ElementType.EARTH)
        unlockedEarthAbilities = setOf(EarthAbility.STONEBREAKER)

        permanentStats = calculateCurrentStats()
        val resolution = CharacterLevelUpResolver.resolve(
            previousSnapshot = levelUpSnapshot,
            finalPermanentStats = permanentStats,
            currentHp = currentHp.coerceAtLeast(0).toLong()
        )
        levelUpSnapshot = resolution.updatedSnapshot
        stage = EarthProgressionStage.AWAITING_PEON_TRANSITION
        return true to resolution.updatedCurrentHp.toInt().coerceIn(0, maxHpWhole)
    }

    /**
     * Explicit debug-only transition simulating reaching representative Level 4 and
     * healing at the pre-boss well before fighting Earth Peon.
     * Preserves all earned training points and Earth progression/unlocks.
     */
    fun advanceToPeonTransition(): Boolean {
        if (stage != EarthProgressionStage.AWAITING_PEON_TRANSITION) return false
        val lv4Units = ExperienceCurve.thresholdUnits(PEON_TRANSITION_CHARACTER_LEVEL)
        if (characterTrack.totalXpUnits < lv4Units) {
            characterTrack = ProgressionTrack.restore(lv4Units)
        }
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
        stage = EarthProgressionStage.PEON
        return true
    }

    /**
     * Awards the Earth Peon victory rewards once:
     * - Unlocks Earth UP (Boulder Toss) and DOWN (Stoneguard)
     * - Preserves existing Earth XP/level
     * - Applies standard Earth crystal bonuses (HP +1, Def +2, Close +1, Far +1)
     * - Full heal
     * - Awards 0 permanent Peon XP
     */
    fun onPeonDefeated(): Pair<Boolean, Int> {
        if (PEON_SLOT_KEY in rewardedSlotKeys) {
            return false to maxHpWhole
        }
        rewardedSlotKeys += PEON_SLOT_KEY

        unlockedEarthAbilities = setOf(
            EarthAbility.STONEBREAKER,
            EarthAbility.BOULDER_TOSS,
            EarthAbility.STONEGUARD
        )
        charmBonuses = EARTH_CRYSTAL_BONUSES
        permanentStats = calculateCurrentStats()
        levelUpSnapshot = CharacterLevelUpSnapshot.fromStats(permanentStats)
        stage = EarthProgressionStage.COMPLETE
        return true to maxHpWhole
    }

    fun toSummary(currentHp: Int): EarthProgressionSummary {
        val xpUnitsPerWhole = ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        val activeEarth = earthTrack
        return EarthProgressionSummary(
            stage = stage,
            characterLevel = characterTrack.level,
            characterTotalXpWhole = characterTrack.totalXpUnits / xpUnitsPerWhole,
            characterXpProgress = characterTrack.progressRatio.toFloat().coerceIn(0f, 1f),
            earthUnlocked = activeEarth != null,
            earthLevel = activeEarth?.level ?: 0,
            earthTotalXpWhole = (activeEarth?.totalXpUnits ?: 0L) / xpUnitsPerWhole,
            unlockedEarthAbilities = unlockedEarthAbilities,
            defenseTrainingPoints = training.defensePoints,
            crystalBonusesApplied = charmBonuses != CharacterCharmBonuses.NONE,
            currentHp = currentHp.coerceIn(0, maxHpWhole),
            maxHp = maxHpWhole,
            defenseFormatted = TrainingProgressionSession.formatHundredths(permanentStats.defenseHundredths),
            closeAttackFormatted = TrainingProgressionSession.formatHundredths(permanentStats.closeAttackHundredths),
            farAttackFormatted = TrainingProgressionSession.formatHundredths(permanentStats.farAttackHundredths),
            trainerRewardAwarded = isTrainerRewardAwarded,
            peonRewardAwarded = isPeonRewardAwarded
        )
    }

    private fun calculateCurrentStats(): PermanentCharacterStats =
        CharacterStatsCalculator.calculate(
            characterLevel = characterTrack.level,
            trainingRanks = training.toCharacterTrainingRanks(),
            charmBonuses = charmBonuses
        )

    companion object {
        const val START_CHARACTER_LEVEL: Int = 2
        const val TRAINER_CHARACTER_XP_WHOLE: Long = 210L
        const val TRAINER_DEFENSE_TRAINING_POINTS: Long = 2L
        const val PEON_TRANSITION_CHARACTER_LEVEL: Int = 4

        const val TRAINER_SLOT_KEY: String = "earth_trainer"
        const val PEON_SLOT_KEY: String = "earth_peon"

        val EARTH_CRYSTAL_BONUSES: CharacterCharmBonuses = CharacterCharmBonuses(
            maxHpBonus = 1L,
            defenseBonus = 2L,
            closeAttackBonus = 1L,
            farAttackBonus = 1L
        )
    }
}
