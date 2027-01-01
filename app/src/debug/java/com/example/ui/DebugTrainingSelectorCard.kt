package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.EarthProgressionStage
import com.example.game.EarthProgressionSummary
import com.example.game.TrainingEncounter
import com.example.game.TrainingProgressionSummary
import com.example.game.combat.TRAINING_CHARACTER_LEVEL_PRESETS
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentModifierResolver
import com.example.game.equipment.LiveBaseAbilitySpecs
import com.example.game.progression.CharacterStatsCalculator
import com.example.ui.rendering.CharacterPresentationMode
import com.example.ui.rendering.HoodAppearance
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder

/**
 * Debug-only Training Grounds encounter selector, level presets, ability loadouts,
 * synthetic equipment controls, and character sprite preview isolated in `src/debug`.
 */
@Composable
internal fun TrainingEncounterSelectorCard(
    selectedEncounter: TrainingEncounter,
    selectedCharacterLevel: Int,
    selectedAbilityPreset: TrainingAbilityPreset,
    environmentalPracticeIncludeHostile: Boolean = false,
    trainingProgression: TrainingProgressionSummary?,
    earthProgression: EarthProgressionSummary?,
    equipmentLoadout: EquipmentLoadout,
    equipmentPermission: EquipmentChangePermission,
    textScaleFactor: Float,
    onSelectEncounter: (TrainingEncounter) -> Unit,
    onToggleEnvironmentalPracticeHostile: (Boolean) -> Unit = {},
    onSelectCharacterLevel: (Int) -> Unit,
    onSelectAbilityPreset: (TrainingAbilityPreset) -> Unit,
    onAdvanceEarthProgressionToPeon: () -> Unit,
    onSpawnEarthProgressionPracticeTarget: () -> Unit,
    onSetEarthMaceOwned: (Boolean) -> Unit,
    onEquipEarthMace: () -> Unit,
    onUnequipWeapon: () -> Unit,
    characterPresentationMode: CharacterPresentationMode = CharacterPresentationMode.GEOMETRIC,
    hoodAppearance: HoodAppearance = HoodAppearance.HOOD_DOWN,
    onSelectCharacterPresentationMode: (CharacterPresentationMode) -> Unit = {},
    onSelectHoodAppearance: (HoodAppearance) -> Unit = {},
    scrollable: Boolean = true,
    onCancel: () -> Unit
) {
    val computedPresetStats = remember(selectedCharacterLevel) {
        CharacterStatsCalculator.calculate(characterLevel = selectedCharacterLevel)
    }
    Surface(
        shape = CutCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.5.dp, BurnishedGold.copy(alpha = 0.75f)),
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .testTag("training_encounter_modal")
    ) {
        Column(
            modifier = (if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Training Encounters",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = (18f * textScaleFactor).sp),
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("training_encounter_close")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cancel encounter selection",
                        tint = ParchmentInk
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Character Level (Independent Encounters)",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = (12f * textScaleFactor).sp),
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TRAINING_CHARACTER_LEVEL_PRESETS.forEach { level ->
                        val isSelected = level == selectedCharacterLevel
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = if (isSelected) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) BurnishedGold else SlateBorder
                            ),
                            onClick = { onSelectCharacterLevel(level) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("training_level_$level")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "$level",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = (12f * textScaleFactor).sp),
                                    color = if (isSelected) BurnishedGold else ParchmentInk,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Lv $selectedCharacterLevel: HP ${computedPresetStats.maxHpWhole} · Def ${computedPresetStats.defenseFormatted} · Close ${computedPresetStats.closeAttackFormatted} · Far ${computedPresetStats.farAttackFormatted}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp),
                    color = ParchmentInk,
                    maxLines = 2,
                    modifier = Modifier.testTag("training_stats_preview")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Ability Loadout",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = (12f * textScaleFactor).sp),
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrainingAbilityPreset.entries.forEach { preset ->
                        val isSelected = preset == selectedAbilityPreset
                        val accent = if (preset == TrainingAbilityPreset.NEUTRAL_ONLY) BurnishedGold else EarthGreen
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = if (isSelected) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) accent else SlateBorder
                            ),
                            onClick = { onSelectAbilityPreset(preset) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("training_preset_${preset.name}")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    text = preset.shortLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScaleFactor).sp),
                                    color = if (isSelected) accent else ParchmentInk,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = SlateBorder.copy(alpha = 0.6f))

            TrainingEncounter.entries.forEach { encounter ->
                val isSelected = encounter == selectedEncounter
                Surface(
                    shape = CutCornerShape(8.dp),
                    color = if (isSelected) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) BurnishedGold else SlateBorder
                    ),
                    onClick = { onSelectEncounter(encounter) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("training_encounter_${encounter.name}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = encounter.displayName,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = (14f * textScaleFactor).sp),
                                color = if (isSelected) BurnishedGold else ParchmentInk
                            )
                            Text(
                                text = encounter.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp),
                                color = MutedSteel
                            )
                        }
                        if (isSelected) {
                            Text(
                                text = "Active",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = (10f * textScaleFactor).sp),
                                color = BurnishedGold
                            )
                        }
                    }
                }
            }

            if (selectedEncounter == TrainingEncounter.ENVIRONMENTAL_PRACTICE) {
                Surface(
                    shape = CutCornerShape(8.dp),
                    color = ObsidianVoid.copy(alpha = 0.72f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (environmentalPracticeIncludeHostile) FireRed.copy(alpha = 0.75f) else SlateBorder
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("training_env_options_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Environmental Practice Options",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = (12f * textScaleFactor).sp),
                            color = BurnishedGold
                        )
                        Text(
                            text = "Push boulder left/right to plates (0.15s hold). North bridge blocks boulders. Smash branch for 2 simulated Aes.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp),
                            color = MutedSteel
                        )
                        OutlinedButton(
                            onClick = { onToggleEnvironmentalPracticeHostile(!environmentalPracticeIncludeHostile) },
                            shape = CutCornerShape(6.dp),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (environmentalPracticeIncludeHostile) FireRed else EarthGreen
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("training_env_toggle_hostile")
                        ) {
                            Text(
                                text = if (environmentalPracticeIncludeHostile) {
                                    "Optional Hostile Rat: ON (Disable)"
                                } else {
                                    "Optional Hostile Rat: OFF (Enable)"
                                },
                                color = if (environmentalPracticeIncludeHostile) FireRed else EarthGreen,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = (12f * textScaleFactor).sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (trainingProgression != null) {
                Surface(
                    shape = CutCornerShape(8.dp),
                    color = ObsidianVoid.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier.fillMaxWidth().testTag("training_progression_summary")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val waveStatus = if (trainingProgression.isComplete) "Sequence Complete" else "Wave ${trainingProgression.waveNumber}/${trainingProgression.totalWaves}"
                        Text("Opening Progression · $waveStatus", style = MaterialTheme.typography.labelLarge.copy(fontSize = (12f * textScaleFactor).sp), color = BurnishedGold)
                        Text("Char Lv ${trainingProgression.characterLevel} · ${trainingProgression.characterTotalXpWhole} XP  |  Neutral Lv ${trainingProgression.neutralLevel} · ${trainingProgression.neutralTotalXpWhole} XP", style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp), color = ParchmentInk)
                        Text("HP ${trainingProgression.currentHp}/${trainingProgression.maxHp} · Def ${trainingProgression.defenseFormatted} · Close ${trainingProgression.closeAttackFormatted} · Far ${trainingProgression.farAttackFormatted}", style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp), color = ParchmentInk)
                        Text("Training HP ${trainingProgression.hpTraining} · Def ${trainingProgression.defenseTraining} · Close ${trainingProgression.closeTraining} · Far ${trainingProgression.farTraining} (Total ${trainingProgression.totalTrainingPoints})", style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp), color = MutedSteel)
                    }
                }
            }

            if (earthProgression != null) {
                Surface(
                    shape = CutCornerShape(8.dp),
                    color = ObsidianVoid.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, EarthGreen.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth().testTag("earth_progression_summary")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Earth Progression · ${earthProgression.stage.label}", style = MaterialTheme.typography.labelLarge.copy(fontSize = (12f * textScaleFactor).sp), color = EarthGreen, maxLines = 2)
                        val earthLabel = if (earthProgression.earthUnlocked) "Earth Lv ${earthProgression.earthLevel} · ${earthProgression.earthTotalXpWhole} XP" else "Earth Locked"
                        Text("Char Lv ${earthProgression.characterLevel} · ${earthProgression.characterTotalXpWhole} XP  |  $earthLabel", style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp), color = ParchmentInk)
                        Text("HP ${earthProgression.currentHp}/${earthProgression.maxHp} · Def ${earthProgression.defenseFormatted} · Close ${earthProgression.closeAttackFormatted} · Far ${earthProgression.farAttackFormatted}", style = MaterialTheme.typography.bodySmall.copy(fontSize = (11f * textScaleFactor).sp), color = ParchmentInk)
                        if (earthProgression.stage == EarthProgressionStage.AWAITING_PEON_TRANSITION) {
                            Button(
                                onClick = onAdvanceEarthProgressionToPeon,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EarthGreen, contentColor = ObsidianVoid),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("earth_progression_advance_peon")
                            ) { Text("Advance to Lv 4 Well & Fight Peon", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        } else if (earthProgression.stage == EarthProgressionStage.COMPLETE) {
                            Button(
                                onClick = onSpawnEarthProgressionPracticeTarget,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EarthGreen, contentColor = ObsidianVoid),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("earth_progression_practice_target")
                            ) { Text("Practice Target (Keep Earth Unlocks)", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }

            DebugEquipmentTestSection(
                equipmentLoadout = equipmentLoadout,
                equipmentPermission = equipmentPermission,
                textScaleFactor = textScaleFactor,
                onSetEarthMaceOwned = onSetEarthMaceOwned,
                onEquipEarthMace = onEquipEarthMace,
                onUnequipWeapon = onUnequipWeapon
            )
            DebugCharacterPresentationSection(
                presentationMode = characterPresentationMode,
                hoodAppearance = hoodAppearance,
                textScaleFactor = textScaleFactor,
                onSelectPresentationMode = onSelectCharacterPresentationMode,
                onSelectHoodAppearance = onSelectHoodAppearance
            )

            OutlinedButton(
                onClick = onCancel,
                border = BorderStroke(1.dp, SlateBorder),
                shape = CutCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("training_encounter_cancel")
            ) {
                Text("Cancel", style = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * textScaleFactor).sp), color = ParchmentInk)
            }
        }
    }
}

