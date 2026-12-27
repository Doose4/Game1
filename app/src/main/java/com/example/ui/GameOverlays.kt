package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.billing.BillingCatalog
import com.example.billing.BillingConnectionStatus
import com.example.billing.BillingUiState
import com.example.data.CampaignSave
import com.example.data.HudTextScale
import com.example.data.UserSettings
import com.example.game.EarthProgressionStage
import com.example.game.EarthProgressionSummary
import com.example.game.ElementType
import com.example.game.EnemyCatalog
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.game.TrainingEncounter
import com.example.game.WorldZones
import androidx.compose.ui.text.style.TextOverflow
import com.example.game.ZoneDefinition
import com.example.game.ZoneId
import com.example.game.combat.TRAINING_CHARACTER_LEVEL_PRESETS
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.progression.CharacterStatsCalculator
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.WaterBlue
import kotlin.math.roundToInt

@Composable
fun GameModalOverlay(
    modal: GameModal,
    save: CampaignSave,
    userSettings: UserSettings,
    billingState: BillingUiState = BillingUiState(),
    upgradeCostFn: (Int) -> Int,
    onPurchaseUpgrade: (UpgradeStat) -> Unit,
    onFastTravel: (String) -> Unit,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onLaunchBillingPurchase: (String) -> Unit = {},
    onRefreshBilling: () -> Unit = {},
    onResetCampaign: () -> Unit,
    onDismiss: () -> Unit,
    zoneTitleFn: (String) -> String = { WorldZones.findById(it)?.title ?: it },
    availableZones: List<ZoneDefinition> = WorldZones.allZones,
    selectedCombatPadPreset: CombatPadPreset = CombatPadPreset.LEGACY_CAMPAIGN,
    onSelectCombatPadPreset: (CombatPadPreset) -> Unit = {},
    activeTrainingEncounter: TrainingEncounter = TrainingEncounter.TRAINING_TARGET,
    onSelectTrainingEncounter: (TrainingEncounter) -> Unit = {},
    trainingProgression: com.example.game.TrainingProgressionSummary? = null,
    selectedTrainingCharacterLevel: Int = 0,
    onSelectTrainingCharacterLevel: (Int) -> Unit = {},
    selectedTrainingAbilityPreset: TrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
    onSelectTrainingAbilityPreset: (TrainingAbilityPreset) -> Unit = {},
    earthProgression: EarthProgressionSummary? = null,
    onAdvanceEarthProgressionToPeon: () -> Unit = {},
    onSpawnEarthProgressionPracticeTarget: () -> Unit = {}
) {
    BackHandler(onBack = onDismiss)

    val textScaleFactor = userSettings.textScale.multiplier

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.78f))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        when (modal) {
            is GameModal.Dialogue -> DialogueModalCard(
                title = modal.title,
                body = modal.body,
                textScaleFactor = textScaleFactor,
                onDismiss = onDismiss
            )

            is GameModal.Menu -> GameMenuCard(
                initialTab = modal.initialTab,
                save = save,
                userSettings = userSettings,
                billingState = billingState,
                upgradeCostFn = upgradeCostFn,
                onPurchaseUpgrade = onPurchaseUpgrade,
                onFastTravel = onFastTravel,
                onUpdateSfxVolume = onUpdateSfxVolume,
                onUpdateTextScale = onUpdateTextScale,
                onUpdateKitingAutoAim = onUpdateKitingAutoAim,
                onLaunchBillingPurchase = onLaunchBillingPurchase,
                onRefreshBilling = onRefreshBilling,
                onResetCampaign = onResetCampaign,
                onDismiss = onDismiss,
                zoneTitleFn = zoneTitleFn,
                availableZones = availableZones,
                selectedCombatPadPreset = selectedCombatPadPreset,
                onSelectCombatPadPreset = onSelectCombatPadPreset
            )

            GameModal.EpilogueVictory -> EpilogueVictoryCard(
                save = save,
                billingState = billingState,
                textScaleFactor = textScaleFactor,
                onLaunchBillingPurchase = onLaunchBillingPurchase,
                onRefreshBilling = onRefreshBilling,
                onContinueExploring = onDismiss,
                onResetCampaign = onResetCampaign
            )

            GameModal.TrainingEncounterSelector -> TrainingEncounterSelectorCard(
                selectedEncounter = activeTrainingEncounter,
                selectedCharacterLevel = selectedTrainingCharacterLevel,
                selectedAbilityPreset = selectedTrainingAbilityPreset,
                trainingProgression = trainingProgression,
                earthProgression = earthProgression,
                textScaleFactor = textScaleFactor,
                onSelectEncounter = onSelectTrainingEncounter,
                onSelectCharacterLevel = onSelectTrainingCharacterLevel,
                onSelectAbilityPreset = onSelectTrainingAbilityPreset,
                onAdvanceEarthProgressionToPeon = onAdvanceEarthProgressionToPeon,
                onSpawnEarthProgressionPracticeTarget = onSpawnEarthProgressionPracticeTarget,
                onCancel = onDismiss
            )
        }
    }
}

