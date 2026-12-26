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
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object ForecastEngine {
    private const val IMMED_CSV_URL =
        "https://raw.githubusercontent.com/iMEdD-Lab/fuel_prices_data/main/national/prices_of_petrol.csv"


    // Official Ministry of Development daily price bulletin (optional best-effort same-day nowcast)
    private const val FUELPRICES_BULLETIN_URL =
        "http://www.fuelprices.gr/deltia_d.view"

    private const val DEFAULT_VAT = 0.24
    private const val DEFAULT_EFK_EUR_L = 0.700
    private const val MEMORY_CACHE_TTL_MS = 15L * 60L * 1000L

    private val lastCachedResultByFuel = java.util.concurrent.ConcurrentHashMap<FuelType, MarketForecastResult>()
    private val lastCachedAtMsByFuel = java.util.concurrent.ConcurrentHashMap<FuelType, Long>()

    private data class HorizonModel(
        val days: Int,
        val dirAccPct: Double,
        val maeEurL: Double,
        val corrR: Double,
        val intercept: Double,
        val features: List<String>,
        val mean: DoubleArray,
        val scale: DoubleArray,
        val coef: DoubleArray
    )

    private data class LoadedModelBundle(
        val versionLabel: String,
        val ecmMode: String, // "gross" (v5) or "net_pretax" (v6)
        val vat: Double,
        val efkEurL: Double,
        val trainedUntil: String,
        val horizons: Map<Int, HorizonModel>
    )

    private data class BulletinNowcast(
        val date: LocalDate,
        val retailAvg95: Double,
        val wholesaleUsed: Boolean
    )

    private data class RolloverCleanResult(
        val brentClean: List<Double>,
        val rbobClean: List<Double>,
        val rollDates: List<LocalDate>
    )

    private fun httpGet(urlStr: String, timeoutMs: Int = 9000): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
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

    private fun parseModelBundle(jsonStr: String): LoadedModelBundle {
        val root = JSONObject(jsonStr)
        val versionLabel = root.optString("version", "v5")
        val ecmMode = root.optString("ecm_mode", "gross")
        val vat = root.optDouble("tax_vat", DEFAULT_VAT)
        val efk = root.optDouble("tax_efk_eur_l", DEFAULT_EFK_EUR_L)
        val trainedUntil = root.optString("generated_from_last_date", "—")
        val horizonsObj = root.getJSONObject("horizons")

        val map = linkedMapOf<Int, HorizonModel>()
        for (d in listOf(1, 2, 3, 5, 7, 10)) {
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
                dirAccPct = h.optDouble("dir_acc_pct", 88.0),
                maeEurL = h.optDouble("mae_eur_l", 0.004),
                corrR = h.optDouble("corr_r", 0.80),
                intercept = h.getDouble("intercept"),
                features = feats,
                mean = means,
                scale = scales,
                coef = coefs
            )
        }
        if (map.isEmpty()) throw IllegalStateException("Empty model horizons")
        return LoadedModelBundle(
            versionLabel = versionLabel,
            ecmMode = ecmMode,
            vat = vat,
            efkEurL = efk,
            trainedUntil = trainedUntil,
            horizons = map
        )
    }

    /**
     * Loads or trains the freshest valid model parameters locally on-device (no public GitHub needed):
     * 1) Local on-device trained v6 model (cached 7 days locally)
     * 2) On-device training via OnDeviceTrainer (2 years data, Net-of-Tax ECM + Huber IRLS Ridge)
     * 3) Fallback to previous local trained model or bundled model_params-v5.json
     */
    private fun loadOrTrainModels(
        context: Context,
        retailRaw: TreeMap<LocalDate, Double>,
        brentRaw: TreeMap<LocalDate, Double>,
        rbobRaw: TreeMap<LocalDate, Double>,
        fxRaw: TreeMap<LocalDate, Double>,
        fuelType: FuelType,
        forceRefresh: Boolean
    ): LoadedModelBundle {
        val cachedJson = ForecastHistoryStore.loadLocalModelJson(context, fuelType)
        val cachedBundle = cachedJson?.let { runCatching { parseModelBundle(it) }.getOrNull() }
        val isFresh = ForecastHistoryStore.isLocalModelCacheFresh(context, fuelType)
        val latestRetailIso = retailRaw.lastKey().toString()

        val shouldTrain = cachedBundle == null ||
            !isFresh ||
            (forceRefresh && cachedBundle.trainedUntil != latestRetailIso)

        if (!shouldTrain && cachedBundle != null) {
            return cachedBundle
        }

        // Train locally on-device using 2-year aligned data for the selected fuelType
        runCatching {
            val trainedJson = OnDeviceTrainer.trainModelJson(retailRaw, brentRaw, rbobRaw, fxRaw, fuelType)
            if (trainedJson != null) {
                val parsed = parseModelBundle(trainedJson)
                ForecastHistoryStore.saveLocalModelJson(context, trainedJson, fuelType)
                return parsed
            }
        }

        // Fallback 1: any previously trained local model for this fuelType
        if (cachedBundle != null) return cachedBundle

        // Fallback 2: bundled assets (only valid for Unleaded 95)
        if (fuelType == FuelType.UNLEADED_95) {
            for (assetName in listOf("model_params-v6.json", "model_params-v5.json")) {
                runCatching {
                    val txt = context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    return parseModelBundle(txt)
                }
            }
        }
        throw IllegalStateException("Ανεπαρκή δεδομένα για εκπαίδευση μοντέλου (${fuelType.shortLabel})")
    }

    private fun fetchYahooDailyClose(symbol: String, rangeStr: String = "2y"): TreeMap<LocalDate, Double> {
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=$rangeStr&interval=1d"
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

    private fun resolveFuelColumnIndex(rawHeader: List<String>, fuelType: FuelType): Int {
        val lower = rawHeader.map { it.trim().lowercase() }
        if (fuelType == FuelType.UNLEADED_95) {
            return lower.indexOfFirst { it.contains("95") && !it.contains("100") }.takeIf { it >= 0 } ?: 3
        }
        val norm = rawHeader.map { GeoMatchUtils.stripAccentsUpper(it) }
        val isHeating: (String) -> Boolean = { h ->
            h.contains("ΘΕΡΜ") || h.contains("THERM") || h.contains("HEAT") ||
                h.contains("ΟΙΚ") || h.contains("HOME") || h.contains("ΝΑΥΤ") || h.contains("MARINE")
        }
        val isDieselWord: (String) -> Boolean = { h ->
            h.contains("DIESEL") || h.contains("ΝΤΙΖΕΛ") || h.contains("ΠΕΤΡΕΛ") || h.contains("GASOIL")
        }
        val isMotorWord: (String) -> Boolean = { h ->
            h.contains("ΚΙΝ") || h.contains("KINIS") || h.contains("KINIT") ||
                h.contains("AUTO") || h.contains("MOTOR") || h.contains("ROAD") || h.contains("ΚΥΚΛ")
        }
        norm.indexOfFirst { isDieselWord(it) && isMotorWord(it) && !isHeating(it) }
            .takeIf { it >= 0 }?.let { return it }
        norm.indexOfFirst { isDieselWord(it) && !isHeating(it) && !it.contains("95") && !it.contains("100") }
            .takeIf { it >= 0 }?.let { return it }
        throw IllegalStateException("Δεν βρέθηκε στήλη Diesel Κίνησης στο ιστορικό τιμών")
    }

    private fun fetchGreeceRetailDaily(fuelType: FuelType = FuelType.UNLEADED_95): TreeMap<LocalDate, Double> {
        val csv = httpGet(IMMED_CSV_URL)
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 200) throw IllegalStateException("Ανεπαρκή ιστορικά δεδομένα τιμών")

        val rawHeader = lines.first().split(",")
        val header = rawHeader.map { it.trim().lowercase() }
        val dateIdx = header.indexOfFirst { it.contains("date") || it.contains("ημερ") }.takeIf { it >= 0 } ?: 0
        val fuelIdx = resolveFuelColumnIndex(rawHeader, fuelType)

        val fmt2 = DateTimeFormatter.ofPattern("dd-MM-yy")
        val fmt4 = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val rawMap = TreeMap<LocalDate, Double>()

        for (i in 1 until lines.size) {
            val parts = lines[i].split(",")
            if (parts.size <= max(dateIdx, fuelIdx)) continue
            val dStr = parts[dateIdx].trim()
            val pVal = parts[fuelIdx].trim().replace(",", ".").toDoubleOrNull() ?: continue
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

    /**
     * Best-effort optional same-day check against the Ministry of Development daily bulletin (fuelprices.gr).
     * Strictly guarded by sanity bounds so it can only improve freshness and never break forecasts.
     */
    private fun tryFetchMinistryBulletinNowcast(
        referenceRetailEur: Double,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): BulletinNowcast? {
        return runCatching {
            val html = runCatching {
                httpGet("https://www.fuelprices.gr/deltia_d.view", timeoutMs = 3500)
            }.getOrElse {
                httpGet(FUELPRICES_BULLETIN_URL, timeoutMs = 3500)
            }
            // Look for DD/MM/YYYY date near latest bulletin
            val dateRegex = Regex("""(\d{2})/(\d{2})/(20\d{2})""")
            val foundDate = dateRegex.findAll(html).mapNotNull { m ->
                runCatching {
                    LocalDate.of(
                        m.groupValues[3].toInt(),
                        m.groupValues[2].toInt(),
                        m.groupValues[1].toInt()
                    )
                }.getOrNull()
            }.maxOrNull() ?: return@runCatching null

            val fuelRegex = if (fuelType == FuelType.DIESEL) {
                Regex(
                    """(?:Diesel\s*Κ[ιί]νησης|Πετρ[εέ]λαιο\s*Κ[ιί]νησης)[\s\S]{0,160}?([12][.,]\d{3})""",
                    RegexOption.IGNORE_CASE
                )
            } else {
                Regex(
                    """(?:Αμόλυβδη\s*95|95\s*οκτ)[\s\S]{0,160}?([12][.,]\d{3})""",
                    RegexOption.IGNORE_CASE
                )
            }
            val m = fuelRegex.find(html) ?: return@runCatching null
            val parsedPrice = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return@runCatching null
            if (parsedPrice !in 1.00..3.20) return@runCatching null
            if (abs(parsedPrice - referenceRetailEur) > 0.12) return@runCatching null

            val hasWholesaleMention = html.contains("Διυλιστ", ignoreCase = true) ||
                html.contains("Χονδρικ", ignoreCase = true)

            BulletinNowcast(
                date = foundDate,
                retailAvg95 = parsedPrice,
                wholesaleUsed = hasWholesaleMention
            )
        }.getOrNull()
    }

    /**
     * Detects and ratio-back-adjusts artificial single-day futures rollover steps in RB=F and BZ=F.
     * Matches scripts/retrain_model.py identically.
     */
    private fun cleanFuturesRollovers(
        dates: List<LocalDate>,
        brentUsd: List<Double>,
        rbobUsd: List<Double>
    ): RolloverCleanResult {
        val b = brentUsd.toMutableList()
        val r = rbobUsd.toMutableList()
        val rollDates = mutableListOf<LocalDate>()

        for (i in 1 until dates.size) {
            val dom = dates[i].dayOfMonth
            val inRollWindow = (dom >= 24 || dom <= 4)
            if (!inRollWindow) continue
            if (b[i - 1] <= 0.0 || r[i - 1] <= 0.0 || b[i] <= 0.0 || r[i] <= 0.0) continue

            val rbRet = ln(r[i] / r[i - 1])
            val brRet = ln(b[i] / b[i - 1])

            if (abs(rbRet) >= 0.055 && abs(rbRet - brRet) >= 0.045) {
                val expectedR = r[i - 1] * exp(brRet)
                val ratio = r[i] / expectedR
                for (j in 0 until i) r[j] *= ratio
                rollDates.add(dates[i])
            } else if (abs(brRet) >= 0.065 && abs(brRet - rbRet) >= 0.055) {
                val expectedB = b[i - 1] * exp(rbRet)
                val ratio = b[i] / expectedB
                for (j in 0 until i) b[j] *= ratio
                rollDates.add(dates[i])
            }
        }
        return RolloverCleanResult(b, r, rollDates)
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

    private fun effectiveLitersFor(selection: FillSelection, refPriceEur: Double): Double {
        return when (selection.mode) {
            FillInputMode.LITERS -> selection.liters
            FillInputMode.EUROS -> {
                val safePrice = if (refPriceEur > 0.5) refPriceEur else 1.80
                selection.euros / safePrice
            }
        }
    }

    private fun computeDeltaLitersForBudget(
        budgetEur: Double,
        basePriceEur: Double,
        deltaPriceEur: Double
    ): Double {
        if (budgetEur <= 0.0 || basePriceEur <= 0.5) return 0.0
        val futurePrice = (basePriceEur + deltaPriceEur).coerceAtLeast(0.50)
        return (budgetEur / futurePrice) - (budgetEur / basePriceEur)
    }

    /**
     * Instant local recalculation when user taps a different tank size (20–70L) or budget (20–70€),
     * avoiding redundant network calls.
     */
    fun rescaleForFillSelection(
        existing: MarketForecastResult,
        selection: FillSelection,
        cheapestStationPriceEur: Double? = null
    ): MarketForecastResult {
        if (existing.error != null || existing.horizons.isEmpty()) {
            return existing.copy(
                tankLiters = selection.liters,
                fillMode = selection.mode,
                fillBudgetEur = selection.euros
            )
        }
        val refPrice = existing.todayEstPriceEur.takeIf { it in 0.80..3.50 } ?: existing.latestRetailAvgEur
        val effLiters = effectiveLitersFor(selection, refPrice)
        val updatedHorizons = existing.horizons.map { h ->
            val dLiters = if (selection.mode == FillInputMode.EUROS) {
                computeDeltaLitersForBudget(selection.euros, refPrice, h.deltaEurPerL)
            } else {
                0.0
            }
            h.copy(
                deltaForTankEur = h.deltaEurPerL * effLiters,
                deltaLitersForBudget = dLiters
            )
        }
        val decision = buildHeadlineDecision(
            horizons = updatedHorizons,
            fillSelection = selection,
            refPriceEur = refPrice,
            confidenceLevel = existing.confidenceLevel,
            cheapestStationPriceEur = cheapestStationPriceEur,
            retailLagDays = existing.retailLagDays
        )
        return existing.copy(
            tankLiters = selection.liters,
            fillMode = selection.mode,
            fillBudgetEur = selection.euros,
            horizons = updatedHorizons,
            overallSignal = decision.signal,
            headline = decision.headline,
            subline = decision.subline,
            bestActionGainEur = decision.gainEur,
            bestActionGainLiters = decision.gainLiters,
            refThresholdEurL = decision.refThreshold
        )
    }

    private data class HeadlineDecision(
        val signal: ForecastSignal,
        val headline: String,
        val subline: String,
        val gainEur: Double,
        val gainLiters: Double,
        val refThreshold: Double
    )

    private fun buildHeadlineDecision(
        horizons: List<HorizonForecast>,
        fillSelection: FillSelection,
        refPriceEur: Double,
        confidenceLevel: ConfidenceLevel,
        @Suppress("UNUSED_PARAMETER") cheapestStationPriceEur: Double? = null,
        @Suppress("UNUSED_PARAMETER") retailLagDays: Int = 0
    ): HeadlineDecision {
        val f1 = horizons.firstOrNull { it.horizonDays == 1 }
        val f2 = horizons.firstOrNull { it.horizonDays == 2 }
        val f3 = horizons.firstOrNull { it.horizonDays == 3 }
        val f5 = horizons.firstOrNull { it.horizonDays == 5 }
        val coreHorizons = listOfNotNull(f1, f2, f3)

        val effLiters = effectiveLitersFor(fillSelection, refPriceEur)
        // Minimum practical savings to justify waiting/rushing (~0.15€ for 20L, ~0.25€ for 30L+)
        val minTankGainEur = max(0.15, min(0.25, effLiters * 0.0085))
        // Lag uncertainty is already baked ONCE into each horizon's thresholdEurL; only tighten on LOW confidence
        val confMultiplier = if (confidenceLevel == ConfidenceLevel.LOW) 1.35 else 1.0

        fun thresholdFor(h: HorizonForecast): Double = max(0.004, h.thresholdEurL) * confMultiplier
        fun qualifies(h: HorizonForecast): Boolean =
            abs(h.deltaEurPerL) >= thresholdFor(h) && abs(h.deltaForTankEur) >= minTankGainEur

        // Check genuine directional conflict among +1/+2/+3 (e.g. +2d rises while +3d falls, or +1d vs +3d)
        val conflict23 = f2 != null && f3 != null &&
            ((f2.deltaEurPerL > 0.002 && f3.deltaEurPerL < -0.002) ||
                (f2.deltaEurPerL < -0.002 && f3.deltaEurPerL > 0.002))
        val conflict13 = f1 != null && f3 != null &&
            ((f1.deltaEurPerL > 0.003 && f3.deltaEurPerL < -0.003) ||
                (f1.deltaEurPerL < -0.003 && f3.deltaEurPerL > 0.003))
        val horizonsConflict = conflict23 || conflict13

        // +5d is eligible ONLY when +2d and +3d unanimously support the same direction (no sign reversal)
        val allow5dDrop = f5 != null && !horizonsConflict &&
            (f2 == null || f2.deltaEurPerL <= -0.001) &&
            (f3 == null || f3.deltaEurPerL <= -0.001)
        val allow5dRise = f5 != null && !horizonsConflict &&
            (f2 == null || f2.deltaEurPerL >= 0.001) &&
            (f3 == null || f3.deltaEurPerL >= 0.001)

        val dropPool = (coreHorizons + listOfNotNull(if (allow5dDrop) f5 else null))
            .filter { it.deltaEurPerL < 0.0 && qualifies(it) }
        val risePool = (coreHorizons + listOfNotNull(if (allow5dRise) f5 else null))
            .filter { it.deltaEurPerL > 0.0 && qualifies(it) }

        val bothSidesQualify = dropPool.isNotEmpty() && risePool.isNotEmpty()

        // Pick practical optimal WAIT day: don't make the driver wait extra days for negligible extra savings
        fun pickOptimalWaitDay(candidates: List<HorizonForecast>): HorizonForecast {
            val deepest = candidates.minByOrNull { it.deltaEurPerL }!! // most negative
            if (deepest.horizonDays == 5) {
                val c3 = candidates.firstOrNull { it.horizonDays == 3 }
                if (c3 != null && abs(c3.deltaEurPerL) >= abs(deepest.deltaEurPerL) * 0.80) {
                    return pickOptimalWaitDay(candidates.filter { it.horizonDays <= 3 })
                }
            }
            if (deepest.horizonDays == 3) {
                val c2 = candidates.firstOrNull { it.horizonDays == 2 }
                if (c2 != null && abs(c2.deltaEurPerL) >= abs(deepest.deltaEurPerL) * 0.85) {
                    return pickOptimalWaitDay(candidates.filter { it.horizonDays <= 2 })
                }
            }
            if (deepest.horizonDays == 2) {
                val c1 = candidates.firstOrNull { it.horizonDays == 1 }
                if (c1 != null && abs(c1.deltaEurPerL) >= abs(deepest.deltaEurPerL) * 0.85) {
                    return c1
                }
            }
            return deepest
        }

        // Decision invariant:
        // - FILL_NOW ("ΒΑΛΕ ΣΗΜΕΡΑ") is ONLY emitted when prices are predicted to RISE above threshold.
        // - WAIT ("ΒΑΛΕ ΑΥΡΙΟ" / "ΒΑΛΕ ΣΕ X ΜΕΡΕΣ") is ONLY emitted when prices are predicted to FALL above threshold.
        val chosenHorizon: HorizonForecast
        val overall: ForecastSignal
        when {
            horizonsConflict || bothSidesQualify -> {
                overall = ForecastSignal.NEUTRAL
                chosenHorizon = f3 ?: f2 ?: f1 ?: horizons.first()
            }
            dropPool.isNotEmpty() -> {
                overall = ForecastSignal.WAIT
                chosenHorizon = pickOptimalWaitDay(dropPool)
            }
            risePool.isNotEmpty() -> {
                overall = ForecastSignal.FILL_NOW
                chosenHorizon = risePool.maxByOrNull { it.deltaEurPerL / max(thresholdFor(it), 0.001) }!!
            }
            else -> {
                overall = ForecastSignal.NEUTRAL
                chosenHorizon = (coreHorizons + listOfNotNull(f5))
                    .maxByOrNull { abs(it.deltaEurPerL) / max(thresholdFor(it), 0.001) }
                    ?: horizons.first()
            }
        }

        val effectiveThreshold = thresholdFor(chosenHorizon)
        val gainEur = abs(chosenHorizon.deltaForTankEur)
        val gainLiters = abs(chosenHorizon.deltaLitersForBudget)
        val isEurosMode = fillSelection.mode == FillInputMode.EUROS

        val allNonPositive = coreHorizons.all { it.deltaEurPerL <= 0.0008 }
        val allNonNegative = coreHorizons.all { it.deltaEurPerL >= -0.0008 }
        val strongestDropRef = (coreHorizons + listOfNotNull(f5)).minByOrNull { it.deltaEurPerL }
        val strongestRiseRef = (coreHorizons + listOfNotNull(f5)).maxByOrNull { it.deltaEurPerL }
        val isMildDrop = allNonPositive && strongestDropRef != null && strongestDropRef.deltaEurPerL <= -0.0015
        val isMildRise = allNonNegative && strongestRiseRef != null && strongestRiseRef.deltaEurPerL >= 0.0015

        val (headline, subline) = when (overall) {
            ForecastSignal.WAIT -> {
                val actionTitle = if (chosenHorizon.horizonDays == 1) "ΒΑΛΕ ΑΥΡΙΟ" else "ΒΑΛΕ ΣΕ ${chosenHorizon.horizonDays} ΜΕΡΕΣ"
                actionTitle to if (isEurosMode) {
                    String.format(
                        Locale.US,
                        "Αναμενόμενη πτώση %.2f%% — παίρνεις +%.2fL παραπάνω (~%.2f€) στα %d€",
                        abs(chosenHorizon.deltaPct), gainLiters, gainEur, fillSelection.euros.toInt()
                    )
                } else {
                    "Αναμενόμενη πτώση ${String.format(Locale.US, "%.2f", abs(chosenHorizon.deltaPct))}% — κερδίζεις ~${String.format(Locale.US, "%.2f", gainEur)}€ στα ${fillSelection.liters.toInt()}L"
                }
            }
            ForecastSignal.FILL_NOW -> "ΒΑΛΕ ΣΗΜΕΡΑ" to if (isEurosMode) {
                String.format(
                    Locale.US,
                    "Αναμενόμενη άνοδος +%.2f%% (σε %dμ) — γλιτώνεις ~%.2fL (~%.2f€) στα %d€",
                    chosenHorizon.deltaPct, chosenHorizon.horizonDays, gainLiters, gainEur, fillSelection.euros.toInt()
                )
            } else {
                String.format(
                    Locale.US,
                    "Αναμενόμενη άνοδος +%.2f%% (σε %dμ) — γλιτώνεις ~%.2f€ στα %dL",
                    chosenHorizon.deltaPct, chosenHorizon.horizonDays, gainEur, fillSelection.liters.toInt()
                )
            }
            ForecastSignal.NEUTRAL -> {
                when {
                    horizonsConflict || bothSidesQualify ->
                        "ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ" to "Μικτά σήματα — δεν ξεχωρίζει μέρα, βάλε όποτε σε βολεύει στο φθηνότερο πρατήριο"
                    confidenceLevel == ConfidenceLevel.LOW ->
                        "ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ" to "Χαμηλή βεβαιότητα αγοράς — δεν αξίζει να περιμένεις, βάλε στο φθηνότερο πρατήριο"
                    isMildDrop && strongestDropRef != null -> {
                        val mEur = abs(strongestDropRef.deltaForTankEur)
                        val mLiters = abs(strongestDropRef.deltaLitersForBudget)
                        val mildSub = if (isEurosMode) {
                            String.format(
                                Locale.US,
                                "Μικρή επιπλέον πτώση (~%.2f€ / +%.2fL σε %dμ) — μικρό όφελος αναμονής, βάλε όποτε σε βολεύει",
                                mEur, mLiters, strongestDropRef.horizonDays
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "Μικρή επιπλέον πτώση (~%.2f€ σε %dμ στα %dL) — μικρό όφελος αναμονής, βάλε όποτε σε βολεύει",
                                mEur, strongestDropRef.horizonDays, fillSelection.liters.toInt()
                            )
                        }
                        "ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ" to mildSub
                    }
                    isMildRise && strongestRiseRef != null -> {
                        val mEur = abs(strongestRiseRef.deltaForTankEur)
                        val mLiters = abs(strongestRiseRef.deltaLitersForBudget)
                        val mildSub = if (isEurosMode) {
                            String.format(
                                Locale.US,
                                "Μικρή ανοδική τάση (+%.2f€ / %.2fL σε %dμ) — μικρή διαφορά, βάλε όποτε σε βολεύει",
                                mEur, mLiters, strongestRiseRef.horizonDays
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "Μικρή ανοδική τάση (+%.2f€ σε %dμ στα %dL) — μικρή διαφορά, βάλε όποτε σε βολεύει",
                                mEur, strongestRiseRef.horizonDays, fillSelection.liters.toInt()
                            )
                        }
                        "ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ" to mildSub
                    }
                    else ->
                        "ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ" to "Σταθερές τιμές (<${String.format(Locale.US, "%.3f", effectiveThreshold)} €/L) — ίδια τιμή σήμερα και τις επόμενες μέρες"
                }
            }
        }
        return HeadlineDecision(overall, headline, subline, gainEur, gainLiters, effectiveThreshold)
    }

    suspend fun computeMarketForecast(
        context: Context,
        fillSelection: FillSelection,
        fuelType: FuelType = FuelType.UNLEADED_95,
        forceRefresh: Boolean = false,
        cheapestStationPriceEur: Double? = null
    ): MarketForecastResult =
        withContext(Dispatchers.IO) {
            // Serve 15-min per-fuel memory cache when not force-refreshing
            val cached = lastCachedResultByFuel[fuelType]
            val cachedAt = lastCachedAtMsByFuel[fuelType] ?: 0L
            if (!forceRefresh && cached != null && cached.error == null &&
                (System.currentTimeMillis() - cachedAt) < MEMORY_CACHE_TTL_MS
            ) {
                return@withContext rescaleForFillSelection(cached, fillSelection, cheapestStationPriceEur)
            }

            try {
                val diskHist = LocalCacheAndBackupStore.loadMarketHistory(context, fuelType)
                val nowMs = System.currentTimeMillis()
                val diskYahooFresh = diskHist != null &&
                    (nowMs - diskHist.savedAtMs) < 7L * 24L * 3600L * 1000L &&
                    diskHist.brent.size >= 400 && diskHist.rbob.size >= 400 && diskHist.fx.size >= 400
                val diskRetailFresh = diskHist != null &&
                    !forceRefresh &&
                    (nowMs - diskHist.retailSavedAtMs) < 4L * 3600L * 1000L &&
                    diskHist.retail.size >= 400

                val yahooRange = if (diskYahooFresh) "1mo" else "2y"
                val benchmarkSymbol = fuelType.yahooBenchmark

                val retailDef = async {
                    if (diskRetailFresh && diskHist != null) {
                        TreeMap(diskHist.retail) to diskHist.retailSavedAtMs
                    } else {
                        val fresh = fetchGreeceRetailDaily(fuelType)
                        fresh to System.currentTimeMillis()
                    }
                }
                val brentDef = async {
                    if (diskYahooFresh && diskHist != null) {
                        val merged = TreeMap(diskHist.brent)
                        runCatching { fetchYahooDailyClose("BZ=F", yahooRange) }.getOrNull()?.let { merged.putAll(it) }
                        merged
                    } else {
                        fetchYahooDailyClose("BZ=F", "2y")
                    }
                }
                val rbobDef = async {
                    if (diskYahooFresh && diskHist != null) {
                        val merged = TreeMap(diskHist.rbob)
                        runCatching { fetchYahooDailyClose(benchmarkSymbol, yahooRange) }.getOrNull()?.let { merged.putAll(it) }
                        merged
                    } else {
                        fetchYahooDailyClose(benchmarkSymbol, "2y")
                    }
                }
                val fxDef = async {
                    if (diskYahooFresh && diskHist != null) {
                        val merged = TreeMap(diskHist.fx)
                        runCatching { fetchYahooDailyClose("EURUSD=X", yahooRange) }.getOrNull()?.let { merged.putAll(it) }
                        merged
                    } else {
                        fetchYahooDailyClose("EURUSD=X", "2y")
                    }
                }

                val (retailRaw, retailFetchedAtMs) = retailDef.await()
                val brentRaw = brentDef.await()
                val rbobRaw = rbobDef.await()
                val fxRaw = fxDef.await()

                LocalCacheAndBackupStore.saveMarketHistory(
                    context = context,
                    retail = retailRaw,
                    brent = brentRaw,
                    rbob = rbobRaw,
                    fx = fxRaw,
                    retailSavedAtMs = retailFetchedAtMs,
                    fuelType = fuelType
                )

                val bundle = loadOrTrainModels(
                    context = context,
                    retailRaw = retailRaw,
                    brentRaw = brentRaw,
                    rbobRaw = rbobRaw,
                    fxRaw = fxRaw,
                    fuelType = fuelType,
                    forceRefresh = forceRefresh
                )

                val diagnostics = mutableListOf<String>()

                // Optional same-day Ministry bulletin nowcast if fresher than iMEdD CSV
                var wholesaleMention = false
                val immedLastDate = retailRaw.lastKey()
                val immedLastPrice = retailRaw[immedLastDate] ?: 1.80
                val nowcast = tryFetchMinistryBulletinNowcast(immedLastPrice, fuelType)
                if (nowcast != null && nowcast.date.isAfter(immedLastDate)) {
                    retailRaw[nowcast.date] = nowcast.retailAvg95
                    wholesaleMention = nowcast.wholesaleUsed
                    diagnostics.add("Νεότερος Μ.Ο. (${nowcast.date.format(DateTimeFormatter.ofPattern("dd/MM"))})")
                }

                // 1. Trading-day alignment & Futures Rollover cleaning
                val allTradingDates = sortedSetOf<LocalDate>().apply {
                    addAll(brentRaw.keys)
                    addAll(rbobRaw.keys)
                    addAll(fxRaw.keys)
                }
                val tdDates = mutableListOf<LocalDate>()
                val tdBrentUsdRaw = mutableListOf<Double>()
                val tdRbobUsdRaw = mutableListOf<Double>()
                val tdFx = mutableListOf<Double>()

                var lastB: Double? = null
                var lastR: Double? = null
                var lastFx: Double? = null

                for (d in allTradingDates) {
                    brentRaw[d]?.let { lastB = it }
                    rbobRaw[d]?.let { lastR = it }
                    fxRaw[d]?.let { lastFx = it }
                    if (lastB != null && lastR != null && lastFx != null) {
                        tdDates.add(d)
                        tdBrentUsdRaw.add(lastB!!)
                        tdRbobUsdRaw.add(lastR!!)
                        tdFx.add(lastFx!!)
                    }
                }

                val rollCleaned = cleanFuturesRollovers(tdDates, tdBrentUsdRaw, tdRbobUsdRaw)
                val recentRollCutoff = tdDates.last().minusDays(10)
                val rolloverRecent = rollCleaned.rollDates.any { !it.isBefore(recentRollCutoff) }
                if (rolloverRecent) {
                    diagnostics.add("Rollover futures φιλτραρίστηκε")
                }

                val tdBrentEur = List(tdDates.size) { i ->
                    rollCleaned.brentClean[i] / (158.987 * tdFx[i])
                }
                val tdRbobEur = List(tdDates.size) { i ->
                    rollCleaned.rbobClean[i] / (3.78541 * tdFx[i])
                }

                // Last 30 calendar days of rollover-cleaned international prices in EUR/L
                val intlFmt = DateTimeFormatter.ofPattern("dd/MM")
                val intlCutoff = tdDates.last().minusDays(30)
                val intlIndices = tdDates.indices.filter { !tdDates[it].isBefore(intlCutoff) }
                    .ifEmpty { tdDates.indices.toList().takeLast(22) }
                val internationalPoints30d = intlIndices.map { idx ->
                    InternationalPricePoint(
                        dateIso = tdDates[idx].toString(),
                        shortLabel = tdDates[idx].format(intlFmt),
                        rbobEurPerL = tdRbobEur[idx],
                        brentEurPerL = tdBrentEur[idx],
                        eurUsd = tdFx[idx],
                        brentUsdPerBbl = rollCleaned.brentClean[idx]
                    )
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
                val retailLastDate = retailRaw.lastKey()
                val tradingLastDate = tdMap.lastKey()
                val todayCalendarDate = LocalDate.now(GeoMatchUtils.ATHENS_ZONE)
                val endDate = maxOf(retailLastDate, tradingLastDate)
                val startDate = endDate.minusDays(230)

                val retailLagDays = ChronoUnit.DAYS.between(retailLastDate, todayCalendarDate).toInt().coerceAtLeast(0)
                if (retailLagDays >= 2) {
                    diagnostics.add("Μ.Ο. Ελλάδας με καθυστέρηση ${retailLagDays}ημ")
                }

                val calDates = mutableListOf<LocalDate>()
                val retailGrossArr = mutableListOf<Double>()
                val b4Arr = mutableListOf<Double>()
                val r4Arr = mutableListOf<Double>()
                val m4Arr = mutableListOf<Double>()
                val fxArr = mutableListOf<Double>()
                val crackArr = mutableListOf<Double>()

                var curRet = retailRaw.floorEntry(startDate)?.value ?: retailRaw.firstEntry().value
                var curTd = tdMap.floorEntry(startDate)?.value ?: tdMap.firstEntry().value

                var retailLastIdx = -1
                var d = startDate
                while (!d.isAfter(endDate)) {
                    retailRaw[d]?.let { curRet = it }
                    tdMap[d]?.let { curTd = it }
                    if (d == retailLastDate) retailLastIdx = calDates.size
                    calDates.add(d)
                    retailGrossArr.add(curRet)
                    b4Arr.add(curTd[0])
                    r4Arr.add(curTd[1])
                    m4Arr.add(curTd[2])
                    fxArr.add(curTd[3])
                    crackArr.add(curTd[4])
                    d = d.plusDays(1)
                }

                val n = calDates.size
                if (n < 195) throw IllegalStateException("Ανεπαρκές ιστορικό ($n ημέρες)")

                val retGrossD = retailGrossArr.toDoubleArray()
                val useNetPreTax = bundle.ecmMode.equals("net_pretax", ignoreCase = true)
                val retModelD = if (useNetPreTax) {
                    DoubleArray(n) { i -> (retGrossD[i] / (1.0 + bundle.vat)) - bundle.efkEurL }
                } else {
                    retGrossD
                }
                if (useNetPreTax) {
                    diagnostics.add("Net-of-Tax ECM (χωρίς ΕΦΚ/ΦΠΑ)")
                }

                val b4D = b4Arr.toDoubleArray()
                val r4D = r4Arr.toDoubleArray()
                val m4D = m4Arr.toDoubleArray()
                val fxD = fxArr.toDoubleArray()
                val crD = crackArr.toDoubleArray()

                fun gapAt(idx: Int): Double {
                    val beta = solveOls3(b4D, r4D, retModelD, idx - 180, idx)
                    return retModelD[idx] - (beta[0] + beta[1] * b4D[idx] + beta[2] * r4D[idx])
                }

                val t = n - 1
                // Freshness fix: compute retail momentum on the last ACTUAL observed retail date
                val rIdx = if (retailLastIdx in 10..t) retailLastIdx else t
                val ecmGapNow = gapAt(t)
                val ecmGapPrev3 = gapAt(t - 3)
                val dow = calDates[t].dayOfWeek
                val isWeekend = if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) 1.0 else 0.0

                val featMap = mapOf(
                    "ret_1d" to (retModelD[rIdx] - retModelD[rIdx - 1]),
                    "ret_3d" to (retModelD[rIdx] - retModelD[rIdx - 3]),
                    "ret_7d" to (retModelD[rIdx] - retModelD[rIdx - 7]),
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

                val curRetailGross = retGrossD[rIdx]
                val curNetPreTax = (curRetailGross / (1.0 + bundle.vat)) - bundle.efkEurL

                var maxExtremeCount = 0
                val allHorizonPreds = linkedMapOf<Int, Pair<Double, Double>>() // hDays -> (deltaEurPerL, maeEurL)
                val allForecasts = listOf(1, 2, 3, 5, 7, 10).mapNotNull { hDays ->
                    val m = bundle.horizons[hDays] ?: return@mapNotNull null
                    var rawPred = m.intercept
                    var extremeCount = 0
                    for (i in m.features.indices) {
                        val x = featMap[m.features[i]] ?: 0.0
                        val scale = if (abs(m.scale[i]) < 1e-9) 1.0 else m.scale[i]
                        val rawZ = (x - m.mean[i]) / scale
                        if (abs(rawZ) > 3.0) extremeCount++
                        // Winsorization guard against extreme shocks
                        val z = rawZ.coerceIn(-3.5, 3.5)
                        rawPred += z * m.coef[i]
                    }
                    if (hDays <= 5 && extremeCount > maxExtremeCount) maxExtremeCount = extremeCount

                    // Convert net-of-tax delta back to gross pump EUR/L if v6 Net-of-Tax ECM
                    val grossPredRaw = if (useNetPreTax) rawPred * (1.0 + bundle.vat) else rawPred
                    val maxBound = 0.035 * sqrt(hDays.toDouble())
                    val pred = grossPredRaw.coerceIn(-maxBound, maxBound)
                    allHorizonPreds[hDays] = pred to m.maeEurL

                    // Dynamic threshold tied to walk-forward MAE
                    val dynThreshold = max(0.004, m.maeEurL * 1.15)
                    val pct = (pred / curRetailGross) * 100.0
                    val effLiters = effectiveLitersFor(fillSelection, curRetailGross)
                    val eurTank = pred * effLiters
                    val deltaLitersBudget = if (fillSelection.mode == FillInputMode.EUROS) {
                        computeDeltaLitersForBudget(fillSelection.euros, curRetailGross, pred)
                    } else {
                        0.0
                    }
                    val sig = when {
                        pred <= -dynThreshold -> ForecastSignal.WAIT
                        pred >= dynThreshold -> ForecastSignal.FILL_NOW
                        else -> ForecastSignal.NEUTRAL
                    }
                    val lbl = when (hDays) {
                        1 -> "Αύριο"
                        2 -> "Μεθαύριο"
                        3 -> "Σε 3 μέρες"
                        5 -> "Σε 5 μέρες"
                        7 -> "Σε 7 μέρες"
                        else -> "Σε $hDays μέρες"
                    }
                    HorizonForecast(
                        horizonDays = hDays,
                        label = lbl,
                        deltaEurPerL = pred,
                        deltaPct = pct,
                        deltaForTankEur = eurTank,
                        deltaLitersForBudget = deltaLitersBudget,
                        dirAccPct = m.dirAccPct,
                        signal = sig,
                        maeEurL = m.maeEurL,
                        thresholdEurL = dynThreshold
                    )
                }
                // Features were evaluated on endDate = max(retailLastDate, tradingLastDate),
                // so model step h predicts retail(forecastAnchorDate + h) - retail(retailLastDate).
                val forecastAnchorDate = if (endDate.isAfter(todayCalendarDate)) todayCalendarDate else endDate
                val anchorSpan = ChronoUnit.DAYS.between(retailLastDate, forecastAnchorDate).toInt().coerceAtLeast(0)
                val lagFromAnchor = ChronoUnit.DAYS.between(forecastAnchorDate, todayCalendarDate).toInt().coerceIn(0, 4)

                val anchorDeltas = TreeMap<Int, Double>().apply { put(0, 0.0) }
                val anchorMaes = TreeMap<Int, Double>().apply { put(0, 0.0) }
                allHorizonPreds.forEach { (hDay, pair) ->
                    anchorDeltas[hDay] = pair.first
                    anchorMaes[hDay] = pair.second
                }
                val maxAnchorKey = anchorDeltas.lastKey()
                val maxAnchorMae = anchorMaes[maxAnchorKey] ?: 0.0116

                fun lookupDeltaAndMae(stepFromAnchor: Int): Pair<Double, Double> {
                    if (stepFromAnchor <= 0) return 0.0 to 0.0
                    val exactDelta = anchorDeltas[stepFromAnchor]
                    val exactMae = anchorMaes[stepFromAnchor]
                    if (exactDelta != null && exactMae != null) {
                        return exactDelta to exactMae
                    }
                    val lowEntry = anchorDeltas.floorEntry(stepFromAnchor)
                    val highEntry = anchorDeltas.ceilingEntry(stepFromAnchor)
                    if (lowEntry != null && highEntry != null && highEntry.key > lowEntry.key) {
                        val frac = (stepFromAnchor - lowEntry.key).toDouble() / (highEntry.key - lowEntry.key).toDouble()
                        val d = lowEntry.value + frac * (highEntry.value - lowEntry.value)
                        val lowMae = anchorMaes[lowEntry.key] ?: 0.004
                        val highMae = anchorMaes[highEntry.key] ?: lowMae
                        val m = lowMae + frac * (highMae - lowMae)
                        return d to m
                    }
                    val lastKey = lowEntry?.key ?: maxAnchorKey
                    val prevEntry = anchorDeltas.lowerEntry(lastKey)
                    val lastDelta = lowEntry?.value ?: 0.0
                    val slope = if (prevEntry != null && lastKey > prevEntry.key) {
                        (lastDelta - prevEntry.value) / (lastKey - prevEntry.key).toDouble()
                    } else 0.0
                    var extDelta = lastDelta
                    var factor = 0.65
                    for (k in (lastKey + 1)..stepFromAnchor) {
                        extDelta += slope * factor
                        factor *= 0.65
                    }
                    val baseMae = anchorMaes[lastKey] ?: maxAnchorMae
                    val scale = sqrt(max(1, stepFromAnchor).toDouble() / max(1, lastKey).toDouble())
                    return extDelta to (baseMae * scale)
                }

                // Bridge from retailLastDate to TODAY cleanly (handling tradingLastDate > retailLastDate without 1-day shift)
                fun bridgeDeltaAndMaeForDate(dt: LocalDate): Pair<Double, Double> {
                    if (!dt.isAfter(retailLastDate)) return 0.0 to 0.0
                    if (!dt.isAfter(forecastAnchorDate)) {
                        val frac = ChronoUnit.DAYS.between(retailLastDate, dt).toDouble() / (anchorSpan + 1).toDouble()
                        val (d1, m1) = lookupDeltaAndMae(1)
                        val maxB = 0.035 * sqrt(max(0.25, frac))
                        return (d1 * frac).coerceIn(-maxB, maxB) to (m1 * frac)
                    }
                    val step = ChronoUnit.DAYS.between(forecastAnchorDate, dt).toInt().coerceAtLeast(1)
                    val (rawD, rawM) = lookupDeltaAndMae(step)
                    val maxB = 0.035 * sqrt(step.toDouble())
                    return rawD.coerceIn(-maxB, maxB) to rawM
                }

                val (todayBridgeDelta, todayBridgeMae) = bridgeDeltaAndMaeForDate(todayCalendarDate)
                val todayEstPrice = (curRetailGross + todayBridgeDelta).coerceIn(0.80, 3.50)

                // Compute live error-learning feedback (dampened Bias Correction + Live MAE blending)
                val liveCalib = ForecastHistoryStore.computeLiveCalibration(context, retailRaw, windowDays = 30, fuelType = fuelType)
                if (liveCalib.biasApplied || liveCalib.liveMaeApplied) {
                    diagnostics.add("Live προσαρμογή σφάλματος ενεργή")
                }

                fun biasAdjForCalendarDay(calDay: Int): Double {
                    liveCalib.byHorizon[calDay]?.let { return it.biasCorrectionEurL }
                    if (calDay == 4) {
                        val b3 = liveCalib.byHorizon[3]?.biasCorrectionEurL ?: 0.0
                        val b5 = liveCalib.byHorizon[5]?.biasCorrectionEurL ?: b3
                        return 0.5 * (b3 + b5)
                    }
                    return 0.0
                }

                fun effectiveMaeForCalendarDay(calDay: Int, intervalBacktestMae: Double): Double {
                    val hCal = liveCalib.byHorizon[calDay]
                    if (hCal != null && hCal.sampleCount >= 5) {
                        val w = (hCal.sampleCount.toDouble() / (hCal.sampleCount.toDouble() + 10.0)).coerceIn(0.0, 0.55)
                        return (1.0 - w) * intervalBacktestMae + w * hCal.realizedMaeEurL
                    }
                    if (calDay in listOf(2, 3) && liveCalib.decisionSampleCount >= 8) {
                        val w = (liveCalib.decisionSampleCount.toDouble() / (liveCalib.decisionSampleCount.toDouble() + 12.0)).coerceIn(0.0, 0.45)
                        return (1.0 - w) * intervalBacktestMae + w * liveCalib.decisionRealizedMaeEurL
                    }
                    return intervalBacktestMae
                }

                // Interval MAE for calDay from TODAY with a single gentle lag uncertainty factor (+8% per lag day)
                val lagMaeFactor = 1.0 + 0.08 * lagFromAnchor.toDouble()

                fun computeFutureDayFromToday(calDay: Int): Triple<Double, Double, Int> {
                    val stepFromModel = calDay + lagFromAnchor
                    val (rawFutureFromAnchor, _) = lookupDeltaAndMae(stepFromModel)
                    val maxAnchorBound = 0.035 * sqrt(stepFromModel.toDouble())
                    val clampedFutureFromAnchor = rawFutureFromAnchor.coerceIn(-maxAnchorBound, maxAnchorBound)
                    val rawPredFromToday = clampedFutureFromAnchor - todayBridgeDelta
                    val calDayBound = 0.035 * sqrt(calDay.toDouble())
                    val predFromToday = (rawPredFromToday + biasAdjForCalendarDay(calDay)).coerceIn(-calDayBound, calDayBound)

                    val (_, calDayBaseMae) = lookupDeltaAndMae(calDay)
                    val effMae = effectiveMaeForCalendarDay(calDay, calDayBaseMae * lagMaeFactor)
                    return Triple(predFromToday, effMae, stepFromModel)
                }

                // Align forecast cards (+1, +2, +3, +5) to REAL calendar days from today
                val effLiters = effectiveLitersFor(fillSelection, todayEstPrice)
                val forecasts = listOf(1, 2, 3, 5).map { calDay ->
                    val (predFromToday, effMae, stepFromModel) = computeFutureDayFromToday(calDay)
                    val dynThreshold = max(0.004, effMae * 1.15)
                    val pct = (predFromToday / todayEstPrice) * 100.0
                    val eurTank = predFromToday * effLiters
                    val deltaLitersBudget = if (fillSelection.mode == FillInputMode.EUROS) {
                        computeDeltaLitersForBudget(fillSelection.euros, todayEstPrice, predFromToday)
                    } else 0.0
                    val sig = when {
                        predFromToday <= -dynThreshold -> ForecastSignal.WAIT
                        predFromToday >= dynThreshold -> ForecastSignal.FILL_NOW
                        else -> ForecastSignal.NEUTRAL
                    }
                    val lbl = when (calDay) {
                        1 -> "Αύριο"
                        2 -> "Μεθαύριο"
                        3 -> "Σε 3 μέρες"
                        else -> "Σε 5 μέρες"
                    }
                    val bestAccHorizon = bundle.horizons.keys.minByOrNull { abs(it - stepFromModel) } ?: 5
                    HorizonForecast(
                        horizonDays = calDay,
                        label = lbl,
                        deltaEurPerL = predFromToday,
                        deltaPct = pct,
                        deltaForTankEur = eurTank,
                        deltaLitersForBudget = deltaLitersBudget,
                        dirAccPct = bundle.horizons[bestAccHorizon]?.dirAccPct ?: 70.0,
                        signal = sig,
                        maeEurL = effMae,
                        thresholdEurL = dynThreshold
                    )
                }

                // Build 30-day calendar-aligned chart (mathematically identical to forecast cards):
                // -24..0 = real calendar dates up to TODAY (solid history up to retailLastDate, dashed bridge for lag days)
                // +1..+5 = real calendar dates 1..5 days AFTER TODAY
                val shortFmt = DateTimeFormatter.ofPattern("dd/MM")
                val chartPoints = mutableListOf<PriceChartPoint>()
                for (offset in -24..0) {
                    val dt = todayCalendarDate.plusDays(offset.toLong())
                    val isAfterRetail = dt.isAfter(retailLastDate)
                    if (!isAfterRetail) {
                        val histPrice = retailRaw.floorEntry(dt)?.value ?: curRetailGross
                        chartPoints.add(
                            PriceChartPoint(
                                dateIso = dt.toString(),
                                shortLabel = dt.format(shortFmt),
                                dayOffset = offset,
                                priceEur = histPrice,
                                isForecast = false,
                                isDirectModel = true,
                                bandHalfWidthEur = 0.0
                            )
                        )
                    } else {
                        val (bridgeD, bridgeM) = if (offset == 0) {
                            todayBridgeDelta to todayBridgeMae
                        } else {
                            bridgeDeltaAndMaeForDate(dt)
                        }
                        val stepForDirect = ChronoUnit.DAYS.between(forecastAnchorDate, dt).toInt()
                        chartPoints.add(
                            PriceChartPoint(
                                dateIso = dt.toString(),
                                shortLabel = dt.format(shortFmt),
                                dayOffset = offset,
                                priceEur = (curRetailGross + bridgeD).coerceIn(0.80, 3.50),
                                isForecast = true,
                                isDirectModel = stepForDirect > 0 && allHorizonPreds.containsKey(stepForDirect),
                                bandHalfWidthEur = max(0.0015, bridgeM * 0.85)
                            )
                        )
                    }
                }

                val hasDirect10d = allHorizonPreds.containsKey(5)
                for (day in 1..5) {
                    val (predFromToday, effMaeDay, stepFromModel) = computeFutureDayFromToday(day)
                    val fDate = todayCalendarDate.plusDays(day.toLong())
                    chartPoints.add(
                        PriceChartPoint(
                            dateIso = fDate.toString(),
                            shortLabel = fDate.format(shortFmt),
                            dayOffset = day,
                            priceEur = (todayEstPrice + predFromToday).coerceIn(0.80, 3.50),
                            isForecast = true,
                            isDirectModel = allHorizonPreds.containsKey(stepFromModel),
                            bandHalfWidthEur = max(0.0015, effMaeDay * 0.85)
                        )
                    )
                }

                // 3. Dynamic Confidence Score (0..100 -> HIGH / MEDIUM / LOW)
                val f1 = forecasts.firstOrNull { it.horizonDays == 1 }
                val f2 = forecasts.firstOrNull { it.horizonDays == 2 }
                val f3 = forecasts.firstOrNull { it.horizonDays == 3 }
                val m2 = bundle.horizons[2]
                val m3 = bundle.horizons[3]

                val baseBacktestScore = (((m2?.dirAccPct ?: 85.0) + (m3?.dirAccPct ?: 85.0)) / 2.0)
                    .coerceIn(60.0, 86.0)
                var confScore = baseBacktestScore

                // Signal-to-noise boost or penalty using calibrated interval MAE
                val maxSnr = listOfNotNull(f1, f2, f3)
                    .maxOfOrNull { abs(it.deltaEurPerL) / max(it.maeEurL, 0.001) } ?: 0.0
                if (maxSnr >= 2.0) confScore += 8.0
                else if (maxSnr >= 1.3) confScore += 4.0
                else if (maxSnr < 0.8) confScore -= 8.0

                // Horizon directional agreement
                val conflict23 = f2 != null && f3 != null &&
                    ((f2.deltaEurPerL > 0.002 && f3.deltaEurPerL < -0.002) ||
                        (f2.deltaEurPerL < -0.002 && f3.deltaEurPerL > 0.002))
                val allAgree123 = f1 != null && f2 != null && f3 != null &&
                    ((f1.deltaEurPerL > 0 && f2.deltaEurPerL > 0 && f3.deltaEurPerL > 0) ||
                        (f1.deltaEurPerL < 0 && f2.deltaEurPerL < 0 && f3.deltaEurPerL < 0))

                if (conflict23) {
                    confScore -= 24.0
                    diagnostics.add("Διαφωνία +2μ/+3μ")
                } else if (allAgree123 && maxSnr >= 1.2) {
                    confScore += 5.0
                }

                // Freshness lag penalty (anchored on effective model lag so fresh international prices soften weekend retail lag)
                if (lagFromAnchor >= 3) confScore -= 16.0
                else if (lagFromAnchor == 2) confScore -= 9.0
                else if (retailLagDays >= 2) confScore -= 5.0

                // Recent futures rollover penalty
                if (rolloverRecent) confScore -= 12.0

                // Extreme market shock penalty
                if (maxExtremeCount >= 3) {
                    confScore -= 15.0
                    diagnostics.add("Ακραία μεταβλητότητα ($maxExtremeCount δείκτες)")
                }

                // Model age drift penalty
                val modelAgeDays = runCatching {
                    val trainedDate = LocalDate.parse(bundle.trainedUntil.take(10))
                    ChronoUnit.DAYS.between(trainedDate, endDate).toInt()
                }.getOrDefault(0)
                if (modelAgeDays > 45) {
                    confScore -= 10.0
                    diagnostics.add("Μοντέλο >45 ημ. (πάτα ανανέωση)")
                }

                val finalConfInt = confScore.toInt().coerceIn(20, 96)
                val confidenceLevel = when {
                    finalConfInt >= 75 -> ConfidenceLevel.HIGH
                    finalConfInt >= 52 -> ConfidenceLevel.MEDIUM
                    else -> ConfidenceLevel.LOW
                }

                val decision = buildHeadlineDecision(
                    horizons = forecasts,
                    fillSelection = fillSelection,
                    refPriceEur = todayEstPrice,
                    confidenceLevel = confidenceLevel,
                    cheapestStationPriceEur = cheapestStationPriceEur,
                    retailLagDays = retailLagDays
                )

                // 4. Live Scorecard: record calendar-aligned TODAY forecast & grade past logs against latest retailRaw
                ForecastHistoryStore.recordForecast(
                    context = context,
                    refDate = todayCalendarDate,
                    baseRetailEur = todayEstPrice,
                    pred1d = forecasts.firstOrNull { it.horizonDays == 1 }?.deltaEurPerL,
                    pred2d = forecasts.firstOrNull { it.horizonDays == 2 }?.deltaEurPerL,
                    pred3d = forecasts.firstOrNull { it.horizonDays == 3 }?.deltaEurPerL,
                    pred5d = forecasts.firstOrNull { it.horizonDays == 5 }?.deltaEurPerL,
                    anchorDate = retailLastDate,
                    anchorRetailEur = curRetailGross,
                    lagDays = retailLagDays,
                    signalName = decision.signal.name,
                    fuelType = fuelType
                )
                val liveScorecard = ForecastHistoryStore.evaluateAndScore(context, retailRaw, fuelType = fuelType)

                val res = MarketForecastResult(
                    refDate = endDate.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),
                    latestRetailAvgEur = curRetailGross,
                    latestBrentUsd = tdBrentUsdRaw.last(),
                    latestRbobUsd = tdRbobUsdRaw.last(),
                    latestEurUsd = tdFx.last(),
                    tankLiters = fillSelection.liters,
                    fillMode = fillSelection.mode,
                    fillBudgetEur = fillSelection.euros,
                    overallSignal = decision.signal,
                    headline = decision.headline,
                    subline = decision.subline,
                    bestActionGainEur = decision.gainEur,
                    bestActionGainLiters = decision.gainLiters,
                    horizons = forecasts,
                    retailDataDate = retailLastDate.format(DateTimeFormatter.ofPattern("dd/MM")),
                    retailLagDays = retailLagDays,
                    modelVersionLabel = if (bundle.versionLabel == "v6-device") "v6 (κινητό)" else bundle.versionLabel,
                    modelTrainedUntil = bundle.trainedUntil,
                    confidenceLevel = confidenceLevel,
                    confidenceScore = finalConfInt,
                    diagnostics = diagnostics,
                    rolloverCleanedRecent = rolloverRecent,
                    wholesaleSourceUsed = wholesaleMention,
                    netPreTaxRetailEur = curNetPreTax,
                    liveScorecard = liveScorecard,
                    refThresholdEurL = decision.refThreshold,
                    chartPoints = chartPoints,
                    hasDirect10dModel = hasDirect10d,
                    internationalPoints30d = internationalPoints30d,
                    fuelType = fuelType,
                    todayEstPriceEur = todayEstPrice
                )
                lastCachedResultByFuel[fuelType] = res
                lastCachedAtMsByFuel[fuelType] = System.currentTimeMillis()
                LocalCacheAndBackupStore.saveForecastResult(context, res, fuelType)
                res
            } catch (e: Exception) {
                MarketForecastResult(
                    refDate = "—",
                    latestRetailAvgEur = 0.0,
                    latestBrentUsd = 0.0,
                    latestRbobUsd = 0.0,
                    latestEurUsd = 0.0,
                    tankLiters = fillSelection.liters,
                    fillMode = fillSelection.mode,
                    fillBudgetEur = fillSelection.euros,
                    overallSignal = ForecastSignal.NEUTRAL,
                    headline = "Μη διαθέσιμη πρόβλεψη",
                    subline = "Έλεγξε τη σύνδεση στο διαδίκτυο και πάτα ανανέωση.",
                    bestActionGainEur = 0.0,
                    horizons = emptyList(),
                    error = e.message,
                    confidenceLevel = ConfidenceLevel.LOW,
                    confidenceScore = 0,
                    fuelType = fuelType
                )
            }
        }
}
