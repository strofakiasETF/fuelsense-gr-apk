package gr.fuelsense.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ResolvedPlace(
    val lat: Double,
    val lon: Double,
    val label: String
)

object PlaceGeocoder {
    suspend fun resolveInput(rawInput: String): ResolvedPlace? = withContext(Dispatchers.IO) {
        val input = rawInput.trim()
        if (input.isBlank()) return@withContext null

        // 1. Πρώτα δοκιμάζουμε συντεταγμένες ή Google Maps link (πλήρες ή maps.app.goo.gl)
        FuelGrClient.resolveGoogleMapsInput(input)?.let { (lat, lon) ->
            return@withContext ResolvedPlace(
                lat = lat,
                lon = lon,
                label = String.format(java.util.Locale.US, "%.4f, %.4f", lat, lon)
            )
        }

        // 2. Αν είναι διεύθυνση, περιοχή ή πόλη στην Ελλάδα -> OpenStreetMap Nominatim
        geocodeGreeceAddress(input)
    }

    private fun geocodeGreeceAddress(query: String): ResolvedPlace? {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?format=json&countrycodes=gr&limit=3&accept-language=el&q=$encoded"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "FuelSenseGR/2.1 (Android Fuel Tracker)")
                setRequestProperty("Accept", "application/json")
            }
            val body = try {
                if (conn.responseCode !in 200..299) return null
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val arr = JSONArray(body)
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            val lat = first.optString("lat", "").toDoubleOrNull() ?: return null
            val lon = first.optString("lon", "").toDoubleOrNull() ?: return null
            val display = first.optString("display_name", query)
                .split(",")
                .take(2)
                .joinToString(", ")
                .trim()
                .ifBlank { query }
            ResolvedPlace(lat = lat, lon = lon, label = display)
        } catch (_: Exception) {
            null
        }
    }
}
