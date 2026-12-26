package gr.fuelsense.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.sign

object ForecastHistoryStore {
    private const val PREFS = "fuelsense_forecast_history_v1"
    private const val KEY_FORECAST_LOG = "forecast_log_json"
    private const val KEY_LOCAL_MODEL_JSON = "local_trained_model_v6_json"
    private const val KEY_LOCAL_MODEL_AT_MS = "local_trained_model_v6_trained_at_ms"
    private const val KEY_STATION_HISTORY = "station_price_history_json"

    private const val MAX_LOG_DAYS = 90

    private fun logKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_FORECAST_LOG else "forecast_log_${fuelType.storageKey}_json"

    private fun modelJsonKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_LOCAL_MODEL_JSON else "local_trained_model_v6_${fuelType.storageKey}_json"

    private fun modelAtKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_LOCAL_MODEL_AT_MS else "local_trained_model_v6_${fuelType.storageKey}_trained_at_ms"

    private fun stationHistKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_STATION_HISTORY else "station_price_history_${fuelType.storageKey}_json" 
    private const val MAX_STATION_POINTS_PER_STATION = 12

    private val BACKTEST_MAE_BY_HORIZON = mapOf(
        1 to 0.0021,
        2 to 0.0040,
        3 to 0.0062,
        5 to 0.0116
    )

    fun recordForecast(
        context: Context,
        refDate: LocalDate,
        baseRetailEur: Double,
        pred1d: Double?,
        pred2d: Double?,
        pred3d: Double?,
        pred5d: Double?,
        anchorDate: LocalDate? = null,
        anchorRetailEur: Double? = null,
        lagDays: Int = 0,
        signalName: String? = null,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        if (baseRetailEur !in 0.80..3.50) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = loadLogMap(prefs, fuelType)
        val key = refDate.toString()
        val obj = JSONObject().apply {
            put("schema", 2)
            put("baseRetail", baseRetailEur)
            anchorDate?.let { put("anchorDate", it.toString()) }
            anchorRetailEur?.let { put("anchorRetail", it) }
            put("lagDays", lagDays)
            signalName?.let { put("signal", it) }
            pred1d?.let { put("p1", it) }
            pred2d?.let { put("p2", it) }
            pred3d?.let { put("p3", it) }
            pred5d?.let { put("p5", it) }
        }
        map[key] = obj

        // Retain only the latest MAX_LOG_DAYS entries
        val sortedKeys = map.keys.sorted()
        val keepKeys = if (sortedKeys.size > MAX_LOG_DAYS) {
            sortedKeys.takeLast(MAX_LOG_DAYS)
        } else {
            sortedKeys
        }
        val out = JSONObject()
        keepKeys.forEach { k -> out.put(k, map[k]) }
        prefs.edit().putString(logKey(fuelType), out.toString()).apply()
    }

