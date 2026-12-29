package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CampaignSave
import com.example.game.CombatLoadout
import com.example.game.CombatSlot
import com.example.game.ElementType
import com.example.game.GameWorldFrame
import com.example.game.SpellCatalog
import com.example.game.SpellTier
import com.example.game.Vec2
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.EarthGestureMapping
import com.example.game.combat.NeutralAbility
import com.example.game.combat.NeutralGestureMapping
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CooldownDisabledBorder
import com.example.ui.theme.CooldownDisabledGray
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.EmeraldVital
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.NeutralGrayReadyBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.WaterBlue
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlinx.coroutines.delay

private val PyramidBottomClearance = 54.dp
private const val NEUTRAL_PREVIEW_CONFIRMATION_MS = 550L
internal val TRAINING_BAR_MENU_GAP = 8.dp
internal val TRAINING_BAR_DEFAULT_BOTTOM_CLEARANCE = 180.dp
internal val COMPOSURE_COUNTDOWN_FONT_SIZE = 16.sp
internal val COMPOSURE_COUNTDOWN_OUTLINE_STROKE_PX = 4.5f
internal val COMPOSURE_COUNTDOWN_OVERHANG = 4.dp

private data class ActiveFlickState(
    val element: ElementType,
    val gesture: CombatKeyGesture
) {
    val tier: SpellTier
        get() = gestureToLegacyTier(gesture)
}

private data class ConfirmedNeutralPreview(
    val ability: NeutralAbility,
    val token: Long
)

private fun gestureToLegacyTier(gesture: CombatKeyGesture): SpellTier = when (gesture) {
    CombatKeyGesture.TAP -> SpellTier.MEDIUM
    CombatKeyGesture.FLICK_UP -> SpellTier.STRONG
    CombatKeyGesture.FLICK_DOWN -> SpellTier.FAST
}

private fun neutralGestureDirectionLabel(gesture: CombatKeyGesture): String = when (gesture) {
    CombatKeyGesture.TAP -> "● TAP"
    CombatKeyGesture.FLICK_UP -> "▲ UP"
    CombatKeyGesture.FLICK_DOWN -> "▼ DOWN"
}

