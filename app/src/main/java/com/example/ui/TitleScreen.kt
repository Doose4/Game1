package com.example.ui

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.FireRed
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.WaterBlue

private val PaperWhite = Color(0xFFFBFBFD)
private val InkCharcoal = Color(0xFF141824)
private val SlateInk = Color(0xFF4B5563)

// Crisp printmaker ink tones on white paper (readable against #FBFBFD)
private val AirStampInk = Color(0xFFD99B06)
private val WaterStampInk = Color(0xFF1D7FE0)
private val FireStampInk = Color(0xFFDF2E24)
private val EarthStampInk = Color(0xFF15803D)

@Composable
fun TitleScreen(
    hasExistingAdventure: Boolean,
    textScaleFactor: Float = 1.0f,
    onContinue: () -> Unit,
    onNewAdventure: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDeveloperTools: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val hasAir = false
    val hasWater = false
    val hasFire = false
    val hasEarth = false
    val allStamped = false

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperWhite)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawProgressiveWatercolorEdges(
                w = w,
                h = h,
                hasAir = hasAir,
                hasWater = hasWater,
                hasFire = hasFire,
                hasEarth = hasEarth
            )

            val center = Offset(w * 0.50f, h * 0.45f)
            val s = (minOf(w, h) / 420f).coerceIn(0.84f, 1.42f)
            drawStampedCastleGraph(
                center = center,
                s = s,
                hasAir = hasAir,
                hasWater = hasWater,
                hasFire = hasFire,
                hasEarth = hasEarth,
                allStamped = allStamped
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 18.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name).uppercase(),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = (30f * textScaleFactor).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    ),
                    color = InkCharcoal,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Four cardinal virtues. One fractured mirror.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = (14f * textScaleFactor).sp
                    ),
                    color = SlateInk,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StampIndicatorDiamond(color = AirStampInk, stamped = hasAir)
                    StampIndicatorDiamond(color = FireStampInk, stamped = hasFire)
                    StampIndicatorDiamond(color = WaterStampInk, stamped = hasWater)
                    StampIndicatorDiamond(color = EarthStampInk, stamped = hasEarth)
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Surface(
                    shape = CutCornerShape(12.dp),
                    color = InkCharcoal.copy(alpha = 0.94f),
                    border = BorderStroke(1.5.dp, BurnishedGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdventureTitleActions(
                            hasExistingAdventure = hasExistingAdventure,
                            onContinue = onContinue,
                            onNewAdventure = onNewAdventure,
                            textScaleFactor = textScaleFactor
                        )
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = CutCornerShape(10.dp),
                            border = BorderStroke(1.dp, PaperWhite.copy(alpha = 0.35f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = PaperWhite
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("title_settings_button")
                        ) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = (14f * textScaleFactor).sp
                                )
                            )
                        }
                        if (BuildConfig.DEBUG && onOpenDeveloperTools != null) {
                            OutlinedButton(
                                onClick = onOpenDeveloperTools,
                                shape = CutCornerShape(10.dp),
                                border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = BurnishedGold
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("title_developer_tools_button")
                            ) {
                                Text(
                                    text = "Developer Tools",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = (14f * textScaleFactor).sp
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StampIndicatorDiamond(color: Color, stamped: Boolean) {
    Canvas(modifier = Modifier.size(12.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.44f
        val path = Path().apply {
            moveTo(c.x, c.y - r)
            lineTo(c.x + r, c.y)
            lineTo(c.x, c.y + r)
            lineTo(c.x - r, c.y)
            close()
        }
        if (stamped) {
            drawPath(path, color = color)
        } else {
            drawPath(path, color = color.copy(alpha = 0.45f), style = Stroke(width = 1.6.dp.toPx()))
        }
    }
}

private fun DrawScope.drawProgressiveWatercolorEdges(
    w: Float,
    h: Float,
    hasAir: Boolean,
    hasWater: Boolean,
    hasFire: Boolean,
    hasEarth: Boolean
) {
    // North — Air Yellow
    if (hasAir) {
        drawWatercolorWash(AirYellow, Offset(w * 0.50f, h * 0.08f), w * 0.88f, 0.36f)
        drawWatercolorWash(AirYellow, Offset(w * 0.42f, h * 0.25f), w * 0.54f, 0.18f)
    } else {
        drawWatercolorWash(AirYellow, Offset(w * 0.50f, -h * 0.12f), w * 0.58f, 0.17f)
    }

    // East — Water Blue
    if (hasWater) {
        drawWatercolorWash(WaterBlue, Offset(w * 0.90f, h * 0.47f), h * 0.54f, 0.34f)
        drawWatercolorWash(WaterBlue, Offset(w * 0.72f, h * 0.45f), w * 0.46f, 0.16f)
    } else {
        drawWatercolorWash(WaterBlue, Offset(w * 1.12f, h * 0.47f), h * 0.40f, 0.16f)
    }

    // West — Fire Red
    if (hasFire) {
        drawWatercolorWash(FireRed, Offset(w * 0.10f, h * 0.47f), h * 0.54f, 0.32f)
        drawWatercolorWash(FireRed, Offset(w * 0.28f, h * 0.48f), w * 0.46f, 0.15f)
    } else {
        drawWatercolorWash(FireRed, Offset(-w * 0.12f, h * 0.47f), h * 0.40f, 0.15f)
    }

    // South — Earth Green
    if (hasEarth) {
        drawWatercolorWash(EarthGreen, Offset(w * 0.50f, h * 0.90f), w * 0.88f, 0.34f)
        drawWatercolorWash(EarthGreen, Offset(w * 0.58f, h * 0.70f), w * 0.54f, 0.17f)
    } else {
        drawWatercolorWash(EarthGreen, Offset(w * 0.50f, h * 1.12f), w * 0.58f, 0.16f)
    }
}

private fun DrawScope.drawWatercolorWash(
    color: Color,
    center: Offset,
    radius: Float,
    peakAlpha: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = peakAlpha),
                color.copy(alpha = peakAlpha * 0.42f),
                color.copy(alpha = 0f)
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawStampedCastleGraph(
    center: Offset,
    s: Float,
    hasAir: Boolean,
    hasWater: Boolean,
    hasFire: Boolean,
    hasEarth: Boolean,
    allStamped: Boolean
) {
    val cx = center.x
    val baseY = center.y + 68f * s

    // Subtle printmaker's registration marks framing the final merged stamp footprint
    drawRegistrationCrosshairs(cx = cx, baseY = baseY, s = s, merged = allStamped)

    // When all 4 ink plates are stamped together, crown the center with a soft golden aura
    if (allStamped) {
        drawCircle(
            color = BurnishedGold.copy(alpha = 0.22f),
            radius = 94f * s,
            center = Offset(cx, baseY - 68f * s),
            style = Stroke(width = 1.6f * s)
        )
    }

    // PLATE 1 (NORTH / AIR YELLOW): High Central Keep, Spire Roof, Pennant & Sky Halo
    val airOffset = if (hasAir) Offset.Zero else Offset(0f, -34f * s)
    withTransform({ translate(airOffset.x, airOffset.y) }) {
        drawAirKeepPlate(
            cx = cx,
            baseY = baseY,
            s = s,
            ink = AirStampInk.copy(alpha = if (hasAir) 0.92f else 0.34f),
            stamped = hasAir
        )
    }

    // PLATE 2 (WEST / FIRE RED): Left Turret, Roof, Torch Sconces & West Parapet
    val fireOffset = if (hasFire) Offset.Zero else Offset(-36f * s, -6f * s)
    withTransform({ translate(fireOffset.x, fireOffset.y) }) {
        drawFireWestPlate(
            cx = cx,
            baseY = baseY,
            s = s,
            ink = FireStampInk.copy(alpha = if (hasFire) 0.92f else 0.34f),
            stamped = hasFire
        )
    }

    // PLATE 3 (EAST / WATER BLUE): Right Turret, Roof, Arrow Slits & Moat Ripples
    val waterOffset = if (hasWater) Offset.Zero else Offset(36f * s, -6f * s)
    withTransform({ translate(waterOffset.x, waterOffset.y) }) {
        drawWaterEastPlate(
            cx = cx,
            baseY = baseY,
            s = s,
            ink = WaterStampInk.copy(alpha = if (hasWater) 0.92f else 0.34f),
            stamped = hasWater
        )
    }

    // PLATE 4 (SOUTH / EARTH GREEN): Curtain Wall Base, Gatehouse Arch, Portcullis & Horizon Line
    val earthOffset = if (hasEarth) Offset.Zero else Offset(0f, 32f * s)
    withTransform({ translate(earthOffset.x, earthOffset.y) }) {
        drawEarthBasePlate(
            cx = cx,
            baseY = baseY,
            s = s,
            ink = EarthStampInk.copy(alpha = if (hasEarth) 0.92f else 0.34f),
            stamped = hasEarth
        )
    }

    // Master Keyline Seal: locks all 4 stamped color separations together once 4/4 are reclaimed
    if (allStamped) {
        drawMasterKeylineMerge(cx = cx, baseY = baseY, s = s)
    }
}

private fun DrawScope.drawRegistrationCrosshairs(cx: Float, baseY: Float, s: Float, merged: Boolean) {
    val ink = InkCharcoal.copy(alpha = if (merged) 0.32f else 0.18f)
    val corners = listOf(
        Offset(cx - 118f * s, baseY - 196f * s),
        Offset(cx + 118f * s, baseY - 196f * s),
        Offset(cx - 118f * s, baseY + 26f * s),
        Offset(cx + 118f * s, baseY + 26f * s)
    )
    corners.forEach { pt ->
        drawLine(ink, pt + Offset(-7f * s, 0f), pt + Offset(7f * s, 0f), strokeWidth = 1.2f * s)
        drawLine(ink, pt + Offset(0f, -7f * s), pt + Offset(0f, 7f * s), strokeWidth = 1.2f * s)
    }
}

private fun DrawScope.drawAirKeepPlate(cx: Float, baseY: Float, s: Float, ink: Color, stamped: Boolean) {
    val stroke = Stroke(width = (if (stamped) 2.6f else 1.8f) * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val keepW = 48f * s
    val keepTop = baseY - 134f * s
    val wallTop = baseY - 68f * s

    if (stamped) {
        drawRect(
            color = AirYellow.copy(alpha = 0.14f),
            topLeft = Offset(cx - keepW / 2f, keepTop),
            size = Size(keepW, wallTop - keepTop)
        )
    }

    // Keep upper tower lines
    val keepOutline = Path().apply {
        moveTo(cx - keepW / 2f, wallTop)
        lineTo(cx - keepW / 2f, keepTop)
        lineTo(cx + keepW / 2f, keepTop)
        lineTo(cx + keepW / 2f, wallTop)
    }
    drawPath(keepOutline, color = ink, style = stroke)

    // Steeple roof
    val roof = Path().apply {
        moveTo(cx - keepW / 2f - 7f * s, keepTop)
        lineTo(cx, keepTop - 48f * s)
        lineTo(cx + keepW / 2f + 7f * s, keepTop)
        close()
    }
    if (stamped) drawPath(roof, color = AirYellow.copy(alpha = 0.24f))
    drawPath(roof, color = ink, style = stroke)

    // Spire & wind pennant
    drawLine(ink, Offset(cx, keepTop - 48f * s), Offset(cx, keepTop - 68f * s), strokeWidth = 2.2f * s)
    val flag = Path().apply {
        moveTo(cx, keepTop - 68f * s)
        lineTo(cx + 22f * s, keepTop - 60f * s)
        lineTo(cx, keepTop - 52f * s)
    }
    drawPath(flag, color = ink, style = stroke)

    // Gothic lancet window + radiating wind lines
    drawLine(ink, Offset(cx, keepTop + 14f * s), Offset(cx, keepTop + 36f * s), strokeWidth = 2.8f * s)
    drawLine(ink, Offset(cx - 28f * s, keepTop - 32f * s), Offset(cx - 42f * s, keepTop - 40f * s), strokeWidth = 1.4f * s)
    drawLine(ink, Offset(cx + 28f * s, keepTop - 32f * s), Offset(cx + 42f * s, keepTop - 40f * s), strokeWidth = 1.4f * s)
}

private fun DrawScope.drawFireWestPlate(cx: Float, baseY: Float, s: Float, ink: Color, stamped: Boolean) {
    val stroke = Stroke(width = (if (stamped) 2.6f else 1.8f) * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val leftX = cx - 76f * s
    val towerW = 38f * s
    val towerH = 94f * s
    val topY = baseY - towerH

    if (stamped) {
        drawRect(
            color = FireRed.copy(alpha = 0.13f),
            topLeft = Offset(leftX, topY),
            size = Size(towerW, towerH)
        )
    }
    drawRect(ink, topLeft = Offset(leftX, topY), size = Size(towerW, towerH), style = stroke)

    val roof = Path().apply {
        moveTo(leftX - 6f * s, topY)
        lineTo(leftX + towerW / 2f, topY - 36f * s)
        lineTo(leftX + towerW + 6f * s, topY)
        close()
    }
    if (stamped) drawPath(roof, color = FireRed.copy(alpha = 0.22f))
    drawPath(roof, color = ink, style = stroke)

    // West turret slit & flame sconce motif
    drawLine(ink, Offset(leftX + towerW * 0.5f, topY + 20f * s), Offset(leftX + towerW * 0.5f, topY + 38f * s), strokeWidth = 2.6f * s)
    drawLine(ink, Offset(leftX + 7f * s, baseY - 26f * s), Offset(leftX + towerW - 7f * s, baseY - 26f * s), strokeWidth = 1.6f * s)
    drawLine(ink, Offset(leftX + 7f * s, baseY - 14f * s), Offset(leftX + towerW - 7f * s, baseY - 14f * s), strokeWidth = 1.6f * s)
}

private fun DrawScope.drawWaterEastPlate(cx: Float, baseY: Float, s: Float, ink: Color, stamped: Boolean) {
    val stroke = Stroke(width = (if (stamped) 2.6f else 1.8f) * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val rightX = cx + 38f * s
    val towerW = 38f * s
    val towerH = 94f * s
    val topY = baseY - towerH

    if (stamped) {
        drawRect(
            color = WaterBlue.copy(alpha = 0.13f),
            topLeft = Offset(rightX, topY),
            size = Size(towerW, towerH)
        )
    }
    drawRect(ink, topLeft = Offset(rightX, topY), size = Size(towerW, towerH), style = stroke)

    val roof = Path().apply {
        moveTo(rightX - 6f * s, topY)
        lineTo(rightX + towerW / 2f, topY - 36f * s)
        lineTo(rightX + towerW + 6f * s, topY)
        close()
    }
    if (stamped) drawPath(roof, color = WaterBlue.copy(alpha = 0.22f))
    drawPath(roof, color = ink, style = stroke)

    // East turret slit + moat ripples along the eastern margin
    drawLine(ink, Offset(rightX + towerW * 0.5f, topY + 20f * s), Offset(rightX + towerW * 0.5f, topY + 38f * s), strokeWidth = 2.6f * s)
    val wave1 = Path().apply {
        moveTo(rightX + 8f * s, baseY + 12f * s)
        quadraticTo(rightX + 24f * s, baseY + 6f * s, rightX + 44f * s, baseY + 12f * s)
        quadraticTo(rightX + 60f * s, baseY + 18f * s, rightX + 76f * s, baseY + 12f * s)
    }
    drawPath(wave1, color = ink, style = Stroke(width = 1.7f * s, cap = StrokeCap.Round))
}

private fun DrawScope.drawEarthBasePlate(cx: Float, baseY: Float, s: Float, ink: Color, stamped: Boolean) {
    val stroke = Stroke(width = (if (stamped) 2.6f else 1.8f) * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val wallW = 76f * s
    val wallH = 68f * s

    if (stamped) {
        drawRect(
            color = EarthGreen.copy(alpha = 0.13f),
            topLeft = Offset(cx - wallW / 2f, baseY - wallH),
            size = Size(wallW, wallH)
        )
    }
    drawRect(
        color = ink,
        topLeft = Offset(cx - wallW / 2f, baseY - wallH),
        size = Size(wallW, wallH),
        style = stroke
    )

    // Crenelated battlements along top of curtain wall
    for (i in -2..2) {
        val bx = cx + i * 14f * s - 4f * s
        drawRect(
            color = ink,
            topLeft = Offset(bx, baseY - wallH - 7f * s),
            size = Size(8f * s, 7f * s),
            style = Stroke(width = 1.6f * s)
        )
    }

    // Arched stone gatehouse + portcullis ribs
    val gateW = 26f * s
    val gateH = 38f * s
    val gatePath = Path().apply {
        moveTo(cx - gateW / 2f, baseY)
        lineTo(cx - gateW / 2f, baseY - gateH * 0.58f)
        quadraticTo(cx, baseY - gateH * 1.15f, cx + gateW / 2f, baseY - gateH * 0.58f)
        lineTo(cx + gateW / 2f, baseY)
        close()
    }
    if (stamped) drawPath(gatePath, color = EarthGreen.copy(alpha = 0.16f))
    drawPath(gatePath, color = ink, style = stroke)
    drawLine(ink, Offset(cx, baseY - gateH * 0.85f), Offset(cx, baseY), strokeWidth = 1.5f * s)
    drawLine(ink, Offset(cx - gateW * 0.35f, baseY - 14f * s), Offset(cx + gateW * 0.35f, baseY - 14f * s), strokeWidth = 1.5f * s)

    // Grounded baseline & mirror hairline fracture beneath gate
    drawLine(ink, Offset(cx - 118f * s, baseY), Offset(cx + 118f * s, baseY), strokeWidth = 2.2f * s)
    val crack = Path().apply {
        moveTo(cx - 8f * s, baseY + 8f * s)
        lineTo(cx + 2f * s, baseY + 18f * s)
        lineTo(cx - 4f * s, baseY + 26f * s)
        lineTo(cx + 5f * s, baseY + 35f * s)
    }
    drawPath(crack, color = ink.copy(alpha = if (stamped) 0.55f else 0.25f), style = Stroke(width = 1.6f * s))
}

private fun DrawScope.drawMasterKeylineMerge(cx: Float, baseY: Float, s: Float) {
    val keyStroke = Stroke(width = 1.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val ink = InkCharcoal.copy(alpha = 0.85f)

    // Crisp outer silhouette keyline locking all 4 stamped color separations together
    val silhouette = Path().apply {
        moveTo(cx - 76f * s, baseY)
        lineTo(cx - 76f * s, baseY - 94f * s)
        lineTo(cx - 82f * s, baseY - 94f * s)
        lineTo(cx - 57f * s, baseY - 130f * s)
        lineTo(cx - 32f * s, baseY - 94f * s)
        lineTo(cx - 38f * s, baseY - 94f * s)
        lineTo(cx - 38f * s, baseY - 68f * s)
        lineTo(cx - 24f * s, baseY - 68f * s)
        lineTo(cx - 24f * s, baseY - 134f * s)
        lineTo(cx - 31f * s, baseY - 134f * s)
        lineTo(cx, baseY - 182f * s)
        lineTo(cx + 31f * s, baseY - 134f * s)
        lineTo(cx + 24f * s, baseY - 134f * s)
        lineTo(cx + 24f * s, baseY - 68f * s)
        lineTo(cx + 38f * s, baseY - 68f * s)
        lineTo(cx + 38f * s, baseY - 94f * s)
        lineTo(cx + 32f * s, baseY - 94f * s)
        lineTo(cx + 57f * s, baseY - 130f * s)
        lineTo(cx + 82f * s, baseY - 94f * s)
        lineTo(cx + 76f * s, baseY - 94f * s)
        lineTo(cx + 76f * s, baseY)
        close()
    }
    drawPath(silhouette, color = ink, style = keyStroke)

    // Sealed obsidian mirror core inside gatehouse
    val gateW = 16f * s
    val gateH = 26f * s
    val portal = Path().apply {
        moveTo(cx - gateW / 2f, baseY)
        lineTo(cx - gateW / 2f, baseY - gateH * 0.56f)
        quadraticTo(cx, baseY - gateH * 1.12f, cx + gateW / 2f, baseY - gateH * 0.56f)
        lineTo(cx + gateW / 2f, baseY)
        close()
    }
    drawPath(portal, color = ObsidianVoid)
}
