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
    private const val KEY_MANUAL_QUOTES = "manual_quotes_json"
    private const val KEY_CACHED_QUOTES = "cached_quotes_json"

    private val KNOWN_FUELMAP_BY_DEIXTO = mapOf(
        "11902" to "58389a9bfd99c606bbec84b54f0e2fd8",
        "13060" to "ef167732ba11ce3b97ec58d7fd7285f5",
        "11927" to "7a7660e12f0d785e755755b03f23d72c"
    )

    val DEFAULT_STATIONS = listOf(
        SavedStation(
            id = "11902",
            deixtoId = "11902",
            fuelmapId = "58389a9bfd99c606bbec84b54f0e2fd8",
            brand = "AVIN",
            label = "AVIN — Θρακομακεδόνων 125",
            address = "ΛΕΩΦ. ΘΡΑΚΟΜΑΚΕΔΟΝΩΝ 125",
            lat = 38.1205281,
            lon = 23.7763152
        ),
        SavedStation(
            id = "13060",
            deixtoId = "13060",
            fuelmapId = "ef167732ba11ce3b97ec58d7fd7285f5",
            brand = "BP",
            label = "BP — Θρακομακεδόνων 250",
            address = "ΘΡΑΚΟΜΑΚΕΔΟΝΩΝ 250 ΑΧΑΡΝΕΣ",
            lat = 38.1034179,
            lon = 23.7567999
        ),
        SavedStation(
            id = "11927",
            deixtoId = "11927",
            fuelmapId = "7a7660e12f0d785e755755b03f23d72c",
            brand = "AVIN",
            label = "AVIN — Λεωφ. Κύμης (Ολ. Χωριό)",
            address = "Ν. ΛΕΩΦΟΡΟΣ ΚΥΜΗΣ (ΕΙΣΟΔΟΣ ΟΛΥΜΠΙΑΚΟΥ ΧΩΡΙΟΥ)",
            lat = 38.0857171,
            lon = 23.7527140
        )
    )

    fun loadTankLiters(context: Context): Double {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getFloat(KEY_TANK_LITERS, 30.0f)
        return raw.toDouble().coerceIn(5.0, 120.0)
    }

    fun saveTankLiters(context: Context, liters: Double) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putFloat(KEY_TANK_LITERS, liters.toFloat()).apply()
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
                val fuelmapId = o.optString("fuelmapId", "").ifBlank {
                    deixtoId?.let { KNOWN_FUELMAP_BY_DEIXTO[it] }
                }
                list.add(
                    SavedStation(
                        id = id,
                        deixtoId = deixtoId,
                        fuelmapId = fuelmapId,
                        brand = o.optString("brand", ""),
                        label = o.optString("label", ""),
                        address = o.optString("address", ""),
                        lat = o.optDouble("lat", 38.114),
                        lon = o.optDouble("lon", 23.754)
                    )
                )
            }
            if (list.isEmpty()) DEFAULT_STATIONS else list
        } catch (_: Exception) {
            DEFAULT_STATIONS
        }
    }

    fun saveStations(context: Context, stations: List<SavedStation>) {
        val arr = JSONArray()
        stations.forEach { st ->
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

    fun loadManualQuotes(context: Context): Map<String, ManualPriceEntry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MANUAL_QUOTES, null) ?: return emptyMap()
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

    fun saveManualQuote(context: Context, stationId: String, priceEur: Double, updatedAtEpochMs: Long) {
        val current = loadManualQuotes(context).toMutableMap()
        current[stationId] = ManualPriceEntry(stationId, priceEur, updatedAtEpochMs)
        persistManualMap(context, current)
    }

    fun clearManualQuote(context: Context, stationId: String) {
        val current = loadManualQuotes(context).toMutableMap()
        if (current.remove(stationId) != null) {
            persistManualMap(context, current)
        }
    }

    private fun persistManualMap(context: Context, map: Map<String, ManualPriceEntry>) {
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
            .putString(KEY_MANUAL_QUOTES, obj.toString())
            .apply()
    }

    fun loadCachedQuotes(context: Context): Map<String, CachedStationQuote> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CACHED_QUOTES, null) ?: return emptyMap()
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
                    fuelName = item.optString("fuelName", "Αμόλυβδη 95"),
                    declaredAtEpochMs = if (tsRaw > 0L) tsRaw else null,
                    isRegular95 = item.optBoolean("isRegular95", true)
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveCachedQuotes(context: Context, quotes: Map<String, CachedStationQuote>) {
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
            .putString(KEY_CACHED_QUOTES, obj.toString())
            .apply()
    }
}
