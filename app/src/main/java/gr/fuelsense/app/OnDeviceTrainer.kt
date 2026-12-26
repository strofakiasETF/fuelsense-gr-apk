package gr.fuelsense.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Pure-Kotlin on-device trainer for FuelSense GR (v6-device).
 * Implements Net-of-Tax ECM + futures rollover cleaning + walk-forward Huber IRLS Ridge
 * over 2 years of historical data (0 external dependencies, runs locally in ~1-3s).
 */
object OnDeviceTrainer {
    private const val TAX_VAT = 0.24
    private const val TAX_EFK_EUR_L = 0.700
    private const val MAX_CALENDAR_DAYS = 740L

    private val FEATURE_NAMES = listOf(
        "ret_1d", "ret_3d", "ret_7d", "is_weekend",
        "brent_4td_pos_1d", "brent_4td_neg_1d",
        "brent_4td_pos_3d", "brent_4td_neg_3d",
        "brent_4td_pos_5d", "brent_4td_neg_5d",
        "brent_4td_pos_7d", "brent_4td_neg_7d",
        "brent_4td_pos_10d", "brent_4td_neg_10d",
        "rbob_4td_pos_1d", "rbob_4td_neg_1d",
        "rbob_4td_pos_3d", "rbob_4td_neg_3d",
        "rbob_4td_pos_5d", "rbob_4td_neg_5d",
        "rbob_4td_pos_7d", "rbob_4td_neg_7d",
        "rbob_4td_pos_10d", "rbob_4td_neg_10d",
        "ecm_gap_pos", "ecm_gap_neg", "ecm_gap_chg_3d",
        "fx_diff_5d", "crack_diff_5d",
        "mix_diff_2d", "mix_diff_4d", "mix_diff_7d"
    )

    private data class FittedRidge(
        val mean: DoubleArray,
        val scale: DoubleArray,
        val intercept: Double,
        val coef: DoubleArray
    )

    private data class AlignedDataset(
        val calDates: List<LocalDate>,
        val retGross: DoubleArray,
        val retNet: DoubleArray,
        val xAll: Array<DoubleArray>,
        val rollCount: Int
    )

    private val cachedBacktestKeys = java.util.concurrent.ConcurrentHashMap<FuelType, String>()
    private val cachedBacktestReports = java.util.concurrent.ConcurrentHashMap<FuelType, LiveTrackingReport>()

