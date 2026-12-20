package gr.fuelsense.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object StationStore {
    private const val PREFS = "fuelsense_prefs_v1"
    private const val KEY_STATIONS = "saved_stations_json"
    private const val KEY_TANK_LITERS = "tank_liters"

    val DEFAULT_STATIONS = listOf(
        SavedStation(
            id = "11902",
            brand = "AVIN",
            label = "AVIN — Θρακομακεδόνων 125",
            address = "ΛΕΩΦ. ΘΡΑΚΟΜΑΚΕΔΟΝΩΝ 125",
            lat = 38.1205281,
            lon = 23.7763152
        ),
        SavedStation(
            id = "13060",
            brand = "BP",
            label = "BP — Θρακομακεδόνων 250",
            address = "ΘΡΑΚΟΜΑΚΕΔΟΝΩΝ 250 ΑΧΑΡΝΕΣ",
            lat = 38.1034179,
            lon = 23.7567999
        ),
        SavedStation(
            id = "11927",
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
                list.add(
                    SavedStation(
                        id = o.getString("id"),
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
}