@Composable
private fun DialogueModalCard(
    title: String,
    body: String,
    textScaleFactor: Float,
    onDismiss: () -> Unit
) {
    Surface(
        shape = CutCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.5.dp, BurnishedGold.copy(alpha = 0.7f)),
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = (22f * textScaleFactor).sp),
                    color = BurnishedGold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close dialogue",
                        tint = MutedSteel
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = (16f * textScaleFactor).sp),
                color = ParchmentInk
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onDismiss,
                shape = CutCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BurnishedGold,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Continue", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun GameMenuCard(
    initialTab: MenuTab,
    save: CampaignSave,
    userSettings: UserSettings,
    billingState: BillingUiState,
    upgradeCostFn: (Int) -> Int,
    onPurchaseUpgrade: (UpgradeStat) -> Unit,
    onFastTravel: (String) -> Unit,
    onUpdateSfxVolume: (Float) -> Unit,
    onUpdateTextScale: (HudTextScale) -> Unit,
    onUpdateKitingAutoAim: (Boolean) -> Unit,
    onLaunchBillingPurchase: (String) -> Unit,
    onRefreshBilling: () -> Unit,
    onResetCampaign: () -> Unit,
    onDismiss: () -> Unit,
    zoneTitleFn: (String) -> String = { WorldZones.findById(it)?.title ?: it },
    availableZones: List<ZoneDefinition> = WorldZones.allZones,
    selectedCombatPadPreset: CombatPadPreset = CombatPadPreset.LEGACY_CAMPAIGN,
    onSelectCombatPadPreset: (CombatPadPreset) -> Unit = {}
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var selectedElement by remember { mutableStateOf(ElementType.AIR) }
    val scale = userSettings.textScale.multiplier
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (16f * scale).sp)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = (14f * scale).sp)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * scale).sp)
    val orderedCompassZones = remember(availableZones) {
        buildOrderedCompassZones(availableZones)
    }

    Surface(
        shape = CutCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.5.dp, BurnishedGold.copy(alpha = 0.75f)),
        modifier = Modifier
            .widthIn(max = 580.dp)
            .fillMaxWidth()
    ) {
        LazyColumn(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Veiled Compass Menu",
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = (21f * scale).sp),
                        color = BurnishedGold
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close menu", tint = MutedSteel)
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MenuTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        OutlinedButton(
                            onClick = { activeTab = tab },
                            shape = CutCornerShape(8.dp),
                            border = BorderStroke(1.5.dp, if (selected) BurnishedGold else SlateBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) BurnishedGold.copy(alpha = 0.2f) else ObsidianVoid,
                                contentColor = if (selected) BurnishedGold else MutedSteel
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("menu_tab_${tab.name.lowercase()}")
                        ) {
                            Text(tab.label, style = labelStyle)
                        }
                    }
                }
            }

            when (activeTab) {
                MenuTab.COMPASS -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SigilBadge("N: Air", ElementType.AIR.name in save.unlockedSigils, AirYellow, Modifier.weight(1f))
                            SigilBadge("E: Water", ElementType.WATER.name in save.unlockedSigils, WaterBlue, Modifier.weight(1f))
                            SigilBadge("W: Fire", ElementType.FIRE.name in save.unlockedSigils, FireRed, Modifier.weight(1f))
                            SigilBadge("S: Earth", ElementType.EARTH.name in save.unlockedSigils, EarthGreen, Modifier.weight(1f))
                        }
                    }

                    item {
                        Text(
                            text = "Cardinal Realms (4 Stages Each + Village Portal)",
                            style = labelStyle,
                            color = MutedSteel
                        )
                    }

                    items(orderedCompassZones) { (zoneId, desc) ->
                        val discovered = zoneId == ZoneId.TOWN_HAVEN.name || zoneId in save.discoveredZones
                        val isCurrent = save.currentZoneId == zoneId
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = if (isCurrent) ObsidianElevated else ObsidianVoid,
                            border = BorderStroke(1.dp, if (isCurrent) BurnishedGold else SlateBorder)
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
                                        text = zoneTitleFn(zoneId),
                                        style = titleStyle,
                                        color = if (discovered) ParchmentInk else MutedSteel
                                    )
                                    Text(
                                        text = desc,
                                        style = bodyStyle,
                                        color = MutedSteel
                                    )
                                }
                                Button(
                                    onClick = { onFastTravel(zoneId) },
                                    enabled = discovered && !isCurrent,
                                    shape = CutCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BurnishedGold,
                                        contentColor = ObsidianVoid
                                    ),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(if (isCurrent) "Here" else if (discovered) "Travel" else "Unvisited")
                                }
                            }
                        }
                    }
                }

                MenuTab.GRIMOIRE -> {
                    val neutralRank = SpellCatalog.neutralEvolutionRank(save.defeatedBosses)

                    item {
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianVoid,
                            border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Aether Shards: ${save.aetherShards} · Neutral Rank $neutralRank/8",
                                    style = labelStyle,
                                    color = BurnishedGold
                                )
                                Text(
                                    text = "Elemental Balance: Water ▶ Fire ▶ Air ▶ Earth ▶ Water",
                                    style = bodyStyle,
                                    color = ParchmentInk
                                )
                            }
                        }
                    }

                    items(UpgradeStat.entries) { stat ->
                        val rank = when (stat) {
                            UpgradeStat.VITAL -> save.vitalRank.toInt()
                            UpgradeStat.HASTE -> save.hasteRank.toInt()
                            UpgradeStat.POWER -> save.powerRank.toInt()
                        }
                        val cost = upgradeCostFn(rank)
                        val maxed = rank >= 10
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianElevated,
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${stat.label} (Rank $rank / 10)",
                                        style = titleStyle,
                                        color = ParchmentInk
                                    )
                                    Text(
                                        text = stat.description,
                                        style = bodyStyle,
                                        color = MutedSteel
                                    )
                                }
                                Button(
                                    onClick = { onPurchaseUpgrade(stat) },
                                    enabled = !maxed && save.aetherShards >= cost,
                                    shape = CutCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BurnishedGold,
                                        contentColor = ObsidianVoid
                                    ),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(if (maxed) "MAX" else "$cost Shards")
                                }
                            }
                        }
                    }

                    item {
                        HorizontalDivider(color = SlateBorder)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ElementType.entries.forEach { elem ->
                                val active = elem == selectedElement
                                val elemColor = elem.composeColor
                                OutlinedButton(
                                    onClick = { selectedElement = elem },
                                    shape = CutCornerShape(6.dp),
                                    border = BorderStroke(1.dp, elemColor),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (active) elemColor.copy(alpha = 0.22f) else Color.Transparent,
                                        contentColor = elemColor
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text(elem.shortCode, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${selectedElement.displayName} — ${selectedElement.virtue}",
                                style = labelStyle,
                                color = selectedElement.composeColor
                            )
                            Text(
                                text = selectedElement.mechanicSummary,
                                style = bodyStyle,
                                color = MutedSteel
                            )
                        }
                    }

                    items(SpellCatalog.spellsForElement(selectedElement)) { spell ->
                        val requiredMiniBossId = if (selectedElement == ElementType.NEUTRAL) {
                            null
                        } else {
                            EnemyCatalog.requiredMiniBossId(selectedElement)
                        }
                        val locked = spell.tier == SpellTier.STRONG &&
                            requiredMiniBossId != null &&
                            requiredMiniBossId !in save.defeatedBosses
                        val selectedColor = selectedElement.composeColor
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianVoid,
                            border = BorderStroke(
                                1.dp,
                                if (locked) SlateBorder else selectedColor.copy(alpha = 0.45f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (locked) "${spell.tier.label}: Locked (Stage 2)" else "${spell.tier.label}: ${spell.name}",
                                        style = titleStyle,
                                        color = if (locked) MutedSteel else ParchmentInk
                                    )
                                    Text(
                                        text = if (locked) "LOCKED" else "DMG ${spell.baseDamage} · CD ${spell.cooldownSec}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (locked) MutedSteel else selectedColor
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (locked) "Defeat the Stage-2 Mini-Boss in the ${selectedElement.displayName} branch to awaken this Far spell." else spell.description,
                                    style = bodyStyle,
                                    color = MutedSteel
                                )
                            }
                        }
                    }
                }

                MenuTab.SETTINGS -> {
                    item {
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianVoid,
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Sound Effects Volume", style = titleStyle, color = ParchmentInk)
                                    Text(
                                        text = "${(userSettings.sfxVolume * 100f).roundToInt()}%",
                                        style = labelStyle,
                                        color = BurnishedGold
                                    )
                                }
                                Slider(
                                    value = userSettings.sfxVolume,
                                    onValueChange = onUpdateSfxVolume,
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = BurnishedGold,
                                        activeTrackColor = BurnishedGold,
                                        inactiveTrackColor = SlateBorder
                                    ),
                                    modifier = Modifier.testTag("sfx_volume_slider")
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianVoid,
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("HUD & Dialogue Text Size", style = titleStyle, color = ParchmentInk)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HudTextScale.entries.forEach { option ->
                                        val selected = option == userSettings.textScale
                                        OutlinedButton(
                                            onClick = { onUpdateTextScale(option) },
                                            shape = CutCornerShape(6.dp),
                                            border = BorderStroke(1.5.dp, if (selected) BurnishedGold else SlateBorder),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (selected) BurnishedGold.copy(alpha = 0.2f) else Color.Transparent,
                                                contentColor = if (selected) BurnishedGold else ParchmentInk
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("text_scale_${option.name.lowercase()}")
                                        ) {
                                            Text(option.label, style = labelStyle)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianVoid,
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text("Auto-Aim While Moving", style = titleStyle, color = ParchmentInk)
                                    Text(
                                        text = "Target the nearest foe in range even when backing away. Turn off to aim strictly where you move.",
                                        style = bodyStyle,
                                        color = MutedSteel
                                    )
                                }
                                Switch(
                                    checked = userSettings.kitingAutoAim,
                                    onCheckedChange = onUpdateKitingAutoAim,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = ObsidianVoid,
                                        checkedTrackColor = BurnishedGold,
                                        uncheckedThumbColor = MutedSteel,
                                        uncheckedTrackColor = ObsidianElevated,
                                        uncheckedBorderColor = SlateBorder
                                    ),
                                    modifier = Modifier.testTag("kiting_auto_aim_switch")
                                )
                            }
                        }
                    }

                    if (BuildConfig.DEBUG) {
                        item {
                            CombatPadDevSelectorCard(
                                selectedPreset = selectedCombatPadPreset,
                                textScaleFactor = scale,
                                onSelectPreset = onSelectCombatPadPreset
                            )
                        }
                    }

                    item {
                        SupportBillingCard(
                            billingState = billingState,
                            textScaleFactor = scale,
                            onLaunchBillingPurchase = onLaunchBillingPurchase,
                            onRefreshBilling = onRefreshBilling
                        )
                    }

                    item {
                        HorizontalDivider(color = SlateBorder)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onResetCampaign,
                            shape = CutCornerShape(8.dp),
                            border = BorderStroke(1.dp, FireRed.copy(alpha = 0.7f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = FireRed),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("reset_campaign_button")
                        ) {
                            Text("Begin Fresh Campaign", style = labelStyle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CombatPadDevSelectorCard(
    selectedPreset: CombatPadPreset,
    textScaleFactor: Float,
    onSelectPreset: (CombatPadPreset) -> Unit
) {
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (16f * textScaleFactor).sp)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = (13f * textScaleFactor).sp)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * textScaleFactor).sp)

    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid,
        border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("combat_pad_dev_selector")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "DEV: Combat Controls (In-Memory)",
                style = titleStyle,
                color = BurnishedGold
            )
            Text(
                text = "Debug builds only. Switches temporary HUD loadout availability without altering progression, unlocks, cooldowns, or saves.",
                style = bodyStyle,
                color = MutedSteel
            )
            CombatPadPreset.entries.forEach { preset ->
                val selected = preset == selectedPreset
                OutlinedButton(
                    onClick = { onSelectPreset(preset) },
                    shape = CutCornerShape(6.dp),
                    border = BorderStroke(1.5.dp, if (selected) BurnishedGold else SlateBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) BurnishedGold.copy(alpha = 0.2f) else Color.Transparent,
                        contentColor = if (selected) BurnishedGold else ParchmentInk
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("combat_pad_preset_${preset.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(preset.label, style = labelStyle)
                        Text(
                            text = preset.summary,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = if (selected) BurnishedGold else MutedSteel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SigilBadge(
    label: String,
    unlocked: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CutCornerShape(6.dp),
        color = if (unlocked) color.copy(alpha = 0.22f) else ObsidianVoid,
        border = BorderStroke(1.dp, if (unlocked) color else SlateBorder),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (unlocked) color else MutedSteel,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
        )
    }
}

@Composable
private fun SupportBillingCard(
    billingState: BillingUiState,
    textScaleFactor: Float,
    onLaunchBillingPurchase: (String) -> Unit,
    onRefreshBilling: () -> Unit
) {
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontSize = (16f * textScaleFactor).sp)
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = (13.5f * textScaleFactor).sp)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * textScaleFactor).sp)

    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianVoid,
        border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("support_billing_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Part I · Support via Google Play", style = titleStyle, color = BurnishedGold)
                if (billingState.isSupporter) {
                    Text(
                        text = if (billingState.supporterPassOwned) "PASS OWNED" else "${billingState.tipsCount} TIP(S)",
                        style = MaterialTheme.typography.labelSmall,
                        color = EarthGreen
                    )
                }
            }

            Text(
                text = "All of Part I (4 realms + Obsidian Sanctum) is free. Optional tips & the Supporter Pass go through Google Play to back future art and Part II.",
                style = bodyStyle,
                color = ParchmentInk
            )

            if (billingState.offers.isNotEmpty()) {
                billingState.offers.forEach { offer ->
                    val alreadyOwned = !offer.isConsumable && billingState.supporterPassOwned
                    Surface(
                        shape = CutCornerShape(6.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            ) {
                                Text(
                                    text = offer.title.ifBlank { offer.productId },
                                    style = labelStyle,
                                    color = ParchmentInk
                                )
                                if (offer.description.isNotBlank()) {
                                    Text(
                                        text = offer.description,
                                        style = bodyStyle,
                                        color = MutedSteel
                                    )
                                }
                            }
                            Button(
                                onClick = { onLaunchBillingPurchase(offer.productId) },
                                enabled = !alreadyOwned,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BurnishedGold,
                                    contentColor = ObsidianVoid
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("billing_buy_${offer.productId}")
                            ) {
                                Text(if (alreadyOwned) "Owned" else offer.formattedPrice, style = labelStyle)
                            }
                        }
                    }
                }
            } else {
                val statusLine = billingState.lastMessage ?: when (billingState.connectionStatus) {
                    BillingConnectionStatus.CONNECTING -> "Connecting to Google Play Billing..."
                    BillingConnectionStatus.READY -> "No Play Store in-app products found yet."
                    BillingConnectionStatus.UNAVAILABLE -> "Google Play Store billing unavailable on this device."
                }
                Text(text = statusLine, style = bodyStyle, color = MutedSteel)
                Text(
                    text = "Play Console IDs: ${BillingCatalog.ALL_INAPP_IDS.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedSteel.copy(alpha = 0.8f)
                )
                OutlinedButton(
                    onClick = onRefreshBilling,
                    shape = CutCornerShape(6.dp),
                    border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BurnishedGold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("refresh_billing_button")
                ) {
                    Text("Refresh Play Store Catalog", style = labelStyle)
                }
            }
        }
    }
}