    fun evaluateDetailedReport(
        context: Context,
        retailRaw: TreeMap<LocalDate, Double>,
        windowDays: Int = 21,
        maxEntries: Int = Int.MAX_VALUE,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): LiveTrackingReport {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = loadLogMap(prefs, fuelType)
        val today = LocalDate.now(GeoMatchUtils.ATHENS_ZONE)
        val lastPublishedDate = if (retailRaw.isNotEmpty()) retailRaw.lastKey() else null
        val safeWindow = windowDays.coerceIn(7, MAX_LOG_DAYS)
        val cutoffDate = today.minusDays(safeWindow.toLong())

        val validDates = mutableListOf<LocalDate>()
        var pendingCount = 0

        data class HorizonAccum(
            var evalCount: Int = 0,
            var dirEval: Int = 0,
            var dirHits: Int = 0,
            var absErrSum: Double = 0.0
        )
        val horizonsList = listOf(1, 2, 3, 5)
        val accMap = horizonsList.associateWith { HorizonAccum() }
        val entriesList = mutableListOf<LiveEvalEntry>()

        for ((dateStr, obj) in map) {
            val refDate = try {
                LocalDate.parse(dateStr)
            } catch (_: Exception) {
                continue
            }
            if (refDate.isBefore(cutoffDate)) continue
            val baseRet = obj.optDouble("baseRetail", Double.NaN)
            if (baseRet.isNaN() || baseRet <= 0.0) continue

            validDates.add(refDate)
            val schema = obj.optInt("schema", 1)

            for (h in horizonsList) {
                val pKey = "p$h"
                if (!obj.has(pKey)) continue
                val pred = obj.optDouble(pKey, Double.NaN)
                if (pred.isNaN()) continue

                val targetDate = refDate.plusDays(h.toLong())
                if (lastPublishedDate == null || lastPublishedDate.isBefore(targetDate)) {
                    pendingCount++
                    continue
                }

                // For schema v2 (calendar-aligned to today), use published actual base price on refDate
                // once available (zero data leakage), falling back to day before or stored estimate.
                val actualBase = if (schema >= 2) {
                    retailRaw[refDate] ?: retailRaw[refDate.minusDays(1)] ?: baseRet
                } else {
                    baseRet
                }
                val actualTarget = retailRaw[targetDate] ?: retailRaw[targetDate.plusDays(1)]
                if (actualTarget == null) {
                    pendingCount++
                    continue
                }

                val actualDelta = actualTarget - actualBase
                val absErr = abs(actualDelta - pred)
                val acc = accMap[h] ?: continue
                acc.evalCount++
                acc.absErrSum += absErr

                val dirHit: Boolean? = if (abs(actualDelta) >= 0.002 || abs(pred) >= 0.002) {
                    acc.dirEval++
                    val hit = sign(actualDelta) == sign(pred)
                    if (hit) acc.dirHits++
                    hit
                } else {
                    null
                }

                entriesList.add(
                    LiveEvalEntry(
                        refDateIso = refDate.toString(),
                        targetDateIso = targetDate.toString(),
                        horizonDays = h,
                        predictedDeltaEurL = pred,
                        actualDeltaEurL = actualDelta,
                        absErrorEurL = absErr,
                        directionHit = dirHit
                    )
                )
            }
        }

        val sortedDates = validDates.distinct().sorted()
        val trackedDays = sortedDates.size

        val horizonMetrics = horizonsList.map { h ->
            val acc = accMap[h]!!
            val hitRate = if (acc.dirEval > 0) (acc.dirHits.toDouble() / acc.dirEval.toDouble()) * 100.0 else 0.0
            val mae = if (acc.evalCount > 0) acc.absErrSum / acc.evalCount.toDouble() else 0.0
            HorizonLiveMetric(
                horizonDays = h,
                evaluatedCount = acc.evalCount,
                directionEvaluated = acc.dirEval,
                directionHits = acc.dirHits,
                hitRatePct = hitRate,
                realizedMaeEurL = mae,
                backtestMaeEurL = BACKTEST_MAE_BY_HORIZON[h] ?: 0.006
            )
        }

        // Core decision summary (+2d and +3d horizons)
        val dec2 = accMap[2]!!
        val dec3 = accMap[3]!!
        val decEval = dec2.evalCount + dec3.evalCount
        val decDirEval = dec2.dirEval + dec3.dirEval
        val decDirHits = dec2.dirHits + dec3.dirHits
        val decAbsErr = dec2.absErrSum + dec3.absErrSum
        val decHitRate = if (decDirEval > 0) (decDirHits.toDouble() / decDirEval.toDouble()) * 100.0 else 0.0
        val decMae = if (decEval > 0) decAbsErr / decEval.toDouble() else 0.0

        val allSortedEntries = entriesList
            .sortedWith(compareByDescending<LiveEvalEntry> { it.targetDateIso }.thenBy { it.horizonDays })
        val sortedEntries = if (maxEntries < allSortedEntries.size) {
            allSortedEntries.take(maxEntries)
        } else {
            allSortedEntries
        }

        return LiveTrackingReport(
            trackedDays = trackedDays,
            targetDays = safeWindow,
            minDecisionDays = 14,
            firstRecordDateIso = sortedDates.firstOrNull()?.toString(),
            lastRecordDateIso = sortedDates.lastOrNull()?.toString(),
            decisionEvaluatedCount = decEval,
            decisionDirectionEvaluated = decDirEval,
            decisionDirectionHits = decDirHits,
            decisionHitRatePct = decHitRate,
            decisionMaeEurL = decMae,
            pendingCount = pendingCount,
            horizonMetrics = horizonMetrics,
            recentEntries = sortedEntries
        )
    }