@Composable
fun GameHud(
    frame: GameWorldFrame,
    save: CampaignSave,
    textScaleFactor: Float = 1.0f,
    onMoveInput: (Vec2) -> Unit,
    onSelectElement: (ElementType) -> Unit,
    onCastSpell: (ElementType, SpellTier) -> Unit,
    onInteract: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
    combatLoadout: CombatLoadout? = null,
    neutralGesturePreviewEnabled: Boolean = false,
    onNeutralPreviewAbility: (NeutralAbility) -> Unit = {},
    onNeutralAbilityActivate: ((NeutralAbility) -> Boolean)? = null,
    inputEnabled: Boolean = true,
    liveElements: Set<ElementType> = emptySet(),
    onLiveAbilityActivate: ((ElementType, CombatKeyGesture) -> Boolean)? = null
) {
    val effectiveLiveCallback: ((ElementType, CombatKeyGesture) -> Boolean)? = when {
        onLiveAbilityActivate != null -> onLiveAbilityActivate
        onNeutralAbilityActivate != null -> { element, gesture ->
            if (element == ElementType.NEUTRAL) {
                onNeutralAbilityActivate(NeutralGestureMapping.abilityFor(gesture))
            } else {
                false
            }
        }
        else -> null
    }
    val effectiveLiveElements: Set<ElementType> = when {
        !frame.isLiveNeutralCombatActive || effectiveLiveCallback == null -> emptySet()
        liveElements.isNotEmpty() -> liveElements
        neutralGesturePreviewEnabled -> setOf(ElementType.NEUTRAL)
        else -> emptySet()
    }
    val isNeutralLiveCombat = ElementType.NEUTRAL in effectiveLiveElements

    var activeFlick by remember { mutableStateOf<ActiveFlickState?>(null) }
    var confirmedNeutralPreview by remember { mutableStateOf<ConfirmedNeutralPreview?>(null) }
    var confirmedNeutralLive by remember { mutableStateOf<ConfirmedNeutralPreview?>(null) }
    var nextPreviewToken by remember { mutableStateOf(0L) }

    LaunchedEffect(combatLoadout, neutralGesturePreviewEnabled, isNeutralLiveCombat, effectiveLiveElements) {
        activeFlick = null
        confirmedNeutralPreview = null
        confirmedNeutralLive = null
    }
    LaunchedEffect(confirmedNeutralPreview?.token) {
        val current = confirmedNeutralPreview ?: return@LaunchedEffect
        delay(NEUTRAL_PREVIEW_CONFIRMATION_MS)
        if (confirmedNeutralPreview?.token == current.token) {
            confirmedNeutralPreview = null
        }
    }
    LaunchedEffect(confirmedNeutralLive?.token) {
        val current = confirmedNeutralLive ?: return@LaunchedEffect
        delay(NEUTRAL_PREVIEW_CONFIRMATION_MS)
        if (confirmedNeutralLive?.token == current.token) {
            confirmedNeutralLive = null
        }
    }
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val baseLabelLarge = MaterialTheme.typography.labelLarge
    val baseBodyMedium = MaterialTheme.typography.bodyMedium
    val labelSmallScaled = remember(textScaleFactor, baseLabelSmall) {
        baseLabelSmall.copy(fontSize = (11f * textScaleFactor).sp)
    }
    val labelLargeScaled = remember(textScaleFactor, baseLabelLarge) {
        baseLabelLarge.copy(fontSize = (14f * textScaleFactor).sp)
    }
    val bodyScaled = remember(textScaleFactor, baseBodyMedium) {
        baseBodyMedium.copy(fontSize = (14f * textScaleFactor).sp)
    }

    val density = LocalDensity.current
    var measuredHintCenterFromBottomPx by remember { mutableStateOf<Float?>(null) }
    val trainingBarBottomPadding = if (measuredHintCenterFromBottomPx != null) {
        with(density) { measuredHintCenterFromBottomPx!!.toDp() }
    } else {
        TRAINING_BAR_DEFAULT_BOTTOM_CLEARANCE
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (frame.isLiveNeutralCombatActive) {
                val trainingAlpha = resolveVerticalStatusBarAlpha(
                    currentHp = frame.trainingPlayerHp,
                    maxHp = frame.trainingPlayerMaxHp,
                    isInCombat = frame.enemies.any { it.isTrainingEnemy },
                    isActiveTraining = true,
                    isSafeZone = frame.zone.isSafeZone
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxHeight()
                        .padding(bottom = trainingBarBottomPadding)
                        .testTag("training_left_hud_rail")
                ) {
                    HudIconAction(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.cd_menu_button),
                        tint = BurnishedGold,
                        tag = "menu_button",
                        onClick = onOpenMenu
                    )
                    Spacer(modifier = Modifier.height(TRAINING_BAR_MENU_GAP))
                    VerticalStatusBar(
                        currentHp = frame.trainingPlayerHp,
                        maxHp = frame.trainingPlayerMaxHp,
                        xpFraction = frame.characterXpProgress,
                        xpLevelUpEventId = frame.xpLevelUpEventId,
                        tempHp = frame.stoneguardTempHp,
                        showNumericHp = false,
                        alpha = trainingAlpha,
                        textScaleFactor = textScaleFactor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // TOP STATUS BAR
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    if (!frame.isLiveNeutralCombatActive) {
                        // Left: Vitality & Shards (Sigil lights moved cleanly to Havenreach Mirror Portal)
                        Surface(
                            shape = CutCornerShape(8.dp),
                            color = ObsidianSurface.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, SlateBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "HP ${frame.playerHp}/${frame.playerMaxHp}",
                                        style = labelSmallScaled,
                                        color = ParchmentInk
                                    )
                                    if (frame.wardRemainingSec > 0f) {
                                        Text(
                                            text = "WARD",
                                            style = labelSmallScaled,
                                            color = EarthGreen
                                        )
                                    }
                                    if (frame.hasteRemainingSec > 0f) {
                                        Text(
                                            text = "HASTE",
                                            style = labelSmallScaled,
                                            color = WaterBlue
                                        )
                                    }
                                    if (frame.isPlayerInStagnation) {
                                        Text(
                                            text = "STAGNANT",
                                            style = labelSmallScaled,
                                            color = AirYellow
                                        )
                                    }
                                }

                                // Sharp HP Bar
                                Box(
                                    modifier = Modifier
                                        .width(146.dp)
                                        .height(7.dp)
                                        .background(ObsidianVoid)
                                ) {
                                    val hpFrac = (frame.playerHp.toFloat() / frame.playerMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(hpFrac)
                                            .background(if (hpFrac > 0.35f) EmeraldVital else CrimsonDanger)
                                    )
                                }

                                // Shards counter
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = BurnishedGold,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "${save.aetherShards} Shards",
                                        style = labelSmallScaled,
                                        color = BurnishedGold
                                    )
                                }
                            }
                        }
                    }

                    // Right: Zone Plaque (campaign only) + Single Menu Button
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!frame.isLiveNeutralCombatActive) {
                            Surface(
                                shape = CutCornerShape(8.dp),
                                color = ObsidianSurface.copy(alpha = 0.88f),
                                border = BorderStroke(1.dp, frame.zone.particleColorArgb.toComposeColor().copy(alpha = 0.7f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text(
                                        text = frame.zone.title,
                                        style = labelLargeScaled,
                                        color = ParchmentInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${frame.zone.virtueTheme} · ${frame.zone.difficultyLabel}",
                                        style = labelSmallScaled,
                                        color = frame.zone.particleColorArgb.toComposeColor(),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        if (!frame.isLiveNeutralCombatActive) {
                            HudIconAction(
                                icon = Icons.Filled.Menu,
                                contentDescription = stringResource(R.string.cd_menu_button),
                                tint = BurnishedGold,
                                tag = "menu_button",
                                onClick = onOpenMenu
                            )
                        }
                    }
                }

                // Center Zone/Lore Banner
                AnimatedVisibility(
                    visible = frame.activeBanner != null && !frame.isDefeatOverlayActive,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Surface(
                        shape = CutCornerShape(6.dp),
                        color = ObsidianVoid.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = frame.activeBanner ?: "",
                            style = bodyScaled,
                            color = ParchmentInk,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                // Nonblocking Level-Up Notification (stat gains only — no healing amount)
                val showLevelUpNotice = (frame.levelUpNoticeText != null || frame.neutralLevelUpNoticeText != null) &&
                    !frame.isDefeatOverlayActive
                AnimatedVisibility(
                    visible = showLevelUpNotice,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Surface(
                        shape = CutCornerShape(6.dp),
                        color = ObsidianVoid.copy(alpha = 0.90f),
                        border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.85f)),
                        modifier = Modifier.testTag("level_up_notification")
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            val charNotice = frame.levelUpNoticeText
                            if (charNotice != null) {
                                Text(
                                    text = charNotice,
                                    style = labelLargeScaled,
                                    color = BurnishedGold,
                                    modifier = Modifier.testTag("level_up_character_line")
                                )
                            }
                            val neutralNotice = frame.neutralLevelUpNoticeText
                            if (neutralNotice != null) {
                                Text(
                                    text = neutralNotice,
                                    style = labelSmallScaled,
                                    color = ParchmentInk,
                                    modifier = Modifier.testTag("level_up_neutral_line")
                                )
                            }
                        }
                    }
                }
            }

            // CONTEXTUAL INTERACT BUTTON (Bottom-Center, clear of Joystick & Compass)
            val nearby = frame.nearbyInteractable
            if (nearby != null && !frame.isDefeatOverlayActive) {
                Button(
                    onClick = onInteract,
                    shape = CutCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = nearby.accentColorArgb.toComposeColor(),
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 188.dp)
                        .height(48.dp)
                        .testTag("interact_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.TouchApp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = nearby.label,
                        style = labelLargeScaled
                    )
                }
            }

            // BOTTOM CONTROLS: Left Responsive Joystick + Right Japanese Flick Spell Compass
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                VirtualJoystick(
                    accentColor = frame.selectedElement.composeColor,
                    onVectorChanged = onMoveInput,
                    inputEnabled = inputEnabled && !frame.isDefeatOverlayActive,
                    modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
                )

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = if (combatLoadout != null) {
                        Modifier.padding(bottom = PyramidBottomClearance)
                    } else {
                        Modifier
                    }
                ) {
                    val flick = activeFlick?.takeIf {
                        combatLoadout == null || combatLoadout.isEquipped(it.element)
                    }
                    val activeConfirmedPreview = if (neutralGesturePreviewEnabled && !isNeutralLiveCombat) confirmedNeutralPreview else null
                    val activeConfirmedLive = if (isNeutralLiveCombat) confirmedNeutralLive else null
                    if (flick != null && neutralGesturePreviewEnabled && flick.element == ElementType.NEUTRAL) {
                        val ability = NeutralGestureMapping.abilityFor(flick.gesture)
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = ObsidianVoid.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, NeutralGrayReadyBorder),
                            modifier = Modifier.testTag("neutral_preview_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = neutralGestureDirectionLabel(flick.gesture),
                                    style = labelSmallScaled,
                                    color = NeutralGrayReadyBorder,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = ability.displayName,
                                    style = labelSmallScaled,
                                    color = ParchmentInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (flick != null && flick.element == ElementType.EARTH && ElementType.EARTH in effectiveLiveElements) {
                        val ability = EarthGestureMapping.abilityFor(flick.gesture)
                        val unlocked = ability in frame.unlockedEarthAbilities
                        val cdRem = frame.elementCooldowns[ElementType.EARTH] ?: 0f
                        val borderTint = if (unlocked) EarthGreen else CooldownDisabledBorder
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = ObsidianVoid.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, borderTint),
                            modifier = Modifier.testTag("earth_live_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = neutralGestureDirectionLabel(flick.gesture),
                                    style = labelSmallScaled,
                                    color = if (unlocked) EarthGreen else MutedSteel,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        !unlocked -> "${ability.displayName} (Locked)"
                                        cdRem > 0f -> "${ability.displayName} (${String.format(Locale.US, "%.1fs", cdRem)})"
                                        else -> ability.displayName
                                    },
                                    style = labelSmallScaled,
                                    color = if (unlocked) ParchmentInk else MutedSteel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (flick != null) {
                        val spec = SpellCatalog.get(flick.element, flick.tier)
                        val cdRem = frame.elementCooldowns[flick.element] ?: 0f
                        val strongLocked = flick.tier == SpellTier.STRONG && flick.element !in frame.unlockedStrongElements
                        val tierArrow = flick.tier.shortLabel
                        val borderTint = if (strongLocked) {
                            CooldownDisabledBorder
                        } else if (flick.element == ElementType.NEUTRAL) {
                            NeutralGrayReadyBorder
                        } else {
                            flick.element.composeColor
                        }
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = ObsidianVoid.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, borderTint)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "$tierArrow ${flick.tier.label.uppercase(Locale.US)}",
                                    style = labelSmallScaled,
                                    color = if (strongLocked) MutedSteel else borderTint,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        strongLocked -> "Locked (Beat Stage 2)"
                                        cdRem > 0f -> "${spec.name} (${String.format(Locale.US, "%.1fs", cdRem)})"
                                        flick.element == ElementType.NEUTRAL -> "${spec.name} · Rk ${frame.neutralEvolutionRank}"
                                        else -> spec.name
                                    },
                                    style = labelSmallScaled,
                                    color = if (strongLocked) MutedSteel else ParchmentInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (activeConfirmedLive != null) {
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = ObsidianVoid.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, NeutralGrayReadyBorder),
                            modifier = Modifier.testTag("neutral_live_confirmation")
                        ) {
                            Text(
                                text = "✓ ${activeConfirmedLive.ability.displayName}",
                                style = labelSmallScaled,
                                color = ParchmentInk,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    } else if (activeConfirmedPreview != null) {
                        Surface(
                            shape = CutCornerShape(6.dp),
                            color = ObsidianVoid.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, BurnishedGold),
                            modifier = Modifier.testTag("neutral_preview_confirmation")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "✓ ${activeConfirmedPreview.ability.displayName}",
                                    style = labelSmallScaled,
                                    color = BurnishedGold,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = "Preview",
                                    style = labelSmallScaled,
                                    color = MutedSteel,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = CutCornerShape(4.dp),
                            color = ObsidianSurface.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    val padAboveNavPx = with(density) {
                                        (PyramidBottomClearance + 109.dp + 6.dp).toPx()
                                    }
                                    val halfHintPx = coords.size.height / 2f
                                    measuredHintCenterFromBottomPx = padAboveNavPx + halfHintPx
                                }
                                .then(
                                    if (neutralGesturePreviewEnabled) {
                                        Modifier.testTag("neutral_preview_hint")
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Text(
                                text = if (neutralGesturePreviewEnabled) {
                                    "TAP Strike · ▲ Slingshot · ▼ Composure"
                                } else {
                                    "TAP MID · ▲ FAR · ▼ CLOSE"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (9f * textScaleFactor).sp
                                ),
                                color = MutedSteel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (combatLoadout != null) {
                        PyramidSpellPad(
                            loadout = combatLoadout,
                            frame = frame,
                            activeFlick = activeFlick,
                            textScaleFactor = textScaleFactor,
                            onFlickChanged = { next ->
                                activeFlick = next
                                if (next != null) {
                                    confirmedNeutralPreview = null
                                    confirmedNeutralLive = null
                                    if (!neutralGesturePreviewEnabled) {
                                        onSelectElement(next.element)
                                    }
                                }
                            },
                            onCastSpell = onCastSpell,
                            neutralGesturePreviewEnabled = neutralGesturePreviewEnabled && !isNeutralLiveCombat,
                            isNeutralLiveCombat = isNeutralLiveCombat,
                            onNeutralPreviewRelease = { ability ->
                                val token = nextPreviewToken + 1L
                                nextPreviewToken = token
                                confirmedNeutralPreview = ConfirmedNeutralPreview(ability, token)
                                onNeutralPreviewAbility(ability)
                            },
                            onNeutralLiveRelease = { ability ->
                                val gesture = when (ability) {
                                    NeutralAbility.STRIKE -> CombatKeyGesture.TAP
                                    NeutralAbility.SLINGSHOT -> CombatKeyGesture.FLICK_UP
                                    NeutralAbility.COMPOSURE -> CombatKeyGesture.FLICK_DOWN
                                }
                                val activated = effectiveLiveCallback?.invoke(ElementType.NEUTRAL, gesture) == true
                                if (activated) {
                                    val token = nextPreviewToken + 1L
                                    nextPreviewToken = token
                                    confirmedNeutralLive = ConfirmedNeutralPreview(ability, token)
                                }
                                activated
                            },
                            liveElements = effectiveLiveElements,
                            onLiveAbilityRelease = { element, gesture ->
                                val activated = effectiveLiveCallback?.invoke(element, gesture) == true
                                if (activated && element == ElementType.NEUTRAL) {
                                    val ability = NeutralGestureMapping.abilityFor(gesture)
                                    val token = nextPreviewToken + 1L
                                    nextPreviewToken = token
                                    confirmedNeutralLive = ConfirmedNeutralPreview(ability, token)
                                }
                                activated
                            }
                        )
                    } else {
                        CompassSpellPad(
                            frame = frame,
                            activeFlick = activeFlick,
                            textScaleFactor = textScaleFactor,
                            onFlickChanged = { next ->
                                activeFlick = next
                                if (next != null) {
                                    onSelectElement(next.element)
                                }
                            },
                            onCastSpell = onCastSpell
                        )
                    }
                }
            }
        }

        // FULL-SCREEN DEFEAT OVERLAY (holds ~1.5s before Havenreach revival)
        AnimatedVisibility(
            visible = frame.isDefeatOverlayActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianVoid.copy(alpha = 0.90f))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                        }
                    }
                    .testTag("defeat_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CutCornerShape(14.dp),
                    color = ObsidianSurface.copy(alpha = 0.95f),
                    border = BorderStroke(2.dp, CrimsonDanger),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "DEFEATED",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = (28f * textScaleFactor).sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = CrimsonDanger,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Your flame falters in the dark. Returning to Havenreach Hearth...",
                            style = bodyScaled,
                            color = ParchmentInk,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompassSpellPad(
    frame: GameWorldFrame,
    activeFlick: ActiveFlickState?,
    textScaleFactor: Float,
    onFlickChanged: (ActiveFlickState?) -> Unit,
    onCastSpell: (ElementType, SpellTier) -> Unit
) {
    val keyWidth = 56.dp
    val keyHeight = 52.dp
    val gap = 5.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        // NORTH = AIR (Yellow)
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
            CompassElementKey(
                element = ElementType.AIR,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
        }

        // WEST = FIRE (Red) | CENTER = NEUTRAL (Gray) | EAST = WATER (Blue)
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompassElementKey(
                element = ElementType.FIRE,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            CompassElementKey(
                element = ElementType.NEUTRAL,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            CompassElementKey(
                element = ElementType.WATER,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
        }

        // SOUTH = EARTH (Green)
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
            CompassElementKey(
                element = ElementType.EARTH,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
        }
    }
}

@Composable
private fun PyramidSpellPad(
    loadout: CombatLoadout,
    frame: GameWorldFrame,
    activeFlick: ActiveFlickState?,
    textScaleFactor: Float,
    onFlickChanged: (ActiveFlickState?) -> Unit,
    onCastSpell: (ElementType, SpellTier) -> Unit,
    neutralGesturePreviewEnabled: Boolean = false,
    isNeutralLiveCombat: Boolean = false,
    onNeutralPreviewRelease: (NeutralAbility) -> Unit = {},
    onNeutralLiveRelease: (NeutralAbility) -> Boolean = { false },
    liveElements: Set<ElementType> = emptySet(),
    onLiveAbilityRelease: (ElementType, CombatKeyGesture) -> Boolean = { _, _ -> false }
) {
    val keyWidth = 56.dp
    val keyHeight = 52.dp
    val gap = 5.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gap),
        modifier = Modifier.testTag("pyramid_spell_pad")
    ) {
        // Row 1: _ | TOP | _
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
            PyramidSlotCell(
                slot = CombatSlot.TOP,
                loadout = loadout,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                neutralGesturePreviewEnabled = neutralGesturePreviewEnabled,
                isNeutralLiveCombat = isNeutralLiveCombat,
                onNeutralPreviewRelease = onNeutralPreviewRelease,
                onNeutralLiveRelease = onNeutralLiveRelease,
                liveElements = liveElements,
                onLiveAbilityRelease = onLiveAbilityRelease,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            Spacer(modifier = Modifier.size(keyWidth, keyHeight))
        }

        // Row 2 (aligned with legacy bottom edge): LEFT | CENTER | RIGHT
        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PyramidSlotCell(
                slot = CombatSlot.LEFT,
                loadout = loadout,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                neutralGesturePreviewEnabled = neutralGesturePreviewEnabled,
                isNeutralLiveCombat = isNeutralLiveCombat,
                onNeutralPreviewRelease = onNeutralPreviewRelease,
                onNeutralLiveRelease = onNeutralLiveRelease,
                liveElements = liveElements,
                onLiveAbilityRelease = onLiveAbilityRelease,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            PyramidSlotCell(
                slot = CombatSlot.CENTER,
                loadout = loadout,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                neutralGesturePreviewEnabled = neutralGesturePreviewEnabled,
                isNeutralLiveCombat = isNeutralLiveCombat,
                onNeutralPreviewRelease = onNeutralPreviewRelease,
                onNeutralLiveRelease = onNeutralLiveRelease,
                liveElements = liveElements,
                onLiveAbilityRelease = onLiveAbilityRelease,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
            PyramidSlotCell(
                slot = CombatSlot.RIGHT,
                loadout = loadout,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                neutralGesturePreviewEnabled = neutralGesturePreviewEnabled,
                isNeutralLiveCombat = isNeutralLiveCombat,
                onNeutralPreviewRelease = onNeutralPreviewRelease,
                onNeutralLiveRelease = onNeutralLiveRelease,
                liveElements = liveElements,
                onLiveAbilityRelease = onLiveAbilityRelease,
                modifier = Modifier.size(keyWidth, keyHeight)
            )
        }
    }
}

@Composable
private fun PyramidSlotCell(
    slot: CombatSlot,
    loadout: CombatLoadout,
    frame: GameWorldFrame,
    activeFlick: ActiveFlickState?,
    textScaleFactor: Float,
    onFlickChanged: (ActiveFlickState?) -> Unit,
    onCastSpell: (ElementType, SpellTier) -> Unit,
    modifier: Modifier = Modifier,
    neutralGesturePreviewEnabled: Boolean = false,
    isNeutralLiveCombat: Boolean = false,
    onNeutralPreviewRelease: (NeutralAbility) -> Unit = {},
    onNeutralLiveRelease: (NeutralAbility) -> Boolean = { false },
    liveElements: Set<ElementType> = emptySet(),
    onLiveAbilityRelease: (ElementType, CombatKeyGesture) -> Boolean = { _, _ -> false }
) {
    val element = if (loadout.isSlotUnlocked(slot)) loadout.equippedIn(slot) else null
    if (element == null) {
        Spacer(modifier = modifier.testTag("combat_slot_${slot.name}_empty"))
    } else {
        Box(modifier = modifier.testTag("combat_slot_${slot.name}")) {
            val isElementLive = element in liveElements
            val isNeutralKey = element == ElementType.NEUTRAL && (neutralGesturePreviewEnabled || isNeutralLiveCombat || isElementLive)
            CompassElementKey(
                element = element,
                frame = frame,
                activeFlick = activeFlick,
                textScaleFactor = textScaleFactor,
                onFlickChanged = onFlickChanged,
                onCastSpell = onCastSpell,
                modifier = Modifier.fillMaxSize(),
                gestureKey = slot to element,
                isNeutralPreview = isNeutralKey && !isNeutralLiveCombat && !isElementLive,
                isNeutralLive = isElementLive && element == ElementType.NEUTRAL,
                isLiveAbility = isElementLive,
                onNeutralPreviewRelease = onNeutralPreviewRelease,
                onNeutralLiveRelease = onNeutralLiveRelease,
                onLiveAbilityRelease = onLiveAbilityRelease
            )
            val composureBadge = if (isNeutralKey) {
                formatComposureBadgeSeconds(frame.composureRemainingSec)
            } else {
                null
            }
            val stoneguardBadge = if (isElementLive && element == ElementType.EARTH && frame.stoneguardTempHp > 0) {
                formatComposureBadgeSeconds(frame.stoneguardRemainingSec)
            } else {
                null
            }
            val activeBadgeText = composureBadge ?: stoneguardBadge
            val activeBadgeTag = if (composureBadge != null) "composure_indicator" else "stoneguard_indicator"
            if (activeBadgeText != null) {
                ActiveBuffCountdownBadge(
                    badgeText = activeBadgeText,
                    tag = activeBadgeTag,
                    textScaleFactor = textScaleFactor,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = COMPOSURE_COUNTDOWN_OVERHANG, y = COMPOSURE_COUNTDOWN_OVERHANG)
                )
            }
        }
    }
}