@Composable
private fun EpilogueVictoryCard(
    save: CampaignSave,
    billingState: BillingUiState,
    textScaleFactor: Float,
    onLaunchBillingPurchase: (String) -> Unit,
    onRefreshBilling: () -> Unit,
    onContinueExploring: () -> Unit,
    onResetCampaign: () -> Unit
) {
    Surface(
        shape = CutCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(2.dp, BurnishedGold),
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_obsidian_lair),
                    contentDescription = stringResource(R.string.cd_obsidian_lair_artwork),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianSurface)
                            )
                        )
                )
            }
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "PART I COMPLETE",
                    style = MaterialTheme.typography.labelMedium,
                    color = BurnishedGold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.label_campaign_complete),
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = (24f * textScaleFactor).sp),
                    color = BurnishedGold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "With Malakor defeated, the dark mirror ceases to twist stillness into apathy, tide into deceit, passion into ruin, or stone into tyranny. You carried ${save.unlockedSigils.size} of 4 Sigils and discovered ${save.discoveredLore.size} ancient inscriptions.",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = (15.5f * textScaleFactor).sp),
                    color = ParchmentInk
                )
                Spacer(modifier = Modifier.height(14.dp))
                SupportBillingCard(
                    billingState = billingState,
                    textScaleFactor = textScaleFactor,
                    onLaunchBillingPurchase = onLaunchBillingPurchase,
                    onRefreshBilling = onRefreshBilling
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetCampaign,
                        shape = CutCornerShape(8.dp),
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("New Journey")
                    }
                    Button(
                        onClick = onContinueExploring,
                        shape = CutCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BurnishedGold,
                            contentColor = ObsidianVoid
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Explore World")
                    }
                }
            }
        }
    }
}

