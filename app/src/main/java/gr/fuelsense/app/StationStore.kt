package gr.fuelsense.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object StationStore {
    // Ίδιο όνομα SharedPreferences & keys με τη v1 ώστε η αναβάθμιση «από πάνω»
    // να διατηρεί αυτόματα τα αποθηκευμένα πρατήρια και τα λίτρα ρεζερβουάρ.
    private const val PREFS = "fuelsense_prefs_v1"
    private const val KEY_STATIONS = "saved_stations_json"
    private const val KEY_TANK_LITERS = "tank_liters"
    private const val KEY_FILL_EUROS = "fill_euros"
    private const val KEY_FILL_MODE = "fill_mode"
    private const val KEY_MANUAL_QUOTES = "manual_quotes_json"
    private const val KEY_CACHED_QUOTES = "cached_quotes_json"
    private const val KEY_SELECTED_FUEL = "selected_fuel_type"

    const val MAX_STATIONS = 15

    private fun manualKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_MANUAL_QUOTES else "manual_quotes_${fuelType.storageKey}_json"

    private fun cachedKey(fuelType: FuelType): String =
        if (fuelType == FuelType.UNLEADED_95) KEY_CACHED_QUOTES else "cached_quotes_${fuelType.storageKey}_json"

    fun loadSelectedFuelType(context: Context): FuelType {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return FuelType.fromKey(prefs.getString(KEY_SELECTED_FUEL, null))
    }

    fun saveSelectedFuelType(context: Context, fuelType: FuelType) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SELECTED_FUEL, fuelType.storageKey).apply()
    }

    val DEFAULT_STATIONS: List<SavedStation> = emptyList()

    fun loadTankLiters(context: Context): Double {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getFloat(KEY_TANK_LITERS, 30.0f)
        return raw.toDouble().coerceIn(5.0, 120.0)
    }

    fun saveTankLiters(context: Context, liters: Double) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putFloat(KEY_TANK_LITERS, liters.toFloat()).apply()
    }

    fun loadFillSelection(context: Context): FillSelection {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val liters = prefs.getFloat(KEY_TANK_LITERS, 30.0f).toDouble().coerceIn(5.0, 120.0)
        val euros = prefs.getFloat(KEY_FILL_EUROS, 30.0f).toDouble().coerceIn(5.0, 200.0)
        val mode = FillInputMode.fromKey(prefs.getString(KEY_FILL_MODE, null))
        return FillSelection(mode = mode, liters = liters, euros = euros)
    }

    fun saveFillSelection(context: Context, selection: FillSelection) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_FILL_MODE, selection.mode.storageKey)
            .putFloat(KEY_TANK_LITERS, selection.liters.toFloat())
            .putFloat(KEY_FILL_EUROS, selection.euros.toFloat())
            .apply()
    }

    fun loadStations(context: Context): List<SavedStation> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STATIONS, null) ?: return DEFAULT_STATIONS
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SavedStation>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                val deixtoId = o.optString("deixtoId", "").ifBlank {
                    if (id.startsWith("fm_")) null else id
                }
                val fuelmapId = o.optString("fuelmapId", "").ifBlank { null }
                list.add(
                    SavedStation(
                        id = id,
                        deixtoId = deixtoId,
                        fuelmapId = fuelmapId,
                        brand = o.optString("brand", ""),
                        label = o.optString("label", ""),
                        address = o.optString("address", ""),
                        lat = o.optDouble("lat", 0.0),
                        lon = o.optDouble("lon", 0.0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            DEFAULT_STATIONS
        }
    }

    fun saveStations(context: Context, stations: List<SavedStation>) {
        val arr = JSONArray()
        stations.take(MAX_STATIONS).forEach { st ->
            arr.put(
                JSONObject().apply {
                    put("id", st.id)
                    put("deixtoId", st.deixtoId ?: "")
                    put("fuelmapId", st.fuelmapId ?: "")
                    put("brand", st.brand)
                    put("label", st.label)
                    put("address", st.address)
                    put("lat", st.lat)
                    put("lon", st.lon)
                }
            )
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_STATIONS, arr.toString()).apply()
    }

    fun updateStationLinkedIds(
        context: Context,
        stationId: String,
        newDeixtoId: String?,
        newFuelmapId: String?
    ): List<SavedStation> {
        val current = loadStations(context)
        var changed = false
        val updated = current.map { st ->
            if (st.id != stationId) st
            else {
                val mergedDeixto = newDeixtoId?.takeIf { it.isNotBlank() } ?: st.deixtoId
                val mergedFm = newFuelmapId?.takeIf { it.isNotBlank() } ?: st.fuelmapId
                if (mergedDeixto != st.deixtoId || mergedFm != st.fuelmapId) {
                    changed = true
                    st.copy(deixtoId = mergedDeixto, fuelmapId = mergedFm)
                } else st
            }
        }
        if (changed) saveStations(context, updated)
        return updated
    }

    fun loadManualQuotes(
        context: Context,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): Map<String, ManualPriceEntry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(manualKey(fuelType), null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, ManualPriceEntry>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val item = obj.optJSONObject(k) ?: continue
                val pr = item.optDouble("priceEur", Double.NaN)
                val ts = item.optLong("updatedAtEpochMs", 0L)
                if (!pr.isNaN() && pr in 0.8..3.5 && ts > 0L) {
                    map[k] = ManualPriceEntry(k, pr, ts)
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveManualQuote(
        context: Context,
        stationId: String,
        priceEur: Double,
        updatedAtEpochMs: Long,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        val current = loadManualQuotes(context, fuelType).toMutableMap()
        current[stationId] = ManualPriceEntry(stationId, priceEur, updatedAtEpochMs)
        persistManualMap(context, current, fuelType)
    }

    fun clearManualQuote(
        context: Context,
        stationId: String,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        val current = loadManualQuotes(context, fuelType).toMutableMap()
        if (current.remove(stationId) != null) {
            persistManualMap(context, current, fuelType)
        }
    }

    fun clearAllManualQuotesForStation(context: Context, stationId: String) {
        FuelType.entries.forEach { ft -> clearManualQuote(context, stationId, ft) }
    }

    private fun persistManualMap(
        context: Context,
        map: Map<String, ManualPriceEntry>,
        fuelType: FuelType
    ) {
        val obj = JSONObject()
        map.forEach { (id, entry) ->
            obj.put(
                id,
                JSONObject().apply {
                    put("priceEur", entry.priceEur)
                    put("updatedAtEpochMs", entry.updatedAtEpochMs)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(manualKey(fuelType), obj.toString())
            .apply()
    }

    fun loadCachedQuotes(
        context: Context,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): Map<String, CachedStationQuote> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(cachedKey(fuelType), null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, CachedStationQuote>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val item = obj.optJSONObject(k) ?: continue
                val pr = item.optDouble("priceEur", Double.NaN)
                if (pr.isNaN() || pr !in 0.8..3.5) continue
                val srcName = item.optString("source", PriceSource.CACHE.name)
                val src = try {
                    PriceSource.valueOf(srcName)
                } catch (_: Exception) {
                    PriceSource.CACHE
                }
                val tsRaw = item.optLong("declaredAtEpochMs", -1L)
                map[k] = CachedStationQuote(
                    stationId = k,
                    source = src,
                    priceEur = pr,
                    fuelName = item.optString("fuelName", fuelType.fullLabel),
                    declaredAtEpochMs = if (tsRaw > 0L) tsRaw else null,
                    isRegular95 = item.optBoolean("isRegular95", true)
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveCachedQuotes(
        context: Context,
        quotes: Map<String, CachedStationQuote>,
        fuelType: FuelType = FuelType.UNLEADED_95
    ) {
        val obj = JSONObject()
        quotes.forEach { (id, q) ->
            obj.put(
                id,
                JSONObject().apply {
                    put("source", q.source.name)
                    put("priceEur", q.priceEur)
                    put("fuelName", q.fuelName)
                    put("declaredAtEpochMs", q.declaredAtEpochMs ?: -1L)
                    put("isRegular95", q.isRegular95)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(cachedKey(fuelType), obj.toString())
            .apply()
    }
}