@Composable
private fun ActiveBuffCountdownBadge(
    badgeText: String,
    tag: String,
    textScaleFactor: Float,
    modifier: Modifier = Modifier
) {
    val baseCountdownStyle = MaterialTheme.typography.labelLarge.copy(
        fontSize = (COMPOSURE_COUNTDOWN_FONT_SIZE.value * textScaleFactor).sp,
        lineHeight = (COMPOSURE_COUNTDOWN_FONT_SIZE.value * textScaleFactor).sp,
        fontWeight = FontWeight.Bold
    )
    Box(modifier = modifier.testTag(tag)) {
        Text(
            text = badgeText,
            style = baseCountdownStyle.copy(
                color = Color.Black,
                drawStyle = Stroke(
                    width = COMPOSURE_COUNTDOWN_OUTLINE_STROKE_PX,
                    join = StrokeJoin.Round
                )
            ),
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {}
        )
        Text(
            text = badgeText,
            style = baseCountdownStyle.copy(color = BurnishedGold),
            maxLines = 1
        )
    }
}

internal fun formatComposureBadgeSeconds(remainingSec: Float): String? {
    if (remainingSec <= 0f) return null
    return ceil(remainingSec.toDouble()).toInt().coerceAtLeast(1).toString()
}

@Composable
private fun CompassElementKey(
    element: ElementType,
    frame: GameWorldFrame,
    activeFlick: ActiveFlickState?,
    textScaleFactor: Float,
    onFlickChanged: (ActiveFlickState?) -> Unit,
    onCastSpell: (ElementType, SpellTier) -> Unit,
    modifier: Modifier = Modifier,
    gestureKey: Any = element,
    isNeutralPreview: Boolean = false,
    isNeutralLive: Boolean = false,
    isLiveAbility: Boolean = false,
    onNeutralPreviewRelease: (NeutralAbility) -> Unit = {},
    onNeutralLiveRelease: (NeutralAbility) -> Boolean = { false },
    onLiveAbilityRelease: (ElementType, CombatKeyGesture) -> Boolean = { _, _ -> false }
) {
    val remainingCd = frame.elementCooldowns[element] ?: 0f
    val totalCd = (frame.elementCooldownMax[element] ?: 1f).coerceAtLeast(0.01f)
    val isCoolingDown = remainingCd > 0f
    val isUsable = !isCoolingDown
    val isActiveKey = activeFlick?.element == element
    val strongUnlocked = element in frame.unlockedStrongElements

    val fillFraction = if (isCoolingDown) {
        (1f - (remainingCd / totalCd)).coerceIn(0f, 1f)
    } else {
        1f
    }

    val readyBorderColor = if (element == ElementType.NEUTRAL) {
        NeutralGrayReadyBorder
    } else {
        element.composeColor
    }
    val borderColor = when {
        isActiveKey && (isUsable || isNeutralPreview) -> ParchmentInk
        isUsable -> readyBorderColor
        else -> CooldownDisabledBorder
    }

    val thresholdPx = with(LocalDensity.current) { 22.dp.toPx() }
    val currentUsable by rememberUpdatedState(isUsable)
    val currentStrongUnlocked by rememberUpdatedState(strongUnlocked)
    val currentOnCast by rememberUpdatedState(onCastSpell)
    val currentOnFlickChanged by rememberUpdatedState(onFlickChanged)
    val currentIsNeutralPreview by rememberUpdatedState(isNeutralPreview)
    val currentIsNeutralLive by rememberUpdatedState(isNeutralLive)
    val currentIsLiveAbility by rememberUpdatedState(isLiveAbility)
    val currentOnNeutralPreviewRelease by rememberUpdatedState(onNeutralPreviewRelease)
    val currentOnNeutralLiveRelease by rememberUpdatedState(onNeutralLiveRelease)
    val currentOnLiveAbilityRelease by rememberUpdatedState(onLiveAbilityRelease)
    val currentEffectiveLiveElements by rememberUpdatedState(frame.effectiveLiveElements)
    val currentUnlockedEarthAbilities by rememberUpdatedState(frame.unlockedEarthAbilities)

    val shape = CutCornerShape(9.dp)
    Surface(
        shape = shape,
        color = CooldownDisabledGray,
        border = BorderStroke(width = if (isUsable || isActiveKey) 2.dp else 1.5.dp, color = borderColor),
        modifier = modifier
            .clip(shape)
            .testTag("element_flick_${element.name}")
            .pointerInput(gestureKey, isNeutralPreview, isNeutralLive, isLiveAbility) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startY = down.position.y
                    var resolvedGesture = CombatKeyGesture.TAP
                    var released = false
                    try {
                        currentOnFlickChanged(ActiveFlickState(element, resolvedGesture))
                        while (!released) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dy = change.position.y - startY
                            val nextGesture = when {
                                dy <= -thresholdPx -> CombatKeyGesture.FLICK_UP
                                dy >= thresholdPx -> CombatKeyGesture.FLICK_DOWN
                                else -> CombatKeyGesture.TAP
                            }
                            if (nextGesture != resolvedGesture) {
                                resolvedGesture = nextGesture
                                currentOnFlickChanged(ActiveFlickState(element, resolvedGesture))
                            }
                            if (!change.pressed) {
                                if (!change.isConsumed) {
                                    released = true
                                    change.consume()
                                } else {
                                    break
                                }
                            } else if (abs(dy) > 4f) {
                                change.consume()
                            }
                        }
                    } finally {
                        currentOnFlickChanged(null)
                    }

                    if (released) {
                        if (currentIsLiveAbility) {
                            val earthLockedByFrame = element == ElementType.EARTH &&
                                ElementType.EARTH in currentEffectiveLiveElements &&
                                EarthGestureMapping.abilityFor(resolvedGesture) !in currentUnlockedEarthAbilities
                            if (currentUsable && !earthLockedByFrame) {
                                currentOnLiveAbilityRelease(element, resolvedGesture)
                            }
                        } else if (currentIsNeutralLive) {
                            if (currentUsable) {
                                val ability = NeutralGestureMapping.abilityFor(resolvedGesture)
                                currentOnNeutralLiveRelease(ability)
                            }
                        } else if (currentIsNeutralPreview) {
                            val ability = NeutralGestureMapping.abilityFor(resolvedGesture)
                            currentOnNeutralPreviewRelease(ability)
                        } else if (currentUsable) {
                            val resolvedTier = gestureToLegacyTier(resolvedGesture)
                            if (resolvedTier != SpellTier.STRONG || currentStrongUnlocked) {
                                currentOnCast(element, resolvedTier)
                            }
                        }
                    }
                }
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (fillFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(fillFraction)
                        .background(element.composeColor)
                )
            }

            val iconTint = when {
                isUsable -> ObsidianVoid
                fillFraction >= 0.6f -> ObsidianVoid.copy(alpha = 0.85f)
                else -> MutedSteel
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 3.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = elementIcon(element),
                    contentDescription = "${element.displayName} spell compass key",
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(1.dp))
                val activeGesture = activeFlick?.takeIf { it.element == element }?.gesture
                if (isCoolingDown && !(isNeutralPreview && activeGesture != null)) {
                    Surface(
                        shape = CutCornerShape(3.dp),
                        color = ObsidianVoid.copy(alpha = 0.72f)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f", remainingCd),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = (9f * textScaleFactor).sp),
                            color = ParchmentInk,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                } else {
                    Text(
                        text = if (activeGesture != null) {
                            if (isNeutralPreview || isNeutralLive) {
                                NeutralGestureMapping.abilityFor(activeGesture).shortPreviewLabel
                            } else if (isLiveAbility && element == ElementType.EARTH) {
                                val earthAbility = EarthGestureMapping.abilityFor(activeGesture)
                                if (earthAbility in frame.unlockedEarthAbilities) {
                                    earthAbility.shortPreviewLabel
                                } else {
                                    "LOCK"
                                }
                            } else {
                                when (gestureToLegacyTier(activeGesture)) {
                                    SpellTier.STRONG -> if (strongUnlocked) "▲ FAR" else "▲ LOCK"
                                    SpellTier.MEDIUM -> "● MID"
                                    SpellTier.FAST -> "▼ CLS"
                                }
                            }
                        } else {
                            element.shortCode
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = (9f * textScaleFactor).sp),
                        color = iconTint,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun elementIcon(element: ElementType): ImageVector = when (element) {
    ElementType.AIR -> Icons.Filled.Air
    ElementType.FIRE -> Icons.Filled.LocalFireDepartment
    ElementType.WATER -> Icons.Filled.WaterDrop
    ElementType.EARTH -> Icons.Filled.Terrain
    ElementType.NEUTRAL -> Icons.Filled.Adjust
}

@Composable
private fun HudIconAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CutCornerShape(6.dp),
        color = ObsidianSurface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .testTag(tag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun VirtualJoystick(
    accentColor: Color,
    onVectorChanged: (Vec2) -> Unit,
    modifier: Modifier = Modifier,
    inputEnabled: Boolean = true
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    val currentOnVectorChanged by rememberUpdatedState(onVectorChanged)
    val currentInputEnabled by rememberUpdatedState(inputEnabled)

    LaunchedEffect(inputEnabled) {
        if (!inputEnabled) {
            knobOffset = Offset.Zero
            currentOnVectorChanged(Vec2.Zero)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            knobOffset = Offset.Zero
            currentOnVectorChanged(Vec2.Zero)
        }
    }

    Box(
        modifier = modifier
            .size(128.dp)
            .testTag("virtual_joystick")
            .pointerInput(Unit) {
                var activePointerId: PointerId? = null

                fun resetJoystick() {
                    activePointerId = null
                    knobOffset = Offset.Zero
                    currentOnVectorChanged(Vec2.Zero)
                }

                fun applyPointerPos(pos: Offset) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadiusPx = (size.width * 0.40f).coerceAtLeast(24f)
                    val delta = pos - center
                    val dist = hypot(delta.x, delta.y)
                    val clamped = if (dist > maxRadiusPx) delta * (maxRadiusPx / dist) else delta
                    knobOffset = clamped

                    val rawNorm = (dist / maxRadiusPx).coerceIn(0f, 1f)
                    if (rawNorm < 0.12f || dist < 1f) {
                        currentOnVectorChanged(Vec2.Zero)
                    } else {
                        val scaledMag = ((rawNorm - 0.12f) / 0.58f).coerceIn(0f, 1f)
                        currentOnVectorChanged(
                            Vec2((delta.x / dist) * scaledMag, (delta.y / dist) * scaledMag)
                        )
                    }
                }

                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Main)
                            if (!currentInputEnabled) {
                                if (activePointerId != null) {
                                    resetJoystick()
                                }
                                continue
                            }

                            val currentId = activePointerId
                            if (currentId != null) {
                                val current = event.changes.firstOrNull { it.id == currentId }
                                if (current == null || !current.pressed) {
                                    if (current != null && !current.isConsumed) {
                                        current.consume()
                                    }
                                    resetJoystick()
                                    // Immediately fall through without awaitAllPointersUp so
                                    // a back-to-back touch in the same frame reacquires at once.
                                } else if (current.isConsumed) {
                                    resetJoystick()
                                } else {
                                    current.consume()
                                    applyPointerPos(current.position)
                                    continue
                                }
                            }

                            val newDown = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                            if (newDown != null) {
                                activePointerId = newDown.id
                                newDown.consume()
                                applyPointerPos(newDown.position)
                            }
                        }
                    }
                } finally {
                    resetJoystick()
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension * 0.44f

            drawCircle(
                color = ObsidianSurface.copy(alpha = 0.65f),
                radius = outerR,
                center = center
            )
            drawCircle(
                color = SlateBorder.copy(alpha = 0.85f),
                radius = outerR,
                center = center,
                style = Stroke(width = 2.5f)
            )

            val nubCenter = center + knobOffset * 0.72f
            val nubR = 20f
            val nubPath = Path().apply {
                moveTo(nubCenter.x, nubCenter.y - nubR)
                lineTo(nubCenter.x + nubR, nubCenter.y)
                lineTo(nubCenter.x, nubCenter.y + nubR)
                lineTo(nubCenter.x - nubR, nubCenter.y)
                close()
            }
            drawPath(path = nubPath, color = ObsidianElevated)
            drawPath(path = nubPath, color = accentColor, style = Stroke(width = 2.5f))
        }
    }
}