internal fun resolveCompassDescription(zone: ZoneDefinition): String {
    val customDesc = zone.compassDescription?.trim()?.takeIf { it.isNotEmpty() }
    val region = zone.compassRegion?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        customDesc != null && region != null &&
            !customDesc.startsWith(region, ignoreCase = true) -> "$region · $customDesc"
        customDesc != null -> customDesc
        region != null -> "$region · ${zone.difficultyLabel}"
        else -> "${zone.virtueTheme} · ${zone.difficultyLabel}"
    }
}

internal fun buildOrderedCompassZones(availableZones: List<ZoneDefinition>): List<Pair<String, String>> {
    val regionFirstSeen = LinkedHashMap<String, Int>()
    availableZones.forEachIndexed { index, zone ->
        val region = zone.compassRegion?.trim()?.takeIf { it.isNotEmpty() }
        if (region != null && region !in regionFirstSeen) {
            regionFirstSeen[region] = index
        }
    }
    return availableZones
        .withIndex()
        .sortedWith(
            compareBy<IndexedValue<ZoneDefinition>>(
                { it.value.compassOrder ?: Int.MAX_VALUE },
                {
                    val region = it.value.compassRegion?.trim()?.takeIf { r -> r.isNotEmpty() }
                    if (region != null) regionFirstSeen.getValue(region) else Int.MAX_VALUE
                },
                { it.index }
            )
        )
        .map { (_, zone) -> zone.id to resolveCompassDescription(zone) }
}

