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
import androidx.compose.ui.geometry.Size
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun PriceForecastChartCard(f: MarketForecastResult) {
    val points = f.chartPoints
    if (points.size < 20) return
    val theme = LocalFuelSenseTheme.current
    val ChartGlassBg = theme.cardBg
    val ChartGlassBorder = theme.cardBorder
    val ChartTextPrimary = theme.textPrimary
    val ChartTextSecondary = theme.textSecondary
    val ChartHistoryBlue = theme.accentPrimary
    val ChartGreen = theme.accentGreen
    val ChartAmber = theme.accentAmber
    val ChartRed = theme.accentRed
    val ChartPurple = theme.accentPurple

    val todayIdx = points.indexOfFirst { it.dayOffset == 0 }.takeIf { it >= 0 } ?: (points.size - 1)
    val todayPoint = points[todayIdx]
    val lastPoint = points.last()
    val lastHistIdx = points.indexOfLast { !it.isForecast }.takeIf { it >= 0 } ?: todayIdx
    val isRetailToday = f.retailLagDays <= 0
    val anchorShortTitle = "ΣΗΜΕΡΑ"
    val anchorDividerLabel = "ΣΗΜΕΡΑ"
    val anchorDetailTitle = if (isRetailToday) {
        "ΣΗΜΕΡΑ (Μ.Ο. ΕΛΛΑΔΑΣ)"
    } else {
        "ΣΗΜΕΡΑ (ΕΚΤΙΜΗΣΗ · Μ.Ο. -${f.retailLagDays}μ)"
    }

    val historyPoints = points.filter { !it.isForecast }
    val histMin = historyPoints.minOfOrNull { it.priceEur } ?: todayPoint.priceEur
    val histMax = historyPoints.maxOfOrNull { it.priceEur } ?: todayPoint.priceEur

    val delta10d = lastPoint.priceEur - todayPoint.priceEur
    val delta10dPct = if (todayPoint.priceEur > 0.0) (delta10d / todayPoint.priceEur) * 100.0 else 0.0
    val isEurosMode = f.fillMode == FillInputMode.EUROS
    val delta10dTank = delta10d * f.tankLiters
    val delta10dLiters = if (isEurosMode && todayPoint.priceEur > 0.5 && lastPoint.priceEur > 0.5) {
        (f.fillBudgetEur / lastPoint.priceEur) - (f.fillBudgetEur / todayPoint.priceEur)
    } else 0.0

    val forecastColor = when {
        delta10d <= -0.004 -> ChartGreen
        delta10d >= 0.004 -> ChartRed
        else -> ChartPurple
    }

    var selectedIdx by remember(points) { mutableStateOf<Int?>(null) }
    val activePoint = selectedIdx?.let { idx -> points.getOrNull(idx) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(theme.cardCornerDp.dp),
        color = ChartGlassBg,
        border = BorderStroke(1.dp, ChartGlassBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (f.fuelType == FuelType.DIESEL) "ΠΟΡΕΙΑ ΤΙΜΗΣ DIESEL (€/L)" else "ΠΟΡΕΙΑ ΤΙΜΗΣ 95 (€/L)",
                        color = ChartTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        maxLines = 1
                    )
                    Text(
                        text = if (f.retailLagDays > 0) "25ημ ιστορικό · +5ημ (Μ.Ο. -${f.retailLagDays}μ)" else "25ημ ιστορικό · +5ημ πρόβλεψη",
                        color = ChartTextSecondary,
                        fontSize = 10.5.sp,
                        maxLines = 1
                    )
                }

                if (activePoint != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ChartHistoryBlue.copy(alpha = 0.16f))
                            .clickable { selectedIdx = null }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Επαναφορά",
                            color = ChartHistoryBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    val tagColor = if (delta10d <= -0.001) ChartGreen else if (delta10d >= 0.001) ChartRed else ChartTextSecondary
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(tagColor.copy(alpha = 0.15f))
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "+5μ: %+.2f%%", delta10dPct),
                            color = tagColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Interactive inspection strip (updates smoothly on tap/drag)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = theme.innerSurface,
                border = BorderStroke(1.dp, theme.innerBorder)
            ) {
                if (activePoint != null) {
                    val diffVsToday = activePoint.priceEur - todayPoint.priceEur
                    val diffTank = diffVsToday * f.tankLiters
                    val diffLiters = if (isEurosMode && todayPoint.priceEur > 0.5 && activePoint.priceEur > 0.5) {
                        (f.fillBudgetEur / activePoint.priceEur) - (f.fillBudgetEur / todayPoint.priceEur)
                    } else 0.0
                    val diffColor = when {
                        diffVsToday <= -0.001 -> ChartGreen
                        diffVsToday >= 0.001 -> ChartRed
                        else -> ChartTextSecondary
                    }
                    val kindLabel = when {
                        activePoint.dayOffset == 0 -> anchorDetailTitle
                        !activePoint.isForecast -> "ΙΣΤΟΡΙΚΟ (${activePoint.dayOffset}μ)"
                        activePoint.isDirectModel -> "ΠΡΟΒΛΕΨΗ (+${activePoint.dayOffset}μ · ΜΟΝΤΕΛΟ)"
                        else -> "ΠΡΟΒΛΕΨΗ (+${activePoint.dayOffset}μ · ΕΚΤΙΜΗΣΗ)"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "${activePoint.shortLabel} · $kindLabel",
                                color = if (activePoint.isForecast) forecastColor else ChartHistoryBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = String.format(Locale.US, "%.3f €/L", activePoint.priceEur) +
                                    if (activePoint.isForecast) String.format(Locale.US, " (±%.3f)", activePoint.bandHalfWidthEur) else "",
                                color = ChartTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = String.format(Locale.US, "%+.3f €/L", diffVsToday),
                                color = diffColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isEurosMode) {
                                    String.format(Locale.US, "%+.2fL / %d€", diffLiters, f.fillBudgetEur.toInt())
                                } else {
                                    String.format(Locale.US, "%+.2f€ / %dL", diffTank, f.tankLiters.toInt())
                                },
                                color = diffColor,
                                fontSize = 11.sp
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatMiniColumn(
                            label = "ΧΑΜΗΛΟ",
                            value = String.format(Locale.US, "%.3f€", histMin),
                            valueColor = ChartGreen,
                            modifier = Modifier.weight(1f),
                            alignment = Alignment.Start
                        )
                        StatMiniColumn(
                            label = anchorShortTitle,
                            value = String.format(Locale.US, "%.3f€", todayPoint.priceEur),
                            valueColor = ChartTextPrimary,
                            modifier = Modifier.weight(1f),
                            alignment = Alignment.CenterHorizontally
                        )
                        StatMiniColumn(
                            label = "ΥΨΗΛΟ",
                            value = String.format(Locale.US, "%.3f€", histMax),
                            valueColor = ChartRed,
                            modifier = Modifier.weight(1f),
                            alignment = Alignment.CenterHorizontally
                        )
                        StatMiniColumn(
                            label = "ΣΤΟΧΟΣ +5Μ",
                            value = String.format(Locale.US, "%.3f€", lastPoint.priceEur),
                            valueColor = forecastColor,
                            modifier = Modifier.weight(1f),
                            alignment = Alignment.End
                        )
                    }
                }
            }

            // Main Canvas Chart
            val density = LocalDensity.current
            val yLabelPaint = remember(density, theme) {
                Paint().apply {
                    isAntiAlias = true
                    color = ChartTextSecondary.toArgb()
                    textSize = with(density) { 10.sp.toPx() }
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
            }
            val xLabelPaint = remember(density, theme) {
                Paint().apply {
                    isAntiAlias = true
                    color = ChartTextSecondary.toArgb()
                    textSize = with(density) { 9.5.sp.toPx() }
                    textAlign = Paint.Align.CENTER
                }
            }
            val todayTagPaint = remember(density, theme) {
                Paint().apply {
                    isAntiAlias = true
                    color = ChartHistoryBlue.toArgb()
                    textSize = with(density) { 9.sp.toPx() }
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            }
            val endTagPaint = remember(density, forecastColor) {
                Paint().apply {
                    isAntiAlias = true
                    color = forecastColor.toArgb()
                    textSize = with(density) { 10.sp.toPx() }
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            }

            val leftPadPx = with(density) { 42.dp.toPx() }
            val rightPadPx = with(density) { 12.dp.toPx() }
            val topPadPx = with(density) { 18.dp.toPx() }
            val bottomPadPx = with(density) { 22.dp.toPx() }

            fun resolveIndexFromX(touchX: Float, totalWidth: Float): Int {
                val plotW = max(1f, totalWidth - leftPadPx - rightPadPx)
                val norm = ((touchX - leftPadPx) / plotW).coerceIn(0f, 1f)
                return (norm * (points.size - 1)).roundToInt().coerceIn(0, points.size - 1)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp)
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
                    .drawWithCache {
                        val canvasW = size.width
                        val canvasH = size.height
                        val plotLeft = leftPadPx
                        val plotRight = canvasW - rightPadPx
                        val plotTop = topPadPx
                        val plotBottom = canvasH - bottomPadPx
                        val plotW = max(1f, plotRight - plotLeft)
                        val plotH = max(1f, plotBottom - plotTop)

                        var rawMin = Double.POSITIVE_INFINITY
                        var rawMax = Double.NEGATIVE_INFINITY
                        for (p in points) {
                            rawMin = min(rawMin, p.priceEur - p.bandHalfWidthEur)
                            rawMax = max(rawMax, p.priceEur + p.bandHalfWidthEur)
                        }
                        val dataSpan = max(0.020, rawMax - rawMin)
                        val paddedMin = rawMin - dataSpan * 0.18
                        val paddedMax = rawMax + dataSpan * 0.20
                        val paddedSpan = paddedMax - paddedMin
                        val minRealisticSpan = 0.150
                        val yMid = (paddedMin + paddedMax) / 2.0
                        val ySpan = max(minRealisticSpan, paddedSpan)
                        val yMin = if (paddedSpan < minRealisticSpan) yMid - ySpan * 0.48 else paddedMin

                        fun xFor(index: Int): Float =
                            plotLeft + (index.toFloat() / max(1, points.size - 1).toFloat()) * plotW

                        fun yFor(price: Double): Float {
                            val frac = ((price - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
                            return plotBottom - frac * plotH
                        }

                        val todayX = xFor(todayIdx)
                        val forecastZoneBrush = Brush.horizontalGradient(
                            colors = listOf(
                                forecastColor.copy(alpha = 0.09f),
                                forecastColor.copy(alpha = 0.02f)
                            ),
                            startX = todayX,
                            endX = plotRight
                        )

                        val gridSteps = 4
                        val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        val todayDash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        val boundStroke = Stroke(
                            width = 0.9.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 5f), 0f)
                        )
                        val histStroke = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val fcStroke = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 7f), 0f)
                        )

                        val hasForecastBand = lastHistIdx < points.size - 1
                        val bandPath = Path()
                        val upperLine = Path()
                        val lowerLine = Path()
                        if (hasForecastBand) {
                            val startX = xFor(lastHistIdx)
                            val startY = yFor(points[lastHistIdx].priceEur)
                            bandPath.moveTo(startX, startY)
                            upperLine.moveTo(startX, startY)
                            lowerLine.moveTo(startX, startY)
                            for (i in (lastHistIdx + 1) until points.size) {
                                val px = xFor(i)
                                val pyHigh = yFor(points[i].priceEur + points[i].bandHalfWidthEur)
                                bandPath.lineTo(px, pyHigh)
                                upperLine.lineTo(px, pyHigh)
                            }
                            for (i in (points.size - 1) downTo (lastHistIdx + 1)) {
                                val px = xFor(i)
                                val pyLow = yFor(points[i].priceEur - points[i].bandHalfWidthEur)
                                bandPath.lineTo(px, pyLow)
                            }
                            bandPath.close()
                            for (i in (lastHistIdx + 1) until points.size) {
                                val px = xFor(i)
                                val pyLow = yFor(points[i].priceEur - points[i].bandHalfWidthEur)
                                lowerLine.lineTo(px, pyLow)
                            }
                        }

                        val bandFillBrush = Brush.verticalGradient(
                            colors = listOf(
                                forecastColor.copy(alpha = 0.14f),
                                forecastColor.copy(alpha = 0.03f)
                            ),
                            startY = plotTop,
                            endY = plotBottom
                        )

                        fun buildSmoothPath(startIndex: Int, endIndex: Int): Path {
                            val p = Path()
                            if (endIndex < startIndex) return p
                            var prevX = xFor(startIndex)
                            var prevY = yFor(points[startIndex].priceEur)
                            p.moveTo(prevX, prevY)
                            for (i in (startIndex + 1)..endIndex) {
                                val curX = xFor(i)
                                val curY = yFor(points[i].priceEur)
                                val ctrlX = (prevX + curX) * 0.5f
                                p.cubicTo(ctrlX, prevY, ctrlX, curY, curX, curY)
                                prevX = curX
                                prevY = curY
                            }
                            return p
                        }

                        val histPath = buildSmoothPath(0, lastHistIdx)
                        val histFillPath = Path().apply {
                            addPath(histPath)
                            lineTo(xFor(lastHistIdx), plotBottom)
                            lineTo(xFor(0), plotBottom)
                            close()
                        }
                        val histFillBrush = Brush.verticalGradient(
                            colors = listOf(
                                ChartHistoryBlue.copy(alpha = 0.28f),
                                ChartHistoryBlue.copy(alpha = 0.0f)
                            ),
                            startY = plotTop,
                            endY = plotBottom
                        )
                        val fcPath = if (hasForecastBand) buildSmoothPath(lastHistIdx, points.size - 1) else Path()

                        val todayCenter = Offset(todayX, yFor(todayPoint.priceEur))
                        val day3Idx = points.indexOfFirst { it.dayOffset == 3 }
                        val day3Center = if (day3Idx > 0) Offset(xFor(day3Idx), yFor(points[day3Idx].priceEur)) else null
                        val lastIdx = points.size - 1
                        val lastCenter = Offset(xFor(lastIdx), yFor(lastPoint.priceEur))
                        val bandTopY = yFor(lastPoint.priceEur + lastPoint.bandHalfWidthEur)
                        val endLabelY = (min(lastCenter.y, bandTopY) - 7.dp.toPx()).coerceIn(plotTop + 10.dp.toPx(), plotBottom - 6.dp.toPx())
                        val endLabelStr = String.format(Locale.US, "%.3f€", lastPoint.priceEur)

                        val tickIndices = listOf(
                            0,
                            (todayIdx / 2).coerceIn(1, max(1, todayIdx - 1)),
                            todayIdx,
                            lastIdx
                        ).distinct()
                        val tickY = plotBottom + 14.dp.toPx()
                        val minGapPx = 38.dp.toPx()
                        val lastTickX = (plotRight - 10.dp.toPx()).coerceAtLeast(plotLeft + 14.dp.toPx())
                        val tickLabels = tickIndices.map { ti ->
                            val pt = points[ti]
                            val lbl = when (pt.dayOffset) {
                                0 -> pt.shortLabel
                                5 -> "+5μ"
                                else -> pt.shortLabel
                            }
                            val rawX = xFor(ti)
                            val tx = when {
                                ti == lastIdx -> lastTickX
                                ti == todayIdx && (lastTickX - rawX) < minGapPx -> (lastTickX - minGapPx).coerceAtLeast(plotLeft + 14.dp.toPx())
                                else -> rawX.coerceIn(plotLeft + 14.dp.toPx(), plotRight - 14.dp.toPx())
                            }
                            lbl to tx
                        }

                        val gridItems = (0..gridSteps).map { s ->
                            val frac = s.toFloat() / gridSteps.toFloat()
                            val yVal = yMin + (1.0 - frac.toDouble()) * ySpan
                            val yPx = plotTop + frac * plotH
                            Triple(yPx, String.format(Locale.US, "%.3f", yVal), s == gridSteps)
                        }

                        onDrawBehind {
                            drawRect(
                                brush = forecastZoneBrush,
                                topLeft = Offset(todayX, plotTop),
                                size = Size(max(0f, plotRight - todayX), plotH)
                            )

                            gridItems.forEach { (yPx, labelTxt, isBottom) ->
                                drawLine(
                                    color = theme.chartGridLine,
                                    start = Offset(plotLeft, yPx),
                                    end = Offset(plotRight, yPx),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = if (isBottom) null else gridDash
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    labelTxt,
                                    2.dp.toPx(),
                                    yPx + 3.5.dp.toPx(),
                                    yLabelPaint
                                )
                            }

                            drawLine(
                                color = ChartHistoryBlue.copy(alpha = 0.55f),
                                start = Offset(todayX, plotTop),
                                end = Offset(todayX, plotBottom),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = todayDash
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                anchorDividerLabel,
                                todayX,
                                plotTop - 5.dp.toPx(),
                                todayTagPaint
                            )

                            if (hasForecastBand) {
                                drawPath(path = bandPath, brush = bandFillBrush)
                                drawPath(path = upperLine, color = forecastColor.copy(alpha = 0.24f), style = boundStroke)
                                drawPath(path = lowerLine, color = forecastColor.copy(alpha = 0.24f), style = boundStroke)
                            }

                            drawPath(path = histFillPath, brush = histFillBrush)
                            drawPath(path = histPath, color = ChartHistoryBlue, style = histStroke)

                            if (hasForecastBand) {
                                drawPath(path = fcPath, color = forecastColor, style = fcStroke)
                            }

                            drawCircle(color = ChartHistoryBlue.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = todayCenter)
                            drawCircle(color = ChartHistoryBlue, radius = 4.dp.toPx(), center = todayCenter)
                            drawCircle(color = theme.chartDotCore, radius = 1.8.dp.toPx(), center = todayCenter)

                            day3Center?.let { c3 ->
                                drawCircle(color = forecastColor, radius = 3.0.dp.toPx(), center = c3)
                            }

                            drawCircle(color = forecastColor.copy(alpha = 0.28f), radius = 6.5.dp.toPx(), center = lastCenter)
                            drawCircle(color = forecastColor, radius = 3.8.dp.toPx(), center = lastCenter)
                            drawCircle(color = theme.chartDotCore, radius = 1.6.dp.toPx(), center = lastCenter)

                            val activeSel = selectedIdx
                            if (activeSel == null) {
                                drawContext.canvas.nativeCanvas.drawText(endLabelStr, plotRight, endLabelY, endTagPaint)
                            } else if (activeSel in points.indices) {
                                val sp = points[activeSel]
                                val sx = xFor(activeSel)
                                val sy = yFor(sp.priceEur)
                                val selCol = if (sp.isForecast) forecastColor else ChartHistoryBlue
                                drawLine(
                                    color = theme.chartCrosshair,
                                    start = Offset(sx, plotTop),
                                    end = Offset(sx, plotBottom),
                                    strokeWidth = 1.1.dp.toPx()
                                )
                                drawCircle(color = selCol.copy(alpha = 0.30f), radius = 9.dp.toPx(), center = Offset(sx, sy))
                                drawCircle(color = selCol, radius = 4.8.dp.toPx(), center = Offset(sx, sy))
                                drawCircle(color = theme.chartDotCore, radius = 2.2.dp.toPx(), center = Offset(sx, sy))
                            }

                            tickLabels.forEach { (lbl, tx) ->
                                drawContext.canvas.nativeCanvas.drawText(lbl, tx, tickY, xLabelPaint)
                            }
                        }
                    }
            )

            HorizontalDivider(color = ChartGlassBorder)

            // Legend row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDotItem(color = ChartHistoryBlue, label = "25ημ ιστορικό")
                LegendDotItem(color = forecastColor, label = "+5ημ πρόβλεψη")
                LegendDotItem(color = forecastColor.copy(alpha = 0.45f), label = "±0.85 MAE")
            }

            // Bottom helper & transparency note
            val modelHorizonNote = "Άμεσο μοντέλο ${f.modelVersionLabel} έως +5μ · Σύρε ή πάτα στο γράφημα για ημερήσιες τιμές."
            Text(
                text = if (isEurosMode) {
                    String.format(
                        Locale.US,
                        "Εκτίμηση 5ημέρου: %+.2fL στα %d€ · %s",
                        delta10dLiters,
                        f.fillBudgetEur.toInt(),
                        modelHorizonNote
                    )
                } else {
                    String.format(
                        Locale.US,
                        "Εκτίμηση 5ημέρου: %+.2f€ στα %dL · %s",
                        delta10dTank,
                        f.tankLiters.toInt(),
                        modelHorizonNote
                    )
                },
                color = ChartTextSecondary.copy(alpha = 0.88f),
                fontSize = 10.sp,
                lineHeight = 13.sp
            )
        }
    }
}

@Composable
private fun StatMiniColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.Start
) {
    val theme = LocalFuelSenseTheme.current
    Column(modifier = modifier, horizontalAlignment = alignment) {
        Text(
            text = label,
            color = theme.textSecondary,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun LegendDotItem(color: Color, label: String) {
    val theme = LocalFuelSenseTheme.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = theme.textSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}