    private fun buildAlignedDataset(
        retailRaw: TreeMap<LocalDate, Double>,
        brentRaw: TreeMap<LocalDate, Double>,
        rbobRaw: TreeMap<LocalDate, Double>,
        fxRaw: TreeMap<LocalDate, Double>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): AlignedDataset? {
        if (retailRaw.size < 350 || brentRaw.size < 250 || rbobRaw.size < 250 || fxRaw.size < 250) {
            return null
        }

        // 1. Trading-day alignment with forward-fill
        val allTd = sortedSetOf<LocalDate>().apply {
            addAll(brentRaw.keys)
            addAll(rbobRaw.keys)
            addAll(fxRaw.keys)
        }
        val tdDates = mutableListOf<LocalDate>()
        val tdBrentUsd = mutableListOf<Double>()
        val tdRbobUsd = mutableListOf<Double>()
        val tdFx = mutableListOf<Double>()

        var lastB: Double? = null
        var lastR: Double? = null
        var lastFx: Double? = null
        for (d in allTd) {
            brentRaw[d]?.let { lastB = it }
            rbobRaw[d]?.let { lastR = it }
            fxRaw[d]?.let { lastFx = it }
            if (lastB != null && lastR != null && lastFx != null) {
                tdDates.add(d)
                tdBrentUsd.add(lastB!!)
                tdRbobUsd.add(lastR!!)
                tdFx.add(lastFx!!)
            }
        }
        if (tdDates.size < 250) return null

        // 2. Futures rollover back-adjustment (identical to ForecastEngine & retrain_model.py)
        val rollCount = cleanFuturesRolloversInPlace(tdDates, tdBrentUsd, tdRbobUsd)

        val tdBrentEur = DoubleArray(tdDates.size) { i -> tdBrentUsd[i] / (158.987 * tdFx[i]) }
        val tdRbobEur = DoubleArray(tdDates.size) { i -> tdRbobUsd[i] / (3.78541 * tdFx[i]) }

        val tdMap = TreeMap<LocalDate, DoubleArray>() // [b4, r4, m4, fx, crack]
        for (i in 3 until tdDates.size) {
            val b4 = (tdBrentEur[i] + tdBrentEur[i - 1] + tdBrentEur[i - 2] + tdBrentEur[i - 3]) / 4.0
            val r4 = (tdRbobEur[i] + tdRbobEur[i - 1] + tdRbobEur[i - 2] + tdRbobEur[i - 3]) / 4.0
            val m4 = 0.65 * r4 + 0.35 * b4
            val crack = tdRbobEur[i] - tdBrentEur[i]
            tdMap[tdDates[i]] = doubleArrayOf(b4, r4, m4, tdFx[i], crack)
        }
        if (tdMap.isEmpty()) return null

        // 3. Calendar-day alignment over the last 2 years
        val rLast = retailRaw.lastKey()
        val tLast = tdMap.lastKey()
        val endDate = if (rLast.isBefore(tLast)) rLast else tLast
        val rFirst = retailRaw.firstKey()
        val tFirst = tdMap.firstKey()
        val earliestCommon = if (rFirst.isAfter(tFirst)) rFirst else tFirst
        val twoYearFloor = endDate.minusDays(MAX_CALENDAR_DAYS)
        val startDate = if (earliestCommon.isAfter(twoYearFloor)) earliestCommon else twoYearFloor

        val calDates = mutableListOf<LocalDate>()
        val retGrossList = mutableListOf<Double>()
        val b4List = mutableListOf<Double>()
        val r4List = mutableListOf<Double>()
        val m4List = mutableListOf<Double>()
        val fxList = mutableListOf<Double>()
        val crList = mutableListOf<Double>()

        var curRet = retailRaw.floorEntry(startDate)?.value ?: retailRaw.firstEntry().value
        var curTd = tdMap.floorEntry(startDate)?.value ?: tdMap.firstEntry().value

        var d = startDate
        while (!d.isAfter(endDate)) {
            retailRaw[d]?.let { curRet = it }
            tdMap[d]?.let { curTd = it }
            calDates.add(d)
            retGrossList.add(curRet)
            b4List.add(curTd[0])
            r4List.add(curTd[1])
            m4List.add(curTd[2])
            fxList.add(curTd[3])
            crList.add(curTd[4])
            d = d.plusDays(1)
        }

        val n = calDates.size
        if (n - 185 < 180) return null

        val retGross = retGrossList.toDoubleArray()
        val efkEurL = fuelType.efkEurPerL
        val retNet = DoubleArray(n) { i -> (retGross[i] / (1.0 + TAX_VAT)) - efkEurL }
        val b4 = b4List.toDoubleArray()
        val r4 = r4List.toDoubleArray()
        val m4 = m4List.toDoubleArray()
        val fx = fxList.toDoubleArray()
        val cr = crList.toDoubleArray()

        // 4. Rolling 180-day OLS ECM gap on net-of-tax price
        val ecmGap = DoubleArray(n) { Double.NaN }
        for (idx in 180 until n) {
            val beta = solveOls3(b4, r4, retNet, idx - 180, idx)
            ecmGap[idx] = retNet[idx] - (beta[0] + beta[1] * b4[idx] + beta[2] * r4[idx])
        }

        // 5. Build 32-feature matrix
        val p = FEATURE_NAMES.size
        val xAll = Array(n) { DoubleArray(p) }
        for (t in 184 until n) {
            val dow = calDates[t].dayOfWeek
            val isWknd = if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) 1.0 else 0.0
            val gapNow = ecmGap[t]
            val gapPrev3 = ecmGap[t - 3]
            val row = xAll[t]
            row[0] = retNet[t] - retNet[t - 1]
            row[1] = retNet[t] - retNet[t - 3]
            row[2] = retNet[t] - retNet[t - 7]
            row[3] = isWknd

            val db1 = b4[t] - b4[t - 1]
            val db3 = b4[t] - b4[t - 3]
            val db5 = b4[t] - b4[t - 5]
            val db7 = b4[t] - b4[t - 7]
            val db10 = b4[t] - b4[t - 10]
            row[4] = max(0.0, db1); row[5] = min(0.0, db1)
            row[6] = max(0.0, db3); row[7] = min(0.0, db3)
            row[8] = max(0.0, db5); row[9] = min(0.0, db5)
            row[10] = max(0.0, db7); row[11] = min(0.0, db7)
            row[12] = max(0.0, db10); row[13] = min(0.0, db10)

            val dr1 = r4[t] - r4[t - 1]
            val dr3 = r4[t] - r4[t - 3]
            val dr5 = r4[t] - r4[t - 5]
            val dr7 = r4[t] - r4[t - 7]
            val dr10 = r4[t] - r4[t - 10]
            row[14] = max(0.0, dr1); row[15] = min(0.0, dr1)
            row[16] = max(0.0, dr3); row[17] = min(0.0, dr3)
            row[18] = max(0.0, dr5); row[19] = min(0.0, dr5)
            row[20] = max(0.0, dr7); row[21] = min(0.0, dr7)
            row[22] = max(0.0, dr10); row[23] = min(0.0, dr10)

            row[24] = max(0.0, gapNow)
            row[25] = min(0.0, gapNow)
            row[26] = gapNow - gapPrev3
            row[27] = fx[t] - fx[t - 5]
            row[28] = cr[t] - cr[t - 5]
            row[29] = m4[t] - m4[t - 2]
            row[30] = m4[t] - m4[t - 4]
            row[31] = m4[t] - m4[t - 7]
        }

