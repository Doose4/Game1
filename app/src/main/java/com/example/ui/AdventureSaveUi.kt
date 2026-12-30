package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.adventure.AdventureOverwriteSummary
import com.example.game.adventure.OverwriteConfirmationStep
import com.example.game.adventure.SaveIndicatorState
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.ParchmentInk
import com.example.ui.theme.SlateBorder

/**
 * Compact upper-right save indicator:
 * - Animated gold diamond while actively saving.
 * - Brief nonblocking completion feedback when saved.
 * - Hidden when idle or failed (failures use [SaveFailureRecoveryBanner]).
 */
@Composable
fun SaveIndicatorBadge(
    state: SaveIndicatorState,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 12.dp, end = 14.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        if (state == SaveIndicatorState.SAVING) {
            val transition = rememberInfiniteTransition(label = "save_diamond")
            val rotationDeg by transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "save_diamond_rotation"
            )
            val pulseAlpha by transition.animateFloat(
                initialValue = 0.55f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 600, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "save_diamond_alpha"
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .background(ObsidianVoid.copy(alpha = 0.72f), CutCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .semantics { contentDescription = "Saving adventure" }
                    .testTag("save_indicator_diamond")
            ) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension * 0.42f
                    val diamond = Path().apply {
                        moveTo(cx, cy - r)
                        lineTo(cx + r, cy)
                        lineTo(cx, cy + r)
                        lineTo(cx - r, cy)
                        close()
                    }
                    withTransform({ rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) }) {
                        drawPath(diamond, color = BurnishedGold.copy(alpha = pulseAlpha))
                        drawPath(
                            diamond,
                            color = ParchmentInk.copy(alpha = 0.65f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = state == SaveIndicatorState.SAVED_BRIEF,
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(260))
        ) {
            Surface(
                shape = CutCornerShape(6.dp),
                color = ObsidianSurface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, EarthGreen.copy(alpha = 0.8f)),
                modifier = Modifier.testTag("save_indicator_saved")
            ) {
                Text(
                    text = "Saved",
                    style = MaterialTheme.typography.labelSmall,
                    color = EarthGreen,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Persistent nonblocking warning banner displayed when a save fails.
 * Retains the prior valid save and offers a single controlled Retry action.
 */
@Composable
fun SaveFailureRecoveryBanner(
    message: String,
    onRetry: () -> Unit,
    textScaleFactor: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CutCornerShape(8.dp),
        color = ObsidianSurface.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, CrimsonDanger),
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .testTag("save_failure_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Save Failed · Prior save preserved",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = (12.5f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = CrimsonDanger,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = (11.5f * textScaleFactor).sp
                    ),
                    color = ParchmentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onRetry,
                shape = CutCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BurnishedGold,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_retry_button")
            ) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = (13f * textScaleFactor).sp
                    )
                )
            }
        }
    }
}

/**
 * Fullscreen pause overlay requiring explicit Resume after returning from app suspension.
 * Underlying modals remain intact; Android Back does not silently unpause.
 */
