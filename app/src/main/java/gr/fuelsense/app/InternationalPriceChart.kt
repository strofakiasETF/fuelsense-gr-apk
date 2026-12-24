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

private val IntlGlassBg = Color(0xCC1B2338)
private val IntlGlassBorder = Color(0x33FFFFFF)
private val IntlTextPrimary = Color(0xFFF1F5F9)
private val IntlTextSecondary = Color(0xFF94A3B8)
private val IntlLineCyan = Color(0xFF38BDF8)
private val IntlGreen = Color(0xFF34D399)
private val IntlAmber = Color(0xFFF59E0B)
private val IntlRed = Color(0xFFF87171)

@Composable
fun InternationalPriceChartCard(f: MarketForecastResult) {
    val points = f.internationalPoints30d
    if (points.size < 5) return

    val firstPt = points.first()
    val lastPt = points.last()
    val delta30d = lastPt.rbobEurPerL - firstPt.rbobEurPerL
    val delta30dPct = if (firstPt.rbobEurPerL > 0.0) (delta30d / firstPt.rbobEurPerL) * 100.0 else 0.0
    val minRbob = points.minOf { it.rbobEurPerL }
    val maxRbob = points.maxOf { it.rbobEurPerL }

    val deltaColor = when {
        delta30d <= -0.008 -> IntlGreen
        delta30d >= 0.008 -> IntlRed
        else -> IntlTextSecondary
    }

    var selectedIdx by remember(points) { mutableStateOf<Int?>(null) }
    val activePoint = selectedIdx?.let { idx -> points.getOrNull(idx) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = IntlGlassBg,
        border = BorderStroke(1.dp, IntlGlassBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ΔΙΕΘΝΗΣ ΤΙΜΗ ΒΕΝΖΙΝΗΣ (€/L)",
                        color = IntlTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        text = "RBOB · Τελευταίες 30 ημέρες (προ φόρων)",
                        color = IntlTextSecondary,
                        fontSize = 10.sp
                    )
                }

                if (activePoint != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(IntlLineCyan.copy(alpha = 0.16f))
                            .clickable { selectedIdx = null }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Επαναφορά",
                            color = IntlLineCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(deltaColor.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%+.3f€ (%+.1f%%)", delta30d, delta30dPct),
                            color = deltaColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Interactive tooltip OR default 30d summary bar
            if (activePoint != null) {
                val ptDelta = activePoint.rbobEurPerL - firstPt.rbobEurPerL
                val ptDeltaPct = if (firstPt.rbobEurPerL > 0.0) (ptDelta / firstPt.rbobEurPerL) * 100.0 else 0.0
                val ptDeltaColor = when {
                    ptDelta <= -0.005 -> IntlGreen
                    ptDelta >= 0.005 -> IntlRed
                    else -> IntlTextSecondary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33111827))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${activePoint.shortLabel} · ΔΙΕΘΝΗΣ ΑΓΟΡΑ",
                                color = IntlLineCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "RBOB: %.3f €/L · Brent: %.3f €/L",
                                    activePoint.rbobEurPerL,
                                    activePoint.brentEurPerL
                                ),
                                color = IntlTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = String.format(Locale.US, "%+.3f €/L", ptDelta),
                                color = ptDeltaColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(Locale.US, "%+.1f%% από %s", ptDeltaPct, firstPt.shortLabel),
                                color = IntlTextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x28111827))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IntlMiniStat(
                            label = "ΤΕΛ. RBOB (${lastPt.shortLabel})",
                            value = String.format(Locale.US, "%.3f €/L", lastPt.rbobEurPerL),
                            color = IntlLineCyan
                        )
                        IntlMiniStat(
                            label = "BRENT €/L",
                            value = String.format(Locale.US, "%.3f €/L", lastPt.brentEurPerL),
                            color = IntlAmber
                        )
                        IntlMiniStat(
                            label = "ΕΥΡΟΣ 30ΗΜ",
                            value = String.format(Locale.US, "%.3f – %.3f€", minRbob, maxRbob),
                            color = IntlTextPrimary,
                            alignEnd = true
                        )
                    }
                }
            }

            // Compact Chart Canvas
            val density = LocalDensity.current
            val leftPadPx = with(density) { 42.dp.toPx() }
            val rightPadPx = with(density) { 10.dp.toPx() }
            val topPadPx = with(density) { 10.dp.toPx() }
            val bottomPadPx = with(density) { 20.dp.toPx() }

            val yLabelPaint = remember(density) {
                Paint().apply {
                    color = IntlTextSecondary.toArgb()
                    textSize = with(density) { 9.5.sp.toPx() }
                    isAntiAlias = true
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
            }
            val xLabelPaint = remember(density) {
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

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            val idx = resolveIndexFromX(offset.x, size.width.toFloat())
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                selectedIdx = resolveIndexFromX(offset.x, size.width.toFloat())
                            },
                            onHorizontalDrag = { change, _ ->
                                selectedIdx = resolveIndexFromX(change.position.x, size.width.toFloat())
                            }
                        )
                    }
            ) {
                val canvasW = size.width
                val canvasH = size.height
                val plotLeft = leftPadPx
                val plotRight = canvasW - rightPadPx
                val plotTop = topPadPx
                val plotBottom = canvasH - bottomPadPx
                val plotW = max(1f, plotRight - plotLeft)
                val plotH = max(1f, plotBottom - plotTop)

                val dataSpan = max(0.010, maxRbob - minRbob)
                val paddedMin = minRbob - dataSpan * 0.15
                val paddedMax = maxRbob + dataSpan * 0.15
                val paddedSpan = paddedMax - paddedMin
                val minRealisticSpan = 0.060
                val yMid = (paddedMin + paddedMax) / 2.0
                val ySpan = max(minRealisticSpan, paddedSpan)
                val yMin = if (paddedSpan < minRealisticSpan) yMid - ySpan * 0.50 else paddedMin
                val yMax = if (paddedSpan < minRealisticSpan) yMid + ySpan * 0.50 else paddedMax

                fun xFor(index: Int): Float {
                    return plotLeft + (index.toFloat() / max(1, points.size - 1).toFloat()) * plotW
                }

                fun yFor(price: Double): Float {
                    val frac = ((price - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
                    return plotBottom - frac * plotH
                }

                // 1. Horizontal grid lines & Y labels (3 levels)
                val gridLevels = 2
                for (g in 0..gridLevels) {
                    val frac = g.toFloat() / gridLevels.toFloat()
                    val y = plotBottom - frac * plotH
                    val priceVal = yMin + frac * ySpan
                    drawLine(
                        color = Color(0x22FFFFFF),
                        start = Offset(plotLeft, y),
                        end = Offset(plotRight, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        String.format(Locale.US, "%.3f", priceVal),
                        plotLeft - 6.dp.toPx(),
                        y + 3.dp.toPx(),
                        yLabelPaint
                    )
                }

                // 2. Reference baseline at 30d start price
                val startY = yFor(firstPt.rbobEurPerL)
                drawLine(
                    color = IntlTextSecondary.copy(alpha = 0.30f),
                    start = Offset(plotLeft, startY),
                    end = Offset(plotRight, startY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))
                )

                // 3. Smooth Bezier line & gradient area fill
                val linePath = Path()
                val fillPath = Path()
                val x0 = xFor(0)
                val y0 = yFor(points[0].rbobEurPerL)
                linePath.moveTo(x0, y0)
                fillPath.moveTo(x0, plotBottom)
                fillPath.lineTo(x0, y0)
                for (i in 0 until points.lastIndex) {
                    val px0 = xFor(i)
                    val py0 = yFor(points[i].rbobEurPerL)
                    val px1 = xFor(i + 1)
                    val py1 = yFor(points[i + 1].rbobEurPerL)
                    val cx = (px0 + px1) * 0.5f
                    linePath.cubicTo(cx, py0, cx, py1, px1, py1)
                    fillPath.cubicTo(cx, py0, cx, py1, px1, py1)
                }
                fillPath.lineTo(xFor(points.lastIndex), plotBottom)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            IntlLineCyan.copy(alpha = 0.24f),
                            IntlLineCyan.copy(alpha = 0.01f)
                        ),
                        startY = plotTop,
                        endY = plotBottom
                    )
                )
                drawPath(
                    path = linePath,
                    color = IntlLineCyan,
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // 4. End marker or interactive crosshair
                val selIdx = selectedIdx
                if (selIdx != null && selIdx in points.indices) {
                    val sx = xFor(selIdx)
                    val sy = yFor(points[selIdx].rbobEurPerL)
                    drawLine(
                        color = Color(0x99FFFFFF),
                        start = Offset(sx, plotTop),
                        end = Offset(sx, plotBottom),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(color = IntlLineCyan.copy(alpha = 0.28f), radius = 8.dp.toPx(), center = Offset(sx, sy))
                    drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(sx, sy))
                    drawCircle(color = IntlLineCyan, radius = 2.5.dp.toPx(), center = Offset(sx, sy))
                } else {
                    val lx = xFor(points.lastIndex)
                    val ly = yFor(lastPt.rbobEurPerL)
                    drawCircle(color = IntlLineCyan.copy(alpha = 0.26f), radius = 6.dp.toPx(), center = Offset(lx, ly))
                    drawCircle(color = Color.White, radius = 3.2.dp.toPx(), center = Offset(lx, ly))
                    drawCircle(color = IntlLineCyan, radius = 2.dp.toPx(), center = Offset(lx, ly))
                }

                // 5. X-axis date ticks (start, mid, end)
                val midIdx = points.lastIndex / 2
                val ticks = listOf(0, midIdx, points.lastIndex).distinct()
                val tickY = plotBottom + 13.dp.toPx()
                for (ti in ticks) {
                    val tx = xFor(ti).coerceIn(plotLeft + 14.dp.toPx(), plotRight - 14.dp.toPx())
                    drawContext.canvas.nativeCanvas.drawText(points[ti].shortLabel, tx, tickY, xLabelPaint)
                }
            }

            HorizontalDivider(color = IntlGlassBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(IntlLineCyan)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "RBOB €/L (καθαρισμένο rollover)",
                            color = IntlTextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
                Text(
                    text = "Σύρε για RBOB & Brent",
                    color = IntlTextSecondary.copy(alpha = 0.8f),
                    fontSize = 9.5.sp
                )
            }
        }
    }
}

@Composable
private fun IntlMiniStat(
    label: String,
    value: String,
    color: Color,
    alignEnd: Boolean = false
) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            color = IntlTextSecondary,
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