@Composable
private fun TrainingEncounterSelectorCard(
    selectedEncounter: TrainingEncounter,
    selectedCharacterLevel: Int,
    selectedAbilityPreset: TrainingAbilityPreset,
    trainingProgression: com.example.game.TrainingProgressionSummary?,
    earthProgression: EarthProgressionSummary?,
    textScaleFactor: Float,
    onSelectEncounter: (TrainingEncounter) -> Unit,
    onSelectCharacterLevel: (Int) -> Unit,
    onSelectAbilityPreset: (TrainingAbilityPreset) -> Unit,
    onAdvanceEarthProgressionToPeon: () -> Unit,
    onSpawnEarthProgressionPracticeTarget: () -> Unit,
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
            modifier = Modifier
                .verticalScroll(rememberScrollState())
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
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = (18f * textScaleFactor).sp
                    ),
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

            // Character Level Presets (computed live via CharacterStatsCalculator; no training/charms/gear)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Character Level (Independent Encounters)",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = (12f * textScaleFactor).sp
                    ),
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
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
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = (12f * textScaleFactor).sp
                                    ),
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
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = (11f * textScaleFactor).sp
                    ),
                    color = ParchmentInk,
                    maxLines = 2,
                    modifier = Modifier.testTag("training_stats_preview")
                )
            }

            // Ability Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Ability Loadout",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = (12f * textScaleFactor).sp
                    ),
                    color = BurnishedGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = preset.shortLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = (11f * textScaleFactor).sp
                                    ),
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
                Text(
                    text = "Opening uses Lv 0 Neutral · Earth Prog uses Lv 2→4 sim.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = (10f * textScaleFactor).sp
                    ),
                    color = MutedSteel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = (14f * textScaleFactor).sp
                                ),
                                color = if (isSelected) BurnishedGold else ParchmentInk
                            )
                            Text(
                                text = encounter.subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = (11f * textScaleFactor).sp
                                ),
                                color = MutedSteel
                            )
                        }
                        if (isSelected) {
                            Text(
                                text = "Active",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (10f * textScaleFactor).sp
                                ),
                                color = BurnishedGold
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("training_progression_summary")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val waveStatus = if (trainingProgression.isComplete) {
                            "Sequence Complete"
                        } else {
                            "Wave ${trainingProgression.waveNumber}/${trainingProgression.totalWaves}"
                        }
                        Text(
                            text = "Opening Progression · $waveStatus",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = (12f * textScaleFactor).sp
                            ),
                            color = BurnishedGold
                        )
                        Text(
                            text = "Char Lv ${trainingProgression.characterLevel} · ${trainingProgression.characterTotalXpWhole} XP  |  Neutral Lv ${trainingProgression.neutralLevel} · ${trainingProgression.neutralTotalXpWhole} XP",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = ParchmentInk
                        )
                        Text(
                            text = "HP ${trainingProgression.currentHp}/${trainingProgression.maxHp} · Def ${trainingProgression.defenseFormatted} · Close ${trainingProgression.closeAttackFormatted} · Far ${trainingProgression.farAttackFormatted}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = ParchmentInk
                        )
                        Text(
                            text = "Training HP ${trainingProgression.hpTraining} · Def ${trainingProgression.defenseTraining} · Close ${trainingProgression.closeTraining} · Far ${trainingProgression.farTraining} (Total ${trainingProgression.totalTrainingPoints})",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = MutedSteel
                        )
                    }
                }
            }

            if (earthProgression != null) {
                Surface(
                    shape = CutCornerShape(8.dp),
                    color = ObsidianVoid.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, EarthGreen.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("earth_progression_summary")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Earth Progression · ${earthProgression.stage.label}",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = (12f * textScaleFactor).sp
                            ),
                            color = EarthGreen,
                            maxLines = 2
                        )
                        val earthLabel = if (earthProgression.earthUnlocked) {
                            "Earth Lv ${earthProgression.earthLevel} · ${earthProgression.earthTotalXpWhole} XP"
                        } else {
                            "Earth Locked"
                        }
                        Text(
                            text = "Char Lv ${earthProgression.characterLevel} · ${earthProgression.characterTotalXpWhole} XP  |  $earthLabel",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = ParchmentInk
                        )
                        Text(
                            text = "HP ${earthProgression.currentHp}/${earthProgression.maxHp} · Def ${earthProgression.defenseFormatted} · Close ${earthProgression.closeAttackFormatted} · Far ${earthProgression.farAttackFormatted}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = ParchmentInk
                        )
                        val abilityNames = if (earthProgression.unlockedEarthAbilities.isEmpty()) {
                            "Neutral Only"
                        } else {
                            earthProgression.unlockedEarthAbilities.joinToString(", ") { it.displayName }
                        }
                        val crystalLabel = if (earthProgression.crystalBonusesApplied) "Crystal +1/+2/+1/+1" else "No Crystal"
                        Text(
                            text = "Abilities: $abilityNames · Def Train ${earthProgression.defenseTrainingPoints} · $crystalLabel",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = (11f * textScaleFactor).sp
                            ),
                            color = MutedSteel
                        )
                        if (earthProgression.stage == EarthProgressionStage.AWAITING_PEON_TRANSITION) {
                            Button(
                                onClick = onAdvanceEarthProgressionToPeon,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EarthGreen,
                                    contentColor = ObsidianVoid
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("earth_progression_advance_peon")
                            ) {
                                Text(
                                    text = "Advance to Lv 4 Well & Fight Peon",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = (12f * textScaleFactor).sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (earthProgression.stage == EarthProgressionStage.COMPLETE) {
                            Button(
                                onClick = onSpawnEarthProgressionPracticeTarget,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EarthGreen,
                                    contentColor = ObsidianVoid
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("earth_progression_practice_target")
                            ) {
                                Text(
                                    text = "Practice Target (Keep Earth Unlocks)",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = (12f * textScaleFactor).sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onCancel,
                border = BorderStroke(1.dp, SlateBorder),
                shape = CutCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("training_encounter_cancel")
            ) {
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = (13f * textScaleFactor).sp
                    ),
                    color = ParchmentInk
                )
            }
        }
    }
}
