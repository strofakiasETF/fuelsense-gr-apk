package gr.fuelsense.app

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private enum class IntlChartMode {
    RBOB_EUR_L,
    BRENT_USD_BBL
}

@Composable
fun InternationalPriceChartCard(f: MarketForecastResult) {
    val points = f.internationalPoints30d
    if (points.size < 5) return
    val theme = LocalFuelSenseTheme.current
    val IntlGlassBg = theme.cardBg
    val IntlGlassBorder = theme.cardBorder
    val IntlTextPrimary = theme.textPrimary
    val IntlTextSecondary = theme.textSecondary
    val IntlLineCyan = theme.accentCyan
    val IntlGreen = theme.accentGreen
    val IntlAmber = theme.accentAmber
    val IntlRed = theme.accentRed

    var mode by remember { mutableStateOf(IntlChartMode.RBOB_EUR_L) }
    var selectedIdx by remember(points, mode) { mutableStateOf<Int?>(null) }

    val isRbob = mode == IntlChartMode.RBOB_EUR_L
    val isDiesel = f.fuelType == FuelType.DIESEL
    val benchCode = f.fuelType.benchmarkShortLabel
    val lineColor = if (isRbob) IntlLineCyan else IntlAmber

    fun valueOf(pt: InternationalPricePoint): Double {
        return if (isRbob) pt.rbobEurPerL else {
            if (pt.brentUsdPerBbl > 0.0) pt.brentUsdPerBbl else pt.brentEurPerL * 158.987 * pt.eurUsd
        }
    }

    val firstPt = points.first()
    val lastPt = points.last()
    val firstVal = valueOf(firstPt)
    val lastVal = valueOf(lastPt)
    val delta30d = lastVal - firstVal
    val delta30dPct = if (firstVal > 0.0) (delta30d / firstVal) * 100.0 else 0.0
    val minVal = points.minOf { valueOf(it) }
    val maxVal = points.maxOf { valueOf(it) }

    val deltaThreshold = if (isRbob) 0.001 else 0.10
    val deltaColor = when {
        delta30d <= -deltaThreshold -> IntlGreen
        delta30d >= deltaThreshold -> IntlRed
        else -> IntlTextSecondary
    }

    val activePoint = selectedIdx?.let { idx -> points.getOrNull(idx) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(theme.cardCornerDp.dp),
        color = IntlGlassBg,
        border = BorderStroke(1.dp, IntlGlassBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header + Toggle (RBOB €/L | Brent $/bbl)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = if (isRbob) { if (isDiesel) "ΔΙΕΘΝΕΣ DIESEL (€/L)" else "ΔΙΕΘΝΗΣ ΒΕΝΖΙΝΗ (€/L)" } else "ΒΑΡΕΛΙ BRENT ($/bbl)",
                        color = IntlTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                    val deltaText = if (isRbob) {
                        String.format(Locale.US, "30 ημ. · %+.3f€ (%+.1f%%)", delta30d, delta30dPct)
                    } else {
                        String.format(Locale.US, "30 ημ. · %+.2f$ (%+.1f%%)", delta30d, delta30dPct)
                    }
                    Text(
                        text = deltaText,
                        color = deltaColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Segmented mode toggle
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.innerSurface)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IntlToggleChip(
                        label = "$benchCode €",
                        selected = isRbob,
                        activeColor = IntlLineCyan,
                        onClick = { mode = IntlChartMode.RBOB_EUR_L }
                    )
                    IntlToggleChip(
                        label = "Brent $",
                        selected = !isRbob,
                        activeColor = IntlAmber,
                        onClick = { mode = IntlChartMode.BRENT_USD_BBL }
                    )
                }
            }

            // Interactive tooltip OR default 30d summary bar
            if (activePoint != null) {
                val activeVal = valueOf(activePoint)
                val ptDelta = activeVal - firstVal
                val ptDeltaPct = if (firstVal > 0.0) (ptDelta / firstVal) * 100.0 else 0.0
                val ptThreshold = if (isRbob) 0.001 else 0.10
                val ptDeltaColor = when {
                    ptDelta <= -ptThreshold -> IntlGreen
                    ptDelta >= ptThreshold -> IntlRed
                    else -> IntlTextSecondary
                }
                val activeBrentUsd = if (activePoint.brentUsdPerBbl > 0.0) {
                    activePoint.brentUsdPerBbl
                } else {
                    activePoint.brentEurPerL * 158.987 * activePoint.eurUsd
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(theme.innerSurface)
                        .clickable { selectedIdx = null }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${activePoint.shortLabel} · ΠΑΤΑ ΓΙΑ ΕΠΑΝΑΦΟΡΑ",
                                color = lineColor,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isRbob) {
                                    String.format(
                                        Locale.US,
                                        "$benchCode: %.3f €/L · Brent: $%.2f",
                                        activePoint.rbobEurPerL,
                                        activeBrentUsd
                                    )
                                } else {
                                    String.format(
                                        Locale.US,
                                        "Brent: $%.2f/bbl · $benchCode: %.3f €/L",
                                        activeBrentUsd,
                                        activePoint.rbobEurPerL
                                    )
                                },
                                color = IntlTextPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (isRbob) {
                                    String.format(Locale.US, "%+.3f €/L", ptDelta)
                                } else {
                                    String.format(Locale.US, "%+.2f $", ptDelta)
                                },
                                color = ptDeltaColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(Locale.US, "%+.1f%% από %s", ptDeltaPct, firstPt.shortLabel),
                                color = IntlTextSecondary,
                                fontSize = 9.5.sp
                            )
                        }
                    }
                }
            } else {
                val lastBrentUsd = if (lastPt.brentUsdPerBbl > 0.0) {
                    lastPt.brentUsdPerBbl
                } else {
                    lastPt.brentEurPerL * 158.987 * lastPt.eurUsd
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(theme.innerSurface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isRbob) {
                            IntlMiniStat(
                                label = "ΤΕΛ. $benchCode (${lastPt.shortLabel})",
                                value = String.format(Locale.US, "%.3f €/L", lastPt.rbobEurPerL),
                                color = IntlLineCyan
                            )
                            IntlMiniStat(
                                label = "BRENT",
                                value = String.format(Locale.US, "$%.2f/bbl", lastBrentUsd),
                                color = IntlAmber
                            )
                            IntlMiniStat(
                                label = "ΕΥΡΟΣ 30ΗΜ",
                                value = String.format(Locale.US, "%.3f – %.3f€", minVal, maxVal),
                                color = IntlTextPrimary,
                                alignEnd = true
                            )
                        } else {
                            IntlMiniStat(
                                label = "ΤΕΛ. BRENT (${lastPt.shortLabel})",
                                value = String.format(Locale.US, "$%.2f/bbl", lastBrentUsd),
                                color = IntlAmber
                            )
                            IntlMiniStat(
                                label = "$benchCode €/L",
                                value = String.format(Locale.US, "%.3f €/L", lastPt.rbobEurPerL),
                                color = IntlLineCyan
                            )
                            IntlMiniStat(
                                label = "ΕΥΡΟΣ 30ΗΜ",
                                value = String.format(Locale.US, "$%.1f – $%.1f", minVal, maxVal),
                                color = IntlTextPrimary,
                                alignEnd = true
                            )
                        }
                    }
                }
            }

            // Compact Chart Canvas
            val density = LocalDensity.current
            val leftPadPx = with(density) { 44.dp.toPx() }
            val rightPadPx = with(density) { 10.dp.toPx() }
            val topPadPx = with(density) { 10.dp.toPx() }
            val bottomPadPx = with(density) { 20.dp.toPx() }

            val yLabelPaint = remember(density, theme) {
                Paint().apply {
                    color = IntlTextSecondary.toArgb()
                    textSize = with(density) { 9.5.sp.toPx() }
                    isAntiAlias = true
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
            }
            val xLabelPaint = remember(density, theme) {
                Paint().apply {
                    color = IntlTextSecondary.toArgb()
                    textSize = with(density) { 9.5.sp.toPx() }
                    isAntiAlias = true
                    textAlign = Paint.Align.CENTER
                }
            }

            fun resolveIndexFromX(touchX: Float, canvasWidth: Float): Int {
                val plotW = max(1f, canvasWidth - leftPadPx - rightPadPx)
                val frac = ((touchX - leftPadPx) / plotW).coerceIn(0f, 1f)
                return (frac * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .pointerInput(points, mode) {
                        detectTapGestures { offset ->
                            val idx = resolveIndexFromX(offset.x, size.width.toFloat())
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
                    .pointerInput(points, mode) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                selectedIdx = resolveIndexFromX(offset.x, size.width.toFloat())
                            },
                            onHorizontalDrag = { change, _ ->
                                selectedIdx = resolveIndexFromX(change.position.x, size.width.toFloat())
                            }
                        )
                    }
                    .drawWithCache {
                        val canvasW = size.width
                        val canvasH = size.height
                        val plotLeft = leftPadPx
                        val plotRight = canvasW - rightPadPx
                        val plotTop = topPadPx
                        val plotBottom = canvasH - bottomPadPx
                        val plotW = max(1f, plotRight - plotLeft)
                        val plotH = max(1f, plotBottom - plotTop)

                        val minDataSpan = if (isRbob) 0.010 else 1.5
                        val minRealisticSpan = if (isRbob) 0.100 else 10.0
                        val dataSpan = max(minDataSpan, maxVal - minVal)
                        val paddedMin = minVal - dataSpan * 0.15
                        val paddedMax = maxVal + dataSpan * 0.15
                        val paddedSpan = paddedMax - paddedMin
                        val yMid = (paddedMin + paddedMax) / 2.0
                        val ySpan = max(minRealisticSpan, paddedSpan)
                        val yMin = if (paddedSpan < minRealisticSpan) yMid - ySpan * 0.50 else paddedMin

                        fun xFor(index: Int): Float =
                            plotLeft + (index.toFloat() / max(1, points.size - 1).toFloat()) * plotW

                        fun yFor(v: Double): Float {
                            val frac = ((v - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
                            return plotBottom - frac * plotH
                        }

                        val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        val baseDash = PathEffect.dashPathEffect(floatArrayOf(4f, 6f), 0f)
                        val gridItems = (0..2).map { g ->
                            val frac = g.toFloat() / 2f
                            val y = plotBottom - frac * plotH
                            val priceVal = yMin + frac * ySpan
                            val yTxt = if (isRbob) {
                                String.format(Locale.US, "%.3f", priceVal)
                            } else {
                                String.format(Locale.US, "$%.1f", priceVal)
                            }
                            y to yTxt
                        }
                        val startY = yFor(firstVal)

                        val linePath = Path()
                        val fillPath = Path()
                        val x0 = xFor(0)
                        val y0 = yFor(valueOf(points[0]))
                        linePath.moveTo(x0, y0)
                        fillPath.moveTo(x0, plotBottom)
                        fillPath.lineTo(x0, y0)
                        for (i in 0 until points.lastIndex) {
                            val px0 = xFor(i)
                            val py0 = yFor(valueOf(points[i]))
                            val px1 = xFor(i + 1)
                            val py1 = yFor(valueOf(points[i + 1]))
                            val cx = (px0 + px1) * 0.5f
                            linePath.cubicTo(cx, py0, cx, py1, px1, py1)
                            fillPath.cubicTo(cx, py0, cx, py1, px1, py1)
                        }
                        fillPath.lineTo(xFor(points.lastIndex), plotBottom)
                        fillPath.close()

                        val fillBrush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.24f),
                                lineColor.copy(alpha = 0.01f)
                            ),
                            startY = plotTop,
                            endY = plotBottom
                        )
                        val lineStroke = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val lastCenter = Offset(xFor(points.lastIndex), yFor(lastVal))
                        val midIdx = points.lastIndex / 2
                        val ticks = listOf(0, midIdx, points.lastIndex).distinct().map { ti ->
                            val tx = xFor(ti).coerceIn(plotLeft + 14.dp.toPx(), plotRight - 14.dp.toPx())
                            points[ti].shortLabel to tx
                        }
                        val tickY = plotBottom + 13.dp.toPx()

                        onDrawBehind {
                            gridItems.forEach { (y, yTxt) ->
                                drawLine(
                                    color = theme.chartGridLine,
                                    start = Offset(plotLeft, y),
                                    end = Offset(plotRight, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = gridDash
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    yTxt,
                                    plotLeft - 6.dp.toPx(),
                                    y + 3.dp.toPx(),
                                    yLabelPaint
                                )
                            }

                            drawLine(
                                color = IntlTextSecondary.copy(alpha = 0.30f),
                                start = Offset(plotLeft, startY),
                                end = Offset(plotRight, startY),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = baseDash
                            )

                            drawPath(path = fillPath, brush = fillBrush)
                            drawPath(path = linePath, color = lineColor, style = lineStroke)

                            val selIdx = selectedIdx
                            if (selIdx != null && selIdx in points.indices) {
                                val sx = xFor(selIdx)
                                val sy = yFor(valueOf(points[selIdx]))
                                drawLine(
                                    color = theme.chartCrosshair,
                                    start = Offset(sx, plotTop),
                                    end = Offset(sx, plotBottom),
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawCircle(color = lineColor.copy(alpha = 0.28f), radius = 8.dp.toPx(), center = Offset(sx, sy))
                                drawCircle(color = theme.chartDotCore, radius = 4.dp.toPx(), center = Offset(sx, sy))
                                drawCircle(color = lineColor, radius = 2.5.dp.toPx(), center = Offset(sx, sy))
                            } else {
                                drawCircle(color = lineColor.copy(alpha = 0.26f), radius = 6.dp.toPx(), center = lastCenter)
                                drawCircle(color = theme.chartDotCore, radius = 3.2.dp.toPx(), center = lastCenter)
                                drawCircle(color = lineColor, radius = 2.dp.toPx(), center = lastCenter)
                            }

                            ticks.forEach { (lbl, tx) ->
                                drawContext.canvas.nativeCanvas.drawText(lbl, tx, tickY, xLabelPaint)
                            }
                        }
                    }
            )

            HorizontalDivider(color = IntlGlassBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(lineColor)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isRbob) "$benchCode €/L (προ φόρων)" else "Brent $/βαρέλι (αργό)",
                        color = IntlTextSecondary,
                        fontSize = 10.sp
                    )
                }
                Text(
                    text = "Σύρε για ημερήσιες τιμές",
                    color = IntlTextSecondary.copy(alpha = 0.8f),
                    fontSize = 9.5.sp
                )
            }
        }
    }
}

@Composable
private fun IntlToggleChip(
    label: String,
    selected: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) activeColor.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (selected) activeColor else theme.textSecondary,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun IntlMiniStat(
    label: String,
    value: String,
    color: Color,
    alignEnd: Boolean = false
) {
    val theme = LocalFuelSenseTheme.current
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            color = theme.textSecondary,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = color,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
