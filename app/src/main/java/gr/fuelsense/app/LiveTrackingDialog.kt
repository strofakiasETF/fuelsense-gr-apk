package gr.fuelsense.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeMap

private enum class AccuracyTab {
    LIVE,
    BACKTEST_30D
}

@Composable
fun LiveTrackingDialog(
    tankLiters: Double,
    fuelType: FuelType = FuelType.UNLEADED_95,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val theme = LocalFuelSenseTheme.current

    var activeTab by remember { mutableStateOf(AccuracyTab.LIVE) }
    var liveWindowDays by remember { mutableStateOf(21) }
    var horizonFilter by remember { mutableStateOf<Int?>(null) }

    var liveReport by remember(fuelType) { mutableStateOf<LiveTrackingReport?>(null) }
    var backtestReport by remember(fuelType) { mutableStateOf<LiveTrackingReport?>(null) }
    var backtestLoading by remember(fuelType) { mutableStateOf(false) }
    var backtestUnavailable by remember(fuelType) { mutableStateOf(false) }
    var copiedNotice by remember(fuelType) { mutableStateOf(false) }

    // Load Live report whenever period selector or fuel changes (21d / 30d / 90d)
    LaunchedEffect(liveWindowDays, fuelType) {
        copiedNotice = false
        liveReport = withContext(Dispatchers.IO) {
            val hist = LocalCacheAndBackupStore.loadMarketHistory(context, fuelType)
            val retailMap = hist?.retail ?: TreeMap<LocalDate, Double>()
            ForecastHistoryStore.evaluateDetailedReport(
                context = context,
                retailRaw = retailMap,
                windowDays = liveWindowDays,
                maxEntries = Int.MAX_VALUE,
                fuelType = fuelType
            )
        }
    }

    // Lazily compute strictly out-of-sample 30-day rolling backtest when user opens Backtest tab
    LaunchedEffect(activeTab, fuelType) {
        copiedNotice = false
        if (activeTab == AccuracyTab.BACKTEST_30D && backtestReport == null && !backtestUnavailable) {
            backtestLoading = true
            val computed = withContext(Dispatchers.IO) {
                val hist = LocalCacheAndBackupStore.loadMarketHistory(context, fuelType)
                if (hist == null) {
                    null
                } else {
                    OnDeviceTrainer.evaluateRecentBacktest(
                        retailRaw = hist.retail,
                        brentRaw = hist.brent,
                        rbobRaw = hist.rbob,
                        fxRaw = hist.fx,
                        days = 30,
                        fuelType = fuelType
                    )
                }
            }
            backtestReport = computed
            backtestUnavailable = (computed == null)
            backtestLoading = false
        }
    }

    val isBacktestTab = activeTab == AccuracyTab.BACKTEST_30D
    val currentReport = if (isBacktestTab) backtestReport else liveReport
    val shortFmt = remember { DateTimeFormatter.ofPattern("dd/MM") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(22.dp),
            color = theme.dialogBg,
            border = BorderStroke(1.dp, theme.cardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ΕΛΕΓΧΟΣ ΑΚΡΙΒΕΙΑΣ · ${fuelType.upperShortLabel}",
                            color = theme.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "Live καταγραφές & αναδρομικός έλεγχος 30 ημερών",
                            color = theme.textSecondary,
                            fontSize = 10.5.sp,
                            lineHeight = 13.5.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Κλείσιμο",
                            tint = theme.textSecondary
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Mode Tabs: LIVE (Real Logs) vs BACKTEST 30D (Retrospective Out-of-Sample)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = theme.innerSurface,
                    border = BorderStroke(1.dp, theme.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val tabs = listOf(
                            AccuracyTab.LIVE to "Live Έλεγχος",
                            AccuracyTab.BACKTEST_30D to "Backtest 30μ"
                        )
                        tabs.forEach { (tab, label) ->
                            val selected = activeTab == tab
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable {
                                        activeTab = tab
                                        copiedNotice = false
                                    },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) theme.accentPrimary.copy(alpha = 0.20f) else Color.Transparent,
                                border = if (selected) BorderStroke(1.dp, theme.accentPrimary.copy(alpha = 0.7f)) else null
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) theme.accentPrimary else theme.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                // Period Selector (21d / 30d / 90d) for Live Tab
                if (!isBacktestTab) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Περίοδος:",
                            color = theme.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        listOf(21, 30, 90).forEach { daysOpt ->
                            val selected = liveWindowDays == daysOpt
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { liveWindowDays = daysOpt },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) theme.accentPrimary.copy(alpha = 0.18f) else theme.cardBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) theme.accentPrimary else theme.cardBorder
                                )
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${daysOpt}μ",
                                        color = if (selected) theme.accentPrimary else theme.textSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                if (isBacktestTab && backtestLoading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(color = theme.accentPrimary, strokeWidth = 2.5.dp)
                            Text(
                                text = "Αναδρομικός έλεγχος τελευταίων 30 ημερών...",
                                color = theme.textSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                } else if (isBacktestTab && backtestUnavailable) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = theme.cardBg,
                            border = BorderStroke(1.dp, theme.cardBorder)
                        ) {
                            Text(
                                text = "Δεν βρέθηκε ακόμα τοπικό ιστορικό 2ετίας στη συσκευή. Κάνε μία ανανέωση από την αρχική οθόνη και άνοιξε ξανά τον Έλεγχο Ακρίβειας.",
                                color = theme.textSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else if (currentReport == null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = theme.accentPrimary, strokeWidth = 2.5.dp)
                    }
                } else {
                    val r = currentReport
                    val filteredEntries = remember(r.recentEntries, horizonFilter) {
                        if (horizonFilter == null) r.recentEntries
                        else r.recentEntries.filter { it.horizonDays == horizonFilter }
                    }
                    val periodLabel = remember(r.firstRecordDateIso, r.lastRecordDateIso) {
                        if (r.firstRecordDateIso != null && r.lastRecordDateIso != null) {
                            val d1 = runCatching { LocalDate.parse(r.firstRecordDateIso).format(shortFmt) }.getOrDefault(r.firstRecordDateIso)
                            val d2 = runCatching { LocalDate.parse(r.lastRecordDateIso).format(shortFmt) }.getOrDefault(r.lastRecordDateIso)
                            "$d1 – $d2"
                        } else null
                    }

                    val (badgeTag, badgeColor, bannerTitle, bannerNote) = if (isBacktestTab) {
                        val bColor = when {
                            r.decisionHitRatePct >= 70.0 && r.decisionMaeEurL <= 0.010 -> theme.accentGreen
                            r.decisionHitRatePct >= 60.0 && r.decisionMaeEurL <= 0.015 -> theme.accentAmber
                            else -> theme.accentRed
                        }
                        QuadBanner(
                            tag = "BACKTEST · ΑΝΑΔΡΟΜΙΚΟΣ ΕΛΕΓΧΟΣ",
                            color = bColor,
                            title = "ΤΕΛΕΥΤΑΙΕΣ ${r.trackedDays} ΜΕΡΕΣ" + (periodLabel?.let { " ($it)" } ?: ""),
                            note = "Αυστηρός out-of-sample έλεγχος (χωρίς χρήση μελλοντικών τιμών) σε κάθε μέρα του τελευταίου μήνα — ακόμα και τις μέρες που δεν άνοιξες την εφαρμογή."
                        )
                    } else {
                        val (vTitle, vNote, vCol) = when {
                            r.trackedDays < r.minDecisionDays || r.decisionEvaluatedCount < 10 -> Triple(
                                "ΣΥΛΛΟΓΗ ΔΕΔΟΜΕΝΩΝ (${r.trackedDays}/${r.minDecisionDays} ελάχ. μέρες)",
                                "Πραγματικές καταγραφές από τα ανοίγματά σου (0 παρασκήνιο). Άνοιγε 1 φορά τη μέρα για 2–3 εβδομάδες πριν αλλάξεις αλγόριθμο.",
                                theme.accentPrimary
                            )
                            r.decisionHitRatePct >= 70.0 && r.decisionMaeEurL <= 0.010 -> Triple(
                                "ΕΠΙΒΕΒΑΙΩΜΕΝΗ ΑΚΡΙΒΕΙΑ",
                                "Η πραγματική απόδοση συμφωνεί με το backtest. Δεν χρειάζεται αλλαγή στον αλγόριθμο.",
                                theme.accentGreen
                            )
                            r.decisionHitRatePct >= 60.0 && r.decisionMaeEurL <= 0.015 -> Triple(
                                "ΟΡΙΑΚΗ ΑΠΟΔΟΣΗ",
                                "Καλό σφάλμα αλλά με περιθώριο βελτίωσης — κάνε «Αντιγραφή αναφοράς» για έλεγχο βαρών.",
                                theme.accentAmber
                            )
                            else -> Triple(
                                "ΑΠΟΚΛΙΣΗ ΑΠΟ BACKTEST",
                                "Η πραγματική ακρίβεια είναι χαμηλότερη από την αναμενόμενη — κάνε «Αντιγραφή αναφοράς» για ρύθμιση.",
                                theme.accentRed
                            )
                        }
                        QuadBanner(
                            tag = "LIVE · ΠΡΑΓΜΑΤΙΚΕΣ ΚΑΤΑΓΡΑΦΕΣ (${r.targetDays}Μ)",
                            color = vCol,
                            title = vTitle,
                            note = vNote
                        )
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 1. Mode Badge + Progress / Verdict Card
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = theme.innerSurface,
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(11.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(badgeColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = badgeTag,
                                                color = badgeColor,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        if (!isBacktestTab) {
                                            Text(
                                                text = "${r.trackedDays}/${r.targetDays}μ",
                                                color = theme.textPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = bannerTitle,
                                        color = theme.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (!isBacktestTab) {
                                        val progress = (r.trackedDays.toFloat() / r.targetDays.toFloat()).coerceIn(0f, 1f)
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(3.dp)),
                                            color = badgeColor,
                                            trackColor = theme.cardBorder
                                        )
                                    }
                                    Text(
                                        text = bannerNote,
                                        color = theme.textSecondary,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp
                                    )
                                    if (!isBacktestTab && r.pendingCount > 0) {
                                        Text(
                                            text = "Αναμένουν επιβεβαίωση: ${r.pendingCount} προβλέψεις (μόλις δημοσιευτεί ο Μ.Ο. των επόμενων ημερών).",
                                            color = theme.textSecondary.copy(alpha = 0.85f),
                                            fontSize = 10.sp,
                                            lineHeight = 13.sp
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Decision Summary KPIs (+2d & +3d)
                        item {
                            val tankErr = r.decisionMaeEurL * tankLiters
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LiveKpiTile(
                                    modifier = Modifier.weight(1f),
                                    label = "ΦΟΡΑ (+2/+3Μ)",
                                    value = if (r.decisionDirectionEvaluated > 0) {
                                        String.format(Locale.US, "%.0f%%", r.decisionHitRatePct)
                                    } else "—",
                                    sub = if (r.decisionDirectionEvaluated > 0) {
                                        "${r.decisionDirectionHits}/${r.decisionDirectionEvaluated} επιτ."
                                    } else "αναμονή",
                                    valueColor = when {
                                        r.decisionDirectionEvaluated == 0 -> theme.textSecondary
                                        r.decisionHitRatePct >= 70.0 -> theme.accentGreen
                                        r.decisionHitRatePct >= 60.0 -> theme.accentAmber
                                        else -> theme.accentRed
                                    }
                                )
                                LiveKpiTile(
                                    modifier = Modifier.weight(1f),
                                    label = if (isBacktestTab) "MAE 30ΗΜ" else "LIVE MAE",
                                    value = if (r.decisionEvaluatedCount > 0) {
                                        String.format(Locale.US, "±%.3f€", r.decisionMaeEurL)
                                    } else "—",
                                    sub = "${r.decisionEvaluatedCount} αξιολ.",
                                    valueColor = when {
                                        r.decisionEvaluatedCount == 0 -> theme.textSecondary
                                        r.decisionMaeEurL <= 0.008 -> theme.accentGreen
                                        r.decisionMaeEurL <= 0.013 -> theme.accentAmber
                                        else -> theme.accentRed
                                    }
                                )
                                LiveKpiTile(
                                    modifier = Modifier.weight(1f),
                                    label = "ΣΦΑΛΜΑ / ${tankLiters.toInt()}L",
                                    value = if (r.decisionEvaluatedCount > 0) {
                                        String.format(Locale.US, "±%.2f€", tankErr)
                                    } else "—",
                                    sub = "ανά γέμισμα",
                                    valueColor = theme.textPrimary
                                )
                            }
                        }

                        // 3. Per-horizon breakdown table
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = theme.cardBg,
                                border = BorderStroke(1.dp, theme.cardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(11.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = if (isBacktestTab) {
                                            "ΑΝΑΛΥΤΙΚΑ ΑΝΑ ΟΡΙΖΟΝΤΑ (30 ΗΜΕΡΕΣ VS 2ΕΤΙΑ)"
                                        } else {
                                            "ΑΝΑΛΥΤΙΚΑ ΑΝΑ ΟΡΙΖΟΝΤΑ (LIVE VS BACKTEST)"
                                        },
                                        color = theme.textSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.5.sp
                                    )
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text("Ορίζ.", color = theme.textSecondary, fontSize = 10.sp, modifier = Modifier.weight(0.75f))
                                        Text("N", color = theme.textSecondary, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                                        Text("Φορά", color = theme.textSecondary, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
                                        Text(
                                            text = if (isBacktestTab) "MAE 30μ" else "Live MAE",
                                            color = theme.textSecondary,
                                            fontSize = 10.sp,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1.15f)
                                        )
                                        Text(
                                            text = if (isBacktestTab) "2ετία" else "Backtest",
                                            color = theme.textSecondary,
                                            fontSize = 10.sp,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1.05f)
                                        )
                                    }
                                    HorizontalDivider(color = theme.cardBorder)
                                    r.horizonMetrics.forEach { hm ->
                                        val maeColor = when {
                                            hm.evaluatedCount == 0 -> theme.textSecondary
                                            hm.realizedMaeEurL <= hm.backtestMaeEurL * 1.35 -> theme.accentGreen
                                            hm.realizedMaeEurL <= hm.backtestMaeEurL * 1.80 -> theme.accentAmber
                                            else -> theme.accentRed
                                        }
                                        val dirColor = when {
                                            hm.directionEvaluated == 0 -> theme.textSecondary
                                            hm.hitRatePct >= 70.0 -> theme.accentGreen
                                            hm.hitRatePct >= 55.0 -> theme.accentAmber
                                            else -> theme.accentRed
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "+${hm.horizonDays}μ",
                                                color = theme.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(0.75f)
                                            )
                                            Text(
                                                text = "${hm.evaluatedCount}",
                                                color = theme.textSecondary,
                                                fontSize = 11.sp,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(0.55f)
                                            )
                                            Text(
                                                text = if (hm.directionEvaluated > 0) String.format(Locale.US, "%.0f%%", hm.hitRatePct) else "—",
                                                color = dirColor,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(0.95f)
                                            )
                                            Text(
                                                text = if (hm.evaluatedCount > 0) String.format(Locale.US, "±%.4f", hm.realizedMaeEurL) else "—",
                                                color = maeColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1.15f)
                                            )
                                            Text(
                                                text = String.format(Locale.US, "±%.4f", hm.backtestMaeEurL),
                                                color = theme.textSecondary,
                                                fontSize = 10.5.sp,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1.05f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Entries Header + Horizon Filter Chips
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = "ΑΞΙΟΛΟΓΗΣΕΙΣ ΠΕΡΙΟΔΟΥ (${filteredEntries.size}/${r.recentEntries.size})",
                                    color = theme.textSecondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    val filterOpts = listOf<Pair<Int?, String>>(
                                        null to "Όλοι",
                                        1 to "+1μ",
                                        2 to "+2μ",
                                        3 to "+3μ",
                                        5 to "+5μ"
                                    )
                                    filterOpts.forEach { (opt, lbl) ->
                                        val active = horizonFilter == opt
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { horizonFilter = opt },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (active) theme.accentPrimary.copy(alpha = 0.18f) else theme.cardBg,
                                            border = BorderStroke(1.dp, if (active) theme.accentPrimary else theme.cardBorder)
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = lbl,
                                                    color = if (active) theme.accentPrimary else theme.textSecondary,
                                                    fontSize = 10.sp,
                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredEntries.isEmpty()) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = theme.cardBg,
                                    border = BorderStroke(1.dp, theme.cardBorder)
                                ) {
                                    Text(
                                        text = if (isBacktestTab) {
                                            "Δεν υπάρχουν αξιολογήσεις για αυτό το φίλτρο."
                                        } else {
                                            "Η σημερινή πρόβλεψη καταγράφηκε. Μόλις περάσουν 1–3 ημέρες και δημοσιευτεί ο Μ.Ο. Ελλάδας, θα εμφανιστούν εδώ οι πρώτες συγκρίσεις. Για άμεση εικόνα του τελευταίου μήνα, δες την καρτέλα «Backtest 30μ»."
                                        },
                                        color = theme.textSecondary,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        modifier = Modifier.padding(11.dp)
                                    )
                                }
                            }
                        } else {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp)
                                ) {
                                    Text("Ημ/νία", color = theme.textSecondary, fontSize = 9.5.sp, modifier = Modifier.weight(1.05f))
                                    Text("Πρόβλ.", color = theme.textSecondary, fontSize = 9.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
                                    Text("Πραγμ.", color = theme.textSecondary, fontSize = 9.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
                                    Text("Σφάλμα", color = theme.textSecondary, fontSize = 9.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
                                    Text("Φορά", color = theme.textSecondary, fontSize = 9.5.sp, textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
                                }
                            }
                            items(filteredEntries) { entry ->
                                val refLbl = remember(entry.refDateIso) {
                                    runCatching { LocalDate.parse(entry.refDateIso).format(shortFmt) }.getOrDefault(entry.refDateIso)
                                }
                                val (statusGlyph, statusCol) = when (entry.directionHit) {
                                    true -> "✓" to theme.accentGreen
                                    false -> "✗" to theme.accentRed
                                    null -> "·" to theme.textSecondary
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(9.dp),
                                    color = theme.cardBg,
                                    border = BorderStroke(0.8.dp, theme.cardBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "$refLbl (+${entry.horizonDays}μ)",
                                            color = theme.textPrimary,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1.05f)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%+.3f", entry.predictedDeltaEurL),
                                            color = if (entry.predictedDeltaEurL <= -0.0005) theme.accentGreen else if (entry.predictedDeltaEurL >= 0.0005) theme.accentRed else theme.textSecondary,
                                            fontSize = 10.5.sp,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(0.95f)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%+.3f", entry.actualDeltaEurL),
                                            color = if (entry.actualDeltaEurL <= -0.0005) theme.accentGreen else if (entry.actualDeltaEurL >= 0.0005) theme.accentRed else theme.textSecondary,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(0.95f)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%.3f", entry.absErrorEurL),
                                            color = theme.textSecondary,
                                            fontSize = 10.5.sp,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(0.85f)
                                        )
                                        Text(
                                            text = statusGlyph,
                                            color = statusCol,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.width(34.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = theme.cardBorder)
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val txt = ForecastHistoryStore.buildShareableReportText(
                                        report = r,
                                        tankLiters = tankLiters,
                                        isBacktest = isBacktestTab,
                                        fuelType = fuelType
                                    )
                                    clipboard.setText(AnnotatedString(txt))
                                    copiedNotice = true
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (copiedNotice) theme.accentGreen.copy(alpha = 0.18f) else theme.innerSurface,
                            border = BorderStroke(1.dp, if (copiedNotice) theme.accentGreen else theme.cardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (copiedNotice) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = theme.accentGreen,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    text = if (copiedNotice) "Αντιγράφηκε!" else "Αντιγραφή αναφοράς",
                                    color = if (copiedNotice) theme.accentGreen else theme.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Button(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.accentPrimary,
                                contentColor = theme.onAccent
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "Κλείσιμο",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class QuadBanner(
    val tag: String,
    val color: Color,
    val title: String,
    val note: String
)

@Composable
private fun LiveKpiTile(
    modifier: Modifier,
    label: String,
    value: String,
    sub: String,
    valueColor: Color
) {
    val theme = LocalFuelSenseTheme.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = theme.cardBg,
        border = BorderStroke(1.dp, theme.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = theme.textSecondary,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = value,
                color = valueColor,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = sub,
                color = theme.textSecondary.copy(alpha = 0.85f),
                fontSize = 9.5.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
