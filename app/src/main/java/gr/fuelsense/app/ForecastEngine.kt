package gr.fuelsense.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object ForecastEngine {
    private const val IMMED_CSV_URL =
        "https://raw.githubusercontent.com/iMEdD-Lab/fuel_prices_data/main/national/prices_of_petrol.csv"

    private data class HorizonModel(
        val days: Int,
        val dirAccPct: Double,
        val intercept: Double,
        val features: List<String>,
        val mean: DoubleArray,
        val scale: DoubleArray,
        val coef: DoubleArray
    )

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            body
        } finally {
            conn.disconnect()
        }
    }

    private fun loadModels(context: Context): Map<Int, HorizonModel> {
        val jsonStr = context.assets.open("model_params-v5.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(jsonStr)
        val horizonsObj = root.getJSONObject("horizons")
        val map = linkedMapOf<Int, HorizonModel>()
        for (d in listOf(1, 2, 3, 5)) {
            val key = "+${d}d"
            if (!horizonsObj.has(key)) continue
            val h = horizonsObj.getJSONObject(key)
            val fArr = h.getJSONArray("features")
            val mArr = h.getJSONArray("scaler_mean")
            val sArr = h.getJSONArray("scaler_scale")
            val cArr = h.getJSONArray("coef")
            val feats = List(fArr.length()) { fArr.getString(it) }
            val means = DoubleArray(mArr.length()) { mArr.getDouble(it) }
            val scales = DoubleArray(sArr.length()) { sArr.getDouble(it) }
            val coefs = DoubleArray(cArr.length()) { cArr.getDouble(it) }
            map[d] = HorizonModel(
                days = d,
                dirAccPct = h.optDouble("dir_acc_pct", 90.0),
                intercept = h.getDouble("intercept"),
                features = feats,
                mean = means,
                scale = scales,
                coef = coefs
            )
        }
        return map
    }

    private fun fetchYahooDailyClose(symbol: String): TreeMap<LocalDate, Double> {
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=1y&interval=1d"
        val txt = httpGet(url)
        val root = JSONObject(txt)
        val result = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val timestamps = result.getJSONArray("timestamp")
        val closes = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close")

        val out = TreeMap<LocalDate, Double>()
        for (i in 0 until timestamps.length()) {
            if (closes.isNull(i)) continue
            val v = closes.optDouble(i, Double.NaN)
            if (v.isNaN() || v <= 0.0) continue
            val dt = Instant.ofEpochSecond(timestamps.getLong(i)).atZone(ZoneOffset.UTC).toLocalDate()
            out[dt] = v
        }
        return out
    }

    private fun fetchGreeceRetailDaily(): TreeMap<LocalDate, Double> {
        val csv = httpGet(IMMED_CSV_URL)
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 200) throw IllegalStateException("Ανεπαρκή δεδομένα iMEdD CSV")

        val header = lines.first().split(",").map { it.trim().lowercase() }
        val dateIdx = header.indexOfFirst { it.contains("date") }.takeIf { it >= 0 } ?: 0
        val u95Idx = header.indexOfFirst { it.contains("95") && !it.contains("100") }.takeIf { it >= 0 } ?: 3

        val fmt2 = DateTimeFormatter.ofPattern("dd-MM-yy")
        val fmt4 = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val rawMap = TreeMap<LocalDate, Double>()

        for (i in 1 until lines.size) {
            val parts = lines[i].split(",")
            if (parts.size <= max(dateIdx, u95Idx)) continue
            val dStr = parts[dateIdx].trim()
            val pVal = parts[u95Idx].trim().replace(",", ".").toDoubleOrNull() ?: continue
            if (pVal !in 0.80..3.50) continue
            val dt = try {
                if (dStr.length == 8 && dStr[2] == '-') LocalDate.parse(dStr, fmt2)
                else LocalDate.parse(dStr, fmt4)
            } catch (_: Exception) {
                continue
            }
            rawMap[dt] = pVal
        }
        return rawMap
    }

    // 3x3 OLS solver: y ~ b0 + b1*x1 + b2*x2 (for rolling 180-day ECM gap)
    private fun solveOls3(x1: DoubleArray, x2: DoubleArray, y: DoubleArray, start: Int, end: Int): DoubleArray {
        val n = (end - start).toDouble()
        var s1 = 0.0; var s2 = 0.0; var sy = 0.0
        var s11 = 0.0; var s12 = 0.0; var s22 = 0.0
        var s1y = 0.0; var s2y = 0.0

        for (i in start until end) {
            val a = x1[i]; val b = x2[i]; val t = y[i]
            s1 += a; s2 += b; sy += t
            s11 += a * a; s12 += a * b; s22 += b * b
            s1y += a * t; s2y += b * t
        }
        val m = arrayOf(
            doubleArrayOf(n, s1, s2, sy),
            doubleArrayOf(s1, s11, s12, s1y),
            doubleArrayOf(s2, s12, s22, s2y)
        )
        // Gaussian elimination with partial pivoting
        for (col in 0 until 3) {
            var pivot = col
            for (r in col + 1 until 3) {
                if (abs(m[r][col]) > abs(m[pivot][col])) pivot = r
            }
            val tmp = m[col]; m[col] = m[pivot]; m[pivot] = tmp
            val div = m[col][col]
            if (abs(div) < 1e-12) return doubleArrayOf(sy / max(n, 1.0), 0.0, 0.0)
            for (j in col until 4) m[col][j] /= div
            for (r in 0 until 3) {
                if (r != col) {
                    val f = m[r][col]
                    for (j in col until 4) m[r][j] -= f * m[col][j]
                }
            }
        }
        return doubleArrayOf(m[0][3], m[1][3], m[2][3])
    }

    suspend fun computeMarketForecast(context: Context, tankLiters: Double): MarketForecastResult =
        withContext(Dispatchers.IO) {
            try {
                val models = loadModels(context)
                val retailDef = async { fetchGreeceRetailDaily() }
                val brentDef = async { fetchYahooDailyClose("BZ=F") }
                val rbobDef = async { fetchYahooDailyClose("RB=F") }
                val fxDef = async { fetchYahooDailyClose("EURUSD=X") }

                val retailRaw = retailDef.await()
                val brentRaw = brentDef.await()
                val rbobRaw = rbobDef.await()
                val fxRaw = fxDef.await()

                // 1. Trading-day alignment (4-trading-day refinery rule BEFORE weekend forward-fill)
                val allTradingDates = sortedSetOf<LocalDate>().apply {
                    addAll(brentRaw.keys)
                    addAll(rbobRaw.keys)
                    addAll(fxRaw.keys)
                }
                val tdDates = mutableListOf<LocalDate>()
                val tdBrentEur = mutableListOf<Double>()
                val tdRbobEur = mutableListOf<Double>()
                val tdFx = mutableListOf<Double>()
                val tdBrentUsd = mutableListOf<Double>()
                val tdRbobUsd = mutableListOf<Double>()

                var lastB: Double? = null
                var lastR: Double? = null
                var lastFx: Double? = null

                for (d in allTradingDates) {
                    brentRaw[d]?.let { lastB = it }
                    rbobRaw[d]?.let { lastR = it }
                    fxRaw[d]?.let { lastFx = it }
                    if (lastB != null && lastR != null && lastFx != null) {
                        tdDates.add(d)
                        tdBrentUsd.add(lastB!!)
                        tdRbobUsd.add(lastR!!)
                        tdFx.add(lastFx!!)
                        tdBrentEur.add(lastB!! / (158.987 * lastFx!!))
                        tdRbobEur.add(lastR!! / (3.78541 * lastFx!!))
                    }
                }

                // 4-trading-day rolling averages
                val tdMap = TreeMap<LocalDate, DoubleArray>() // [brent4td, rbob4td, mix4td, fx, crack]
                for (i in 3 until tdDates.size) {
                    val b4 = (tdBrentEur[i] + tdBrentEur[i - 1] + tdBrentEur[i - 2] + tdBrentEur[i - 3]) / 4.0
                    val r4 = (tdRbobEur[i] + tdRbobEur[i - 1] + tdRbobEur[i - 2] + tdRbobEur[i - 3]) / 4.0
                    val m4 = 0.65 * r4 + 0.35 * b4
                    val crack = tdRbobEur[i] - tdBrentEur[i]
                    tdMap[tdDates[i]] = doubleArrayOf(b4, r4, m4, tdFx[i], crack)
                }

                // 2. Calendar-day alignment over the last ~230 days up to max(retailLast, tradingLast)
                val endDate = maxOf(retailRaw.lastKey(), tdMap.lastKey())
                val startDate = endDate.minusDays(230)

                val calDates = mutableListOf<LocalDate>()
                val retailArr = mutableListOf<Double>()
                val b4Arr = mutableListOf<Double>()
                val r4Arr = mutableListOf<Double>()
                val m4Arr = mutableListOf<Double>()
                val fxArr = mutableListOf<Double>()
                val crackArr = mutableListOf<Double>()

                var curRet = retailRaw.floorEntry(startDate)?.value ?: retailRaw.firstEntry().value
                var curTd = tdMap.floorEntry(startDate)?.value ?: tdMap.firstEntry().value

                var d = startDate
                while (!d.isAfter(endDate)) {
                    retailRaw[d]?.let { curRet = it }
                    tdMap[d]?.let { curTd = it }
                    calDates.add(d)
                    retailArr.add(curRet)
                    b4Arr.add(curTd[0])
                    r4Arr.add(curTd[1])
                    m4Arr.add(curTd[2])
                    fxArr.add(curTd[3])
                    crackArr.add(curTd[4])
                    d = d.plusDays(1)
                }

                val n = calDates.size
                if (n < 195) throw IllegalStateException("Ανεπαρκές ιστορικό ($n ημέρες)")

                val retD = retailArr.toDoubleArray()
                val b4D = b4Arr.toDoubleArray()
                val r4D = r4Arr.toDoubleArray()
                val m4D = m4Arr.toDoubleArray()
                val fxD = fxArr.toDoubleArray()
                val crD = crackArr.toDoubleArray()

                // Compute rolling 180-day ECM gap for t and t-3
                fun gapAt(idx: Int): Double {
                    val beta = solveOls3(b4D, r4D, retD, idx - 180, idx)
                    return retD[idx] - (beta[0] + beta[1] * b4D[idx] + beta[2] * r4D[idx])
                }

                val t = n - 1
                val ecmGapNow = gapAt(t)
                val ecmGapPrev3 = gapAt(t - 3)
                val dow = calDates[t].dayOfWeek
                val isWeekend = if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) 1.0 else 0.0

                val featMap = mapOf(
                    "ret_1d" to (retD[t] - retD[t - 1]),
                    "ret_3d" to (retD[t] - retD[t - 3]),
                    "ret_7d" to (retD[t] - retD[t - 7]),
                    "is_weekend" to isWeekend,
                    "brent_4td_pos_1d" to max(0.0, b4D[t] - b4D[t - 1]),
                    "brent_4td_neg_1d" to min(0.0, b4D[t] - b4D[t - 1]),
                    "brent_4td_pos_3d" to max(0.0, b4D[t] - b4D[t - 3]),
                    "brent_4td_neg_3d" to min(0.0, b4D[t] - b4D[t - 3]),
                    "brent_4td_pos_5d" to max(0.0, b4D[t] - b4D[t - 5]),
                    "brent_4td_neg_5d" to min(0.0, b4D[t] - b4D[t - 5]),
                    "brent_4td_pos_7d" to max(0.0, b4D[t] - b4D[t - 7]),
                    "brent_4td_neg_7d" to min(0.0, b4D[t] - b4D[t - 7]),
                    "brent_4td_pos_10d" to max(0.0, b4D[t] - b4D[t - 10]),
                    "brent_4td_neg_10d" to min(0.0, b4D[t] - b4D[t - 10]),
                    "rbob_4td_pos_1d" to max(0.0, r4D[t] - r4D[t - 1]),
                    "rbob_4td_neg_1d" to min(0.0, r4D[t] - r4D[t - 1]),
                    "rbob_4td_pos_3d" to max(0.0, r4D[t] - r4D[t - 3]),
                    "rbob_4td_neg_3d" to min(0.0, r4D[t] - r4D[t - 3]),
                    "rbob_4td_pos_5d" to max(0.0, r4D[t] - r4D[t - 5]),
                    "rbob_4td_neg_5d" to min(0.0, r4D[t] - r4D[t - 5]),
                    "rbob_4td_pos_7d" to max(0.0, r4D[t] - r4D[t - 7]),
                    "rbob_4td_neg_7d" to min(0.0, r4D[t] - r4D[t - 7]),
                    "rbob_4td_pos_10d" to max(0.0, r4D[t] - r4D[t - 10]),
                    "rbob_4td_neg_10d" to min(0.0, r4D[t] - r4D[t - 10]),
                    "ecm_gap_pos" to max(0.0, ecmGapNow),
                    "ecm_gap_neg" to min(0.0, ecmGapNow),
                    "ecm_gap_chg_3d" to (ecmGapNow - ecmGapPrev3),
                    "fx_diff_5d" to (fxD[t] - fxD[t - 5]),
                    "crack_diff_5d" to (crD[t] - crD[t - 5]),
                    "mix_diff_2d" to (m4D[t] - m4D[t - 2]),
                    "mix_diff_4d" to (m4D[t] - m4D[t - 4]),
                    "mix_diff_7d" to (m4D[t] - m4D[t - 7])
                )

                val curRetail = retD[t]
                val forecasts = listOf(1, 2, 3, 5).mapNotNull { hDays ->
                    val m = models[hDays] ?: return@mapNotNull null
                    var pred = m.intercept
                    for (i in m.features.indices) {
                        val x = featMap[m.features[i]] ?: 0.0
                        val z = (x - m.mean[i]) / m.scale[i]
                        pred += z * m.coef[i]
                    }
                    val pct = (pred / curRetail) * 100.0
                    val eurTank = pred * tankLiters
                    val sig = when {
                        pred <= -0.004 -> ForecastSignal.WAIT
                        pred >= 0.004 -> ForecastSignal.FILL_NOW
                        else -> ForecastSignal.NEUTRAL
                    }
                    val lbl = when (hDays) {
                        1 -> "Αύριο (+1μ)"
                        2 -> "Μεθαύριο (+2μ)"
                        3 -> "Σε 3 μέρες"
                        else -> "Σε 5 μέρες"
                    }
                    HorizonForecast(hDays, lbl, pred, pct, eurTank, m.dirAccPct, sig)
                }

                // Απόφαση βάσει +2d και +3d (οι πιο αξιόπιστοι ορίζοντες από το backtest v5)
                val f2 = forecasts.firstOrNull { it.horizonDays == 2 }
                val f3 = forecasts.firstOrNull { it.horizonDays == 3 }
                val refDelta = when {
                    f2 != null && f3 != null -> if (abs(f3.deltaEurPerL) > abs(f2.deltaEurPerL)) f3 else f2
                    else -> f2 ?: f3 ?: forecasts.first()
                }

                val overall = when {
                    refDelta.deltaEurPerL <= -0.004 -> ForecastSignal.WAIT
                    refDelta.deltaEurPerL >= 0.004 -> ForecastSignal.FILL_NOW
                    else -> ForecastSignal.NEUTRAL
                }
                val gainEur = abs(refDelta.deltaForTankEur)
                val (headline, subline) = when (overall) {
                    ForecastSignal.WAIT -> "ΠΕΡΙΜΕΝΕ ${refDelta.horizonDays} ΜΕΡΕΣ" to
                        "Αναμενόμενη πτώση ${String.format("%.2f", abs(refDelta.deltaPct))}% — κερδίζεις ~${String.format("%.2f", gainEur)}€ στα ${tankLiters.toInt()}L"
                    ForecastSignal.FILL_NOW -> "ΒΑΛΕ ΣΗΜΕΡΑ" to
                        "Αναμενόμενη άνοδος +${String.format("%.2f", refDelta.deltaPct)}% — γλιτώνεις ~${String.format("%.2f", gainEur)}€ στα ${tankLiters.toInt()}L"
                    ForecastSignal.NEUTRAL -> "ΣΤΑΘΕΡΕΣ ΤΙΜΕΣ" to
                        "Μικρή μεταβολή (<0,004 €/L) — βάλε όποτε σε βολεύει στο φθηνότερο πρατήριο"
                }

                MarketForecastResult(
                    refDate = calDates[t].format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),
                    latestRetailAvgEur = curRetail,
                    latestBrentUsd = tdBrentUsd.last(),
                    latestRbobUsd = tdRbobUsd.last(),
                    latestEurUsd = tdFx.last(),
                    tankLiters = tankLiters,
                    overallSignal = overall,
                    headline = headline,
                    subline = subline,
                    bestActionGainEur = gainEur,
                    horizons = forecasts
                )
            } catch (e: Exception) {
                MarketForecastResult(
                    refDate = "—",
                    latestRetailAvgEur = 0.0,
                    latestBrentUsd = 0.0,
                    latestRbobUsd = 0.0,
                    latestEurUsd = 0.0,
                    tankLiters = tankLiters,
                    overallSignal = ForecastSignal.NEUTRAL,
                    headline = "Μη διαθέσιμη πρόβλεψη",
                    subline = "Έλεγξε τη σύνδεση στο διαδίκτυο και πάτα ανανέωση.",
                    bestActionGainEur = 0.0,
                    horizons = emptyList(),
                    error = e.message
                )
            }
        }
}