    /**
     * Computes safe, dampened live feedback from recent graded forecasts:
     * 1) Bias Correction: subtracts a shrunk & capped fraction of systematic signed error when n >= 5.
     * 2) Realized Live MAE: provides recent real-world MAE per horizon & for decision horizons (+2/+3d).
     */
    fun computeLiveCalibration(
        context: Context,
        retailRaw: TreeMap<LocalDate, Double>,
        windowDays: Int = 30,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): LiveCalibrationFeedback {
        if (retailRaw.isEmpty()) {
            return LiveCalibrationFeedback(emptyMap(), 0, 0.0, biasApplied = false, liveMaeApplied = false)
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = loadLogMap(prefs, fuelType)
        if (map.isEmpty()) {
            return LiveCalibrationFeedback(emptyMap(), 0, 0.0, biasApplied = false, liveMaeApplied = false)
        }

        val today = LocalDate.now(GeoMatchUtils.ATHENS_ZONE)
        val lastPublishedDate = retailRaw.lastKey()
        val cutoffDate = today.minusDays(windowDays.coerceIn(14, MAX_LOG_DAYS).toLong())
        val horizonsList = listOf(1, 2, 3, 5)

        val signedSum = mutableMapOf<Int, Double>().apply { horizonsList.forEach { put(it, 0.0) } }
        val signedCounts = mutableMapOf<Int, Int>().apply { horizonsList.forEach { put(it, 0) } }
        val absSum = mutableMapOf<Int, Double>().apply { horizonsList.forEach { put(it, 0.0) } }
        val counts = mutableMapOf<Int, Int>().apply { horizonsList.forEach { put(it, 0) } }

        for ((dateStr, obj) in map) {
            val refDate = try {
                LocalDate.parse(dateStr)
            } catch (_: Exception) {
                continue
            }
            if (refDate.isBefore(cutoffDate)) continue
            val baseRet = obj.optDouble("baseRetail", Double.NaN)
            if (baseRet.isNaN() || baseRet <= 0.0) continue
            val schema = obj.optInt("schema", 1)

            for (h in horizonsList) {
                val pKey = "p$h"
                if (!obj.has(pKey)) continue
                val pred = obj.optDouble(pKey, Double.NaN)
                if (pred.isNaN()) continue

                val targetDate = refDate.plusDays(h.toLong())
                if (lastPublishedDate.isBefore(targetDate)) continue

                val exactPublishedBase = retailRaw[refDate]
                val exactPublishedTarget = retailRaw[targetDate]
                val actualBase = if (schema >= 2) {
                    exactPublishedBase ?: retailRaw[refDate.minusDays(1)] ?: baseRet
                } else {
                    baseRet
                }
                val actualTarget = exactPublishedTarget ?: retailRaw[targetDate.plusDays(1)]
                if (actualTarget == null) continue

                val actualDelta = actualTarget - actualBase
                val signedErr = actualDelta - pred
                absSum[h] = (absSum[h] ?: 0.0) + abs(signedErr)
                counts[h] = (counts[h] ?: 0) + 1

                // Strict bias guard: only accumulate signed bias when BOTH refDate and targetDate
                // have exact published national averages (prevents holiday/weekend estimate drift).
                if (exactPublishedBase != null && exactPublishedTarget != null) {
                    val cleanErr = (exactPublishedTarget - exactPublishedBase) - pred
                    signedSum[h] = (signedSum[h] ?: 0.0) + cleanErr
                    signedCounts[h] = (signedCounts[h] ?: 0) + 1
                }
            }
        }

        val byHorizon = linkedMapOf<Int, HorizonCalibration>()
        var anyBiasApplied = false
        var anyMaeApplied = false

        for (h in horizonsList) {
            val n = counts[h] ?: 0
            if (n <= 0) continue
            val nBias = signedCounts[h] ?: 0
            val meanSigned = if (nBias > 0) (signedSum[h] ?: 0.0) / nBias.toDouble() else 0.0
            val meanAbs = (absSum[h] ?: 0.0) / n.toDouble()
            val biasAdj = if (nBias >= 5) {
                val shrink = 0.35 * (nBias.toDouble() / (nBias.toDouble() + 6.0))
                (meanSigned * shrink).coerceIn(-0.008, 0.008)
            } else {
                0.0
            }
            if (nBias >= 5 && abs(biasAdj) >= 0.0005) anyBiasApplied = true
            if (n >= 5) anyMaeApplied = true
            byHorizon[h] = HorizonCalibration(
                horizonDays = h,
                sampleCount = n,
                biasCorrectionEurL = biasAdj,
                realizedMaeEurL = meanAbs
            )
        }

        val n2 = counts[2] ?: 0
        val n3 = counts[3] ?: 0
        val decCount = n2 + n3
        val decMae = if (decCount > 0) ((absSum[2] ?: 0.0) + (absSum[3] ?: 0.0)) / decCount.toDouble() else 0.0
        if (decCount >= 8) anyMaeApplied = true

        return LiveCalibrationFeedback(
            byHorizon = byHorizon,
            decisionSampleCount = decCount,
            decisionRealizedMaeEurL = decMae,
            biasApplied = anyBiasApplied,
            liveMaeApplied = anyMaeApplied
        )
    }

    fun evaluateAndScore(
        context: Context,
        retailRaw: TreeMap<LocalDate, Double>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): LiveScorecard? {
        if (retailRaw.isEmpty()) return null
        val report = evaluateDetailedReport(context, retailRaw, fuelType = fuelType)
        if (report.decisionEvaluatedCount == 0 && report.trackedDays == 0) return null
        if (report.decisionEvaluatedCount == 0) {
            return LiveScorecard(
                evaluatedCount = 0,
                directionHits = 0,
                hitRatePct = 0.0,
                realizedMaeEurL = 0.0,
                directionEvaluated = 0,
                trackedDays = report.trackedDays,
                targetWindowDays = report.targetDays
            )
        }
        return LiveScorecard(
            evaluatedCount = report.decisionEvaluatedCount,
            directionHits = report.decisionDirectionHits,
            hitRatePct = report.decisionHitRatePct,
            realizedMaeEurL = report.decisionMaeEurL,
            directionEvaluated = report.decisionDirectionEvaluated,
            trackedDays = report.trackedDays,
            targetWindowDays = report.targetDays
        )
    }

    fun buildShareableReportText(
        report: LiveTrackingReport,
        tankLiters: Double,
        isBacktest: Boolean = false,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): String {
        val sb = StringBuilder()
        if (isBacktest) {
            sb.appendLine("FuelSense GR (${fuelType.fullLabel}) · BACKTEST ${report.targetDays} ΗΜΕΡΩΝ (out-of-sample · ${report.trackedDays} μέρες)")
        } else {
            sb.appendLine("FuelSense GR (${fuelType.fullLabel}) · LIVE ΕΛΕΓΧΟΣ (Πραγματικές καταγραφές · ${report.trackedDays}/${report.targetDays} ημέρες)")
        }
        if (report.firstRecordDateIso != null && report.lastRecordDateIso != null) {
            sb.appendLine("Περίοδος: ${report.firstRecordDateIso} έως ${report.lastRecordDateIso}")
        }
        if (report.decisionEvaluatedCount > 0) {
            val tankErr = report.decisionMaeEurL * tankLiters
            sb.appendLine(
                String.format(
                    Locale.US,
                    "Σύνοψη (+2μ/+3μ): %d αξιολογήσεις · Φορά: %.1f%% (%d/%d) · MAE: ±%.4f €/L (±%.2f€ στα %dL)",
                    report.decisionEvaluatedCount,
                    report.decisionHitRatePct,
                    report.decisionDirectionHits,
                    report.decisionDirectionEvaluated,
                    report.decisionMaeEurL,
                    tankErr,
                    tankLiters.toInt()
                )
            )
        } else {
            sb.appendLine("Αναμένουν επιβεβαίωση: ${report.pendingCount} προβλέψεις.")
        }
        val metricLabel = if (isBacktest) "MAE 30μ" else "Live MAE"
        val baselineLabel = if (isBacktest) "2ετία" else "Backtest"
        sb.appendLine("Ανά ορίζοντα:")
        report.horizonMetrics.forEach { hm ->
            if (hm.evaluatedCount > 0) {
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  +%dμ: N=%d · Φορά=%.1f%% (%d/%d) · %s=±%.4f vs %s ±%.4f €/L",
                        hm.horizonDays,
                        hm.evaluatedCount,
                        hm.hitRatePct,
                        hm.directionHits,
                        hm.directionEvaluated,
                        metricLabel,
                        hm.realizedMaeEurL,
                        baselineLabel,
                        hm.backtestMaeEurL
                    )
                )
            } else {
                sb.appendLine("  +${hm.horizonDays}μ: 0 αξιολογήσεις ακόμα")
            }
        }
        if (report.recentEntries.isNotEmpty()) {
            sb.appendLine("Αξιολογήσεις (τελευταίες ${minOf(report.recentEntries.size, 24)} από ${report.recentEntries.size}):")
            val shortFmt = DateTimeFormatter.ofPattern("dd/MM")
            report.recentEntries.take(24).forEach { e ->
                val refLbl = runCatching { LocalDate.parse(e.refDateIso).format(shortFmt) }.getOrDefault(e.refDateIso)
                val hitTxt = when (e.directionHit) {
                    true -> "OK"
                    false -> "MISS"
                    null -> "FLAT"
                }
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  %s (+%dμ): πρόβλ %+.4f vs πραγμ %+.4f (σφάλμα %.4f) [%s]",
                        refLbl, e.horizonDays, e.predictedDeltaEurL, e.actualDeltaEurL, e.absErrorEurL, hitTxt
                    )
                )
            }
        }
        return sb.toString().trimEnd()
    }

    private fun loadLogMap(
        prefs: android.content.SharedPreferences,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): MutableMap<String, JSONObject> {
        val raw = prefs.getString(logKey(fuelType), null) ?: return linkedMapOf()
        return try {
            val root = JSONObject(raw)
            val map = linkedMapOf<String, JSONObject>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                root.optJSONObject(k)?.let { map[k] = it }
            }
            map
        } catch (_: Exception) {
            linkedMapOf()
        }
    }

    fun isLocalModelCacheFresh(
        context: Context,
        fuelType: FuelType = FuelType.UNLEADED_95,
        ttlMs: Long = 7L * 24L * 60L * 60L * 1000L
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ts = prefs.getLong(modelAtKey(fuelType), 0L)
        if (ts <= 0L) return false
        return (System.currentTimeMillis() - ts) < ttlMs
    }

    fun loadLocalModelJson(context: Context, fuelType: FuelType = FuelType.UNLEADED_95): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(modelJsonKey(fuelType), null)?.takeIf { it.isNotBlank() }
    }

    fun saveLocalModelJson(context: Context, jsonStr: String, fuelType: FuelType = FuelType.UNLEADED_95) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(modelJsonKey(fuelType), jsonStr)
            .putLong(modelAtKey(fuelType), System.currentTimeMillis())
            .apply()
    }

    fun recordStationQuotes(
        context: Context,
        quotes: List<LiveStationQuote>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        if (quotes.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(stationHistKey(fuelType), "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val now = System.currentTimeMillis()
        var changed = false

        for (q in quotes) {
            val pr = q.priceEur ?: continue
            if (pr !in 0.80..3.50) continue
            val ts = q.declaredAtEpochMs ?: now
            val arr = root.optJSONArray(q.station.id) ?: JSONArray()
            val lastObj = if (arr.length() > 0) arr.optJSONObject(arr.length() - 1) else null
            val lastPrice = lastObj?.optDouble("p", Double.NaN) ?: Double.NaN
            val lastTs = lastObj?.optLong("t", 0L) ?: 0L

            // Append only if price changed meaningfully or > 12h elapsed
            val priceChanged = lastPrice.isNaN() || abs(pr - lastPrice) >= 0.001
            val timeElapsed = (ts - lastTs) >= 12L * 3600L * 1000L
            if (priceChanged || timeElapsed) {
                arr.put(JSONObject().apply {
                    put("p", pr)
                    put("t", ts)
                })
                val trimmed = JSONArray()
                val startIdx = (arr.length() - MAX_STATION_POINTS_PER_STATION).coerceAtLeast(0)
                for (i in startIdx until arr.length()) {
                    trimmed.put(arr.getJSONObject(i))
                }
                root.put(q.station.id, trimmed)
                changed = true
            }
        }

        if (changed) {
            prefs.edit().putString(stationHistKey(fuelType), root.toString()).apply()
        }
    }

    /**
     * Returns recent price change (currentPrice - previousDistinctPrice) within the last 72h,
     * used to detect if a station has already passed through a market price hike.
     */
    fun getRecentStationPriceJump(
        context: Context,
        stationId: String,
        currentPriceEur: Double?,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): Double? {
        if (currentPriceEur == null) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(stationHistKey(fuelType), "{}") ?: "{}")
        } catch (_: Exception) {
            return null
        }
        val arr = root.optJSONArray(stationId) ?: return null
        if (arr.length() < 2) return null

        val cutoffMs = System.currentTimeMillis() - 72L * 3600L * 1000L
        for (i in arr.length() - 1 downTo 0) {
            val obj = arr.optJSONObject(i) ?: continue
            val p = obj.optDouble("p", Double.NaN)
            val t = obj.optLong("t", 0L)
            if (p.isNaN() || t < cutoffMs) continue
            if (abs(currentPriceEur - p) >= 0.001) {
                return currentPriceEur - p
            }
        }
        return null
    }

    /**
     * Parses station history JSON once for all stations (faster, safe on Dispatchers.IO).
     */
    fun computeAllStationPriceJumps(
        context: Context,
        quotes: List<LiveStationQuote>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): Map<String, Double> {
        if (quotes.isEmpty()) return emptyMap()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(stationHistKey(fuelType), "{}") ?: "{}")
        } catch (_: Exception) {
            return emptyMap()
        }
        val cutoffMs = System.currentTimeMillis() - 72L * 3600L * 1000L
        val out = linkedMapOf<String, Double>()
        for (q in quotes) {
            val curPrice = q.priceEur ?: continue
            val arr = root.optJSONArray(q.station.id) ?: continue
            if (arr.length() < 2) continue
            for (i in arr.length() - 1 downTo 0) {
                val obj = arr.optJSONObject(i) ?: continue
                val p = obj.optDouble("p", Double.NaN)
                val t = obj.optLong("t", 0L)
                if (p.isNaN() || t < cutoffMs) continue
                if (abs(curPrice - p) >= 0.001) {
                    out[q.station.id] = curPrice - p
                    break
                }
            }
        }
        return out
    }

    fun exportRawJson(context: Context, fuelType: FuelType = FuelType.UNLEADED_95): Pair<String?, String?> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(logKey(fuelType), null) to prefs.getString(stationHistKey(fuelType), null)
    }

    fun importRawJson(
        context: Context,
        forecastLogJson: String?,
        stationHistoryJson: String?,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ed = prefs.edit()
        if (!forecastLogJson.isNullOrBlank()) {
            runCatching { JSONObject(forecastLogJson) }.onSuccess {
                ed.putString(logKey(fuelType), forecastLogJson)
            }
        }
        if (!stationHistoryJson.isNullOrBlank()) {
            runCatching { JSONObject(stationHistoryJson) }.onSuccess {
                ed.putString(stationHistKey(fuelType), stationHistoryJson)
            }
        }
        ed.apply()
    }
}