@Composable
private fun DebugCharacterPresentationSection(
    presentationMode: CharacterPresentationMode,
    hoodAppearance: HoodAppearance,
    textScaleFactor: Float,
    onSelectPresentationMode: (CharacterPresentationMode) -> Unit,
    onSelectHoodAppearance: (HoodAppearance) -> Unit
) {
    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (presentationMode == CharacterPresentationMode.SPRITE) BurnishedGold.copy(alpha = 0.75f) else SlateBorder),
        modifier = Modifier.fillMaxWidth().testTag("debug_character_presentation_section")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Character Visual (Debug)", style = MaterialTheme.typography.labelMedium.copy(fontSize = (12f * textScaleFactor).sp), color = BurnishedGold, modifier = Modifier.weight(1f))
                Text(if (presentationMode == CharacterPresentationMode.SPRITE) hoodAppearance.label else presentationMode.label, style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScaleFactor).sp), color = if (presentationMode == CharacterPresentationMode.SPRITE) BurnishedGold else MutedSteel)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CharacterPresentationMode.entries.forEach { mode ->
                    val selected = mode == presentationMode
                    Surface(
                        shape = CutCornerShape(6.dp),
                        color = if (selected) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) BurnishedGold else SlateBorder),
                        onClick = { onSelectPresentationMode(mode) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("debug_char_mode_${mode.name}")
                    ) { Box(contentAlignment = Alignment.Center) { Text(mode.label, color = if (selected) BurnishedGold else ParchmentInk, maxLines = 1) } }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HoodAppearance.entries.forEach { hood ->
                    val selected = hood == hoodAppearance
                    val enabled = presentationMode == CharacterPresentationMode.SPRITE
                    Surface(
                        shape = CutCornerShape(6.dp),
                        color = if (selected && enabled) ObsidianElevated else ObsidianVoid.copy(alpha = 0.5f),
                        border = BorderStroke(if (selected && enabled) 1.5.dp else 1.dp, if (selected && enabled) BurnishedGold else SlateBorder),
                        enabled = enabled,
                        onClick = { onSelectHoodAppearance(hood) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("debug_hood_${hood.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(hood.label, color = when { !enabled -> MutedSteel.copy(alpha = 0.6f); selected -> BurnishedGold; else -> ParchmentInk }, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DebugEquipmentTestSection(
    equipmentLoadout: EquipmentLoadout,
    equipmentPermission: EquipmentChangePermission,
    textScaleFactor: Float,
    onSetEarthMaceOwned: (Boolean) -> Unit,
    onEquipEarthMace: () -> Unit,
    onUnequipWeapon: () -> Unit
) {
    val maceOwned = equipmentLoadout.isOwned(DebugEquipmentCatalog.EARTH_MACE_ID)
    val maceEquipped = equipmentLoadout.isEquipped(DebugEquipmentCatalog.EARTH_MACE_ID)
    val strikePreview = remember(maceEquipped) {
        EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_STRIKE, if (maceEquipped) DebugEquipmentCatalog.EARTH_MACE else null)
    }
    val breakerPreview = remember(maceEquipped) {
        EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEBREAKER, if (maceEquipped) DebugEquipmentCatalog.EARTH_MACE else null)
    }
    val maceStrike = remember { EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.NEUTRAL_STRIKE, DebugEquipmentCatalog.EARTH_MACE) }
    val maceBreaker = remember { EquipmentModifierResolver.resolveAbility(LiveBaseAbilitySpecs.EARTH_STONEBREAKER, DebugEquipmentCatalog.EARTH_MACE) }

    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (maceEquipped) EarthGreen.copy(alpha = 0.8f) else SlateBorder),
        modifier = Modifier.fillMaxWidth().testTag("debug_equipment_section")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Equipment Test (Debug)", style = MaterialTheme.typography.labelMedium.copy(fontSize = (12f * textScaleFactor).sp), color = BurnishedGold, modifier = Modifier.weight(1f))
                Text(if (maceEquipped) "Earth Mace" else "Unarmed", style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * textScaleFactor).sp), color = if (maceEquipped) EarthGreen else MutedSteel)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val canToggleOwnership = !maceEquipped || equipmentPermission.allowed
                OutlinedButton(
                    onClick = { onSetEarthMaceOwned(!maceOwned) },
                    enabled = canToggleOwnership,
                    shape = CutCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (maceOwned) BurnishedGold else SlateBorder),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("debug_mace_ownership_button")
                ) { Text(if (maceOwned) "Owned" else "Grant Mace", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Surface(
                    shape = CutCornerShape(6.dp),
                    color = if (maceEquipped) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                    border = BorderStroke(if (maceEquipped) 1.5.dp else 1.dp, if (maceEquipped) EarthGreen else SlateBorder),
                    enabled = maceOwned && !maceEquipped && equipmentPermission.allowed,
                    onClick = onEquipEarthMace,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("debug_mace_equip_button")
                ) { Box(contentAlignment = Alignment.Center) { Text(if (maceEquipped) "Equipped" else "Equip", maxLines = 1, color = when { maceEquipped -> EarthGreen; maceOwned && equipmentPermission.allowed -> ParchmentInk; else -> MutedSteel }) } }
                Surface(
                    shape = CutCornerShape(6.dp),
                    color = if (!maceEquipped) ObsidianElevated else ObsidianVoid.copy(alpha = 0.6f),
                    border = BorderStroke(if (!maceEquipped) 1.5.dp else 1.dp, if (!maceEquipped) BurnishedGold else SlateBorder),
                    enabled = maceEquipped && equipmentPermission.allowed,
                    onClick = onUnequipWeapon,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("debug_mace_unequip_button")
                ) { Box(contentAlignment = Alignment.Center) { Text("Remove", maxLines = 1, color = if (maceEquipped && equipmentPermission.allowed) ParchmentInk else MutedSteel) } }
            }
            Text(
                text = if (equipmentPermission.allowed) "Gear changes allowed (no hostile enemies)." else (equipmentPermission.reason ?: "Gear changes locked."),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = (10f * textScaleFactor).sp),
                color = if (equipmentPermission.allowed) EarthGreen else FireRed,
                maxLines = 2,
                modifier = Modifier.testTag("debug_equipment_permission_text")
            )
            Text(
                text = "Strike: P ${"%.3f".format(strikePreview.power)} · CD ${"%.2f".format(strikePreview.cooldownSec)}s · R ${"%.0f".format(strikePreview.reachUnits)} · W ${"%.1f".format(strikePreview.widthUnits)} · KB ${"%.0f".format(strikePreview.knockbackUnits)} (Mace: ${"%.3f".format(maceStrike.power)}/${"%.2f".format(maceStrike.cooldownSec)}s)\n" +
                    "Breaker: P ${"%.3f".format(breakerPreview.power)} · CD ${"%.2f".format(breakerPreview.cooldownSec)}s · WU ${"%.2f".format(breakerPreview.windUpSec)}s · KB ${"%.2f".format(breakerPreview.knockbackUnits)} (Mace: ${"%.3f".format(maceBreaker.power)}/${"%.2f".format(maceBreaker.cooldownSec)}s/${"%.2f".format(maceBreaker.windUpSec)}s)",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = (10f * textScaleFactor).sp),
                color = ParchmentInk.copy(alpha = 0.88f),
                lineHeight = (13f * textScaleFactor).sp,
                modifier = Modifier.testTag("debug_equipment_preview")
            )
        }
    }
}
