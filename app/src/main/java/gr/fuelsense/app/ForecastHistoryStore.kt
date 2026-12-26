package gr.fuelsense.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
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
    private const val MAX_STATION_POINTS_PER_STATION = 12

    fun recordForecast(
        context: Context,
        refDate: LocalDate,
        baseRetailEur: Double,
        pred1d: Double?,
        pred2d: Double?,
        pred3d: Double?,
        pred5d: Double?
    ) {
        if (baseRetailEur !in 0.80..3.50) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = loadLogMap(prefs)
        val key = refDate.toString()
        val obj = JSONObject().apply {
            put("baseRetail", baseRetailEur)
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
        prefs.edit().putString(KEY_FORECAST_LOG, out.toString()).apply()
    }

    fun evaluateAndScore(
        context: Context,
        retailRaw: TreeMap<LocalDate, Double>
    ): LiveScorecard? {
        if (retailRaw.isEmpty()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = loadLogMap(prefs)
        if (map.isEmpty()) return null

        val cutoffDate = retailRaw.lastKey().minusDays(60)
        var evaluated = 0
        var dirEvaluated = 0
        var dirHits = 0
        var absErrSum = 0.0

        for ((dateStr, obj) in map) {
            val refDate = try {
                LocalDate.parse(dateStr)
            } catch (_: Exception) {
                continue
            }
            if (refDate.isBefore(cutoffDate)) continue
            val baseRet = obj.optDouble("baseRetail", Double.NaN)
            if (baseRet.isNaN() || baseRet <= 0.0) continue

            // Evaluate +2d and +3d predictions (the decision horizons)
            for (h in listOf(2, 3)) {
                val pKey = "p$h"
                if (!obj.has(pKey)) continue
                val pred = obj.optDouble(pKey, Double.NaN)
                if (pred.isNaN()) continue
                val targetDate = refDate.plusDays(h.toLong())
                val actualPrice = retailRaw[targetDate]
                    ?: retailRaw[targetDate.plusDays(1)]
                    ?: continue
                val actualDelta = actualPrice - baseRet
                absErrSum += abs(actualDelta - pred)
                evaluated++

                if (abs(actualDelta) >= 0.002 || abs(pred) >= 0.002) {
                    dirEvaluated++
                    if (sign(actualDelta) == sign(pred)) {
                        dirHits++
                    }
                }
            }
        }

        if (evaluated == 0) return null
        val hitRate = if (dirEvaluated > 0) (dirHits.toDouble() / dirEvaluated.toDouble()) * 100.0 else 0.0
        val mae = absErrSum / evaluated.toDouble()
        return LiveScorecard(
            evaluatedCount = evaluated,
            directionHits = dirHits,
            hitRatePct = hitRate,
            realizedMaeEurL = mae
        )
    }

    private fun loadLogMap(prefs: android.content.SharedPreferences): MutableMap<String, JSONObject> {
        val raw = prefs.getString(KEY_FORECAST_LOG, null) ?: return linkedMapOf()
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

    fun isLocalModelCacheFresh(context: Context, ttlMs: Long = 7L * 24L * 60L * 60L * 1000L): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_LOCAL_MODEL_AT_MS, 0L)
        if (ts <= 0L) return false
        return (System.currentTimeMillis() - ts) < ttlMs
    }

    fun loadLocalModelJson(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LOCAL_MODEL_JSON, null)?.takeIf { it.isNotBlank() }
    }

    fun saveLocalModelJson(context: Context, jsonStr: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_LOCAL_MODEL_JSON, jsonStr)
            .putLong(KEY_LOCAL_MODEL_AT_MS, System.currentTimeMillis())
            .apply()
    }

    fun recordStationQuotes(context: Context, quotes: List<LiveStationQuote>) {
        if (quotes.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(KEY_STATION_HISTORY, "{}") ?: "{}")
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
            prefs.edit().putString(KEY_STATION_HISTORY, root.toString()).apply()
        }
    }

    /**
     * Returns recent price change (currentPrice - previousDistinctPrice) within the last 72h,
     * used to detect if a station has already passed through a market price hike.
     */
    fun getRecentStationPriceJump(
        context: Context,
        stationId: String,
        currentPriceEur: Double?
    ): Double? {
        if (currentPriceEur == null) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(KEY_STATION_HISTORY, "{}") ?: "{}")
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
        quotes: List<LiveStationQuote>
    ): Map<String, Double> {
        if (quotes.isEmpty()) return emptyMap()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = try {
            JSONObject(prefs.getString(KEY_STATION_HISTORY, "{}") ?: "{}")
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

    fun exportRawJson(context: Context): Pair<String?, String?> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_FORECAST_LOG, null) to prefs.getString(KEY_STATION_HISTORY, null)
    }

    fun importRawJson(context: Context, forecastLogJson: String?, stationHistoryJson: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ed = prefs.edit()
        if (!forecastLogJson.isNullOrBlank()) {
            runCatching { JSONObject(forecastLogJson) }.onSuccess {
                ed.putString(KEY_FORECAST_LOG, forecastLogJson)
            }
        }
        if (!stationHistoryJson.isNullOrBlank()) {
            runCatching { JSONObject(stationHistoryJson) }.onSuccess {
                ed.putString(KEY_STATION_HISTORY, stationHistoryJson)
            }
        }
        ed.apply()
    }
}
