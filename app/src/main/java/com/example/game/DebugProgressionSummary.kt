package com.example.game

import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.ExperienceCurve
import com.example.game.progression.ExperienceRewardCalculator
import com.example.game.progression.PermanentCharacterStats

/**
 * Compact read-only character statistics & elemental progression snapshot
 * queried on demand by the debug menu (never allocated per frame).
 */
data class DebugCharacterProgressionSnapshot(
    val sourceLabel: String,
    val characterLevel: Int,
    val characterTotalXpWhole: Long,
    val currentHp: Int,
    val maxHp: Int,
    val defenseFormatted: String,
    val closeAttackFormatted: String,
    val farAttackFormatted: String,
    val activeElementSummary: String,
    val rawTrainingSummary: String? = null
)

/**
 * Builds the read-only [DebugCharacterProgressionSnapshot] across Opening Sequence,
 * Earth Progression, independent Training presets, and legacy Campaign modes.
 */
internal fun buildDebugCharacterProgressionSnapshot(
    isLiveNeutralCombatActive: Boolean,
    trainingProgression: TrainingProgressionSession?,
    earthProgression: EarthProgressionSession?,
    trainingCharacterLevelPreset: Int,
    trainingAbilityPreset: TrainingAbilityPreset,
    activeTrainingEncounter: TrainingEncounter,
    trainingPlayerHp: Int,
    trainingPlayerMaxHp: Int,
    liveCombatStats: () -> PermanentCharacterStats,
    campaignZoneTitle: String,
    campaignPlayerHp: Int,
    campaignPlayerMaxHp: Int,
    unlockedSigilCount: Int,
    neutralEvolutionRank: Int
): DebugCharacterProgressionSnapshot = when {
    isLiveNeutralCombatActive && trainingProgression != null -> {
        val summary = trainingProgression.toSummary(trainingPlayerHp)
        DebugCharacterProgressionSnapshot(
            sourceLabel = "Opening Sequence (Wave ${summary.waveNumber}/${summary.totalWaves})",
            characterLevel = summary.characterLevel,
            characterTotalXpWhole = summary.characterTotalXpWhole,
            currentHp = summary.currentHp,
            maxHp = summary.maxHp,
            defenseFormatted = summary.defenseFormatted,
            closeAttackFormatted = summary.closeAttackFormatted,
            farAttackFormatted = summary.farAttackFormatted,
            activeElementSummary = "Neutral Lv ${summary.neutralLevel} (${summary.neutralTotalXpWhole} XP)",
            rawTrainingSummary = "HP+${summary.hpTraining} Def+${summary.defenseTraining} Close+${summary.closeTraining} Far+${summary.farTraining}"
        )
    }
    isLiveNeutralCombatActive && earthProgression != null -> {
        val summary = earthProgression.toSummary(trainingPlayerHp)
        val earthLabel = if (summary.earthUnlocked) {
            "Earth Lv ${summary.earthLevel} (${summary.earthTotalXpWhole} XP) · ${summary.unlockedEarthAbilities.size}/3 abilities"
        } else {
            "Neutral active · Earth locked"
        }
        DebugCharacterProgressionSnapshot(
            sourceLabel = "Earth Progression (${summary.stage.label})",
            characterLevel = summary.characterLevel,
            characterTotalXpWhole = summary.characterTotalXpWhole,
            currentHp = summary.currentHp,
            maxHp = summary.maxHp,
            defenseFormatted = summary.defenseFormatted,
            closeAttackFormatted = summary.closeAttackFormatted,
            farAttackFormatted = summary.farAttackFormatted,
            activeElementSummary = earthLabel,
            rawTrainingSummary = "Def+${summary.defenseTrainingPoints}" +
                if (summary.crystalBonusesApplied) " · Crystal applied" else ""
        )
    }
    isLiveNeutralCombatActive -> {
        val stats = liveCombatStats()
        val level = trainingCharacterLevelPreset
        val totalXp = ExperienceCurve.thresholdUnits(level) / ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
        val presetName = trainingAbilityPreset.displayName
        DebugCharacterProgressionSnapshot(
            sourceLabel = "Training Preset (${activeTrainingEncounter.displayName})",
            characterLevel = level,
            characterTotalXpWhole = totalXp,
            currentHp = trainingPlayerHp,
            maxHp = trainingPlayerMaxHp,
            defenseFormatted = TrainingProgressionSession.formatHundredths(stats.defenseHundredths),
            closeAttackFormatted = TrainingProgressionSession.formatHundredths(stats.closeAttackHundredths),
            farAttackFormatted = TrainingProgressionSession.formatHundredths(stats.farAttackHundredths),
            activeElementSummary = "$presetName (Element Lv 1)",
            rawTrainingSummary = "HP+0 Def+0 Close+0 Far+0"
        )
    }
    else -> {
        val stats = CharacterStatsCalculator.calculate(characterLevel = 0)
        DebugCharacterProgressionSnapshot(
            sourceLabel = "Campaign ($campaignZoneTitle)",
            characterLevel = 0,
            characterTotalXpWhole = 0L,
            currentHp = campaignPlayerHp,
            maxHp = campaignPlayerMaxHp,
            defenseFormatted = TrainingProgressionSession.formatHundredths(stats.defenseHundredths),
            closeAttackFormatted = TrainingProgressionSession.formatHundredths(stats.closeAttackHundredths),
            farAttackFormatted = TrainingProgressionSession.formatHundredths(stats.farAttackHundredths),
            activeElementSummary = "$unlockedSigilCount/4 Sigils · Neutral Rank $neutralEvolutionRank",
            rawTrainingSummary = null
        )
    }
}
