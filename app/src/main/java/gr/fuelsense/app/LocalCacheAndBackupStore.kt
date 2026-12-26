package gr.fuelsense.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.TreeMap

data class CachedMarketHistory(
    val savedAtMs: Long,
    val retailSavedAtMs: Long,
    val retail: TreeMap<LocalDate, Double>,
    val brent: TreeMap<LocalDate, Double>,
    val rbob: TreeMap<LocalDate, Double>,
    val fx: TreeMap<LocalDate, Double>
)

data class BackupRestoreResult(
    val ok: Boolean,
    val message: String,
    val restoredStationsCount: Int = 0
)

object LocalCacheAndBackupStore {
    private const val PREFS = "fuelsense_cache_meta_v1"
    private const val KEY_LAST_REFRESH_MS = "last_stations_refresh_ms"

    private const val FORECAST_CACHE_FILE = "last_forecast_v1.json"
    private const val MARKET_HISTORY_FILE = "market_history_v1.json"
    private const val MAX_HISTORY_ENTRIES = 820

    private fun lastRefreshKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_LAST_REFRESH_MS else "last_stations_refresh_${fuelType.storageKey}_ms"

    private fun forecastCacheFilename(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) FORECAST_CACHE_FILE else "last_forecast_${fuelType.storageKey}_v1.json"

    private fun marketHistoryFilename(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) MARKET_HISTORY_FILE else "market_history_${fuelType.storageKey}_v1.json"