        return AlignedDataset(calDates, retGross, retNet, xAll, rollCount)
    }

    /**
     * Runs a strictly out-of-sample walk-forward backtest over the last [days] calendar days
     * (default 30 days) for horizons +1, +2, +3, +5 using an explicit embargo of h days so
     * training rows never observe future retail targets inside the evaluated block.
     */
    fun evaluateRecentBacktest(
        retailRaw: TreeMap<LocalDate, Double>,
        brentRaw: TreeMap<LocalDate, Double>,
        rbobRaw: TreeMap<LocalDate, Double>,
        fxRaw: TreeMap<LocalDate, Double>,
        days: Int = 30,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): LiveTrackingReport? {
        return runCatching {
            if (retailRaw.isEmpty() || brentRaw.isEmpty() || rbobRaw.isEmpty() || fxRaw.isEmpty()) {
                return@runCatching null
            }
            val cacheKey = "${fuelType.storageKey}|${retailRaw.lastKey()}|${retailRaw.size}|${brentRaw.lastKey()}|$days"
            if (cacheKey == cachedBacktestKeys[fuelType]) {
                cachedBacktestReports[fuelType]?.let { return@runCatching it }
            }

            val ds = buildAlignedDataset(retailRaw, brentRaw, rbobRaw, fxRaw, fuelType) ?: return@runCatching null
            val calDates = ds.calDates
            val retGross = ds.retGross
            val retNet = ds.retNet
            val xAll = ds.xAll
            val n = calDates.size
            val validStart = 185

            val horizonBaselineMae = mapOf(
                1 to 0.0021,
                2 to 0.0040,
                3 to 0.0062,
                5 to 0.0116
            )
            val horizonAlpha = mapOf(
                1 to 15.0,
                2 to 15.0,
                3 to 50.0,
                5 to 150.0
            )

            val horizonsList = listOf(1, 2, 3, 5)
            val horizonMetrics = mutableListOf<HorizonLiveMetric>()
            val allEntries = mutableListOf<LiveEvalEntry>()
            val uniqueRefDates = linkedSetOf<LocalDate>()

            var decEval = 0
            var decDirEval = 0
            var decDirHits = 0
            var decAbsErrSum = 0.0

            for (h in horizonsList) {
                val idxEnd = n - h
                val total = idxEnd - validStart
                if (total < 140) continue

                val xH = Array(total) { i -> xAll[validStart + i] }
                val yNetH = DoubleArray(total) { i -> retNet[validStart + i + h] - retNet[validStart + i] }
                val yGrossH = DoubleArray(total) { i -> retGross[validStart + i + h] - retGross[validStart + i] }

                val evalDays = min(days, total - 100).coerceAtLeast(7)
                val splitStart = total - evalDays
                val step = 15
                val alpha = horizonAlpha[h] ?: 50.0
                val maxBound = 0.035 * sqrt(h.toDouble())

                var evalCount = 0
                var dirEval = 0
                var dirHits = 0
                var absErrSum = 0.0

                var offset = 0
                while (offset < evalDays) {
                    val teStart = splitStart + offset
                    val teEnd = min(teStart + step, total)
                    // Strict embargo: exclude any training sample whose target date >= teStart
                    val trEnd = (teStart - h).coerceAtLeast(80)
                    val fit = fitHuberRidge(xH, yNetH, trEnd, alpha, nIter = 8) ?: break

                    for (k in teStart until teEnd) {
                        val predGross = (predictSingle(xH[k], fit) * (1.0 + TAX_VAT)).coerceIn(-maxBound, maxBound)
                        if (!predGross.isFinite()) continue
                        val actualGross = yGrossH[k]
                        val absErr = abs(actualGross - predGross)
                        evalCount++
                        absErrSum += absErr

                        val dirHit: Boolean? = if (abs(actualGross) >= 0.002 || abs(predGross) >= 0.002) {
                            dirEval++
                            val hit = sign(actualGross) == sign(predGross)
                            if (hit) dirHits++
                            hit
                        } else {
                            null
                        }

                        val refDate = calDates[validStart + k]
                        val targetDate = calDates[validStart + k + h]
                        uniqueRefDates.add(refDate)
                        allEntries.add(
                            LiveEvalEntry(
                                refDateIso = refDate.toString(),
                                targetDateIso = targetDate.toString(),
                                horizonDays = h,
                                predictedDeltaEurL = predGross,
                                actualDeltaEurL = actualGross,
                                absErrorEurL = absErr,
                                directionHit = dirHit
                            )
                        )
                    }
                    offset += step
                }

                val hitRate = if (dirEval > 0) (dirHits.toDouble() / dirEval.toDouble()) * 100.0 else 0.0
                val mae = if (evalCount > 0) absErrSum / evalCount.toDouble() else 0.0
                horizonMetrics.add(
                    HorizonLiveMetric(
                        horizonDays = h,
                        evaluatedCount = evalCount,
                        directionEvaluated = dirEval,
                        directionHits = dirHits,
                        hitRatePct = hitRate,
                        realizedMaeEurL = mae,
                        backtestMaeEurL = horizonBaselineMae[h] ?: 0.006
                    )
                )

                if (h == 2 || h == 3) {
                    decEval += evalCount
                    decDirEval += dirEval
                    decDirHits += dirHits
                    decAbsErrSum += absErrSum
                }
            }

            if (allEntries.isEmpty()) return@runCatching null

            val sortedDates = uniqueRefDates.sorted()
            val sortedEntries = allEntries.sortedWith(
                compareByDescending<LiveEvalEntry> { it.targetDateIso }.thenBy { it.horizonDays }
            )
            val decHitRate = if (decDirEval > 0) (decDirHits.toDouble() / decDirEval.toDouble()) * 100.0 else 0.0
            val decMae = if (decEval > 0) decAbsErrSum / decEval.toDouble() else 0.0

            val report = LiveTrackingReport(
                trackedDays = sortedDates.size,
                targetDays = days,
                minDecisionDays = days,
                firstRecordDateIso = sortedDates.firstOrNull()?.toString(),
                lastRecordDateIso = sortedDates.lastOrNull()?.toString(),
                decisionEvaluatedCount = decEval,
                decisionDirectionEvaluated = decDirEval,
                decisionDirectionHits = decDirHits,
                decisionHitRatePct = decHitRate,
                decisionMaeEurL = decMae,
                pendingCount = 0,
                horizonMetrics = horizonMetrics,
                recentEntries = sortedEntries
            )
            cachedBacktestKeys[fuelType] = cacheKey
            cachedBacktestReports[fuelType] = report
            report
        }.getOrNull()
    }

    fun trainModelJson(
        retailRaw: TreeMap<LocalDate, Double>,
        brentRaw: TreeMap<LocalDate, Double>,
        rbobRaw: TreeMap<LocalDate, Double>,
        fxRaw: TreeMap<LocalDate, Double>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): String? {
        return runCatching {
            val ds = buildAlignedDataset(retailRaw, brentRaw, rbobRaw, fxRaw, fuelType) ?: return@runCatching null
            val calDates = ds.calDates
            val retGross = ds.retGross
            val retNet = ds.retNet
            val xAll = ds.xAll
            val rollCount = ds.rollCount
            val n = calDates.size
            val validStart = 185

            // 6. Walk-forward validation & final fit for +1, +2, +3, +5, +7, +10d
            val alphas = doubleArrayOf(15.0, 50.0, 150.0)
            val horizonsObj = JSONObject()

            for (h in listOf(1, 2, 3, 5, 7)) {
                val idxEnd = n - h
                val total = idxEnd - validStart
                if (total < 150) return@runCatching null

                val xH = Array(total) { i -> xAll[validStart + i] }
                val yNetH = DoubleArray(total) { i -> retNet[validStart + i + h] - retNet[validStart + i] }
                val yGrossH = DoubleArray(total) { i -> retGross[validStart + i + h] - retGross[validStart + i] }

                val testDays = min(180, total / 3).coerceAtLeast(30)
                val splitStart = total - testDays
                val step = 30

                var bestAlpha = 50.0
                var bestMae = Double.POSITIVE_INFINITY
                var bestPredsGross: DoubleArray? = null

                for (alpha in alphas) {
                    val predsGross = DoubleArray(testDays)
                    var offset = 0
                    while (offset < testDays) {
                        val trEnd = splitStart + offset
                        val teEnd = min(trEnd + step, total)
                        val fit = fitHuberRidge(xH, yNetH, trEnd, alpha, nIter = 8) ?: break
                        for (k in trEnd until teEnd) {
                            val pNet = predictSingle(xH[k], fit)
                            predsGross[offset + (k - trEnd)] = pNet * (1.0 + TAX_VAT)
                        }
                        offset += step
                    }

                    var absErrSum = 0.0
                    var validCount = 0
                    for (i in 0 until testDays) {
                        val pred = predsGross[i]
                        if (pred.isNaN() || pred.isInfinite()) {
                            validCount = 0
                            break
                        }
                        absErrSum += abs(yGrossH[splitStart + i] - pred)
                        validCount++
                    }
                    if (validCount == testDays) {
                        val mae = absErrSum / testDays.toDouble()
                        if (mae < bestMae) {
                            bestMae = mae
                            bestAlpha = alpha
                            bestPredsGross = predsGross
                        }
                    }
                }

                val predsBest = bestPredsGross ?: return@runCatching null
                val actualGross = DoubleArray(testDays) { i -> yGrossH[splitStart + i] }
                val corrR = pearsonCorr(actualGross, predsBest)

                var dirCount = 0
                var dirHits = 0
                for (i in 0 until testDays) {
                    if (abs(actualGross[i]) >= 0.002 || abs(predsBest[i]) >= 0.002) {
                        dirCount++
                        if (sign(actualGross[i]) == sign(predsBest[i])) dirHits++
                    }
                }
                val dirAcc = if (dirCount > 0) (dirHits.toDouble() / dirCount.toDouble()) * 100.0 else 50.0

                val maxMae = if (h <= 5) 0.055 else 0.085
                if (!bestMae.isFinite() || bestMae > maxMae || dirAcc < 45.0) {
                    return@runCatching null
                }

                val finalFit = fitHuberRidge(xH, yNetH, total, bestAlpha, nIter = 12) ?: return@runCatching null
                if (!isFiniteModel(finalFit)) return@runCatching null

                val hObj = JSONObject().apply {
                    put("best_model_backtest", "D_AECM_NetPreTax_HuberIRLS_OnDevice2Y")
                    put("test_days", testDays)
                    put("test_period", "${calDates[validStart + splitStart]} to ${calDates[idxEnd - 1]}")
                    put("mae_eur_l", roundDecimals(bestMae, 5))
                    put("corr_r", roundDecimals(corrR, 4))
                    put("dir_acc_pct", roundDecimals(dirAcc, 2))
                    put("alpha", bestAlpha)
                    put("intercept", finalFit.intercept)
                    put("features", JSONArray().apply { FEATURE_NAMES.forEach { put(it) } })
                    put("scaler_mean", JSONArray().apply { finalFit.mean.forEach { put(it) } })
                    put("scaler_scale", JSONArray().apply { finalFit.scale.forEach { put(it) } })
                    put("coef", JSONArray().apply { finalFit.coef.forEach { put(it) } })
                }
                horizonsObj.put("+${h}d", hObj)
            }

            val root = JSONObject().apply {
                put("version", "v6-device")
                put("fuel_type", fuelType.storageKey)
                put("ecm_mode", "net_pretax")
                put("tax_vat", TAX_VAT)
                put("tax_efk_eur_l", fuelType.efkEurPerL)
                put("tank_liters", 30.0)
                put("generated_from_last_date", calDates.last().toString())
                put("last_retail_price_eur", roundDecimals(retGross.last(), 4))
                put("last_net_pretax_eur", roundDecimals(retNet.last(), 4))
                put("rollovers_cleaned_count", rollCount)
                put("horizons", horizonsObj)
            }
            root.toString()
        }.getOrNull()
    }

    private fun cleanFuturesRolloversInPlace(
        dates: List<LocalDate>,
        b: MutableList<Double>,
        r: MutableList<Double>
    ): Int {
        var count = 0
        for (i in 1 until dates.size) {
            val dom = dates[i].dayOfMonth
            if (dom < 24 && dom > 4) continue
            if (b[i - 1] <= 0.0 || r[i - 1] <= 0.0 || b[i] <= 0.0 || r[i] <= 0.0) continue
            val rbRet = ln(r[i] / r[i - 1])
            val brRet = ln(b[i] / b[i - 1])

            if (abs(rbRet) >= 0.055 && abs(rbRet - brRet) >= 0.045) {
                val expectedR = r[i - 1] * exp(brRet)
                val ratio = r[i] / expectedR
                for (j in 0 until i) r[j] *= ratio
                count++
            } else if (abs(brRet) >= 0.065 && abs(brRet - rbRet) >= 0.055) {
                val expectedB = b[i - 1] * exp(rbRet)
                val ratio = b[i] / expectedB
                for (j in 0 until i) b[j] *= ratio
                count++
            }
        }
        return count
    }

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

    private fun fitHuberRidge(
        xRows: Array<DoubleArray>,
        y: DoubleArray,
        nRows: Int,
        alpha: Double,
        nIter: Int
    ): FittedRidge? {
        if (nRows < 40) return null
        val p = FEATURE_NAMES.size
        val dim = p + 1

        // Standardize features (matching inference z-clip [-3.5, 3.5])
        val mean = DoubleArray(p)
        for (i in 0 until nRows) {
            val row = xRows[i]
            for (j in 0 until p) mean[j] += row[j]
        }
        for (j in 0 until p) mean[j] /= nRows.toDouble()

        val scale = DoubleArray(p)
        for (i in 0 until nRows) {
            val row = xRows[i]
            for (j in 0 until p) {
                val diff = row[j] - mean[j]
                scale[j] += diff * diff
            }
        }
        for (j in 0 until p) {
            val sd = sqrt(scale[j] / nRows.toDouble())
            scale[j] = if (sd < 1e-9 || !sd.isFinite()) 1.0 else sd
        }

        val zMat = Array(nRows) { i ->
            val row = xRows[i]
            DoubleArray(p) { j -> ((row[j] - mean[j]) / scale[j]).coerceIn(-3.5, 3.5) }
        }

        // Exponential recency prior (half-life = 180d, floor = 0.25) so recent months carry more weight
        val decayRate = ln(2.0) / 180.0
        val priorW = DoubleArray(nRows) { i ->
            max(0.25, exp(-decayRate * (nRows - 1 - i).toDouble()))
        }
        val w = priorW.copyOf()
        var beta = DoubleArray(dim)
        val resid = DoubleArray(nRows)
        val absDev = DoubleArray(nRows)
        val aMat = Array(dim) { DoubleArray(dim) }
        val rhs = DoubleArray(dim)

        for (iter in 0 until nIter) {
            for (r in 0 until dim) {
                aMat[r].fill(0.0)
                rhs[r] = 0.0
            }

            // Symmetric weighted normal equations: (Z^T W Z + reg) beta = Z^T W y
            for (i in 0 until nRows) {
                val wi = w[i]
                val yi = y[i]
                val zi = zMat[i]
                aMat[0][0] += wi
                rhs[0] += wi * yi
                for (j in 0 until p) {
                    val wz = wi * zi[j]
                    val jp = j + 1
                    aMat[0][jp] += wz
                    rhs[jp] += wz * yi
                    val rowA = aMat[jp]
                    for (k in j until p) {
                        rowA[k + 1] += wz * zi[k]
                    }
                }
            }
            for (j in 0 until p) {
                val jp = j + 1
                aMat[jp][0] = aMat[0][jp]
                aMat[jp][jp] += alpha
                for (k in j + 1 until p) {
                    aMat[k + 1][jp] = aMat[jp][k + 1]
                }
            }

            beta = solveLinearSystem(aMat, rhs) ?: return null

            // Compute residuals & Huber weights via MAD
            for (i in 0 until nRows) {
                val zi = zMat[i]
                var pred = beta[0]
                for (j in 0 until p) pred += zi[j] * beta[j + 1]
                resid[i] = y[i] - pred
            }
            val med = medianOf(resid)
            for (i in 0 until nRows) absDev[i] = abs(resid[i] - med)
            val mad = medianOf(absDev) * 1.4826
            val delta = max(1.345 * mad, 1e-4)
            for (i in 0 until nRows) {
                val ar = abs(resid[i])
                val huberW = if (ar <= delta) 1.0 else delta / ar
                w[i] = priorW[i] * huberW
            }
        }

        val coef = DoubleArray(p) { j -> beta[j + 1] }
        return FittedRidge(mean = mean, scale = scale, intercept = beta[0], coef = coef)
    }

    private fun predictSingle(row: DoubleArray, fit: FittedRidge): Double {
        var pred = fit.intercept
        for (j in fit.coef.indices) {
            val z = ((row[j] - fit.mean[j]) / fit.scale[j]).coerceIn(-3.5, 3.5)
            pred += z * fit.coef[j]
        }
        return pred
    }

    private fun solveLinearSystem(aIn: Array<DoubleArray>, bIn: DoubleArray): DoubleArray? {
        val n = bIn.size
        val m = Array(n) { r ->
            DoubleArray(n + 1) { c -> if (c < n) aIn[r][c] else bIn[r] }
        }
        for (col in 0 until n) {
            var pivot = col
            var maxAbs = abs(m[col][col])
            for (r in col + 1 until n) {
                val v = abs(m[r][col])
                if (v > maxAbs) {
                    maxAbs = v
                    pivot = r
                }
            }
            if (maxAbs < 1e-12 || !maxAbs.isFinite()) return null
            if (pivot != col) {
                val tmp = m[col]
                m[col] = m[pivot]
                m[pivot] = tmp
            }
            val rowC = m[col]
            val div = rowC[col]
            for (j in col..n) rowC[j] /= div
            for (r in 0 until n) {
                if (r == col) continue
                val rowR = m[r]
                val factor = rowR[col]
                if (abs(factor) < 1e-15) continue
                for (j in col..n) rowR[j] -= factor * rowC[j]
            }
        }
        return DoubleArray(n) { i -> m[i][n] }
    }

    private fun medianOf(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val copy = values.copyOf()
        copy.sort()
        val mid = copy.size / 2
        return if (copy.size % 2 == 1) copy[mid] else (copy[mid - 1] + copy[mid]) * 0.5
    }

    private fun pearsonCorr(a: DoubleArray, b: DoubleArray): Double {
        val n = a.size
        if (n < 3) return 0.0
        var ma = 0.0; var mb = 0.0
        for (i in 0 until n) {
            ma += a[i]; mb += b[i]
        }
        ma /= n.toDouble(); mb /= n.toDouble()
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in 0 until n) {
            val xa = a[i] - ma
            val xb = b[i] - mb
            num += xa * xb
            da += xa * xa
            db += xb * xb
        }
        val denom = sqrt(da * db)
        return if (denom < 1e-12) 0.0 else (num / denom).coerceIn(-1.0, 1.0)
    }

    private fun isFiniteModel(fit: FittedRidge): Boolean {
        if (!fit.intercept.isFinite()) return false
        for (i in fit.coef.indices) {
            if (!fit.mean[i].isFinite() || !fit.scale[i].isFinite() || !fit.coef[i].isFinite()) return false
        }
        return true
    }

    private fun roundDecimals(v: Double, decimals: Int): Double {
        if (!v.isFinite()) return 0.0
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return round(v * factor) / factor
    }
}