@Composable
fun ExplicitResumeOverlay(
    onResume: () -> Unit,
    textScaleFactor: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = true) { /* Require explicit Resume button */ }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.84f))
            .testTag("explicit_resume_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Paused",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = (22f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = BurnishedGold
                )
                Text(
                    text = "Adventure suspended while away. Tap Resume to continue safely.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (13.5f * textScaleFactor).sp
                    ),
                    color = ParchmentInk,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onResume,
                    shape = CutCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BurnishedGold,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("explicit_resume_button")
                ) {
                    Text(
                        text = "Resume",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = (14.5f * textScaleFactor).sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

/**
 * Two-step New Adventure overwrite confirmation dialog.
 * - Step 1 shows hero, level, location, playtime, and crystal count with deletion warning.
 * - Step 2 explicitly warns of permanent irreversible loss and asks for final confirmation.
 * Cancel and Android Back never delete progress.
 */
@Composable
fun OverwriteConfirmationDialog(
    step: OverwriteConfirmationStep,
    summary: AdventureOverwriteSummary?,
    onAdvanceToFinal: () -> Unit,
    onConfirmFinalReplace: () -> Unit,
    onCancel: () -> Unit,
    textScaleFactor: Float = 1.0f
) {
    if (step == OverwriteConfirmationStep.NONE) return

    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.82f))
            .padding(20.dp)
            .testTag(
                if (step == OverwriteConfirmationStep.STEP_1_SUMMARY) {
                    "overwrite_confirm_step_1"
                } else {
                    "overwrite_confirm_step_2"
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(
                width = 1.5.dp,
                color = if (step == OverwriteConfirmationStep.STEP_2_FINAL) CrimsonDanger else BurnishedGold
            ),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (step == OverwriteConfirmationStep.STEP_1_SUMMARY && summary != null) {
                    Text(
                        text = "Replace Existing Adventure?",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = (19f * textScaleFactor).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = BurnishedGold
                    )
                    Text(
                        text = "Starting a New Adventure will delete this saved progress:",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = (13.5f * textScaleFactor).sp
                        ),
                        color = ParchmentInk
                    )
                    Surface(
                        shape = CutCornerShape(8.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SummaryLine("Hero", summary.heroName, textScaleFactor)
                            SummaryLine("Level", "Lv ${summary.characterLevel}", textScaleFactor)
                            SummaryLine("Location", summary.locationLabel, textScaleFactor)
                            SummaryLine("Playtime", summary.activePlaytimeFormatted, textScaleFactor)
                            SummaryLine("Crystals", "${summary.crystalCount}", textScaleFactor)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = CutCornerShape(8.dp),
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("overwrite_cancel_button")
                        ) {
                            Text("Cancel", color = ParchmentInk)
                        }
                        Button(
                            onClick = onAdvanceToFinal,
                            shape = CutCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BurnishedGold,
                                contentColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("overwrite_step1_continue_button")
                        ) {
                            Text("Continue")
                        }
                    }
                } else {
                    Text(
                        text = "Permanent Irreversible Loss",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = (19f * textScaleFactor).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = CrimsonDanger
                    )
                    Text(
                        text = "This action permanently deletes your existing local adventure and cannot be undone. Are you completely sure you want to replace it?",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = (13.5f * textScaleFactor).sp
                        ),
                        color = ParchmentInk
                    )
                    HorizontalDivider(color = SlateBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = CutCornerShape(8.dp),
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("overwrite_final_cancel_button")
                        ) {
                            Text("Cancel", color = ParchmentInk)
                        }
                        Button(
                            onClick = onConfirmFinalReplace,
                            shape = CutCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FireRed,
                                contentColor = ParchmentInk
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("overwrite_final_confirm_button")
                        ) {
                            Text("Delete & Replace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String, textScaleFactor: Float) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = (12.5f * textScaleFactor).sp),
            color = MutedSteel
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = (13f * textScaleFactor).sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = ParchmentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Warning dialog shown when quitting deliberately with unsaved progress or a failed save.
 */
@Composable
fun UnsavedQuitWarningDialog(
    canSaveAndQuit: Boolean,
    onSaveAndQuit: () -> Unit,
    onQuitWithoutSaving: () -> Unit,
    onCancel: () -> Unit,
    textScaleFactor: Float = 1.0f
) {
    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid.copy(alpha = 0.82f))
            .padding(20.dp)
            .testTag("unsaved_quit_dialog"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CutCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.5.dp, BurnishedGold),
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Unsaved Changes",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = (19f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = BurnishedGold
                )
                Text(
                    text = "Quitting now will discard progress since your last completed save.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (13.5f * textScaleFactor).sp
                    ),
                    color = ParchmentInk
                )
                if (canSaveAndQuit) {
                    Button(
                        onClick = onSaveAndQuit,
                        shape = CutCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BurnishedGold,
                            contentColor = ObsidianVoid
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("unsaved_save_and_quit_button")
                    ) {
                        Text("Save & Quit")
                    }
                }
                OutlinedButton(
                    onClick = onQuitWithoutSaving,
                    shape = CutCornerShape(8.dp),
                    border = BorderStroke(1.dp, FireRed.copy(alpha = 0.75f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = FireRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("unsaved_quit_discard_button")
                ) {
                    Text("Quit Without Saving")
                }
                OutlinedButton(
                    onClick = onCancel,
                    shape = CutCornerShape(8.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("unsaved_quit_cancel_button")
                ) {
                    Text("Cancel", color = ParchmentInk)
                }
            }
        }
    }
}

/**
 * Compact reusable Continue / New Adventure title controls with NO detailed stats on screen.
 */
@Composable
fun AdventureTitleActions(
    hasExistingAdventure: Boolean,
    onContinue: () -> Unit,
    onNewAdventure: () -> Unit,
    textScaleFactor: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (hasExistingAdventure) {
            Button(
                onClick = onContinue,
                shape = CutCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BurnishedGold,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("adventure_continue_button")
            ) {
                Text(
                    text = "Continue",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = (15f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
            OutlinedButton(
                onClick = onNewAdventure,
                shape = CutCornerShape(10.dp),
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("adventure_new_button")
            ) {
                Text(
                    text = "New Adventure",
                    color = ParchmentInk,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = (14f * textScaleFactor).sp
                    )
                )
            }
        } else {
            Button(
                onClick = onNewAdventure,
                shape = CutCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BurnishedGold,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("adventure_new_button")
            ) {
                Text(
                    text = "New Adventure",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = (15f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}