    fun loadLastRefreshTimestamp(context: Context, fuelType: FuelType = FuelType.UNLEADED_95): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(lastRefreshKey(fuelType), 0L)
    }

    fun saveLastRefreshTimestamp(
        context: Context,
        epochMs: Long,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong(lastRefreshKey(fuelType), epochMs).apply()
    }

    /**
     * Builds instant station quotes from local disk cache + manual overrides on app startup
     * so stations render immediately (<50ms) before any network request completes.
     */
    fun buildCachedStationQuotes(
        context: Context,
        stations: List<SavedStation>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): List<LiveStationQuote> {
        if (stations.isEmpty()) return emptyList()
        val manualMap = StationStore.loadManualQuotes(context, fuelType)
        val cacheMap = StationStore.loadCachedQuotes(context, fuelType)
        val result = stations.map { st ->
            val manual = manualMap[st.id]
            val cached = cacheMap[st.id]
            val useManual = manual != null && (cached?.declaredAtEpochMs == null || manual.updatedAtEpochMs >= cached.declaredAtEpochMs)
            when {
                useManual && manual != null -> {
                    val (dt, ageH) = GeoMatchUtils.formatTimestampAthens(manual.updatedAtEpochMs)
                    LiveStationQuote(
                        station = st,
                        priceEur = manual.priceEur,
                        fuelName = cached?.fuelName ?: fuelType.fullLabel,
                        winningSource = PriceSource.MANUAL,
                        declaredAtEpochMs = manual.updatedAtEpochMs,
                        uploadedAtDisplay = dt,
                        ageHours = ageH,
                        isRegular95 = true,
                        hasManualOverride = true
                    )
                }
                cached != null -> {
                    val (dt, ageH) = GeoMatchUtils.formatTimestampAthens(cached.declaredAtEpochMs)
                    LiveStationQuote(
                        station = st,
                        priceEur = cached.priceEur,
                        fuelName = cached.fuelName,
                        winningSource = PriceSource.CACHE,
                        declaredAtEpochMs = cached.declaredAtEpochMs,
                        uploadedAtDisplay = dt,
                        ageHours = ageH,
                        isRegular95 = cached.isRegular95,
                        hasManualOverride = manual != null
                    )
                }
                else -> {
                    LiveStationQuote(
                        station = st,
                        priceEur = null,
                        fuelName = null,
                        winningSource = null,
                        declaredAtEpochMs = null,
                        uploadedAtDisplay = "Αναμονή...",
                        ageHours = null,
                        hasManualOverride = false
                    )
                }
            }
        }
        return result.sortedBy { it.priceEur ?: 99.0 }
    }

    // -----------------------------------------------------------------------
    // Last MarketForecastResult Disk Cache
    // -----------------------------------------------------------------------
    fun saveForecastResult(
        context: Context,
        res: MarketForecastResult,
        fuelType: FuelType = res.fuelType
    ) {
        if (res.error != null || res.horizons.isEmpty()) return
        runCatching {
            val root = JSONObject().apply {
                put("savedAtMs", System.currentTimeMillis())
                put("fuelType", fuelType.storageKey)
                put("refDate", res.refDate)
                put("latestRetailAvgEur", res.latestRetailAvgEur)
                put("todayEstPriceEur", res.todayEstPriceEur)
                put("latestBrentUsd", res.latestBrentUsd)
                put("latestRbobUsd", res.latestRbobUsd)
                put("latestEurUsd", res.latestEurUsd)
                put("tankLiters", res.tankLiters)
                put("fillMode", res.fillMode.storageKey)
                put("fillBudgetEur", res.fillBudgetEur)
                put("overallSignal", res.overallSignal.name)
                put("headline", res.headline)
                put("subline", res.subline)
                put("bestActionGainEur", res.bestActionGainEur)
                put("bestActionGainLiters", res.bestActionGainLiters)
                put("retailDataDate", res.retailDataDate)
                put("retailLagDays", res.retailLagDays)
                put("modelVersionLabel", res.modelVersionLabel)
                put("modelTrainedUntil", res.modelTrainedUntil)
                put("confidenceLevel", res.confidenceLevel.name)
                put("confidenceScore", res.confidenceScore)
                put("rolloverCleanedRecent", res.rolloverCleanedRecent)
                put("wholesaleSourceUsed", res.wholesaleSourceUsed)
                put("netPreTaxRetailEur", res.netPreTaxRetailEur)
                put("refThresholdEurL", res.refThresholdEurL)
                put("hasDirect10dModel", res.hasDirect10dModel)

                val diagArr = JSONArray()
                res.diagnostics.forEach { diagArr.put(it) }
                put("diagnostics", diagArr)

                res.liveScorecard?.let { sc ->
                    put("liveScorecard", JSONObject().apply {
                        put("evaluatedCount", sc.evaluatedCount)
                        put("directionHits", sc.directionHits)
                        put("hitRatePct", sc.hitRatePct)
                        put("realizedMaeEurL", sc.realizedMaeEurL)
                        put("directionEvaluated", sc.directionEvaluated)
                        put("trackedDays", sc.trackedDays)
                        put("targetWindowDays", sc.targetWindowDays)
                    })
                }

                val hArr = JSONArray()
                res.horizons.forEach { h ->
                    hArr.put(JSONObject().apply {
                        put("horizonDays", h.horizonDays)
                        put("label", h.label)
                        put("deltaEurPerL", h.deltaEurPerL)
                        put("deltaPct", h.deltaPct)
                        put("deltaForTankEur", h.deltaForTankEur)
                        put("deltaLitersForBudget", h.deltaLitersForBudget)
                        put("dirAccPct", h.dirAccPct)
                        put("signal", h.signal.name)
                        put("maeEurL", h.maeEurL)
                        put("thresholdEurL", h.thresholdEurL)
                    })
                }
                put("horizons", hArr)

                val cArr = JSONArray()
                res.chartPoints.forEach { pt ->
                    cArr.put(JSONObject().apply {
                        put("dateIso", pt.dateIso)
                        put("shortLabel", pt.shortLabel)
                        put("dayOffset", pt.dayOffset)
                        put("priceEur", pt.priceEur)
                        put("isForecast", pt.isForecast)
                        put("isDirectModel", pt.isDirectModel)
                        put("bandHalfWidthEur", pt.bandHalfWidthEur)
                    })
                }
                put("chartPoints", cArr)

                val iArr = JSONArray()
                res.internationalPoints30d.forEach { ip ->
                    iArr.put(JSONObject().apply {
                        put("dateIso", ip.dateIso)
                        put("shortLabel", ip.shortLabel)
                        put("rbobEurPerL", ip.rbobEurPerL)
                        put("brentEurPerL", ip.brentEurPerL)
                        put("eurUsd", ip.eurUsd)
                        put("brentUsdPerBbl", ip.brentUsdPerBbl)
                    })
                }
                put("internationalPoints30d", iArr)
            }
            val file = File(context.filesDir, forecastCacheFilename(fuelType))
            file.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun loadForecastResult(
        context: Context,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): Pair<MarketForecastResult, Long>? {
        return runCatching {
            val file = File(context.filesDir, forecastCacheFilename(fuelType))
            if (!file.exists()) return null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val savedAtMs = root.optLong("savedAtMs", 0L)
            val horizonsArr = root.optJSONArray("horizons") ?: return null
            val horizons = mutableListOf<HorizonForecast>()
            for (i in 0 until horizonsArr.length()) {
                val o = horizonsArr.getJSONObject(i)
                horizons.add(
                    HorizonForecast(
                        horizonDays = o.getInt("horizonDays"),
                        label = o.getString("label"),
                        deltaEurPerL = o.getDouble("deltaEurPerL"),
                        deltaPct = o.getDouble("deltaPct"),
                        deltaForTankEur = o.getDouble("deltaForTankEur"),
                        deltaLitersForBudget = o.optDouble("deltaLitersForBudget", 0.0),
                        dirAccPct = o.getDouble("dirAccPct"),
                        signal = runCatching { ForecastSignal.valueOf(o.getString("signal")) }.getOrDefault(ForecastSignal.NEUTRAL),
                        maeEurL = o.optDouble("maeEurL", 0.004),
                        thresholdEurL = o.optDouble("thresholdEurL", 0.004)
                    )
                )
            }
            if (horizons.isEmpty()) return null

            val diagList = mutableListOf<String>()
            val diagArr = root.optJSONArray("diagnostics")
            if (diagArr != null) {
                for (i in 0 until diagArr.length()) diagList.add(diagArr.getString(i))
            }

            val scObj = root.optJSONObject("liveScorecard")
            val scorecard = scObj?.let {
                LiveScorecard(
                    evaluatedCount = it.getInt("evaluatedCount"),
                    directionHits = it.getInt("directionHits"),
                    hitRatePct = it.getDouble("hitRatePct"),
                    realizedMaeEurL = it.getDouble("realizedMaeEurL"),
                    directionEvaluated = it.optInt("directionEvaluated", 0),
                    trackedDays = it.optInt("trackedDays", 0),
                    targetWindowDays = it.optInt("targetWindowDays", 21)
                )
            }

            val chartPts = mutableListOf<PriceChartPoint>()
            val cArr = root.optJSONArray("chartPoints")
            if (cArr != null) {
                for (i in 0 until cArr.length()) {
                    val o = cArr.getJSONObject(i)
                    chartPts.add(
                        PriceChartPoint(
                            dateIso = o.getString("dateIso"),
                            shortLabel = o.getString("shortLabel"),
                            dayOffset = o.getInt("dayOffset"),
                            priceEur = o.getDouble("priceEur"),
                            isForecast = o.getBoolean("isForecast"),
                            isDirectModel = o.optBoolean("isDirectModel", true),
                            bandHalfWidthEur = o.optDouble("bandHalfWidthEur", 0.0)
                        )
                    )
                }
            }

            val intlPts = mutableListOf<InternationalPricePoint>()
            val iArr = root.optJSONArray("internationalPoints30d")
            if (iArr != null) {
                for (i in 0 until iArr.length()) {
                    val o = iArr.getJSONObject(i)
                    intlPts.add(
                        InternationalPricePoint(
                            dateIso = o.getString("dateIso"),
                            shortLabel = o.getString("shortLabel"),
                            rbobEurPerL = o.getDouble("rbobEurPerL"),
                            brentEurPerL = o.getDouble("brentEurPerL"),
                            eurUsd = o.getDouble("eurUsd"),
                            brentUsdPerBbl = o.optDouble("brentUsdPerBbl", 0.0)
                        )
                    )
                }
            }

            val result = MarketForecastResult(
                refDate = root.optString("refDate", "—"),
                latestRetailAvgEur = root.getDouble("latestRetailAvgEur"),
                latestBrentUsd = root.getDouble("latestBrentUsd"),
                latestRbobUsd = root.getDouble("latestRbobUsd"),
                latestEurUsd = root.getDouble("latestEurUsd"),
                tankLiters = root.optDouble("tankLiters", 30.0),
                fillMode = FillInputMode.fromKey(root.optString("fillMode", null)),
                fillBudgetEur = root.optDouble("fillBudgetEur", 30.0),
                overallSignal = runCatching { ForecastSignal.valueOf(root.getString("overallSignal")) }.getOrDefault(ForecastSignal.NEUTRAL),
                headline = root.getString("headline"),
                subline = root.getString("subline"),
                bestActionGainEur = root.optDouble("bestActionGainEur", 0.0),
                bestActionGainLiters = root.optDouble("bestActionGainLiters", 0.0),
                horizons = horizons,
                error = null,
                retailDataDate = root.optString("retailDataDate", "—"),
                retailLagDays = root.optInt("retailLagDays", 0),
                modelVersionLabel = root.optString("modelVersionLabel", "v6"),
                modelTrainedUntil = root.optString("modelTrainedUntil", "—"),
                confidenceLevel = runCatching { ConfidenceLevel.valueOf(root.getString("confidenceLevel")) }.getOrDefault(ConfidenceLevel.MEDIUM),
                confidenceScore = root.optInt("confidenceScore", 70),
                diagnostics = diagList,
                rolloverCleanedRecent = root.optBoolean("rolloverCleanedRecent", false),
                wholesaleSourceUsed = root.optBoolean("wholesaleSourceUsed", false),
                netPreTaxRetailEur = root.optDouble("netPreTaxRetailEur", 0.0),
                liveScorecard = scorecard,
                refThresholdEurL = root.optDouble("refThresholdEurL", 0.004),
                chartPoints = chartPts,
                hasDirect10dModel = root.optBoolean("hasDirect10dModel", false),
                internationalPoints30d = intlPts,
                fuelType = FuelType.fromKey(root.optString("fuelType", fuelType.storageKey)),
                todayEstPriceEur = root.optDouble("todayEstPriceEur", 0.0)
            )
            result to savedAtMs
        }.getOrNull()
    }

    // -----------------------------------------------------------------------
    // 2-Year Market History Disk Cache (delta 1mo Yahoo updates after first load)
    // -----------------------------------------------------------------------
    private fun encodeSeries(map: TreeMap<LocalDate, Double>): JSONObject {
        val obj = JSONObject()
        val keys = map.keys.toList()
        val keep = if (keys.size > MAX_HISTORY_ENTRIES) keys.takeLast(MAX_HISTORY_ENTRIES) else keys
        for (d in keep) {
            map[d]?.let { obj.put(d.toString(), it) }
        }
        return obj
    }

    private fun decodeSeries(obj: JSONObject?): TreeMap<LocalDate, Double> {
        val map = TreeMap<LocalDate, Double>()
        if (obj == null) return map
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optDouble(k, Double.NaN)
            if (v.isNaN() || v <= 0.0) continue
            runCatching { LocalDate.parse(k) }.getOrNull()?.let { dt ->
                map[dt] = v
            }
        }
        return map
    }

    fun loadMarketHistory(
        context: Context,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): CachedMarketHistory? {
        return runCatching {
            val file = File(context.filesDir, marketHistoryFilename(fuelType))
            if (!file.exists()) return null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val savedAtMs = root.optLong("savedAtMs", 0L)
            val retailSavedAtMs = root.optLong("retailSavedAtMs", savedAtMs)
            val retail = decodeSeries(root.optJSONObject("retail"))
            val brent = decodeSeries(root.optJSONObject("brent"))
            val rbob = decodeSeries(root.optJSONObject("rbob"))
            val fx = decodeSeries(root.optJSONObject("fx"))
            if (retail.size < 200 || brent.size < 200 || rbob.size < 200 || fx.size < 200) {
                return null
            }
            CachedMarketHistory(savedAtMs, retailSavedAtMs, retail, brent, rbob, fx)
        }.getOrNull()
    }

    fun saveMarketHistory(
        context: Context,
        retail: TreeMap<LocalDate, Double>,
        brent: TreeMap<LocalDate, Double>,
        rbob: TreeMap<LocalDate, Double>,
        fx: TreeMap<LocalDate, Double>,
        retailSavedAtMs: Long,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        if (retail.size < 200 || brent.size < 200 || rbob.size < 200 || fx.size < 200) return
        runCatching {
            val root = JSONObject().apply {
                put("savedAtMs", System.currentTimeMillis())
                put("retailSavedAtMs", retailSavedAtMs)
                put("retail", encodeSeries(retail))
                put("brent", encodeSeries(brent))
                put("rbob", encodeSeries(rbob))
                put("fx", encodeSeries(fx))
            }
            val file = File(context.filesDir, marketHistoryFilename(fuelType))
            file.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    // -----------------------------------------------------------------------
    // Full JSON Backup & Restore (Stations, Manual Prices, Settings, History)
    // -----------------------------------------------------------------------
    fun exportBackupJson(context: Context): String {
        val stations = StationStore.loadStations(context)
        val stationsArr = JSONArray()
        stations.forEach { st ->
            stationsArr.put(JSONObject().apply {
                put("id", st.id)
                put("deixtoId", st.deixtoId ?: "")
                put("fuelmapId", st.fuelmapId ?: "")
                put("brand", st.brand)
                put("label", st.label)
                put("address", st.address)
                put("lat", st.lat)
                put("lon", st.lon)
            })
        }

        fun encodeManualMap(map: Map<String, ManualPriceEntry>): JSONObject {
            val obj = JSONObject()
            map.forEach { (id, entry) ->
                obj.put(id, JSONObject().apply {
                    put("priceEur", entry.priceEur)
                    put("updatedAtEpochMs", entry.updatedAtEpochMs)
                })
            }
            return obj
        }
        val manualObj = encodeManualMap(StationStore.loadManualQuotes(context, FuelType.UNLEADED_95))
        val manualDieselObj = encodeManualMap(StationStore.loadManualQuotes(context, FuelType.DIESEL))

        val fillSel = StationStore.loadFillSelection(context)
        val (forecastLogRaw, stationHistoryRaw) = ForecastHistoryStore.exportRawJson(context, FuelType.UNLEADED_95)
        val (forecastLogDieselRaw, stationHistoryDieselRaw) = ForecastHistoryStore.exportRawJson(context, FuelType.DIESEL)

        val root = JSONObject().apply {
            put("app", "FuelSenseGR")
            put("backupVersion", 2)
            put("exportedAtMs", System.currentTimeMillis())
            put("selectedFuelType", StationStore.loadSelectedFuelType(context).storageKey)
            put("stations", stationsArr)
            put("manualQuotes", manualObj)
            put("manualQuotesDiesel", manualDieselObj)
            put("fillSelection", JSONObject().apply {
                put("mode", fillSel.mode.storageKey)
                put("liters", fillSel.liters)
                put("euros", fillSel.euros)
            })
            put("themeId", ThemeStore.loadThemeId(context).storageKey)
            put("viewMode", ThemeStore.loadViewMode(context).storageKey)
            put("refreshMode", ThemeStore.loadRefreshMode(context).storageKey)
            if (!forecastLogRaw.isNullOrBlank()) put("forecastLogRaw", forecastLogRaw)
            if (!stationHistoryRaw.isNullOrBlank()) put("stationHistoryRaw", stationHistoryRaw)
            if (!forecastLogDieselRaw.isNullOrBlank()) put("forecastLogDieselRaw", forecastLogDieselRaw)
            if (!stationHistoryDieselRaw.isNullOrBlank()) put("stationHistoryDieselRaw", stationHistoryDieselRaw)
        }
        return root.toString(2)
    }

    fun importBackupJson(context: Context, rawJson: String): BackupRestoreResult {
        return try {
            val root = JSONObject(rawJson)
            if (root.optString("app", "") != "FuelSenseGR" && !root.has("stations")) {
                return BackupRestoreResult(false, "Μη έγκυρο αρχείο backup FuelSense GR.")
            }

            var restoredStationsCount = 0
            root.optJSONArray("stations")?.let { arr ->
                val list = mutableListOf<SavedStation>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    list.add(
                        SavedStation(
                            id = id,
                            deixtoId = o.optString("deixtoId", "").ifBlank { null },
                            fuelmapId = o.optString("fuelmapId", "").ifBlank { null },
                            brand = o.optString("brand", ""),
                            label = o.optString("label", ""),
                            address = o.optString("address", ""),
                            lat = o.optDouble("lat", 0.0),
                            lon = o.optDouble("lon", 0.0)
                        )
                    )
                }
                val capped = list.take(StationStore.MAX_STATIONS)
                StationStore.saveStations(context, capped)
                restoredStationsCount = capped.size
            }

            fun restoreManuals(mObj: JSONObject?, ft: FuelType) {
                if (mObj == null) return
                val keys = mObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val item = mObj.optJSONObject(k) ?: continue
                    val pr = item.optDouble("priceEur", Double.NaN)
                    val ts = item.optLong("updatedAtEpochMs", System.currentTimeMillis())
                    if (!pr.isNaN() && pr in 0.8..3.5) {
                        StationStore.saveManualQuote(context, k, pr, ts, ft)
                    }
                }
            }
            restoreManuals(root.optJSONObject("manualQuotes"), FuelType.UNLEADED_95)
            restoreManuals(root.optJSONObject("manualQuotesDiesel"), FuelType.DIESEL)
            root.optString("selectedFuelType", "").takeIf { it.isNotBlank() }?.let {
                StationStore.saveSelectedFuelType(context, FuelType.fromKey(it))
            }

            root.optJSONObject("fillSelection")?.let { fObj ->
                val mode = FillInputMode.fromKey(fObj.optString("mode", null))
                val liters = fObj.optDouble("liters", 30.0).coerceIn(5.0, 120.0)
                val euros = fObj.optDouble("euros", 30.0).coerceIn(5.0, 200.0)
                StationStore.saveFillSelection(context, FillSelection(mode, liters, euros))
            }

            root.optString("themeId", "").takeIf { it.isNotBlank() }?.let {
                ThemeStore.saveThemeId(context, FuelSenseThemeId.fromKey(it))
            }
            root.optString("viewMode", "").takeIf { it.isNotBlank() }?.let {
                ThemeStore.saveViewMode(context, AppViewMode.fromKey(it))
            }
            root.optString("refreshMode", "").takeIf { it.isNotBlank() }?.let {
                ThemeStore.saveRefreshMode(context, ForegroundRefreshMode.fromKey(it))
            }

            val fLog = root.optString("forecastLogRaw", "").takeIf { it.isNotBlank() }
            val sHist = root.optString("stationHistoryRaw", "").takeIf { it.isNotBlank() }
            ForecastHistoryStore.importRawJson(context, fLog, sHist, FuelType.UNLEADED_95)
            val fLogD = root.optString("forecastLogDieselRaw", "").takeIf { it.isNotBlank() }
            val sHistD = root.optString("stationHistoryDieselRaw", "").takeIf { it.isNotBlank() }
            ForecastHistoryStore.importRawJson(context, fLogD, sHistD, FuelType.DIESEL)

            BackupRestoreResult(
                ok = true,
                message = "Επαναφέρθηκαν $restoredStationsCount πρατήρια, ρυθμίσεις & ιστορικό.",
                restoredStationsCount = restoredStationsCount
            )
        } catch (e: Exception) {
            BackupRestoreResult(false, "Αποτυχία εισαγωγής: ${e.message ?: "μη έγκυρο JSON"}")
        }
    }
}
